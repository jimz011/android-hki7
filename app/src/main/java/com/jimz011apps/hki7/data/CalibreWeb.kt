package com.jimz011apps.hki7.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.w3c.dom.Element
import org.xml.sax.InputSource
import javax.xml.parsers.DocumentBuilderFactory
import java.io.StringReader
import java.net.URLEncoder

/**
 * Calibre-Web (github.com/janeczku/calibre-web), the library front end, through its OPDS feeds at
 * `/opds/…`. OPDS is the catalogue standard Calibre-Web serves for e-reader apps: an Atom feed of
 * books, each with a cover and one download link per format. It needs the account's HTTP Basic
 * login, which [serviceHeaders] builds from the connection key ("username:password").
 */
data class CalibreWebBook(
    val title: String,
    val author: String?,
    val coverUrl: String?,
    /** Format label (EPUB, PDF, …) and the URL that downloads it. */
    val downloads: List<Pair<String, String>>,
)

class CalibreWebClient(private val config: ServiceConfig) {
    private val base = normalizeServiceUrl(config.url).trimEnd('/')

    /** Headers for any call to Calibre-Web, including its covers and downloads. */
    fun headers(): Map<String, String> = serviceHeaders(ConnectedService.CALIBRE_WEB, base, config.apiKey) +
        ("Accept" to "application/atom+xml,application/xml;q=0.9,*/*;q=0.5")

    /** The feed at `/opds/<path>`: "new", "discover" (random), "rated", "hot", or "search/<query>". */
    suspend fun feed(path: String): List<CalibreWebBook> = withContext(Dispatchers.IO) {
        val xml = try {
            serviceRequest("Calibre-Web", "$base/opds/${path.trimStart('/')}", headers = headers())
        } catch (e: ServiceException) {
            // Calibre-Web answers 404 for a list hidden from the account, which has nothing to do
            // with the address. Being its Guest is the usual reason.
            if (e.code == 404 && path in ACCOUNT_FEEDS) throw ServiceException(
                "Calibre-Web hides this list from the account you are using. You may be signed in as Guest.", code = 404
            )
            throw e
        }
        parseOpdsFeed(xml, base)
    }

    suspend fun search(query: String): List<CalibreWebBook> =
        feed("search/" + URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20"))

    private companion object {
        /** Feeds Calibre-Web only serves when the account is allowed to see them. */
        val ACCOUNT_FEEDS = setOf("discover", "rated", "hot")
    }

    suspend fun test(): String = "Calibre-Web · ${feed("new").size} newest books"
}

/**
 * Reads an OPDS Atom feed with the JDK's DOM parser. External entities stay off: the feed comes
 * from a server the user chose, but it is still outside input. Anything that is not XML (a login
 * page, say) is reported as such.
 */
internal fun parseOpdsFeed(xml: String, base: String): List<CalibreWebBook> {
    if (!xml.trimStart().startsWith("<")) throw ServiceException("Calibre-Web answered with something other than a book list")
    val document = try {
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            val _ = runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            val _ = runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            val _ = runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }.newDocumentBuilder().parse(InputSource(StringReader(xml)))
    } catch (e: Exception) {
        throw ServiceException("Calibre-Web sent a book list this app could not read")
    }
    fun absolute(href: String): String = if (href.startsWith("http")) href else base.toHttpUrlOrNull()?.resolve(href)?.toString() ?: href
    val books = mutableListOf<CalibreWebBook>()
    val entries = document.getElementsByTagName("entry")
    for (i in 0 until entries.length) {
        val entry = entries.item(i) as? Element ?: continue
        val title = entry.kids("title").firstOrNull()?.textContent?.trim().orEmpty()
        if (title.isEmpty()) continue
        val author = entry.kids("author").firstOrNull()?.kids("name")?.firstOrNull()?.textContent?.trim()?.takeIf { it.isNotEmpty() }
        val links = entry.kids("link")
        val cover = links.firstOrNull { it.getAttribute("rel").contains("image") && it.getAttribute("href").isNotEmpty() }
            ?.getAttribute("href")?.let(::absolute)
        val downloads = links.filter { it.getAttribute("rel").contains("acquisition") && it.getAttribute("href").isNotEmpty() }
            .map { formatLabel(it.getAttribute("type")) to absolute(it.getAttribute("href")) }
        books += CalibreWebBook(title, author, cover, downloads)
    }
    return books
}

private fun Element.kids(name: String): List<Element> =
    childNodes.let { nodes -> (0 until nodes.length).mapNotNull { nodes.item(it) as? Element } }.filter { it.tagName == name }

/** "application/epub+zip" → EPUB; unknown types keep their subtype. */
internal fun formatLabel(type: String): String = when {
    type.contains("epub") -> "EPUB"
    type.contains("pdf") -> "PDF"
    type.contains("mobipocket") -> "MOBI"
    type.contains("cbz") || type.contains("comicbook+zip") -> "CBZ"
    type.contains("cbr") -> "CBR"
    else -> type.substringAfterLast('/').substringAfter("x-").substringBefore('+').uppercase().ifEmpty { "FILE" }
}
