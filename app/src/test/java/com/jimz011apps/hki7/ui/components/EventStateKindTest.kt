package com.jimz011apps.hki7.ui.components

import com.jimz011apps.hki7.data.HALogbookEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class EventStateKindTest {
    @Test
    fun `resting states are inactive`() {
        listOf("off", "closed", "locked", "not_home", "idle", "docked", "Off").forEach {
            assertEquals(it, EVENT_KIND_INACTIVE, eventStateKind(HALogbookEvent(state = it)))
        }
    }

    @Test
    fun `unavailable and unknown are their own kind`() {
        assertEquals(EVENT_KIND_UNAVAILABLE, eventStateKind(HALogbookEvent(state = "unavailable")))
        assertEquals(EVENT_KIND_UNAVAILABLE, eventStateKind(HALogbookEvent(state = "unknown")))
    }

    @Test
    fun `changes and message-only events are active`() {
        listOf("on", "open", "unlocked", "home", "playing", "21.5").forEach {
            assertEquals(it, EVENT_KIND_ACTIVE, eventStateKind(HALogbookEvent(state = it)))
        }
        assertEquals(EVENT_KIND_ACTIVE, eventStateKind(HALogbookEvent(message = "triggered by time")))
    }
}
