// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.app.Application
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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
import org.walktalkmeditate.pilgrim.core.ink.InkToday
import org.walktalkmeditate.pilgrim.domain.WalkMode

/** `UnitTests/Ink/InkPathModelTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkPathTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var fakes: EmakiStudioFakes
    private var now: Instant = EmakiWalks.hour(12.0, day = 20, moon = 334)

    @Before
    fun setUp() {
        fakes = EmakiStudioFakes(folder.root)
        fakes.walks = EmakiWalks.moon(334, 4) { copy(line = EmakiWalks.loop) }
    }

    @After
    fun tearDown() = fakes.rest()

    /** Long enough for a busy machine that has only just begun. */
    private suspend fun until(check: () -> Boolean) = withTimeout(30_000) { while (!check()) delay(10) }

    private fun test(work: suspend (InkPath, InkJournal) -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        val studio = fakes.studio()
        val journal = InkJournal(studio, scope)
        val path = InkPath(journal, studio, scope, quote = { "for ${it.name}" }, now = { now })
        path.fit(InkToday.Room(1560.0, 2174.0, 154.0))
        try {
            work(path, journal)
        } finally {
            path.rest()
            journal.rest()
            scope.cancel()
        }
    }

    private fun opened(work: suspend (InkPath) -> Unit) = test { path, journal ->
        journal.open(now)
        until { path.state.value.images.size == 3 }
        work(path)
    }

    /** The app counts the walker's own walk, too. */
    @Test
    fun `somebody else is out for an hour`() = opened { path ->
        val own = fakes.walks.last().end
        fun isOut(walkedAt: Instant?): Boolean {
            path.look(walkedAt)
            return path.state.value.isSomeoneOut
        }
        assertFalse(isOut(null))
        assertTrue(isOut(now.minusSeconds(1800)))
        assertFalse(isOut(now.minusSeconds(3700)))
        now = own.plusSeconds(600)
        assertFalse(isOut(own.plusSeconds(20)))
        assertTrue(isOut(own.minusSeconds(1500)))
        // They have just come home, and the land does not know it yet.
        now = own.plusSeconds(7200)
        path.look(own.plusSeconds(7100), ownEnd = own.plusSeconds(7090))
        assertFalse(path.state.value.isSomeoneOut)
        assertTrue(isOut(own.plusSeconds(4000)))
        // The next look at the clock puts it out.
        now = own.plusSeconds(9000)
        path.refresh()
        assertFalse(path.state.value.isSomeoneOut)
    }

    @Test
    fun `nothing is painted while the walks are read`() = test { path, _ ->
        delay(100)
        assertEquals(0, fakes.windows.size)
        assertNull(path.state.value.today)
    }

    @Test
    fun `what is chosen is painted first`() = test { path, journal ->
        path.choose(WalkMode.Honor)
        journal.open(now)
        until { path.state.value.images.size == 3 }
        val modes = listOf(WalkMode.Honor, WalkMode.Wander, WalkMode.Seek)
        assertEquals(modes.flatMap { listOf(it, it) }, fakes.windows.map { it.first.mode })
    }

    @Test
    fun `another choice is there at once with its quote`() = opened { path ->
        path.choose(WalkMode.Seek)
        assertEquals(WalkMode.Seek, path.state.value.today?.mode)
        assertEquals("for Seek", path.state.value.quote)
        delay(100)
        assertEquals("all three were painted before", 6, fakes.windows.size)
    }

    @Test
    fun `it is painted again only for another light`() = opened { path ->
        now = now.plusSeconds(60)
        path.refresh()
        delay(100)
        assertEquals(6, fakes.windows.size)
        now = now.plusSeconds(8 * 3600)
        path.refresh()
        until { fakes.windows.size == 12 }
    }

    /** Settings may be opened before the evening is painted. */
    @Test
    fun `what was interrupted is painted later`() = opened { path ->
        now = now.plusSeconds(8 * 3600)
        path.refresh()
        path.rest()
        val before = fakes.windows.size
        path.resume()
        until { fakes.windows.size >= before + 6 }
        until { path.state.value.shown?.sunElevation == path.state.value.today?.sunElevation }
    }

    @Test
    fun `after another screen only what is missing is painted`() = opened { path ->
        path.choose(WalkMode.Honor)
        path.shrink()
        assertEquals(setOf(WalkMode.Honor), path.state.value.images.keys)
        path.refresh()
        until { path.state.value.images.size == 3 }
        assertEquals(listOf(WalkMode.Wander, WalkMode.Wander, WalkMode.Seek, WalkMode.Seek), fakes.windows.drop(6).map { it.first.mode })
    }

    /** Light words on a light painting cannot be read. */
    @Test
    fun `words go with the painting that is seen`() = test { path, journal ->
        journal.open(now)
        until { path.state.value.images.size == 3 }
        assertEquals(InkPaper.LIGHT, path.state.value.shown?.paper)
        journal.use(InkPaper.DARK)
        until { path.state.value.today?.paper == InkPaper.DARK }
        until { path.state.value.shown?.paper == InkPaper.DARK }
        assertEquals(6, fakes.windows.count { it.first.paper == InkPaper.LIGHT })
        now = now.plusSeconds(9 * 3600)
        path.refresh()
        assertNotEquals("the old hour is still there", path.state.value.shown?.sunElevation, path.state.value.today?.sunElevation)
    }

    @Test
    fun `with Ink off nothing is kept or painted`() = test { path, journal ->
        journal.open(now)
        until { path.state.value.images.size == 3 }
        path.close()
        journal.close()
        path.refresh()
        delay(100)
        assertEquals(emptyMap<WalkMode, Any>(), path.state.value.images)
        assertNull(journal.state.value.land)
        assertEquals(6, fakes.windows.size)
        path.open()
        journal.open(now)
        until { path.state.value.images.size == 3 }
    }

    /** The water of a walk that was released must not stay on the screen. */
    @Test
    fun `a forgotten walk takes the painting with it`() = opened { path ->
        // Otherwise it is painted anew at once, and nobody could say whether it was gone.
        fakes.fails = true
        fakes.shelf.forget(listOf(now))
        until { path.state.value.images.isEmpty() }
    }

    @Test
    fun `while nobody looks nothing is painted, whatever changes`() = test { path, journal ->
        journal.open(now)
        until { path.state.value.images.size == 3 }
        path.rest()
        val before = fakes.windows.size
        now = EmakiWalks.hour(23.0, day = 20, moon = 334)
        fakes.walks += EmakiWalks.walk(now.minusSeconds(3600)) { copy(line = EmakiWalks.loop, km = 30.0) }
        journal.open(now)
        path.refresh()
        delay(200)
        assertEquals(before, fakes.windows.size)
        path.resume()
        until { path.state.value.shown?.water?.km == 30.0 }
    }

    // When the app starts again

    /** The path has painted once, and then everything is new but the shelf. */
    private fun startedAgain(work: suspend (InkPath, InkJournal) -> Unit) {
        opened { until { fakes.shelf.today(InkPaper.LIGHT) != null } }
        test(work)
    }

    @Test
    fun `the last painting is there before the walks are read`() = startedAgain { path, journal ->
        val before = fakes.windows.size
        until { path.state.value.shown != null }
        assertEquals(InkJournal.Phase.OPENING, journal.state.value.phase)
        assertEquals(2, path.state.value.images[WalkMode.Wander]?.size)
        assertTrue(path.state.value.isRecalled)
        assertEquals(1, path.state.value.here.size)
        assertEquals(before, fakes.windows.size)
    }

    @Test
    fun `what is still true is not painted again`() = startedAgain { path, journal ->
        until { path.state.value.shown != null }
        val before = fakes.windows.size
        journal.open(now)
        until { path.state.value.images.size == 3 }
        assertEquals(listOf(WalkMode.Honor, WalkMode.Honor, WalkMode.Seek, WalkMode.Seek), fakes.windows.drop(before).map { it.first.mode })
        assertFalse(path.state.value.isRecalled)
    }

    @Test
    fun `another hour comes up through the last painting`() = startedAgain { path, journal ->
        until { path.state.value.shown != null }
        val old = path.state.value.shown?.sunElevation
        now = now.plusSeconds(8 * 3600)
        journal.open(now)
        until { path.state.value.images.size == 3 }
        assertNotEquals(old, path.state.value.shown?.sunElevation)
        assertEquals(path.state.value.today?.sunElevation, path.state.value.shown?.sunElevation)
    }

    @Test
    fun `a painting for another screen or paper is not shown`() = startedAgain { path, journal ->
        journal.use(InkPaper.DARK)
        path.fit(InkToday.Room(1000.0, 1700.0, 60.0))
        delay(300)
        assertNull(path.state.value.shown)
    }

    /** It may show the water of the walk that is gone. */
    @Test
    fun `a forgotten walk is not there when the app starts again`() {
        opened {
            until { fakes.shelf.today(InkPaper.LIGHT) != null }
            fakes.fails = true
            fakes.shelf.forget(listOf(now))
        }
        assertNull(fakes.shelf.today(InkPaper.LIGHT))
    }
}
