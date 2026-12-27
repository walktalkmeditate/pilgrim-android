// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `UnitTests/Emaki/EmakiLineTests.swift:4@6b112a5`, and the shapes of real walks from `EmakiRealRouteTests.swift:16-45`. */
class EmakiLineTest {
    private fun line(fixes: List<EmakiFix>) = checkNotNull(EmakiLine.of(fixes))

    @Test
    fun `short walks have no line`() {
        assertNull(EmakiLine.of(emptyList()))
        assertNull(EmakiLine.of(EmakiWalks.fixes(EmakiWalks.straight(90.0))))
        assertNull(EmakiLine.of(EmakiWalks.fixes(EmakiWalks.straight()).take(19)))
    }

    @Test
    fun `a route has 161 points and a long side of one`() {
        val route = EmakiWalks.line.route
        assertEquals(161, route.size)
        assertEquals(1.0, abs(route[160][0] - route[0][0]), 1e-6)
    }

    /** The same walk to the east and to the northwest must look the same. */
    @Test
    fun `a route loses its direction`() {
        val northwest = line(EmakiWalks.fixes(EmakiWalks.straight(heading = 135.0))).route
        assertEquals(abs(EmakiWalks.line.route[0][0]), abs(northwest[0][0]), 1e-3)
        assertEquals(0.0, northwest.maxOf { abs(it[1]) }, 1e-3)
    }

    @Test
    fun `the date line is crossed and not circled`() {
        val fixes = EmakiWalks.fixes(EmakiWalks.circle(), longitude = 180.0)
            .map { if (it.longitude > 180) it.copy(longitude = it.longitude - 360) else it }
        val line = line(fixes)
        assertTrue("still round", line.route.maxOf { it[1] } - line.route.minOf { it[1] } > 0.9)
        assertEquals(1.0, line.trail.shared(line.trail), 0.0)
    }

    @Test
    fun `a pause lingers where it happened`() {
        val fixes = EmakiWalks.fixes(EmakiWalks.straight())
            .mapIndexed { index, fix -> if (index > 30) fix.copy(time = fix.time.plusSeconds(600)) else fix }
        val dwell = line(fixes).dwell
        assertEquals(4.0, dwell[80], 0.0)
        assertEquals(1.0, dwell[20], 0.3)
    }

    /** A weak signal leaves fewer fixes than the line has steps. */
    @Test
    fun `few fixes linger nowhere on a steady walk`() {
        val sparse = EmakiWalks.fixes(EmakiWalks.straight()).filterIndexed { index, _ -> index % 2 == 0 }
        for (value in line(sparse).dwell) assertEquals(1.0, value, 0.1)
    }

    @Test
    fun `a profile follows the hill and is null on the flat`() {
        val flat = EmakiWalks.fixes(EmakiWalks.straight())
        assertNull(line(flat).profile)
        val profile = checkNotNull(line(flat.mapIndexed { index, fix -> fix.copy(altitude = 100.0 - abs(index - 30)) }).profile)
        assertEquals(65, profile.size)
        assertEquals(1.0, profile.max(), 0.0)
        assertTrue(profile[32] > 0.9)
    }

    @Test
    fun `places that cannot be real are left out`() {
        val fixes = EmakiWalks.fixes(EmakiWalks.straight()).toMutableList()
        fixes[10] = fixes[10].copy(latitude = Double.NaN)
        fixes[11] = fixes[11].copy(longitude = 999.0)
        assertTrue(line(fixes).route.flatten().all(Double::isFinite))
    }

    @Test
    fun `a loop that nearly closes is a loop`() {
        assertTrue(EmakiMonth.Walk.isLoop(line(EmakiWalks.fixes(EmakiWalks.circle().take(108))).route))
        assertFalse(EmakiMonth.Walk.isLoop(line(EmakiWalks.fixes(EmakiWalks.straight(back = true))).route))
    }

    private fun stream(meters: List<EmakiWalks.Step>, pausedAt: Int? = null): List<EmakiRiverPoint> {
        val month = EmakiFixtures.composition("river").month.withWalk(0) { walk ->
            walk.copy(route = line(EmakiWalks.fixes(meters)).route, dwell = List(161) { if (it == pausedAt) 2.0 else 1.0 })
        }
        return riverPoints(month.walks[0], far = 500.0, near = 1500.0, EmakiRiverShape())
    }

    /** Between two ends in the same place there is no line to follow, and the stream would be dead straight. */
    @Test
    fun `the stream of a walk home keeps its bends`() {
        val bowed = (0..120).map { step ->
            val along = (if (step <= 60) step else 120 - step).toDouble()
            val side = sin(along / 60 * Math.PI) * 200
            EmakiWalks.Step(along * 16, if (step <= 60) side else -side)
        }
        for (meters in listOf(bowed, EmakiWalks.circle())) {
            val across = stream(meters).map { it.x }
            assertTrue(across.max() - across.min() > 100)
        }
    }

    /** Halfway through a walk out and back is the far end of its stream. */
    @Test
    fun `a pause at the turn widens the end of the stream`() {
        val meters = EmakiWalks.straight(back = true)
        val isWider = stream(meters, pausedAt = 80).zip(stream(meters)) { paused, plain -> paused.halfWidth > plain.halfWidth + 1 }
        assertTrue(isWider.indexOf(true) > 150)
    }
}
