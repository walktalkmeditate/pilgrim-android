// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `UnitTests/Ink/InkWayTests.swift` */
class InkWayTest {
    private val ways = listOf(InkToday.Room(1560.0, 2174.0, 154.0), InkToday.Room(1060.0, 1779.0, 53.0)).map { InkWay(it, last = 9000.0) }
    private val way = ways[0]

    private fun places(to: Double, by: Double) = generateSequence(0.0) { it + by }.takeWhile { it <= to }

    @Test
    fun `the walker never leaves the screen`() {
        for (way in ways) for (position in places(way.journal * 3, 7.0)) {
            val down = way.walker(position) - position
            assertTrue("$position", down - way.walkerHeight(position) > way.room.clock)
            assertTrue("$position", down <= way.room.stand + 0.001)
        }
    }

    /** Whoever looks at the walker must not see them jump, start or stop. */
    @Test
    fun `the walker never changes speed at once`() {
        for (way in ways) {
            val steps = places(way.journal * 2, 5.0).map { way.walker(it) }.zipWithNext { before, after -> after - before }.toList()
            assertTrue("never back the other way", steps.all { it >= 0 })
            steps.drop(1).zipWithNext { before, after -> assertEquals(before, after, 0.25) }
        }
    }

    @Test
    fun `the walker stops where the land ends`() = assertEquals(5000.0, way.copy(last = 5000.0).walker(8000.0), 0.0)

    /** The house lies far below the middle of the last screen. */
    @Test
    fun `at the end the walker goes on alone to the house`() {
        for (room in ways.map { it.room }) for (height in listOf(9000.0, 2500.0)) {
            val end = room.clock + height
            val way = InkWay(room, last = room.foot + room.clock + height - 480, end = end)
            assertEquals(way.last, way.walker(end), 0.5)
            val steps = generateSequence(way.journal) { it + 5 }.takeWhile { it <= end }.map(way::walker).zipWithNext { before, after -> after - before }.toList()
            assertTrue(steps.all { it >= 0 })
            assertTrue("and they are on the screen", way.last - end < room.foot)
            if (height > 5000) assertTrue("without running", steps.max() < 5 * 2.2)
        }
    }

    @Test
    fun `the choices are gone after a quarter of the way`() {
        assertEquals(1.0, way.strength(0.0), 0.0)
        assertEquals(0.0, way.strength(way.journal / 4), 0.0)
        assertEquals(0.0, way.strength(way.journal), 0.0)
    }

    @Test
    fun `letting go in between goes to the nearer place`() {
        val half = way.journal / 2
        assertEquals(0.0, way.rest(half - 10, half - 300), 0.0)
        assertEquals(way.journal, way.rest(half + 10, half - 300), 0.0)
        assertEquals("a throw goes on through the Journal", way.journal + 900, way.rest(way.journal + 900, half), 0.0)
    }

    @Test
    fun `a throw up through the Journal ends at its top`() {
        assertEquals(way.journal, way.rest(-500.0, way.journal + 2000), 0.0)
        assertEquals(way.journal + 700, way.rest(way.journal + 700, way.journal + 2000), 0.0)
    }

    @Test
    fun `from far down there is no ride`() {
        assertTrue(way.isRide(way.journal))
        assertFalse(way.isRide(way.journal * 4))
    }

    @Test
    fun `the land finds the place where the walker stands`() {
        val way = InkWay(InkToday.Room(stand = 1200.0, foot = 1700.0, clock = 120.0), last = 9000.0, end = 8000.0)
        for (y in listOf(2600.0, 4000.0, 6000.0)) assertEquals(y, way.walker(way.position(y)), 0.01)
        assertEquals("not up to Path", way.journal, way.position(0.0), 0.0)
        assertEquals("all the way down to the house, and no further", 8000.0, way.position(20_000.0), 0.0)
    }

}
