// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A finished painting keeps a seat for every walk it was made from. One that is archived leaves its own seat empty.
 *
 * Ported from `UnitTests/Emaki/EmakiSeatTests.swift:5@6b112a5`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmakiSeatTest {
    private class Finished(val before: EmakiComposition, val after: EmakiComposition)

    /** The scene as it was finished, and again without one of its walks. */
    private fun finished(scene: EmakiSceneKind): Finished {
        val made = EmakiFixtures.composition(scene)
        val count = made.month.walks.size
        val before = made.month.copy(seats = count, places = count).withWalks { it.copy(seat = it.index, place = it.index) }
        val gone = before.walks[GONE]
        val after = before.copy(
            walks = (before.walks - gone).mapIndexed { index, walk -> walk.copy(index = index) },
            released = before.released + EmakiMonth.Released(gone.km, gone.sunElevation),
        )
        return Finished(made.copy(month = before), made.copy(month = after))
    }

    @Test
    fun `an archived walk takes only its own lake or lantern`() {
        for (scene in listOf(EmakiSceneKind.LAKES, EmakiSceneKind.LANTERNS)) {
            val both = finished(scene)
            val before = paintedOwners(both.before).cells()
            val after = paintedOwners(both.after).cells()
            for (index in both.before.month.walks.indices - GONE) {
                val mine = before.indices.filter { before[it] == EmakiOwner.Walk(index) }
                assertTrue(mine.isNotEmpty())
                val still = EmakiOwner.Walk(if (index > GONE) index - 1 else index)
                assertTrue("$scene walk $index moved", mine.all { after[it] == still })
            }
        }
    }

    @Test
    fun `an archived walk leaves the rest of the page alone`() {
        for (scene in EmakiSceneKind.entries - EmakiSceneKind.TREE) {
            val both = finished(scene)
            val before = paintedPixels(both.before)
            val after = paintedPixels(both.after)
            val changed = before.indices.count { abs((before[it] shr 16 and 0xFF) - (after[it] shr 16 and 0xFF)) > 12 }
            assertTrue("$scene changed $changed of ${before.size}", changed < before.size * 0.1)
        }
    }

    @Test
    fun `a photo that goes takes only its own flowers`() {
        val composition = EmakiFixtures.composition("meadow")
        val gone = composition.month.walks.first { it.photos.isNotEmpty() }.index
        val fewer = composition.copy(month = composition.month.withWalk(gone) { it.copy(photos = emptyList()) })
        val before = paintedOwners(composition).cells()
        val after = paintedOwners(fewer).cells()
        val others = before.indices.count { before[it] != after[it] && before[it] != EmakiOwner.Walk(gone) }
        assertTrue("$others of ${before.size} cells", others < 60)
    }

    private companion object {
        const val GONE = 3
    }
}
