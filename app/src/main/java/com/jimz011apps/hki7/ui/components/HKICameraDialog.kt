@file:Suppress("UnusedBoxWithConstraintsScope", "SetJavaScriptEnabled")

package com.jimz011apps.hki7.ui.components

import com.jimz011apps.hki7.R

import androidx.compose.ui.res.stringResource

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.ui.MainViewModel
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

internal data class CameraFullscreenRequest(
    val title: String,
    val imageUrl: String?,
    val liveWebUrl: String?,
    val authToken: String?,
    val onPrevious: (() -> Unit)?,
    val onNext: (() -> Unit)?,
    val positionText: String?,
    val onClosed: () -> Unit
)

internal val LocalCameraFullscreenLauncher =
    staticCompositionLocalOf<((CameraFullscreenRequest) -> Unit)?> { null }

@Composable
fun HKICameraDialog(
    title: String,
    imageUrl: String?,
    liveWebUrl: String? = null,
    authToken: String? = null,
    statusText: String? = null,
    entity: HAEntity? = null,
    viewModel: MainViewModel? = null,
    onPrevious: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
    positionText: String? = null,
    onDismiss: () -> Unit
) {
    // A UniFi Protect camera gets Protect's own dialog, wherever it is opened from.
    val protect = viewModel?.let { com.jimz011apps.hki7.ui.screens.rememberProtectCamera(entity, it) }
    if (protect != null) {
        com.jimz011apps.hki7.ui.screens.ProtectCameraDialog(protect, viewModel, onPrevious, onNext, onDismiss)
        return
    }
    val appColors = LocalHKIAppColors.current
    var isFullscreen by rememberSaveable { mutableStateOf(false) }
    val fullscreenLauncher = LocalCameraFullscreenLauncher.current
    // Pause the live stream while backgrounded; destroyed via onRelease when the dialog closes.
    var streamWebView by remember { mutableStateOf<WebView?>(null) }
    WebViewLifecyclePause { streamWebView }
    // Refresh intervals belong to cards only. Dialog and fullscreen viewers always receive the
    // same live source and never run a snapshot refresh loop.
    val resolvedModel = imageUrl

    LaunchedEffect(
        isFullscreen,
        fullscreenLauncher,
        title,
        resolvedModel,
        liveWebUrl,
        authToken,
        onPrevious,
        onNext,
        positionText
    ) {
        if (isFullscreen && fullscreenLauncher != null) {
            fullscreenLauncher(
                CameraFullscreenRequest(
                    title = title,
                    imageUrl = resolvedModel,
                    liveWebUrl = liveWebUrl,
                    authToken = authToken,
                    onPrevious = onPrevious,
                    onNext = onNext,
                    positionText = positionText,
                    onClosed = { isFullscreen = false }
                )
            )
        }
    }

    if (isFullscreen) {
        // MainApp owns the fullscreen window so a screen/dialog re-layout during rotation cannot
        // dispose it. Keep the local fallback for isolated previews and alternate hosts.
        if (fullscreenLauncher == null) {
            FullscreenCameraViewer(
                title = title,
                imageUrl = resolvedModel,
                liveWebUrl = liveWebUrl,
                authToken = authToken,
                onPrevious = onPrevious,
                onNext = onNext,
                positionText = positionText,
                onWebViewChanged = { streamWebView = it },
                onExitFullscreen = { isFullscreen = false }
            )
        }
        return
    }

    if (entity != null && viewModel != null) {
        HKIDialog(
            entity = entity,
            viewModel = viewModel,
            onDismiss = onDismiss,
            icon = Icons.Default.CameraAlt,
            titleOverride = title,
            statusText = statusText ?: if (imageUrl.isNullOrBlank()) {
                stringResource(R.string.dlg_no_stream_available)
            } else {
                stringResource(R.string.dlg_live)
            },
            showHistoryButton = true
        ) {
            Box(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f),
                    shape = itemCornerShape(),
                    color = Color.Black
                ) {
                    CameraViewerWithFullscreenButton(
                        imageUrl = resolvedModel,
                        liveWebUrl = liveWebUrl,
                        authToken = authToken,
                        title = title,
                        onWebViewChanged = { streamWebView = it },
                        onFullscreen = { isFullscreen = true }
                    )
                }
            }
        }
        return
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Transparent)
                .clip(RoundedCornerShape(0.dp)),
            contentAlignment = Alignment.Center
        ) {
            val isPhone = maxWidth < 600.dp
            Card(
                modifier = Modifier
                    .fillMaxWidth(0.95f)
                    .fillMaxSize(if (isPhone) 0.78f else 0.85f)
                    .windowInsetsPadding(WindowInsets.statusBars),
                shape = RoundedCornerShape(32.dp),
                colors = CardDefaults.cardColors(
                    containerColor = appColors.elevated,
                    contentColor = appColors.onSurface
                )
            ) {
                Box(
                    modifier = Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.11f),
                                appColors.elevated,
                                appColors.elevated
                            )
                        )
                    )
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier.padding(24.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                modifier = Modifier.size(50.dp),
                                shape = RoundedCornerShape(17.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.CameraAlt, contentDescription = null, tint = appColors.onMuted)
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(title, style = MaterialTheme.typography.headlineSmall, color = appColors.onSurface, fontWeight = FontWeight.Bold)
                                Text(statusText ?: if (imageUrl.isNullOrBlank()) stringResource(R.string.dlg_no_stream_available) else stringResource(R.string.dlg_live), style = MaterialTheme.typography.bodySmall, color = appColors.onMuted)
                            }
                            DialogCloseButton(onClick = onDismiss)
                        }

                        Spacer(Modifier.height(8.dp))

                        Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(4f / 3f),
                                shape = itemCornerShape(),
                                color = Color.Black
                            ) {
                                CameraViewerWithFullscreenButton(
                                    resolvedModel,
                                    liveWebUrl,
                                    authToken,
                                    title,
                                    onWebViewChanged = { streamWebView = it },
                                    onFullscreen = { isFullscreen = true }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Motion-alert popup: only the live stream, fitted to the current screen and orientation. */
@Composable
@SuppressLint("SourceLockedOrientationActivity")
internal fun CameraAlertStreamOverlay(
    title: String,
    imageUrl: String?,
    liveWebUrl: String?,
    authToken: String?,
    onDismiss: () -> Unit,
) {
    val activity = LocalContext.current.findActivity()
    var streamWebView by remember { mutableStateOf<WebView?>(null) }
    WebViewLifecyclePause { streamWebView }
    val orientation = LocalConfiguration.current.orientation
    BackHandler(onBack = onDismiss)
    DisposableEffect(activity) {
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        key(orientation, imageUrl, liveWebUrl) {
            CameraViewer(
                imageUrl = imageUrl,
                liveWebUrl = liveWebUrl,
                authToken = authToken,
                title = title,
                onWebViewChanged = { streamWebView = it },
                fitToViewport = true,
                onTap = onDismiss,
            )
        }
    }
}

/**
 * Aggregated-camera dialog: shows every camera in the badge as swipeable pages with the same
 * animated slide + page-dot indicator as the covers/vacuum stacks, while each page keeps the full
 * live WebView stream and a fullscreen button (fullscreen paging via prev/next stays available too).
 */
@Composable
fun CameraStackDialog(
    cameras: List<HAEntity>,
    startIndex: Int = 0,
    currentUrl: String,
    authToken: String?,
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
) {
    if (cameras.isEmpty()) { onDismiss(); return }

    var page by remember(cameras.map { it.entity_id }) {
        mutableIntStateOf(startIndex.coerceIn(0, cameras.lastIndex))
    }
    var dragAmount by remember { mutableFloatStateOf(0f) }
    var isFullscreen by rememberSaveable { mutableStateOf(false) }
    val many = cameras.size > 1
    val n = cameras.size

    val cam = cameras[page.coerceIn(0, cameras.lastIndex)]
    val title = cam.friendlyName ?: cam.entity_id
    val protect = com.jimz011apps.hki7.ui.screens.rememberProtectCamera(cam, viewModel)
    if (protect != null) {
        com.jimz011apps.hki7.ui.screens.ProtectCameraDialog(
            protect, viewModel,
            onPrevious = if (many) ({ page = (page - 1 + n) % n }) else null,
            onNext = if (many) ({ page = (page + 1) % n }) else null,
            onDismiss = onDismiss
        )
        return
    }
    val fullscreenLauncher = LocalCameraFullscreenLauncher.current

    // Drive the app-owned fullscreen overlay off the current page, so prev/next in fullscreen swaps
    // the stream and the pager lands on the same camera when fullscreen closes.
    LaunchedEffect(isFullscreen, page, fullscreenLauncher) {
        if (isFullscreen && fullscreenLauncher != null) {
            val url = resolveEntityCameraUrl(cam, currentUrl, preferLive = true)
            fullscreenLauncher(
                CameraFullscreenRequest(
                    title = title,
                    imageUrl = buildCameraRefreshModel(url, 0, 0),
                    liveWebUrl = url,
                    authToken = authToken,
                    onPrevious = if (many) ({ page = (page - 1 + n) % n }) else null,
                    onNext = if (many) ({ page = (page + 1) % n }) else null,
                    positionText = if (many) "${page + 1}/$n" else null,
                    onClosed = { isFullscreen = false }
                )
            )
        }
    }
    // The app renders fullscreen above everything; hide the windowed dialog so two WebViews for the
    // same stream never run at once.
    if (isFullscreen && fullscreenLauncher != null) return

    HKIDialog(
        entity = cam,
        onDismiss = onDismiss,
        viewModel = viewModel,
        icon = Icons.Default.CameraAlt,
        titleOverride = title,
        statusText = if (many) {
            stringResource(R.string.dlg_camera_live_page, page + 1, n)
        } else {
            stringResource(R.string.dlg_live)
        },
        showHistoryButton = true,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(n) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (dragAmount > 80f && page > 0) page--
                            if (dragAmount < -80f && page < cameras.lastIndex) page++
                            dragAmount = 0f
                        },
                        onHorizontalDrag = { change, amount -> change.consume(); dragAmount += amount }
                    )
                },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AnimatedContent(
                targetState = page,
                transitionSpec = {
                    val dir = if (targetState > initialState) -1 else 1
                    (slideInHorizontally(tween(220)) { it * -dir } + fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(tween(220)) { it * dir } + fadeOut(tween(150)))
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                label = "camera_page"
            ) { pg ->
                val c = cameras[pg.coerceIn(0, cameras.lastIndex)]
                val url = resolveEntityCameraUrl(c, currentUrl, preferLive = true)
                Box(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f),
                        shape = itemCornerShape(),
                        color = Color.Black
                    ) {
                        CameraViewerWithFullscreenButton(
                            imageUrl = buildCameraRefreshModel(url, 0, 0),
                            liveWebUrl = url,
                            authToken = authToken,
                            title = c.friendlyName ?: c.entity_id,
                            onWebViewChanged = {},
                            onFullscreen = { page = pg; isFullscreen = true }
                        )
                    }
                }
            }

            if (many) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    cameras.indices.forEach { i ->
                        Box(
                            modifier = Modifier
                                .size(if (i == page) 8.dp else 6.dp)
                                .background(if (i == page) Color.White else Color.Gray, CircleShape)
                        )
                    }
                }
            }
        }
    }
}

@Composable
@SuppressLint("SourceLockedOrientationActivity")
internal fun CameraFullscreenHost(
    request: CameraFullscreenRequest?,
    onDismiss: () -> Unit
) {
    var streamWebView by remember { mutableStateOf<WebView?>(null) }
    WebViewLifecyclePause { streamWebView }
    if (request == null) return

    val activity = LocalContext.current.findActivity()
    // This host lives at MainApp level, above page dialogs and responsive screen content. Its
    // orientation permission therefore remains active while the fullscreen window is rebuilt.
    DisposableEffect(activity) {
        // FULL_USER (not FULL_SENSOR) honours the device's auto-rotate lock: with rotation locked
        // the fullscreen view stays put and the system offers its rotate-suggestion button, exactly
        // like Samsung's. With auto-rotate on it turns freely. Same setting the rest of the app uses.
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        }
    }

    FullscreenCameraViewer(
        title = request.title,
        imageUrl = request.imageUrl,
        liveWebUrl = request.liveWebUrl,
        authToken = request.authToken,
        onPrevious = request.onPrevious,
        onNext = request.onNext,
        positionText = request.positionText,
        onWebViewChanged = { streamWebView = it },
        onExitFullscreen = {
            request.onClosed()
            onDismiss()
        }
    )
}

/** A camera's live picture with a full-screen button, for dialogs that have more to show than that. */
@Composable
internal fun LiveCameraView(title: String, liveUrl: String?, authToken: String?, onFullscreen: () -> Unit) {
    var streamWebView by remember { mutableStateOf<WebView?>(null) }
    WebViewLifecyclePause { streamWebView }
    CameraViewerWithFullscreenButton(
        imageUrl = liveUrl, liveWebUrl = liveUrl, authToken = authToken, title = title,
        onWebViewChanged = { streamWebView = it }, onFullscreen = onFullscreen
    )
}

internal class CameraFullscreen(val isOpen: Boolean, val open: () -> Unit)

/** Full screen for a [LiveCameraView]; its dialog must leave the screen while [CameraFullscreen.isOpen]. */
@Composable
internal fun rememberCameraFullscreen(
    title: String,
    liveUrl: String?,
    authToken: String?,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?
): CameraFullscreen {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    val launcher = LocalCameraFullscreenLauncher.current
    LaunchedEffect(isOpen, launcher, title, liveUrl, authToken) {
        if (isOpen) launcher?.invoke(
            CameraFullscreenRequest(title, liveUrl, liveUrl, authToken, onPrevious, onNext, positionText = null, onClosed = { isOpen = false })
        )
    }
    if (isOpen && launcher == null) {
        FullscreenCameraViewer(title, liveUrl, liveUrl, authToken, onPrevious, onNext, null, onWebViewChanged = {}, onExitFullscreen = { isOpen = false })
    }
    return CameraFullscreen(isOpen) { isOpen = true }
}

@Composable
private fun CameraViewerWithFullscreenButton(
    imageUrl: String?,
    liveWebUrl: String?,
    authToken: String?,
    title: String,
    onWebViewChanged: (WebView?) -> Unit,
    onFullscreen: () -> Unit
) {
    Box(Modifier.fillMaxSize()) {
        CameraViewer(imageUrl, liveWebUrl, authToken, title, onWebViewChanged)
        IconButton(
            onClick = onFullscreen,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp)
                .background(Color.Black.copy(alpha = 0.68f), CircleShape)
                .size(48.dp)
        ) {
            Icon(Icons.Default.Fullscreen, contentDescription = stringResource(R.string.dlg_open_camera_full_screen), tint = Color.White)
        }
    }
}

@Composable
private fun FullscreenCameraViewer(
    title: String,
    imageUrl: String?,
    liveWebUrl: String?,
    authToken: String?,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    positionText: String?,
    onWebViewChanged: (WebView?) -> Unit,
    onExitFullscreen: () -> Unit
) {
    var isLoading by remember { mutableStateOf(true) }
    var zoom by remember(imageUrl, liveWebUrl) { mutableFloatStateOf(1f) }
    val orientation = LocalConfiguration.current.orientation
    var controlsVisible by remember { mutableStateOf(true) }
    var controlsTimeoutKey by remember { mutableIntStateOf(0) }
    val isLive = !liveWebUrl.isNullOrBlank()

    fun revealControls() {
        controlsVisible = true
        controlsTimeoutKey += 1
    }

    LaunchedEffect(imageUrl, liveWebUrl) {
        isLoading = true
        revealControls()
        // Live MJPEG responses never finish by design, and some WebView builds never emit a
        // reliable commit callback for them. Never leave a permanent spinner over valid video.
        delay(2_000.milliseconds)
        isLoading = false
    }
    LaunchedEffect(orientation) {
        // A portrait zoom/pan must never carry into a differently shaped landscape viewport.
        zoom = 1f
    }
    LaunchedEffect(controlsVisible, controlsTimeoutKey, isLoading) {
        if (controlsVisible && !isLoading) {
            delay(3_500.milliseconds)
            controlsVisible = false
        }
    }
    Dialog(
        // Some Android builds send a dismiss request while rebuilding a Dialog for a rotation.
        // Fullscreen exits only through BackHandler or the explicit close button below.
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val hostView = LocalView.current
        val dialogWindow = (hostView.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow) {
            val insetsController = dialogWindow?.let { WindowCompat.getInsetsController(it, hostView) }
            insetsController?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController?.hide(WindowInsetsCompat.Type.systemBars())
            onDispose { insetsController?.show(WindowInsetsCompat.Type.systemBars()) }
        }
        BackHandler(onBack = onExitFullscreen)

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            // Recreate only the media renderer after rotation. The surrounding fullscreen dialog
            // and controls remain alive, while WebView calculates a fresh viewport for the stream.
            key(orientation, imageUrl, liveWebUrl) {
                CameraViewer(
                    imageUrl = imageUrl,
                    liveWebUrl = liveWebUrl,
                    authToken = authToken,
                    title = title,
                    onWebViewChanged = onWebViewChanged,
                    fitToViewport = true,
                    // Live streams are zoomable too now, so the zoom slider drives both renderers.
                    controlledScale = zoom,
                    onScaleChanged = { zoom = it },
                    onLoadingChanged = { isLoading = it },
                    onTap = {
                        if (controlsVisible) controlsVisible = false else revealControls()
                    }
                )
            }

            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(44.dp),
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.2f)
                )
            }

            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(220)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(104.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)
                                )
                            )
                    ) {
                        Text(
                            title,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(horizontal = 22.dp, vertical = 20.dp),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1
                        )
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(if (isLive) 108.dp else 164.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                                )
                            )
                    )

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 12.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        if (!isLive) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Default.ZoomOut,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.78f),
                                    modifier = Modifier.size(20.dp)
                                )
                                HKIStandardSlider(
                                    value = zoom,
                                    onValueChange = {
                                        zoom = it
                                        revealControls()
                                    },
                                    onValueChangeFinished = ::revealControls,
                                    valueRange = 1f..4f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color.White,
                                        activeTrackColor = Color.White,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                                    ),
                                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                                )
                                Text(
                                    stringResource(R.string.dlg_zoom_multiplier, ((zoom * 10).roundToInt() / 10f)),
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.width(42.dp)
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (onPrevious != null) {
                                IconButton(
                                    onClick = {
                                        onPrevious()
                                        revealControls()
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Default.SkipPrevious, contentDescription = stringResource(R.string.dlg_previous_camera), tint = Color.White)
                                }
                            }
                            if (onNext != null) {
                                IconButton(
                                    onClick = {
                                        onNext()
                                        revealControls()
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Default.SkipNext, contentDescription = stringResource(R.string.dlg_next_camera), tint = Color.White)
                                }
                            }

                            Row(
                                modifier = Modifier.weight(1f).padding(start = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isLive) {
                                    Box(Modifier.size(7.dp).background(Color(0xFFEF5350), CircleShape))
                                    Spacer(Modifier.width(7.dp))
                                }
                                Text(
                                    if (isLive) stringResource(R.string.dlg_live_uppercase) else stringResource(R.string.dlg_snapshot),
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium
                                )
                                positionText?.let {
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        it,
                                        color = Color.White.copy(alpha = 0.68f),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }

                            IconButton(
                                onClick = onExitFullscreen,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Default.FullscreenExit,
                                    contentDescription = stringResource(R.string.dlg_exit_full_screen),
                                    tint = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Shared pinch-zoom / pan wrapper so a live stream zooms exactly like a snapshot. The transform is
 * a Compose [graphicsLayer] rather than native WebView zoom: the fit-to-viewport fullscreen layout
 * pins the document (`user-scalable=no`, `overflow:hidden`), so native zoom cannot work there at all.
 *
 * The gesture layer sits *on top* of the content. That matters for the live branch: an interop
 * AndroidView (WebView) would otherwise swallow the touches before Compose ever saw the pinch.
 */
@Composable
private fun CameraZoomContainer(
    resetKey: Any?,
    controlledScale: Float?,
    onScaleChanged: ((Float) -> Unit)?,
    onTap: () -> Unit,
    content: @Composable () -> Unit
) {
    var scale by remember(resetKey) { mutableFloatStateOf(1f) }
    var offsetX by remember(resetKey) { mutableFloatStateOf(0f) }
    var offsetY by remember(resetKey) { mutableFloatStateOf(0f) }
    val currentOnTap by rememberUpdatedState(onTap)
    LaunchedEffect(controlledScale) {
        controlledScale?.let {
            scale = it.coerceIn(1f, 4f)
            if (scale == 1f) {
                offsetX = 0f
                offsetY = 0f
            }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offsetX,
                    translationY = offsetY
                )
        ) { content() }

        Box(
            Modifier
                .matchParentSize()
                .pointerInput(resetKey) { detectTapGestures(onTap = { currentOnTap() }) }
                .pointerInput(resetKey) {
                    awaitEachGesture {
                        var pinching = false
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } > 1) pinching = true
                            if (pinching || scale > 1f) {
                                scale = (scale * event.calculateZoom()).coerceIn(1f, 4f)
                                onScaleChanged?.invoke(scale)
                                if (scale == 1f) {
                                    offsetX = 0f
                                    offsetY = 0f
                                } else {
                                    val pan = event.calculatePan()
                                    offsetX += pan.x
                                    offsetY += pan.y
                                }
                                // Consume every change, not just moved ones: a surrounding
                                // scrollable that already began dragging keeps consuming leftover
                                // deltas otherwise, which is what flung the page to the bottom.
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
        )
    }
}

@Composable
private fun CameraViewer(
    imageUrl: String?,
    liveWebUrl: String?,
    authToken: String?,
    title: String,
    onWebViewChanged: (WebView?) -> Unit,
    fitToViewport: Boolean = false,
    controlledScale: Float? = null,
    onScaleChanged: ((Float) -> Unit)? = null,
    onLoadingChanged: (Boolean) -> Unit = {},
    onTap: () -> Unit = {}
) {
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnLoadingChanged by rememberUpdatedState(onLoadingChanged)
    if (!liveWebUrl.isNullOrBlank()) {
        CameraZoomContainer(
            resetKey = liveWebUrl,
            controlledScale = controlledScale,
            onScaleChanged = onScaleChanged,
            onTap = { currentOnTap() }
        ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                object : WebView(context) {
                    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                        super.onSizeChanged(w, h, oldw, oldh)
                        if (fitToViewport && w > 0 && h > 0 && (w != oldw || h != oldh)) {
                            post {
                                setInitialScale(0)
                                applyFullscreenCameraLayout()
                            }
                        }
                    }
                }.apply {
                    val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop
                    var downX = 0f
                    var downY = 0f
                    var tapCandidate = false
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    // Compose owns zoom now (CameraZoomContainer's graphicsLayer). Native WebView
                    // zoom stays off everywhere: it cannot work under the fit-to-viewport layout
                    // and would fight the pinch handler where it can.
                    settings.setSupportZoom(false)
                    settings.builtInZoomControls = false
                    settings.displayZoomControls = false
                    if (fitToViewport) {
                        setInitialScale(0)
                        isHorizontalScrollBarEnabled = false
                        isVerticalScrollBarEnabled = false
                        overScrollMode = android.view.View.OVER_SCROLL_NEVER
                    }
                    setBackgroundColor(android.graphics.Color.BLACK)
                    setOnTouchListener { view, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                downX = event.x
                                downY = event.y
                                tapCandidate = true
                            }
                            MotionEvent.ACTION_MOVE -> {
                                if (kotlin.math.abs(event.x - downX) > touchSlop ||
                                    kotlin.math.abs(event.y - downY) > touchSlop
                                ) tapCandidate = false
                            }
                            MotionEvent.ACTION_POINTER_DOWN -> {
                                tapCandidate = false
                                view.parent?.requestDisallowInterceptTouchEvent(true)
                            }
                            MotionEvent.ACTION_UP -> {
                                view.parent?.requestDisallowInterceptTouchEvent(false)
                                view.performClick()
                                if (tapCandidate) currentOnTap()
                                tapCandidate = false
                            }
                            MotionEvent.ACTION_CANCEL -> {
                                tapCandidate = false
                                view.parent?.requestDisallowInterceptTouchEvent(false)
                            }
                        }
                        false
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            currentOnLoadingChanged(true)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (fitToViewport) view?.applyFullscreenCameraLayout()
                            currentOnLoadingChanged(false)
                        }

                        override fun onPageCommitVisible(view: WebView?, url: String?) {
                            if (fitToViewport) view?.applyFullscreenCameraLayout()
                            currentOnLoadingChanged(false)
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: android.webkit.WebResourceRequest?,
                            error: android.webkit.WebResourceError?
                        ) {
                            if (request?.isForMainFrame != false) currentOnLoadingChanged(false)
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            if (newProgress >= 25) {
                                if (fitToViewport) view?.applyFullscreenCameraLayout()
                                currentOnLoadingChanged(false)
                            }
                        }
                    }
                    currentOnLoadingChanged(true)
                    loadUrl(liveWebUrl, cameraHeaders(authToken))
                    // Multipart MJPEG responses intentionally never finish loading. Hide the
                    // progress indicator even on WebView versions that provide no commit callback.
                    postDelayed({
                        if (isAttachedToWindow) {
                            if (fitToViewport) applyFullscreenCameraLayout()
                            currentOnLoadingChanged(false)
                        }
                    }, 1_500L)
                    onWebViewChanged(this)
                }
            },
            update = {
                if (it.url != liveWebUrl) {
                    currentOnLoadingChanged(true)
                    it.loadUrl(liveWebUrl, cameraHeaders(authToken))
                    it.postDelayed({
                        if (it.isAttachedToWindow) {
                            if (fitToViewport) it.applyFullscreenCameraLayout()
                            currentOnLoadingChanged(false)
                        }
                    }, 1_500L)
                } else if (fitToViewport) {
                    it.post { it.applyFullscreenCameraLayout() }
                }
            },
            onRelease = {
                currentOnLoadingChanged(false)
                onWebViewChanged(null)
                it.teardownStream()
            }
        )
        }
    } else {
        ZoomableCameraImage(
            imageUrl = imageUrl,
            contentDescription = title,
            controlledScale = controlledScale,
            onScaleChanged = onScaleChanged,
            onLoadingChanged = onLoadingChanged,
            onTap = currentOnTap
        )
    }
}

/** Makes a directly-loaded image/MJPEG/video document behave like fullscreen media in a browser:
 * centered on both axes, preserving aspect ratio, and entirely visible in the current viewport. */
private fun WebView.applyFullscreenCameraLayout() {
    scrollTo(0, 0)
    evaluateJavascript(
        """
        (function() {
          var head = document.head || document.getElementsByTagName('head')[0];
          if (head && !document.querySelector('meta[name="viewport"]')) {
            var meta = document.createElement('meta');
            meta.name = 'viewport';
            meta.content = 'width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no';
            head.appendChild(meta);
          }
          if (head && !document.getElementById('hki-camera-fit-style')) {
            var style = document.createElement('style');
            style.id = 'hki-camera-fit-style';
            style.textContent = 'html,body{position:fixed!important;inset:0!important;margin:0!important;width:100%!important;height:100%!important;overflow:hidden!important;background:#000!important}body{display:flex!important;align-items:center!important;justify-content:center!important}img,video{position:fixed!important;inset:0!important;display:block!important;box-sizing:border-box!important;width:100%!important;height:100%!important;max-width:100%!important;max-height:100%!important;object-fit:contain!important;object-position:center center!important;margin:0!important}';
            head.appendChild(style);
          }
          var root = document.documentElement;
          var body = document.body;
          if (!root || !body) return;
          root.style.cssText += ';position:fixed;inset:0;margin:0;width:100%;height:100%;overflow:hidden;background:#000;';
          body.style.cssText += ';position:fixed;inset:0;margin:0;width:100%;height:100%;overflow:hidden;background:#000;display:flex;align-items:center;justify-content:center;';
          var media = document.querySelectorAll('img, video');
          for (var i = 0; i < media.length; i++) {
            media[i].style.cssText += ';position:fixed;inset:0;display:block;box-sizing:border-box;width:100%;height:100%;max-width:100%;max-height:100%;object-fit:contain;object-position:center center;margin:0;';
          }
        })();
        """.trimIndent(),
        null
    )
}

private fun cameraHeaders(authToken: String?): Map<String, String> =
    if (authToken.isNullOrBlank()) emptyMap() else mapOf("Authorization" to "Bearer $authToken")

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun ZoomableCameraImage(
    imageUrl: String?,
    contentDescription: String,
    controlledScale: Float? = null,
    onScaleChanged: ((Float) -> Unit)? = null,
    onLoadingChanged: (Boolean) -> Unit = {},
    onTap: () -> Unit = {},
    contentScale: ContentScale = ContentScale.Fit
) {
    val hostView = LocalView.current
    val currentOnTap by rememberUpdatedState(onTap)
    // Refresh ticks only change the hki_refresh query param. Key zoom/pan and the last good frame
    // on the URL without it, so a snapshot refresh keeps showing the previous (memory-cached)
    // frame while the new one loads — a seamless swap instead of a flash — and zoom survives it.
    val stableKey = imageUrl?.substringBefore("hki_refresh=")?.trimEnd('?', '&')
    var scale by remember(stableKey) { mutableFloatStateOf(1f) }
    var offsetX by remember(stableKey) { mutableFloatStateOf(0f) }
    var offsetY by remember(stableKey) { mutableFloatStateOf(0f) }
    var lastSuccessfulModel by remember(stableKey) { mutableStateOf<String?>(null) }
    LaunchedEffect(controlledScale) {
        controlledScale?.let {
            scale = it.coerceIn(1f, 4f)
            if (scale == 1f) {
                offsetX = 0f
                offsetY = 0f
            }
        }
    }
    LaunchedEffect(imageUrl) {
        onLoadingChanged(!imageUrl.isNullOrBlank())
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInteropFilter { event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_POINTER_DOWN -> hostView.parent?.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> hostView.parent?.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
            .pointerInput(stableKey) {
                detectTapGestures(onTap = { currentOnTap() })
            }
            .pointerInput(stableKey) {
                // Hand-rolled transform handling: only claim events for a pinch (2+ fingers) or a
                // pan while zoomed in. Unzoomed single-finger drags stay unconsumed so the list
                // around a snapshot camera card keeps scrolling (live cards use a WebView, which
                // never had this problem).
                awaitEachGesture {
                    var pinching = false
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.count { it.pressed } > 1) pinching = true
                        if (pinching || scale > 1f) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            scale = (scale * zoom).coerceIn(1f, 4f)
                            onScaleChanged?.invoke(scale)
                            if (scale == 1f) {
                                offsetX = 0f
                                offsetY = 0f
                            } else {
                                offsetX += pan.x
                                offsetY += pan.y
                            }
                            // Consume every change, not just moved ones: a surrounding scrollable
                            // that already began dragging keeps consuming leftover deltas
                            // otherwise, which is what flung the page to the bottom.
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (!imageUrl.isNullOrBlank()) {
            // Two persistent layers: the last good frame always stays visible underneath while the
            // next refresh tick loads invisibly on top and only covers it once fully decoded. This
            // avoids the blank recomposition frames a single reloading image shows on every tick.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offsetX,
                        translationY = offsetY
                    )
            ) {
                lastSuccessfulModel?.let { fallback ->
                    AsyncImage(
                        model = fallback,
                        contentDescription = contentDescription,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = contentScale
                    )
                }
                AsyncImage(
                    model = imageUrl,
                    contentDescription = contentDescription,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = contentScale,
                    onSuccess = {
                        lastSuccessfulModel = imageUrl
                        onLoadingChanged(false)
                    },
                    onError = { onLoadingChanged(false) }
                )
            }
        } else {
            Text(stringResource(R.string.dlg_no_stream_available), color = Color.Gray)
        }
    }
}
