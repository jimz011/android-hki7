package com.jimz011apps.hki7.data

import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class ImmichTest {
    @Test
    fun parsesAssetWithExif() {
        val json = Json.parseToJsonElement(
            """{"id":"a1","type":"VIDEO","originalFileName":"IMG_1.MOV","localDateTime":"2021-12-08T14:30:00.000Z",
               "fileCreatedAt":"2021-12-08T13:30:00.000Z","isFavorite":true,"duration":"0:01:05.120",
               "exifInfo":{"city":"Amsterdam","country":"Netherlands","make":"Apple","model":"iPhone 13"}}"""
        )
        val asset = parseImmichAsset(json)!!
        assertEquals("a1", asset.id)
        assertTrue(asset.isVideo)
        assertTrue(asset.isFavorite)
        // localDateTime is the local wall clock, not converted.
        assertEquals(LocalDateTime.of(2021, 12, 8, 14, 30), asset.takenAt)
        assertEquals("Amsterdam, Netherlands", asset.place)
        assertEquals("Apple iPhone 13", asset.camera)
        assertEquals("1:05", immichDurationLabel(asset.duration))
    }

    @Test
    fun durationInMillisecondsFromImmich3() {
        val asset = parseImmichAsset(Json.parseToJsonElement("""{"id":"v","type":"VIDEO","duration":65120}"""))!!
        assertEquals("1:05", immichDurationLabel(asset.duration))
        assertEquals("1:01:01", immichDurationLabel("3661000"))
    }

    @Test
    fun imageHasNoDuration() {
        val asset = parseImmichAsset(Json.parseToJsonElement("""{"id":"b","type":"IMAGE","duration":"0:00:00.00000"}"""))!!
        assertNull(asset.duration)
        assertNull(asset.place)
    }

    @Test
    fun keyOnlyForConfiguredServerApi() {
        ImmichAuth.remember(ImmichConfig("http://nas:2283", "secret"))
        assertEquals("secret", ImmichAuth.keyFor("http://nas:2283/api/assets/x/thumbnail".toHttpUrl())?.second)
        assertNull(ImmichAuth.keyFor("http://nas:8080/api/assets/x/thumbnail".toHttpUrl()))
        assertNull(ImmichAuth.keyFor("http://other:2283/api/assets/x/thumbnail".toHttpUrl()))
        assertNull(ImmichAuth.keyFor("http://nas:2283/photos/x".toHttpUrl()))
        ImmichAuth.forget("http://nas:2283")
        assertNull(ImmichAuth.keyFor("http://nas:2283/api/assets/x/thumbnail".toHttpUrl()))
    }
}
