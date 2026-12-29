// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint

/** `UnitTests/Ink/InkSpreadTests.swift` */
class InkSpreadTest {
    private val page = InkSpread.from(170.0, 260.0, height = 430)
    private val lake = InkSpread.along(List(160) { EmakiPoint(100 + 60 * cos(it / 25.5), 200 + 30 * sin(it / 25.5)) }, height = 300, seed = 7)

    private fun InkSpread.covered(time: Double) = IntArray(width * height).also { covered(time, it) }.map { it ushr 24 }
    private fun InkSpread.rim(time: Double) = IntArray(width * height).also { rim(time, it) }.map { it ushr 24 }

    @Test
    fun `it begins at the finger and reaches every spot`() {
        assertTrue(page.arrivals[260 * 200 + 170] < 0.01)
        for (spread in listOf(page, lake)) {
            assertEquals("nothing yet", setOf(0), spread.covered(0.0).toSet())
            assertEquals("nothing is left out", setOf(255), spread.covered(1.0).toSet())
        }
    }

    @Test
    fun `it never goes back`() {
        for (spread in listOf(page, lake)) {
            (0..20).map { spread.covered(it / 20.0) }.zipWithNext { before, now -> assertTrue(before.indices.all { before[it] <= now[it] }) }
        }
    }

    /** Along the lake first, in the direction it was walked. */
    @Test
    fun `it goes the way that was walked`() {
        val spread = InkSpread.along(List(100) { EmakiPoint(20 + it * 1.6, 150.0) }, height = 300)
        fun arrival(x: Int, y: Int = 150) = spread.arrivals[y * 200 + x]
        assertTrue(arrival(30) < arrival(90))
        assertTrue(arrival(90) < arrival(170))
        assertTrue("the paper far from the way comes after it", arrival(170) < arrival(170, 2))
    }

    @Test
    fun `the rim is only where the ink just arrived`() {
        for (spread in listOf(page, lake)) {
            val rim = spread.rim(0.5)
            assertTrue(rim.any { it > 60 })
            for (place in rim.indices) if (spread.arrivals[place] > 0.5 || spread.arrivals[place] < 0.33) assertEquals(0, rim[place])
        }
        assertEquals(setOf(0), page.rim(0.0).toSet())
    }

    @Test
    fun `the same walk spreads the same way`() = assertArrayEquals(page.arrivals, InkSpread.from(170.0, 260.0, height = 430).arrivals, 0f)
}
