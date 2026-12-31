// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.util.ReflectionHelpers
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudioFakes
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkWallKeeperTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var fakes: EmakiStudioFakes
    private var now: Instant = EmakiWalks.hour(12.0, day = 5, moon = 334)
    private val page = InkWallPage(1440, 3168)
    private val home get() = checkNotNull(fakes.shelf.home)

    @Before
    fun setUp() {
        fakes = EmakiStudioFakes(folder.root)
        fakes.walks = EmakiWalks.moon(334, 3) { copy(line = EmakiWalks.loop) }
    }

    /** A new one is a new process. */
    private fun keeper() = InkWallKeeper(fakes.shelf, fakes.studio(), { now }, { ZoneOffset.UTC as ZoneId })

    @Test
    fun `it is painted once and in one piece`() = runBlocking {
        val keeper = keeper()
        val painting = checkNotNull(keeper.painting(page, InkPaper.LIGHT, "walks", null))
        assertEquals(1000 to page.tall, painting.image.width to painting.image.height)
        assertEquals(listOf(0, 1), fakes.windows.map { it.second })
        assertFalse("nobody chooses anything here", fakes.windows.first().first.room.hasChoices)
        assertNull("nothing has changed", keeper.painting(page, InkPaper.LIGHT, "walks", painting))
        assertEquals(2, fakes.windows.size)
        assertEquals("and the walks were read once", 1, fakes.readings)
    }

    @Test
    fun `another light, another paper and another walk are other paintings`() = runBlocking {
        val keeper = keeper()
        var shown = checkNotNull(keeper.painting(page, InkPaper.LIGHT, 1, null))
        now = EmakiWalks.hour(20.0, day = 5, moon = 334)
        shown = checkNotNull(keeper.painting(page, InkPaper.LIGHT, 1, shown))
        shown = checkNotNull(keeper.painting(page, InkPaper.DARK, 1, shown))
        assertEquals("the walks have not changed", 1, fakes.readings)
        fakes.walks += EmakiWalks.walk(now.minusSeconds(7200)) { copy(line = EmakiWalks.loop, km = 12.0) }
        shown = checkNotNull(keeper.painting(page, InkPaper.DARK, 2, shown))
        assertEquals(12.0, shown.land.water?.km)
        assertEquals(8, fakes.windows.size)
    }

    @Test
    fun `a new process has it without painting`() = runBlocking {
        val painting = checkNotNull(keeper().painting(page, InkPaper.LIGHT, 1, null))
        val keeper = keeper()
        val kept = checkNotNull(keeper.kept(page))
        assertEquals(painting.today, kept.today)
        assertEquals(painting.land, kept.land)
        assertEquals(page.tall, kept.image.height)
        assertNull("and it is still right", keeper.painting(page, InkPaper.LIGHT, 1, kept))
        assertEquals(2, fakes.windows.size)
    }

    @Test
    fun `there is one on disk for each of two screens`() = runBlocking {
        val keeper = keeper()
        for (high in listOf(1440, 2400, 3168)) {
            keeper.painting(InkWallPage(1440, high), InkPaper.LIGHT, 1, null)
            delay(5)
        }
        assertEquals(2, checkNotNull(home.wall(0).parentFile).list()?.size)
        assertNotNull(keeper.kept(page))
        assertNull(keeper.kept(InkWallPage(1440, 1440)))
    }

    @Test
    fun `a file that is not one is no picture`() = runBlocking {
        home.keepWall(byteArrayOf(127, 1, 1, 1, 5), page.tall)
        assertNull(keeper().kept(page))
        home.keepWall(byteArrayOf(), page.tall)
        assertNull(keeper().kept(page))
    }

    @Test
    fun `a walk that is forgotten takes it along at once`() = runBlocking {
        val keeper = keeper()
        val painting = checkNotNull(keeper.painting(page, InkPaper.LIGHT, 1, null))
        fakes.shelf.forget(listOf(now))
        assertFalse(home.wall(page.tall).exists())
        assertTrue(keeper.isForgotten(painting))
        assertNotNull("the same land without it is another painting", keeper.painting(page, InkPaper.LIGHT, 1, painting))
        assertEquals(2, fakes.readings)
    }

    @Test
    fun `a walk that is forgotten in the middle of the painting leaves nothing`() = runBlocking {
        fakes.whilePainting = { if (fakes.windows.size == 2) fakes.shelf.forget(listOf(now)) }
        assertNull(keeper().painting(page, InkPaper.LIGHT, 1, null))
        assertFalse(home.wall(page.tall).exists())
    }

    @Test
    fun `during a walk nothing is painted, and after it all is`() = runBlocking {
        fakes.resting.value = true
        val keeper = keeper()
        val painting = async(start = CoroutineStart.UNDISPATCHED) { keeper.painting(page, InkPaper.LIGHT, 1, null) }
        delay(200)
        assertEquals(0, fakes.windows.size)
        fakes.resting.value = false
        assertNotNull(withTimeout(30_000) { painting.await() })
    }

    @Test
    fun `walks that cannot be read never take the place of a land that is there`() = runBlocking {
        fakes.whileReading = { error("no database") }
        val bare = checkNotNull(keeper().painting(page, InkPaper.LIGHT, 1, null))
        assertNull(bare.land.water)
        assertFalse("and it is not kept", home.wall(page.tall).exists())
        assertNull(keeper().painting(page, InkPaper.LIGHT, 1, bare))
    }

    @Test
    fun `the walker is painted once and outlives a forgotten walk`() = runBlocking {
        val first = checkNotNull(keeper().figures(InkPaper.LIGHT, isNight = false))
        val files = home.steps("light", isNight = false)
        val at = files.lastModified()
        fakes.shelf.forget(listOf(now))
        val again = checkNotNull(keeper().figures(InkPaper.LIGHT, isNight = false))
        assertEquals(at, File(files.path).lastModified())
        assertEquals(InkWalker.STEPS, again.steps.size)
        assertTrue("the same picture", first.steps[3].sameAs(again.steps[3]))
        assertTrue(first.sitting.sameAs(again.sitting))
        assertTrue("and the moon that lies on the lake", first.reflection.sameAs(again.reflection))
        assertTrue(home.reflection.exists())
    }

    /** Many look at the home screen for a second, and one painting takes several. */
    @Test
    fun `short looks add up to a painting`() = runBlocking {
        val keeper = keeper()
        fakes.whilePainting = { Thread.sleep(150) }
        val look = launch { keeper.painting(page, InkPaper.LIGHT, 1, null) }
        withTimeout(30_000) { while (fakes.windows.size < 2) delay(1) }
        look.cancelAndJoin()
        assertNotNull(keeper.painting(page, InkPaper.LIGHT, 1, null))
        assertEquals("the first window is not painted again", listOf(0, 1, 1), fakes.windows.map { it.second })
    }

    @Test
    fun `what was begun for another light or before a walk was forgotten is no help`() = runBlocking {
        val keeper = keeper()
        suspend fun begin() {
            val look = launch { keeper.painting(page, InkPaper.LIGHT, 1, null) }
            val before = fakes.windows.size
            withTimeout(30_000) { while (fakes.windows.size < before + 2) delay(1) }
            look.cancelAndJoin()
            fakes.windows.clear()
        }
        fakes.whilePainting = { Thread.sleep(100) }
        begin()
        now = EmakiWalks.hour(21.0, day = 5, moon = 334)
        keeper.painting(page, InkPaper.LIGHT, 1, null)
        assertEquals(listOf(0, 1), fakes.windows.map { it.second })
        now = EmakiWalks.hour(12.0, day = 5, moon = 334)
        begin()
        fakes.shelf.forget(listOf(now))
        keeper.painting(page, InkPaper.LIGHT, 1, null)
        assertEquals(listOf(0, 1), fakes.windows.map { it.second })
    }

    @Test
    fun `two who wait for the same get it from one painting`() = runBlocking {
        val keeper = keeper()
        fakes.whilePainting = { Thread.sleep(50) }
        val both = List(2) { async { keeper.painting(page, InkPaper.LIGHT, 1, null) } }.awaitAll()
        assertEquals(2, fakes.windows.size)
        assertEquals(both[0]?.today, both[1]?.today)
    }

    @Test
    fun `it keeps no route of a walk that is gone`() = runBlocking {
        val keeper = keeper()
        val following = launch { keeper.follow() }
        keeper.painting(page, InkPaper.LIGHT, 1, null)
        fun read() = ReflectionHelpers.getField<Any?>(keeper, "read")
        assertNotNull(read())
        fakes.shelf.forget(listOf(now))
        withTimeout(30_000) { while (read() != null) delay(1) }
        following.cancel()
    }
}
