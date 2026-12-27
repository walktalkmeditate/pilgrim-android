// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.emaki

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudioFakes
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWords
import org.walktalkmeditate.pilgrim.core.emaki.archived

/** `UnitTests/Emaki/EmakiUnrollingTests.swift:5@6b112a5` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmakiUnrollingTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var fakes: EmakiStudioFakes
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    private val now = EmakiWalks.day(5.0, moon = 334)
    private val unrolling by lazy { EmakiUnrolling(fakes.studio(), scope) { painting, _, _ -> painting.image } }
    private val shown get() = unrolling.state.value.paintings.keys

    @Before
    fun setUp() {
        fakes = EmakiStudioFakes(folder.root)
        fakes.walks = (330..334).flatMap { EmakiWalks.moon(it, 2) }
    }

    @After
    fun tearDown() {
        fakes.rest()
        scope.cancel()
    }

    @Test
    fun `moons are newest first and none is painted before it is looked at`() = runBlocking {
        unrolling.open(now)
        assertEquals(EmakiUnrolling.Phase.OPEN, unrolling.state.value.phase)
        assertEquals(listOf(334, 333, 332, 331, 330), unrolling.state.value.leaves.map { it.moon })
        assertEquals(0, fakes.painted.size)
    }

    @Test
    fun `looking at a moon paints it first, and one on each side`() = runBlocking {
        unrolling.open(now)
        unrolling.show(332)
        assertEquals(listOf(332, 331, 333), fakes.painted.map { it.month.id })
        assertNotEquals("in words too", EmakiWords.name(332), unrolling.state.value.description(332))
        unrolling.show(330)
        assertEquals("the others have left memory", setOf(330, 331), shown)
    }

    /** An import can archive walks while the scroll is open. */
    @Test
    fun `a walk archived while it is looked at goes from the screen and is painted again`() = runBlocking {
        unrolling.open(now)
        unrolling.show(332)
        val gone = fakes.walks.first { EmakiWalks.moonOf(it.start) == 332 }
        fakes.walks = fakes.walks.map { if (it.id == gone.id) it.archived() else it }
        fakes.shelf.forget(listOf(gone.start))
        withTimeout(5_000) { unrolling.state.first { it.renewals == 1 } }
        assertEquals("they may hold the route", emptySet<Int>(), shown)
        unrolling.show(332)
        assertEquals(setOf(331, 332, 333), shown)
        assertEquals(listOf(gone.id), unrolling.state.value.roll?.book?.walks?.filter { it.isReleased }?.map { it.id })
    }

    /** Deleting the only walk of the first moon shortens the scroll under whoever looks at it. */
    @Test
    fun `a moon that is gone makes way for the newest`() = runBlocking {
        unrolling.open(now)
        assertEquals(listOf(332, 334, 334), listOf(332, 320, null).map(unrolling.state.value::present))
    }

    @Test
    fun `no walks is an empty scroll and a broken database a failed one`() = runBlocking {
        fakes.walks = emptyList()
        unrolling.open(now)
        assertEquals(EmakiUnrolling.Phase.EMPTY, unrolling.state.value.phase)
        fakes.whileReading = { error("broken") }
        unrolling.open(now)
        assertEquals(EmakiUnrolling.Phase.FAILED, unrolling.state.value.phase)
    }

    @Test
    fun `a picture to share is named after the moon`() = runBlocking {
        unrolling.open(now)
        unrolling.show(332)
        assertNull(unrolling.picture(330))
        assertEquals("${EmakiWords.name(332)}.png", unrolling.picture(332)?.name)
    }
}
