package com.jimz011apps.hki7.ui.screens

import com.jimz011apps.hki7.data.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlexRecentSensorKindTest {
    @Test
    fun typedSensorsAreRecognised() {
        assertEquals(MediaKind.MOVIE, plexRecentSensorKind("sensor.plex_recently_added_movie"))
        assertEquals(MediaKind.EPISODE, plexRecentSensorKind("sensor.plex_recently_added_show"))
        assertEquals(MediaKind.EPISODE, plexRecentSensorKind("sensor.plex_recently_added_tv_shows"))
    }

    @Test
    fun aggregateHasNoKind() {
        assertNull(plexRecentSensorKind("sensor.plex_recently_added"))
    }
}
