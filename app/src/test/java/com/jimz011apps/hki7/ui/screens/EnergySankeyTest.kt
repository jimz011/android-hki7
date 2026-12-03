package com.jimz011apps.hki7.ui.screens

import com.jimz011apps.hki7.data.orderedBy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnergySankeyTest {
    private fun SankeyFlows.flow(from: String, to: String) =
        links.firstOrNull { it.from == from && it.to == to }?.value ?: 0f

    @Test
    fun `solar feeds the home first, then the battery, then the grid`() {
        val flows = energySankeyFlows(solarW = 3000f, gridImportW = 0f, gridExportW = 1500f, batteryW = 500f, homeW = 1000f)
        assertEquals(1000f, flows.flow("solar", "home"))
        assertEquals(500f, flows.flow("solar", "battery_in"))
        assertEquals(1500f, flows.flow("solar", "grid_out"))
    }

    @Test
    fun `the grid covers what solar cannot and home splits over devices`() {
        val flows = energySankeyFlows(
            solarW = 200f, gridImportW = 800f, gridExportW = 0f, batteryW = 0f, homeW = 1000f,
            devices = listOf("sensor.oven" to 600f, "sensor.tv" to 100f)
        )
        assertEquals(200f, flows.flow("solar", "home"))
        assertEquals(800f, flows.flow("grid_in", "home"))
        assertEquals(600f, flows.flow("home", "device:sensor.oven"))
        assertEquals(300f, flows.flow("home", "other"))
        assertEquals(1000f, flows.nodes.first { it.id == "home" }.value)
    }

    @Test
    fun `nothing flowing gives an empty chart`() {
        assertTrue(energySankeyFlows(0f, 0f, 0f, 0f, 0f).isEmpty)
    }

    @Test
    fun `category order puts listed keys first and keeps the rest in place`() {
        assertEquals(listOf("c", "a", "b", "d"), listOf("a", "b", "c", "d").orderedBy(listOf("c", "x")) { it })
    }
}
