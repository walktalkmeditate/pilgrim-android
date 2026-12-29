// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.app.Application
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
import org.walktalkmeditate.pilgrim.core.ink.InkPaper

/** `UnitTests/Ink/InkFinishingTests.swift`, and when nothing moves. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkLifeTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var fakes: EmakiStudioFakes
    private val now = EmakiWalks.day(20.0, moon = 334)

    @Before
    fun setUp() {
        fakes = EmakiStudioFakes(folder.root)
        fakes.walks = EmakiWalks.moon(334, 3) { copy(line = EmakiWalks.loop) }
    }

    @After
    fun tearDown() = fakes.rest()

    /** The land without what the walk brought first, and then all of it. */
    @Test
    fun `a finished walk is painted once bare and once whole`() = runBlocking {
        val finishing = InkFinishing(fakes.studio())
        finishing.paint(fakes.walks[2].id, InkPaper.DARK, now)
        assertEquals(InkPaper.DARK, (finishing.state.value as InkFinishing.State.Painted).scene.paper)
        assertEquals(listOf(true, false), fakes.scenes)
    }

    /** The screen after the walk is as usual then, without a hole at its top. */
    @Test
    fun `without its painting there is nothing`() = runBlocking {
        val finishing = InkFinishing(fakes.studio())
        finishing.paint("nobody", InkPaper.LIGHT, now)
        assertEquals(InkFinishing.State.None, finishing.state.value)
        fakes.fails = true
        finishing.paint(fakes.walks[2].id, InkPaper.LIGHT, now)
        assertEquals(InkFinishing.State.None, finishing.state.value)
    }

    @Test
    fun `the page of the chosen theme is painted first`() = runBlocking {
        val views = InkViews(fakes.studio())
        views.paint(InkPaper.DARK, now)
        assertEquals(listOf(InkPaper.DARK, InkPaper.LIGHT, InkPaper.CONSTELLATION), fakes.windows.map { it.first.paper })
        assertEquals(3, views.state.value.images.size)
    }

    @Test
    fun `there is no breeze where nothing moves`() = runTest {
        val hanging = InkHanging(isStill = false)
        var hasAir = false
        backgroundScope.launch { hanging.breezes { hasAir } }
        advanceTimeBy(60_000)
        assertTrue(hanging.hangsStill)
        hasAir = true
        advanceTimeBy(15_000)
        assertFalse(hanging.hangsStill)
    }

    /** A clock that runs on would empty the battery of somebody on a long way. */
    @Test
    fun `it stops when the phone was put down and goes on after a touch`() = runTest {
        val beat = InkBeat { currentTime * 1_000_000 }
        var beats = 0
        var isWanted = true
        backgroundScope.launch { beat.run({ isWanted }) { beats += 1 } }
        advanceTimeBy(5_000)
        assertTrue("about twenty a second, and not $beats in five", beats in 90..101)
        assertEquals(1.0, beat.strength, 0.0)
        advanceTimeBy(60_000)
        assertEquals("the air is gone before it stands still", 0.0, beat.strength, 0.0)
        val before = beats
        advanceTimeBy(60_000)
        assertEquals(before, beats)
        beat.touch()
        Snapshot.sendApplyNotifications()
        runCurrent()
        advanceTimeBy(2_000)
        assertTrue(beats > before + 30)
        isWanted = false
        advanceTimeBy(2_000)
        val last = beats
        advanceTimeBy(10_000)
        assertEquals(last, beats)
    }
}
