// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.celestial

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.walktalkmeditate.pilgrim.domain.LocationPoint

class LightReadingTest {

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    private fun JsonObject.reading(): LightReading {
        val start = getValue("start").jsonPrimitive.long
        return LightReading.of(
            walkUuid = text("uuid"),
            startedAt = Instant.ofEpochMilli(start),
            location = this["at"]?.jsonArray?.map { it.jsonPrimitive.double }
                ?.let { (latitude, longitude) -> LocationPoint(start, latitude, longitude) },
            zone = ZoneId.of(text("zone")),
        )
    }

    /**
     * 700 made-up walks in seven time zones, read by iOS's own code
     * (`LightReadingGenerator.swift@6b112a5`). Places are anywhere on
     * the globe and every tier is among them.
     */
    private val iosReadings = Json.parseToJsonElement(
        checkNotNull(javaClass.getResource("/light-reading/ios-readings.json")).readText(),
    ).jsonArray.map { it.jsonObject }

    @Test fun `every walk has the sentence and the symbol iOS gives it`() {
        val different = iosReadings.mapNotNull { row ->
            val ios = listOf(row.text("tier"), row.text("sentence"), row.text("symbol"))
            val here = row.reading().let { listOf(it.tier.name.replaceFirstChar(Char::lowercase), it.sentence, it.symbol.iosName) }
            if (ios == here) null else "${row.text("uuid")}: iOS $ios, here $here"
        }
        assertEquals("", different.joinToString("\n"))
    }

    @Test fun `the reference has every tier`() {
        assertEquals(
            LightReading.Tier.entries.map { it.name.lowercase() }.toSet(),
            iosReadings.map { it.text("tier").lowercase() }.toSet(),
        )
    }

    @Test fun `no placeholder is left in any sentence`() {
        assertFalse(iosReadings.any { '{' in it.reading().sentence })
    }

    @Test fun `a walk whose uuid is not one still has a reading, always the same`() {
        fun read() = LightReading.of("not-a-uuid", Instant.parse("2026-04-15T14:00:00Z"), location = null, zone = ZoneOffset.UTC)
        assertEquals(LightReading.Tier.MoonPhase, read().tier)
        assertEquals(read(), read())
    }
}
