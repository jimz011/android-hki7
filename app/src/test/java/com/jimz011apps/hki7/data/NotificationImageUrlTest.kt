package com.jimz011apps.hki7.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationImageUrlTest {
    @Test
    fun `relative media path resolves against Home Assistant`() {
        assertEquals(
            "https://home.example/media/local/door.jpg",
            notificationImageUrl("/media/local/door.jpg", "https://home.example/")
        )
    }

    @Test
    fun `absolute attachment remains unchanged`() {
        assertEquals(
            "https://cdn.example/door.jpg",
            notificationImageUrl("https://cdn.example/door.jpg", "https://home.example")
        )
    }

    @Test
    fun `relative attachment needs a server`() {
        assertNull(notificationImageUrl("/media/local/door.jpg", null))
    }

    @Test
    fun `relative icon_url resolves against Home Assistant like the picture`() {
        assertEquals(
            "https://home.example/media/local/notification-icons/dhl.png",
            notificationImageUrl("/media/local/notification-icons/dhl.png", "https://home.example")
        )
    }

    @Test
    fun `a photo used as icon is sampled down but never below icon size`() {
        // 4000 px: halved three times to 500, which is then scaled to 256 rather than sampled to 250.
        assertEquals(8, notificationIconSampleSize(4000, 3000, max = 256))
        assertEquals(1, notificationIconSampleSize(256, 256, max = 256))
        assertEquals(1, notificationIconSampleSize(96, 48, max = 256))
        assertEquals(2, notificationIconSampleSize(300, 600, max = 256))
    }
}
