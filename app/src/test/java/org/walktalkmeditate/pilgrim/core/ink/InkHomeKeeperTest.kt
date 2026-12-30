// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import android.graphics.BitmapFactory
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMark
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudioFakes
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks

/** `UnitTests/Ink/InkHomeKeeperTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkHomeKeeperTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var fakes: EmakiStudioFakes
    private lateinit var studio: EmakiStudio
    private val shelf get() = checkNotNull(fakes.shelf.home)
    private var reloads = 0
    private val now = EmakiWalks.hour(12.0, day = 5, moon = 334)

    @Before
    fun setUp() {
        fakes = EmakiStudioFakes(folder.root)
        fakes.walks = EmakiWalks.moon(334, 3) { copy(line = EmakiWalks.loop) }
        studio = fakes.studio()
    }

    private fun keeper(sizes: Set<InkHomeSize> = InkHomeSize.entries.toSet()) = InkHomeKeeper(fakes.shelf, studio, { sizes }, { reloads += 1 }, { now })

    private suspend fun InkHomeKeeper.refresh(papers: Pair<InkPaper, InkPaper> = InkPaper.LIGHT to InkPaper.LIGHT) {
        val roll = studio.open(now)
        refresh(roll, InkLand.of(roll.book), papers)
    }

    private fun lights(size: InkHomeSize, paper: String = "light") = shelf.lights(size, paper, shelf.note.land)

    @Test
    fun `every size in every light and only once`() = runBlocking {
        val keeper = keeper()
        keeper.refresh()
        assertEquals(18, fakes.homes.size)
        assertEquals("all sizes in the light it is now first", 1, fakes.homes.take(3).map { it.light }.distinct().size)
        assertTrue(shelf.note.isOn)
        assertEquals(InkHomeLight.entries.toSet(), lights(InkHomeSize.SMALL))
        assertEquals(40.0, shelf.note.latitude)
        assertEquals("where the moon lies on the lake", InkHomeSize.entries.map { it.key }.toSet(), shelf.note.reflections.keys)
        val before = reloads
        keeper.refresh()
        assertEquals("nothing has changed", 18, fakes.homes.size)
        assertEquals(before, reloads)
    }

    @Test
    fun `a phone that goes dark has both papers`() = runBlocking {
        keeper(setOf(InkHomeSize.SMALL)).refresh(InkPaper.LIGHT to InkPaper.DARK)
        assertEquals(InkHomeLight.entries.toSet(), lights(InkHomeSize.SMALL, "dark"))
        assertEquals("light" to "dark", shelf.note.paper to shelf.note.darkPaper)
    }

    /** Whoever adds the widget tomorrow finds their own land at once. */
    @Test
    fun `without a widget there is one light for the day and one for the night`() = runBlocking {
        keeper(emptySet()).refresh()
        for (size in InkHomeSize.entries) assertEquals(setOf(InkHomeLight.DAY, InkHomeLight.NIGHT), lights(size))
        assertTrue(shelf.note.isOn)
    }

    @Test
    fun `whoever has asked for the widget gets every light`() = runBlocking {
        val keeper = keeper(emptySet())
        keeper.ask()
        keeper.refresh()
        assertEquals(18, fakes.homes.size)
    }

    @Test
    fun `a new walk brings another land and the old pictures go`() = runBlocking {
        val keeper = keeper(emptySet())
        keeper.refresh()
        val before = shelf.note.land
        fakes.walks += EmakiWalks.walk(EmakiWalks.hour(9.0, day = 4, moon = 334)) { copy(line = EmakiWalks.loop, km = 9.0, mark = EmakiMark.TRANSFORMATIVE) }
        keeper.refresh()
        assertNotEquals(before, shelf.note.land)
        assertFalse(shelf.names.any { it.startsWith(before) })
    }

    @Test
    fun `a walk that is forgotten is gone from the home screen too`() = runBlocking {
        keeper().refresh()
        assertFalse(shelf.names.isEmpty())
        fakes.shelf.forget(listOf(now))
        assertTrue(shelf.names.isEmpty())
        assertNull(shelf.note.latitude)
    }

    @Test
    fun `nothing from before a walk was forgotten is kept`() = runBlocking {
        val keeper = keeper()
        val roll = studio.open(now)
        fakes.shelf.forget(listOf(now))
        keeper.refresh(roll, InkLand.of(roll.book), InkPaper.LIGHT to InkPaper.LIGHT)
        assertTrue(shelf.names.isEmpty())
        assertEquals(0, fakes.homes.size)
    }

    @Test
    fun `a walk that is forgotten in the middle of a painting is not kept either`() = runBlocking {
        fakes.whilePainting = { if (fakes.homes.size == 4) fakes.shelf.forget(listOf(now)) }
        keeper().refresh()
        assertTrue(shelf.names.isEmpty())
        assertEquals("", shelf.note.land)
        assertEquals(4, fakes.homes.size)
    }

    /** A walker or a moon that is half painted would be kept for good. */
    @Test
    fun `whoever leaves in the middle leaves nothing that is half painted`() = runBlocking {
        val keeper = keeper()
        val roll = studio.open(now)
        val refreshing = launch(Dispatchers.Default) { keeper.refresh(roll, InkLand.of(roll.book), InkPaper.LIGHT to InkPaper.LIGHT) }
        withTimeout(30_000) { while (!shelf.moon.exists()) delay(1) }
        refreshing.cancel()
        refreshing.join()
        val kept = InkHomeShelf.Figure.entries.map { shelf.figure(it, "light", isNight = false) }.filter { it.exists() }
        val whole = InkWalker.paint(InkPaper.LIGHT, isNight = false)
        if (shelf.reflection.exists()) assertTrue(BitmapFactory.decodeFile(shelf.reflection.path).sameAs(InkPainter.reflection()))
        for (file in kept) {
            val image = BitmapFactory.decodeFile(file.path)
            if (file.name.startsWith("standing")) assertTrue(image.sameAs(whole.first()))
            if (file.name.startsWith("sitting")) assertTrue(image.sameAs(whole.last()))
        }
        keeper.refresh()
        assertTrue(shelf.note.isOn)
        assertTrue(BitmapFactory.decodeFile(shelf.reflection.path).sameAs(InkPainter.reflection()))
    }

    @Test
    fun `a painting that fails leaves the widget as it was`() = runBlocking {
        fakes.fails = true
        keeper().refresh()
        assertFalse(shelf.note.isOn)
        assertEquals(0, reloads)
    }

    @Test
    fun `the walker is away for the length of a walk`() = runBlocking {
        val keeper = keeper()
        keeper.refresh()
        reloads = 0
        keeper.walk(now)
        keeper.walk(now)
        assertEquals(now.toEpochMilli(), shelf.note.walkingSince)
        assertEquals(1, reloads)
        keeper.walk(null)
        assertNull(shelf.note.walkingSince)
        assertEquals(2, reloads)
    }

    @Test
    fun `the land that comes with the app follows the hours and the walks, too`() = runBlocking {
        val keeper = keeper()
        keeper.walk(now)
        assertEquals(now.toEpochMilli(), shelf.note.walkingSince)
        assertEquals(1, reloads)
        keeper.change()
        assertEquals(2, reloads)
    }

    @Test
    fun `there is water before the first walk of a moon`() = runBlocking {
        val keeper = keeper(emptySet())
        keeper.refresh()
        val lake = shelf.note.reflections
        fakes.walks = emptyList()
        keeper.refresh()
        assertEquals("the moon lies on the pond, too", lake.keys, shelf.note.reflections.keys)
        assertNotEquals(lake, shelf.note.reflections)
    }

    @Test
    fun `Ink off is off at once`() = runBlocking {
        val keeper = keeper(emptySet())
        keeper.refresh()
        keeper.turnOff()
        assertFalse(shelf.note.isOn)
        val before = reloads
        keeper.turnOff()
        assertEquals(before, reloads)
    }

    /** The land that comes with the app has its own evening, too, and that depends on where somebody walks. */
    @Test
    fun `with Ink off it still knows where the last walk was`() = runBlocking {
        val finished = MutableStateFlow(1)
        var place: InkHomeKeeper.Place? = InkHomeKeeper.Place(-33.87, 151.21)
        val keeper = keeper()
        val following = launch { keeper.follow(MutableStateFlow(null), MutableStateFlow(false), finished) { place } }
        withTimeout(10_000) { while (shelf.note.latitude != -34.0) delay(10) }
        assertEquals(151.0, shelf.note.longitude)
        assertTrue(shelf.note.isSouthern)
        assertFalse(shelf.note.isOn)
        place = InkHomeKeeper.Place(52.52, 13.4)
        finished.value = 2
        withTimeout(10_000) { while (shelf.note.latitude != 53.0) delay(10) }
        assertFalse(shelf.note.isSouthern)
        place = null
        fakes.shelf.forget(listOf(now))
        withTimeout(10_000) { while (shelf.note.latitude != null) delay(10) }
        following.cancel()
    }

    @Test
    fun `it follows walks, Ink and what is forgotten without a screen`() = runBlocking {
        val walks = MutableStateFlow<Instant?>(null)
        val isInk = MutableStateFlow(true)
        val keeper = keeper()
        keeper.refresh()
        val following = launch { keeper.follow(walks, isInk, MutableStateFlow(0)) { null } }
        suspend fun changed(work: () -> Unit) {
            val before = keeper.changes.value
            work()
            withTimeout(10_000) { keeper.changes.first { it > before } }
        }
        changed { walks.value = now }
        assertEquals(now.toEpochMilli(), shelf.note.walkingSince)
        changed { fakes.shelf.forget(listOf(now)) }
        changed { isInk.value = false }
        assertFalse(shelf.note.isOn)
        following.cancel()
    }

    @Test
    fun `lanterns for the coming days`() {
        val zone = ZoneId.systemDefault()
        val lastYear = now.atZone(zone).minusYears(1)
        val soon = lastYear.plusDays(3)
        val walks = listOf(EmakiWalks.walk(soon.toInstant()), EmakiWalks.walk(lastYear.plusDays(200).toInstant()))
        assertEquals(mapOf(InkHomeMoment.day(soon.monthValue, soon.dayOfMonth) to walks[0].id), InkHomeKeeper.lanterns(walks, now))
    }
}
