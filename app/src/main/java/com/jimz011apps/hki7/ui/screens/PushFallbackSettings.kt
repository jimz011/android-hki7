package com.jimz011apps.hki7.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HomeAssistantInstance
import com.jimz011apps.hki7.data.PreferencesManager
import com.jimz011apps.hki7.data.UnifiedPushFallback
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import kotlinx.coroutines.launch

private fun appLabel(context: Context, packageName: String): String = runCatching {
    val manager = context.packageManager
    manager.getApplicationLabel(manager.getApplicationInfo(packageName, 0)).toString()
}.getOrDefault(packageName)

/** Backup delivery through a push app such as ntfy: off unless the user turns it on. */
@Composable
internal fun PushFallbackSettings(prefs: PreferencesManager, homes: List<HomeAssistantInstance>) {
    val appColors = LocalHKIAppColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val enabled by prefs.unifiedPushEnabled.collectAsState(initial = false)
    val states by UnifiedPushFallback.homes.collectAsState()
    var apps by remember { mutableStateOf(UnifiedPushFallback.distributors(context)) }
    var selected by remember { mutableStateOf(UnifiedPushFallback.savedDistributor(context)) }
    var testResult by remember { mutableStateOf<String?>(null) }

    // The push app is installed or set up outside HKI 7: look again on the way back.
    LifecycleResumeEffect(Unit) {
        apps = UnifiedPushFallback.distributors(context)
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) { UnifiedPushFallback.refresh(context) }

    @Composable
    fun note(text: String) = Text(text, color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.push_fallback_title), style = MaterialTheme.typography.titleMedium, color = appColors.onSurface)
            Text(stringResource(R.string.push_fallback_subtitle), style = MaterialTheme.typography.labelSmall, color = appColors.onMuted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = enabled,
            enabled = enabled || apps.isNotEmpty(),
            onCheckedChange = { on ->
                testResult = null
                scope.launch {
                    if (on) {
                        val app = selected?.takeIf { it in apps } ?: apps.first()
                        selected = app
                        UnifiedPushFallback.enable(context.applicationContext, app)
                    } else {
                        UnifiedPushFallback.disable(context.applicationContext)
                    }
                }
            }
        )
    }
    if (apps.isEmpty()) {
        note(stringResource(R.string.push_fallback_no_app))
        OutlinedButton(
            onClick = {
                val _ = runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, "https://unifiedpush.org/users/distributors/".toUri()))
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.push_fallback_get_app)) }
    }
    if (!enabled) return

    if (apps.size > 1) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            apps.forEach { app ->
                FilterChip(
                    selected = selected == app,
                    onClick = {
                        selected = app
                        testResult = null
                        scope.launch { UnifiedPushFallback.enable(context.applicationContext, app) }
                    },
                    label = { Text(appLabel(context, app)) }
                )
            }
        }
    }
    val receiving = homes.filter { it.isAuthenticated && it.notificationsEnabled }
    receiving.forEach { home ->
        val state = states[home.id]
        val status = when {
            state?.failed == true -> stringResource(R.string.push_fallback_failed)
            state?.endpoint == null -> stringResource(R.string.push_fallback_waiting)
            !state.accepted -> stringResource(R.string.push_fallback_registering)
            else -> stringResource(R.string.push_fallback_ready, state.host ?: "—")
        }
        Text(if (homes.size > 1) "${home.name}: $status" else status, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium)
    }
    note(stringResource(R.string.push_fallback_privacy))
    val testable = receiving.filter { states[it.id]?.endpoint != null }
    if (testable.isNotEmpty()) {
        OutlinedButton(
            onClick = {
                scope.launch {
                    testResult = null
                    testResult = testable.firstNotNullOfOrNull { UnifiedPushFallback.sendTest(context.applicationContext, it.id) }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(stringResource(R.string.push_fallback_test)) }
        testResult?.let {
            Text(
                stringResource(R.string.push_fallback_test_failed, it),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
