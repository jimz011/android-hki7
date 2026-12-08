package com.jimz011apps.hki7.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.ImmichClient
import com.jimz011apps.hki7.data.ImmichConfig
import com.jimz011apps.hki7.data.ImmichStore
import com.jimz011apps.hki7.data.clearNzbHydraSignIn
import com.jimz011apps.hki7.data.normalizeServiceUrl
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import kotlinx.coroutines.launch
import com.jimz011apps.hki7.ui.components.ModernAlertDialog as AlertDialog

/** Settings › Connected apps row subtitle for Immich. */
@Composable
internal fun immichConnectedAppsSubtitle(): String {
    val context = LocalContext.current
    val config by remember(context) { ImmichStore.configFlow(context) }.collectAsState(initial = ImmichConfig())
    return if (config.isConfigured) stringResource(R.string.connected_apps_immich_connected, config.url.removePrefix("http://").removePrefix("https://"))
    else stringResource(R.string.connected_apps_immich_subtitle)
}

/**
 * Settings › Connected apps › Immich: the server address and an API key. Works anywhere the
 * address is reachable (home network, VPN or a reverse proxy); a single sign-on page in front of
 * Immich can be signed in to once, like NZBHydra.
 */
@Composable
internal fun ImmichSettingsContent(panel: @Composable (@Composable ColumnScope.() -> Unit) -> Unit) {
    val context = LocalContext.current
    val appColors = LocalHKIAppColors.current
    val scope = rememberCoroutineScope()
    val saved by remember(context) { ImmichStore.configFlow(context) }.collectAsState(initial = null)

    var url by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(saved) {
        val s = saved ?: return@LaunchedEffect
        if (!loaded) { url = s.url; apiKey = s.apiKey; loaded = true }
    }
    val draft = ImmichConfig(url = normalizeServiceUrl(url), apiKey = apiKey.trim())
    var test by remember { mutableStateOf<TestState>(TestState.Idle) }
    var savedNote by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    var signingIn by remember { mutableStateOf(false) }
    val dirty = saved != null && draft != saved

    fun runTest() {
        test = TestState.Running
        scope.launch {
            test = runCatching { ImmichClient(draft).test() }
                .fold({ TestState.Ok(it) }, { TestState.Failed(it.message ?: it.javaClass.simpleName) })
        }
    }

    SettingsInfoCard(icon = "si:immich", text = stringResource(R.string.immich_settings_intro))

    panel {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.immich_settings_server), color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = url, onValueChange = { url = it; test = TestState.Idle },
                label = { Text(stringResource(R.string.nzbhydra_settings_url)) },
                placeholder = { Text("http://192.168.1.10:2283") },
                singleLine = true, modifier = Modifier.fillMaxWidth(), shape = itemCornerShape(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
            )
            SecretField(apiKey, { apiKey = it; test = TestState.Idle }, stringResource(R.string.nzbhydra_settings_api_key))
            Text(stringResource(R.string.immich_settings_api_key_hint), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
            TestRow(test, enabled = draft.isConfigured) { runTest() }
        }
    }

    panel {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.immich_settings_sso), color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.immich_sign_in_hint), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = {
                        val finishing = signingIn
                        signingIn = !signingIn
                        if (finishing && draft.isConfigured) runTest()
                    },
                    enabled = draft.url.isNotBlank()
                ) { Text(stringResource(if (signingIn) R.string.nzbhydra_sign_in_done else R.string.immich_sign_in)) }
                TextButton(
                    onClick = { clearNzbHydraSignIn(draft.url); signingIn = false; test = TestState.Idle },
                    enabled = draft.url.isNotBlank()
                ) { Text(stringResource(R.string.nzbhydra_sign_out)) }
            }
            if (signingIn) HydraSignInWebView(draft.url)
        }
    }

    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { scope.launch { ImmichStore.save(context, draft); savedNote = true } },
            enabled = draft.isConfigured && (dirty || saved?.isConfigured != true),
            modifier = Modifier.weight(1f)
        ) { Text(stringResource(R.string.nzbhydra_settings_save)) }
    }
    if (savedNote && !dirty) {
        Text(stringResource(R.string.immich_settings_saved), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
    }
    if (saved?.isConfigured == true) {
        TextButton(onClick = { confirmDisconnect = true }) {
            Text(stringResource(R.string.nzbhydra_settings_disconnect), color = MaterialTheme.colorScheme.error)
        }
    }
    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text(stringResource(R.string.nzbhydra_settings_disconnect)) },
            text = { Text(stringResource(R.string.immich_settings_disconnect_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisconnect = false
                    scope.launch {
                        ImmichStore.clear(context)
                        url = ""; apiKey = ""; test = TestState.Idle; savedNote = false
                    }
                }) { Text(stringResource(R.string.nzbhydra_settings_disconnect), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text(stringResource(android.R.string.cancel)) } }
        )
    }
}
