// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** `UnitTests/Emaki/EmakiPartTests.swift:4@6b112a5` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmakiPartTest {
    /** Walk 0 in the top left tenth and the first released walk below that. */
    private val owners = EmakiOwnerMap().apply {
        for (row in 0 until 15) for (column in 0 until 10) {
            claim(column, row, EmakiOwner.Walk(0))
            claim(column, row + 15, EmakiOwner.Released(0))
        }
    }

    @Test
    fun `mask covers the walk and little else`() {
        val mask = checkNotNull(EmakiPart.mask(EmakiOwner.Walk(0), owners))
        fun alpha(column: Int, row: Int) = Color.alpha(mask.getPixel(column, row))
        assertEquals(100 to 150, mask.width to mask.height)
        assertTrue(alpha(4, 7) > 250)
        assertEquals(0, alpha(20, 7))
        assertTrue("a soft edge", alpha(11, 7) in 1 until 250)
    }

    @Test
    fun `a walk that owns nothing has no mask`() = assertNull(EmakiPart.mask(EmakiOwner.Walk(1), owners))

    @Test
    fun `a fingertip finds the nearest walk`() {
        assertEquals(EmakiOwner.Walk(0), owners.ownerNear(0.05, 0.05))
        assertEquals("just beside it", EmakiOwner.Walk(0), owners.ownerNear(0.125, 0.05))
        assertEquals(EmakiOwner.Released(0), owners.ownerNear(0.05, 0.11))
        assertNull(owners.ownerNear(0.5, 0.5))
        assertEquals("off the edge of the page", EmakiOwner.Walk(0), owners.ownerNear(-0.01, 0.05))
        assertNull(owners.ownerNear(5.0, 5.0))
    }

    @Test
    fun `an owner map comes back from its bytes`() {
        val again = checkNotNull(EmakiOwnerMap.from(owners.bytes()))
        assertEquals(EmakiOwnerMap.BYTE_COUNT, owners.bytes().size)
        assertEquals(EmakiOwner.Walk(0), again.owner(3, 3))
        assertEquals(EmakiOwner.Released(0), again.owner(3, 20))
        assertNull(again.owner(50, 50))
        assertNull(EmakiOwnerMap.from(ByteArray(12)))
    }
}
