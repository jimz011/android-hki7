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
import com.jimz011apps.hki7.data.ConnectedService
import com.jimz011apps.hki7.data.ConnectedServiceStore
import com.jimz011apps.hki7.data.DuplicacyClient
import com.jimz011apps.hki7.data.MeTubeClient
import com.jimz011apps.hki7.data.ServiceConfig
import com.jimz011apps.hki7.data.TautulliClient
import com.jimz011apps.hki7.data.YourSpotifyClient
import com.jimz011apps.hki7.data.clearNzbHydraSignIn
import com.jimz011apps.hki7.data.normalizeServiceUrl
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import kotlinx.coroutines.launch
import com.jimz011apps.hki7.ui.components.ModernAlertDialog as AlertDialog

/** Display name of a connected service (product names stay untranslated). */
fun connectedServiceName(service: ConnectedService): String = when (service) {
    ConnectedService.METUBE -> "MeTube"
    ConnectedService.TAUTULLI -> "Tautulli"
    ConnectedService.DUPLICACY -> "Duplicacy"
    ConnectedService.YOUR_SPOTIFY -> "your_spotify"
    ConnectedService.STASH -> "Stash"
    ConnectedService.OPENBOOKS -> "OpenBooks"
    ConnectedService.CALIBRE_WEB -> "Calibre-Web"
}

fun connectedServiceIcon(service: ConnectedService): String = when (service) {
    ConnectedService.METUBE -> "mdi:youtube"
    ConnectedService.TAUTULLI -> "mdi:chart-box-outline"
    ConnectedService.DUPLICACY -> "mdi:backup-restore"
    ConnectedService.YOUR_SPOTIFY -> "si:spotify"
    ConnectedService.STASH -> "mdi:filmstrip-box-multiple"
    ConnectedService.OPENBOOKS -> "mdi:book-open-page-variant"
    ConnectedService.CALIBRE_WEB -> "mdi:bookshelf"
}

@Composable
private fun serviceSubtitle(service: ConnectedService): String = stringResource(
    when (service) {
        ConnectedService.METUBE -> R.string.connected_apps_metube_subtitle
        ConnectedService.TAUTULLI -> R.string.connected_apps_tautulli_subtitle
        ConnectedService.DUPLICACY -> R.string.connected_apps_duplicacy_subtitle
        ConnectedService.YOUR_SPOTIFY -> R.string.connected_apps_spotify_subtitle
        ConnectedService.STASH -> R.string.connected_apps_stash_subtitle
        ConnectedService.OPENBOOKS -> R.string.connected_apps_openbooks_subtitle
        ConnectedService.CALIBRE_WEB -> R.string.connected_apps_calibre_web_subtitle
    }
)

@Composable
internal fun connectedServiceDescription(service: ConnectedService): String = serviceSubtitle(service)

/** Settings › Connected apps row subtitle: where it is connected, or what it does. */
@Composable
internal fun connectedServiceRowSubtitle(service: ConnectedService): String {
    val context = LocalContext.current
    val config by remember(context, service) { ConnectedServiceStore.configFlow(context, service) }.collectAsState(initial = ServiceConfig())
    return if (config.isConfigured(service)) stringResource(R.string.connected_apps_service_connected, config.url.removePrefix("http://").removePrefix("https://"))
    else serviceSubtitle(service)
}

/** Connection test per service: a short line about what answered. */
internal suspend fun testConnectedService(service: ConnectedService, config: ServiceConfig): String = when (service) {
    ConnectedService.METUBE -> MeTubeClient(config).version()
    ConnectedService.TAUTULLI -> TautulliClient(config).test()
    ConnectedService.DUPLICACY -> DuplicacyClient(config).test()
    ConnectedService.YOUR_SPOTIFY -> YourSpotifyClient(config).test()
    ConnectedService.STASH -> com.jimz011apps.hki7.data.StashClient(config).test()
    ConnectedService.OPENBOOKS -> com.jimz011apps.hki7.data.OpenBooksSession.test(config)
    ConnectedService.CALIBRE_WEB -> com.jimz011apps.hki7.data.CalibreWebClient(config).test()
}

/**
 * Settings › Connected apps › MeTube / Tautulli / Duplicacy / your_spotify: the address, a key
 * where the service uses one, a connection test and an optional single sign-on sign-in.
 */
@Composable
internal fun ConnectedServiceSettingsContent(
    service: ConnectedService,
    panel: @Composable (@Composable ColumnScope.() -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val appColors = LocalHKIAppColors.current
    val scope = rememberCoroutineScope()
    val saved by remember(context, service) { ConnectedServiceStore.configFlow(context, service) }.collectAsState(initial = null)
    val name = connectedServiceName(service)

    var url by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(saved) {
        val s = saved ?: return@LaunchedEffect
        if (!loaded) { url = s.url; key = s.apiKey; loaded = true }
    }
    val draft = ServiceConfig(normalizeServiceUrl(url), key.trim())
    val ready = draft.isConfigured(service)
    var test by remember { mutableStateOf<TestState>(TestState.Idle) }
    var savedNote by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    var signingIn by remember { mutableStateOf(false) }
    val dirty = saved != null && draft != saved

    fun runTest() {
        test = TestState.Running
        scope.launch {
            test = runCatching { testConnectedService(service, draft) }
                .fold({ TestState.Ok(it) }, { TestState.Failed(it.message ?: it.javaClass.simpleName) })
        }
    }

    SettingsInfoCard(
        icon = connectedServiceIcon(service),
        text = stringResource(
            when (service) {
                ConnectedService.METUBE -> R.string.metube_settings_intro
                ConnectedService.TAUTULLI -> R.string.tautulli_settings_intro
                ConnectedService.DUPLICACY -> R.string.duplicacy_settings_intro
                ConnectedService.YOUR_SPOTIFY -> R.string.spotify_settings_intro
                ConnectedService.STASH -> R.string.stash_settings_intro
                ConnectedService.OPENBOOKS -> R.string.openbooks_settings_intro
                ConnectedService.CALIBRE_WEB -> R.string.calibre_web_settings_intro
            }
        )
    )

    panel {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.service_settings_server, name), color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = url, onValueChange = { url = it; test = TestState.Idle },
                label = { Text(stringResource(R.string.nzbhydra_settings_url)) },
                placeholder = {
                    Text(
                        when (service) {
                            ConnectedService.METUBE -> "http://192.168.1.10:8081"
                            ConnectedService.TAUTULLI -> "http://192.168.1.10:8181"
                            ConnectedService.DUPLICACY -> "http://192.168.1.10:3875"
                            ConnectedService.YOUR_SPOTIFY -> "https://spotify.example.com/api"
                            ConnectedService.STASH -> "http://192.168.1.10:9999"
                            ConnectedService.OPENBOOKS -> "http://192.168.1.10:5228"
                            ConnectedService.CALIBRE_WEB -> "http://192.168.1.10:8083"
                        }
                    )
                },
                singleLine = true, modifier = Modifier.fillMaxWidth(), shape = itemCornerShape(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
            )
            if (service == ConnectedService.YOUR_SPOTIFY) {
                Text(stringResource(R.string.spotify_settings_url_hint), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
            }
            if (service == ConnectedService.TAUTULLI || service == ConnectedService.YOUR_SPOTIFY || service == ConnectedService.STASH || service == ConnectedService.CALIBRE_WEB) {
                SecretField(
                    key, { key = it; test = TestState.Idle },
                    stringResource(
                        when (service) {
                            ConnectedService.YOUR_SPOTIFY -> R.string.spotify_settings_token
                            ConnectedService.CALIBRE_WEB -> R.string.calibre_web_settings_key
                            else -> R.string.nzbhydra_settings_api_key
                        }
                    )
                )
                Text(
                    stringResource(
                        when (service) {
                            ConnectedService.YOUR_SPOTIFY -> R.string.spotify_settings_token_hint
                            ConnectedService.STASH -> R.string.stash_settings_key_hint
                            ConnectedService.CALIBRE_WEB -> R.string.calibre_web_settings_key_hint
                            else -> R.string.tautulli_settings_key_hint
                        }
                    ),
                    color = appColors.onMuted, style = MaterialTheme.typography.bodySmall
                )
            }
            TestRow(test, enabled = ready) { runTest() }
        }
    }

    panel {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.immich_settings_sso), color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                stringResource(if (service == ConnectedService.DUPLICACY) R.string.duplicacy_sign_in_hint else R.string.service_sign_in_hint, name),
                color = appColors.onMuted, style = MaterialTheme.typography.bodySmall
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { signingIn = true }, enabled = draft.url.isNotBlank()) {
                    Text(stringResource(R.string.service_sign_in, name))
                }
                TextButton(
                    onClick = { clearNzbHydraSignIn(draft.url); test = TestState.Idle },
                    enabled = draft.url.isNotBlank()
                ) { Text(stringResource(R.string.nzbhydra_sign_out)) }
            }
            if (signingIn) ServiceSignInPage(draft.url, stringResource(R.string.service_sign_in, name)) {
                signingIn = false
                if (draft.isConfigured(service)) runTest()
            }
        }
    }

    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { scope.launch { ConnectedServiceStore.save(context, service, draft); savedNote = true } },
            enabled = ready && (dirty || saved?.isConfigured(service) != true),
            modifier = Modifier.weight(1f)
        ) { Text(stringResource(R.string.nzbhydra_settings_save)) }
    }
    if (savedNote && !dirty) {
        Text(stringResource(R.string.service_settings_saved, name), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
    }
    if (saved?.isConfigured(service) == true) {
        TextButton(onClick = { confirmDisconnect = true }) {
            Text(stringResource(R.string.nzbhydra_settings_disconnect), color = MaterialTheme.colorScheme.error)
        }
    }
    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text(stringResource(R.string.nzbhydra_settings_disconnect)) },
            text = { Text(stringResource(R.string.service_settings_disconnect_body, name)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisconnect = false
                    scope.launch {
                        ConnectedServiceStore.clear(context, service)
                        url = ""; key = ""; test = TestState.Idle; savedNote = false
                    }
                }) { Text(stringResource(R.string.nzbhydra_settings_disconnect), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text(stringResource(android.R.string.cancel)) } }
        )
    }
}
