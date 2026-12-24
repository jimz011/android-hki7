package com.jimz011apps.hki7.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.jimz011apps.hki7.R
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.data.HAMediaBrowseItem
import com.jimz011apps.hki7.data.HKIHomelabWidget
import com.jimz011apps.hki7.data.IntegrationDevice
import com.jimz011apps.hki7.data.RADIO_BROWSER_ROOT
import com.jimz011apps.hki7.data.RadioStationRef
import com.jimz011apps.hki7.data.XboxButtons
import com.jimz011apps.hki7.data.attrString
import com.jimz011apps.hki7.data.decodeRadioStations
import com.jimz011apps.hki7.data.encodeRadioStations
import com.jimz011apps.hki7.data.isUnavailable
import com.jimz011apps.hki7.data.isXboxConsole
import com.jimz011apps.hki7.data.numberValue
import com.jimz011apps.hki7.data.unit
import com.jimz011apps.hki7.ui.MainViewModel
import com.jimz011apps.hki7.ui.components.SettingsSubcategory
import com.jimz011apps.hki7.ui.components.resolveCameraUrl
import com.jimz011apps.hki7.ui.components.resolveEntityPictureUrl
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors
import com.jimz011apps.hki7.ui.utils.MdiIcon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val XboxGreen = Color(0xFF107C10)

// ─────────────────────────────────────────────────────────────────────────────
// Xbox
// ─────────────────────────────────────────────────────────────────────────────

/** A person the Xbox integration follows (the signed-in account or a friend). */
internal class XboxPerson(val device: IntegrationDevice, data: IntegrationData, currentUrl: String) {
    val gamertag = device.name
    val online = data[device.find("binary_sensor", "online")]?.state == "on"
    val inGame = data[device.find("binary_sensor", "in_game")]?.state == "on"
    val gamePass = data[device.find("binary_sensor", "has_game_pass")]?.state == "on"
    val status = data[device.find("sensor", "status")]?.state?.takeUnless { it == "unknown" || it == "unavailable" }
    val gamerscore = data.value(device.find("sensor", "gamer_score"))
    val nowPlayingEntity = data[device.find("sensor", "now_playing")]?.takeUnless { it.isUnavailable || it.state == "unknown" }
    val nowPlaying = nowPlayingEntity?.state
    val friends = data.value(device.find("sensor", "friends"))
    val followers = data.value(device.find("sensor", "follower"))
    val following = data.value(device.find("sensor", "following"))
    val lastOnline = data[device.find("sensor", "last_online")]?.state?.takeUnless { it == "unknown" || it == "unavailable" }
    val inParty = data[device.find("sensor", "in_party")]?.state?.takeUnless { it == "unknown" || it == "unavailable" }
    val gamerpic = resolveEntityPictureUrl(data[device.find("image", "gamerpic")], currentUrl)
    val gameArt = resolveEntityPictureUrl(data[device.find("image", "now_playing")], currentUrl)
}

@Composable
private fun rememberXbox(widget: HKIHomelabWidget, viewModel: MainViewModel): Triple<IntegrationData, List<IntegrationDevice>, List<XboxPerson>> {
    val data = rememberIntegrationData(widget, viewModel)
    val currentUrl by viewModel.currentUrl.collectAsState()
    val consoles = remember(data) { data.devices.filter { it.isXboxConsole() } }
    val people = remember(data, currentUrl) {
        data.devices.filterNot { it.isXboxConsole() }
            .filter { it.find("sensor", "gamer_score") != null || it.find("binary_sensor", "online") != null }
            .map { XboxPerson(it, data, currentUrl) }
    }
    return Triple(data, consoles, people)
}

private fun List<XboxPerson>.profile(id: String?) = firstOrNull { it.device.id == id } ?: firstOrNull()

@Composable
internal fun XboxHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val (data, consoles, people) = rememberXbox(widget, viewModel)
    val currentUrl by viewModel.currentUrl.collectAsState()
    val opts = widget.options
    val console = consoles.firstOrNull { it.id == opts["console"] } ?: consoles.firstOrNull()
    val profile = people.profile(opts["profile"])
    val friends = people.filter { it !== profile }
    val onlineFriends = friends.count { it.online }
    val player = data[console?.first("media_player")]
    val consoleOn = player != null && player.state != "off" && !player.isUnavailable
    val art = player?.let { resolveEntityPictureUrl(it, currentUrl) }?.takeIf { consoleOn } ?: profile?.gameArt
    val actions = rememberHomelabActions(viewModel)
    var dialog by remember(widget.id) { mutableStateOf(false) }
    val appColors = LocalHKIAppColors.current
    val nowPlaying = player?.attrString("media_title")?.takeIf { consoleOn } ?: profile?.nowPlaying
    HomelabCardFrame(
        widget = widget,
        icon = "mdi:microsoft-xbox",
        title = console?.name ?: profile?.gamertag ?: stringResource(R.string.iw_xbox_title),
        status = when {
            console == null && profile == null -> stringResource(R.string.homelab_not_found)
            console != null -> if (consoleOn) stringResource(R.string.iw_xbox_on) else stringResource(R.string.iw_xbox_off)
            else -> profile?.status ?: if (profile?.online == true) stringResource(R.string.iw_xbox_online) else stringResource(R.string.iw_xbox_offline)
        },
        statusColor = if (consoleOn || (console == null && profile?.online == true)) XboxGreen else IwGrey,
        onClick = if (isEditMode || (console == null && profile == null)) null else ({ dialog = true }),
        heroImage = art.takeIf { opts.flag("art", true) },
        hero = { square ->
            // Without art (switched off, or the picture would not load) a playing console says what is on.
            val playingTitle = nowPlaying?.takeIf { consoleOn || profile?.inGame == true }
            if (playingTitle != null) HomelabHeroValue(playingTitle, stringResource(R.string.iw_xbox_now_playing), "mdi:microsoft-xbox", XboxGreen, square)
            else HomelabHeroValue(profile?.gamerscore?.let { formatNumber(it) } ?: "—", stringResource(R.string.iw_xbox_gamerscore), "mdi:microsoft-xbox", XboxGreen, square)
        },
        compactStats = if (console == null && profile == null) emptyList() else listOfNotNull(
            profile?.let { HomelabCompactStat(it.gamerscore?.let { g -> formatNumber(g) } ?: "—", stringResource(R.string.iw_xbox_gamerscore), "mdi:trophy", XboxGreen) },
            HomelabCompactStat("$onlineFriends/${friends.size}", stringResource(R.string.iw_xbox_friends_online), "mdi:account-multiple", IwBlue).takeIf { friends.isNotEmpty() },
            profile?.followers?.let { HomelabCompactStat(formatNumber(it), stringResource(R.string.iw_xbox_followers), "mdi:account-heart", IwAmber) },
            console?.let {
                HomelabCompactStat(
                    stringResource(if (consoleOn) R.string.iw_xbox_on else R.string.iw_xbox_off),
                    it.name, "mdi:microsoft-xbox-controller", if (consoleOn) XboxGreen else IwGrey
                )
            } ?: profile?.let { HomelabCompactStat(stringResource(if (it.online) R.string.iw_xbox_online else R.string.iw_xbox_offline), it.gamertag, "mdi:account", if (it.online) XboxGreen else IwGrey) }
        )
    ) {
        if (console == null && profile == null) {
            HomelabEmptyState("mdi:microsoft-xbox", stringResource(R.string.iw_xbox_none), Modifier.weight(1f))
            return@HomelabCardFrame
        }
        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxHeight(0.9f).aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(XboxGreen.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                val pic = art ?: profile?.gamerpic
                if (pic != null) AsyncImage(pic, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else MdiIcon("mdi:microsoft-xbox-controller", tint = XboxGreen, size = 36.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    nowPlaying ?: stringResource(R.string.iw_xbox_nothing_playing),
                    color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Row {
                    if (profile != null && opts.flag("gamerscore", true)) HomelabStat(formatNumber(profile.gamerscore), stringResource(R.string.iw_xbox_gamerscore), "mdi:alpha-g-circle", XboxGreen)
                    if (opts.flag("friends", true) && friends.isNotEmpty()) HomelabStat("$onlineFriends/${friends.size}", stringResource(R.string.iw_xbox_friends_online), "mdi:account-multiple")
                    else if (profile?.friends != null && opts.flag("friends", true)) HomelabStat(formatNumber(profile.friends), stringResource(R.string.iw_xbox_friends), "mdi:account-multiple")
                }
                if (console != null && opts.flag("controls", true)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        XboxSmallButton(if (consoleOn) "mdi:power" else "mdi:power-standby", if (consoleOn) XboxGreen else null) {
                            player?.let { actions.call("media_player", if (consoleOn) "turn_off" else "turn_on", entity(it.entity_id)) }
                        }
                        if (consoleOn) {
                            XboxSmallButton("mdi:skip-previous") { actions.call("media_player", "media_previous_track", entity(player.entity_id)) }
                            XboxSmallButton(if (player.state == "playing") "mdi:pause" else "mdi:play") { actions.call("media_player", "media_play_pause", entity(player.entity_id)) }
                            XboxSmallButton("mdi:skip-next") { actions.call("media_player", "media_next_track", entity(player.entity_id)) }
                        }
                    }
                }
            }
        }
    }
    if (dialog) XboxDialog(widget, viewModel, data, consoles, people, console?.id, profile?.device?.id) { dialog = false }
}

private fun entity(id: String) = buildJsonObject { put("entity_id", id) }

@Composable
private fun XboxSmallButton(icon: String, tint: Color? = null, size: Dp = 34.dp, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(size)) {
        MdiIcon(icon, tint = tint ?: LocalHKIAppColors.current.onSurface, size = size * 0.55f)
    }
}

@Composable
private fun XboxDialog(
    widget: HKIHomelabWidget,
    viewModel: MainViewModel,
    data: IntegrationData,
    consoles: List<IntegrationDevice>,
    people: List<XboxPerson>,
    consoleId: String?,
    profileId: String?,
    onDismiss: () -> Unit
) {
    val tabs = buildList {
        if (consoles.isNotEmpty()) add("console" to stringResource(R.string.iw_xbox_tab_console))
        if (consoles.isNotEmpty()) add("remote" to stringResource(R.string.iw_xbox_tab_remote))
        if (people.isNotEmpty()) add("profile" to stringResource(R.string.iw_xbox_tab_profile))
        if (people.size > 1) add("friends" to stringResource(R.string.iw_xbox_tab_friends))
    }
    var tab by remember { mutableStateOf(tabs.firstOrNull()?.first ?: "profile") }
    var selectedConsole by remember { mutableStateOf(consoleId) }
    val console = consoles.firstOrNull { it.id == selectedConsole } ?: consoles.firstOrNull()
    val profile = people.profile(profileId)
    val actions = rememberHomelabActions(viewModel)
    val currentUrl by viewModel.currentUrl.collectAsState()
    val appColors = LocalHKIAppColors.current
    HomelabDialog(
        title = widget.title ?: console?.name ?: profile?.gamertag ?: stringResource(R.string.iw_xbox_title),
        icon = "mdi:microsoft-xbox",
        tabs = tabs, selected = tab, onSelect = { tab = it }, onDismiss = onDismiss
    ) {
        if ((tab == "console" || tab == "remote") && consoles.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                consoles.forEach { c -> FilterChip(selected = c.id == console?.id, onClick = { selectedConsole = c.id }, label = { Text(c.name, maxLines = 1) }) }
            }
        }
        when (tab) {
            "console" -> if (console != null) {
                val player = data[console.first("media_player")]
                val on = player != null && player.state != "off" && !player.isUnavailable
                val art = player?.let { resolveEntityPictureUrl(it, currentUrl) }?.takeIf { on }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(84.dp).clip(RoundedCornerShape(14.dp)).background(XboxGreen.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                        if (art != null) AsyncImage(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else MdiIcon("mdi:microsoft-xbox", tint = XboxGreen, size = 40.dp)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(player?.attrString("media_title")?.takeIf { on } ?: stringResource(if (on) R.string.iw_xbox_home else R.string.iw_xbox_off),
                            color = appColors.onSurface, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        player?.attrString("media_artist")?.takeIf { on }?.let { Text(it, color = appColors.onMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                    }
                }
                if (player != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        XboxSmallButton(if (on) "mdi:power" else "mdi:power-standby", if (on) XboxGreen else null, 44.dp) {
                            actions.call("media_player", if (on) "turn_off" else "turn_on", entity(player.entity_id))
                        }
                        XboxSmallButton("mdi:skip-previous", size = 44.dp) { actions.call("media_player", "media_previous_track", entity(player.entity_id)) }
                        XboxSmallButton(if (player.state == "playing") "mdi:pause" else "mdi:play", size = 44.dp) { actions.call("media_player", "media_play_pause", entity(player.entity_id)) }
                        XboxSmallButton("mdi:skip-next", size = 44.dp) { actions.call("media_player", "media_next_track", entity(player.entity_id)) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        XboxSmallButton("mdi:volume-minus", size = 44.dp) { actions.call("media_player", "volume_down", entity(player.entity_id)) }
                        val muted = player.attrString("is_volume_muted") == "true"
                        XboxSmallButton(if (muted) "mdi:volume-off" else "mdi:volume-high", size = 44.dp) {
                            actions.call("media_player", "volume_mute", buildJsonObject { put("entity_id", player.entity_id); put("is_volume_muted", !muted) })
                        }
                        XboxSmallButton("mdi:volume-plus", size = 44.dp) { actions.call("media_player", "volume_up", entity(player.entity_id)) }
                    }
                }
                val total = data[console.find("sensor", "total_storage")]
                val free = data[console.find("sensor", "free_storage")]
                if (total != null || free != null) {
                    HomelabSectionLabel(stringResource(R.string.iw_xbox_storage))
                    val t = total?.numberValue
                    val f = free?.numberValue
                    HomelabRow {
                        Row {
                            HomelabStat("${formatNumber(f, 1)} ${free?.unit.orEmpty()}", stringResource(R.string.iw_xbox_free), "mdi:harddisk")
                            HomelabStat("${formatNumber(t, 1)} ${total?.unit.orEmpty()}", stringResource(R.string.iw_xbox_total), "mdi:database")
                        }
                        if (t != null && f != null && t > 0) HomelabProgressBar(((t - f) / t).toFloat(), if (f / t < 0.1) IwRed else XboxGreen)
                    }
                }
            }
            "remote" -> if (console != null) {
                val remote = console.first("remote")
                if (remote == null) {
                    HomelabEmptyState("mdi:remote", stringResource(R.string.iw_xbox_no_remote))
                } else {
                    val send: (String) -> Unit = { cmd -> actions.call("remote", "send_command", buildJsonObject { put("entity_id", remote); put("command", cmd) }) }
                    XboxRemotePad(send)
                }
            }
            "profile" -> if (profile != null) XboxProfile(profile)
            "friends" -> XboxFriends(people.filter { it !== profile }, widget.options.flag("online_only", false))
        }
    }
}

/** The controller face: a d-pad, A/B/X/Y in their colours, and View, Xbox and Menu. */
@Composable
private fun XboxRemotePad(send: (String) -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            XboxSmallButton("mdi:view-grid-outline", size = 44.dp) { send(XboxButtons.VIEW) }
            XboxSmallButton("mdi:microsoft-xbox", XboxGreen, 56.dp) { send(XboxButtons.NEXUS) }
            XboxSmallButton("mdi:menu", size = 44.dp) { send(XboxButtons.MENU) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                XboxSmallButton("mdi:chevron-up", size = 48.dp) { send(XboxButtons.UP) }
                Row {
                    XboxSmallButton("mdi:chevron-left", size = 48.dp) { send(XboxButtons.LEFT) }
                    Spacer(Modifier.size(48.dp))
                    XboxSmallButton("mdi:chevron-right", size = 48.dp) { send(XboxButtons.RIGHT) }
                }
                XboxSmallButton("mdi:chevron-down", size = 48.dp) { send(XboxButtons.DOWN) }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                XboxFaceButton("Y", Color(0xFFFFB900)) { send(XboxButtons.Y) }
                Row {
                    XboxFaceButton("X", Color(0xFF0078D7)) { send(XboxButtons.X) }
                    Spacer(Modifier.size(48.dp))
                    XboxFaceButton("B", Color(0xFFE81123)) { send(XboxButtons.B) }
                }
                XboxFaceButton("A", Color(0xFF16C60C)) { send(XboxButtons.A) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(onClick = { send("GoBack") }) { MdiIcon("mdi:arrow-left", size = 18.dp); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.iw_xbox_back)) }
            TextButton(onClick = { send("GoHome") }) { MdiIcon("mdi:home-outline", size = 18.dp); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.iw_xbox_home)) }
            TextButton(onClick = { send("ShowGuide") }) { MdiIcon("mdi:menu-open", size = 18.dp); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.iw_xbox_guide)) }
        }
    }
}

@Composable
private fun XboxFaceButton(label: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).padding(3.dp).clip(CircleShape).background(color.copy(alpha = 0.22f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, color = color, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
}

@Composable
private fun XboxAvatar(person: XboxPerson, size: Dp) {
    Box(Modifier.size(size)) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(XboxGreen.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            if (person.gamerpic != null) AsyncImage(person.gamerpic, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else MdiIcon("mdi:account", tint = XboxGreen, size = size * 0.55f)
        }
        Box(
            Modifier.align(Alignment.BottomEnd).size(size * 0.28f).background(MaterialTheme.colorScheme.surface, CircleShape).padding(2.dp)
                .background(if (person.online) XboxGreen else IwGrey, CircleShape)
        )
    }
}

@Composable
private fun XboxProfile(p: XboxPerson) {
    val appColors = LocalHKIAppColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        XboxAvatar(p, 72.dp)
        Column(Modifier.weight(1f)) {
            Text(p.gamertag, color = appColors.onSurface, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(p.status ?: stringResource(if (p.online) R.string.iw_xbox_online else R.string.iw_xbox_offline), color = if (p.online) XboxGreen else appColors.onMuted, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            if (p.gamePass) HomelabStatusChip(stringResource(R.string.iw_xbox_game_pass), XboxGreen)
        }
    }
    HomelabRow {
        Row {
            HomelabStat(formatNumber(p.gamerscore), stringResource(R.string.iw_xbox_gamerscore), "mdi:alpha-g-circle", XboxGreen)
            HomelabStat(formatNumber(p.friends), stringResource(R.string.iw_xbox_friends), "mdi:account-multiple")
        }
        Row {
            HomelabStat(formatNumber(p.followers), stringResource(R.string.iw_xbox_followers), "mdi:account-arrow-left")
            HomelabStat(formatNumber(p.following), stringResource(R.string.iw_xbox_following), "mdi:account-arrow-right")
        }
    }
    val np = p.nowPlayingEntity
    if (np != null) {
        HomelabSectionLabel(stringResource(R.string.iw_xbox_now_playing))
        HomelabRow {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                p.gameArt?.let { AsyncImage(it, null, Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop) }
                Column(Modifier.weight(1f)) {
                    Text(np.state, color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    listOfNotNull(np.attrString("developer"), np.attrString("platform")).joinToString(" · ").takeIf { it.isNotBlank() }?.let {
                        Text(it, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
            val unlocked = np.attrString("achievements_unlocked")?.toDoubleOrNull()
            val total = np.attrString("achievements_total")?.toDoubleOrNull()
            val gsNow = np.attrString("gamerscore_current")?.toDoubleOrNull()
            val gsTotal = np.attrString("gamerscore_total")?.toDoubleOrNull()
            if (unlocked != null && total != null) Row {
                HomelabStat("${formatNumber(unlocked)}/${formatNumber(total)}", stringResource(R.string.iw_xbox_achievements), "mdi:trophy-outline", IwAmber)
                if (gsNow != null && gsTotal != null) HomelabStat("${formatNumber(gsNow)}/${formatNumber(gsTotal)}", stringResource(R.string.iw_xbox_gamerscore), "mdi:alpha-g-circle", XboxGreen)
            }
            val progress = np.attrString("progress")?.trimEnd('%')?.toDoubleOrNull()
                ?: if (unlocked != null && total != null && total > 0) unlocked / total * 100 else null
            if (progress != null) HomelabProgressBar((progress / 100).toFloat(), XboxGreen)
        }
    }
    IwInfoLine("mdi:clock-outline", stringResource(R.string.iw_xbox_last_online), p.lastOnline?.let { ageOf(it)?.let { a -> stringResource(R.string.iw_ago, a) } ?: it }.takeUnless { p.online })
    IwInfoLine("mdi:account-group", stringResource(R.string.iw_xbox_party), p.inParty)
}

@Composable
private fun XboxFriends(friends: List<XboxPerson>, onlineOnly: Boolean) {
    var onlyOnline by remember { mutableStateOf(onlineOnly) }
    val appColors = LocalHKIAppColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !onlyOnline, onClick = { onlyOnline = false }, label = { Text(stringResource(R.string.iw_uptime_tab_all)) })
        FilterChip(selected = onlyOnline, onClick = { onlyOnline = true }, label = { Text(stringResource(R.string.iw_xbox_online)) })
    }
    val list = friends.filter { !onlyOnline || it.online }
        .sortedWith(compareByDescending<XboxPerson> { it.inGame }.thenByDescending { it.online }.thenBy { it.gamertag.lowercase() })
    if (list.isEmpty()) HomelabEmptyState("mdi:account-multiple-outline", stringResource(R.string.iw_xbox_no_friends_online))
    list.forEach { f ->
        HomelabRow {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                XboxAvatar(f, 42.dp)
                Column(Modifier.weight(1f)) {
                    Text(f.gamertag, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        f.nowPlaying ?: f.status ?: stringResource(if (f.online) R.string.iw_xbox_online else R.string.iw_xbox_offline),
                        color = if (f.inGame) XboxGreen else appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                f.gamerscore?.let { Text(formatNumber(it), color = appColors.onMuted, style = MaterialTheme.typography.labelMedium) }
            }
        }
    }
}

@Composable
internal fun XboxWidgetOptions(viewModel: MainViewModel, options: Map<String, String>, onOptions: (Map<String, String>) -> Unit) {
    val devices = rememberDevicesForOptions(viewModel, com.jimz011apps.hki7.data.HOMELAB_KIND_XBOX)
    val consoles = devices.filter { it.isXboxConsole() }
    val people = devices.filterNot { it.isXboxConsole() }.filter { it.find("sensor", "gamer_score") != null || it.find("binary_sensor", "online") != null }
    IwDevicePicker(stringResource(R.string.iw_xbox_which_console), consoles, options["console"]) { onOptions(options + ("console" to it)) }
    IwDevicePicker(stringResource(R.string.iw_xbox_which_profile), people, options["profile"]) { onOptions(options + ("profile" to it)) }
    SettingsSubcategory(stringResource(R.string.iw_shown_title), null)
    IwOptionToggle(stringResource(R.string.iw_xbox_show_art), stringResource(R.string.iw_xbox_show_art_hint), "mdi:image-outline", options.flag("art", true)) { onOptions(options + ("art" to it.toString())) }
    IwOptionToggle(stringResource(R.string.iw_xbox_gamerscore), null, "mdi:alpha-g-circle", options.flag("gamerscore", true)) { onOptions(options + ("gamerscore" to it.toString())) }
    IwOptionToggle(stringResource(R.string.iw_xbox_friends_online), null, "mdi:account-multiple", options.flag("friends", true)) { onOptions(options + ("friends" to it.toString())) }
    IwOptionToggle(stringResource(R.string.iw_xbox_show_controls), null, "mdi:play-pause", options.flag("controls", true)) { onOptions(options + ("controls" to it.toString())) }
    IwOptionToggle(stringResource(R.string.iw_xbox_online_only), stringResource(R.string.iw_xbox_online_only_hint), "mdi:account-check", options.flag("online_only", false)) { onOptions(options + ("online_only" to it.toString())) }
    Text(stringResource(R.string.iw_xbox_requirements), style = MaterialTheme.typography.bodySmall, color = LocalHKIAppColors.current.onMuted)
}

// ─────────────────────────────────────────────────────────────────────────────
// Radio Browser
// ─────────────────────────────────────────────────────────────────────────────

/** Plays a Radio Browser station on [player]: resolved to its stream when possible, else by media-source id. */
private suspend fun playStation(viewModel: MainViewModel, player: String, contentId: String, mime: String?) {
    val resolved = runCatching { viewModel.resolveMediaSource(contentId) }.getOrNull()
    val url = resolved?.first?.let { u -> if (u.startsWith("/")) viewModel.currentUrl.value.trimEnd('/') + u else u }
    viewModel.callServiceRawAwait("media_player", "play_media", buildJsonObject {
        put("entity_id", player)
        put("media_content_id", url ?: contentId)
        put("media_content_type", resolved?.second ?: mime ?: "audio/mpeg")
    })
}

private fun HAMediaBrowseItem.isStation() = can_play && !can_expand

@Composable
internal fun RadioBrowserHomelabCard(widget: HKIHomelabWidget, viewModel: MainViewModel, isEditMode: Boolean) {
    val opts = widget.options
    val playerId = opts["player"]
    val stations = remember(opts["stations"]) { decodeRadioStations(opts["stations"]) }
    val flow = remember(viewModel, playerId) { viewModel.entitiesFor(listOfNotNull(playerId)) }
    val playerList by flow.collectAsState()
    val player = playerList.firstOrNull()
    val currentUrl by viewModel.currentUrl.collectAsState()
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val failed = stringResource(R.string.homelab_action_failed)
    val actions = rememberHomelabActions(viewModel)
    var dialog by remember(widget.id) { mutableStateOf(false) }
    val appColors = LocalHKIAppColors.current
    val playing = player?.state == "playing"
    val art = player?.takeIf { playing || it.state == "paused" }?.let { resolveEntityPictureUrl(it, currentUrl) }
    val play: (String, String?) -> Unit = { id, mime ->
        if (playerId != null) scope.launch {
            runCatching { playStation(viewModel, playerId, id, mime) }.onFailure {
                android.widget.Toast.makeText(context, failed.format(it.message ?: ""), android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    HomelabCardFrame(
        widget = widget,
        icon = "mdi:radio",
        title = stringResource(R.string.iw_radio_title),
        status = when {
            playerId == null -> stringResource(R.string.iw_radio_pick_player)
            player == null -> stringResource(R.string.homelab_not_found)
            else -> player.attrString("friendly_name") ?: player.entity_id
        },
        statusColor = if (playing) IwGreen else IwGrey,
        onClick = if (isEditMode || playerId == null) null else ({ dialog = true }),
        heroImage = art,
        hero = { square -> HomelabHeroValue(player?.attrString("media_title")?.takeIf { playing } ?: stations.size.toString(), stringResource(if (playing) R.string.iw_xbox_now_playing else R.string.iw_radio_favourites), "mdi:radio", IwBlue, square) }
    ) {
        if (playerId == null) {
            HomelabEmptyState("mdi:radio", stringResource(R.string.iw_radio_setup_hint), Modifier.weight(1f))
            return@HomelabCardFrame
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(IwBlue.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                if (art != null) AsyncImage(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else MdiIcon("mdi:radio", tint = IwBlue, size = 24.dp)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    player?.attrString("media_title")?.takeIf { playing || player.state == "paused" } ?: stringResource(R.string.iw_radio_idle),
                    color = appColors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                player?.attrString("media_artist")?.takeIf { playing }?.let { Text(it, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            if (player != null && (playing || player.state == "paused")) {
                IconButton(onClick = { actions.call("media_player", if (playing) "media_pause" else "media_play", entity(player.entity_id)) }) {
                    MdiIcon(if (playing) "mdi:pause" else "mdi:play", tint = appColors.onSurface)
                }
                IconButton(onClick = { actions.call("media_player", "media_stop", entity(player.entity_id)) }) { MdiIcon("mdi:stop", tint = appColors.onSurface) }
            }
        }
        Spacer(Modifier.weight(1f))
        if (stations.isEmpty()) {
            Text(stringResource(R.string.iw_radio_no_favourites), color = appColors.onMuted, style = MaterialTheme.typography.bodySmall)
        } else {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                stations.forEach { s ->
                    RadioStationTile(s.title, s.thumbnail?.let { resolveCameraUrl(it, currentUrl) }, isPlaying = playing && player.attrString("media_title") == s.title) {
                        if (!isEditMode) play("$RADIO_BROWSER_ROOT/${s.id}", null)
                    }
                }
            }
        }
    }
    if (dialog && playerId != null) {
        RadioBrowserDialog(widget, viewModel, stations, play) { dialog = false }
    }
}

@Composable
private fun RadioStationTile(title: String, thumbnail: String?, isPlaying: Boolean, onClick: () -> Unit) {
    val appColors = LocalHKIAppColors.current
    Column(Modifier.width(64.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(if (isPlaying) IwGreen.copy(alpha = 0.25f) else appColors.subtleSurface),
            contentAlignment = Alignment.Center
        ) {
            if (thumbnail != null) AsyncImage(thumbnail, null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit)
            else MdiIcon("mdi:radio-tower", tint = appColors.onMuted, size = 24.dp)
            if (isPlaying) MdiIcon("mdi:volume-high", tint = IwGreen, size = 16.dp, modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp))
        }
        Text(title, color = appColors.onSurface, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RadioBrowserDialog(
    widget: HKIHomelabWidget,
    viewModel: MainViewModel,
    stations: List<RadioStationRef>,
    play: (String, String?) -> Unit,
    onDismiss: () -> Unit
) {
    var tab by remember { mutableStateOf(if (stations.isEmpty()) "browse" else "favourites") }
    val currentUrl by viewModel.currentUrl.collectAsState()
    HomelabDialog(
        title = widget.title ?: stringResource(R.string.iw_radio_title),
        icon = "mdi:radio",
        tabs = listOf("favourites" to stringResource(R.string.iw_radio_favourites), "browse" to stringResource(R.string.iw_radio_browse)),
        selected = tab, onSelect = { tab = it }, onDismiss = onDismiss
    ) {
        if (tab == "favourites") {
            if (stations.isEmpty()) HomelabEmptyState("mdi:star-outline", stringResource(R.string.iw_radio_no_favourites))
            stations.forEach { s ->
                RadioRow(s.title, null, s.thumbnail?.let { resolveCameraUrl(it, currentUrl) }, canExpand = false, favourite = null, onClick = { play("$RADIO_BROWSER_ROOT/${s.id}", null) })
            }
        } else {
            RadioBrowserTree(viewModel, onPlay = { play(it.media_content_id.orEmpty(), it.media_content_type) }, favourites = null, onToggleFavourite = null)
        }
    }
}

/** Browses Radio Browser's tree (popular, categories, countries, languages, local). */
@Composable
internal fun RadioBrowserTree(
    viewModel: MainViewModel,
    onPlay: (HAMediaBrowseItem) -> Unit,
    favourites: Set<String>?,
    onToggleFavourite: ((HAMediaBrowseItem) -> Unit)?,
) {
    var path by remember { mutableStateOf(listOf(RADIO_BROWSER_ROOT to "")) }
    var node by remember { mutableStateOf<HAMediaBrowseItem?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    val currentUrl by viewModel.currentUrl.collectAsState()
    val appColors = LocalHKIAppColors.current
    val current = path.last().first
    LaunchedEffect(current) {
        loading = true; error = false; filter = ""
        val result = runCatching { viewModel.browseMediaSource(current) }.getOrNull()
        node = result
        error = result == null
        loading = false
    }
    if (path.size > 1) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { path = path.dropLast(1) }) { MdiIcon("mdi:arrow-left", size = 18.dp); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.iw_xbox_back)) }
            Text(path.drop(1).joinToString(" › ") { it.second }, color = appColors.onMuted, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
    when {
        loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
        error -> HomelabEmptyState("mdi:radio-off", stringResource(R.string.iw_radio_browse_failed))
        else -> {
            val children = node?.children.orEmpty()
            if (children.size > 12) {
                androidx.compose.material3.OutlinedTextField(
                    value = filter, onValueChange = { filter = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    leadingIcon = { MdiIcon("mdi:magnify", size = 20.dp) },
                    placeholder = { Text(stringResource(R.string.iw_radio_filter)) }
                )
            }
            val shown = children.filter { filter.isBlank() || it.title.orEmpty().contains(filter, ignoreCase = true) }.take(200)
            if (shown.isEmpty()) HomelabEmptyState("mdi:radio", stringResource(R.string.iw_radio_empty))
            shown.forEach { item ->
                val id = item.media_content_id.orEmpty()
                RadioRow(
                    title = item.title ?: id,
                    subtitle = item.artist,
                    thumbnail = item.thumbnail?.let { resolveCameraUrl(it, currentUrl) },
                    canExpand = item.can_expand,
                    favourite = if (onToggleFavourite != null && item.isStation()) (id.substringAfterLast('/') in favourites.orEmpty()) else null,
                    onToggleFavourite = { onToggleFavourite?.invoke(item) },
                    onClick = { if (item.can_expand) path = path + (id to (item.title ?: "")) else if (item.can_play) onPlay(item) }
                )
            }
        }
    }
}

@Composable
private fun RadioRow(
    title: String,
    subtitle: String?,
    thumbnail: String?,
    canExpand: Boolean,
    favourite: Boolean?,
    onToggleFavourite: () -> Unit = {},
    onClick: () -> Unit
) {
    val appColors = LocalHKIAppColors.current
    HomelabRow(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(appColors.subtleSurface), contentAlignment = Alignment.Center) {
                if (thumbnail != null) AsyncImage(thumbnail, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                else MdiIcon(if (canExpand) "mdi:folder-music-outline" else "mdi:radio-tower", tint = appColors.onMuted, size = 20.dp)
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = appColors.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                subtitle?.let { Text(it, color = appColors.onMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            if (favourite != null) IconButton(onClick = onToggleFavourite) {
                MdiIcon(if (favourite) "mdi:star" else "mdi:star-outline", tint = if (favourite) IwAmber else appColors.onMuted)
            }
            MdiIcon(if (canExpand) "mdi:chevron-right" else "mdi:play", tint = appColors.onMuted, size = 20.dp)
        }
    }
}

@Composable
internal fun RadioBrowserWidgetOptions(viewModel: MainViewModel, options: Map<String, String>, onOptions: (Map<String, String>) -> Unit) {
    val all by viewModel.entities.collectAsState()
    val players = remember(all) { all.filter { it.entity_id.startsWith("media_player.") && !it.isUnavailable }.sortedBy { (it.attrString("friendly_name") ?: it.entity_id).lowercase() } }
    val stations = remember(options["stations"]) { decodeRadioStations(options["stations"]) }
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf(false) }
    SettingsSubcategory(stringResource(R.string.iw_radio_player), stringResource(R.string.iw_radio_player_hint))
    if (players.isEmpty()) Text(stringResource(R.string.iw_radio_no_players), color = LocalHKIAppColors.current.onMuted, style = MaterialTheme.typography.bodySmall)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        players.forEach { p: HAEntity ->
            FilterChip(selected = options["player"] == p.entity_id, onClick = { onOptions(options + ("player" to p.entity_id)) }, label = { Text(p.attrString("friendly_name") ?: p.entity_id, maxLines = 1) })
        }
    }
    SettingsSubcategory(stringResource(R.string.iw_radio_favourites), stringResource(R.string.iw_radio_favourites_hint))
    stations.forEachIndexed { index, s ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            MdiIcon("mdi:radio-tower", size = 18.dp, tint = LocalHKIAppColors.current.onMuted)
            Spacer(Modifier.width(8.dp))
            Text(s.title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            IconButton(enabled = index > 0, onClick = { onOptions(options + ("stations" to encodeRadioStations(stations.toMutableList().apply { add(index - 1, removeAt(index)) }))) }) { MdiIcon("mdi:arrow-up", size = 18.dp) }
            IconButton(onClick = { onOptions(options + ("stations" to encodeRadioStations(stations - s))) }) { MdiIcon("mdi:close", size = 18.dp) }
        }
    }
    TextButton(onClick = { preview = !preview }) {
        MdiIcon(if (preview) "mdi:chevron-up" else "mdi:magnify", size = 18.dp)
        Spacer(Modifier.width(6.dp))
        Text(stringResource(if (preview) R.string.iw_radio_hide_browser else R.string.iw_radio_find_stations))
    }
    if (preview) {
        RadioBrowserTree(
            viewModel,
            onPlay = { item -> options["player"]?.let { p -> scope.launch { try { playStation(viewModel, p, item.media_content_id.orEmpty(), item.media_content_type) } catch (e: CancellationException) { throw e } catch (_: Exception) { } } } },
            favourites = stations.map { it.id }.toSet(),
            onToggleFavourite = { item ->
                val id = item.media_content_id.orEmpty().substringAfterLast('/')
                val next = if (stations.any { it.id == id }) stations.filterNot { it.id == id }
                else stations + RadioStationRef(id, item.title ?: id, item.thumbnail)
                onOptions(options + ("stations" to encodeRadioStations(next)))
            }
        )
    }
    Text(stringResource(R.string.iw_radio_requirements), style = MaterialTheme.typography.bodySmall, color = LocalHKIAppColors.current.onMuted)
}
