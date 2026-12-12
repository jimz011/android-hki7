package com.jimz011apps.hki7.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectedServicesTest {
    @Test
    fun parsesMeTubeDownload() {
        val json = Json.parseToJsonElement(
            """{"id":"abc","title":"Song","url":"https://youtu.be/x","status":"downloading","percent":42.5,
               "speed":1048576,"eta":12,"download_type":"audio","quality":"best","timestamp":1765195200000000000}"""
        )
        val item = parseMeTubeItem(json, "queue")!!
        // MeTube keys its queues by url; /delete and /start ignore the yt-dlp id.
        assertEquals("https://youtu.be/x", item.id)
        assertEquals(MeTubeStatus.DOWNLOADING, item.status)
        assertTrue(item.isAudio)
        assertEquals(12, item.eta)
        assertEquals(1765195200000L, item.addedAt)
    }

    @Test
    fun meTubeErrorUsesMessage() {
        val item = parseMeTubeItem(Json.parseToJsonElement("""{"id":"e","url":"u","status":"error","msg":"Unsupported URL"}"""), "done")!!
        assertEquals(MeTubeStatus.ERROR, item.status)
        assertEquals("Unsupported URL", item.error)
    }

    @Test
    fun findsLinkInSharedText() {
        assertEquals("https://youtu.be/abc?si=1", firstLinkIn("Watch this: https://youtu.be/abc?si=1."))
        assertNull(firstLinkIn("no link here"))
        assertNull(firstLinkIn(null))
    }

    @Test
    fun parsesDuplicacyBackupRows() {
        val html = """
            <div class="row" id="localhost-4-row"><div class="col-sm-3"><b>appdata</b></div>
            <div class="col-sm-4">/source/appdata</div><div class="col-sm-3">NAS <br> <small>/backups</small></div></div>
            <div class="row" id="localhost-5-row"><div class="col-sm-3">photos</div><div class="col-sm-4">/source/photos</div>
            <div class="col-sm-3">B2<br></div></div>
        """
        val rows = parseDuplicacyBackupRows(html)
        assertEquals(setOf("localhost-4", "localhost-5"), rows.keys)
        assertEquals("appdata", rows["localhost-4"]!!.name)
        assertEquals("/source/appdata", rows["localhost-4"]!!.path)
        assertEquals("NAS", rows["localhost-4"]!!.storage)
        assertEquals("B2", rows["localhost-5"]!!.storage)
    }

    @Test
    fun parsesDuplicacyDashboard() {
        val html = """
            <p>Storages</p> 2 <p>Backups</p> 3 <p>Schedules</p> 1
            <div class="stats"><i class="x"></i> All successfully checked</div>
            <script>new Chartist.Line('#chartStorages', { labels: ["12-01","12-02","12-03"],
              series: [[100, 200, null],[50, null, 70]]});</script>
        """
        val d = parseDuplicacyDashboard(html)
        assertEquals(2, d.storages); assertEquals(3, d.backups); assertEquals(1, d.schedules)
        assertEquals(listOf("All successfully checked"), d.notes)
        assertEquals(listOf("12-01", "12-02", "12-03"), d.labels)
        // A storage that skipped a day keeps its last value in the total.
        assertEquals(listOf(150.0, 250.0, 270.0), d.storageSeries)
    }

    @Test
    fun picksMediumSpotifyImage() {
        val o = Json.parseToJsonElement(
            """{"images":[{"url":"big","width":640},{"url":"mid","width":300},{"url":"small","width":64}]}"""
        ).jsonObject
        assertEquals("mid", spotifyImage(o))
        assertNull(spotifyImage(null))
    }

    @Test
    fun formatsBytesAndListeningTime() {
        assertEquals("1.5 GB", formatServiceBytes(1.5e9)!!.replace(',', '.'))
        assertEquals("512 B", formatServiceBytes(512.0))
        assertNull(formatServiceBytes(null))
        assertEquals("2 h 5 min", formatListeningTime(125 * 60_000L))
        assertEquals("45 min", formatListeningTime(45 * 60_000L))
    }
}
