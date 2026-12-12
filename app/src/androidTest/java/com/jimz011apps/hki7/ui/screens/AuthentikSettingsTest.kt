package com.jimz011apps.hki7.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.AppPassword
import com.jimz011apps.hki7.data.AppPasswordStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

class AuthentikSettingsTest {
    @get:Rule val rule = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var before: AppPassword

    @Before fun keep() = runBlocking { before = AppPasswordStore.configFlow(context).first(); AppPasswordStore.clear(context) }

    @After fun restore() = runBlocking {
        if (before.isConfigured) AppPasswordStore.save(context, before) else AppPasswordStore.clear(context)
    }

    @Test
    fun savesThePasswordEncryptedAndNeverShowsItAgain() {
        rule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                AuthentikSettingsContent(panel = { content -> Column(content = content) })
            }
        }
        fun field(id: Int) = rule.onNode(hasSetTextAction() and hasText(context.getString(id)))
        rule.waitForIdle()
        field(R.string.nzbhydra_settings_username).performScrollTo().performTextInput("hki7-app")
        field(R.string.authentik_app_password).performScrollTo().performTextInput("not-a-real-password")
        rule.onNodeWithText(context.getString(R.string.authentik_save_test)).performScrollTo().performClick()
        rule.waitUntil(10_000) { runBlocking { AppPasswordStore.configFlow(context).first().isConfigured } }

        val saved = runBlocking { AppPasswordStore.configFlow(context).first() }
        assertEquals("hki7-app", saved.username)
        assertEquals("not-a-real-password", saved.password)
        val file = File(context.filesDir, "datastore/authentik_app_password.preferences_pb").readBytes().toString(Charsets.ISO_8859_1)
        assertFalse("not-a-real-password" in file)

        rule.onNodeWithText(context.getString(R.string.authentik_app_password_saved)).performScrollTo()
        rule.onNodeWithText("not-a-real-password").assertDoesNotExist()
    }
}
