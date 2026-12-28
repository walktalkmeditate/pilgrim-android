// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import java.time.Instant
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes
import org.walktalkmeditate.pilgrim.core.emaki.archived

/** `UnitTests/Ink/InkLandTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkLandTest {
    private val now: Instant = EmakiWalks.day(28.0, MOON)

    private fun book(walks: List<EmakiWalk>) = EmakiBook(walks, EmakiLedger(), EmakiWishes(), now)
    private fun land(walks: List<EmakiWalk>, stretch: Double = 1.0) = InkLand.of(book(walks), stretch)
    private fun walks(count: Int, moon: Int = MOON) =
        EmakiWalks.moon(moon, count) { index -> copy(line = if (index % 2 == 0) EmakiWalks.loop else EmakiWalks.line) }

    @Test
    fun `without walks there is no land`() {
        assertEquals(0.0, land(emptyList()).height, 0.0)
        assertEquals(0, land(emptyList()).pageCount)
    }

    @Test
    fun `a full moon gets more land and not smaller walks`() {
        val few = land(walks(14))
        val many = land(walks(28))
        assertEquals(28, many.places.size)
        assertTrue(many.height > few.height + 14 * 200)
        many.places.zipWithNext().forEach { (older, newer) -> assertTrue(newer.up - older.up >= 200) }
    }

    @Test
    fun `a short land still fills the screen`() {
        val land = land(walks(1))
        assertTrue(land.height >= 2400)
        assertTrue("the walk is near the top, where the Journal opens", land.places[0].up > land.height - 600)
    }

    @Test
    fun `there is land behind the clock and the bar`() {
        for (count in 1..12) land(walks(count)).let { assertTrue(it.pageCount * InkPage.HEIGHT >= it.height + 500) }
    }

    @Test
    fun `larger words get more land`() {
        val walks = walks(5)
        val usual = land(walks)
        val large = land(walks, stretch = 1.8)
        assertTrue(large.places[3].up - large.places[2].up > 400)
        assertEquals(usual.places.map { it.x }, large.places.map { it.x })
        val both = walks(2, MOON - 1) + walks(2)
        fun room(land: InkLand) = land.moons[0].top - land.places[1].up
        assertTrue(room(land(both, stretch = 1.8)) > room(land(both)) + 400)
    }

    @Test
    fun `a moon without walks still hangs and only the newest has no sky`() {
        val land = land(walks(2, MOON - 2) + walks(2))
        assertEquals(listOf(MOON - 2, MOON - 1, MOON), land.moons.map { it.index })
        assertEquals(listOf(true, true, false), land.moons.map { it.hasSky })
        assertTrue(land.moons[1].top - land.moons[1].foot > 500)
    }

    @Test
    fun `a new walk is added on top and nothing older moves`() {
        val before = walks(3, MOON - 1) + walks(3)
        val old = land(before)
        val now = land(before + EmakiWalks.walk(EmakiWalks.day(20.0, MOON)) { copy(line = EmakiWalks.loop) })
        assertEquals(old.places, now.places.take(6))
        assertTrue(now.height > old.height)
        assertEquals(old.page(0, InkPaper.LIGHT), now.page(0, InkPaper.LIGHT))
    }

    @Test
    fun `a released walk has no water`() {
        val walks = walks(4).toMutableList()
        walks[1] = walks[1].archived()
        val land = land(walks)
        assertEquals(listOf(true, false, true, true), land.places.map { it.hasWater })
        val waters = (0 until land.pageCount).flatMap { land.page(it, InkPaper.LIGHT).waters.map { water -> water.up } }.toSet()
        assertEquals(3, waters.size)
        assertFalse(land.places[1].up in waters)
    }

    @Test
    fun `the trail never breaks`() {
        val land = land(walks(4, MOON - 3) + walks(1, MOON - 1) + walks(5))
        for (up in 0 until land.height.toInt()) assertTrue("at $up", abs(land.trail(up + 1.0) - land.trail(up.toDouble())) < 4)
    }

    @Test
    fun `pages agree about everything where they meet`() {
        val land = land(walks(6, MOON - 2) + walks(3, MOON - 1) + walks(5))
        for (number in 1 until land.pageCount) {
            val edge = number * InkPage.HEIGHT
            val lower = land.page(number - 1, InkPaper.LIGHT)
            val upper = land.page(number, InkPaper.LIGHT)
            for (step in -10..10) {
                val up = edge + step * 10
                assertEquals(land.trail(up), lower.trail(up), 1e-9)
                assertEquals(land.trail(up), upper.trail(up), 1e-9)
            }
            for (place in land.places.filter { it.hasWater && abs(it.up - edge) < 100 }) {
                assertTrue(lower.waters.any { it.up == place.up } && upper.waters.any { it.up == place.up })
            }
        }
    }

    private companion object {
        const val MOON = 330
    }
}
