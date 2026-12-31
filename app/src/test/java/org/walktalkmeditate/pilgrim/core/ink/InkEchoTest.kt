// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLine
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes

/** `UnitTests/Ink/InkEchoTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkEchoTest {
    /** Every second walk goes around the lake, and the others somewhere else. */
    private fun land(count: Int): InkLand {
        val elsewhere = EmakiLine.of(EmakiWalks.fixes(EmakiWalks.circle(), longitude = 5.0))
        val walks = EmakiWalks.moon(330, count) { copy(line = if (it % 2 == 0) EmakiWalks.loop else if (it == 1) elsewhere else null) }
        return InkLand.of(EmakiBook(walks, EmakiLedger(), EmakiWishes(), EmakiWalks.day(28.0, 330)))
    }

    @Test
    fun `everyone answers once and the rings go on`() {
        for (count in listOf(0, 1, 7, 100)) {
            val echo = InkEcho(count)
            val passes = List(200) { echo.pass(0.05) }
            assertEquals((0 until count).toList(), passes.flatMap { it.second })
            assertEquals("one a second for as long as it is held", 10, passes.count { it.first })
        }
    }

    @Test
    fun `the same water is where the same way was walked`() {
        val land = land(9)
        val places = land.places
        fun ids(vararg index: Int) = index.map { places[it].walk.id }.toSet()
        val others = land.others(places[4])
        assertEquals(ids(0, 2, 6, 8), others.map { it.walk.id }.toSet())
        val far = others.map { abs(it.up - places[4].up) }
        assertEquals("the nearest first", far.sorted(), far)
        assertEquals(places[2].walk.id, land.next(places[4])?.walk?.id)
        assertEquals("after the oldest the newest again", places[8].walk.id, land.next(places[0])?.walk?.id)
        assertNull("nobody walked there again", land.next(places[1]))
        assertTrue("a walk without a route has no place", land.others(places[3]).isEmpty())
        // What answers and what the painting deepens are the same.
        assertEquals(places[8].visits, land.others(places[8]).size + 1)
    }

    @Test
    fun `a finger finds the water`() {
        val land = land(5)
        val place = land.places[2]
        assertEquals(place.walk.id, land.water(place.x + 20, place.up - 10, reach = 60.0)?.walk?.id)
        assertNull(land.water(500.0, place.up, reach = 60.0))
        assertEquals("its words belong to it", place.walk.id, land.water(place.x, land.words[2].bottom + 5, reach = 60.0)?.walk?.id)
        assertNull("no water there", land.water(land.places[3].x, land.places[3].up, reach = 60.0))
    }
}
