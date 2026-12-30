// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.app.Application
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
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

/** `InkSittingPlaceTests` in `UnitTests/Ink/InkSittingTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkSittingPlaceTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var fakes: EmakiStudioFakes
    private var clock: Instant = EmakiWalks.hour(12.0, day = 10, moon = 334)
    private val here = 40.0 to 0.0

    @Before
    fun setUp() {
        fakes = EmakiStudioFakes(folder.root)
        fakes.walks = EmakiWalks.moon(334, 3) { copy(line = EmakiWalks.loop) }
    }

    private fun place() = InkSittingPlace(fakes.studio()) { clock }

    /** The studio rests for the length of a walk, and this is the one thing it gets up for. */
    @Test
    fun `it is painted during a walk`() = runBlocking {
        fakes.resting.value = true
        val studio = fakes.studio()
        val place = InkSittingPlace(studio) { clock }
        place.open(InkPaper.LIGHT, 2174.0, here)
        val state = place.state.value
        assertNotNull(state.image)
        assertNotNull(state.walker)
        assertEquals(fakes.walks[2].start, state.walkedAt)
        assertTrue(fakes.resting.value)
        assertThrows("everything else still waits", TimeoutCancellationException::class.java) {
            runBlocking { withTimeout(200) { studio.image(checkNotNull(state.sitting).land, window = 0) } }
        }
        assertEquals(0, fakes.windows.size)
    }

    @Test
    fun `before the first round walk there is a pond without a date`() = runBlocking {
        fakes.walks = emptyList()
        val place = place()
        place.open(InkPaper.DARK, 2174.0, here)
        assertNotNull(place.state.value.image)
        assertNull(place.state.value.walkedAt)
    }

    @Test
    fun `a painting that fails leaves the moon on paper`() = runBlocking {
        fakes.fails = true
        val place = place()
        place.open(InkPaper.LIGHT, 2174.0, here)
        assertNull(place.state.value.image)
        assertNotNull(place.state.value.moon)
        assertNotNull("the breath needs a place all the same", place.state.value.sitting)
    }

    @Test
    fun `it follows the evening but not every minute`() = runBlocking {
        clock = EmakiWalks.hour(17.0, day = 10, moon = 334)
        val place = place()
        place.open(InkPaper.LIGHT, 2174.0, here)
        assertEquals(1, fakes.sittings.size)
        clock = clock.plusSeconds(300)
        place.look()
        assertEquals("ten minutes at least", 1, fakes.sittings.size)
        clock = clock.plusSeconds(1500)
        place.look()
        assertEquals(2, fakes.sittings.size)
        assertTrue(fakes.sittings[1].sunElevation < fakes.sittings[0].sunElevation)
        place.look()
        assertEquals(2, fakes.sittings.size)
    }

    /** Choosing a sound is another screen on this phone, and turning a tablet begins this one anew. */
    @Test
    fun `whoever comes back finds the same painting`() = runBlocking {
        val place = place()
        place.open(InkPaper.LIGHT, 2174.0, here)
        val image = place.state.value.image
        place.open(InkPaper.LIGHT, 2174.0, null)
        assertSame(image, place.state.value.image)
        assertEquals(1, fakes.sittings.size)
        place.open(InkPaper.DARK, 2174.0, null)
        assertEquals(InkPaper.DARK, fakes.sittings.last().paper)
        assertEquals("the walks are read once", 1, fakes.readings)
    }

    @Test
    fun `whoever leaves before it is painted finds it afterward`() = runBlocking {
        fakes.readingTimes = mapOf(1 to 60_000L)
        val place = place()
        val opening = launch { place.open(InkPaper.LIGHT, 2174.0, here) }
        withTimeout(30_000) { while (fakes.readings == 0) delay(10) }
        opening.cancel()
        opening.join()
        assertNull(place.state.value.image)
        place.open(InkPaper.LIGHT, 2174.0, here)
        assertNotNull(place.state.value.image)
        assertEquals(fakes.walks[2].start, place.state.value.walkedAt)
    }

    @Test
    fun `walks that could not be read are read again`() = runBlocking {
        fakes.whileReading = { check(fakes.readings > 1) { "The database is locked" } }
        val place = place()
        place.open(InkPaper.LIGHT, 2174.0, here)
        assertNull("by the pond for now", place.state.value.walkedAt)
        place.open(InkPaper.DARK, 2174.0, here)
        assertEquals("their own water", fakes.walks[2].start, place.state.value.walkedAt)
    }

    @Test
    fun `a painting for the paper before is not shown`() = runBlocking {
        clock = EmakiWalks.hour(16.0, day = 10, moon = 334)
        val place = place()
        place.open(InkPaper.LIGHT, 2174.0, here)
        fakes.sittingTime = 300
        clock = clock.plusSeconds(2 * 3600)
        val evening = launch { place.look() }
        withTimeout(30_000) { while (fakes.sittings.size < 2) delay(10) }
        val seen = mutableListOf<InkSittingPlace.State>()
        val opening = launch { place.open(InkPaper.DARK, 2174.0, here) }
        withTimeout(30_000) { while (place.state.value.image != null) delay(1) }
        val watching = launch(Dispatchers.Unconfined) { place.state.collect { seen += it } }
        opening.join()
        evening.join()
        watching.cancel()
        assertEquals(listOf(InkPaper.DARK), seen.filter { it.image != null }.map { it.sitting?.paper }.distinct())
    }

    @Test
    fun `words are light on dark land`() = runBlocking {
        assertFalse(InkSittingPlace.State().isDark(InkPaper.LIGHT))
        assertTrue(InkSittingPlace.State().isDark(InkPaper.DARK))
        clock = EmakiWalks.hour(0.0, day = 10, moon = 334)
        val place = place()
        place.open(InkPaper.LIGHT, 2174.0, here)
        assertTrue("at night on every paper", place.state.value.isDark(InkPaper.LIGHT))
    }
}
