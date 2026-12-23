// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `UnitTests/Emaki/EmakiMonthTests.swift:4@6b112a5` */
class EmakiMonthTest {
    @Test
    fun `every fixture decodes`() {
        assertEquals(85, EmakiFixtures.names.size)
        for (name in EmakiFixtures.names) for (walk in EmakiFixtures.composition(name).month.walks) {
            assertEquals(name, 161, walk.dwell.size)
            assertTrue(name, walk.route.size >= 2)
        }
    }

    @Test
    fun `every scene has a fixture`() {
        assertEquals(EmakiSceneKind.entries.toSet(), EmakiFixtures.names.map { EmakiFixtures.composition(it).scene }.toSet())
    }

    @Test
    fun `changes in a case reach the walk`() {
        assertEquals(EmakiMark.TRANSFORMATIVE, EmakiFixtures.composition("river-red-gold").month.walks[0].mark)
        assertEquals(EmakiVisitor.OWL, EmakiFixtures.composition("visitor-owl").month.visitor)
    }
}
