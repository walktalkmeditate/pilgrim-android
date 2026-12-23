// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition

/** `UnitTests/Emaki/EmakiVisitorChoiceTests.swift:4@6b112a5` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EmakiVisitorChoiceTest {
    /** Twelve plain walks in one moon, then one in the next. */
    private fun visitor(history: Int = 12, change: EmakiWalk.() -> EmakiWalk): EmakiVisitor? {
        val earlier = EmakiWalks.moon(329, count = history) {
            copy(sitMinutes = 10.0, talkMinutes = 10.0, climb = 50.0, windSpeed = 6.0, temperature = 15.0)
        }
        return choose(earlier + EmakiWalks.walk(EmakiWalks.hour(12.0, day = 2, moon = 330), change = change), first = history)
    }

    private fun choose(walks: List<EmakiWalk>, first: Int): EmakiVisitor? {
        val skies = EmakiAlmanac.placed(walks)
        return EmakiVisitorChoice.visitors(walks, skies, EmakiAlmanac.sunHeights(skies), first).firstOrNull()?.visitor
    }

    private fun EmakiWalk.at(hour: Double, day: Int = 2, moon: Int = 330): EmakiWalk {
        val start = EmakiWalks.hour(hour, day, moon)
        return copy(start = start, end = start.plusSeconds(1800))
    }

    @Test
    fun `each visitor comes for its own walk`() {
        assertEquals(EmakiVisitor.OWL, visitor { at(23.0) })
        assertEquals(EmakiVisitor.OWL, visitor { at(1.0) })
        assertEquals(EmakiVisitor.HARE, visitor { at(5.0) })
        assertEquals(EmakiVisitor.CRANE, visitor { copy(sitMinutes = 40.0) })
        assertEquals(EmakiVisitor.GOOSE, visitor { copy(km = 12.0) })
        assertEquals(EmakiVisitor.GOAT, visitor { copy(climb = 400.0) })
        assertEquals(EmakiVisitor.CROW, visitor { copy(talkMinutes = 45.0) })
        assertEquals(EmakiVisitor.FROG, visitor { copy(condition = WeatherCondition.LIGHT_RAIN) })
        assertEquals(EmakiVisitor.FOX, visitor { copy(condition = WeatherCondition.SNOW) })
        assertEquals(EmakiVisitor.KITE, visitor { copy(windSpeed = 14.0) })
        assertEquals(EmakiVisitor.DRAGONFLY, visitor { copy(temperature = 36.0) })
        assertEquals(EmakiVisitor.DEER, visitor { copy(temperature = -8.0) })
        assertEquals(EmakiVisitor.TURTLE, visitor { copy(latitude = 48.0) })
    }

    @Test
    fun `an ordinary walk brings nobody`() {
        assertNull(visitor { copy(sitMinutes = 10.0) })
    }

    @Test
    fun `the first ten walks bring nobody`() {
        assertNull(visitor(history = 9) { copy(km = 12.0) })
        assertEquals(EmakiVisitor.GOOSE, visitor(history = 10) { copy(km = 12.0) })
    }

    @Test
    fun `a released walk brings nobody`() {
        assertNull(visitor { copy(km = 12.0, isReleased = true) })
    }

    /** Late walks that were archived have no place of their own, and were late all the same. */
    @Test
    fun `nights that were archived still count`() {
        val late = EmakiWalks.moon(329, count = 12) { index ->
            at(26.0, day = 1 + index, moon = 329).copy(isReleased = true, latitude = null, longitude = null)
        }
        val evening = EmakiWalks.walk(EmakiWalks.hour(23.0, day = 2, moon = 330))
        assertNull(choose(EmakiWalks.moon(328, count = 1) + late + evening, first = 13))
    }

    @Test
    fun `the most unusual wins`() {
        assertEquals(EmakiVisitor.CROW, visitor { copy(km = 4.0, talkMinutes = 60.0) })
    }
}
