package com.jimz011apps.hki7.data

import java.util.UUID

/** One dashboard item taken with Copy in edit mode, complete with all of its settings. */
sealed interface HKICopiedItem {
    /** A single button, camera, vacuum or weather card out of a [HKIButtonStack]. */
    data class StackItem(val stack: HKIButtonStack, val entityId: String) : HKICopiedItem

    /** A widget or a whole stack. */
    data class Widget(val widget: HKIRoomWidget) : HKICopiedItem

    /** A header pill. */
    data class Badge(val badge: HKIBadge) : HKICopiedItem
}

enum class HKIPasteResult { PASTED, DUPLICATE, NOT_SUPPORTED }

private const val KIND_WEATHER = "weather"

private data class StackEntry(val kind: String, val entityId: String, val config: HKIButtonConfig)

/** What a stack holds: "button", "camera", "vacuum" or "weather"; null when items can't be added. */
private fun HKIButtonStack.itemKind(): String? = when {
    stackType == "camera" || stackType == "vacuum" || stackType == KIND_WEATHER -> stackType
    stackType == "adaptive_lighting" || stackType.startsWith("single_") -> null
    else -> "button"
}

/** A copy that can live next to the original: every id the app made up is replaced. Home Assistant
 *  entity ids stay, so the copy controls the same things. */
fun HKIRoomWidget.withNewIds(): HKIRoomWidget {
    val id = UUID.randomUUID().toString()
    return when (this) {
        is HKIButtonStack -> {
            val newIds = entityIds.associateWith(::copiedEntityId)
            copy(
                id = id,
                entityIds = entityIds.map { newIds.getValue(it) },
                buttonConfigs = buttonConfigs.mapKeys { (key, _) -> newIds[key] ?: key }
            )
        }
        is HKISwipingStack -> copy(id = id, widgets = widgets.map { it.withNewIds() })
        is HKIEmptyStack -> copy(id = id, widgets = widgets.map { it.withNewIds() })
        is HKISensorGraphStack -> copy(id = id, graphs = graphs.map { it.copy(id = UUID.randomUUID().toString()) })
        is HKISingleEntityWidget -> copy(id = id, entityId = copiedEntityId(entityId))
        is HKISubtitleWidget -> copy(id = id)
        is HKIEnergyCardWidget -> copy(id = id)
        is HKIEnergyStack -> copy(id = id)
        is HKIClimateCardWidget -> copy(id = id)
        is HKIClimateStack -> copy(id = id)
        is HKIMediaPlayerWidget -> copy(id = id)
        is HKISensorGraphWidget -> copy(id = id)
        is HKIMarkdownWidget -> copy(id = id)
        is HKIClockWidget -> copy(id = id)
        is HKIIframeWidget -> copy(id = id)
        is HKIWeatherWidget -> copy(id = id)
        is HKICalendarWidget -> copy(id = id)
        is HKIWasteCollectionWidget -> copy(id = id)
        is HKIFindDevicesWidget -> copy(id = id)
        is HKIF1Widget -> copy(id = id)
        is HKIHomelabWidget -> copy(id = id)
        is HKIBatteryCardWidget -> copy(id = id)
        is HKIParcelsWidget -> copy(id = id)
        is HKITodoWidget -> copy(id = id)
        is HKIUnknownWidget -> copy(id = id)
    }
}

/** Empty and action buttons, custom cameras and weather cards have ids the app made up, which must
 *  differ within a stack; anything else is a Home Assistant entity and keeps its id. */
private fun copiedEntityId(entityId: String): String = when {
    isSpacerEntityId(entityId) -> newSpacerEntityId()
    isActionItemId(entityId) -> newActionItemId()
    entityId.startsWith("custom_camera_") -> "custom_camera_${UUID.randomUUID()}"
    entityId.startsWith("weather_") -> "weather_${UUID.randomUUID()}"
    else -> entityId
}

fun HKIBadge.asCopy(side: String): HKIBadge =
    copy(id = UUID.randomUUID().toString(), entityId = copiedEntityId(entityId), side = side)

/** This item as a widget of its own, or null for a header pill. */
fun HKICopiedItem.asWidget(): HKIRoomWidget? = when (this) {
    is HKICopiedItem.Badge -> null
    is HKICopiedItem.Widget -> widget.withNewIds()
    is HKICopiedItem.StackItem -> {
        val config = stack.buttonConfigs[entityId] ?: HKIButtonConfig()
        val id = UUID.randomUUID().toString()
        when (val kind = stack.itemKind()) {
            KIND_WEATHER -> HKIWeatherWidget(
                id = id,
                entityId = config.weatherEntityId,
                style = config.weatherStyle ?: "current",
                imageUrl = config.weatherImageUrl,
                title = config.name,
                icon = config.icon,
                cornerRadius = stack.cornerRadius,
                isHidden = config.hidden,
                visibilityStart = config.visibilityStart,
                visibilityEnd = config.visibilityEnd,
                visibilityRangeMode = config.visibilityRangeMode,
                visibilityRecurrence = config.visibilityRecurrence,
                visibilityConditionEntityId = config.visibilityConditionEntityId,
                visibilityConditionState = config.visibilityConditionState,
                visibilityConditionNegate = config.visibilityConditionNegate,
                visibilityConditions = config.visibilityConditions,
                visibilityMatch = config.visibilityMatch
            )
            else -> HKISingleEntityWidget(
                id = id,
                width = if (kind == "button" || kind == null) "half" else "full",
                entityId = copiedEntityId(entityId),
                kind = kind ?: "button",
                isSquare = stack.isSquare,
                cornerRadius = stack.cornerRadius,
                cameraAspectRatio = stack.cameraAspectRatio,
                buttonStyle = stack.buttonStyle,
                config = config
            )
        }
    }
}

/** This item as an entry of a [HKIButtonStack], or null when it is more than one button. */
private fun HKICopiedItem.asStackEntry(): StackEntry? = when (this) {
    is HKICopiedItem.Badge -> null
    is HKICopiedItem.StackItem -> stack.itemKind()?.let {
        StackEntry(it, copiedEntityId(entityId), stack.buttonConfigs[entityId] ?: HKIButtonConfig())
    }
    is HKICopiedItem.Widget -> when (widget) {
        is HKISingleEntityWidget -> StackEntry(widget.kind, copiedEntityId(widget.entityId), widget.config.withVisibilityOf(widget))
        is HKIWeatherWidget -> StackEntry(
            KIND_WEATHER,
            "weather_${UUID.randomUUID()}",
            HKIButtonConfig(
                name = widget.title,
                icon = widget.icon,
                weatherStyle = widget.style,
                weatherEntityId = widget.entityId,
                weatherImageUrl = widget.imageUrl
            ).withVisibilityOf(widget)
        )
        else -> null
    }
}

/** A widget's own visibility rule, carried over unless the button already has one. */
private fun HKIButtonConfig.withVisibilityOf(widget: HKIRoomWidget): HKIButtonConfig {
    val hasOwnRule = visibilityStart != null || visibilityEnd != null ||
        visibilityConditionEntityId != null || visibilityConditions.isNotEmpty()
    if (hasOwnRule) return copy(hidden = hidden || widget.isHidden)
    return copy(
        hidden = hidden || widget.isHidden,
        visibilityStart = widget.visibilityStart,
        visibilityEnd = widget.visibilityEnd,
        visibilityRangeMode = widget.visibilityRangeMode,
        visibilityRecurrence = widget.visibilityRecurrence,
        visibilityConditionEntityId = widget.visibilityConditionEntityId,
        visibilityConditionState = widget.visibilityConditionState,
        visibilityConditionNegate = widget.visibilityConditionNegate,
        visibilityConditions = widget.visibilityConditions,
        visibilityMatch = widget.visibilityMatch
    )
}

/** Whether [stack] takes this item: a button stack takes one item of its own kind, a container any
 *  widget except a swiping stack, which has to stand on its own. */
fun HKICopiedItem.fitsIn(stack: HKIRoomWidget): Boolean = when (stack) {
    is HKIButtonStack -> stack.itemKind().let { it != null && it == asStackEntry()?.kind }
    is HKISwipingStack, is HKIEmptyStack ->
        this is HKICopiedItem.StackItem || (this is HKICopiedItem.Widget && widget !is HKISwipingStack)
    else -> false
}

/** [stack] with this item added at the end; the stack is null unless the result is PASTED. */
fun HKICopiedItem.pastedInto(stack: HKIRoomWidget): Pair<HKIPasteResult, HKIRoomWidget?> {
    if (!fitsIn(stack)) return HKIPasteResult.NOT_SUPPORTED to null
    return when (stack) {
        is HKIButtonStack -> {
            val entry = asStackEntry() ?: return HKIPasteResult.NOT_SUPPORTED to null
            // A stack keeps its settings per entity, so it can hold each entity only once.
            if (entry.entityId in stack.entityIds) HKIPasteResult.DUPLICATE to null
            else HKIPasteResult.PASTED to stack.copy(
                entityIds = stack.entityIds + entry.entityId,
                buttonConfigs = stack.buttonConfigs + (entry.entityId to entry.config)
            )
        }
        is HKISwipingStack -> HKIPasteResult.PASTED to stack.copy(widgets = stack.widgets + listOfNotNull(asWidget()))
        is HKIEmptyStack -> HKIPasteResult.PASTED to stack.copy(widgets = stack.widgets + listOfNotNull(asWidget()))
        else -> HKIPasteResult.NOT_SUPPORTED to null
    }
}

/** The widget with [id] in this widget or anywhere inside it. */
fun HKIRoomWidget.findWidget(id: String): HKIRoomWidget? = when {
    this.id == id -> this
    this is HKISwipingStack -> widgets.firstNotNullOfOrNull { it.findWidget(id) }
    this is HKIEmptyStack -> widgets.firstNotNullOfOrNull { it.findWidget(id) }
    else -> null
}

/** This widget with [replacement] in place of the one with the same id, at any depth. */
fun HKIRoomWidget.replacingWidget(replacement: HKIRoomWidget): HKIRoomWidget = when {
    id == replacement.id -> replacement
    this is HKISwipingStack -> copy(widgets = widgets.map { it.replacingWidget(replacement) })
    this is HKIEmptyStack -> copy(widgets = widgets.map { it.replacingWidget(replacement) })
    else -> this
}

/** Every button configuration for [entityId] in this widget, including inside containers. */
fun HKIRoomWidget.buttonConfigsFor(entityId: String): List<HKIButtonConfig> = when (this) {
    is HKIButtonStack -> listOfNotNull(buttonConfigs[entityId].takeIf { entityId in entityIds })
    is HKISingleEntityWidget -> if (this.entityId == entityId) listOf(config) else emptyList()
    is HKISwipingStack -> widgets.flatMap { it.buttonConfigsFor(entityId) }
    is HKIEmptyStack -> widgets.flatMap { it.buttonConfigsFor(entityId) }
    else -> emptyList()
}

/** The same buttons set up on several surfaces, once each. */
fun mergedDialogButtons(perSurface: List<List<HKIActionButton>>): List<HKIActionButton> =
    perSurface.flatten().distinctBy { it.copy(id = "") }.distinctBy { it.id }
