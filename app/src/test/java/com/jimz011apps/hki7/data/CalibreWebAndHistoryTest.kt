package com.jimz011apps.hki7.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalibreWebAndHistoryTest {
    private val base = "https://calibre.example.net"

    @Test
    fun parsesOpdsBooksWithCoversAndFormats() {
        val feed = """<?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>Newest</title>
              <entry>
                <title>Dune</title>
                <author><name>Frank Herbert</name></author>
                <link rel="http://opds-spec.org/image/thumbnail" href="/opds/cover/12" type="image/jpeg"/>
                <link rel="http://opds-spec.org/acquisition" href="/opds/download/12/epub/" type="application/epub+zip"/>
                <link rel="http://opds-spec.org/acquisition" href="/opds/download/12/pdf/" type="application/pdf"/>
              </entry>
              <entry>
                <title>Untitled entry without links</title>
              </entry>
            </feed>"""
        val books = parseOpdsFeed(feed, base)
        assertEquals(2, books.size)
        val dune = books[0]
        assertEquals("Dune", dune.title)
        assertEquals("Frank Herbert", dune.author)
        assertEquals("$base/opds/cover/12", dune.coverUrl)
        assertEquals(listOf("EPUB" to "$base/opds/download/12/epub/", "PDF" to "$base/opds/download/12/pdf/"), dune.downloads)
        assertNull(books[1].coverUrl)
        assertTrue(books[1].downloads.isEmpty())
    }

    @Test(expected = ServiceException::class)
    fun nonXmlAnswerIsReported() {
        parseOpdsFeed("Please sign in", base)
    }

    @Test
    fun formatLabelsKnownTypes() {
        assertEquals("EPUB", formatLabel("application/epub+zip"))
        assertEquals("MOBI", formatLabel("application/x-mobipocket-ebook"))
        assertEquals("CBZ", formatLabel("application/x-cbz"))
        assertEquals("FOO", formatLabel("application/x-foo"))
    }

    @Test
    fun calibreAuthHeaderIsBasicOfKey() {
        val headers = serviceHeaders(ConnectedService.CALIBRE_WEB, base, "reader:secret")
        assertEquals("Basic " + java.util.Base64.getEncoder().encodeToString("reader:secret".toByteArray()), headers["Authorization"])
    }

    @Test
    fun parsesSabnzbdHistoryNewestFirstWithFailures() {
        val json = Json.parseToJsonElement(
            """{"history":{"slots":[
                {"name":"Dune.2024","status":"Completed","bytes":4200000000,"completed":1767000000,"category":"movies"},
                {"name":"Broken.nzb","status":"Failed","bytes":"1000","completed":1766000000,"category":"*"}
              ]}}"""
        ).let { it as kotlinx.serialization.json.JsonObject }
        val items = parseSabnzbdHistory(json, "SABnzbd")
        assertEquals(2, items.size)
        assertEquals("Dune.2024", items[0].name)
        assertEquals(100.0, items[0].percent!!, 0.0)
        assertEquals("movies", items[0].extra)
        assertEquals(1767000000L, items[0].addedAt!!.toEpochSecond())
        assertNull(items[1].percent)
        assertNull(items[1].extra)
        assertEquals(null, items[1].platform)
    }

    @Test
    fun finishedTorrentsAreOnlyTorrentsAt100Percent() {
        val done = DownloadItem("a", 100.0, "seeding", null, null, null, null, "qb", platform = HomelabPlatform.QBITTORRENT)
        val half = DownloadItem("b", 50.0, "downloading", null, null, null, null, "qb", platform = HomelabPlatform.QBITTORRENT)
        val nzb = DownloadItem("c", 100.0, "Completed", null, null, null, null, "SAB", platform = HomelabPlatform.SABNZBD)
        assertTrue(done.isFinishedTorrent)
        assertEquals(false, half.isFinishedTorrent)
        assertEquals(false, nzb.isFinishedTorrent)
    }
}
