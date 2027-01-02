package com.jimz011apps.hki7.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.jimz011apps.hki7.R
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ViewQuilt
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector
import com.jimz011apps.hki7.data.HKICustomPage

sealed class Screen(
    val route: String,
    val title: String,
    val icon: ImageVector,
    // When set, the bottom bar renders this MDI glyph instead of [icon] (see MdiIcon).
    val mdiIcon: String? = null
) {
    companion object {
        const val CUSTOM_PAGE_ROUTE = "custom_page/{pageId}"
    }
    object Home     : Screen("home",     "Home",     Icons.Default.Home)
    object Rooms    : Screen("rooms",    "Rooms",    Icons.AutoMirrored.Filled.ViewQuilt)
    object Security : Screen("security", "Security", Icons.Default.Security)
    object Energy   : Screen("energy",   "Energy",   Icons.Default.ElectricBolt)
    object Climate  : Screen("climate",  "Climate",  Icons.Default.Thermostat, mdiIcon = "thermostat")
    object Battery  : Screen("battery",  "Battery",  Icons.Default.BatteryAlert) {
        const val WIDGET_ROUTE = "battery/widget"
    }
    object Unifi    : Screen("unifi",    "UniFi",    Icons.Default.Router, mdiIcon = "mdi:router-network") {
        /** The view pushed over the current one, for a widget when the tab is not in the bar. */
        const val STANDALONE_ROUTE = "unifi/standalone"
    }
    object Unraid   : Screen("unraid",   "Unraid",   Icons.Default.Storage, mdiIcon = "mdi:server") {
        const val STANDALONE_ROUTE = "unraid/standalone"
    }
    object NzbHydra : Screen("nzbhydra", "NZBHydra", Icons.Default.Search, mdiIcon = "mdi:magnify-scan") {
        /** The search pushed over the current view, for when its tab is not in the bar. */
        const val STANDALONE_ROUTE = "nzbhydra/standalone"
    }
    object Immich   : Screen("immich",   "Immich",   Icons.Default.PhotoLibrary, mdiIcon = "si:immich") {
        const val STANDALONE_ROUTE = "immich/standalone"
    }
    object Stash    : Screen("stash",    "Stash",    Icons.Default.Movie, mdiIcon = "mdi:filmstrip-box-multiple") {
        const val STANDALONE_ROUTE = "stash/standalone"
    }
    object CalibreWeb : Screen("calibre_web", "Calibre-Web", Icons.AutoMirrored.Filled.MenuBook, mdiIcon = "mdi:bookshelf") {
        const val STANDALONE_ROUTE = "calibre_web/standalone"
    }
    object House3d : Screen("house3d", "3D home", Icons.Default.Home, mdiIcon = "mdi:home-floor-3") {
        const val STANDALONE_ROUTE = "house3d/standalone"
    }
    object Settings : Screen("settings", "Settings", Icons.Default.Settings)
    data class Custom(val page: HKICustomPage) : Screen(
        route = "custom_page/${page.id}",
        title = page.name,
        icon = Icons.Default.Dashboard,
        mdiIcon = page.icon
    )
    object RoomDetail : Screen("room_detail/{areaId}", "Room Detail", Icons.AutoMirrored.Filled.ViewQuilt) {
        fun createRoute(areaId: String) = "room_detail/$areaId"
    }
}

@Composable
fun Screen.localizedTitle(): String = when (this) {
    Screen.Home -> stringResource(R.string.nav_home)
    Screen.Rooms -> stringResource(R.string.nav_rooms)
    Screen.Security -> stringResource(R.string.nav_security)
    Screen.Energy -> stringResource(R.string.nav_energy)
    Screen.Climate -> stringResource(R.string.nav_climate)
    Screen.Battery -> stringResource(R.string.nav_battery)
    Screen.Unifi -> stringResource(R.string.nav_unifi)
    Screen.Unraid -> stringResource(R.string.nav_unraid)
    Screen.NzbHydra -> stringResource(R.string.nav_nzbhydra)
    Screen.Immich -> stringResource(R.string.homelab_immich_title)
    Screen.Stash -> stringResource(R.string.homelab_stash_title)
    Screen.CalibreWeb -> stringResource(R.string.homelab_calibre_web_title)
    Screen.House3d -> stringResource(R.string.house3d_title)
    Screen.Settings -> stringResource(R.string.nav_settings)
    Screen.RoomDetail -> stringResource(R.string.nav_room_detail)
    is Screen.Custom -> page.name
}

/**
 * Bottom-navigation-bar layout. `fixed` tabs (Home, Rooms) are always shown first and can be
 * neither reordered nor hidden; `configurable` tabs can be reordered and hidden from Settings →
 * Appearance → Navigation Bar. Order/visibility are persisted as route lists in PreferencesManager.
 */
/** Maps an `HKIAction` navigation target to a NavController route, or null if unknown.
 *  Targets: "home"|"rooms"|"security"|"energy"|"climate"|"battery"|"settings"|"room:<areaId>". */
fun navRouteForTarget(target: String): String? = when {
    target == "home" -> Screen.Home.route
    target == "rooms" -> Screen.Rooms.route
    target == "security" -> Screen.Security.route
    target == "energy" -> Screen.Energy.route
    target == "climate" -> Screen.Climate.route
    target == "battery" -> Screen.Battery.route
    target == "unifi" -> Screen.Unifi.route
    target == "unraid" -> Screen.Unraid.route
    target == "nzbhydra" -> Screen.NzbHydra.route
    target == "immich" -> Screen.Immich.route
    target == "stash" -> Screen.Stash.route
    target == "calibre_web" -> Screen.CalibreWeb.route
    target == "house3d" -> Screen.House3d.route
    target == "settings" -> Screen.Settings.route
    target.startsWith("room:") -> Screen.RoomDetail.createRoute(target.removePrefix("room:"))
    else -> null
}

object NavBarConfig {
    val fixed: List<Screen> = listOf(Screen.Home, Screen.Rooms)
    val configurable: List<Screen> = listOf(Screen.Climate, Screen.Security, Screen.Energy, Screen.Battery, Screen.House3d, Screen.Unifi, Screen.Unraid, Screen.NzbHydra, Screen.Immich, Screen.Stash, Screen.CalibreWeb)

    /**
     * Tabs that only appear once what they show exists: UniFi and Unraid need their Home Assistant
     * integration, NZBHydra needs its connected app set up, the 3D home needs a model. The caller passes the routes that are
     * currently available; a gated tab that is not stays out of the bar even if never hidden.
     */
    val gated: Set<String> = setOf(Screen.Unifi.route, Screen.Unraid.route, Screen.NzbHydra.route, Screen.Immich.route, Screen.Stash.route, Screen.CalibreWeb.route, Screen.House3d.route)

    /** Configurable tabs in the saved order; unknown/legacy routes are dropped and new ones appended. */
    fun orderedConfigurable(savedOrder: List<String>, customPages: List<HKICustomPage> = emptyList()): List<Screen> {
        val available = configurable + customPages.map(Screen::Custom)
        val byRoute = available.associateBy { it.route }
        val ordered = savedOrder.mapNotNull { byRoute[it] }
        val rest = available.filter { it !in ordered }
        return ordered + rest
    }

    /** Tabs shown in the bottom bar: the fixed pair followed by the visible configurable tabs. */
    fun visibleTabs(
        savedOrder: List<String>,
        hidden: List<String>,
        customPages: List<HKICustomPage> = emptyList(),
        availableGated: Set<String> = emptySet()
    ): List<Screen> {
        val hiddenSet = hidden.toSet()
        return fixed + orderedConfigurable(savedOrder, customPages).filter {
            it.route !in hiddenSet && (it.route !in gated || it.route in availableGated)
        }
    }
}
