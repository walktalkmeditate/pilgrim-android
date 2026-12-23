// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.design.seals

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SealHashTest {

    private val route = listOf(SealRoutePoint(42.88, -8.54), SealRoutePoint(42.89, -8.55))

    private fun hash(
        route: List<SealRoutePoint> = this.route,
        distance: Double = 5_000.0,
        active: Double = 3_600.0,
        meditate: Double = 600.0,
        talk: Double = 60.0,
        start: Long = 1_700_000_000_000L,
    ) = sealHash(route, distance, active, meditate, talk, start)

    @Test fun `every part of the walk reaches the hash`() {
        val hashes = listOf(
            hash(),
            hash(route = route.reversed()),
            hash(distance = 5_000.5),
            hash(active = 3_601.0),
            hash(meditate = 601.0),
            hash(talk = 61.0),
            hash(start = 1_700_000_001_000L),
        )
        assertEquals(hashes.size, hashes.toSet().size)
    }

    @Test fun `a hash is 64 hex digits, and its bytes read back unsigned`() {
        assertEquals(64, hash().length)
        assertNotEquals(hash(), hash(route = emptyList()))
        val bytes = sealHashBytes("00" + "7f" + "80" + "ff".repeat(29))
        assertArrayEquals(intArrayOf(0, 127, 128, 255), IntArray(4) { bytes.u(it) })
    }

    @Test fun `quick rounding agrees with exact rounding`() {
        val random = java.util.Random(7)
        repeat(20_000) {
            val degrees = (random.nextDouble() - 0.5) * 360
            val exact = java.math.BigDecimal(degrees).setScale(5, java.math.RoundingMode.HALF_EVEN).toPlainString()
            assertEquals(exact, sealDecimal(degrees, 5))
        }
    }
}
