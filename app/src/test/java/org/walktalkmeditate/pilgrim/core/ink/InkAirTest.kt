// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes
import org.walktalkmeditate.pilgrim.domain.WalkMode

/** `UnitTests/Ink/InkAirTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkAirTest {
    private val height = 2174.0

    @Test
    fun `each season has its own and the times between have none`() {
        assertEquals(InkAir.SNOW, InkAir.of(5.0, false))
        assertEquals(InkAir.SNOW, InkAir.of(360.0, true))
        assertEquals(InkAir.PETALS, InkAir.of(100.0, false))
        assertEquals(InkAir.DRAGONFLIES, InkAir.of(200.0, false))
        assertEquals(InkAir.FIREFLIES, InkAir.of(200.0, true))
        assertEquals(InkAir.LEAVES, InkAir.of(300.0, false))
        assertNull(InkAir.of(66.0, false))
        assertNull(InkAir.of(257.0, true))
    }

    @Test
    fun `on Path the weather of the last walk goes before the season`() {
        fun today(day: Double, sun: Double, weather: InkToday.Weather? = null, paper: InkPaper = InkPaper.LIGHT) = InkToday(
            paper, WalkMode.Wander, InkToday.Room(1000.0, 2174.0, 0.0), day, sun, InkToday.Moon(0.0, true), null, emptyList(), 0.0, emptyList(), weather,
        )
        assertEquals(InkAir.DRAGONFLIES, today(200.0, 40.0).air)
        assertEquals(InkAir.FIREFLIES, today(200.0, -20.0).air)
        assertEquals("on dark paper it is night all day", InkAir.FIREFLIES, today(200.0, 40.0, paper = InkPaper.DARK).air)
        assertEquals(InkAir.RAIN, today(200.0, 40.0, InkToday.Weather.RAIN).air)
        assertEquals(InkAir.SNOW, today(66.0, 40.0, InkToday.Weather.SNOW).air)
        assertEquals("mist is painted and does not fall", InkAir.LEAVES, today(300.0, 40.0, InkToday.Weather.MIST).air)
        assertNull(today(66.0, 40.0).air)
    }

    /** The wallpaper draws many of them thirty times a second. */
    @Test
    fun `one mote can be asked again and again`() {
        val mote = InkAir.Mote()
        assertSame(mote, InkAir.SNOW.mote(3, 12.0, 0.0, height, mote))
        assertEquals(InkAir.SNOW.mote(3, 12.0, 0.0, height).y, mote.y, 0.0)
        val before = mote.y
        InkAir.SNOW.mote(3, 13.0, 0.0, height, mote)
        assertNotEquals(before, mote.y, 0.0)
    }

    /** After hours, too, and wherever on the land. */
    @Test
    fun `they are always near the screen`() {
        for (air in InkAir.entries) for (time in listOf(0.0, 3.7, 900.0, 40_000.0)) for (top in listOf(0.0, 1500.0, 180_000.0)) {
            for (index in 0 until air.count) {
                val mote = air.mote(index, time, top, height)
                assertTrue("$air", mote.y in top - 41..top + height + 41)
                assertTrue(mote.x in 0.0..1000.0)
                assertTrue(mote.alpha in 0.0..1.0)
            }
        }
    }

    /** The land and the air are one thing under a finger. */
    @Test
    fun `they lie still with the land while it is moved`() {
        for (air in InkAir.entries) for (index in 0 until air.count) {
            val before = air.mote(index, 12.0, 4000.0, height)
            // Whatever leaves at one end comes back at the other, where nobody sees it.
            if (before.alpha > 0.02) assertEquals(before.y, air.mote(index, 12.0, 4007.0, height).y, 0.001)
        }
    }

    @Test
    fun `nothing jumps`() {
        for (air in InkAir.entries) for (index in 0 until air.count) {
            (0..400).map { air.mote(index, it * 0.05, 0.0, height) }.zipWithNext { one, next ->
                // Rain falls by less than its own length, and is gone below and back above in one step.
                val isRain = air == InkAir.RAIN
                if (one.alpha > 0.05 && next.alpha > 0.05 && abs(one.x - next.x) < 500 && !(isRain && one.y > next.y)) {
                    assertEquals(one.x, next.x, if (isRain) 12.0 else 6.0)
                    assertEquals(one.y, next.y, if (isRain) 55.0 else 6.0)
                    assertEquals(one.alpha, next.alpha, if (isRain) 0.45 else 0.13)
                }
            }
        }
    }

    @Test
    fun `light only lies on the water`() {
        val walk = EmakiWalks.moon(334, 1) { copy(line = EmakiWalks.loop) }.single()
        val book = EmakiBook(listOf(walk), EmakiLedger(), EmakiWishes(), EmakiWalks.day(20.0, 334))
        val spots = InkGlint.spots(book.painted(walk, 0, 12.0) { null }, 300.0, 900.0, 240.0, 0.4)
        assertTrue(spots.size > 10)
        generateSequence(0.0) { it + 0.35 }.takeWhile { it < 60 }.forEach { time ->
            for (number in 0 until InkGlint.COUNT) {
                val glint = InkGlint.at(time, number, spots, 240.0, 12)
                assertTrue(glint.x in 200.0..400.0)
                assertTrue(glint.y in 855.0..945.0)
            }
        }
        assertEquals(0.0, InkGlint.at(3.0, 0, emptyList(), 240.0, 1).alpha, 0.0)
    }

    @Test
    fun `the walker sits down after a while and gets up at once`() {
        val rest = InkRest()
        fun pass(seconds: Double, isMoving: Boolean = false, isOnPath: Boolean = false) = repeat((seconds * 20).toInt()) { rest.pass(0.05, isMoving, isOnPath) }
        pass(3.5)
        assertEquals(0, rest.picture)
        pass(1.5)
        assertEquals(InkWalker.SEATS, rest.picture)
        pass(0.25, isMoving = true)
        assertEquals(0, rest.picture)
        pass(20.0, isOnPath = true)
        assertEquals("on Path they are about to set out", 0, rest.picture)
    }

    /** It says that they can be spoken to, and once is enough. */
    @Test
    fun `they look back once in a visit before they sit down`() {
        val rest = InkRest()
        var looked = 0
        fun pass(seconds: Double, isMoving: Boolean = false) {
            repeat((seconds * 20).toInt()) {
                val before = rest.isLookingBack
                rest.pass(0.05, isMoving, isOnPath = false)
                if (rest.isLookingBack && !before) {
                    looked++
                    assertEquals(0, rest.picture)
                }
            }
        }
        pass(1.0)
        assertEquals(0, looked)
        // A short rest between two scrolls is one, too.
        pass(1.2)
        pass(1.0, isMoving = true)
        pass(2.0)
        pass(1.0, isMoving = true)
        pass(9.0)
        assertEquals(1, looked)
        rest.visit()
        pass(1.0, isMoving = true)
        pass(9.0)
        assertEquals(2, looked)
    }

}
