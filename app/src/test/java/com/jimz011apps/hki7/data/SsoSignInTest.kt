package com.jimz011apps.hki7.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SsoSignInTest {
    @Test
    fun `a refused renewal waits before the next, until the user signs in`() {
        val host = "metube.example.com"
        assertTrue(SsoSignIn.mayRetry(host, now = 1_000))
        SsoSignIn.refreshed(host, success = false, now = 1_000)
        assertFalse(SsoSignIn.mayRetry(host, now = 60_000))
        assertTrue(SsoSignIn.mayRetry("other.example.com", now = 60_000))
        assertTrue(SsoSignIn.mayRetry(host, now = 1_000 + 11 * 60_000))

        val before = SsoSignIn.signedIn.value
        SsoSignIn.opened()
        SsoSignIn.closed()
        assertTrue(SsoSignIn.mayRetry(host, now = 60_000))
        assertEquals(before + 1, SsoSignIn.signedIn.value)
    }
}
