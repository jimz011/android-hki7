package com.jimz011apps.hki7.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.util.Log
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.jimz011apps.hki7.BuildConfig
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.HKIHouse3dConfig
import com.jimz011apps.hki7.data.HOUSE_3D_PAGE_KEY
import com.jimz011apps.hki7.data.House3dPage
import com.jimz011apps.hki7.data.house3dConfigOf
import com.jimz011apps.hki7.data.house3dHtml
import com.jimz011apps.hki7.data.house3dOptions
import com.jimz011apps.hki7.data.house3dScriptUrl
import com.jimz011apps.hki7.data.house3dServiceCall
import com.jimz011apps.hki7.data.house3dStatesScript
import com.jimz011apps.hki7.data.isDemoServerUrl
import com.jimz011apps.hki7.data.webOriginOf
import com.jimz011apps.hki7.data.withCacheKey
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.components.EntityMoreInfoDialog
import com.jimz011apps.hki7.ui.components.HKIPage
import com.jimz011apps.hki7.ui.components.LocalMediaPlayerBarInset
import com.jimz011apps.hki7.ui.components.LocalPageOnScreen
import com.jimz011apps.hki7.ui.components.ModernAlertDialog
import com.jimz011apps.hki7.ui.components.SettingsGroup
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Locale
import java.util.UUID

private const val TAG = "House3d"
private const val BRIDGE = "HKI7House3d"
const val HOUSE_3D_GUIDE_URL = "https://jimz011.github.io/android-hki7/guide/3d-home/"

/** How often changed entity states are handed to the model at most. */
private const val STATE_INTERVAL_MS = 250L

/** One cache key per app start: a script updated on the server shows after a restart or a reload. */
private val processCacheKey = System.currentTimeMillis()

private data class House3dFailure(val reason: String, val detail: String)

/** The 3D home view: a custom card with a model of the house, with the live states behind it. */
@Composable
fun House3dScreen(viewModel: MainViewModel, onBack: (() -> Unit)? = null) {
    val pageConfigs by viewModel.pageConfigsMapping.collectAsState()
    val currentUrl by viewModel.currentUrl.collectAsState()
    val aestheticsOnly by viewModel.aestheticsOnlyEditing.collectAsState()
    val config = house3dConfigOf(pageConfigs)
    var showSetup by remember { mutableStateOf(false) }
    var reloads by rememberSaveable { mutableIntStateOf(0) }
    var moreInfo by remember { mutableStateOf<String?>(null) }

    // The pager keeps the neighbouring tabs composed. A 3D scene is too much to build for a page
    // nobody opened, so it waits for the first visit and then stays until the page is dropped.
    val onScreen = LocalPageOnScreen.current
    var visited by remember { mutableStateOf(false) }
    LaunchedEffect(onScreen) { if (onScreen) visited = true }

    val settingsTitle = stringResource(R.string.house3d_model)
    HKIPage(
        viewModel = viewModel,
        title = stringResource(R.string.house3d_title),
        pageKey = HOUSE_3D_PAGE_KEY,
        pageSettingsTitle = stringResource(R.string.house3d_settings),
        extraPageSettingsSection = if (aestheticsOnly) null else settingsTitle to { _ ->
            SettingsGroup {
                House3dSettings(
                    config = config,
                    onSave = { viewModel.updateHouse3dConfig(it) },
                    saveOnLeave = true,
                    onReload = if (config.isConfigured) ({ reloads++ }) else null
                )
            }
        },
        showBadgeBar = false,
        compactHeader = !config.largeHeader,
        onBack = onBack
    ) {
        // Clear of the floating navigation bar and the mini player: models have buttons at the bottom.
        Box(Modifier.fillMaxSize().padding(bottom = 88.dp + LocalMediaPlayerBarInset.current)) {
            val origin = when {
                // The demo home has no address of its own to serve files from.
                isDemoServerUrl(currentUrl) -> webOriginOf(config.script)
                else -> webOriginOf(currentUrl)
            }
            val script = origin?.let { house3dScriptUrl(it, config.script) }
            when {
                !config.isConfigured -> House3dNotice(
                    title = stringResource(R.string.house3d_empty_title),
                    body = stringResource(R.string.house3d_empty_body),
                    action = stringResource(R.string.house3d_setup).takeIf { !aestheticsOnly },
                    onAction = { showSetup = true }
                )
                origin == null || script == null -> House3dNotice(
                    title = stringResource(R.string.house3d_error_title),
                    body = stringResource(R.string.house3d_error_script),
                    action = stringResource(R.string.house3d_setup).takeIf { !aestheticsOnly },
                    onAction = { showSetup = true }
                )
                visited -> key(origin, script, config.element, config.options, reloads) {
                    House3dModel(
                        viewModel = viewModel,
                        origin = origin,
                        scriptUrl = withCacheKey(script, processCacheKey + reloads),
                        config = config,
                        fresh = reloads > 0,
                        active = onScreen,
                        onMoreInfo = { moreInfo = it },
                        onReload = { reloads++ }
                    )
                }
            }
        }
    }

    if (showSetup) House3dSetupDialog(viewModel) { showSetup = false }
    moreInfo?.let { id -> House3dMoreInfo(id, viewModel) { moreInfo = null } }
}

@Composable
private fun House3dMoreInfo(entityId: String, viewModel: MainViewModel, onDismiss: () -> Unit) {
    val entities by viewModel.entities.collectAsState()
    val entity = entities.firstOrNull { it.entity_id == entityId }
    if (entity == null) LaunchedEffect(entityId) { onDismiss() }
    else EntityMoreInfoDialog(entity, viewModel, onDismiss)
}

@Composable
private fun House3dNotice(title: String, body: String, action: String?, detail: String? = null, onAction: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        HomelabIconBadge("mdi:home-floor-3", MaterialTheme.colorScheme.primary, 64.dp)
        Spacer(Modifier.height(16.dp))
        Text(title, color = appColors.onSurface, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, color = appColors.onMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        detail?.takeIf(String::isNotBlank)?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(16.dp))
        if (action != null) Button(onClick = onAction) { Text(action) }
        House3dGuideButton()
    }
}

@Composable
private fun House3dGuideButton() {
    val uriHandler = LocalUriHandler.current
    TextButton(onClick = { val _ = runCatching { uriHandler.openUri(HOUSE_3D_GUIDE_URL) } }) {
        Text(stringResource(R.string.house3d_guide))
    }
}

/** Messages from the hosting page. Runs on a WebView thread, so it only checks and hands over. */
private class House3dBridge(
    private val webView: WebView,
    private val nonce: String,
    private val onMessage: (JsonObject) -> Unit,
) {
    // Called from JavaScript only (see the template in data/House3d.kt).
    @JavascriptInterface
    fun post(nonce: String?, message: String?) {
        // The interface is visible to every frame; only the hosting page knows this load's nonce.
        if (nonce != this.nonce || message == null) return
        val json = runCatching { Json.parseToJsonElement(message) as? JsonObject }.getOrNull() ?: return
        webView.post { onMessage(json) }
    }
}

private fun Color.toCssHex(): String = String.format(Locale.ROOT, "#%06x", toArgb() and 0xFFFFFF)

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
private fun House3dModel(
    viewModel: MainViewModel,
    origin: String,
    scriptUrl: String,
    config: HKIHouse3dConfig,
    fresh: Boolean,
    active: Boolean,
    onMoreInfo: (String) -> Unit,
    onReload: () -> Unit,
) {
    val context = LocalContext.current
    val appColors = LocalHKIAppColors.current
    val accent = MaterialTheme.colorScheme.primary
    val scope = rememberCoroutineScope()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val running = active && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    var webView by remember { mutableStateOf<WebView?>(null) }
    var ready by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<House3dFailure?>(null) }
    val currentMoreInfo by rememberUpdatedState(onMoreInfo)
    // What the page already knows, so coming back to the tab only sends what changed meanwhile.
    val sent = remember { arrayOfNulls<Map<String, HAEntity>>(1) }

    failure?.let { problem ->
        House3dNotice(
            title = stringResource(R.string.house3d_error_title),
            body = stringResource(
                when (problem.reason) {
                    "script" -> R.string.house3d_error_script
                    "element" -> R.string.house3d_error_element
                    else -> R.string.house3d_error_card
                }
            ),
            action = stringResource(R.string.ui_try_again_042c862),
            detail = problem.detail,
            onAction = onReload
        )
        return
    }

    LaunchedEffect(webView, running) {
        val view = webView ?: return@LaunchedEffect
        if (running) view.onResume() else view.onPause()
    }
    LaunchedEffect(webView, ready, running) {
        val view = webView ?: return@LaunchedEffect
        if (!ready || !running) return@LaunchedEffect
        viewModel.entities.collect { list ->
            val (states, script) = withContext(Dispatchers.Default) {
                val states = list.associateBy { it.entity_id }
                states to house3dStatesScript(sent[0], states)
            }
            if (script != null) {
                view.evaluateJavascript(script, null)
                sent[0] = states
                delay(STATE_INTERVAL_MS)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
                val view = WebView(ctx).apply {
                    // Without this the view measures as "wrap content" and 100% heights become 0.
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setBackgroundColor(appColors.background.toArgb())
                    overScrollMode = WebView.OVER_SCROLL_NEVER
                    isFocusable = false
                    isFocusableInTouchMode = false
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    CookieManager.getInstance().setAcceptCookie(true)
                    if (fresh) clearCache(true)
                    // A finger on the model turns the model, not the page of the app under it.
                    setOnTouchListener { v, event ->
                        if (event.actionMasked == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
                        false
                    }
                    val nonce = UUID.randomUUID().toString()
                    addJavascriptInterface(
                        House3dBridge(this, nonce) { message ->
                            fun text(key: String) = (message[key] as? JsonPrimitive)?.contentOrNull
                            when (text("type")) {
                                "ready" -> ready = true
                                "shown" -> shown = true
                                "error" -> failure = House3dFailure(text("reason").orEmpty(), text("detail").orEmpty())
                                "more-info" -> text("entityId")?.let { currentMoreInfo(it) }
                                "message" -> text("message")?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                                "service" -> {
                                    val id = text("id")?.toIntOrNull()
                                    val call = house3dServiceCall(message)
                                    scope.launch {
                                        val error = try {
                                            if (call == null) "Invalid action"
                                            else {
                                                viewModel.callServiceRawAwait(call.domain, call.service, call.data)
                                                null
                                            }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            e.message ?: e.javaClass.simpleName
                                        }
                                        val answer = error?.let { JsonPrimitive(it).toString() } ?: "null"
                                        if (id != null) webView?.evaluateJavascript("window.__hki7.result($id,$answer)", null)
                                    }
                                }
                            }
                        },
                        BRIDGE
                    )
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(message: ConsoleMessage?): Boolean {
                            if (message?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                Log.w(TAG, "${message.message()} (line ${message.lineNumber()})")
                            }
                            return true
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        // The model stays put; a link in it opens in the browser.
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val url = request?.url ?: return true
                            if (!request.isForMainFrame) return false
                            if (request.hasGesture() && webOriginOf(url.toString()) != null) {
                                val _ = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url)) }
                            }
                            return true
                        }

                        // A heavy model can run the renderer out of memory. Unhandled, that ends the app.
                        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                            failure = House3dFailure("memory", "")
                            return true
                        }
                    }
                    // Loaded under the server's own address, so the card's files, pictures and sign-in
                    // cookies work the way they do in Home Assistant. No access token is handed over.
                    loadDataWithBaseURL(
                        "$origin/",
                        house3dHtml(
                            House3dPage(
                                origin = origin,
                                scriptUrl = scriptUrl,
                                element = config.element,
                                options = house3dOptions(config.options) ?: JsonObject(emptyMap()),
                                language = Locale.getDefault().toLanguageTag(),
                                dark = appColors.background.luminance() < 0.5f,
                                background = appColors.background.toCssHex(),
                                surface = appColors.surface.copy(alpha = 1f).toCssHex(),
                                text = appColors.onSurface.toCssHex(),
                                mutedText = appColors.onMuted.toCssHex(),
                                accent = accent.toCssHex(),
                                nonce = nonce
                            )
                        ),
                        "text/html", "utf-8", null
                    )
                }
                webView = view
                // Touch works without focus, and focus does harm here. Replacing or removing the
                // focused view made Compose look for a new one in the middle of a layout pass: the
                // app crashed ("LayoutNode should be attached to an owner"). And when a dialog closed
                // after a key press, focus went looking through this view and ended on the
                // neighbouring tab, which the pager then scrolled to.
                FrameLayout(ctx).apply {
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    isFocusable = false
                    addView(view)
                }
            },
            onRelease = { container ->
                val view = container.getChildAt(0) as? WebView ?: return@AndroidView
                container.removeAllViews()
                if (webView === view) webView = null
                view.stopLoading()
                view.removeJavascriptInterface(BRIDGE)
                view.destroy()
            }
        )
        if (!shown) CircularProgressIndicator(Modifier.align(Alignment.Center))
    }
}

/**
 * The model's address and options. The setup dialog has a Save button; with [saveOnLeave] the
 * edits are kept when the section closes instead, because the page settings around it already have
 * a Save button of their own, and two would leave people guessing which one counts.
 */
@Composable
fun House3dSettings(
    config: HKIHouse3dConfig,
    onSave: (HKIHouse3dConfig) -> Unit,
    saveOnLeave: Boolean = false,
    onReload: (() -> Unit)? = null,
) {
    val appColors = LocalHKIAppColors.current
    var script by remember(config) { mutableStateOf(config.script) }
    var element by remember(config) { mutableStateOf(config.element) }
    var options by remember(config) { mutableStateOf(config.options) }
    var largeHeader by remember(config) { mutableStateOf(config.largeHeader) }
    val optionsValid = remember(options) { house3dOptions(options) != null }
    val edited = config.copy(script = script.trim(), element = element.trim(), options = options.trim(), largeHeader = largeHeader)
    val changed = optionsValid && edited != config
    if (saveOnLeave) {
        val leave by rememberUpdatedState { if (changed) onSave(edited) }
        DisposableEffect(Unit) { onDispose { leave() } }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.house3d_model_hint), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(
            value = script,
            onValueChange = { script = it },
            label = { Text(stringResource(R.string.house3d_script)) },
            placeholder = { Text("/local/hki-3d-home.js") },
            singleLine = true,
            shape = itemCornerShape(),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = options,
            onValueChange = { options = it },
            label = { Text(stringResource(R.string.house3d_options)) },
            placeholder = { Text("{\"model\": \"/local/home.glb\"}") },
            supportingText = {
                Text(stringResource(if (optionsValid) R.string.house3d_options_hint else R.string.house3d_options_invalid))
            },
            isError = !optionsValid,
            minLines = 2,
            maxLines = 10,
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            shape = itemCornerShape(),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = element,
            onValueChange = { element = it },
            label = { Text(stringResource(R.string.house3d_element)) },
            supportingText = { Text(stringResource(R.string.house3d_element_hint)) },
            singleLine = true,
            shape = itemCornerShape(),
            modifier = Modifier.fillMaxWidth()
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.house3d_large_header), color = appColors.onSurface, style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.house3d_large_header_hint), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = largeHeader, onCheckedChange = { largeHeader = it })
        }
        if (!saveOnLeave) Button(
            onClick = { onSave(edited) },
            enabled = changed,
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.dlg_save)) }
        if (onReload != null) OutlinedButton(
            onClick = {
                if (changed) onSave(edited)
                onReload()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.house3d_reload))
        }
        House3dGuideButton()
    }
}

/** The same settings outside the view itself: from Navigation Bar settings and the empty view. */
@Composable
fun House3dSetupDialog(viewModel: MainViewModel, onDismiss: () -> Unit) {
    val pageConfigs by viewModel.pageConfigsMapping.collectAsState()
    ModernAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.house3d_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                House3dSettings(house3dConfigOf(pageConfigs), onSave = { viewModel.updateHouse3dConfig(it); onDismiss() })
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_close_bbfa773)) } }
    )
}
