// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.app.Application
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.walktalkmeditate.pilgrim.core.ink.InkHomeKeeper
import org.walktalkmeditate.pilgrim.data.appearance.AppearanceMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkHomeWorkTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var fakes: EmakiStudioFakes
    private lateinit var journal: InkJournal
    private lateinit var keeper: InkHomeKeeper
    private val home get() = checkNotNull(fakes.shelf.home)
    private val modes = MutableStateFlow(AppearanceMode.Light)
    private val isWalking = MutableStateFlow(false)

    @Before
    fun setUp() {
        fakes = EmakiStudioFakes(folder.root)
        // The Journal reads by the clock of the phone, and only this moon's walks are on the home screen.
        val now = Instant.now()
        fakes.walks = (3L downTo 1).map { ago -> EmakiWalks.walk(now.minusSeconds(ago)) { copy(line = EmakiWalks.loop) } }
    }

    @After
    fun tearDown() = fakes.rest()

    private fun test(work: suspend CoroutineScope.(InkHomeWork) -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        val studio = fakes.studio()
        journal = InkJournal(studio, scope)
        keeper = InkHomeKeeper(fakes.shelf, studio, { emptySet() }, {})
        try {
            work(InkHomeWork(journal, InkPath(journal, studio, scope, quote = { "" }), keeper, modes, isWalking, patience = 0))
        } finally {
            scope.cancel()
        }
    }

    private suspend fun until(check: () -> Boolean) = withTimeout(30_000) { while (!check()) delay(10) }

    @Test
    fun `it paints once the walks are read and again on another paper`() = test { work ->
        val painting = launch { work.paint() }
        journal.open()
        until { home.names.size == 6 }
        modes.value = AppearanceMode.System
        until { home.names.size == 12 }
        assertTrue(home.names.any { "dark" in it })
        painting.cancelAndJoin()
    }

    /** They may have been changed by an import, and the moon may be another. */
    @Test
    fun `whoever comes back to the app has the walks looked at again`() = test { work ->
        journal.open()
        launch { work.paint() }.also { until { home.names.size == 6 } }.cancelAndJoin()
        val before = home.note.land
        fakes.walks = fakes.walks.dropLast(1) + fakes.walks.last().copy(km = 30.0, line = EmakiWalks.line)
        val painting = launch { work.paint() }
        until { home.note.land != before }
        painting.cancelAndJoin()
    }

    @Test
    fun `it looks again when a walk ends, on whatever page that is`() = test { work ->
        journal.open()
        val painting = launch { work.paint() }
        until { home.names.size == 6 }
        isWalking.value = true
        delay(50)
        val before = fakes.readings
        isWalking.value = false
        until { fakes.readings > before }
        painting.cancelAndJoin()
    }

    @Test
    fun `pictures come back after a walk was forgotten in Settings`() = test { work ->
        journal.open()
        val painting = launch { work.paint() }
        until { home.names.size == 6 }
        fakes.shelf.forget(listOf(fakes.walks[0].start))
        assertEquals(emptyList<String>(), home.names)
        until { home.names.size == 6 }
        painting.cancelAndJoin()
    }

    @Test
    fun `whoever asks for the widget before the land was ever seen gets its pictures`() = test { work ->
        val painting = launch { work.paint() }
        delay(50)
        assertEquals(0, fakes.readings)
        keeper.ask()
        until { home.names.size == 18 }
        painting.cancelAndJoin()
    }
}
