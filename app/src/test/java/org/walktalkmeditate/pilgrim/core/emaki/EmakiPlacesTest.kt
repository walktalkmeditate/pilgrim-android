// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

/** `UnitTests/Emaki/EmakiPlacesTests.swift:4@6b112a5` */
class EmakiPlacesTest {
    private fun walk(meters: List<EmakiWalks.Step>, longitude: Double = 0.0) = EmakiWalks.walk(Instant.EPOCH) {
        copy(line = EmakiLine.of(EmakiWalks.fixes(meters, longitude = longitude)))
    }

    /** Far east, where a degree of longitude is counted in the largest numbers. */
    @Test
    fun `the same loop from another gate is the same place`() {
        val walks = listOf(walk(EmakiWalks.circle(), longitude = 139.0), walk(EmakiWalks.circle(from = 0.4), longitude = 139.0))
        assertEquals(listOf(0, 0), EmakiPlaces.numbered(walks))
    }

    @Test
    fun `the other side of the street is the same place`() {
        assertEquals(listOf(0, 0), EmakiPlaces.numbered(listOf(walk(EmakiWalks.circle()), walk(EmakiWalks.circle(radius = 320.0)))))
    }

    @Test
    fun `the next neighborhood is another place`() {
        assertEquals(listOf(0, 1), EmakiPlaces.numbered(listOf(walk(EmakiWalks.circle()), walk(EmakiWalks.circle(east = 500.0)))))
    }

    /** The short walk lies wholly on the long one, but not the other way around. */
    @Test
    fun `part of a long walk is another place`() {
        assertEquals(listOf(0, 1), EmakiPlaces.numbered(listOf(walk(EmakiWalks.straight(4000.0)), walk(EmakiWalks.straight(1000.0)))))
    }

    @Test
    fun `later walks never change earlier numbers`() {
        val walks = listOf(EmakiWalks.circle(), EmakiWalks.straight(), EmakiWalks.circle(), EmakiWalks.circle(east = 900.0)).map { walk(it) }
        val all = EmakiPlaces.numbered(walks)
        for (count in 1..walks.size) assertEquals(all.take(count), EmakiPlaces.numbered(walks.take(count)))
    }

    @Test
    fun `a walk without a line has no place`() {
        assertEquals(listOf(null), EmakiPlaces.numbered(listOf(EmakiWalks.walk(Instant.EPOCH))))
    }
}
