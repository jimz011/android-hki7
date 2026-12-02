package com.jimz011apps.hki7.ui.screens

import com.jimz011apps.hki7.data.HAActionDefinition
import com.jimz011apps.hki7.data.HAActionFieldDefinition
import com.jimz011apps.hki7.data.HAEntity
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ParcelCurrentContractTest {
    private fun summary(vararg parcels: JsonObject, role: String = "incoming_parcels") = HAEntity(
        entity_id = "sensor.renamed_$role", state = parcels.size.toString(),
        attributes = buildJsonObject { put("parcels", JsonArray(parcels.toList())) }
    )

    @Test
    fun `catalog includes every current published carrier and manual tracking action`() {
        val stream = requireNotNull(javaClass.getResourceAsStream("/parcels/carrier-contract-2026-12-02.json"))
        val carriers = stream.bufferedReader().use { Json.parseToJsonElement(it.readText()) }
            .jsonObject.getValue("carriers").jsonArray
        assertEquals(95, carriers.size)
        for (item in carriers) {
            val carrier = item.jsonObject
            val domain = carrier.getValue("domain").jsonPrimitive.content
            assertTrue(domain, domain in PARCEL_CARRIERS)
            if (carrier.getValue("services").jsonArray.any { it.jsonPrimitive.content == "track_parcel" }) {
                assertTrue(domain, domain in TRACK_PARCEL_DOMAINS)
            }
        }
    }

    @Test
    fun `equal tracking numbers on different aggregator carriers remain separate`() {
        val first = buildJsonObject { put("barcode", "SAME"); put("carrier", "DPD"); put("sender", "Shop A") }
        val second = buildJsonObject { put("barcode", "SAME"); put("carrier", "GLS"); put("sender", "Shop B") }
        assertEquals(2, collectCarrierParcels(listOf(summary(first, second)), domain = "parcel_aggregator").size)
    }

    @Test
    fun `empty duplicate fields cannot erase contents from a shop source`() {
        val first = buildJsonObject { put("barcode", "ONE"); put("contents", "Shoes") }
        val richer = buildJsonObject {
            put("barcode", "ONE"); put("contents", JsonNull); put("status", "in_transit")
            put("raw_status", "In transit"); put("planned_from", "2026-12-03T10:00:00Z")
        }
        val result = collectCarrierParcels(listOf(summary(first, richer))).single()
        assertEquals("Shoes", result["contents"]?.jsonPrimitive?.content)
        assertEquals("Shoes", result.parcelTitle())
    }

    @Test
    fun `current PostNL canonical sender is not replaced by a raw contact name`() {
        val parcel = buildJsonObject {
            put("barcode", "ONE"); put("sender", "Canonical shop"); put("contents", JsonNull)
            putJsonObject("raw") { put("name", "Old household contact") }
        }
        assertEquals("Canonical shop", collectCarrierParcels(listOf(summary(parcel)), domain = "postnl")
            .single()["sender"]?.jsonPrimitive?.content)
    }

    @Test
    fun `explicit non-delivery wins over misleading raw status text`() {
        val entity = summary(buildJsonObject {
            put("barcode", "ONE"); put("delivered", false); put("status", "problem")
            put("raw_status", "Not delivered - try again tomorrow")
        })
        val carrier = ParcelCarrier("dpd", "DPD", "device", listOf(entity), 1, 0, null, "", "")
        assertEquals(0, carrier.deliveredCount)
        assertEquals(1, carrier.incomingCount)
    }

    @Test
    fun `contents edits follow the live action identifier field`() {
        val parcel = buildJsonObject { put("barcode", "ONE") }
        for (identifier in listOf("barcode", "tracking_code")) {
            val action = HAActionDefinition("carrier.update_contents", "Contents", fields = listOf(
                HAActionFieldDefinition(identifier, identifier, required = true),
                HAActionFieldDefinition("contents", "Contents")
            ))
            val payload = parcelContentsPayload(parcel, action, "  Shoes  ")
            assertEquals("ONE", payload[identifier]?.jsonPrimitive?.content)
            assertEquals("Shoes", payload["contents"]?.jsonPrimitive?.content)
            assertEquals("", parcelContentsPayload(parcel, action, " ")["contents"]?.jsonPrimitive?.content)
        }
    }

    @Test
    fun `aggregator DHL labels route to the correct country integration`() {
        assertEquals("dhl_nl", parcelSourceDomain("DHL"))
        assertEquals("dhl", parcelSourceDomain("DHL (DE)"))
        assertEquals("express_one", parcelSourceDomain("Express One"))
    }
}
