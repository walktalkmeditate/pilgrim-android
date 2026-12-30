// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes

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
}
