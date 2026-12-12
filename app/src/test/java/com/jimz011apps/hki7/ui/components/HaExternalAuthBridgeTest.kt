package com.jimz011apps.hki7.ui.components

import android.webkit.JavascriptInterface
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The embedded Home Assistant pages sign in through methods that only the frontend's JavaScript
 * calls. Nothing in Kotlin refers to them, so a cleanup that removes "unused" code deleted them
 * once, and every embedded page fell back to "Unable to connect" with a Retry button.
 */
class HaExternalAuthBridgeTest {
    private val bridge = Class.forName("com.jimz011apps.hki7.ui.components.HaExternalAuthBridge")

    private fun assertJavascriptMethod(name: String) {
        val method = bridge.declaredMethods.firstOrNull {
            it.name == name && it.parameterTypes.contentEquals(arrayOf(String::class.java))
        }
        assertTrue("$name(String) is missing from the bridge", method != null)
        assertTrue(
            "$name must be annotated @JavascriptInterface or the page cannot call it",
            method!!.isAnnotationPresent(JavascriptInterface::class.java)
        )
    }

    @Test
    fun `the frontend can ask for a token`() = assertJavascriptMethod("getExternalAuth")

    @Test
    fun `the frontend can revoke its token`() = assertJavascriptMethod("revokeExternalAuth")

    @Test
    fun `the frontend can reach the message bus`() = assertJavascriptMethod("externalBus")
}
