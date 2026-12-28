// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class WalkDistanceTest {

    private data class Event(override val timestamp: Long, override val type: WalkEventType) : WalkEventLike

    /** Each step of 0.001° at the equator is about 111 m. */
    private fun fix(at: Long, steps: Int) = LocationPoint(timestamp = at, latitude = 0.0, longitude = steps * 0.001)

    private val pause = listOf(Event(2_500L, WalkEventType.PAUSED), Event(8_000L, WalkEventType.RESUMED))

    @Test
    fun `with no pause every leg counts`() {
        val points = listOf(fix(1_000L, 0), fix(2_000L, 1), fix(9_000L, 5))
        assertEquals(5 * STEP, walkDistanceMeters(points, emptyList()), 1.0)
    }

    @Test
    fun `the ground between the last fix before a pause and the first after it is not walked`() {
        val points = listOf(fix(1_000L, 0), fix(2_000L, 1), fix(9_000L, 5), fix(10_000L, 6))
        assertEquals(2 * STEP, walkDistanceMeters(points, pause), 1.0)
    }

    /** iPhone keeps recording the route while paused, and leaves it out of the distance. */
    @Test
    fun `fixes recorded during a pause add nothing`() {
        val points = listOf(fix(1_000L, 0), fix(2_000L, 1), fix(4_000L, 2), fix(6_000L, 4), fix(9_000L, 5), fix(10_000L, 6))
        assertEquals(2 * STEP, walkDistanceMeters(points, pause), 1.0)
    }

    @Test
    fun `each of several pauses is left out`() {
        val events = pause + listOf(Event(10_500L, WalkEventType.PAUSED), Event(12_000L, WalkEventType.RESUMED))
        val points = listOf(fix(2_000L, 0), fix(9_000L, 3), fix(10_000L, 4), fix(13_000L, 9), fix(14_000L, 10))
        assertEquals(2 * STEP, walkDistanceMeters(points, events), 1.0)
    }

    private companion object {
        const val STEP = 111.2
    }
}
