@file:Suppress("SpellCheckingInspection")

package com.jimz011apps.hki7


import androidx.compose.ui.res.stringResource

import android.app.PendingIntent
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Bundle
import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.jimz011apps.hki7.data.HomeAssistantConnectionRoute
import com.jimz011apps.hki7.data.HomeAssistantInstance
import com.jimz011apps.hki7.data.PreferencesManager
import com.jimz011apps.hki7.data.NfcTagManager
import com.jimz011apps.hki7.data.extractTag
import com.jimz011apps.hki7.data.extractTagId
import com.jimz011apps.hki7.data.PushForegroundService
import com.jimz011apps.hki7.data.UnifiedPushFallback
import com.jimz011apps.hki7.data.EXTRA_HA_INSTANCE_ID
import com.jimz011apps.hki7.data.NotificationTargets
import com.jimz011apps.hki7.data.isDemoServerUrl
import com.jimz011apps.hki7.data.canAccessLocalNetwork
import com.jimz011apps.hki7.data.LOCAL_NETWORK_PERMISSION
import com.jimz011apps.hki7.data.withDisplayName
import com.jimz011apps.hki7.data.withStoredAppLocale
import com.jimz011apps.hki7.ui.ConnectionStatus
import com.jimz011apps.hki7.ui.connectionIssueGraceMillis
import com.jimz011apps.hki7.ui.HomeAssistantRestartPhase
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.NavigationHistory
import com.jimz011apps.hki7.ui.VisitedPlace
import com.jimz011apps.hki7.data.HaParentalControls
import com.jimz011apps.hki7.data.HaDashboardSharing
import com.jimz011apps.hki7.data.VisibilityUserSession
import com.jimz011apps.hki7.ui.components.AppUpdateRequiredScreen
import com.jimz011apps.hki7.ui.components.IconEffectDefaults
import com.jimz011apps.hki7.ui.components.RoomMovePrompt
import com.jimz011apps.hki7.ui.components.LocalEntityCatalogProvider
import com.jimz011apps.hki7.ui.components.LocalVisibilityFamilyContext
import com.jimz011apps.hki7.ui.components.VisibilityFamilyContext
import com.jimz011apps.hki7.ui.components.LocalIconAnimationsEnabled
import com.jimz011apps.hki7.ui.components.LocalWeatherAnimations
import com.jimz011apps.hki7.ui.components.WeatherAnimationSettings
import com.jimz011apps.hki7.ui.NavBarConfig
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import com.jimz011apps.hki7.ui.Screen
import com.jimz011apps.hki7.ui.localizedTitle
import com.jimz011apps.hki7.ui.localizedName
import com.jimz011apps.hki7.ui.components.EdgePanel
import com.jimz011apps.hki7.ui.components.EdgePanelState
import com.jimz011apps.hki7.ui.components.PanelEdge
import com.jimz011apps.hki7.ui.components.awaitEdgePanelDrags
import com.jimz011apps.hki7.ui.components.HKIBottomBar
import com.jimz011apps.hki7.ui.components.HKIBottomBarTabWidth
import com.jimz011apps.hki7.ui.components.rememberPagerHandoffBlocker
import com.jimz011apps.hki7.ui.components.PagerIndicator
import com.jimz011apps.hki7.ui.components.PagerIndicatorHeight
import com.jimz011apps.hki7.ui.components.HKIMediaPlayerDialog
import com.jimz011apps.hki7.ui.components.MediaPlayerMiniBar
import com.jimz011apps.hki7.ui.components.LocalMediaPlayerBarInset
import com.jimz011apps.hki7.ui.components.LocalItemCornerRadius
import com.jimz011apps.hki7.ui.components.LocalOpenNotifications
import com.jimz011apps.hki7.ui.components.LocalOpenSettingsRoute
import com.jimz011apps.hki7.ui.screens.SettingsDialog
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.utils.IconPack
import com.jimz011apps.hki7.ui.utils.IconPreferences
import com.jimz011apps.hki7.ui.utils.MdiIcon
import com.jimz011apps.hki7.ui.components.CustomPopupHost
import com.jimz011apps.hki7.ui.components.NotificationTargetHost
import com.jimz011apps.hki7.ui.components.CameraEventPopupHost
import com.jimz011apps.hki7.ui.components.ScreensaverHost
import com.jimz011apps.hki7.ui.components.NotificationPanel
import com.jimz011apps.hki7.ui.components.NotificationBannerHost
import com.jimz011apps.hki7.ui.components.NfcScanResultBanner
import com.jimz011apps.hki7.ui.components.QuickStartGuideDialog
import com.jimz011apps.hki7.ui.components.WhatsNewDialog
import com.jimz011apps.hki7.ui.components.hasChangelogForCurrentVersion
import com.jimz011apps.hki7.ui.components.CameraFullscreenHost
import com.jimz011apps.hki7.ui.components.CameraFullscreenRequest
import com.jimz011apps.hki7.ui.components.LocalCameraFullscreenLauncher
import com.jimz011apps.hki7.ui.screens.*
import com.jimz011apps.hki7.ui.theme.HKI7Theme
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** The most recent tag tap delivered to MainActivity by foreground dispatch (via `onNewIntent`),
 *  for the Composable tree to consume through its [com.jimz011apps.hki7.ui.MainViewModel]. A tap
 *  while HKI 7 is not in front goes to [NfcTagReaderActivity] instead and never reaches here. */
private val pendingNfcIntent = MutableStateFlow<Intent?>(null)

class MainActivity : ComponentActivity() {
    private var forceHighRefresh = false
    private var nfcAdapter: NfcAdapter? = null

    // Applies the stored per-app language below API 33, where the platform has no LocaleManager to
    // do it for us. A no-op on API 33+ — see AppLocale.withStoredAppLocale.
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(newBase.withStoredAppLocale())
    }

    @SuppressLint("SourceLockedOrientationActivity")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Follow the system's rotation-lock setting rather than hard-locking to portrait: FULL_USER
        // rotates freely with the sensor when the user allows rotation, and behaves like a lock when
        // they've disabled auto-rotate. Deliberately set at runtime rather than via
        // android:screenOrientation: Play builds its device catalogue from the manifest only, and a
        // declared portrait lock drops every landscape-only form factor (it cost us all car devices
        // and a tablet). A runtime setting is invisible to that catalogue while behaving identically
        // on phones. Note Android 16+ ignores orientation locks on large screens either way.
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        enableEdgeToEdge()
        applyPreferredRefreshRate()
        nfcAdapter = NfcAdapter.getDefaultAdapter(this)
        // Outlives the Activity (view model, TidyShopSync), so it must not hold one.
        val prefs = PreferencesManager(applicationContext)
        lifecycleScope.launch {
            prefs.ensureHomeAssistantInstanceStore()
            intent?.getStringExtra(EXTRA_HA_INSTANCE_ID)?.let { prefs.switchHomeAssistantInstance(it) }
            if (prefs.shouldUsePushService.first()) PushForegroundService.start(applicationContext)
            // Once per launch, as UnifiedPush asks: the push app may have lost the registration.
            if (prefs.unifiedPushEnabled.first()) {
                val _ = runCatching { UnifiedPushFallback.reconcile(applicationContext, registerAgain = true) }
            }
        }
        // A recreated activity keeps its launch intent; the notification was handled the first time.
        if (savedInstanceState == null) NotificationTargets.openFrom(intent)
        
        setContent {
            val forceHighRefresh by prefs.forceHighRefreshRate.collectAsState(initial = false)
            LaunchedEffect(forceHighRefresh) { setForceHighRefresh(forceHighRefresh) }
            val themeColor by prefs.themeColor.collectAsState(initial = "system")
            val themeMode by prefs.themeMode.collectAsState(initial = "system")
            val systemLightThemeColor by prefs.systemLightThemeColor.collectAsState(initial = "auto")
            val systemDarkThemeColor by prefs.systemDarkThemeColor.collectAsState(initial = "auto")
            val activeButtonColor by prefs.activeButtonColor.collectAsState(initial = "theme")
            val activeButtonIntensity by prefs.activeButtonIntensity.collectAsState(initial = 1f)
            val fontScale by prefs.fontScale.collectAsState(initial = 1f)
            val fontWeightAdjust by prefs.fontWeightAdjust.collectAsState(initial = 0)
            val fontFamily by prefs.fontFamily.collectAsState(initial = "default")
            val iconAnimationsEnabled by prefs.iconAnimationsEnabled.collectAsState(initial = false)
            val weatherAnimatePill by prefs.weatherAnimatePill.collectAsState(initial = true)
            val weatherAnimateDialog by prefs.weatherAnimateDialog.collectAsState(initial = true)
            val weatherAnimateForecast by prefs.weatherAnimateForecast.collectAsState(initial = true)
            val weatherAnimateWidget by prefs.weatherAnimateWidget.collectAsState(initial = true)
            val weatherAnimations = remember(
                weatherAnimatePill, weatherAnimateDialog, weatherAnimateForecast, weatherAnimateWidget
            ) {
                WeatherAnimationSettings(
                    pill = weatherAnimatePill,
                    dialog = weatherAnimateDialog,
                    forecast = weatherAnimateForecast,
                    widget = weatherAnimateWidget,
                )
            }
            val iconEffectDefaults by prefs.iconEffectDefaults.collectAsState(initial = emptyMap())
            LaunchedEffect(iconEffectDefaults) { IconEffectDefaults.byGroup = iconEffectDefaults }
            val defaultIconPack by prefs.defaultIconPack.collectAsState(initial = "mdi")
            LaunchedEffect(defaultIconPack) {
                IconPreferences.defaultPack = IconPack.fromId(defaultIconPack)
            }
            val itemCornerRadius by prefs.itemCornerRadius.collectAsState(initial = 20)
            HKI7Theme(
                themeColor = themeColor,
                themeMode = themeMode,
                systemLightThemeColor = systemLightThemeColor,
                systemDarkThemeColor = systemDarkThemeColor,
                activeButtonColor = activeButtonColor,
                activeButtonIntensity = activeButtonIntensity,
                fontScale = fontScale,
                fontWeightAdjust = fontWeightAdjust,
                fontFamily = fontFamily,
                itemCornerRadius = itemCornerRadius
            ) {
                CompositionLocalProvider(
                    LocalItemCornerRadius provides itemCornerRadius,
                    LocalIconAnimationsEnabled provides iconAnimationsEnabled,
                    LocalWeatherAnimations provides weatherAnimations,
                ) {
                val appColors = LocalHKIAppColors.current
                val loading = "__hki_loading__"
                val serverUrl by prefs.serverUrl.collectAsState(initial = loading)
                val internalUrl by prefs.internalUrl.collectAsState(initial = loading)
                val accessToken by prefs.accessToken.collectAsState(initial = loading)
                val refreshToken by prefs.refreshToken.collectAsState(initial = loading)
                val instances by prefs.homeAssistantInstances.collectAsState(initial = emptyList())
                val activeInstanceId by prefs.activeHomeAssistantInstanceId.collectAsState(initial = null)
                var forceLogin by rememberSaveable { mutableStateOf(false) }
                val snackbarHostState = remember { SnackbarHostState() }

                // Create viewModel early to observe forced logout
                val viewModel: MainViewModel = viewModel(factory = object : ViewModelProvider.Factory {
                    override fun <T : ViewModel> create(modelClass: Class<T>): T {
                        if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
                            @Suppress("UNCHECKED_CAST")
                            return MainViewModel(prefs, applicationContext) as T
                        }
                        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
                    }
                })

                val forcedLogoutReason by viewModel.forcedLogoutReason.collectAsState()
                val aestheticsOnlyEditing by viewModel.aestheticsOnlyEditing.collectAsState()
                LaunchedEffect(forcedLogoutReason) {
                    val reason = forcedLogoutReason
                    if (reason != null) {
                        viewModel.clearForcedLogoutReason()
                        val fallback = instances.firstOrNull {
                            it.id != activeInstanceId && it.isAuthenticated
                        }
                        if (fallback != null) {
                            viewModel.switchHomeAssistantInstance(fallback.id)
                        } else {
                            forceLogin = true
                        }
                        // A blank reason is a user-initiated re-login; no need to explain it.
                        if (reason.isNotBlank()) {
                            snackbarHostState.showSnackbar(message = reason, duration = SnackbarDuration.Long)
                        }
                    }
                }
                // One consumer for every foreground tap: the Write tab's pendingWrite gets first
                // refusal, everything else is treated as a read and reported to Home Assistant.
                LaunchedEffect(viewModel) {
                    pendingNfcIntent.collect { nfcIntent ->
                        if (nfcIntent == null) return@collect
                        // Claim before doing any work. If composition is cancelled after this point,
                        // activity recreation cannot replay the original launch intent.
                        pendingNfcIntent.compareAndSet(nfcIntent, null)
                        if (!NfcTagManager.claim(nfcIntent)) return@collect
                        val write = NfcTagManager.pendingWrite
                        val tag = extractTag(nfcIntent)
                        if (tag != null && write != null) {
                            NfcTagManager.pendingWrite = null
                            write(tag)
                        } else {
                            extractTagId(nfcIntent)?.let { tagId ->
                                // Idempotent, and cheap once done: makes sure the legacy
                                // single-server store is migrated before pinning the scan.
                                prefs.ensureHomeAssistantInstanceStore()
                                viewModel.reportNfcTagScan(
                                    tagId = tagId,
                                    targetInstanceId = prefs.activeHomeAssistantInstanceId.first(),
                                )
                            }
                        }
                    }
                }

                val isLoading = serverUrl == loading || internalUrl == loading || accessToken == loading || refreshToken == loading
                val hasConnectionUrl = !serverUrl.isNullOrBlank() || !internalUrl.isNullOrBlank()
                val loggedIn = hasConnectionUrl && (!accessToken.isNullOrBlank() || !refreshToken.isNullOrBlank())
                var visibilityFamilyContext by remember(activeInstanceId) {
                    mutableStateOf(VisibilityFamilyContext())
                }
                LaunchedEffect(loggedIn, activeInstanceId) {
                    if (!loggedIn) {
                        visibilityFamilyContext = VisibilityFamilyContext()
                        VisibilityUserSession.update(null)
                    } else {
                        // Never carry one HA account's identity across an instance switch while the
                        // new companion-component identity is still being resolved.
                        visibilityFamilyContext = VisibilityFamilyContext()
                        VisibilityUserSession.update(null)
                        val identity = runCatching {
                            HaDashboardSharing.whoami(applicationContext)
                        }.getOrNull()
                        val users = if (identity?.isAdmin == true || identity?.isOwner == true) {
                            runCatching {
                                HaDashboardSharing.listUsers(applicationContext)
                            }.getOrDefault(emptyList())
                        } else {
                            emptyList()
                        }
                        visibilityFamilyContext = VisibilityFamilyContext(
                            currentUserId = identity?.userId,
                            isAdmin = identity?.isAdmin == true || identity?.isOwner == true,
                            users = users,
                            componentChecked = true,
                            componentAvailable = identity != null,
                        )
                        VisibilityUserSession.update(identity?.userId)
                    }
                }
                // Latch onboarding on once we know the user needs to log in, and keep it on through the
                // login + permission steps (saving the token mid-flow would otherwise jump to the app).
                // rememberSaveable so backgrounding on the permission step and returning to a recreated
                // Activity doesn't drop the latch — with the token already saved, loggedIn would be true
                // and onboarding would be silently skipped (no permissions, no dashboard choice, no guide).
                var onboardingActive by rememberSaveable { mutableStateOf(false) }
                var onboardingStartsAtLogin by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(isLoading, loggedIn, forceLogin, instances, activeInstanceId) {
                    val fallback = instances.firstOrNull {
                        it.id != activeInstanceId && it.isAuthenticated
                    }
                    if (!isLoading && !loggedIn && !forceLogin && fallback != null) {
                        viewModel.switchHomeAssistantInstance(fallback.id)
                        return@LaunchedEffect
                    }
                    if (!isLoading && (forceLogin || !loggedIn) && !onboardingActive) {
                        // Decide this once, before OAuth writes the server/token preferences. If it
                        // were recomputed after the token save, a first-time flow would suddenly be
                        // mistaken for re-login and jump back to the login WebView.
                        onboardingStartsAtLogin = forceLogin || hasConnectionUrl
                        onboardingActive = true
                    }
                }
                // Existing installations did not pass through Android 17's new permission step.
                // Ask once when a real, already-configured session opens. First-time onboarding
                // requests it on the server-discovery page, before any LAN traffic starts.
                var localNetworkPermissionRequested by rememberSaveable { mutableStateOf(false) }
                val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (granted) viewModel.onLocalNetworkPermissionGranted()
                }
                LaunchedEffect(isLoading, loggedIn, onboardingActive, serverUrl, internalUrl) {
                    val configuredUrl = internalUrl?.takeIf { it.isNotBlank() }
                        ?: serverUrl?.takeIf { it.isNotBlank() }
                    if (!isLoading && loggedIn && !onboardingActive &&
                        !configuredUrl.isNullOrBlank() && !isDemoServerUrl(configuredUrl) &&
                        !canAccessLocalNetwork(this@MainActivity) && !localNetworkPermissionRequested
                    ) {
                        localNetworkPermissionRequested = true
                        localNetworkPermissionLauncher.launch(LOCAL_NETWORK_PERMISSION)
                    }
                }
                when {
                    isLoading && !onboardingActive -> {
                        Box(
                            modifier = Modifier.fillMaxSize().background(appColors.background),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                    onboardingActive -> {
                        // A saved server URL means this is a re-login (forced, or a "keep config"
                        // logout), so jump straight to the login step instead of full onboarding.
                        Box {
                            OnboardingScreen(prefs = prefs, startAtLogin = onboardingStartsAtLogin, onComplete = {
                                forceLogin = false
                                onboardingActive = false
                                viewModel.completeInitialDashboardSetup()
                            })
                            SnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter))
                        }
                    }
                    else -> {
                        CompositionLocalProvider(
                            LocalEntityCatalogProvider provides { viewModel.entities.value },
                            LocalVisibilityFamilyContext provides visibilityFamilyContext,
                            com.jimz011apps.hki7.ui.components.LocalAestheticsOnlyEditing provides aestheticsOnlyEditing,
                        ) {
                            MainApp(prefs, viewModel)
                        }
                    }
                }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Android 16 mutes audio from an app that isn't on screen unless its foreground service
        // was started while the app was (the "foreground audio control" capability). A push
        // service that Android restarted in the background has no such start, so an alarm stream
        // notification would play muted. Starting it again from here, while visible, upgrades it;
        // for a running service that's all it does.
        if (PushForegroundService.isRunning) PushForegroundService.start(applicationContext)
    }

    override fun onResume() {
        super.onResume()
        // Re-assert the preference in case the system reset it while backgrounded.
        applyPreferredRefreshRate()
        // Foreground dispatch means every tag tap while HKI 7 is in front comes back to this
        // activity directly, taking priority over the manifest filter that sends taps to the
        // invisible NfcTagReaderActivity when HKI 7 is not in front. No tech-list filtering: a blank,
        // never-formatted tag must still be caught for the Write tab to write to it at all.
        val pendingIntent = PendingIntent.getActivity(
            this, 0, Intent(this, javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_MUTABLE
        )
        nfcAdapter?.enableForegroundDispatch(this, pendingIntent, null, null)
    }

    override fun onPause() {
        super.onPause()
        nfcAdapter?.disableForegroundDispatch(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_HA_INSTANCE_ID)?.let { instanceId ->
            lifecycleScope.launch { PreferencesManager(this@MainActivity).switchHomeAssistantInstance(instanceId) }
        }
        NotificationTargets.openFrom(intent)
        pendingNfcIntent.value = intent
    }

    fun setForceHighRefresh(force: Boolean) {
        forceHighRefresh = force
        applyPreferredRefreshRate()
    }

    /** Lift scrolling out of the 60Hz throttle. When [forceHighRefresh] is on, hard-lock the panel's
     *  highest mode (overrides the system peak-rate setting); otherwise use a soft hint that the
     *  system clamps to the user's chosen refresh-rate setting. */
    private fun applyPreferredRefreshRate() {
        val activeDisplay = display ?: return
        val current = activeDisplay.mode
        val best = activeDisplay.supportedModes
            .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
            .maxByOrNull { it.refreshRate } ?: return
        window.attributes = window.attributes.apply {
            if (forceHighRefresh) {
                preferredDisplayModeId = best.modeId
                preferredRefreshRate = best.refreshRate
            } else {
                preferredDisplayModeId = 0
                preferredRefreshRate = if (best.refreshRate > current.refreshRate + 1f) best.refreshRate else 0f
            }
        }
    }
}

/** The single nav destination that hosts every bottom-bar tab as a page of one [HorizontalPager]. */
private const val TABS_ROUTE = "tabs"

/**
 * Somewhere the user has been, in the order they went there.
 *
 * Tabs are pages of one pager rather than back-stack entries, so back through them has to be
 * tracked by hand. Detail screens *are* back-stack entries — but tapping a tab from one pops it,
 * because the page change must not happen behind it, and that pop is what used to lose it. A
 * room the user tabbed away from is recorded here so back can return to the room itself instead
 * of stranding them on the Rooms overview.
 */

/** Tab routes kept in the graph purely as redirects into the pager, so route-based navigation from
 *  dashboard actions, badges, and popups (via `navRouteForTarget`) keeps resolving. Custom pages
 *  are handled separately because their route carries a `pageId` argument. */
private val topLevelRedirectRoutes: List<String> = listOf(
    Screen.Home.route,
    Screen.Rooms.route,
    Screen.Security.route,
    Screen.Energy.route,
    Screen.Climate.route,
    Screen.Battery.route,
    Screen.Unifi.route,
    Screen.Unraid.route,
    Screen.NzbHydra.route,
    Screen.Immich.route,
    Screen.Stash.route,
    Screen.CalibreWeb.route,
    Screen.House3d.route,
)

/** The single notification grabber drawn over the tab pager, at the spot the current page reported.
 *
 *  Its own composable so that reading `currentPage` — which changes on every swipe — recomposes
 *  only this small tab, not the pager host around it. */
@Composable
private fun BoxScope.PagerNotificationGrabber(
    grabberTops: Map<Int, androidx.compose.ui.unit.Dp>,
    pagerState: androidx.compose.foundation.pager.PagerState,
) {
    val top = grabberTops[pagerState.currentPage] ?: return
    val openNotifications = LocalOpenNotifications.current
    Box(
        modifier = Modifier
            .align(Alignment.TopStart)
            .offset(y = top)
            .width(8.dp)
            .height(64.dp)
            .clip(RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp))
            .background(MaterialTheme.colorScheme.primary)
            .clickable { openNotifications?.invoke() }
    )
}

@Composable
fun MainApp(prefs: PreferencesManager, sharedViewModel: MainViewModel? = null) {
    val navController = rememberNavController()
    val appColors = LocalHKIAppColors.current
    val appCtx = LocalContext.current.applicationContext
    val quickStartGuidePending by prefs.quickStartGuidePending.collectAsState(initial = false)
    val autoGenerationPending by prefs.pendingAutoTakeover.collectAsState(initial = false)
    val headerVisible by prefs.headerVisible.collectAsState(initial = true)
    val homeAssistantInstances by prefs.homeAssistantInstances.collectAsState(initial = emptyList())
    val activeHomeAssistantInstanceId by prefs.activeHomeAssistantInstanceId.collectAsState(initial = null)
    val quickStartScope = rememberCoroutineScope()
    var showAddHomeAssistantInstance by remember { mutableStateOf(false) }
    val viewModel: MainViewModel = sharedViewModel ?: viewModel(factory = object : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
                @Suppress("UNCHECKED_CAST")
                return MainViewModel(prefs, appCtx) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    })
    // Registered before the two full-screen gates below, both of which return early. They still
    // need the view model going through its normal foreground path — connecting, refreshing an
    // expired token, and re-reading what the admin currently requires — or a device could be shown
    // a gate it has no way of ever getting out of, because nothing would fetch the change that
    // lifts it.
    // App lock sits above everything else, update gates and onboarding included.
    com.jimz011apps.hki7.ui.components.AppLockLifecycle()
    com.jimz011apps.hki7.ui.components.AppLockGate()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.setAppVisible(true)
                Lifecycle.Event.ON_STOP -> viewModel.setAppVisible(false)
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // "Your family expects a newer HKI." Shown ahead of everything else, including the dashboard
    // chooser, because being on a version the household has moved past is exactly the case where
    // the rest of the app may misbehave. Dismissal lives in this composable rather than in storage:
    // it lasts the session, and the next launch re-checks whether Play can serve the update now.
    val requiredAppUpdate by prefs.requiredAppUpdate.collectAsState(initial = null)
    var updatePromptDismissed by remember { mutableStateOf(false) }
    requiredAppUpdate?.takeIf { it.applies && !updatePromptDismissed }?.let { required ->
        AppUpdateRequiredScreen(
            required = required,
            prefs = prefs,
            onContinue = { updatePromptDismissed = true },
        )
        return
    }

    val familyDashboardAccessLost by prefs.familyDashboardAccessLost.collectAsState(initial = false)
    if (familyDashboardAccessLost) {
        OnboardingScreen(
            prefs = prefs,
            startAtDashboard = true,
            familyAccessLost = true,
            onComplete = { viewModel.completeInitialDashboardSetup() },
        )
        return
    }
    
    val connectionStatus by viewModel.status.collectAsState()
    val connectionError by viewModel.connectionError.collectAsState()
    val homeAssistantRestartPhase by viewModel.homeAssistantRestartPhase.collectAsState()
    var hasConnectedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(connectionStatus) { if (connectionStatus == ConnectionStatus.CONNECTED) hasConnectedOnce = true }
    var showConnectionIssueUi by remember { mutableStateOf(false) }
    LaunchedEffect(connectionStatus, hasConnectedOnce, homeAssistantRestartPhase, autoGenerationPending) {
        when {
            homeAssistantRestartPhase != HomeAssistantRestartPhase.NONE ->
                showConnectionIssueUi = true
            connectionStatus == ConnectionStatus.CONNECTED -> showConnectionIssueUi = false
            else -> {
                // Keep the cached dashboard steady through brief websocket resubscriptions. Auto
                // generation gets extra time because its registry work can briefly delay reconnects.
                showConnectionIssueUi = false
                val graceMillis = connectionIssueGraceMillis(autoGenerationPending, hasConnectedOnce)
                if (graceMillis > 0L) delay(graceMillis.milliseconds)
                showConnectionIssueUi = true
            }
        }
    }
    var switchedConnectionRoute by remember { mutableStateOf<HomeAssistantConnectionRoute?>(null) }
    LaunchedEffect(viewModel) {
        viewModel.connectionRouteSwitches.collectLatest { route ->
            switchedConnectionRoute = route
            delay(4.seconds)
            if (switchedConnectionRoute == route) switchedConnectionRoute = null
        }
    }
    // Mini media player: any playing/paused media_player shows a swipeable bar above the nav bar.
    // Custom names and per-player visibility come from Settings → Appearance → Media Players.
    val currentUrl by viewModel.currentUrl.collectAsState()
    val mediaPlayerNames by prefs.mediaPlayerCustomNames.collectAsState(initial = emptyMap())
    val mediaBarHidden by prefs.mediaPlayerBarHidden.collectAsState(initial = emptyList())
    val mediaPlayers by remember(viewModel) {
        viewModel.entitiesMatching("domain:media_player") { it.entity_id.startsWith("media_player.") }
    }.collectAsState()
    val activeMediaPlayers = remember(mediaPlayers, mediaPlayerNames, mediaBarHidden) {
        mediaPlayers.filter { it.state == "playing" || it.state == "paused" }
            .filter { it.entity_id !in mediaBarHidden }
            .map { it.withDisplayName(mediaPlayerNames[it.entity_id]) }
            .sortedBy { it.entity_id }
    }
    val showConnectionBar = homeAssistantRestartPhase != HomeAssistantRestartPhase.NONE ||
        ((hasConnectedOnce || autoGenerationPending) &&
            connectionStatus != ConnectionStatus.CONNECTED &&
            (autoGenerationPending || showConnectionIssueUi))
    var mediaDialogEntityId by remember { mutableStateOf<String?>(null) }
    // Transient: swipe the media bar down to tuck it away; swipe up from the nav bar to bring it back.
    var mediaBarDismissed by remember { mutableStateOf(false) }
    var mediaBarRevealGeneration by remember { mutableIntStateOf(0) }
    var fullscreenCamera by remember { mutableStateOf<CameraFullscreenRequest?>(null) }
    val launchFullscreenCamera = remember {
        { request: CameraFullscreenRequest -> fullscreenCamera = request }
    }

    if (quickStartGuidePending) {
        QuickStartGuideDialog(
            onComplete = { quickStartScope.launch { prefs.acknowledgeQuickStartGuide() } }
        )
    }

    // "What's new": shown only to users who *updated*, and only once per release.
    // firstInstallTime vs lastUpdateTime identifies a first install directly from the package
    // manager, so a brand-new device can never see it — no matter what DataStore holds, and with
    // no race against onboarding writing its own state.
    val lastSeenVersionCode by prefs.lastSeenVersionCode.collectAsState(initial = -1)
    var showWhatsNew by remember { mutableStateOf(false) }
    LaunchedEffect(lastSeenVersionCode, quickStartGuidePending) {
        if (lastSeenVersionCode < 0) return@LaunchedEffect            // DataStore not read yet
        if (lastSeenVersionCode == BuildConfig.VERSION_CODE) return@LaunchedEffect  // already seen
        if (quickStartGuidePending) return@LaunchedEffect             // never stack on the first-run guide
        // Only a previously-recorded version proves this is a genuine update. A fresh install has
        // lastSeenVersionCode 0 (nothing recorded yet), so it adopts the current version silently and
        // never sees the notes. This is more reliable than package first-install/last-update times,
        // which can differ by a few ms even on a first Play install.
        val isUpdate = lastSeenVersionCode in 1 until BuildConfig.VERSION_CODE
        if (isUpdate && hasChangelogForCurrentVersion()) {
            showWhatsNew = true
        } else {
            // Fresh install, or nothing to announce: adopt this version as the baseline silently
            // so the next update is the first one that actually shows notes.
            prefs.saveLastSeenVersionCode(BuildConfig.VERSION_CODE)
        }
    }
    if (showWhatsNew) {
        WhatsNewDialog(
            onDismiss = {
                showWhatsNew = false
                quickStartScope.launch { prefs.saveLastSeenVersionCode(BuildConfig.VERSION_CODE) }
            }
        )
    }
    val mediaBarPlaybackKey = activeMediaPlayers.joinToString(separator = "|") { player ->
        val mediaMetadata = player.attributes?.entries
            ?.asSequence()
            ?.filter { (key, _) ->
                (key.startsWith("media_") || key == "entity_picture") &&
                    key != "media_position" && key != "media_position_updated_at"
            }
            ?.sortedBy { it.key }
            ?.joinToString(separator = ",") { (key, value) -> "$key=$value" }
            .orEmpty()
        listOf(
            player.entity_id,
            player.state,
            mediaMetadata
        ).joinToString(separator = ":")
    }
    LaunchedEffect(mediaBarPlaybackKey, mediaBarRevealGeneration) {
        if (mediaBarPlaybackKey.isNotEmpty()) {
            mediaBarDismissed = false
            delay(10.seconds)
            mediaBarDismissed = true
        } else {
            mediaBarDismissed = false
        }
    }

    val navBarOrder by prefs.navBarOrder.collectAsState(initial = emptyList())
    val navBarHidden by prefs.navBarHidden.collectAsState(initial = emptyList())
    val customPages by prefs.customPages.collectAsState(initial = emptyList())
    // Parental controls: routes an admin hid from this user. `home` is never removed so the
    // user always lands somewhere. This is UX-level hiding, not a security boundary.
    val parentalHiddenViews by prefs.parentalHiddenViews.collectAsState(initial = emptyList())
    // UniFi / Unraid tabs appear only when their integration is installed, NZBHydra once its
    // connected app is set up (always in the demo). An empty registry means "not loaded yet", so
    // the last answer is kept rather than flashing the tabs away on reconnect.
    val tabRegistry by viewModel.entityRegistry.collectAsState()
    val tabCurrentUrl by viewModel.currentUrl.collectAsState()
    val nzbHydraConfigured by remember(appCtx) { com.jimz011apps.hki7.data.NzbHydraStore.configuredFlow(appCtx) }.collectAsState(initial = false)
    val immichConfigured by remember(appCtx) { com.jimz011apps.hki7.data.ImmichStore.configuredFlow(appCtx) }.collectAsState(initial = false)
    val stashConfigured by remember(appCtx) { com.jimz011apps.hki7.data.ConnectedServiceStore.configuredFlow(appCtx, com.jimz011apps.hki7.data.ConnectedService.STASH) }.collectAsState(initial = false)
    val calibreWebConfigured by remember(appCtx) { com.jimz011apps.hki7.data.ConnectedServiceStore.configuredFlow(appCtx, com.jimz011apps.hki7.data.ConnectedService.CALIBRE_WEB) }.collectAsState(initial = false)
    val integrationTabsHolder = remember { arrayOf(emptySet<String>()) }
    val integrationTabs = remember(tabRegistry) {
        if (tabRegistry.isNotEmpty()) {
            val platforms = tabRegistry.mapTo(HashSet()) { it.platform }
            integrationTabsHolder[0] = buildSet {
                if (platforms.any { it in com.jimz011apps.hki7.data.HomelabPlatform.UNIFI_VIEW }) add(Screen.Unifi.route)
                if (platforms.any { it in com.jimz011apps.hki7.data.HomelabPlatform.UNRAID }) add(Screen.Unraid.route)
            }
        }
        integrationTabsHolder[0]
    }
    val tabPageConfigs by viewModel.pageConfigsMapping.collectAsState()
    val house3dConfigured = com.jimz011apps.hki7.data.house3dConfigOf(tabPageConfigs).isConfigured
    val availableGatedTabs = remember(integrationTabs, nzbHydraConfigured, immichConfigured, stashConfigured, calibreWebConfigured, house3dConfigured, tabCurrentUrl) {
        buildSet {
            addAll(integrationTabs)
            if (nzbHydraConfigured || isDemoServerUrl(tabCurrentUrl)) add(Screen.NzbHydra.route)
            if (immichConfigured) add(Screen.Immich.route)
            if (stashConfigured) add(Screen.Stash.route)
            if (calibreWebConfigured) add(Screen.CalibreWeb.route)
            if (house3dConfigured) add(Screen.House3d.route)
        }
    }
    val screens = remember(navBarOrder, navBarHidden, customPages, parentalHiddenViews, availableGatedTabs) {
        val hiddenByParent = parentalHiddenViews.toSet() - Screen.Home.route
        NavBarConfig.visibleTabs(navBarOrder, navBarHidden, customPages, availableGatedTabs)
            .filter { it.route !in hiddenByParent }
    }
    // Refresh this user's policy from the hki7 component whenever we're authenticated.
    LaunchedEffect(Unit) {
        val _ = runCatching { HaParentalControls.refreshForCurrentUser(appCtx, prefs) }
        val _ = runCatching { HaParentalControls.refreshRoomFollowRoster(appCtx, prefs) }
        // Idempotent — WorkManager keeps one daily job whatever the launch count.
        if (prefs.updateChecksEnabled.first()) {
            val _ = runCatching { com.jimz011apps.hki7.data.UpdateCheckWorker.schedule(appCtx) }
        }
        // A release that adds a sensor bumps SENSOR_SET_REVISION, and the marker stored against
        // the webhook then no longer matches. Kicking one telemetry run here means the new entity
        // appears in Home Assistant on the next launch rather than up to fifteen minutes later,
        // and without anyone having to re-register the device by hand.
        val _ = runCatching {
            if (com.jimz011apps.hki7.data.sensorRegistrationStale(prefs)) {
                com.jimz011apps.hki7.data.LocationWork.syncNow(appCtx)
            }
        }
    }
    val devicePanelSettings by viewModel.devicePanelSettings.collectAsState()
    LaunchedEffect(devicePanelSettings.cameraStreamEnabled, devicePanelSettings.streamPort, devicePanelSettings.cameraFacing) {
        com.jimz011apps.hki7.data.CameraStreamService.sync(appCtx, devicePanelSettings)
    }
    LaunchedEffect(devicePanelSettings.extraSensorsEnabled) {
        com.jimz011apps.hki7.data.DevicePanelScreenReceiver.sync(appCtx, devicePanelSettings.extraSensorsEnabled)
    }
    val isEditMode by viewModel.isEditMode.collectAsState()
    val canUndo by viewModel.canUndo.collectAsState()
    val canRedo by viewModel.canRedo.collectAsState()
    val areas by viewModel.areas.collectAsState()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val currentRoute = currentDestination?.route

    // ── Room following ──────────────────────────────────────────────────
    val roomFollow by viewModel.roomFollow.collectAsState()
    val followedAreaId by viewModel.followedAreaId.collectAsState()
    val pendingRoomMove by viewModel.pendingRoomMove.collectAsState()
    val parentalHiddenRooms by prefs.parentalHiddenRooms.collectAsState(initial = emptyList())
    val hiddenRoomIds = remember(parentalHiddenRooms) { parentalHiddenRooms.toSet() }
    // The rooms a swipe can actually reach. Rooms an admin hid for this person are excluded here
    // rather than only at the point of opening one, so paging can never land on a hidden room —
    // the old index-stepping swipe walked the unfiltered list and could.
    val visibleRooms = remember(areas, hiddenRoomIds) { areas.filter { it.area_id !in hiddenRoomIds } }
    val roomPagerState = rememberPagerState(pageCount = { visibleRooms.size })
    val onRoomDetail = currentRoute == Screen.RoomDetail.route
    // Read both by the bottom stack (to draw it) and by the page inset (to reserve space for it),
    // so the two can never disagree about whether it is on screen.
    val showRoomPagerIndicator = onRoomDetail && !isEditMode && visibleRooms.size > 1
    // Which room is on screen is now the pager's answer, not the route argument's: paging changes
    // the room without changing the route, and room following compares against this to decide
    // whether a move is worth acting on.
    val currentAreaId = if (onRoomDetail) {
        visibleRooms.getOrNull(roomPagerState.currentPage)?.area_id
    } else null
    // A room the admin hid from this person must never be opened for them, however they got there.
    fun canOpenRoom(areaId: String?): Boolean =
        areaId != null && areaId !in hiddenRoomIds && areas.any { it.area_id == areaId }

    var openedFollowedRoom by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(roomFollow, followedAreaId, areas) {
        // Once per app start: a later move is the move prompt's job, not a silent jump.
        if (openedFollowedRoom || !roomFollow.isActive || !roomFollow.openOnLaunch) return@LaunchedEffect
        if (areas.isEmpty()) return@LaunchedEffect
        val target = followedAreaId
        if (!canOpenRoom(target)) return@LaunchedEffect
        openedFollowedRoom = true
        navController.navigate(Screen.RoomDetail.createRoute(target!!))
    }

    // Confirming a move is about elapsed time, not about the sensor repeating itself, so this
    // ticks rather than reacting to state changes. The room on screen must be read through
    // rememberUpdatedState: navigating between rooms changes none of the effect's keys, so a
    // captured value would stay stuck on whatever was open when the loop started and the
    // "already in that room" check below would never match.
    val latestAreaId by rememberUpdatedState(currentAreaId)
    LaunchedEffect(roomFollow.isActive, roomFollow.continueAfterLaunch, roomFollow.promptOnMove, isEditMode) {
        // Turning following off, entering edit mode, or turning off continued tracking must also
        // retire a prompt already on screen — otherwise it sits there waiting for an answer to a
        // question no longer asked. Turning *prompting* off is not a reason to stop: the tracker
        // keeps running and the move is opened silently instead (see observeRoomPresence).
        if (!roomFollow.isActive || !roomFollow.continueAfterLaunch || isEditMode) {
            viewModel.cancelRoomMovePrompt()
            return@LaunchedEffect
        }
        if (!roomFollow.promptOnMove) viewModel.cancelRoomMovePrompt()
        while (true) {
            viewModel.observeRoomPresence(latestAreaId)
            delay(2.seconds)
        }
    }

    // Prompting off: a confirmed move opens straight away, with the same guards the prompt path
    // applies — never into a room the admin hid, and never into the room already on screen.
    val autoRoomMove by viewModel.autoRoomMove.collectAsState()
    LaunchedEffect(autoRoomMove, isEditMode, roomFollow.isActive) {
        val target = autoRoomMove ?: return@LaunchedEffect
        // Re-checked here and not just where the move was confirmed: following can be switched off
        // between confirming a move and this effect running, and navigating then would look exactly
        // like the toggle being ignored.
        if (isEditMode || !roomFollow.isActive) return@LaunchedEffect
        if (canOpenRoom(target) && target != latestAreaId) {
            navController.navigate(Screen.RoomDetail.createRoute(target))
        }
        viewModel.consumeAutoRoomMove(target)
    }

    pendingRoomMove?.let { targetAreaId ->
        val roomName = areas.firstOrNull { it.area_id == targetAreaId }?.name
        if (roomName == null || !canOpenRoom(targetAreaId)) {
            LaunchedEffect(targetAreaId) { viewModel.resolveRoomMove(accepted = false) }
        } else {
            RoomMovePrompt(
                roomName = roomName,
                onSwitch = {
                    viewModel.resolveRoomMove(accepted = true)
                    navController.navigate(Screen.RoomDetail.createRoute(targetAreaId))
                },
                onStay = { viewModel.resolveRoomMove(accepted = false) },
                onSilenceUntilRestart = { viewModel.silenceRoomMovePromptUntilRestart() }
            )
        }
    }
    // Sits between either pager and its pages, so a horizontal row that runs out of room stops
    // there instead of turning the rest of the drag into a page change.
    val pagerHandoffBlocker = rememberPagerHandoffBlocker()
    // The pager owns which tab is showing; the bottom bar and the nav graph both defer to it.
    val pagerState = rememberPagerState(pageCount = { screens.size })
    val pagerScope = rememberCoroutineScope()
    val onTabsDestination = currentRoute == TABS_ROUTE
    // Which top-level views currently have a sub-page open (Energy > Solar and friends).
    val openSubPages = remember { mutableStateMapOf<String, Boolean>() }
    val subPageReporter: (String, Boolean) -> Unit = remember(openSubPages) {
        { route, open -> if (open) openSubPages[route] = true else openSubPages.remove(route) }
    }
    // Tabs the user has actually visited, oldest first. Back walks this rather than jumping
    // straight home, so it undoes where you have been instead of discarding it.
    // Re-tapping the tab you are already on returns that view to the top.
    val scrollToTopSignals = remember { mutableStateMapOf<String, Int>() }
    // One history for everywhere the user has been, oldest first, holding tabs and rooms together.
    // Tabs are pages of a pager rather than back-stack entries, so the platform back stack only
    // ever knew part of it.
    //
    // A real stack, not a most-recently-used list. Moving a revisited place to the end instead of
    // pushing it again collapses exactly the history worth keeping: Rooms → a room → Rooms → a
    // room has four steps to walk back through, and deduplication left two. Only an immediately
    // repeated place is skipped, since that is a recomposition rather than a navigation. Capped so
    // a long session cannot grow it without bound; dropping the oldest entry costs nothing, as
    // back reaches Home and stops long before it.
    val history = remember { NavigationHistory() }
    // NavigationHistory is a plain class so it can be unit-tested; this is what tells composition
    // it changed.
    var historyRevision by remember { mutableIntStateOf(0) }
    // Where the user is now, in the same terms as the history. Keyed on the room actually showing
    // rather than on the room pager's page: leaving a room and opening the same one again does not
    // move that pager, so a page-based signal never fired the second time.
    //
    // Only tabs and rooms. Other pushed screens — the battery widget's — are ordinary back-stack
    // entries that the nav graph pops correctly on its own; recording them here would leave an
    // entry behind after that pop, and back from the tab underneath would walk straight into the
    // screen the user had just left.
    val currentPlace: VisitedPlace? = when {
        onRoomDetail -> currentAreaId?.let(VisitedPlace::Room)
        onTabsDestination -> VisitedPlace.Tab(pagerState.settledPage)
        else -> null
    }
    // Simply reports wherever the screen says it is. NavigationHistory decides what that means —
    // in particular it ignores the straggling report of the page back has just left, which is the
    // one thing that made this loop. Earlier attempts tried to suppress that report by timing
    // instead: a flag held across the navigation, then a wait for composition to catch up. Both
    // depended on guessing when the screen would agree with the nav graph, and both were wrong.
    LaunchedEffect(currentPlace) {
        val place = currentPlace ?: return@LaunchedEffect
        history.visit(place)
        historyRevision++
    }
    // Recomputed whenever the history changes, so the back handler's enabled state follows it.
    val previousPlace = remember(historyRevision) { history.previous() }
    val roomsIndex = screens.indexOfFirst { it.route == Screen.Rooms.route }
    val rememberedRoom = remember(historyRevision, roomsIndex) { history.roomToReopen(roomsIndex) }
    val currentTopLevelIndex = if (onTabsDestination) pagerState.currentPage else -1
    // A pager holds several pages composed at once, so a state update landing mid-swipe recomposes
    // every one of them. Room pages are heavy enough that this costs frames — which is why room
    // swiping stuttered while tab swiping (lighter pages) did not. Updates wait for the swipe.
    LaunchedEffect(pagerState, roomPagerState, viewModel) {
        snapshotFlow { pagerState.isScrollInProgress || roomPagerState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { scrolling -> viewModel.setUiUpdatesPaused(scrolling) }
    }
    // Hiding a tab (or an admin revoking one) can leave the pager past the end of a now-shorter list.
    LaunchedEffect(screens.size) {
        if (pagerState.currentPage > screens.lastIndex && screens.isNotEmpty()) {
            pagerState.scrollToPage(screens.lastIndex)
        }
    }
    val navigateToTopLevel: (Screen) -> Unit = { screen ->
        val index = screens.indexOfFirst { it.route == screen.route }
        if (index >= 0 && onTabsDestination && pagerState.currentPage == index) {
            // Already here: the tap means "take me back to the top", not "go to this tab".
            scrollToTopSignals[screen.route] = (scrollToTopSignals[screen.route] ?: 0) + 1
        } else if (index >= 0) {
            // Rooms remembers the room that was open. Coming back to the tab from another view
            // reopens it, the same way back from that view does — landing on the list instead
            // would throw away the room the user was working in. Only when leaving a room, or
            // after backing out of one, does the tab mean the list itself.
            val reopenRoom = rememberedRoom
                ?.takeIf { screen.route == Screen.Rooms.route && !onRoomDetail }
                ?.takeIf { areaId -> visibleRooms.any { it.area_id == areaId } }
            // Read before the pop, because after it there is no detail screen left to ask. The
            // room pager owns which room is showing, so the areaId the route was opened with may
            // be several swipes stale — take the room actually on screen.
            // Tapping Rooms while in a room is going *up* to the list, not away to another view.
            // Forgetting the room here is what keeps that meaning: without it the next visit to
            // the tab would reopen the room the user had just asked to leave.
            // Tapping Rooms from inside a room shows the list, and that list becomes the top of
            // the history like anywhere else. The room is deliberately left in it: back still
            // returns to it, and coming back to the tab later still reopens it, which is what
            // "remember the state I left the page in" means.
            // A tap is a navigation in its own right, so the page it lands on must count even if
            // that is the page just backed out of.
            history.forgetLastLeft()
            pagerScope.launch {
                if (reopenRoom != null) {
                    // Put the room pager on the right page and push the room *before* the tab
                    // pager moves. Animating first showed the room list for the length of that
                    // animation, which read as the app forgetting and then remembering.
                    visibleRooms.indexOfFirst { it.area_id == reopenRoom }
                        .takeIf { it >= 0 }
                        ?.let { roomPagerState.scrollToPage(it) }
                    if (!onTabsDestination) navController.popBackStack(TABS_ROUTE, inclusive = false)
                    navController.navigate(Screen.RoomDetail.createRoute(reopenRoom))
                    // Moved underneath the room, so backing out lands on the list rather than on
                    // the tab this tap came from.
                    pagerState.scrollToPage(index)
                } else if (!onTabsDestination) {
                    // Leaving a room or the battery screen. The pager is moved *before* the pop,
                    // while that screen still covers it: popping first leaves the pager settled on
                    // whatever tab was underneath, and that tab gets recorded as somewhere the
                    // user visited — putting a phantom step into the back history between the
                    // room and the tab actually asked for.
                    pagerState.scrollToPage(index)
                    navController.popBackStack(TABS_ROUTE, inclusive = false)
                } else {
                    pagerState.animateScrollToPage(index)
                }
            }
        }
    }
    // Tab paging is the pager's job and room paging is the room pager's, so nothing drives a
    // route-level swipe any more. What is left is the ordinary push/pop into a room or the battery
    // widget, which slides in from the trailing edge like any detail screen.
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.values.any { it }) viewModel.startLocationReporting(context)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    // Google Play prominent disclosure: never launch a location permission prompt cold. If location
    // reporting is enabled but the permission is missing, the disclosure dialog is shown first and
    // the request only launches on "Agree".
    var showLocationDisclosure by remember { mutableStateOf(false) }
    val locationPermissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    if (showLocationDisclosure) {
        com.jimz011apps.hki7.ui.components.LocationDisclosureDialog(
            onAgree = {
                showLocationDisclosure = false
                permissionLauncher.launch(locationPermissions)
            },
            onDismiss = { showLocationDisclosure = false }
        )
    }

    LaunchedEffect(Unit) {
        // Demo sessions have no server to report to and must not open with surprise permission
        // prompts (Google Play reviewers see the demo first).
        val needsRealLocation = prefs.homeAssistantInstances.first().any { instance ->
            instance.locationEnabled && !isDemoServerUrl(instance.primaryUrl)
        }
        if (!needsRealLocation) return@LaunchedEffect
        val hasLocation = locationPermissions.any {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (hasLocation) viewModel.startLocationReporting(context) else showLocationDisclosure = true
        // Only API 33+ has a notification permission to ask for; below that they're already on.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // No battery-optimization exemption prompt: presence is event-driven (geofences) and the
        // periodic refresh runs under WorkManager, both of which work while the app is Dozed. Letting
        // the OS power-manage us normally is the point — it's how the official app sips battery.
    }

    // Left-edge swipe opens the notification panel (history of notify.mobile_app_* messages).
    // The drawer's own gestures stay off while closed so the panel is completely hidden; opening
    // is driven by our edge detector below, which works alongside the system back gesture: the
    // upper-left edge strip is excluded from the back gesture (Android honors up to 200dp of
    // exclusion per edge), so a swipe starting there opens the panel instead of navigating back.
    // Both panels are dragged rather than toggled: their progress is what the edge gesture writes
    // to, so the sheet is wherever the finger has taken it and settles when the finger lifts.
    val notificationPanel = remember { EdgePanelState() }
    val instancePanel = remember { EdgePanelState() }
    val drawerScope = rememberCoroutineScope()
    // Coming back after a long time in the background: a panel caught mid-close stays composed at
    // an invisible fraction, and its scrim covers the whole app. Shut anything not meant to be open.
    val panelLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(panelLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                drawerScope.launch { notificationPanel.settleClosedIfNotOpen() }
                drawerScope.launch { instancePanel.settleClosedIfNotOpen() }
            }
        }
        panelLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { panelLifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // One action for back, everywhere inside the app: go to the previous place, and keep going
    // until Home. Only from Home does back leave the app. It is registered here for the tab pager
    // and again inside the room NavHost destination below. Navigation Compose installs its own
    // back callback after this root one, so without the inner registration it wins in a room and
    // pops to the Rooms list before this history ever sees the gesture.
    //
    // This used to be two handlers with two histories, which is why it behaved differently
    // depending on where you were: a tab with nothing recorded behind it fell through to the
    // system and closed the app from the middle of the app, and a room walked a separate list that
    // knew nothing about the tabs.
    val homeIndex = screens.indexOfFirst { it.route == Screen.Home.route }
    val onHome = onTabsDestination && homeIndex >= 0 && pagerState.currentPage == homeIndex
    val navigateBackThroughHistory: () -> Unit = {
        pagerScope.launch {
            val previous = history.back()
            historyRevision++
            if (previous == null) {
                // Nothing recorded behind this. Home is the floor, not the exit: the next back
                // from there is the one that closes the app.
                if (homeIndex < 0) return@launch
                if (onTabsDestination) {
                    pagerState.animateScrollToPage(homeIndex)
                } else {
                    pagerState.scrollToPage(homeIndex)
                    navController.popBackStack(TABS_ROUTE, inclusive = false)
                }
                // back() emptied the history, so Home has to go back on it: without this the
                // handler would still be enabled with nothing behind it.
                history.forgetLastLeft()
                history.visit(VisitedPlace.Tab(homeIndex))
                historyRevision++
                return@launch
            }
            when (previous) {
                is VisitedPlace.Tab -> {
                    if (previous.index !in screens.indices) return@launch
                    if (onTabsDestination) {
                        pagerState.animateScrollToPage(previous.index)
                    } else {
                        // Same ordering as a tab tap: position the pager while the room still
                        // covers it, so the tab underneath is never briefly the current place.
                        pagerState.scrollToPage(previous.index)
                        navController.popBackStack(TABS_ROUTE, inclusive = false)
                    }
                }
                is VisitedPlace.Room -> {
                    val page = visibleRooms.indexOfFirst { it.area_id == previous.areaId }
                    if (page < 0) return@launch
                    if (onRoomDetail) {
                        // Already in the room pager: this is a page change, not a navigation.
                        roomPagerState.animateScrollToPage(page)
                    } else {
                        // Position the pager before pushing, so the room arrives showing itself
                        // rather than sliding across from whichever room was last open.
                        roomPagerState.scrollToPage(page)
                        navController.navigate(Screen.RoomDetail.createRoute(previous.areaId))
                    }
                }
            }
        }
    }
    androidx.activity.compose.BackHandler(
        enabled = (onTabsDestination || onRoomDetail) && !isEditMode && (previousPlace != null || !onHome),
        onBack = navigateBackThroughHistory
    )
    // isOpen reads the settle *target*, so back works from the instant a drag commits rather than
    // only once the sheet has finished arriving. Keyed on the target and not the settled value, this
    // also closes the window where back used to fall through to the NavHost mid-animation and — from
    // the first tab — close the app instead of the panel that had just been opened.
    androidx.activity.compose.BackHandler(enabled = notificationPanel.isOpen) {
        drawerScope.launch { notificationPanel.close() }
    }
    androidx.activity.compose.BackHandler(enabled = instancePanel.isOpen) {
        drawerScope.launch { instancePanel.close() }
    }
    val density = LocalDensity.current
    val windowInfo = LocalWindowInfo.current
    // Arabic mirrors the whole app, and the edge panels are defined by reading direction rather
    // than by pixels — so the strips they open from, and the way they slide, follow this.
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Height the three-button navigation bar occupies (0 under gesture navigation): pages add it to
    // their bottom scroll reserve so content still clears the floating bar once that bar moves up.
    val systemButtonBarInset = WindowInsets.tappableElement.asPaddingValues().calculateBottomPadding()
    val edgeStripWidthPx = with(density) { 28.dp.toPx() }
    val edgeStripTopPx = with(density) { 56.dp.toPx() }
    // Was 200dp. Every pixel of this strip is a pixel where the system back gesture does not work,
    // and it sat exactly where the on-screen back arrow is — so back appeared broken on the edge
    // people reach for first. Trimmed to a short band beside the header, with the panel also
    // reachable from the pull-down header menu (a swipe is no longer the only way in).
    val edgeStripHeightPx = with(density) { 88.dp.toPx() }
    val instanceStripHeightPx = with(density) { (if (headerVisible) 88.dp else 72.dp).toPx() }
    val screenWidthPx = windowInfo.containerSize.width.toFloat()
    // Hosted here rather than on the page, because the drawer sheet is a sibling of the page and
    // cannot see anything the page provides — and the drawer is where the deep link comes from.
    var settingsRoute by remember { mutableStateOf<String?>(null) }
    // One of Home Assistant's own pages (path, title), hosted here rather than inside the settings
    // dialog. A WebView inside a Dialog nested in another Dialog gets its own window, and the
    // frontend rendered nothing there; in the main composition it is an ordinary view, like the
    // onboarding login.
    var haPage by remember { mutableStateOf<Pair<String, String>?>(null) }
    // The settings Dialog must be dismissed before its WebView replacement opens, otherwise the
    // separate dialog window remains above the page. Remember that origin so closing HA recreates
    // the settings menu instead of dropping the user on the dashboard underneath.
    var reopenSettingsAfterHaPage by remember { mutableStateOf(false) }
    // Settings itself is destroyed while the WebView is showing, so its internal ScrollState is
    // destroyed with it. Keep the menu offset beside the HA return flag, in the parent that stays
    // composed, and feed it into the replacement dialog when HA closes.
    var settingsMenuScrollOffset by remember { mutableIntStateOf(0) }
    val openHaPageFromSettings: (String, String, Int) -> Unit = { path, title, menuScrollOffset ->
        reopenSettingsAfterHaPage = true
        settingsMenuScrollOffset = menuScrollOffset
        haPage = path to title
    }
    settingsRoute?.let { route ->
        // Provided again here: this dialog is a sibling of the page, so it sits outside the
        // provider below and would otherwise see no opener and hide the Home Assistant links.
        CompositionLocalProvider(
            com.jimz011apps.hki7.ui.components.LocalOpenHaPage provides openHaPageFromSettings
        ) {
            SettingsDialog(
                prefs = prefs,
                viewModel = viewModel,
                onDismiss = { settingsRoute = null },
                initialRoute = route,
                initialMenuScrollOffset = if (route == "menu") settingsMenuScrollOffset else 0,
            )
        }
    }
    CompositionLocalProvider(
        LocalOpenNotifications provides { drawerScope.launch { notificationPanel.open() } },
        LocalOpenSettingsRoute provides { route: String ->
            drawerScope.launch { notificationPanel.close() }
            // A normal Settings opening is a fresh visit. Only the special return from an embedded
            // HA page bypasses this opener and therefore retains its captured menu position.
            settingsMenuScrollOffset = 0
            settingsRoute = route
        },
        LocalCameraFullscreenLauncher provides launchFullscreenCamera,
        // Reaches every settings entry point, not just the one MainApp opens itself: the page
        // header has its own, and a callback threaded through only the first left the other doing
        // nothing when its Home Assistant links were tapped.
        com.jimz011apps.hki7.ui.components.LocalOpenHaPage provides openHaPageFromSettings,
        com.jimz011apps.hki7.ui.components.LocalOpenTopLevelRoute provides { route: String ->
            val target = screens.firstOrNull { it.route == route }
            if (target != null) {
                navigateToTopLevel(target)
            } else if (route == Screen.Battery.route) {
                // Hidden from the bar: there is no tab to land on, so the pushed view is all that
                // is left — with its own back arrow, which is the behaviour being avoided above.
                navController.navigate(Screen.Battery.WIDGET_ROUTE)
            } else if (route == Screen.NzbHydra.route) {
                navController.navigate(Screen.NzbHydra.STANDALONE_ROUTE)
            } else if (route == Screen.Unifi.route) {
                navController.navigate(Screen.Unifi.STANDALONE_ROUTE)
            } else if (route == Screen.Unraid.route) {
                navController.navigate(Screen.Unraid.STANDALONE_ROUTE)
            } else if (route == Screen.Immich.route) {
                navController.navigate(Screen.Immich.STANDALONE_ROUTE)
            } else if (route == Screen.Stash.route) {
                navController.navigate(Screen.Stash.STANDALONE_ROUTE)
            } else if (route == Screen.CalibreWeb.route) {
                navController.navigate(Screen.CalibreWeb.STANDALONE_ROUTE)
            } else if (route == Screen.House3d.route) {
                navController.navigate(Screen.House3d.STANDALONE_ROUTE)
            }
            true
        }
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            // Match the page background so the mini-player inset never shows as a gray strip.
            .background(appColors.background)
            .systemGestureExclusion {
                // Carve the notification panel's edge out of the system back gesture (Pixel-style
                // gesture nav) so swipes starting there reach the app. It follows reading direction
                // with the panel itself: the leading edge is the left in English, the right in
                // Arabic, and the exclusion has to be on whichever side the panel actually opens
                // from or the gesture is blocked on one side and dead on the other.
                val leading = if (isRtl) screenWidthPx - edgeStripWidthPx else 0f
                Rect(leading, edgeStripTopPx, leading + edgeStripWidthPx, edgeStripTopPx + edgeStripHeightPx)
            }
            .systemGestureExclusion {
                // The instance switcher mirrors it on the trailing edge.
                val trailing = if (isRtl) 0f else screenWidthPx - edgeStripWidthPx
                Rect(trailing, edgeStripTopPx, trailing + edgeStripWidthPx, edgeStripTopPx + instanceStripHeightPx)
            }
            .pointerInput(isEditMode, haPage) {
                if (isEditMode || haPage != null) return@pointerInput
                // Paging belongs to the HorizontalPager below; this only watches the two edge
                // strips, and drags the matching panel open under the finger rather than firing it
                // open once a threshold is passed. It consumes movement once the drag is committed,
                // which is what stops the pager acting on the same gesture.
                awaitEdgePanelDrags(
                    scope = drawerScope,
                    stripWidthPx = edgeStripWidthPx,
                    startStrip = edgeStripTopPx..(edgeStripTopPx + edgeStripHeightPx),
                    endStrip = edgeStripTopPx..(edgeStripTopPx + instanceStripHeightPx),
                    start = notificationPanel,
                    end = instancePanel,
                    rtl = isRtl
                )
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.any { it.pressed }) viewModel.noteUserActivity()
                    }
                }
            }
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { contentPadding ->
            CompositionLocalProvider(
                LocalMediaPlayerBarInset provides systemButtonBarInset + if (!isEditMode) {
                    (if (activeMediaPlayers.isNotEmpty() && !mediaBarDismissed) 86.dp else 0.dp) +
                        (if (showConnectionBar) 62.dp else 0.dp) +
                        // The room indicator is one more floating thing in the bottom stack, so the
                        // page has to reserve room for it too — otherwise a room's last row of
                        // content scrolls to a stop underneath the pill.
                        (if (showRoomPagerIndicator) PagerIndicatorHeight else 0.dp)
                } else 0.dp
            ) {
                NavHost(
                    navController,
                    startDestination = TABS_ROUTE,
                    // Pages add this overlay height to their scroll content, not their background.
                    modifier = Modifier.fillMaxSize().padding(contentPadding),
                    // Detail screens push in from the trailing edge and pop back out the same way.
                    // The redirect destinations below never render anything, so giving them the
                    // same transition costs nothing.
                    enterTransition = { slideInHorizontally(tween(230)) { it } + fadeIn(tween(150)) },
                    exitTransition = { slideOutHorizontally(tween(230)) { -it / 4 } + fadeOut(tween(150)) },
                    popEnterTransition = { slideInHorizontally(tween(230)) { -it / 4 } + fadeIn(tween(150)) },
                    popExitTransition = { slideOutHorizontally(tween(230)) { it } + fadeOut(tween(150)) }
                ) {
                // Every bottom-bar tab lives inside one pager destination now, so a horizontal drag
                // moves the pages under the finger and can be reversed mid-gesture — the previous
                // detector committed at a fixed distance and then ignored the rest of the drag.
                composable(TABS_ROUTE) {
                    // One notification grabber for the whole pager, reported by whichever page is
                    // current. Drawn by each page it travelled with every swipe.
                    val grabberTops = remember { androidx.compose.runtime.mutableStateMapOf<Int, androidx.compose.ui.unit.Dp>() }
                    Box(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(
                        com.jimz011apps.hki7.ui.components.LocalSubPageReporter provides subPageReporter,
                        com.jimz011apps.hki7.ui.components.LocalScrollToTopSignals provides scrollToTopSignals
                    ) {
                    HorizontalPager(
                        state = pagerState,
                        // Same as the room pager: composing the neighbour while idle rather than in
                        // the first frames of the drag is what makes paging feel fluid. This was 0
                        // only because Energy used to start fetching as soon as it was composed —
                        // its root effects now wait for `isActive` below, so the cost is gone.
                        beyondViewportPageCount = 1,
                        // Paging works from a view's sub-page too (Energy › Solar and friends):
                        // locking it there left people stuck after swiping back onto a view that
                        // was still showing a sub-page. Back still leaves the sub-page itself.
                        userScrollEnabled = !isEditMode,
                        modifier = Modifier.fillMaxSize()
                    ) { page ->
                        // settledPage, not currentPage: currentPage flips at the halfway point of a
                        // drag, which would start a page's loads for a swipe the user reverses.
                        val isSettled = pagerState.settledPage == page
                        val reportGrabber: (androidx.compose.ui.unit.Dp?) -> Unit = remember(page) {
                            { top -> if (top == null) grabberTops.remove(page) else grabberTops[page] = top }
                        }
                        CompositionLocalProvider(
                            com.jimz011apps.hki7.ui.components.LocalNotificationGrabberReporter provides reportGrabber,
                            com.jimz011apps.hki7.ui.components.LocalPageOnScreen provides isSettled
                        ) {
                        // The 3D home holds an Android view, and with one on the page Android asks the
                        // app to pick a focus when a dialog closes after a key press. The first
                        // candidate is the composed neighbour, and the pager scrolled over to it.
                        val besideHouse3d = !isSettled && screens.getOrNull(pagerState.settledPage) == Screen.House3d
                        Box(
                            Modifier
                                .fillMaxSize()
                                .nestedScroll(pagerHandoffBlocker)
                                .focusProperties { onEnter = { if (besideHouse3d) cancelFocusChange() } }
                                .focusGroup()
                        ) {
                            when (val screen = screens.getOrNull(page)) {
                                Screen.Home -> HAHomeScreen(viewModel, navController)
                                Screen.Rooms -> RoomsScreen(viewModel, navController)
                                Screen.Security -> SecurityScreen(viewModel)
                                Screen.Energy -> EnergyScreen(viewModel, isActive = isSettled)
                                Screen.Climate -> CompositionLocalProvider(
                                    com.jimz011apps.hki7.ui.components.LocalDialogNavController provides navController
                                ) { ClimateScreen(viewModel) }
                                Screen.Battery -> BatteryScreen(viewModel, navController, showBackButton = false)
                                Screen.Unifi -> UnifiScreen(viewModel)
                                Screen.Unraid -> UnraidScreen(viewModel)
                                Screen.NzbHydra -> NzbHydraScreen(viewModel)
                                Screen.Immich -> ImmichScreen(viewModel)
                                Screen.Stash -> StashScreen(viewModel)
                                Screen.CalibreWeb -> CalibreWebScreen(viewModel)
                                Screen.House3d -> CompositionLocalProvider(
                                    com.jimz011apps.hki7.ui.components.LocalDialogNavController provides navController
                                ) { House3dScreen(viewModel) }
                                is Screen.Custom -> HAHomeScreen(
                                    viewModel,
                                    navController,
                                    widgetAreaId = "__custom_page_${screen.page.id}__",
                                    customPage = screen.page
                                )
                                else -> Unit
                            }
                        }
                        }
                    }
                }
                    PagerNotificationGrabber(grabberTops, pagerState)
                    }
                }
                // The tab routes stay registered as redirects. Dashboard buttons, badges, and popups
                // all navigate by route through handleActionOutcome/navRouteForTarget, and keeping
                // them resolvable means none of those call sites had to learn about the pager.
                //
                // Registered here, at graph level. They used to sit inside the tabs destination's
                // content, which ran `composable(...)` again on every recomposition of the pager
                // host — six destinations added to an already-built graph per swipe, never used
                // and never freed, which is part of what made long sessions sluggish.
                topLevelRedirectRoutes.forEach { route ->
                    composable(route) {
                        LaunchedEffect(Unit) {
                            navController.popBackStack()
                            screens.indexOfFirst { it.route == route }
                                .takeIf { it >= 0 }
                                ?.let { pagerState.animateScrollToPage(it) }
                        }
                    }
                }
                composable(Screen.Battery.WIDGET_ROUTE) { BatteryScreen(viewModel, navController, showBackButton = true) }
                composable(Screen.NzbHydra.STANDALONE_ROUTE) { NzbHydraScreen(viewModel, onBack = { navController.popBackStack() }) }
                composable(Screen.Unifi.STANDALONE_ROUTE) { UnifiScreen(viewModel, onBack = { navController.popBackStack() }) }
                composable(Screen.Unraid.STANDALONE_ROUTE) { UnraidScreen(viewModel, onBack = { navController.popBackStack() }) }
                composable(Screen.Immich.STANDALONE_ROUTE) { ImmichScreen(viewModel, onBack = { navController.popBackStack() }) }
                composable(Screen.Stash.STANDALONE_ROUTE) { StashScreen(viewModel, onBack = { navController.popBackStack() }) }
                composable(Screen.CalibreWeb.STANDALONE_ROUTE) { CalibreWebScreen(viewModel, onBack = { navController.popBackStack() }) }
                composable(Screen.House3d.STANDALONE_ROUTE) {
                    CompositionLocalProvider(
                        com.jimz011apps.hki7.ui.components.LocalDialogNavController provides navController
                    ) { House3dScreen(viewModel, onBack = { navController.popBackStack() }) }
                }
                composable(
                    route = Screen.CUSTOM_PAGE_ROUTE,
                    arguments = listOf(navArgument("pageId") { type = NavType.StringType })
                ) { backStackEntry ->
                    val pageId = backStackEntry.arguments?.getString("pageId").orEmpty()
                    LaunchedEffect(pageId) {
                        navController.popBackStack()
                        screens.indexOfFirst { it is Screen.Custom && it.page.id == pageId }
                            .takeIf { it >= 0 }
                            ?.let { pagerState.animateScrollToPage(it) }
                    }
                }
                composable(
                    route = Screen.RoomDetail.route,
                    arguments = listOf(navArgument("areaId") { type = NavType.StringType })
                ) { backStackEntry ->
                    val areaId = backStackEntry.arguments?.getString("areaId") ?: ""
                    // This must live inside the destination, after NavHost has installed its own
                    // callback. BackHandler dispatches to the last enabled callback, so this one
                    // gets the room gesture and walks the shared room/tab history instead of the
                    // nav controller first popping the whole room pager to the Rooms list. Dialog
                    // and sub-page handlers are composed later inside RoomDetailScreen and still
                    // correctly take precedence over it. The edge panels are composed outside the
                    // NavHost, so handle them here as well or this later callback would outrank
                    // their own close handlers while a room is showing.
                    androidx.activity.compose.BackHandler(
                        enabled = visibleRooms.isNotEmpty() && !isEditMode,
                    ) {
                        when {
                            instancePanel.isOpen -> drawerScope.launch { instancePanel.close() }
                            notificationPanel.isOpen -> drawerScope.launch { notificationPanel.close() }
                            else -> navigateBackThroughHistory()
                        }
                    }
                    // The route argument only picks the starting room; from there the pager owns
                    // which one is showing. Every entry point (room list, room following, dashboard
                    // actions) therefore lands on the right page without knowing about the pager.
                    LaunchedEffect(areaId, visibleRooms) {
                        visibleRooms.indexOfFirst { it.area_id == areaId }
                            .takeIf { it >= 0 && it != roomPagerState.currentPage }
                            ?.let { roomPagerState.scrollToPage(it) }
                    }
                    if (visibleRooms.isEmpty()) {
                        LaunchedEffect(Unit) { navController.popBackStack() }
                    } else {
                        // Same single grabber as the tab pager: drawn by each room it slid along
                        // with the header on every swipe.
                        val roomGrabberTops = remember { androidx.compose.runtime.mutableStateMapOf<Int, androidx.compose.ui.unit.Dp>() }
                        Box(Modifier.fillMaxSize()) {
                        HorizontalPager(
                            state = roomPagerState,
                            // A room screen is by far the heaviest page in the app. At 0 the pager
                            // composes the neighbour during the first frames of the drag, which is
                            // exactly when there is no budget for it and is what made room paging
                            // feel choppy next to the tabs. Composing it one page ahead moves that
                            // work into the idle time after the previous swipe settles.
                            beyondViewportPageCount = 1,
                            // Identity follows the room, not the slot, so reordering or hiding a
                            // room re-associates pages instead of rebuilding the neighbours.
                            key = { page -> visibleRooms.getOrNull(page)?.area_id ?: page.toString() },
                            userScrollEnabled = !isEditMode,
                            modifier = Modifier.fillMaxSize()
                        ) { page ->
                            val reportRoomGrabber: (androidx.compose.ui.unit.Dp?) -> Unit = remember(page) {
                                { top -> if (top == null) roomGrabberTops.remove(page) else roomGrabberTops[page] = top }
                            }
                            visibleRooms.getOrNull(page)?.let { room ->
                                CompositionLocalProvider(
                                    com.jimz011apps.hki7.ui.components.LocalNotificationGrabberReporter provides reportRoomGrabber,
                                    com.jimz011apps.hki7.ui.components.LocalPageOnScreen provides (roomPagerState.settledPage == page)
                                ) {
                                Box(Modifier.fillMaxSize().nestedScroll(pagerHandoffBlocker)) {
                                    RoomDetailScreen(room.area_id, viewModel, navController)
                                }
                                }
                            }
                        }
                        PagerNotificationGrabber(roomGrabberTops, roomPagerState)
                        }
                    }
                }
                }
            }
        }

        NotificationBannerHost(viewModel, Modifier.align(Alignment.TopCenter))
        NfcScanResultBanner(viewModel, Modifier.align(Alignment.TopCenter))

        // Popup actions can fire from any surface (buttons, badges, dialog nav bars), so their
        // dialog is hosted here once instead of being threaded through every screen.
        CustomPopupHost(viewModel, navController)
        // Likewise what a tapped notification opens: an `entityId:` dialog or its video.
        NotificationTargetHost(viewModel)

        // Opaque strip behind three-button navigation, painted over the page but under the floating
        // bar, so scrolling content no longer shows through the system buttons. Collapses to nothing
        // under gesture navigation, where the inset is 0 and content is meant to run to the edge.
        if (systemButtonBarInset > 0.dp) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(systemButtonBarInset)
                    .background(appColors.background)
            )
        }

        // When the bar is too narrow for every tab (small screens / many tabs), fall back to
        // fixed-width tabs in a horizontally scrollable row instead of squeezing weight()-tabs.
        val screenWidth = with(density) { windowInfo.containerSize.width.toDp() }
        // 64.dp is the bar's own horizontal padding (32.dp a side); the tabs themselves are measured
        // at the width the scrollable row actually gives them.
        val navBarScrollable = !isEditMode && (screenWidth - 64.dp) < HKIBottomBarTabWidth * screens.size
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                // Lift the whole bottom stack clear of three-button navigation, tucking it 8dp back
                // down so it sits close to the system buttons rather than floating well above them
                // (the bar carries its own 15dp gap). Zero under gesture navigation, where
                // tappableElement reports no inset and the bar keeps its usual position.
                .padding(bottom = (systemButtonBarInset - 8.dp).coerceAtLeast(0.dp))
        ) {
        // How many rooms there are and where you are among them — the one thing the room swipe
        // never told anyone. A sibling of the media and nav bars rather than an overlay on them, so
        // the bottom stack lays out in order and the Column's own inset keeps the whole lot clear
        // of three-button navigation.
        if (showRoomPagerIndicator) {
            PagerIndicator(
                pageCount = visibleRooms.size,
                currentPage = roomPagerState.currentPage,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 10.dp)
            )
        }
        if (!isEditMode) {
            when {
                showConnectionBar -> HomeAssistantConnectionBar(
                    status = connectionStatus,
                    restartPhase = homeAssistantRestartPhase,
                    isAutoGenerating = autoGenerationPending,
                    connectionError = connectionError,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp)
                )
                switchedConnectionRoute != null -> HomeAssistantConnectionSwitchBar(
                    switchedConnectionRoute!!,
                    Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp)
                )
            }
        }
        AnimatedVisibility(
            visible = activeMediaPlayers.isNotEmpty() && !isEditMode && !mediaBarDismissed,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
        ) {
            MediaPlayerMiniBar(
                players = activeMediaPlayers,
                currentUrl = currentUrl,
                viewModel = viewModel,
                onOpen = { mediaDialogEntityId = it.entity_id },
                modifier = Modifier
                    .padding(start = 20.dp, end = 20.dp, bottom = 6.dp)
                    // Swipe the bar down to dismiss it (vertical only; the pager still takes horizontal swipes).
                    .pointerInput(Unit) {
                        var drag = 0f
                        detectVerticalDragGestures(
                            onDragEnd = { drag = 0f },
                            onDragCancel = { drag = 0f },
                            onVerticalDrag = { _, amount ->
                                drag += amount
                                if (drag > 40.dp.toPx()) {
                                    mediaBarDismissed = true
                                    drag = 0f
                                }
                            }
                        )
                    }
            )
        }
        val canRestoreMediaBar = activeMediaPlayers.isNotEmpty() && !isEditMode && mediaBarDismissed
        Box(contentAlignment = Alignment.TopCenter) {
        HKIBottomBar(
            horizontalPadding = 32.dp,
            scrollable = navBarScrollable,
            // Keeps the active tab centred once the bar overflows, so paging to the last tab no
            // longer leaves the indicator off-screen. Edit mode shows undo/redo/done, not tabs.
            selectedIndex = if (isEditMode) null else currentTopLevelIndex.takeIf { it >= 0 },
            // A swipe on the bar steps to the neighbouring tab, never to the next room: on a room
            // (or the battery widget) it moves from the tab that screen belongs to.
            onSwipe = if (isEditMode) null else { forward ->
                val from = when {
                    currentTopLevelIndex >= 0 -> currentTopLevelIndex
                    currentRoute == Screen.RoomDetail.route -> roomsIndex
                    currentRoute == Screen.Battery.WIDGET_ROUTE -> screens.indexOfFirst { it == Screen.Battery }
                    else -> -1
                }
                if (from >= 0) screens.getOrNull(if (forward) from + 1 else from - 1)?.let(navigateToTopLevel)
            },
            // While the media bar is tucked away, a swipe up on the nav bar brings it back.
            modifier = if (canRestoreMediaBar) Modifier.pointerInput(Unit) {
                var drag = 0f
                detectVerticalDragGestures(
                    onDragEnd = { drag = 0f },
                    onDragCancel = { drag = 0f },
                    onVerticalDrag = { _, amount ->
                        drag += amount
                        if (drag < -40.dp.toPx()) {
                            mediaBarDismissed = false
                            mediaBarRevealGeneration++
                            drag = 0f
                        }
                    }
                )
            } else Modifier
        ) {
            if (isEditMode) {
                EditNavButton(
                    Icons.AutoMirrored.Filled.Undo,
                    stringResource(R.string.action_undo),
                    enabled = canUndo
                ) { viewModel.undo() }
                EditNavButton(
                    Icons.AutoMirrored.Filled.Redo,
                    stringResource(R.string.action_redo),
                    enabled = canRedo
                ) { viewModel.redo() }
                EditNavButton(
                    Icons.Default.CheckCircle,
                    stringResource(R.string.ui_done_e9b450d)
                ) { viewModel.toggleEditMode() }
            } else {
                screens.forEachIndexed { index, screen ->
                        // Selection follows the pager while the tabs are showing. A detail screen
                        // pushed on top keeps its originating tab lit — a room belongs to Rooms, the
                        // battery widget to Battery — so the bar never reads as "nothing selected".
                        val isSelected = when {
                            currentRoute == Screen.RoomDetail.route -> screen == Screen.Rooms
                            currentRoute == Screen.Battery.WIDGET_ROUTE -> screen == Screen.Battery
                            else -> onTabsDestination && pagerState.currentPage == index
                        }

                        Column(
                            modifier = Modifier
                                .then(
                                    // weight() needs a bounded row; scrollable rows use fixed-width tabs.
                                    // The width must stay HKIBottomBarTabWidth — the bar computes its
                                    // scroll-into-view offset from it.
                                    if (navBarScrollable) Modifier.width(HKIBottomBarTabWidth) else Modifier.weight(1f)
                                )
                                .fillMaxHeight()
                                .clickable { navigateToTopLevel(screen) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 56.dp, height = 32.dp)
                                    .clip(itemCornerShape())
                                    .background(if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent),
                                contentAlignment = Alignment.Center
                            ) {
                                val iconTint = if (isSelected) MaterialTheme.colorScheme.primary else appColors.onMuted
                                if (screen.mdiIcon != null) {
                                    MdiIcon(
                                        name = screen.mdiIcon,
                                        tint = iconTint,
                                        size = 24.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = screen.icon,
                                        contentDescription = null,
                                        tint = iconTint,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                            Text(
                                text = screen.localizedTitle(),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSelected) appColors.onSurface else appColors.onMuted,
                                fontSize = 10.sp
                            )
                        }
                    }
            }
        }
        // Handlebar affordance: shows when the media bar is tucked away; swipe up here to restore it.
        if (canRestoreMediaBar) {
            Box(
                Modifier
                    .padding(top = 7.dp)
                    .size(width = 34.dp, height = 4.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.9f), RoundedCornerShape(2.dp))
            )
        }
        }
        }

        mediaDialogEntityId?.let { id ->
            val player = mediaPlayers.find { it.entity_id == id }?.withDisplayName(mediaPlayerNames[id])
            if (player != null) {
                HKIMediaPlayerDialog(player, viewModel, currentUrl) { mediaDialogEntityId = null }
            } else {
                mediaDialogEntityId = null
            }
        }

        // A hard connection failure always needs an actionable screen. Cached entities and a
        // connection that succeeded earlier in this Activity must not hide the failure on a real
        // device, where both are much more likely than on a clean emulator install.
        if (connectionStatus == ConnectionStatus.ERROR &&
            showConnectionIssueUi &&
            homeAssistantRestartPhase == HomeAssistantRestartPhase.NONE
        ) {
            ConnectionErrorOverlay(viewModel)
        }

        // Both edge panels are drawn here, above the page and below the dialogs, so their scrim
        // covers the content while the sheet itself stays clear of anything modal.
        EdgePanel(
            state = notificationPanel,
            edge = PanelEdge.Start,
            scope = drawerScope,
            containerColor = appColors.background,
            contentColor = appColors.onSurface
        ) {
            // The panel is composed only while it is at least partly on screen, but the Events
            // tab's logbook subscription should not start for a drag that gets abandoned — so it
            // waits until the panel is actually being looked at rather than merely peeking.
            NotificationPanel(viewModel, isVisible = notificationPanel.isOpen)
        }

        EdgePanel(
            state = instancePanel,
            edge = PanelEdge.End,
            scope = drawerScope,
            containerColor = appColors.background,
            contentColor = appColors.onSurface
        ) {
            InstanceSwitcherContent(
                instances = homeAssistantInstances,
                activeInstanceId = activeHomeAssistantInstanceId,
                onDismiss = { drawerScope.launch { instancePanel.close() } },
                onSelect = { instanceId ->
                    drawerScope.launch { instancePanel.close() }
                    viewModel.switchHomeAssistantInstance(instanceId)
                    navigateToTopLevel(Screen.Home)
                },
                onAdd = {
                    drawerScope.launch { instancePanel.close() }
                    showAddHomeAssistantInstance = true
                }
            )
        }

        if (showAddHomeAssistantInstance) {
            AddHomeAssistantInstanceDialog(
                prefs = prefs,
                onDismiss = { showAddHomeAssistantInstance = false },
                onAdded = {
                    showAddHomeAssistantInstance = false
                    viewModel.completeInitialDashboardSetup()
                    navigateToTopLevel(Screen.Home)
                }
            )
        }

        CameraFullscreenHost(
            request = fullscreenCamera,
            onDismiss = { fullscreenCamera = null }
        )

        // Deliberately after the floating bottom stack. Compose paints later siblings on top; hosting
        // this before it left HKI's navigation bar visible over the native WebView even though none
        // of those buttons could be used. Only the screensaver and camera popup below may sit above
        // it, and this page's BackHandler still has priority over the NavHost while it is open.
        haPage?.let { (path, pageTitle) ->
            val haAccessToken by prefs.accessToken.collectAsState(initial = null)
            val haTokenExpiry by prefs.accessTokenExpiry.collectAsState(initial = null)
            val haServerUrl by prefs.serverUrl.collectAsState(initial = null)
            com.jimz011apps.hki7.ui.components.HaWebPage(
                title = pageTitle,
                // Follow the same internal/external route the live HA connection selected. The
                // saved primary URL can be unreachable on the current network, and the auth
                // bridge deliberately accepts requests only from the exact origin loaded here.
                baseUrl = currentUrl.ifBlank { haServerUrl.orEmpty() },
                path = path,
                accessToken = haAccessToken,
                accessTokenExpiry = haTokenExpiry,
                onClose = {
                    haPage = null
                    if (reopenSettingsAfterHaPage) {
                        reopenSettingsAfterHaPage = false
                        settingsRoute = "menu"
                    }
                }
            )
        }

        // Last in this Box so the clock covers the nav bar, media bar and HA pages. Camera popup
        // stays above it so a motion alert still wins.
        ScreensaverHost(viewModel)
        CameraEventPopupHost(viewModel)
    }
    }
}

/** Contents of the home switcher. The sheet, scrim and drag behaviour belong to [EdgePanel], which
 *  the notification panel shares — the two used to slide in differently for no reason anyone could
 *  have named. */
@Composable
private fun InstanceSwitcherContent(
    instances: List<HomeAssistantInstance>,
    activeInstanceId: String?,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit
) {
    val appColors = LocalHKIAppColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                modifier = Modifier.size(46.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Home, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.ui_switch_home_e6ceda2), style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text(stringResource(R.string.ui_choose_the_home_assistant_shown_in_hki_7_b29bc26), style = MaterialTheme.typography.bodySmall, color = appColors.onMuted)
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, stringResource(R.string.ui_close_bbfa773))
            }
        }
        HorizontalDivider(color = appColors.onMuted.copy(alpha = 0.20f))
        Column(
            modifier = Modifier.weight(1f).verticalScroll(androidx.compose.foundation.rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            instances.forEach { instance ->
                val selected = instance.id == activeInstanceId
                Surface(
                    modifier = Modifier.fillMaxWidth().clickable { if (!selected) onSelect(instance.id) },
                    shape = RoundedCornerShape(20.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else appColors.elevated,
                    border = if (selected) androidx.compose.foundation.BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                    ) else null
                ) {
                    Row(
                        modifier = Modifier.padding(15.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Home,
                            null,
                            tint = if (selected) MaterialTheme.colorScheme.primary else appColors.onMuted
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(instance.name, style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                            Text(
                                instance.primaryUrl.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = appColors.onMuted,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                        if (selected) {
                            Icon(
                                Icons.Default.CheckCircle,
                                stringResource(R.string.ui_active_a733b80),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
        Button(
            onClick = onAdd,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(18.dp)
        ) {
            Icon(Icons.Default.Add, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.ui_add_home_assistant_a6ccea8))
        }
        Text(
            stringResource(R.string.ui_open_this_panel_by_swiping_left_from_the_upper_671e63c),
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.labelSmall,
            color = appColors.onMuted,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
private fun ConnectionErrorOverlay(viewModel: MainViewModel) {
    val appColors = LocalHKIAppColors.current
    val currentUrl by viewModel.currentUrl.collectAsState()
    val connectionError by viewModel.connectionError.collectAsState()
    val scope = rememberCoroutineScope()
    var retrying by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier.fillMaxSize().background(appColors.background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp)
        ) {
            Icon(Icons.Default.CloudOff, null, tint = appColors.onMuted, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(18.dp))
            Text(stringResource(R.string.ui_unable_to_connect_8207f1b), style = MaterialTheme.typography.headlineSmall, color = appColors.onSurface)
            Spacer(Modifier.height(8.dp))
            Text(
                if (currentUrl.isBlank()) stringResource(R.string.ui_couldn_t_reach_your_home_assistant_server_2a17c09)
                else stringResource(R.string.ui_couldn_t_reach_a30cc1b, currentUrl),
                style = MaterialTheme.typography.bodyMedium,
                color = appColors.onMuted,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            connectionError?.takeIf { it.isNotBlank() }?.let { error ->
                Spacer(Modifier.height(8.dp))
                Text(
                    localizedConnectionError(error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
            Spacer(Modifier.height(24.dp))
            Button(
                enabled = !retrying,
                onClick = {
                    retrying = true
                    scope.launch {
                        viewModel.retryConnection()
                        retrying = false
                    }
                },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.height(52.dp)
            ) {
                if (retrying) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.ui_connecting_fd3e796))
                } else {
                    Icon(Icons.Default.Refresh, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.ui_refresh_56e3bad))
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                enabled = !retrying,
                onClick = { viewModel.requestRelogin() },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.height(52.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.Login, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ui_log_in_again_1ee6e18))
            }
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.ui_logging_in_again_keeps_your_dashboard_and_settings_9a8ed6f),
                style = MaterialTheme.typography.labelSmall,
                color = appColors.onMuted
            )
        }
    }
}

@Composable
private fun localizedConnectionError(error: String): String = when (error) {
    "Server address could not be found" -> stringResource(R.string.connection_server_not_found)
    "Connection timed out" -> stringResource(R.string.connection_timed_out)
    "No network route to Home Assistant" -> stringResource(R.string.connection_no_route)
    "Could not connect to Home Assistant" -> stringResource(R.string.connection_could_not_connect)
    "Secure connection failed" -> stringResource(R.string.connection_secure_failed)
    "Session expired · Refreshing login…" -> stringResource(R.string.connection_session_expired_refreshing)
    "Connection was interrupted" -> stringResource(R.string.connection_interrupted)
    else -> error
}

@Composable
private fun localizedConnectionStatusLabel(
    status: ConnectionStatus,
    restartPhase: HomeAssistantRestartPhase,
    isAutoGenerating: Boolean,
    connectionError: String?
): String = when {
    restartPhase == HomeAssistantRestartPhase.STOPPING ->
        stringResource(R.string.connection_stopping_for_restart)
    restartPhase == HomeAssistantRestartPhase.STARTING ->
        stringResource(R.string.connection_starting)
    restartPhase == HomeAssistantRestartPhase.RESTORING ->
        stringResource(R.string.connection_restoring_dashboard)
    restartPhase == HomeAssistantRestartPhase.RESTARTING ->
        stringResource(R.string.connection_restarting)
    status != ConnectionStatus.CONNECTED && !connectionError.isNullOrBlank() ->
        localizedConnectionError(connectionError)
    isAutoGenerating -> stringResource(R.string.connection_auto_generating)
    status == ConnectionStatus.CONNECTING -> stringResource(R.string.connection_reconnecting)
    status == ConnectionStatus.ERROR -> stringResource(R.string.connection_unavailable_retrying)
    status == ConnectionStatus.IDLE -> stringResource(R.string.connection_paused)
    else -> stringResource(R.string.connection_connected)
}

@Composable
private fun HomeAssistantConnectionBar(
    status: ConnectionStatus,
    restartPhase: HomeAssistantRestartPhase,
    isAutoGenerating: Boolean,
    connectionError: String?,
    modifier: Modifier = Modifier
) {
    val appColors = LocalHKIAppColors.current
    val label = localizedConnectionStatusLabel(
        status,
        restartPhase,
        isAutoGenerating,
        connectionError
    )
    val title = if (isAutoGenerating) stringResource(R.string.ui_building_your_dashboard_2943961) else stringResource(R.string.ui_home_assistant_c8fd3bb)
    val showingError = restartPhase == HomeAssistantRestartPhase.NONE &&
        status != ConnectionStatus.CONNECTED &&
        !connectionError.isNullOrBlank()
    val statusColor = if (
        isAutoGenerating ||
        restartPhase != HomeAssistantRestartPhase.NONE ||
        (status == ConnectionStatus.CONNECTING && !showingError)
    ) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    Surface(
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = itemCornerShape(),
        color = appColors.surface.copy(alpha = .96f),
        shadowElevation = 8.dp
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (showingError) {
                Icon(
                    Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(24.dp)
                )
            } else {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = appColors.onSurface, style = MaterialTheme.typography.labelLarge)
                Text(
                    label,
                    color = statusColor,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun HomeAssistantConnectionSwitchBar(
    route: HomeAssistantConnectionRoute,
    modifier: Modifier = Modifier
) {
    val appColors = LocalHKIAppColors.current
    Surface(
        modifier = modifier.fillMaxWidth().height(56.dp),
        shape = itemCornerShape(),
        color = appColors.surface.copy(alpha = .96f),
        shadowElevation = 8.dp
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = null,
                tint = Color(0xFF6AC36A),
                modifier = Modifier.size(24.dp)
            )
            Column {
                Text(stringResource(R.string.ui_home_assistant_c8fd3bb), color = appColors.onSurface, style = MaterialTheme.typography.labelLarge)
                Text(
                    stringResource(R.string.ui_connection_switched_to_8f04753, route.localizedName()),
                    color = Color(0xFF6AC36A),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun EditNavButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val appColors = LocalHKIAppColors.current
    val color = if (enabled) appColors.onSurface else appColors.onMuted.copy(alpha = 0.42f)
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(24.dp))
        Text(label, color = color, style = MaterialTheme.typography.labelSmall, fontSize = 10.sp)
    }
}
