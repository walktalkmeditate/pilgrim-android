// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.celestial

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AstronomicalEventsTest {

    private val ios = Json.parseToJsonElement(
        checkNotNull(javaClass.getResource("/light-reading/ios-events.json")).readText(),
    ).jsonObject

    private fun rows(table: String) = ios.getValue(table).jsonArray.map { row -> row.jsonArray.map { it.jsonPrimitive } }

    private fun at(text: String) = Instant.parse(text)

    @Test fun `the eclipses are those of iOS, one by one`() {
        assertEquals(
            rows("eclipses").map { (time, type, magnitude) -> Triple(time.content.toLong(), type.content, magnitude.double) },
            AstronomicalEvents.lunarEclipses.map { Triple(it.epochSeconds, it.type.name.lowercase(), it.magnitude) },
        )
    }

    @Test fun `the supermoons are those of iOS, one by one`() {
        assertEquals(
            rows("supermoons").map { (time, distance) -> time.long to distance.int },
            AstronomicalEvents.supermoons.map { it.epochSeconds to it.distanceKm },
        )
    }

    @Test fun `the showers are those of iOS, one by one`() {
        assertEquals(
            rows("showers").map { (name, month, day, zhr) -> listOf(name.content, month.int, day.int, zhr.int) },
            AstronomicalEvents.meteorShowers.map { listOf(it.name, it.peakMonth, it.peakDay, it.zhr) },
        )
    }

    @Test fun `an eclipse belongs to the walker's own day`() {
        val walk = at("2026-08-28T12:00:00Z")
        assertNotNull(AstronomicalEvents.eclipseOn(walk, ZoneOffset.UTC))
        assertNull("at 04:14 UTC it was still the 27th there", AstronomicalEvents.eclipseOn(walk, ZoneId.of("America/Los_Angeles")))
    }

    @Test fun `a supermoon reaches three days either way`() {
        assertNotNull(AstronomicalEvents.supermoonNear(at("2026-12-21T00:00:00Z"), ZoneOffset.UTC))
        assertNull(AstronomicalEvents.supermoonNear(at("2026-12-20T23:59:00Z"), ZoneOffset.UTC))
        assertNotNull(AstronomicalEvents.supermoonNear(at("2026-12-27T23:59:00Z"), ZoneOffset.UTC))
        assertNull(AstronomicalEvents.supermoonNear(at("2026-12-28T00:00:00Z"), ZoneOffset.UTC))
    }

    @Test fun `a shower comes back every year, a day either way`() {
        assertEquals("Perseids", AstronomicalEvents.meteorShowerOn(at("2041-08-13T12:00:00Z"), ZoneOffset.UTC)?.name)
        assertNull(AstronomicalEvents.meteorShowerOn(at("2041-08-14T12:00:00Z"), ZoneOffset.UTC))
    }
}
