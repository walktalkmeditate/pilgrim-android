// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.app.Application
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudioFakes
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.archived
import org.walktalkmeditate.pilgrim.core.ink.InkPage
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkTrace

/** `UnitTests/Ink/InkJournalTests.swift` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkJournalTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var fakes: EmakiStudioFakes
    private val now = EmakiWalks.day(20.0, moon = 334)
    private val files get() = File(fakes.shelf.folder, "ink").list().orEmpty().sorted()

    @Before
    fun setUp() {
        fakes = EmakiStudioFakes(folder.root)
        fakes.walks = (330..334).flatMap { moon -> EmakiWalks.moon(moon, 4) { copy(line = EmakiWalks.loop) } }
    }

    /** One thread for everything the screen does, as on a phone. */
    private fun test(work: suspend (InkJournal) -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        val journal = InkJournal(fakes.studio(), scope)
        journal.open(now)
        try {
            work(journal)
        } finally {
            journal.rest()
            scope.cancel()
        }
    }

    @After
    fun tearDown() = fakes.rest()

    private suspend fun until(check: () -> Boolean) = withTimeout(30_000) { while (!check()) delay(10) }
    private val InkJournal.pages get() = state.value.images.keys
    private val InkJournal.count get() = checkNotNull(state.value.land).pageCount

    @Test
    fun `without walks it is empty`() {
        fakes.walks = emptyList()
        test { assertEquals(InkJournal.Phase.EMPTY, it.state.value.phase) }
    }

    /** The land is there first. Then the photos are looked at, and only their pages are painted again. */
    @Test
    fun `flowers come up in the colors of the photos`() {
        fakes.photos = mapOf("here" to true, "elsewhere" to false)
        val kept = mapOf(5 to "here", 6 to "elsewhere", 7 to "deleted")
        fakes.walks = fakes.walks.mapIndexed { index, walk -> walk.copy(photos = listOfNotNull(kept[index])) }
        test { journal ->
            fun trace(index: Int) = journal.state.value.land?.places?.get(index)?.trace
            assertEquals("nobody has looked at the photo yet", null, trace(5))
            journal.show(journal.count - 1..journal.count - 1)
            until { trace(5)?.kind == InkTrace.Kind.FLOWERS }
            assertEquals(listOf(null, null), listOf(trace(6), trace(7)))
            until { files.size == journal.count }
        }
    }

    /** Their colors are still known, and every visit once painted the flowers, saw that they were gone, and painted again. */
    @Test
    fun `photos that are gone are not painted and taken away again`() {
        fakes.shelf.keep(mapOf("gone" to listOf(listOf(200.0, 80.0, 90.0), listOf(250.0, 220.0, 60.0))), fakes.shelf.edition)
        fakes.walks = fakes.walks.mapIndexed { index, walk -> if (index == fakes.walks.size - 2) walk.copy(photos = listOf("gone")) else walk }
        test { journal ->
            assertEquals(null, journal.state.value.land?.places?.dropLast(1)?.last()?.trace)
            journal.show(journal.count - 1 until journal.count)
            until { files.size == journal.count }
            repeat(2) {
                journal.open(now)
                assertEquals(3, journal.pages.size)
                delay(150)
            }
            assertEquals("each only once", journal.count, fakes.pages.size)
        }
    }

    /** Nobody waits in front of an empty page because one walk was added. */
    @Test
    fun `the page before stays until the new one is painted`() = test { journal ->
        val last = journal.count - 1
        journal.show(last..last)
        until { files.size == last + 1 }
        val before = checkNotNull(journal.state.value.images[last])
        fakes.whilePainting = { Thread.sleep(100) }
        fakes.walks += EmakiWalks.walk(EmakiWalks.day(12.0, 334)) { copy(line = EmakiWalks.loop) }
        journal.open(now)
        assertTrue(journal.state.value.images[last] === before)
        until { journal.state.value.images[last].let { it != null && it !== before } }
    }

    /** Little land lies lower with every walk, and the water would be under the words of another. */
    @Test
    fun `a page on which something moved is not shown`() {
        fakes.walks = EmakiWalks.moon(334, 2) { copy(line = EmakiWalks.loop) }
        test { journal ->
            val before = checkNotNull(journal.state.value.land).places.first().up
            val page = (before / InkPage.HEIGHT).toInt()
            journal.show(page..page)
            until { page in journal.pages }
            journal.rest()
            fakes.walks += EmakiWalks.walk(EmakiWalks.day(19.0, 334)) { copy(line = EmakiWalks.loop) }
            journal.open(now)
            assertTrue(journal.state.value.land?.places?.first()?.up != before)
            assertTrue(page !in journal.pages)
        }
    }

    /** The moon before gets its sky then, and the trail goes around it. */
    @Test
    fun `a page whose trail bends is not shown`() = test { journal ->
        val land = checkNotNull(journal.state.value.land)
        val page = (land.places.last().up / InkPage.HEIGHT).toInt()
        journal.show(page..page)
        until { page in journal.pages }
        fakes.whilePainting = { Thread.sleep(300) }
        fakes.walks += EmakiWalks.walk(EmakiWalks.day(3.0, 335)) { copy(line = EmakiWalks.loop) }
        journal.open(EmakiWalks.day(4.0, 335))
        val now = checkNotNull(journal.state.value.land)
        val bent = (0 until land.pageCount).filter { now.page(it, InkPaper.LIGHT).passes != land.page(it, InkPaper.LIGHT).passes }
        assertTrue(bent.isNotEmpty())
        assertEquals(emptyList<Int>(), bent.filter { it in journal.pages })
    }

    @Test
    fun `the page that is seen is painted again first`() = test { journal ->
        val last = journal.count - 1
        journal.show(last..last)
        until { files.size == last + 1 }
        val painted = fakes.pages.size
        fakes.walks += (16..19).map { day -> EmakiWalks.walk(EmakiWalks.day(day.toDouble(), 334)) { copy(line = EmakiWalks.loop) } }
        journal.open(now)
        assertTrue(journal.count > last + 1)
        assertTrue("as it was", last in journal.pages)
        until { fakes.pages.size > painted }
        assertEquals(last, fakes.pages[painted])
    }

    @Test
    fun `larger words take every page away`() = test { journal ->
        val last = journal.count - 1
        journal.show(last..last)
        until { journal.pages.size == 3 }
        fakes.whilePainting = { Thread.sleep(300) }
        journal.use(InkPaper.LIGHT, stretch = 1.5)
        assertEquals(emptySet<Int>(), journal.pages)
        delay(100)
        assertEquals("nor do they come back from the shelf", emptySet<Int>(), journal.pages)
    }

    /** Hundreds of photos take a while, and nobody may wait for them. What was seen is kept when the Journal is left. */
    @Test
    fun `photos are looked at a few at a time and remembered`() = runBlocking {
        fakes.photos = fakes.walks.indices.associate { "$it" to true }
        fakes.walks = fakes.walks.mapIndexed { index, walk -> walk.copy(photos = listOf("deleted", "$index")) }
        val studio = fakes.studio()
        val roll = studio.open(now)
        var looked = checkNotNull(studio.flowers(roll, 0))
        assertEquals("the first that is still there, and only a few", EmakiStudio.PHOTOS_AT_ONCE, looked.found.size)
        assertEquals("kept at once", EmakiStudio.PHOTOS_AT_ONCE, fakes.shelf.colors().size)
        val found = looked.found.toMutableMap()
        while (true) {
            looked = checkNotNull(studio.flowers(roll, looked.next ?: break))
            found += looked.found
        }
        assertEquals(fakes.walks.size, found.size)
    }

    @Test
    fun `nothing is painted before the screen says what it shows`() = test { journal ->
        val last = journal.count - 1
        delay(100)
        assertEquals(emptyList<Int>(), fakes.pages.toList())
        journal.show(last..last)
        until { fakes.pages.isNotEmpty() }
        assertEquals(last, fakes.pages.first())
    }

    @Test
    fun `pages on screen are ready with two on each side`() = test { journal ->
        val last = journal.count - 1
        assertTrue(last > 4)
        journal.show(last..last)
        until { journal.pages == setOf(last, last - 1, last - 2) }
        journal.show(last - 3..last - 3)
        until { journal.pages == (last - 5..last - 1).toSet() }
    }

    @Test
    fun `the rest is painted while nobody waits and only once`() = test { journal ->
        journal.show(journal.count - 1 until journal.count)
        until { files.size == journal.count }
        assertEquals((journal.count - 1 downTo 0).toList(), fakes.pages.toList())
    }

    @Test
    fun `a new walk repaints only what it changed`() = test { journal ->
        val count = journal.count
        journal.show(count - 1 until count)
        until { files.size == count }
        val before = files.toSet()
        fakes.walks += EmakiWalks.walk(EmakiWalks.day(12.0, 334)) { copy(line = EmakiWalks.loop) }
        journal.open(now)
        until { files.size == journal.count && files.toSet() != before }
        assertTrue(before.intersect(files.toSet()).size >= count - 2)
    }

    /** Two readings can overlap, as when walks are imported while the Journal opens. */
    @Test
    fun `an older reading never replaces a newer one`() = test { journal ->
        val all = fakes.walks
        fakes.walks = all.take(3)
        fakes.readingTimes = mapOf(2 to 300L)
        coroutineScope {
            launch { journal.open(now) }
            until { fakes.readings == 2 }
            fakes.walks = all
            journal.open(now)
        }
        assertEquals(all.size, journal.state.value.land?.places?.size)
    }

    /** At a start the walks are asked for more than once, and nobody may wait for the last answer. */
    @Test
    fun `the first answer is shown already`() = test { journal ->
        val before = journal.state.value.land
        fakes.walks += EmakiWalks.walk(EmakiWalks.day(12.0, 334)) { copy(line = EmakiWalks.loop) }
        fakes.readingTimes = mapOf(3 to 1_000L)
        coroutineScope {
            val first = launch { journal.open(now) }
            val second = launch { journal.open(now) }
            until { journal.state.value.land != before }
            assertTrue("the second is still on its way", second.isActive)
            first.join()
        }
    }

    /** A page shows the shapes of routes, so none may stay behind. */
    @Test
    fun `a released walk takes every page with it`() = test { journal ->
        journal.show(0..0)
        until { files.size == journal.count }
        val gone = fakes.walks[1]
        fakes.walks = fakes.walks.map { if (it.id == gone.id) it.archived() else it }
        journal.rest()
        fakes.shelf.forget(listOf(gone.start))
        assertEquals(emptyList<String>(), files)
        until { journal.state.value.land?.places?.first { it.walk.id == gone.id }?.hasWater == false }
    }

    @Test
    fun `both themes are kept`() = test { journal ->
        journal.show(0..0)
        until { files.size == journal.count }
        journal.use(InkPaper.DARK)
        until { files.size == journal.count * 2 }
        val painted = fakes.pages.size
        journal.use(InkPaper.LIGHT)
        until { 0 in journal.pages }
        assertEquals(painted, fakes.pages.size)
    }

    /** Whoever scrolls on without a pause still gets to see the land. */
    @Test
    fun `scrolling on does not throw away the page under way`() = test { journal ->
        val last = journal.count - 1
        fakes.whilePainting = { Thread.sleep(50) }
        repeat(20) {
            journal.show(last - it % 2..last)
            delay(20)
        }
        assertTrue(journal.pages.size >= 2)
    }

    /** The home screen has the walks read on any page of the app, and in the moment it comes to the front. */
    @Test
    fun `while nobody looks it is read and not painted`() = test { journal ->
        val last = journal.count - 1
        journal.show(last..last)
        until { fakes.pages.isNotEmpty() }
        journal.rest()
        delay(100)
        val before = fakes.pages.size
        fakes.walks = fakes.walks.dropLast(1)
        journal.open(now)
        journal.use(InkPaper.DARK)
        journal.show(last - 1..last)
        delay(200)
        assertEquals(before, fakes.pages.size)
        journal.resume()
        until { fakes.pages.size > before }
    }

    @Test
    fun `it does not matter whether it is read or looked at first`() = test { journal ->
        val last = journal.count - 1
        journal.show(last..last)
        until { journal.pages.isNotEmpty() }
        journal.rest()
        fakes.walks = fakes.walks.dropLast(1)
        fakes.readingTimes = mapOf(fakes.readings + 1 to 50L)
        coroutineScope {
            launch { journal.open(now) }
            launch { journal.resume() }
        }
        until { journal.pages.containsAll(listOf(journal.count - 1, journal.count - 2)) }
    }
}
