// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.walktalkmeditate.pilgrim.core.celestial.SeasonalMarker
import org.walktalkmeditate.pilgrim.core.threads.LunationCalendar
import org.walktalkmeditate.pilgrim.data.practice.ZodiacSystem

/** `UnitTests/Emaki/EmakiAlmanacTests.swift:4@6b112a5` */
class EmakiAlmanacTest {
    private fun walk(date: String) = EmakiWalks.walk(Instant.parse(date))

    private fun lunation(date: String) = LunationCalendar.lunationContaining(Instant.parse(date))

    private fun EmakiWalk.placeless() = copy(latitude = null, longitude = null, isReleased = true)

    @Test
    fun `the sun is high at noon and low at midnight`() {
        val heights = EmakiAlmanac.sunHeights(listOf(12.0, 0.0).map { EmakiWalks.walk(EmakiWalks.hour(it, day = 3, moon = 330)) })
        assertTrue(heights[0] > 20)
        assertTrue(heights[1] < EmakiAlmanac.NIGHT)
    }

    @Test
    fun `a walk without a location borrows the nearest in time`() {
        val near = EmakiWalks.walk(EmakiWalks.hour(12.0, day = 3, moon = 330), longitude = 135.0)
        val far = EmakiWalks.walk(EmakiWalks.hour(12.0, day = 20, moon = 330))
        val released = EmakiWalks.walk(near.start.plus(Duration.ofDays(1))) { placeless() }
        val heights = EmakiAlmanac.sunHeights(listOf(near, released, far))
        assertEquals(heights[0], heights[1], 2.0)
    }

    /** Walking in another country next month must not move the sun in a finished moon. */
    @Test
    fun `a walk without a location never borrows from a later moon`() {
        val near = EmakiWalks.walk(EmakiWalks.hour(12.0, day = 3, moon = 330))
        val released = EmakiWalks.walk(EmakiWalks.hour(12.0, day = 28, moon = 330)) { placeless() }
        val abroad = EmakiWalks.walk(EmakiWalks.hour(12.0, day = 1, moon = 331, longitude = 120.0), longitude = 120.0)
        assertEquals(
            EmakiAlmanac.sunHeights(listOf(near, released))[1],
            EmakiAlmanac.sunHeights(listOf(near, released, abroad))[1],
            0.0,
        )
    }

    @Test
    fun `first walks that are all released borrow from the first walk with a location`() {
        val released = EmakiWalks.walk(EmakiWalks.hour(12.0, day = 3, moon = 330, longitude = 135.0)) { placeless() }
        val first = EmakiWalks.walk(EmakiWalks.hour(12.0, day = 3, moon = 333), longitude = 135.0)
        val abroad = EmakiWalks.walk(EmakiWalks.hour(12.0, day = 3, moon = 335))
        assertTrue(EmakiAlmanac.sunHeights(listOf(released, first, abroad))[0] > 20)
    }

    @Test
    fun `a solstice is named for the season where the walk was`() {
        val june = Instant.parse("2026-06-21T12:00:00Z")
        assertEquals(SeasonalMarker.SummerSolstice, EmakiAlmanac.turning(june, isSouthern = false))
        assertEquals(SeasonalMarker.WinterSolstice, EmakiAlmanac.turning(june, isSouthern = true))
    }

    /** Beltane and the like are not turnings. */
    @Test
    fun `cross-quarter days have no turning`() {
        assertNull(EmakiAlmanac.turning(Instant.parse("2026-05-05T12:00:00Z"), isSouthern = false))
    }

    @Test
    fun `an eclipse counts only when the moon is covered`() {
        assertTrue(EmakiAlmanac.isEclipsed(walk("2026-03-03T09:00:00Z")))
        assertFalse(EmakiAlmanac.isEclipsed(walk("2026-03-05T09:00:00Z")))
        assertFalse("penumbral", EmakiAlmanac.isEclipsed(walk("2027-02-20T20:00:00Z")))
    }

    /** Full moons on May 1 and May 31, 2026. */
    @Test
    fun `a blue moon is the second in one month`() {
        val may = lunation("2026-05-31T09:00:00Z")
        assertTrue(EmakiAlmanac.isBlueMoon(may, longitude = 0.0))
        assertFalse(EmakiAlmanac.isBlueMoon(LunationCalendar.lunation(may.index - 1), longitude = 0.0))
        assertFalse(EmakiAlmanac.isBlueMoon(LunationCalendar.lunation(may.index + 1), longitude = 0.0))
    }

    @Test
    fun `meteors fall only at night`() {
        val walk = walk("2026-08-12T23:00:00Z")
        assertTrue(EmakiAlmanac.hasMeteors(walk, sun = -20.0))
        assertFalse(EmakiAlmanac.hasMeteors(walk, sun = 20.0))
    }

    @Test
    fun `the southern season is half a year away`() {
        val moon = LunationCalendar.lunation(330)
        val apart = EmakiAlmanac.dayOfYear(moon, isSouthern = false) - EmakiAlmanac.dayOfYear(moon, isSouthern = true)
        assertEquals(182.0, abs(apart), 2.0)
    }

    /** Two half years are not quite a year, and every day must stay on the calendar. */
    @Test
    fun `the day of the year stays in the year`() {
        for (index in 320 until 345) for (isSouthern in listOf(false, true)) {
            assertTrue(EmakiAlmanac.dayOfYear(LunationCalendar.lunation(index), isSouthern) in 1.0..366.0)
        }
    }

    /** The full moon stands opposite the sun: in Cancer or Leo while the sun is in Capricorn. */
    @Test
    fun `the sign is where the full moon stands`() {
        val sign = EmakiAlmanac.sign(lunation("2027-01-15T00:00:00Z"), ZodiacSystem.Tropical)
        assertTrue("$sign", sign == EmakiSign.CANCER || sign == EmakiSign.LEO)
    }
}
