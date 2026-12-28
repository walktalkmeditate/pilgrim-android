// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.design.seals

import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.walktalkmeditate.pilgrim.data.entity.SealNumbers
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.entity.WalkEvent
import org.walktalkmeditate.pilgrim.domain.WalkEventType
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.domain.LocationPoint

class SealSpecTest {

    private val start = Instant.parse("2026-12-12T09:15:30Z").toEpochMilli()
    private val walk = Walk(
        id = 3, uuid = "walk", startTimestamp = start, endTimestamp = start + 1_000_000L,
        distanceMeters = 9_012.375, weatherCondition = "snow",
    )
    private val route = listOf(
        LocationPoint(timestamp = start, latitude = -33.0, longitude = 151.0),
        LocationPoint(timestamp = start + 1_000, latitude = -33.01, longitude = 151.0),
    )

    private fun event(second: Int, type: WalkEventType) =
        WalkEvent(walkId = 3, timestamp = start + second * 1_000L, eventType = type)

    private fun spec(
        walk: Walk = this.walk,
        altitudes: List<Double> = emptyList(),
        events: List<WalkEvent> = emptyList(),
        talkMillis: Long = 0,
        units: UnitSystem = UnitSystem.Metric,
    ) = sealSpec(walk, route, altitudes, events, talkMillis, honoredWay = null, units = units, zone = ZoneOffset.UTC)

    @Test fun `the distance has one decimal, in the walker's unit`() {
        assertEquals("9.0" to "KM", spec().run { displayDistance to unitLabel })
        assertEquals("5.6" to "MILES", spec(units = UnitSystem.Imperial).run { displayDistance to unitLabel })
        assertEquals("the unit is no part of the shape", spec().hash, spec(units = UnitSystem.Imperial).hash)
    }

    @Test fun `sitting and talking are shares of the time not paused`() {
        val seal = spec(
            events = listOf(
                event(100, WalkEventType.PAUSED), event(300, WalkEventType.RESUMED),
                event(400, WalkEventType.MEDITATION_START), event(600, WalkEventType.MEDITATION_END),
            ),
            talkMillis = 400_000,
        )
        assertEquals(0.25, seal.meditateRatio, 1e-9)
        assertEquals(0.5, seal.talkRatio, 1e-9)
        assertEquals(
            sealHash(route.map { SealRoutePoint(it.latitude, it.longitude) }, 9_012.375, 800.0, 200.0, 400.0, start),
            seal.hash,
        )
    }

    @Test fun `talk never outlasts the walk, and an instant walk has no shares`() {
        assertEquals(1.0, spec(talkMillis = 9_000_000).talkRatio, 0.0)
        val instant = spec(walk = walk.copy(endTimestamp = start), talkMillis = 5_000)
        assertEquals(0.0, instant.talkRatio, 0.0)
        assertEquals(0.0, instant.meditateRatio, 0.0)
    }

    @Test fun `the walk's own hills, sky and season are on the seal`() {
        val seal = spec(altitudes = List(20) { it.toDouble() })
        assertNotNull(seal.elevation?.line)
        assertEquals("snow", seal.weather)
        assertEquals(SealWriting("PILGRIM · SUMMER 2026", "MORNING WALK"), seal.writing)
        assertTrue(seal.southernHemisphere)
        assertNotNull(seal.watermark)
    }

    @Test fun `a walk not yet measured has the seal it keeps once it is`() {
        val measured = org.walktalkmeditate.pilgrim.domain.walkDistanceMeters(route, emptyList())
        assertEquals(spec(walk = walk.copy(distanceMeters = measured)).hash, spec(walk = walk.copy(distanceMeters = null)).hash)
    }

    @Test fun `an imported walk's seal is drawn from the numbers it came with, not from its rows`() {
        val numbers = SealNumbers(distance = 12_345.678901234, active = 900.1234567, meditate = 300.7654321, talk = 450.5)
        val seal = spec(
            walk = walk.copy(sealNumbers = numbers),
            events = listOf(event(400, WalkEventType.MEDITATION_START), event(410, WalkEventType.MEDITATION_END)),
            talkMillis = 1_000,
        )
        assertEquals(
            sealHash(
                route.map { SealRoutePoint(it.latitude, it.longitude) },
                12_345.678901234, 900.1234567, 300.7654321, 450.5, start,
            ),
            seal.hash,
        )
        assertEquals("12.3", seal.displayDistance)
        assertEquals(300.7654321 / 900.1234567, seal.meditateRatio, 0.0)
        assertEquals(450.5 / 900.1234567, seal.talkRatio, 0.0)
    }
}
