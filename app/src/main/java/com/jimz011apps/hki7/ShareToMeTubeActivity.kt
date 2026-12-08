package com.jimz011apps.hki7

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.data.ConnectedService
import com.jimz011apps.hki7.data.ConnectedServiceStore
import com.jimz011apps.hki7.data.MeTubeClient
import com.jimz011apps.hki7.data.MeTubePreset
import com.jimz011apps.hki7.data.PreferencesManager
import com.jimz011apps.hki7.data.firstLinkIn
import com.jimz011apps.hki7.ui.screens.MeTubeAddForm
import com.jimz011apps.hki7.ui.theme.HKI7Theme
import com.jimz011apps.hki7.ui.utils.MdiIcon
import com.jimz011apps.hki7.ui.components.ModernAlertDialog as AlertDialog

/**
 * "Send to MeTube" in Android's share menu: a link shared from YouTube, a browser or anywhere else
 * goes to the active home's MeTube with the chosen preset. Translucent, so only the dialog shows
 * over the app the link came from.
 */
class ShareToMeTubeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shared = intent?.takeIf { it.action == Intent.ACTION_SEND }?.let {
            it.getStringExtra(Intent.EXTRA_TEXT) ?: it.getStringExtra(Intent.EXTRA_SUBJECT)
        }
        val link = firstLinkIn(shared)
        val prefs = PreferencesManager(applicationContext)
        setContent {
            val themeColor by prefs.themeColor.collectAsState(initial = "system")
            val themeMode by prefs.themeMode.collectAsState(initial = "system")
            val config by remember { ConnectedServiceStore.configFlow(applicationContext, ConnectedService.METUBE) }.collectAsState(initial = null)
            HKI7Theme(themeColor = themeColor, themeMode = themeMode) {
                val ready = config?.isConfigured(ConnectedService.METUBE) == true
                AlertDialog(
                    onDismissRequest = { finish() },
                    icon = { MdiIcon("mdi:youtube", tint = MaterialTheme.colorScheme.primary, size = 24.dp) },
                    title = { Text(stringResource(R.string.metube_share_title)) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            when {
                                config == null -> Unit
                                !ready -> Text(stringResource(R.string.homelab_requires_service, "MeTube"))
                                link == null -> Text(stringResource(R.string.metube_share_no_link))
                                else -> {
                                    val client = remember(config) { MeTubeClient(config!!) }
                                    MeTubeAddForm(client, MeTubePreset.VIDEO_BEST, initialLink = link) { finish() }
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { finish() }) { Text(stringResource(android.R.string.cancel)) } }
                )
            }
        }
    }
}
