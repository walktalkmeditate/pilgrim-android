// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Ported from `UnitTests/Emaki/EmakiOwnerMapTests.swift:4@6b112a5`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmakiOwnerMapTest {
    private fun walksFound(composition: EmakiComposition): Set<Int> =
        paintedOwners(composition).cells().filterIsInstance<EmakiOwner.Walk>().map { it.index }.toSet()

    @Test
    fun `released ridges lead to released walks`() {
        val composition = EmakiFixtures.composition("released-only")
        val found = paintedOwners(composition).cells().filterNotNull()
        assertTrue(found.isNotEmpty())
        assertTrue(found.all { it is EmakiOwner.Released && it.index in composition.month.released.indices })
    }

    @Test
    fun `the visitor leads to the walk it came for`() {
        val composition = EmakiFixtures.composition("visitor-crane")
        fun cells(month: EmakiMonth) = paintedOwners(composition.copy(month = month)).cells().count { it == EmakiOwner.Walk(1) }
        assertTrue(cells(composition.month.copy(visitorWalk = 1)) > cells(composition.month) + 10)
    }

    @Test
    fun `empty sky belongs to nobody`() {
        assertNull(paintedOwners(EmakiFixtures.composition("no-walks")).owner(0.5, 0.1))
    }

    @Test
    fun `outside the page is nobody`() {
        val owners = paintedOwners(EmakiFixtures.composition("lakes"))
        assertNull(owners.owner(-0.1, 0.5))
        assertNull(owners.owner(1.0, 1.0))
    }

    @Test
    fun `every walk can be found in every scene`() {
        for (scene in EmakiSceneKind.entries) {
            val composition = EmakiFixtures.composition(scene)
            assertEquals("$scene", composition.month.walks.map { it.index }.toSet(), walksFound(composition))
        }
    }

    /** Out and back along the same road is the most ordinary walk there is. */
    @Test
    fun `a walk that is not a loop still holds water`() {
        val composition = EmakiFixtures.composition("tree")
        val out = (0..90).map { listOf(it / 90.0 * 40, sin(it / 14.0) * 3) }
        val month = composition.month.withWalk(0) { it.copy(route = out + out.dropLast(1).asReversed()) }
        val lowest = paintedOwners(composition.copy(month = month)).cells().drop(128 * EmakiOwnerMap.COLUMNS)
        assertTrue(lowest.count { it == EmakiOwner.Walk(0) } > 80)
    }

    @Test
    fun `every walk of a busy moon can still be found`() {
        // Mountains hide one another, so High range has no place for everyone.
        for (scene in EmakiSceneKind.entries - EmakiSceneKind.RANGE) for (count in listOf(12, 30)) {
            val found = walksFound(EmakiFixtures.composition(scene).withWalkCount(count))
            assertEquals("$scene with $count walks", emptySet<Int>(), (0 until count).toSet() - found)
        }
    }

    @Test
    fun `a map survives being stored`() {
        val owners = paintedOwners(EmakiFixtures.composition("range"))
        assertEquals(owners.cells(), checkNotNull(EmakiOwnerMap.from(owners.bytes())).cells())
        assertNull(EmakiOwnerMap.from(ByteArray(7)))
    }
}
