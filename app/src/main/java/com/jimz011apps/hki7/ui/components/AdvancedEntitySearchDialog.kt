package com.jimz011apps.hki7.ui.components

import com.jimz011apps.hki7.R

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jimz011apps.hki7.data.HAEntity
import com.jimz011apps.hki7.ui.theme.LocalHKIAppColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvancedEntitySearchDialog(
    allEntities: List<HAEntity>,
    onDismiss: () -> Unit,
    onEntitiesSelected: (List<String>) -> Unit,
    title: String? = null,
    singleSelect: Boolean = false,
    preselectedIds: Set<String> = emptySet(),
    /** Optional label + handler entries that aren't entities at all (an empty or action button),
     *  shown above the list. The caller closes the dialog itself. */
    extraActions: List<Pair<String, () -> Unit>> = emptyList()
) {
    val appColors = LocalHKIAppColors.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedDomain by remember { mutableStateOf("__all__") }
    val selectedIds = remember { mutableStateListOf<String>() }

    LaunchedEffect(preselectedIds) {
        selectedIds.clear()
        selectedIds.addAll(preselectedIds)
    }
    
    val domains = remember(allEntities) {
        listOf("__all__") + allEntities.map { it.entity_id.split(".").first() }.distinct().sorted()
    }

    // derivedStateOf: only re-filter/re-sort when the query, domain, or selection actually
    // changes, not on every recomposition of the dialog.
    val filteredEntities by remember(allEntities) {
        derivedStateOf {
            allEntities.filter { entity ->
                val matchesSearch = entity.friendlyName?.contains(searchQuery, ignoreCase = true) == true ||
                                    entity.entity_id.contains(searchQuery, ignoreCase = true)
                val matchesDomain = selectedDomain == "__all__" || entity.entity_id.startsWith("$selectedDomain.")
                matchesSearch && matchesDomain
            }.sortedWith(compareByDescending<HAEntity> { selectedIds.contains(it.entity_id) }.thenBy { it.friendlyName ?: it.entity_id })
        }
    }

    ModernSettingsDialogFrame(
        title = title ?: stringResource(R.string.entity_search_select_items),
        subtitle = if (singleSelect) {
            stringResource(R.string.entity_search_choose_one)
        } else {
            stringResource(R.string.entity_search_choose_multiple)
        },
        icon = Icons.Default.Search,
        onDismiss = onDismiss,
        content = {
            Column(modifier = Modifier.fillMaxSize()) {

                // Search Bar
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)),
                    placeholder = { Text(stringResource(R.string.ui_search_bce0641), color = appColors.onMuted) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = appColors.onMuted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = appColors.onSurface,
                        unfocusedTextColor = appColors.onSurface,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = appColors.onMuted,
                        focusedContainerColor = appColors.elevated,
                        unfocusedContainerColor = appColors.elevated,
                        cursorColor = MaterialTheme.colorScheme.primary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )

                Spacer(Modifier.height(16.dp))

                // Domain Filter Chips
                PrimaryScrollableTabRow(
                    selectedTabIndex = domains.indexOf(selectedDomain).coerceAtLeast(0),
                    modifier = Modifier.swipeToAdjacentTab(
                        tabs = domains,
                        selected = selectedDomain,
                        respectChildGestures = false,
                        onSelect = { selectedDomain = it }
                    ),
                    containerColor = Color.Transparent,
                    edgePadding = 0.dp,
                    divider = {},
                    indicator = {}
                ) {
                    domains.forEach { domain ->
                        val isSelected = selectedDomain == domain
                        SettingsChoiceChip(
                            selected = isSelected,
                            onClick = { selectedDomain = domain },
                            label = {
                                Text(
                                    if (domain == "__all__") stringResource(R.string.ui_all_6a72085)
                                    else domain.replace('_', ' ').replaceFirstChar { it.uppercase() }
                                )
                            },
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                if (extraActions.isNotEmpty()) {
                    extraActions.forEach { (label, onClick) ->
                        OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(label)
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                }

                if (!singleSelect && filteredEntities.isNotEmpty()) {
                    // Acts on what the search and domain filter currently show.
                    SelectAllRow(
                        selectedCount = filteredEntities.count { selectedIds.contains(it.entity_id) },
                        totalCount = filteredEntities.size,
                        onSelectAll = {
                            filteredEntities.forEach { if (!selectedIds.contains(it.entity_id)) selectedIds.add(it.entity_id) }
                        },
                        onDeselectAll = {
                            val shown = filteredEntities.map { it.entity_id }.toSet()
                            selectedIds.removeAll { it in shown }
                        }
                    )
                }
                val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyColumn(modifier = Modifier.weight(1f).fadingEdges(listState), state = listState) {
                    items(filteredEntities, key = { it.entity_id }) { entity ->
                        val isChecked = selectedIds.contains(entity.entity_id)
                        ListItem(
                            modifier = Modifier.clickable {
                                if (singleSelect) {
                                    onEntitiesSelected(listOf(entity.entity_id))
                                    onDismiss()
                                } else {
                                    if (isChecked) selectedIds.remove(entity.entity_id)
                                    else selectedIds.add(entity.entity_id)
                                }
                            },
                            headlineContent = { 
                                Text(entity.friendlyName ?: entity.entity_id, color = appColors.onSurface, fontWeight = FontWeight.SemiBold) 
                            },
                            supportingContent = { 
                                Text(entity.entity_id, color = appColors.onMuted, style = MaterialTheme.typography.bodySmall) 
                            },
                            leadingContent = {
                                if (!singleSelect) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = null,
                                        colors = CheckboxDefaults.colors(checkedColor = Color(0xFFAF7AC5))
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Category,
                                        contentDescription = null,
                                        tint = appColors.onMuted
                                    )
                                }
                            },
                            trailingContent = {
                                Icon(
                                    imageVector = when(entity.entity_id.split(".").first()) {
                                        "light" -> Icons.Default.Lightbulb
                                        "switch" -> Icons.Default.Power
                                        "sensor" -> Icons.Default.Sensors
                                        "binary_sensor" -> Icons.Default.RadioButtonChecked
                                        "media_player" -> Icons.Default.PlayCircle
                                        "sun" -> Icons.Default.WbSunny
                                        "weather" -> Icons.Default.Cloud
                                        else -> Icons.Default.DeviceUnknown
                                    },
                                    contentDescription = null, 
                                    tint = if (entity.state == "on") Color(0xFFFFA500) else appColors.onMuted
                                )
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                        )
                    }
                }
            }
        },
        footer = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_cancel_77dfd21)) }
            if (!singleSelect) {
                Button(
                    onClick = { onEntitiesSelected(selectedIds.toList()); onDismiss() },
                    enabled = selectedIds.isNotEmpty()
                ) { Text(stringResource(R.string.ui_add_016df71, selectedIds.size)) }
            }
        }
    )
}
