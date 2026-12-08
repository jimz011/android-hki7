package com.jimz011apps.hki7.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class StashOpenBooksAppLockTest {
    private val client = StashClient(ServiceConfig("https://stash.example.net", ""))

    @Test
    fun parsesStashScene() {
        val json = Json.parseToJsonElement(
            """{"id":"7","title":"","date":"2024-05-01","play_count":3,"rating100":80,
               "files":[{"basename":"clip.mp4","duration":3725.4,"width":1920,"height":1080,"size":1048576}],
               "paths":{"screenshot":"http://10.0.0.2:9999/scene/7/screenshot?t=1","stream":"http://10.0.0.2:9999/scene/7/stream"},
               "performers":[{"name":"A"},{"name":"B"}],"studio":{"name":"S"},"tags":[{"name":"t"}]}"""
        )
        val scene = parseStashScene(json, client::local)!!
        assertEquals("clip.mp4", scene.title)
        assertEquals(1080, scene.height)
        assertEquals(listOf("A", "B"), scene.performers)
        assertEquals("https://stash.example.net/scene/7/screenshot?t=1", scene.screenshot)
        assertEquals("https://stash.example.net/scene/7/stream", scene.stream)
        assertNull(scene.preview)
        assertEquals("1:02:05", formatStashDuration(scene.durationSeconds))
        assertEquals("0:59", formatStashDuration(59.0))
        assertNull(formatStashDuration(0.0))
    }

    @Test
    fun rewritesStashPathsBehindASubpath() {
        val sub = StashClient(ServiceConfig("https://home.example.net/stash", ""))
        assertEquals("https://home.example.net/stash/scene/1/preview", sub.local("http://10.0.0.2:9999/scene/1/preview"))
        assertEquals("https://home.example.net/stash/scene/1/preview", sub.local("/scene/1/preview"))
    }

    @Test
    fun parsesOpenBook() {
        val json = Json.parseToJsonElement(
            """{"server":"Bsk","author":"Author","title":"Book","format":"EPUB","size":"N/A","full":"!Bsk Author - Book.epub"}"""
        )
        val book = parseOpenBook(json)!!
        assertEquals("epub", book.format)
        assertEquals("", book.size)
        assertEquals("!Bsk Author - Book.epub", book.full)
        assertNull(parseOpenBook(Json.parseToJsonElement("""{"title":"x"}""")))
        assertEquals("application/epub+zip", openBookMime("epub"))
    }

    @Test
    fun pinHashIsSaltedAndStable() {
        val salt = ByteArray(16) { it.toByte() }
        val other = ByteArray(16) { (it + 1).toByte() }
        assertArrayEquals(AppLockStore.hashPin("1234", salt), AppLockStore.hashPin("1234", salt))
        assertFalse(AppLockStore.hashPin("1234", salt).contentEquals(AppLockStore.hashPin("1235", salt)))
        assertFalse(AppLockStore.hashPin("1234", salt).contentEquals(AppLockStore.hashPin("1234", other)))
    }

    @Test
    fun pageLockNeedsAPin() {
        assertFalse(AppLockConfig(pinSet = false, lockedPages = setOf("immich")).pageLocked("immich"))
        assertEquals(true, AppLockConfig(pinSet = true, lockedPages = setOf("immich")).pageLocked("immich"))
    }
}
