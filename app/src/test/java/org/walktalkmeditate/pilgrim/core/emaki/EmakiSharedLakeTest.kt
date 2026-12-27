// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Walks from one door share one lake. Ported from `UnitTests/Emaki/EmakiRealRouteTests.swift:46-84@6b112a5`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmakiSharedLakeTest {
    private val composition = EmakiFixtures.composition("lakes")
    private val together = composition.month.withWalks { it.copy(place = 1) }

    private fun pixels(month: EmakiMonth) = paintedPixels(composition.copy(month = month))

    @Test
    fun `walks in one place share a lake`() {
        val walk = composition.month.walks[0]
        val shared = composition.month.copy(walks = List(3) { walk.copy(index = it, place = 5) })
        assertArrayEquals(pixels(composition.month.copy(walks = listOf(walk))), pixels(shared))
        val owners = paintedOwners(composition.copy(month = shared)).cells().filterIsInstance<EmakiOwner.Walk>()
        assertEquals(setOf(0, 1, 2), owners.map { it.index }.toSet())
    }

    /** Someone who always sets out from the same door has one lake for everything they earn. */
    @Test
    fun `one lake shows everything its walks earned`() {
        val earn = listOf<(EmakiMonth) -> EmakiMonth>(
            { month -> month.withWalk(0) { it.copy(mark = EmakiMark.TRANSFORMATIVE) } },
            { month -> month.withWalk(1) { it.copy(seekArrivals = 1) } },
            { month -> month.withWalk(2) { it.copy(honorArrival = true) } },
            { month -> month.withWalk(3) { it.copy(mark = EmakiMark.PEACEFUL) } },
        )
        for (visits in listOf(0, 20)) {
            var month = together.copy(visits = visits, returningWalk = together.walks.size - 1)
            val pictures = mutableListOf(pixels(month))
            for (add in earn) {
                month = add(month)
                val picture = pixels(month)
                assertFalse("$visits visits, picture ${pictures.size}", pictures.any { it.contentEquals(picture) })
                pictures += picture
            }
        }
    }
}
