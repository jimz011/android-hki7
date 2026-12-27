package com.jimz011apps.hki7.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CopiedItemTest {
    private val config = HKIButtonConfig(
        name = "Heating",
        tapActionEx = HKIAction(type = "more_info"),
        customButtons = listOf(HKIActionButton(id = "b", entityId = "switch.fan"))
    )
    private val stack = HKIButtonStack(
        id = "s", entityIds = listOf("climate.a", "light.b"), buttonConfigs = mapOf("climate.a" to config),
        isSquare = false, buttonStyle = "tile"
    )
    private val button = HKICopiedItem.StackItem(stack, "climate.a")

    @Test
    fun `a button pasted in another stack keeps every setting`() {
        val (result, pasted) = button.pastedInto(HKIButtonStack(id = "t", entityIds = listOf("light.c")))
        assertEquals(HKIPasteResult.PASTED, result)
        pasted as HKIButtonStack
        assertEquals(listOf("light.c", "climate.a"), pasted.entityIds)
        assertEquals(config, pasted.buttonConfigs["climate.a"])
    }

    @Test
    fun `a button pasted on a view becomes a widget that looks the same`() {
        val widget = button.asWidget() as HKISingleEntityWidget
        assertEquals("climate.a", widget.entityId)
        assertEquals(config, widget.config)
        assertEquals("tile", widget.buttonStyle)
        assertFalse(widget.isSquare)
    }

    @Test
    fun `a stack never holds the same entity twice`() {
        assertEquals(HKIPasteResult.DUPLICATE to null, button.pastedInto(stack))
    }

    @Test
    fun `items only fit stacks of their own kind`() {
        assertTrue(button.fitsIn(HKIButtonStack(id = "t")))
        assertFalse(button.fitsIn(HKIButtonStack(id = "t", stackType = "camera")))
        assertFalse(button.fitsIn(HKIButtonStack(id = "t", stackType = "adaptive_lighting")))
        assertTrue(button.fitsIn(HKIEmptyStack(id = "e")))
        assertFalse(HKICopiedItem.Widget(stack).fitsIn(HKIButtonStack(id = "t")))
        assertFalse(HKICopiedItem.Widget(HKISwipingStack(id = "w")).fitsIn(HKIEmptyStack(id = "e")))
        assertFalse(HKICopiedItem.Badge(HKIBadge(id = "p", entityId = "light.b")).fitsIn(HKIEmptyStack(id = "e")))
    }

    @Test
    fun `copies get new ids at every depth but control the same entities`() {
        val action = newActionItemId()
        val inner = stack.copy(entityIds = listOf("climate.a", action), buttonConfigs = mapOf("climate.a" to config, action to HKIButtonConfig(name = "Go")))
        val copy = HKISwipingStack(id = "w", widgets = listOf(HKIEmptyStack(id = "e", widgets = listOf(inner)))).withNewIds() as HKISwipingStack
        val empty = copy.widgets.single() as HKIEmptyStack
        val buttons = empty.widgets.single() as HKIButtonStack
        assertTrue(listOf(copy.id, empty.id, buttons.id).none { it in listOf("w", "e", "s") })
        assertEquals("climate.a", buttons.entityIds[0])
        assertNotEquals(action, buttons.entityIds[1])
        assertEquals("Go", buttons.buttonConfigs[buttons.entityIds[1]]?.name)
    }

    @Test
    fun `an action button can be pasted next to its original`() {
        val action = newActionItemId()
        val own = HKIButtonStack(id = "s", entityIds = listOf(action), buttonConfigs = mapOf(action to HKIButtonConfig(name = "Go")))
        val pasted = HKICopiedItem.StackItem(own, action).pastedInto(own).second as HKIButtonStack
        assertEquals(2, pasted.entityIds.distinct().size)
        assertEquals(listOf("Go", "Go"), pasted.entityIds.map { pasted.buttonConfigs[it]?.name })
    }

    @Test
    fun `a widget keeps its visibility rule inside a stack`() {
        val single = HKISingleEntityWidget(id = "x", entityId = "light.b", visibilityConditionEntityId = "sun.sun", visibilityConditionState = "above_horizon")
        val pasted = HKICopiedItem.Widget(single).pastedInto(HKIButtonStack(id = "t")).second as HKIButtonStack
        assertEquals("sun.sun", pasted.buttonConfigs["light.b"]?.visibilityConditionEntityId)
        assertEquals("above_horizon", pasted.buttonConfigs["light.b"]?.visibilityConditionState)
    }

    @Test
    fun `weather cards survive the way out of a stack and back`() {
        val card = HKIButtonConfig(name = "Out", weatherStyle = "wind", weatherEntityId = "weather.home")
        val source = HKIButtonStack(id = "s", stackType = "weather", entityIds = listOf("weather_1"), buttonConfigs = mapOf("weather_1" to card))
        val widget = HKICopiedItem.StackItem(source, "weather_1").asWidget() as HKIWeatherWidget
        assertEquals("wind", widget.style)
        val back = HKICopiedItem.Widget(widget).pastedInto(source).second as HKIButtonStack
        assertEquals(card, back.buttonConfigs[back.entityIds.last()])
        assertEquals(2, back.entityIds.size)
    }

    @Test
    fun `stacks inside containers are found and replaced`() {
        val top = HKISwipingStack(id = "w", widgets = listOf(HKIEmptyStack(id = "e", widgets = listOf(stack))))
        assertEquals(stack, top.findWidget("s"))
        assertNull(top.findWidget("nope"))
        val replaced = top.replacingWidget(stack.copy(title = "New"))
        assertEquals("New", (replaced.findWidget("s") as HKIButtonStack).title)
    }

    @Test
    fun `thermostat buttons from several surfaces are merged once each`() {
        val fan = HKIActionButton(id = "1", entityId = "switch.fan")
        val scene = HKIActionButton(id = "2", entityId = "scene.a")
        assertEquals(listOf(fan, scene), mergedDialogButtons(listOf(listOf(fan), listOf(fan.copy(id = "3"), scene))))
        val nested = HKIEmptyStack(id = "e", widgets = listOf(stack))
        assertEquals(listOf(config), nested.buttonConfigsFor("climate.a"))
    }
}
