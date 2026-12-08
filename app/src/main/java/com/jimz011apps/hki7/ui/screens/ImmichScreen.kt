package com.jimz011apps.hki7.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.ImmichClient
import com.jimz011apps.hki7.data.ImmichStats
import com.jimz011apps.hki7.data.ImmichStore
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.components.HKIPage
import com.jimz011apps.hki7.ui.components.LocalMediaPlayerBarInset
import com.jimz011apps.hki7.ui.components.LocalOpenSettingsRoute
import com.jimz011apps.hki7.ui.components.SETTINGS_ROUTE_IMMICH
import com.jimz011apps.hki7.ui.components.SettingsTabRow
import kotlin.time.Duration.Companion.minutes

const val IMMICH_PAGE_KEY = "immich"

/** The Immich library as a page: memories, recent, favourites, albums and people. */
@Composable
fun ImmichScreen(viewModel: MainViewModel, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val config by remember(context) { ImmichStore.configFlow(context) }.collectAsState(initial = null)
    val openSettings = LocalOpenSettingsRoute.current
    val configured = config?.isConfigured == true
    val client = remember(config) { config?.takeIf { it.isConfigured }?.let(::ImmichClient) }
    val state = rememberImmichLibraryState()
    val stats = if (client != null) {
        rememberServiceData(key = config, every = 30.minutes, initial = null as ImmichStats?, cacheKey = "immich-stats") { client.stats() }.value
    } else null

    HKIPage(
        viewModel = viewModel,
        title = stringResource(R.string.homelab_immich_title),
        subtitle = stats?.let { stringResource(R.string.immich_page_subtitle, "%,d".format(it.photos), "%,d".format(it.videos)) }
            ?: stringResource(R.string.settings_subtitle_immich),
        pageKey = IMMICH_PAGE_KEY,
        onBack = onBack,
        pageSettingsTitle = stringResource(R.string.immich_page_settings),
        showBadgeBar = false,
        headerBar = if (!configured) null else ({
            SettingsTabRow(
                tabs = immichLibraryTabs(), selected = state.tab, onSelect = { state.tab = it },
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        })
    ) { padding ->
        if (client == null) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(top = 80.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HomelabEmptyState("si:immich", stringResource(R.string.homelab_requires_immich))
                if (config != null) Button(onClick = { openSettings?.invoke(SETTINGS_ROUTE_IMMICH) }) { Text(stringResource(R.string.homelab_service_open_settings)) }
            }
            return@HKIPage
        }
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val failures = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateMapOf<Any, String>() }
            ServiceFailureBanner(failures, com.jimz011apps.hki7.ui.components.SETTINGS_ROUTE_IMMICH)
            androidx.compose.runtime.CompositionLocalProvider(LocalServiceFailures provides failures) {
                ImmichLibraryBody(client, state)
            }
            Spacer(Modifier.fillMaxWidth().height(96.dp + LocalMediaPlayerBarInset.current))
        }
    }
    if (client != null) ImmichLibraryViewer(client, state)
}
