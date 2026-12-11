package com.jimz011apps.hki7.ui.screens

import com.jimz011apps.hki7.ui.components.HKISecretTextField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.NZB_DOWNLOADER_HYDRA
import com.jimz011apps.hki7.data.NZB_DOWNLOADER_NONE
import com.jimz011apps.hki7.data.NZB_DOWNLOADER_NZBGET
import com.jimz011apps.hki7.data.NZB_DOWNLOADER_SABNZBD
import com.jimz011apps.hki7.data.NzbHydraClient
import com.jimz011apps.hki7.data.NzbHydraConfig
import com.jimz011apps.hki7.data.NzbHydraStore
import com.jimz011apps.hki7.data.normalizeServiceUrl
import com.jimz011apps.hki7.data.clearNzbHydraSignIn
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.coroutines.launch
import com.jimz011apps.hki7.ui.components.ModernAlertDialog as AlertDialog

internal sealed interface TestState {
    data object Idle : TestState
    data object Running : TestState
    data class Ok(val detail: String) : TestState
    data class Failed(val message: String) : TestState
}

/** Settings › Connected apps row subtitle for NZBHydra. */
@Composable
internal fun nzbHydraConnectedAppsSubtitle(): String {
    val context = LocalContext.current
    val config by remember(context) { NzbHydraStore.configFlow(context) }.collectAsState(initial = NzbHydraConfig())
    return if (config.isConfigured) stringResource(R.string.connected_apps_nzbhydra_connected, config.url.removePrefix("http://").removePrefix("https://"))
    else stringResource(R.string.connected_apps_nzbhydra_subtitle)
}

/**
 * Settings › Connected apps › NZBHydra: Hydra's address and API key, and the downloader searches
 * are sent to. Sending hands the downloader Hydra's link, so the NZB never touches the phone.
 *
 * [panel] is the settings screen's own group surface, passed in so this page matches it.
 */
@Composable
internal fun NzbHydraSettingsContent(
    panel: @Composable (@Composable ColumnScope.() -> Unit) -> Unit,
    onOpenSearch: () -> Unit,
) {
    val context = LocalContext.current
    val appColors = LocalHKIAppColors.current
    val scope = rememberCoroutineScope()
    val saved by remember(context) { NzbHydraStore.configFlow(context) }.collectAsState(initial = null)

    var url by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(NZB_DOWNLOADER_NONE) }
    var dlUrl by remember { mutableStateOf("") }
    var dlKey by remember { mutableStateOf("") }
    var dlUser by remember { mutableStateOf("") }
    var dlPass by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var hydraUser by remember { mutableStateOf("") }
    var hydraPass by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(saved) {
        val s = saved ?: return@LaunchedEffect
        if (!loaded) {
            url = s.url; apiKey = s.apiKey; type = s.downloaderType; dlUrl = s.downloaderUrl
            dlKey = s.downloaderApiKey; dlUser = s.downloaderUsername; dlPass = s.downloaderPassword
            category = s.defaultCategory
            hydraUser = s.hydraUsername; hydraPass = s.hydraPassword
            loaded = true
        }
    }
    val draft = NzbHydraConfig(
        url = normalizeServiceUrl(url), apiKey = apiKey.trim(), downloaderType = type,
        downloaderUrl = normalizeServiceUrl(dlUrl), downloaderApiKey = dlKey.trim(),
        downloaderUsername = dlUser.trim(), downloaderPassword = dlPass, defaultCategory = category.trim(),
        hydraUsername = hydraUser.trim(), hydraPassword = hydraPass
    )
    var hydraTest by remember { mutableStateOf<TestState>(TestState.Idle) }
    var dlTest by remember { mutableStateOf<TestState>(TestState.Idle) }
    var categories by remember { mutableStateOf<List<String>>(emptyList()) }
    var savedNote by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    val dirty = saved != null && draft != saved

    SettingsInfoCard(
        icon = "mdi:magnify-scan",
        text = stringResource(R.string.nzbhydra_settings_intro)
    )

    panel {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.nzbhydra_settings_server), color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = url, onValueChange = { url = it; hydraTest = TestState.Idle },
                label = { Text(stringResource(R.string.nzbhydra_settings_url)) },
                placeholder = { Text("http://192.168.1.10:5076") },
                singleLine = true, modifier = Modifier.fillMaxWidth(), shape = itemCornerShape(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
            )
            SecretField(apiKey, { apiKey = it; hydraTest = TestState.Idle }, stringResource(R.string.nzbhydra_settings_api_key))
            Text(stringResource(R.string.nzbhydra_settings_api_key_hint), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
            TestRow(hydraTest, enabled = draft.isConfigured) {
                hydraTest = TestState.Running
                scope.launch {
                    hydraTest = runCatching { NzbHydraClient(draft).testHydra() }
                        .fold({ TestState.Ok(it) }, { TestState.Failed(it.message ?: it.javaClass.simpleName) })
                }
            }
        }
    }

    panel {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.nzbhydra_settings_downloader), color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.nzbhydra_settings_downloader_hint), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    NZB_DOWNLOADER_NONE to stringResource(R.string.nzbhydra_downloader_none),
                    NZB_DOWNLOADER_HYDRA to stringResource(R.string.nzbhydra_downloader_hydra),
                    NZB_DOWNLOADER_SABNZBD to "SABnzbd",
                    NZB_DOWNLOADER_NZBGET to "NZBGet"
                ).forEach { (key, label) ->
                    FilterChip(selected = type == key, onClick = { type = key; dlTest = TestState.Idle; categories = emptyList() }, label = { Text(label, maxLines = 1, softWrap = false) })
                }
            }
            if (type == NZB_DOWNLOADER_HYDRA) {
                Text(stringResource(R.string.nzbhydra_downloader_hydra_hint), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
                // Hydra behind a single sign-on proxy (OIDC and the like): its internal API only
                // answers a browser session, so sign in once in a WebView and reuse its cookies.
                var signingIn by remember { mutableStateOf(false) }
                Text(stringResource(R.string.nzbhydra_sign_in_hint), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { signingIn = true }, enabled = draft.url.isNotBlank()) {
                        Text(stringResource(R.string.nzbhydra_sign_in))
                    }
                    TextButton(
                        onClick = { clearNzbHydraSignIn(draft.url); signingIn = false; dlTest = TestState.Idle },
                        enabled = draft.url.isNotBlank()
                    ) { Text(stringResource(R.string.nzbhydra_sign_out)) }
                }
                if (signingIn) ServiceSignInPage(draft.url, stringResource(R.string.nzbhydra_sign_in)) {
                    signingIn = false
                    if (draft.hasDownloader) {
                        dlTest = TestState.Running
                        scope.launch {
                            dlTest = runCatching { NzbHydraClient(draft).testDownloader() }
                                .fold({ TestState.Ok(it) }, { TestState.Failed(it.message ?: it.javaClass.simpleName) })
                        }
                    }
                }
                OutlinedTextField(
                    value = hydraUser, onValueChange = { hydraUser = it; dlTest = TestState.Idle },
                    label = { Text(stringResource(R.string.nzbhydra_settings_hydra_username)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), shape = itemCornerShape()
                )
                SecretField(hydraPass, { hydraPass = it; dlTest = TestState.Idle }, stringResource(R.string.nzbhydra_settings_password))
                TestRow(dlTest, enabled = draft.hasDownloader) {
                    dlTest = TestState.Running
                    scope.launch {
                        dlTest = runCatching { NzbHydraClient(draft).testDownloader() }
                            .fold({ TestState.Ok(it) }, { TestState.Failed(it.message ?: it.javaClass.simpleName) })
                    }
                }
            } else if (type != NZB_DOWNLOADER_NONE) {
                OutlinedTextField(
                    value = dlUrl, onValueChange = { dlUrl = it; dlTest = TestState.Idle },
                    label = { Text(stringResource(R.string.nzbhydra_settings_downloader_url)) },
                    placeholder = { Text(if (type == NZB_DOWNLOADER_SABNZBD) "http://192.168.1.10:8080" else "http://192.168.1.10:6789") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), shape = itemCornerShape(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
                if (type == NZB_DOWNLOADER_SABNZBD) {
                    SecretField(dlKey, { dlKey = it; dlTest = TestState.Idle }, stringResource(R.string.nzbhydra_settings_api_key))
                } else {
                    OutlinedTextField(
                        value = dlUser, onValueChange = { dlUser = it; dlTest = TestState.Idle },
                        label = { Text(stringResource(R.string.nzbhydra_settings_username)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(), shape = itemCornerShape()
                    )
                    SecretField(dlPass, { dlPass = it; dlTest = TestState.Idle }, stringResource(R.string.nzbhydra_settings_password))
                }
                OutlinedTextField(
                    value = category, onValueChange = { category = it },
                    label = { Text(stringResource(R.string.nzbhydra_settings_category)) },
                    placeholder = { Text(stringResource(R.string.nzbhydra_settings_category_hint)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), shape = itemCornerShape()
                )
                if (categories.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            categories.forEach { c -> FilterChip(selected = category == c, onClick = { category = if (category == c) "" else c }, label = { Text(c) }) }
                        }
                    }
                }
                TestRow(dlTest, enabled = draft.hasDownloader) {
                    dlTest = TestState.Running
                    scope.launch {
                        val client = NzbHydraClient(draft)
                        dlTest = runCatching { client.testDownloader() }
                            .fold({ TestState.Ok(it) }, { TestState.Failed(it.message ?: it.javaClass.simpleName) })
                        if (dlTest is TestState.Ok) categories = runCatching { client.downloaderCategories() }.getOrDefault(emptyList())
                    }
                }
            }
        }
    }

    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = {
                scope.launch {
                    NzbHydraStore.save(context, draft)
                    savedNote = true
                }
            },
            enabled = draft.isConfigured && (dirty || saved?.isConfigured != true),
            modifier = Modifier.weight(1f)
        ) { Text(stringResource(R.string.nzbhydra_settings_save)) }
        if (saved?.isConfigured == true) {
            OutlinedButton(onClick = onOpenSearch, modifier = Modifier.weight(1f)) {
                MdiIcon("mdi:magnify", size = 18.dp)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.nzbhydra_settings_open_search))
            }
        }
    }
    if (savedNote && !dirty) {
        Text(stringResource(R.string.nzbhydra_settings_saved), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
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
            text = { Text(stringResource(R.string.nzbhydra_settings_disconnect_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisconnect = false
                    scope.launch {
                        NzbHydraStore.clear(context)
                        url = ""; apiKey = ""; type = NZB_DOWNLOADER_NONE; dlUrl = ""; dlKey = ""; dlUser = ""; dlPass = ""; category = ""
                        hydraUser = ""; hydraPass = ""
                        hydraTest = TestState.Idle; dlTest = TestState.Idle; categories = emptyList(); savedNote = false
                    }
                }) { Text(stringResource(R.string.nzbhydra_settings_disconnect), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text(stringResource(android.R.string.cancel)) } }
        )
    }
}

/**
 * A service's own web page, full screen, for signing in through whatever login sits in front of
 * it (Authentik and other OIDC proxies). Full screen rather than inside the settings dialog:
 * login pages need the room, and a WebView inside a scrolling dialog can lay out as a blank box.
 * The session cookies stay in the app's CookieManager, where the service's client reads them.
 */
@android.annotation.SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun ServiceSignInPage(url: String, title: String, onDone: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    var webView by remember { mutableStateOf<android.webkit.WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    val finish by androidx.compose.runtime.rememberUpdatedState(onDone)
    androidx.compose.runtime.DisposableEffect(Unit) {
        com.jimz011apps.hki7.data.SsoSignIn.opened()
        onDispose {
            android.webkit.CookieManager.getInstance().flush()
            com.jimz011apps.hki7.data.SsoSignIn.closed()
        }
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDone,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxSize(),
            color = appColors.background
        ) {
            Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { val w = webView; if (w != null && w.canGoBack()) w.goBack() else onDone() }) {
                        MdiIcon("mdi:arrow-left", size = 22.dp, tint = appColors.onSurface)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(title, color = appColors.onSurface, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(url.removePrefix("https://").removePrefix("http://"), color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                    IconButton(onClick = { webView?.reload() }) { MdiIcon("mdi:refresh", size = 22.dp, tint = appColors.onSurface) }
                    Button(onClick = onDone, modifier = Modifier.padding(end = 8.dp)) { Text(stringResource(R.string.nzbhydra_sign_in_done)) }
                }
                if (loading) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { ctx ->
                        android.webkit.WebView(ctx).apply {
                            layoutParams = android.view.ViewGroup.LayoutParams(
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.loadWithOverviewMode = true
                            settings.useWideViewPort = true
                            val target = url
                            android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webViewClient = object : android.webkit.WebViewClient() {
                                override fun onPageStarted(view: android.webkit.WebView?, url: String?, favicon: android.graphics.Bitmap?) { loading = true }
                                // The login page was shown; landing back on the service after it means signed in.
                                private var sawLogin = false
                                override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                                    loading = false
                                    android.webkit.CookieManager.getInstance().flush()
                                    val onService = isServicePage(url, target)
                                    if (!onService) sawLogin = true else if (sawLogin) finish()
                                }
                            }
                            loadUrl(url)
                            webView = this
                        }
                    },
                    onRelease = { view ->
                        android.webkit.CookieManager.getInstance().flush()
                        view.destroy()
                    },
                    modifier = Modifier.fillMaxWidth().weight(1f)
                )
            }
        }
        androidx.activity.compose.BackHandler {
            val w = webView
            if (w != null && w.canGoBack()) w.goBack() else onDone()
        }
    }
}

/** Whether [page] belongs to the service at [service] rather than to the login in front of it. */
private fun isServicePage(page: String?, service: String): Boolean {
    val at = page?.let(android.net.Uri::parse) ?: return false
    val path = at.path.orEmpty()
    return at.host == android.net.Uri.parse(service).host &&
        !path.contains("outpost.goauthentik.io") && !path.contains("/if/flow/") && !path.contains("/oauth2/")
}

@Composable
internal fun SettingsInfoCard(icon: String, text: String) {
    val appColors = LocalHKIAppColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MdiIcon(icon, size = 20.dp, tint = appColors.onMuted)
        Text(text, color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun SecretField(value: String, onChange: (String) -> Unit, label: String) {
    var visible by remember { mutableStateOf(false) }
    HKISecretTextField(
        value = value, onValueChange = onChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(), shape = itemCornerShape(),
        visible = visible,
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = null)
            }
        }
    )
}

@Composable
internal fun TestRow(state: TestState, enabled: Boolean, onTest: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = onTest, enabled = enabled && state != TestState.Running) {
            if (state == TestState.Running) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            else Text(stringResource(R.string.nzbhydra_settings_test))
        }
        when (state) {
            is TestState.Ok -> Row(verticalAlignment = Alignment.CenterVertically) {
                MdiIcon("mdi:check-circle", size = 18.dp, tint = Color(0xFF34C759))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.nzbhydra_settings_test_ok, state.detail), color = appColors.onSurface, style = MaterialTheme.typography.bodySmall)
            }
            is TestState.Failed -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                MdiIcon("mdi:alert-circle", size = 18.dp, tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(6.dp))
                Text(state.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            else -> Unit
        }
    }
}
