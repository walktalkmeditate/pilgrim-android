// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMark
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes
import org.walktalkmeditate.pilgrim.core.ink.InkTrace.Kind

/** `UnitTests/Ink/InkTraceTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkTraceTest {
    private fun book(walks: List<EmakiWalk>) = EmakiBook(walks, EmakiLedger(), EmakiWishes(), EmakiWalks.day(29.0, MOON))
    private fun traces(walks: List<EmakiWalk>) = InkTraces.all(book(walks), emptySet(), emptyMap()).let { all -> walks.map { all[it.id] } }

    /** Twelve plain walks, of which one is changed. The first and the tenth stand at a gate, and the second is the longest. */
    private fun trace(
        at: Int = 4,
        isShared: Boolean = false,
        colors: Map<String, List<List<Double>>> = emptyMap(),
        change: EmakiWalk.() -> EmakiWalk = { this },
    ): InkTrace? {
        val walks = EmakiWalks.moon(MOON, 12) { index -> copy(km = if (index == 1) 20.0 else km).let { if (index == at) it.change() else it } }
        return InkTraces.all(book(walks), if (isShared) setOf(walks[at].id) else emptySet(), colors)[walks[at].id]
    }

    @Test
    fun `each thing a walk can leave`() {
        assertNull(trace())
        assertEquals("the first place ever found", Kind.STONE_GATE, trace { copy(seekArrivals = 1) }?.kind)
        assertEquals("the first Way ever walked to its end", Kind.STONE_GATE, trace { copy(isHonor = true, honorArrival = true) }?.kind)
        assertEquals(Kind.TEAHOUSE, trace { copy(km = 30.0) }?.kind)
        assertEquals(Kind.RED_TREE, trace { copy(mark = EmakiMark.TRANSFORMATIVE) }?.kind)
        assertEquals(Kind.GOLDEN_TREE, trace { copy(mark = EmakiMark.EXTRAORDINARY) }?.kind)
        assertEquals(Kind.PINES, trace { copy(mark = EmakiMark.PEACEFUL) }?.kind)
        assertEquals(Kind.PAPER, trace(isShared = true)?.kind)
        assertEquals(InkTrace(Kind.FLOWERS, colors = ROSE), trace(colors = mapOf("a" to ROSE)) { copy(photos = listOf("a")) })
        assertEquals(InkTrace(Kind.STONES, amount = 3), trace { copy(waypoints = 3) })
        val late = EmakiWalks.hour(23.0, day = 5, moon = MOON)
        assertEquals(Kind.LANTERN, trace { copy(start = late, end = late.plusSeconds(1800)) }?.kind)
    }

    @Test
    fun `the first walk and every tenth stand at a red gate`() {
        val traces = traces(EmakiWalks.moon(MOON, 21))
        assertEquals(listOf(0, 9, 19), traces.indices.filter { traces[it]?.kind == Kind.RED_GATE })
    }

    @Test
    fun `later finds raise a cairn with one stone more for each`() {
        val traces = traces(EmakiWalks.moon(MOON, 6) { copy(seekArrivals = listOf(0, 1, 1, 2, 9, 0)[it]) })
        assertEquals(listOf(Kind.RED_GATE, Kind.STONE_GATE, Kind.CAIRN, Kind.CAIRN, Kind.STONE_GATE, null), traces.map { it?.kind })
        assertEquals(listOf(3, 4), listOf(traces[2]?.amount, traces[3]?.amount))
        val ways = traces(EmakiWalks.moon(MOON, 4) { copy(honorArrival = it == 1 || it == 3) })
        assertEquals(listOf(Kind.RED_GATE, Kind.STONE_GATE, null, Kind.STAFFS), ways.map { it?.kind })
    }

    @Test
    fun `there is one teahouse and it moves to a longer walk`() {
        val walks = EmakiWalks.moon(MOON, 8) { copy(km = if (it == 3) 12.0 else 4.0) }
        fun teahouses(walks: List<EmakiWalk>) = traces(walks).let { all -> all.indices.filter { all[it]?.kind == Kind.TEAHOUSE } }
        assertEquals(listOf(3), teahouses(walks))
        assertEquals(listOf(6), teahouses(walks.mapIndexed { index, walk -> if (index == 6) walk.copy(km = 13.0) else walk }))
    }

    @Test
    fun `the rarer thing wins`() {
        assertEquals(Kind.RED_GATE, trace(at = 0) { copy(mark = EmakiMark.PEACEFUL) }?.kind)
        assertEquals("mystery outranks routine, as in the other Journal", Kind.STONE_GATE, trace(at = 9) { copy(seekArrivals = 1) }?.kind)
        assertEquals(Kind.TEAHOUSE, trace { copy(km = 30.0, mark = EmakiMark.PEACEFUL) }?.kind)
        assertEquals(Kind.PINES, trace(isShared = true) { copy(mark = EmakiMark.PEACEFUL) }?.kind)
        assertEquals(Kind.PAPER, trace(isShared = true, colors = mapOf("a" to ROSE)) { copy(photos = listOf("a")) }?.kind)
        assertEquals(Kind.FLOWERS, trace(colors = mapOf("a" to ROSE)) { copy(photos = listOf("a"), waypoints = 2) }?.kind)
        assertEquals("a photo that is gone leaves no flowers", Kind.STONES, trace { copy(photos = listOf("gone"), waypoints = 2) }?.kind)
        assertNull("a released walk leaves nothing", trace(at = 0, isShared = true) { copy(isReleased = true, mark = EmakiMark.PEACEFUL, line = null) })
    }

    @Test
    fun `water remembers how often a place was walked`() {
        val walks = EmakiWalks.moon(MOON, 5) { copy(line = if (it == 2) EmakiWalks.line else EmakiWalks.loop) }
        assertEquals(listOf(1, 2, 1, 3, 4), book(walks).visitsSoFar)
    }

    private companion object {
        const val MOON = 330
        val ROSE = listOf(listOf(200.0, 80.0, 90.0))
    }
}
