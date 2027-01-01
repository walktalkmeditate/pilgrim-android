// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.app.Application
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
import org.walktalkmeditate.pilgrim.core.ink.InkBranch

/** `UnitTests/Emaki/EmakiStudioTests.swift:4@6b112a5` */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EmakiStudioTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var fakes: EmakiStudioFakes
    private val now = EmakiWalks.day(5.0, moon = 331)

    @Before
    fun setUp() {
        fakes = EmakiStudioFakes(folder.root)
        fakes.walks = EmakiWalks.moon(330, 3) { index -> copy(line = if (index == 0) EmakiWalks.loop else EmakiWalks.line) } +
            EmakiWalks.walk(EmakiWalks.hour(12.0, day = 2, moon = 331))
    }

    private suspend fun EmakiStudio.painting(roll: EmakiRoll, moon: Int = 330) = painting(checkNotNull(roll.leaf(moon)), roll)

    private suspend fun openAndPaint(studio: EmakiStudio = fakes.studio()) = studio.painting(studio.open(now))

    private fun change(index: Int, change: EmakiWalk.() -> EmakiWalk) {
        fakes.walks = fakes.walks.mapIndexed { at, walk -> if (at == index) walk.change() else walk }
    }

    private suspend fun isCancelled(work: suspend () -> Unit) = try {
        work()
        false
    } catch (_: CancellationException) {
        true
    }

    @Test
    fun `without memory there is no branch and no crash`() = runBlocking {
        val studio = fakes.studio()
        assertNotNull(studio.branch(InkBranch.Season.WINTER, isNight = false))
        fakes.paintBranch = { throw OutOfMemoryError() }
        assertNull(studio.branch(InkBranch.Season.WINTER, isNight = false))
    }

    @Test
    fun `opening decides every moon and writes down the one that has ended`() = runBlocking {
        val roll = fakes.studio().open(now)
        assertEquals(listOf(330, 331), roll.book.leaves.map { it.moon })
        assertEquals(setOf(330), fakes.shelf.ledger().entries.keys)
    }

    @Test
    fun `opening again sees new walks and remembers the others`() = runBlocking {
        val studio = fakes.studio()
        studio.open(now)
        fakes.walks += EmakiWalks.walk(EmakiWalks.hour(12.0, day = 3, moon = 331))
        assertEquals(2, studio.open(now).leaf(331)?.range?.count())
        assertEquals(listOf(0, 4), fakes.known)
    }

    /** The Journal was empty after every start, for as long as it took to read every point of every walk. */
    @Test
    fun `after another start no route is read again`() = runBlocking {
        val before = fakes.studio().open(now).book.walks
        assertEquals(before.map { it.id }.toSet(), fakes.shelf.routes().keys)
        fakes.walks += EmakiWalks.walk(EmakiWalks.hour(12.0, day = 3, moon = 331))
        fakes.studio().open(now)
        assertEquals(listOf(0, 4), fakes.known)
        assertEquals("and the new one is there the next time", 5, fakes.shelf.routes().size)
    }

    /** Hundreds of routes take a while the first time, and few people stay on one screen that long. */
    @Test
    fun `an interrupted reading goes on where it stopped`() = runBlocking {
        val studio = fakes.studio()
        fakes.interruption = 3
        assertTrue(isCancelled { studio.open(now) })
        fakes.interruption = null
        studio.open(now)
        assertEquals(listOf(0, 3), fakes.known)
        assertEquals(4, fakes.shelf.routes().size)
    }

    @Test
    fun `a reading interrupted by archiving remembers nothing`() = runBlocking {
        val studio = fakes.studio()
        fakes.interruption = 3
        fakes.whileReading = { fakes.shelf.forget(listOf(fakes.walks[0].start)) }
        assertTrue(isCancelled { studio.open(now) })
        fakes.interruption = null
        fakes.whileReading = {}
        studio.open(now)
        assertEquals("they may hold the route that was taken away", listOf(0, 0), fakes.known)
    }

    /** The walks were read before the archiving, and still hold the route that was taken away. */
    @Test
    fun `a walk archived while reading is read again`() = runBlocking {
        val gone = fakes.walks[0]
        fakes.whileReading = {
            if (fakes.readings == 1) {
                change(0) { archived() }
                fakes.shelf.forget(listOf(gone.start))
            }
        }
        val roll = fakes.studio().open(now)
        assertEquals(2, fakes.readings)
        assertEquals(listOf(gone.id), roll.book.walks.filter { it.isReleased }.map { it.id })
        assertEquals(fakes.shelf.edition, roll.edition)
        assertEquals("nothing remembered from before", listOf(0, 0), fakes.known)
    }

    @Test
    fun `the place of a walk is its moon and its part`() = runBlocking {
        change(1) { archived() }
        val roll = fakes.studio().open(now)
        val places = fakes.walks.map { roll.place(it.id) }
        assertEquals(listOf(330, 330, 330, 331), places.map { it?.leaf?.moon })
        assertEquals(
            listOf(EmakiOwner.Walk(0), EmakiOwner.Released(0), EmakiOwner.Walk(1), EmakiOwner.Walk(0)), places.map { it?.owner },
        )
        assertEquals("and back again", fakes.walks.map { it.id }, places.map { it?.let { roll.walk(it.leaf, it.owner) }?.id })
        assertNull(roll.place("nobody"))
    }

    @Test
    fun `a painted moon is not painted again`() = runBlocking {
        openAndPaint()
        assertNotNull(openAndPaint())
        assertEquals(1, fakes.painted.size)
    }

    @Test
    fun `a mark given later paints again`() = runBlocking {
        val studio = fakes.studio()
        openAndPaint(studio)
        change(0) { copy(mark = EmakiMark.EXTRAORDINARY) }
        openAndPaint(studio)
        assertEquals(listOf(null, EmakiMark.EXTRAORDINARY), fakes.painted.map { it.month.walks[0].mark })
        assertEquals(1, fakes.files.pictures.size)
    }

    @Test
    fun `a walk archived while painting leaves no picture`() = runBlocking {
        val studio = fakes.studio()
        val roll = studio.open(now)
        fakes.whilePainting = { fakes.shelf.forget(listOf(fakes.walks[0].start)) }
        assertNull("it still holds the route", studio.painting(roll))
        assertEquals(1 to emptyList<String>(), fakes.painted.size to fakes.files.pictures)
        assertNull("from a roll that still has the walk", studio.painting(roll))
        assertEquals(1, fakes.painted.size)
    }

    @Test
    fun `a photo that cannot be read keeps its colors and a deleted one loses them`() = runBlocking {
        change(0) { copy(photos = listOf("a", "b")) }
        fakes.photos = mapOf("a" to true, "b" to true)
        openAndPaint()
        fakes.photos = mapOf("a" to false)
        openAndPaint()
        assertEquals(listOf(2, 1), fakes.painted.map { it.month.walks[0].photos.size })
        assertEquals("no trace of the deleted one", setOf("a"), fakes.shelf.colors().keys)
    }

    /** Permission can come back. */
    @Test
    fun `photos hidden for a while keep their colors`() = runBlocking {
        change(0) { copy(photos = listOf("a")) }
        fakes.photos = mapOf("a" to true)
        val studio = fakes.studio()
        openAndPaint(studio)
        fakes.photos = mapOf("a" to false)
        fakes.seesPhotos = false
        openAndPaint(studio)
        fakes.seesPhotos = true
        assertNotNull(openAndPaint(studio))
        assertEquals(setOf("a"), fakes.shelf.colors().keys)
        assertEquals(listOf(1, 0, 1), fakes.painted.map { it.month.walks[0].photos.size })
    }

    @Test
    fun `a photo taken off a walk leaves no colors behind`() = runBlocking {
        change(0) { copy(photos = listOf("a")) }
        fakes.photos = mapOf("a" to true)
        val studio = fakes.studio()
        openAndPaint(studio)
        assertEquals(setOf("a"), fakes.shelf.colors().keys)
        change(0) { copy(photos = emptyList()) }
        openAndPaint(studio)
        assertEquals(emptySet<String>(), fakes.shelf.colors().keys)
    }

    @Test
    fun `nothing is read or painted during a walk and what was asked for comes after it`() = runBlocking {
        val studio = fakes.studio()
        val roll = studio.open(now)
        fakes.resting.value = true
        assertNull(withTimeoutOrNull(200) { studio.open(now) })
        assertNull(withTimeoutOrNull(200) { studio.painting(roll) })
        assertEquals(1 to 0, fakes.readings to fakes.painted.size)
        val waiting = async { studio.painting(roll) }
        fakes.resting.value = false
        assertNotNull(withTimeout(5_000) { waiting.await() })
    }

    @Test
    fun `a walk beginning while painting stops it, and it is painted after the walk`() = runBlocking {
        val studio = fakes.studio()
        val roll = studio.open(now)
        fakes.whilePainting = { fakes.resting.value = true }
        assertNull(withTimeoutOrNull(300) { studio.painting(roll) })
        assertEquals(1 to emptyList<String>(), fakes.painted.size to fakes.files.pictures)
        fakes.whilePainting = {}
        fakes.resting.value = false
        assertNotNull(studio.painting(roll))
    }

    @Test
    fun `a walk beginning while reading keeps what was read`() = runBlocking {
        val studio = fakes.studio()
        fakes.interruption = 2
        fakes.whileReading = { fakes.resting.value = true }
        assertNull(withTimeoutOrNull(300) { studio.open(now) })
        fakes.interruption = null
        fakes.whileReading = {}
        fakes.resting.value = false
        studio.open(now)
        assertEquals("stopped at the first one", listOf(0, 1), fakes.known)
    }

    @Test
    fun `painting stays off the thread that asks`() = runBlocking {
        val asking = Thread.currentThread()
        var painting: Thread? = null
        fakes.whilePainting = { painting = Thread.currentThread() }
        openAndPaint()
        assertTrue(painting != null && painting !== asking)
    }
}
