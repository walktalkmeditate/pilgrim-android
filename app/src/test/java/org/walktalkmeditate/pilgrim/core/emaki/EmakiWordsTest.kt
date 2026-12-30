// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.walktalkmeditate.pilgrim.data.units.UnitSystem

/** `UnitTests/Emaki/EmakiWordsTests.swift:4@6b112a5` */
class EmakiWordsTest {
    private val name = EmakiWords.name(329)

    private fun words(scene: String, change: EmakiMonth.() -> EmakiMonth): String {
        val composition = EmakiFixtures.composition(scene)
        val plain = composition.month.copy(id = 329, rule = null, visitor = null, visits = 0)
        return EmakiWords.description(composition.copy(month = plain.change()))
    }

    @Test
    fun `a description says what is in the painting`() {
        assertEquals("$name. A night of lanterns. One walk.", words("lanterns") { copy(walks = walks.take(1), released = emptyList()) })
        assertEquals(
            "$name. Lake country. 21 walks. A lake you keep returning to. An owl has come.",
            words("lakes") {
                copy(
                    walks = List(20) { walks[0] },
                    released = listOf(EmakiMonth.Released(km = 1.0, sunElevation = 0.0)),
                    visitor = EmakiVisitor.OWL,
                    visits = 9,
                    returningWalk = 0,
                )
            },
        )
        assertEquals(
            "$name. Bare paper and a moon. No walks.",
            words("lakes") { copy(walks = emptyList(), released = emptyList(), rule = EmakiRule.NO_WALKS) },
        )
    }

    @Test
    fun `a returning lake is spoken only where it is painted`() {
        for ((scene, visits) in listOf("lanterns" to 9, "river" to 9, "lakes" to 2)) {
            assertFalse(scene, "returning" in words(scene) { copy(visits = visits, returningWalk = 0) })
        }
        assertTrue("returning" in words("tree") { copy(visits = 3, returningWalk = 0) })
    }

    @Test
    fun `rare moons are spoken`() {
        assertTrue("for the eclipse" in words("range") { copy(rule = EmakiRule.ECLIPSE) })
        assertTrue("for the blue moon" in words("range") { copy(rule = EmakiRule.BLUE_MOON) })
    }

    @Test
    fun `a very short distance is not nothing`() {
        assertEquals("194 ft", EmakiWords.distance(0.059, UnitSystem.Imperial))
        assertEquals("59 m", EmakiWords.distance(0.059, UnitSystem.Metric))
        assertEquals("0 m", EmakiWords.distance(0.0, UnitSystem.Metric))
        assertEquals("0.1 km", EmakiWords.distance(0.1, UnitSystem.Metric))
        assertEquals("0.1 mi", EmakiWords.distance(0.17, UnitSystem.Imperial))
    }

    @Test
    fun `a distance follows the walker's unit`() {
        assertEquals("4.2 km", EmakiWords.distance(4.2, UnitSystem.Metric))
        assertEquals("2.6 mi", EmakiWords.distance(4.2, UnitSystem.Imperial))
    }

    @Test
    fun counts() {
        assertEquals(listOf("no walks", "one walk", "21 walks"), listOf(0, 1, 21).map(EmakiWords::count))
    }
}
