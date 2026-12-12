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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import com.jimz011apps.hki7.data.AppPassword
import com.jimz011apps.hki7.data.AppPasswordResult
import com.jimz011apps.hki7.data.AppPasswordStore
import com.jimz011apps.hki7.data.ConnectedService
import com.jimz011apps.hki7.data.ConnectedServiceStore
import com.jimz011apps.hki7.data.ImmichStore
import com.jimz011apps.hki7.data.NzbHydraStore
import com.jimz011apps.hki7.data.SsoSignIn
import com.jimz011apps.hki7.data.appPasswordOrigin
import com.jimz011apps.hki7.data.appPasswordSignIn
import com.jimz011apps.hki7.ui.components.itemCornerShape
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.jimz011apps.hki7.ui.components.ModernAlertDialog as AlertDialog

/** A connected app the app password could be used for. */
private data class AppPasswordTarget(val name: String, val url: String, val origin: String?)

@Composable
private fun rememberAppPasswordTargets(): List<AppPasswordTarget>? {
    val context = LocalContext.current
    val targets by remember(context) {
        val apps = combine(ConnectedService.entries.map { service -> ConnectedServiceStore.configFlow(context, service) }) { configs ->
            ConnectedService.entries.zip(configs.toList()) { service, config -> connectedServiceName(service) to config.url }
        }
        combine(apps, ImmichStore.configFlow(context), NzbHydraStore.configFlow(context)) { list, immich, hydra ->
            (list + ("Immich" to immich.url) + ("NZBHydra" to hydra.url))
                .filter { (_, url) -> url.isNotBlank() }
                .map { (name, url) -> AppPasswordTarget(name, url, appPasswordOrigin(url)) }
        }
    }.collectAsState(initial = null)
    return targets
}

/**
 * Settings › Connected apps › Authentik: an app password that renews the sign-in of the connected
 * apps behind Authentik, and which of them it may be used for. The saved password is never shown.
 */
@Composable
internal fun AuthentikSettingsContent(panel: @Composable (@Composable ColumnScope.() -> Unit) -> Unit) {
    val context = LocalContext.current
    val appColors = LocalHKIAppColors.current
    val scope = rememberCoroutineScope()
    val saved by remember(context) { AppPasswordStore.configFlow(context) }.collectAsState(initial = null)
    val targets = rememberAppPasswordTargets()

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var origins by remember { mutableStateOf(emptySet<String>()) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(saved) {
        val s = saved ?: return@LaunchedEffect
        if (!loaded) { username = s.username; origins = s.origins; loaded = true }
    }
    var results by remember { mutableStateOf(emptyMap<String, TestState>()) }
    var busy by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    // Only addresses that still belong to a connected app; one that changed has to be chosen again.
    val chosen = origins intersect targets.orEmpty().mapNotNull { it.origin }.toSet()
    val draft = AppPassword(username.trim(), password.trim().ifEmpty { saved?.password.orEmpty() }, chosen)

    val okText = stringResource(R.string.authentik_test_ok)
    val refusedText = stringResource(R.string.authentik_test_refused)
    val otherText = stringResource(R.string.authentik_test_not_authentik)
    val unreachableText = stringResource(R.string.authentik_test_unreachable)

    fun saveAndTest() {
        busy = true
        saveFailed = false
        results = chosen.associateWith { TestState.Running }
        scope.launch {
            try {
                val stored = runCatching { withContext(Dispatchers.IO) { AppPasswordStore.save(context, draft) } }.isSuccess
                if (!stored) {
                    saveFailed = true
                    results = emptyMap()
                    return@launch
                }
                password = ""
                chosen.forEach { origin ->
                    val result = withContext(Dispatchers.IO) { runCatching { appPasswordSignIn(origin, draft) }.getOrNull() }
                    results = results + (origin to when (result) {
                        AppPasswordResult.SIGNED_IN -> TestState.Ok(okText)
                        AppPasswordResult.REFUSED -> TestState.Failed(refusedText)
                        AppPasswordResult.NOT_AUTHENTIK -> TestState.Failed(otherText)
                        null -> TestState.Failed(unreachableText)
                    })
                }
                SsoSignIn.retryAll()
            } finally {
                busy = false
            }
        }
    }

    SettingsInfoCard(icon = "mdi:shield-key", text = stringResource(R.string.authentik_settings_intro))

    panel {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = username, onValueChange = { username = it },
                label = { Text(stringResource(R.string.nzbhydra_settings_username)) },
                singleLine = true, modifier = Modifier.fillMaxWidth(), shape = itemCornerShape(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false)
            )
            SecretField(password, { password = it }, stringResource(R.string.authentik_app_password))
            Text(
                stringResource(if (saved?.password.isNullOrEmpty()) R.string.authentik_app_password_hint else R.string.authentik_app_password_saved),
                color = appColors.onMuted, style = MaterialTheme.typography.bodySmall
            )
        }
    }

    panel {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.authentik_use_for), color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.authentik_use_for_hint), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
            if (targets?.isEmpty() == true) {
                Text(stringResource(R.string.authentik_no_apps), color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium)
            }
            targets.orEmpty().forEach { target ->
                val origin = target.origin
                val result = origin?.let { results[it] }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(target.name, color = appColors.onSurface, style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (origin == null) stringResource(R.string.authentik_needs_https) else target.url.removePrefix("https://"),
                            color = appColors.onMuted, style = MaterialTheme.typography.labelSmall
                        )
                        when (result) {
                            is TestState.Ok -> Text(result.detail, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                            is TestState.Failed -> Text(result.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                            else -> Unit
                        }
                    }
                    Switch(
                        checked = origin != null && origin in origins,
                        enabled = origin != null && !busy,
                        onCheckedChange = { on ->
                            if (origin != null) {
                                origins = if (on) origins + origin else origins - origin
                                results = results - origin
                            }
                        }
                    )
                }
            }
        }
    }

    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Button(
            onClick = { saveAndTest() },
            enabled = loaded && targets != null && draft.isConfigured && !busy,
            modifier = Modifier.weight(1f)
        ) { Text(stringResource(R.string.authentik_save_test)) }
    }
    if (saveFailed) {
        Text(stringResource(R.string.authentik_save_failed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    if (saved?.username?.isNotBlank() == true) {
        TextButton(onClick = { confirmRemove = true }, enabled = !busy) {
            Text(stringResource(R.string.authentik_remove), color = MaterialTheme.colorScheme.error)
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.authentik_remove)) },
            text = { Text(stringResource(R.string.authentik_remove_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    scope.launch {
                        AppPasswordStore.clear(context)
                        username = ""; password = ""; origins = emptySet(); results = emptyMap()
                    }
                }) { Text(stringResource(R.string.authentik_remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(android.R.string.cancel)) } }
        )
    }
}
