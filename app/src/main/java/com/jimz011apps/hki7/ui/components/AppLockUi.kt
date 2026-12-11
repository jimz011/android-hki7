package com.jimz011apps.hki7.ui.components

import kotlin.time.Duration.Companion.milliseconds
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.APP_LOCK_DELAYS
import com.jimz011apps.hki7.data.PAGE_LOCK_DELAYS
import com.jimz011apps.hki7.data.PAGE_LOCK_WITH_APP
import com.jimz011apps.hki7.data.AppLockConfig
import com.jimz011apps.hki7.data.AppLockSession
import com.jimz011apps.hki7.data.AppLockStore
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PIN_MIN = 4
private const val PIN_MAX = 8

/** Biometrics (any class the device offers) with the device's own PIN, pattern or password as fallback. */
private const val UNLOCK_AUTHENTICATORS = Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL
/** Proving it is the device owner, for resetting a forgotten PIN. */
private const val OWNER_AUTHENTICATORS = Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL

fun deviceAuthAvailable(context: Context, authenticators: Int = UNLOCK_AUTHENTICATORS): Boolean =
    context.getSystemService(BiometricManager::class.java)?.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS

/**
 * Shows the system biometric / screen-lock prompt. The app never sees a fingerprint or face: the
 * system only reports whether the person passed.
 */
fun promptDeviceAuth(
    context: Context,
    title: String,
    authenticators: Int = UNLOCK_AUTHENTICATORS,
    onSuccess: () -> Unit,
) {
    if (!deviceAuthAvailable(context, authenticators)) return
    AppLockSession.authStarting()
    val prompt = BiometricPrompt.Builder(context)
        .setTitle(title)
        .setAllowedAuthenticators(authenticators)
        .build()
    prompt.authenticate(CancellationSignal(), context.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = onSuccess()
    })
}

/** Watches the app going to and from the background, re-locking after the configured delay. */
@Composable
fun AppLockLifecycle() {
    val context = LocalContext.current
    val config by remember { AppLockStore.configFlow(context) }.collectAsState(initial = null)
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val latestConfig by rememberUpdatedState(config ?: AppLockConfig())
    DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> AppLockSession.onBackground()
                androidx.lifecycle.Lifecycle.Event.ON_START -> AppLockSession.onForeground(latestConfig)
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

/** Full-screen lock over the whole app while app lock is on and it has not been unlocked yet. */
@Composable
fun AppLockGate() {
    val context = LocalContext.current
    val config by remember { AppLockStore.configFlow(context) }.collectAsState(initial = null)
    val unlocked by AppLockSession.appUnlocked.collectAsState()
    val c = config ?: return
    if (!c.appLock || unlocked) return
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = LocalHKIAppColors.current.background) {
            PinLockScreen(
                title = stringResource(R.string.app_lock_title),
                config = c,
                autoBiometric = true,
                onUnlocked = { AppLockSession.unlockApp() },
                modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            )
        }
    }
}

/**
 * Whether the page is the one on screen. The pagers keep their neighbours composed, so a page
 * cannot tell from composition alone that it was swiped away; they provide this instead.
 */
val LocalPageOnScreen = compositionLocalOf { true }

/** Shows [content] only once the page behind [lockKey] is unlocked, if that page is locked at all. */
@Composable
fun PageLockGate(lockKey: String?, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val config by remember { AppLockStore.configFlow(context) }.collectAsState(initial = null)
    val unlocked by AppLockSession.unlockedPages.collectAsState()
    val c = config
    val onScreen = LocalPageOnScreen.current
    if (lockKey != null && c != null) {
        val relockAfter = c.pageDelay(lockKey)
        val latestRelockAfter by rememberUpdatedState(relockAfter)
        LaunchedEffect(lockKey, onScreen, relockAfter) {
            if (onScreen) {
                AppLockSession.pageEntered(lockKey, relockAfter)
            } else {
                AppLockSession.pageLeft(lockKey, relockAfter)
                if (relockAfter > 0) {
                    kotlinx.coroutines.delay(relockAfter * 1000L)
                    AppLockSession.relockIfDue(lockKey, relockAfter)
                }
            }
        }
        DisposableEffect(lockKey) { onDispose { AppLockSession.pageLeft(lockKey, latestRelockAfter) } }
    }
    when {
        lockKey == null -> content()
        c == null -> Box(Modifier.fillMaxSize())
        pageLockedNow(c, lockKey, unlocked) -> PinLockScreen(
            title = stringResource(R.string.page_lock_title),
            config = c,
            autoBiometric = false,
            page = lockKey,
            onUnlocked = { AppLockSession.unlockPage(lockKey) },
            modifier = Modifier.fillMaxSize(),
        )
        else -> content()
    }
}

/**
 * Whether [key] shows its lock now. A page whose timer ran out is locked from the first frame it
 * is drawn again, including while the pager is still sliding it in. Not on screen yet is not a
 * reason to show its contents: that is exactly when they flashed before the lock.
 */
fun pageLockedNow(config: AppLockConfig, key: String, unlocked: Set<String>): Boolean =
    config.pageLocked(key) && (key !in unlocked || AppLockSession.relockDue(key, config.pageDelay(key)))

@Composable
fun PinLockScreen(
    title: String,
    config: AppLockConfig,
    autoBiometric: Boolean,
    onUnlocked: () -> Unit,
    modifier: Modifier = Modifier,
    /** The page being unlocked; its own PIN is checked when it has one. */
    page: String? = null,
) {
    val context = LocalContext.current
    val colors = LocalHKIAppColors.current
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var lockout by remember { mutableLongStateOf(AppLockSession.lockoutRemaining()) }
    val biometricTitle = stringResource(R.string.app_lock_biometric_prompt)
    val wrongPin = stringResource(R.string.app_lock_wrong_pin)
    val canBiometric = config.biometrics && remember { deviceAuthAvailable(context) }
    val latestUnlocked by rememberUpdatedState(onUnlocked)

    LaunchedEffect(lockout > 0) {
        while (lockout > 0) {
            delay(1000.milliseconds)
            lockout = AppLockSession.lockoutRemaining()
        }
    }
    LaunchedEffect(Unit) {
        if (autoBiometric && canBiometric) promptDeviceAuth(context, biometricTitle) { latestUnlocked() }
    }

    fun submit() {
        if (pin.length < PIN_MIN || checking || lockout > 0) return
        checking = true
        val attempt = pin
        scope.launch {
            val ok = AppLockStore.verifyPin(context, attempt, page)
            checking = false
            if (ok) {
                latestUnlocked()
            } else {
                AppLockSession.recordFailure()
                lockout = AppLockSession.lockoutRemaining()
                pin = ""
                error = wrongPin
            }
        }
    }

    Column(
        modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Default.Lock, null, tint = colors.accent, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = colors.onSurface, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            when {
                lockout > 0 -> stringResource(R.string.app_lock_wait, ((lockout + 999) / 1000).toInt())
                error != null -> error!!
                else -> stringResource(R.string.app_lock_enter_pin)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (error != null || lockout > 0) MaterialTheme.colorScheme.error else colors.onMuted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        PinDots(pin.length)
        Spacer(Modifier.height(24.dp))
        PinPad(
            enabled = lockout == 0L && !checking,
            onDigit = { d ->
                error = null
                if (pin.length < PIN_MAX) pin += d
            },
            onBackspace = { pin = pin.dropLast(1) },
            onConfirm = { submit() },
            confirmEnabled = pin.length >= PIN_MIN,
        )
        if (canBiometric) {
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = { promptDeviceAuth(context, biometricTitle) { onUnlocked() } }) {
                Icon(Icons.Default.Fingerprint, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.app_lock_use_biometrics))
            }
        }
    }
}

@Composable
private fun PinDots(count: Int) {
    val colors = LocalHKIAppColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.height(16.dp)) {
        repeat(count.coerceAtLeast(PIN_MIN)) { i ->
            Box(
                Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .then(
                        if (i < count) Modifier.background(colors.accent)
                        else Modifier.border(1.5.dp, colors.onMuted, CircleShape)
                    )
            )
        }
    }
}

@Composable
private fun PinPad(
    enabled: Boolean,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onConfirm: () -> Unit,
    confirmEnabled: Boolean,
) {
    val rows = listOf("123", "456", "789")
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                row.forEach { d -> PinKey(enabled, onClick = { onDigit(d) }) { Text(d.toString(), fontSize = 26.sp, fontWeight = FontWeight.Medium) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            PinKey(enabled, onClick = onBackspace) { Icon(Icons.AutoMirrored.Filled.Backspace, stringResource(R.string.app_lock_backspace)) }
            PinKey(enabled, onClick = { onDigit('0') }) { Text("0", fontSize = 26.sp, fontWeight = FontWeight.Medium) }
            PinKey(enabled && confirmEnabled, onClick = onConfirm, filled = true) {
                Text(stringResource(R.string.app_lock_ok), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun PinKey(enabled: Boolean, onClick: () -> Unit, filled: Boolean = false, label: @Composable () -> Unit) {
    val colors = LocalHKIAppColors.current
    Surface(
        modifier = Modifier.size(72.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        shape = CircleShape,
        color = if (filled) colors.accent else colors.subtleSurface,
        contentColor = if (filled) MaterialTheme.colorScheme.onPrimary else colors.onSurface,
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().then(if (enabled) Modifier else Modifier.background(colors.background.copy(alpha = 0.35f)))) {
            label()
        }
    }
}

/** Enter a new PIN twice. */
@Composable
fun PinSetupDialog(onDismiss: () -> Unit, onSet: (String) -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val valid = first.length in PIN_MIN..PIN_MAX && first.all { it.isDigit() }
    val mismatch = second.isNotEmpty() && second != first
    ModernAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.app_lock_set_pin)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(pluralStringResource(R.plurals.app_lock_set_pin_body, PIN_MAX, PIN_MIN, PIN_MAX), style = MaterialTheme.typography.bodySmall)
                HKISecretTextField(
                    value = first,
                    onValueChange = { first = it },
                    label = { Text(stringResource(R.string.app_lock_new_pin)) },
                    inputTransformation = DigitsOnly(PIN_MAX),
                    keyboardType = KeyboardType.NumberPassword,
                    modifier = Modifier.fillMaxWidth(),
                )
                HKISecretTextField(
                    value = second,
                    onValueChange = { second = it },
                    label = { Text(stringResource(R.string.app_lock_repeat_pin)) },
                    isError = mismatch,
                    supportingText = if (mismatch) ({ Text(stringResource(R.string.app_lock_pin_mismatch)) }) else null,
                    inputTransformation = DigitsOnly(PIN_MAX),
                    keyboardType = KeyboardType.NumberPassword,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid && second == first, onClick = { onSet(first) }) { Text(stringResource(R.string.app_lock_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

/** Asks for the current PIN before something that weakens the lock. */
@Composable
fun PinConfirmDialog(config: AppLockConfig, onDismiss: () -> Unit, page: String? = null, onConfirmed: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = LocalHKIAppColors.current.background) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                PinLockScreen(
                    title = stringResource(R.string.app_lock_confirm_pin),
                    config = config,
                    autoBiometric = false,
                    page = page,
                    onUnlocked = onConfirmed,
                    modifier = Modifier.fillMaxSize(),
                )
                DialogCloseButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp))
            }
        }
    }
}

@Composable
private fun LockSwitchRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onCheckedChange: (Boolean) -> Unit) {
    val colors = LocalHKIAppColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.onMuted)
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

/** Settings › App lock: the PIN, biometrics, locking the whole app and the re-lock delay. */
@Composable
fun AppLockSettingsContent() {
    val context = LocalContext.current
    val colors = LocalHKIAppColors.current
    val scope = rememberCoroutineScope()
    val config by remember { AppLockStore.configFlow(context) }.collectAsState(initial = AppLockConfig())
    var setup by remember { mutableStateOf(false) }
    // Changing or removing the PIN, or turning a lock off, first asks for the current PIN.
    var confirmThen by remember { mutableStateOf<(() -> Unit)?>(null) }
    var forgot by remember { mutableStateOf(false) }
    val biometricsAvailable = remember { deviceAuthAvailable(context) }
    val ownerAuthAvailable = remember { deviceAuthAvailable(context, OWNER_AUTHENTICATORS) }
    val resetTitle = stringResource(R.string.app_lock_reset_prompt)

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(R.string.app_lock_intro), style = MaterialTheme.typography.bodySmall, color = colors.onMuted)
        if (!config.pinSet) {
            FilledTonalButton(onClick = { setup = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Lock, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.app_lock_set_pin))
            }
        } else {
            LockSwitchRow(
                stringResource(R.string.app_lock_whole_app),
                stringResource(R.string.app_lock_whole_app_body),
                config.appLock,
            ) { on ->
                if (on) scope.launch { AppLockStore.setAppLock(context, true); AppLockSession.unlockApp() }
                else confirmThen = { scope.launch { AppLockStore.setAppLock(context, false) } }
            }
            LockSwitchRow(
                stringResource(R.string.app_lock_biometrics),
                stringResource(if (biometricsAvailable) R.string.app_lock_biometrics_body else R.string.app_lock_biometrics_unavailable),
                config.biometrics,
                enabled = biometricsAvailable || config.biometrics,
            ) { on -> scope.launch { AppLockStore.setBiometrics(context, on) } }
            if (config.appLock) {
                SettingsSubcategory(stringResource(R.string.app_lock_delay), stringResource(R.string.app_lock_delay_body))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    APP_LOCK_DELAYS.forEach { seconds ->
                        SettingsChoiceChip(
                            selected = config.delaySeconds == seconds,
                            onClick = {
                                if (seconds <= config.delaySeconds) scope.launch { AppLockStore.setDelay(context, seconds) }
                                else confirmThen = { scope.launch { AppLockStore.setDelay(context, seconds) } }
                            },
                            label = { Text(appLockDelayLabel(seconds)) },
                        )
                    }
                }
            }
            Text(
                pluralStringResourceSafe(config.lockedPages.size),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onMuted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { confirmThen = { setup = true } }) { Text(stringResource(R.string.app_lock_change_pin)) }
                OutlinedButton(onClick = { confirmThen = { scope.launch { AppLockStore.clear(context) } } }) {
                    Text(stringResource(R.string.app_lock_remove_pin))
                }
            }
            if (ownerAuthAvailable) {
                TextButton(onClick = { forgot = true }) { Text(stringResource(R.string.app_lock_forgot_pin)) }
            }
        }
    }

    if (setup) {
        PinSetupDialog(onDismiss = { setup = false }) { pin ->
            setup = false
            scope.launch {
                AppLockStore.setPin(context, pin)
                AppLockSession.unlockApp()
            }
        }
    }
    confirmThen?.let { action ->
        PinConfirmDialog(config, onDismiss = { confirmThen = null }) {
            confirmThen = null
            action()
        }
    }
    if (forgot) {
        ModernAlertDialog(
            onDismissRequest = { forgot = false },
            title = { Text(stringResource(R.string.app_lock_forgot_pin)) },
            text = { Text(stringResource(R.string.app_lock_forgot_app_body)) },
            confirmButton = {
                TextButton(onClick = {
                    forgot = false
                    promptDeviceAuth(context, resetTitle, OWNER_AUTHENTICATORS) { scope.launch { AppLockStore.clear(context) } }
                }) { Text(stringResource(R.string.app_lock_reset)) }
            },
            dismissButton = { TextButton(onClick = { forgot = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

@Composable
private fun pluralStringResourceSafe(count: Int): String =
    if (count == 0) stringResource(R.string.app_lock_no_pages)
    else stringResource(R.string.app_lock_pages_locked, count)

@Composable
private fun appLockDelayLabel(seconds: Int): String = when {
    seconds == 0 -> stringResource(R.string.app_lock_delay_immediately)
    seconds < 60 -> pluralStringResource(R.plurals.app_lock_delay_seconds, seconds, seconds)
    else -> stringResource(R.string.app_lock_delay_minutes, seconds / 60)
}

/**
 * The "Lock" section for a page's settings: on or off, the app PIN or a PIN of its own, and how
 * long the page may be left before it asks again. Turning it off or changing the PIN asks for the
 * page's current PIN first.
 */
@Composable
fun PageLockSettings(lockKey: String) {
    val context = LocalContext.current
    val colors = LocalHKIAppColors.current
    val scope = rememberCoroutineScope()
    val config by remember { AppLockStore.configFlow(context) }.collectAsState(initial = AppLockConfig())
    val openSettings = LocalOpenSettingsRoute.current
    val locked = config.pageLocked(lockKey)
    val ownPin = lockKey in config.pagePins
    // What to do once a new PIN is entered: (pin) -> Unit.
    var setupFor by remember { mutableStateOf<((String) -> Unit)?>(null) }
    var confirmThen by remember { mutableStateOf<(() -> Unit)?>(null) }
    var forgot by remember { mutableStateOf(false) }
    val ownerAuthAvailable = remember { deviceAuthAvailable(context, OWNER_AUTHENTICATORS) }
    val resetTitle = stringResource(R.string.app_lock_reset_prompt)

    fun lockWithOwnPin() {
        setupFor = { pin ->
            scope.launch {
                AppLockStore.setPin(context, pin, page = lockKey)
                AppLockStore.setPageLocked(context, lockKey, true)
                AppLockSession.unlockPage(lockKey)
            }
        }
    }
    fun lockWithAppPin() {
        if (config.pinSet) scope.launch {
            AppLockStore.clearPagePin(context, lockKey)
            AppLockStore.setPageLocked(context, lockKey, true)
            AppLockSession.unlockPage(lockKey)
        } else setupFor = { pin ->
            scope.launch {
                AppLockStore.setPin(context, pin)
                AppLockStore.clearPagePin(context, lockKey)
                AppLockStore.setPageLocked(context, lockKey, true)
                AppLockSession.unlockPage(lockKey)
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.page_lock_intro), style = MaterialTheme.typography.bodySmall, color = colors.onMuted)
        LockSwitchRow(
            stringResource(R.string.page_lock_toggle),
            stringResource(R.string.page_lock_toggle_summary),
            locked,
        ) { on ->
            if (on) { if (config.pinSet) lockWithAppPin() else lockWithOwnPin() }
            else confirmThen = { scope.launch { AppLockStore.removePageLock(context, lockKey) } }
        }
        if (locked) {
            SettingsSubcategory(stringResource(R.string.page_lock_pin), stringResource(R.string.page_lock_pin_body))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsChoiceChip(
                    selected = !ownPin,
                    onClick = { if (ownPin) confirmThen = { lockWithAppPin() } },
                    label = { Text(stringResource(R.string.page_lock_use_app_pin)) },
                )
                SettingsChoiceChip(
                    selected = ownPin,
                    onClick = { if (!ownPin) confirmThen = { lockWithOwnPin() } },
                    label = { Text(stringResource(R.string.page_lock_own_pin)) },
                )
            }
            if (ownPin) {
                OutlinedButton(onClick = { confirmThen = { lockWithOwnPin() } }) { Text(stringResource(R.string.page_lock_change_pin)) }
            }
            SettingsSubcategory(stringResource(R.string.page_lock_delay), stringResource(R.string.page_lock_delay_body))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PAGE_LOCK_DELAYS.forEach { seconds ->
                    val current = config.pageDelay(lockKey)
                    SettingsChoiceChip(
                        selected = current == seconds,
                        onClick = {
                            // Locking sooner never needs the PIN; locking later does.
                            val later = current != PAGE_LOCK_WITH_APP && (seconds == PAGE_LOCK_WITH_APP || seconds > current)
                            val apply = { scope.launch { AppLockStore.setPageDelay(context, lockKey, seconds) }; Unit }
                            if (later) confirmThen = apply else apply()
                        },
                        label = { Text(pageLockDelayLabel(seconds)) },
                    )
                }
            }
            if (ownPin && ownerAuthAvailable) {
                TextButton(onClick = { forgot = true }) { Text(stringResource(R.string.app_lock_forgot_pin)) }
            }
        }
        if (openSettings != null) {
            TextButton(onClick = { openSettings(SETTINGS_ROUTE_APP_LOCK) }) { Text(stringResource(R.string.app_lock_open_settings)) }
        }
    }
    setupFor?.let { onSet ->
        PinSetupDialog(onDismiss = { setupFor = null }) { pin ->
            setupFor = null
            onSet(pin)
        }
    }
    confirmThen?.let { action ->
        if (!locked) { confirmThen = null; action() }
        else PinConfirmDialog(config, onDismiss = { confirmThen = null }, page = lockKey) {
            confirmThen = null
            action()
        }
    }
    if (forgot) {
        ModernAlertDialog(
            onDismissRequest = { forgot = false },
            title = { Text(stringResource(R.string.app_lock_forgot_pin)) },
            text = { Text(stringResource(R.string.page_lock_forgot_body)) },
            confirmButton = {
                TextButton(onClick = {
                    forgot = false
                    promptDeviceAuth(context, resetTitle, OWNER_AUTHENTICATORS) { scope.launch { AppLockStore.removePageLock(context, lockKey) } }
                }) { Text(stringResource(R.string.app_lock_reset)) }
            },
            dismissButton = { TextButton(onClick = { forgot = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

@Composable
private fun pageLockDelayLabel(seconds: Int): String = when {
    seconds == PAGE_LOCK_WITH_APP -> stringResource(R.string.page_lock_delay_with_app)
    seconds == 0 -> stringResource(R.string.page_lock_delay_immediately)
    seconds < 60 -> pluralStringResource(R.plurals.app_lock_delay_seconds, seconds, seconds)
    else -> stringResource(R.string.app_lock_delay_minutes, seconds / 60)
}

const val SETTINGS_ROUTE_APP_LOCK = "app_lock"
