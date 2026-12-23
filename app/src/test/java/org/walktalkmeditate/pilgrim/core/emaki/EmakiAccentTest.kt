// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** `UnitTests/Emaki/EmakiAccentTests.swift:4@6b112a5` */
class EmakiAccentTest {
    private fun month(name: String) = EmakiFixtures.composition(name).month

    private val full = month("lakes").copy(visitor = EmakiVisitor.OWL, meteors = true)
        .withWalk(0) { it.copy(mark = EmakiMark.TRANSFORMATIVE) }
        .withWalk(1) { it.copy(mark = EmakiMark.EXTRAORDINARY) }
        .withWalk(2) { it.copy(seekArrivals = 1, honorArrival = true) }
        .withWalk(3) { it.copy(talkMinutes = 50.0) }

    @Test
    fun `the rarest three stay`() {
        val due = EmakiAccent.due(full, EmakiSceneKind.LAKES)
        assertEquals(EmakiAccent.entries.toSet(), due)
        val seen = mapOf(
            EmakiAccent.VISITOR to 5, EmakiAccent.GOLD to 1, EmakiAccent.RED_TREE to 4, EmakiAccent.BLOSSOM to 6,
            EmakiAccent.GATE to 0, EmakiAccent.FLOCK to 9, EmakiAccent.METEORS to 2,
        )
        assertEquals(setOf(EmakiAccent.GATE, EmakiAccent.GOLD, EmakiAccent.METEORS), EmakiAccent.kept(due, seen))
    }

    @Test
    fun `accents left out are gone from the month`() {
        val month = full.without(setOf(EmakiAccent.VISITOR, EmakiAccent.RED_TREE, EmakiAccent.BLOSSOM, EmakiAccent.FLOCK))
        assertEquals(
            setOf(EmakiAccent.GOLD, EmakiAccent.GATE, EmakiAccent.METEORS),
            EmakiAccent.due(month, EmakiSceneKind.LAKES),
        )
        assertEquals("still a few birds", 30.0, month.walks[3].talkMinutes, 0.0)
    }

    @Test
    fun `what a scene is made of does not count`() {
        assertFalse(EmakiAccent.FLOCK in EmakiAccent.due(month("flock"), EmakiSceneKind.FLOCK))
        val arrived = month("gates").withWalk(0) { it.copy(honorArrival = true) }
        assertFalse(EmakiAccent.GATE in EmakiAccent.due(arrived, EmakiSceneKind.GATES))
    }

    @Test
    fun `a peaceful walk is no accent`() {
        val month = month("lakes").withWalk(0) { it.copy(mark = EmakiMark.PEACEFUL) }
        assertEquals(emptySet<EmakiAccent>(), EmakiAccent.due(month, EmakiSceneKind.LAKES))
    }
}
