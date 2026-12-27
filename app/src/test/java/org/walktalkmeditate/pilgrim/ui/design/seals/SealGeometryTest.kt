// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.design.seals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** [SealReferenceTest] holds the exact shapes; these hold for every walk. */
class SealGeometryTest {

    private val hashes = (0 until 500).map { sealHash(emptyList(), it.toDouble(), 3_600.0, 0.0, 0.0, 0L) }

    private fun seals(meditate: Double = 0.0, talk: Double = 0.0) = hashes.map { sealGeometry(it, meditate, talk) }

    @Test fun `a plain walk has three to five rings and four to eight lines`() {
        assertEquals(setOf(3, 4, 5), seals().map { it.rings.size }.toSet())
        assertEquals(setOf(4, 5, 6, 7, 8), seals().map { it.radialLines.size }.toSet())
        assertEquals(setOf(2, 3, 4), seals().map { it.arcs.size }.toSet())
        assertEquals(setOf(3, 4, 5, 6, 7), seals().map { it.dots.size }.toSet())
    }

    @Test fun `sitting adds rings, up to eight`() {
        val plain = seals()
        assertEquals(plain.map { it.rings.size }, seals(meditate = 0.2).map { it.rings.size })
        assertEquals(plain.map { it.rings.size + 2 }, seals(meditate = 0.4).map { it.rings.size })
        assertTrue(seals(meditate = 1.0).all { it.rings.size <= 8 && it.rings.last().radius >= 512 * 0.15f })
    }

    @Test fun `talking adds lines, up to twelve`() {
        val plain = seals()
        assertEquals(plain.map { it.radialLines.size }, seals(talk = 0.1).map { it.radialLines.size })
        assertEquals(plain.map { it.radialLines.size + 2 }, seals(talk = 0.25).map { it.radialLines.size })
        assertEquals(12, seals(talk = 1.0).maxOf { it.radialLines.size })
    }

    @Test fun `every mark stays inside the outer ring`() {
        seals(meditate = 1.0, talk = 1.0).forEach { seal ->
            val reach = seal.dots.map { Math.hypot(it.x - 256.0, it.y - 256.0) } +
                seal.radialLines.map { Math.hypot(it.x2 - 256.0, it.y2 - 256.0) } +
                seal.arcs.map { it.radius.toDouble() } + seal.rings.drop(1).map { it.radius.toDouble() }
            assertTrue(reach.max() <= SealGeometry.OUTER_RADIUS + 0.01)
        }
    }
}
