// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.wallpaper

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkToday
import org.walktalkmeditate.pilgrim.core.ink.InkWallKeeper
import org.walktalkmeditate.pilgrim.core.ink.InkWallLand
import org.walktalkmeditate.pilgrim.core.ink.InkWallMotion.Behind
import org.walktalkmeditate.pilgrim.core.ink.InkWallPage

/** Counts frames, because a wallpaper that draws while nobody looks empties the battery. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkWallScreenTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var fakes: EmakiStudioFakes
    private var now: Instant = EmakiWalks.hour(12.0, day = 5, moon = 334)
    private var time = 1000.0
    private val papers = MutableStateFlow(InkPaper.LIGHT)
    private val walking = MutableStateFlow<Instant?>(null)
    private val walks = MutableStateFlow(0)

    /** A small surface that keeps count. */
    private class Glass : InkWallScreen.Glass {
        val image: Bitmap = Bitmap.createBitmap(90, 198, Bitmap.Config.ARGB_8888)
        var frames = 0
        var asked: Long? = null
        var hasSurface = true
        var colors = 0
        override fun draw(picture: (Canvas) -> Unit) {
            if (!hasSurface) return
            frames += 1
            picture(Canvas(image))
        }

        override fun ask(millis: Long) {
            check(asked == null) { "Two frames at once" }
            asked = millis
        }

        override fun rest() {
            asked = null
        }

        override fun colorsChanged() {
            colors += 1
        }
    }

    private val glass = Glass()

    /** Goes up each time all is painted and it waits for the next hour, which comes when [hours] says so. */
    private var waits = 0
    private val hours = Channel<Unit>()

    @Before
    fun setUp() {
        fakes = EmakiStudioFakes(folder.root)
        fakes.walks = EmakiWalks.moon(334, 3) { copy(line = EmakiWalks.loop) }
    }

    @After
    fun tearDown() = fakes.rest()

    private fun screen(scope: CoroutineScope) = InkWallScreen(
        InkWallKeeper(fakes.shelf, fakes.studio(), { now }, { ZoneOffset.UTC }), InkWallScreen.Sources(papers, walking, walks), scope, glass, { time }, { now }, { ZoneOffset.UTC },
        rest = {
            waits += 1
            hours.receive()
        },
    )

    private fun test(work: suspend CoroutineScope.(InkWallScreen) -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        try {
            val screen = screen(scope)
            screen.resize(90, 198)
            work(screen)
        } finally {
            scope.cancel()
        }
    }

    private suspend fun until(check: () -> Boolean) = withTimeout(30_000) { while (!check()) delay(5) }

    private fun InkWallScreen.show(
        isLocked: Boolean = false, hasSlept: Boolean = false, isStill: Boolean = false, isPlugged: Boolean = false, behind: Behind = Behind.BOTH, isPreview: Boolean = false,
    ) = show(isLocked, hasSlept, behind, isStill, isPlugged, isPreview)

    /** Lets [seconds] go by, with a frame wherever one was asked for. */
    private fun InkWallScreen.pass(seconds: Double): Int {
        val before = glass.frames
        val end = time + seconds
        while (true) {
            val after = (glass.asked ?: break).coerceAtLeast(8) / 1000.0
            if (time + after > end) break
            time += after
            glass.asked = null
            frame()
        }
        time = end
        return glass.frames - before
    }

    /** Until it is painted and nothing more is on its way. */
    private suspend fun ready(change: suspend () -> Unit) {
        val before = waits
        change()
        until { waits > before }
    }

    /** Painted, and everything has come to rest. */
    private suspend fun InkWallScreen.settled(change: InkWallScreen.() -> Unit = { show() }) {
        ready { change() }
        pass(9.0)
    }

    /** Between two seasons nothing is in the air. */
    private val clear: Instant by lazy {
        (300..400).map { EmakiWalks.hour(12.0, day = 5, moon = it) }.first {
            val land = InkWallLand.of(null, null, it, ZoneOffset.UTC)
            land.today(InkWallPage(90, 198).room, InkPaper.LIGHT, land.hour(it, ZoneOffset.UTC)).air == null
        }
    }

    private fun pixels() = IntArray(90 * 198).also { glass.image.getPixels(it, 0, 90, 0, 0, 90, 198) }

    @Test
    fun `hidden it draws nothing, whatever happens`() = test { screen ->
        screen.pass(5.0)
        screen.offset(0.3f)
        screen.touch(60f, 90f)
        screen.unlock()
        screen.frame()
        assertEquals(0, glass.frames)
        assertNull(glass.asked)
        screen.settled()
        screen.hide()
        val before = glass.frames
        screen.offset(0.9f)
        screen.plug(true)
        screen.still(true)
        papers.value = InkPaper.DARK
        walks.value += 1
        walking.value = now
        delay(200)
        screen.pass(5.0)
        assertEquals(before, glass.frames)
        assertNull(glass.asked)
        assertEquals("and paints nothing", 2, fakes.windows.size)
    }

    @Test
    fun `between the seasons all is still two seconds after waking`() = test { screen ->
        now = clear
        screen.settled()
        screen.hide()
        ready { screen.show(isLocked = false, hasSlept = true) }
        assertTrue("it moves at first", screen.pass(1.9) in 40..240)
        screen.pass(0.1)
        assertNull("no frame is asked for", glass.asked)
        assertEquals(0, screen.pass(3600.0))
    }

    @Test
    fun `eight seconds of air after waking, thirty frames a second and then none`() = test { screen ->
        screen.settled()
        screen.hide()
        ready { screen.show(isLocked = false, hasSlept = true) }
        screen.pass(2.0)
        val moving = screen.pass(1.0)
        assertTrue("$moving", moving in 28..36)
        val during = pixels()
        assertTrue(screen.pass(4.9) > 130)
        screen.pass(0.2)
        assertNull("no frame is asked for", glass.asked)
        assertEquals(0, screen.pass(3600.0))
        val after = pixels()
        assertFalse("it was seen", during.contentEquals(after))
        screen.frame()
        assertTrue("and nothing of it stays", after.contentEquals(pixels()))
    }

    @Test
    fun `it snows on the lock screen and goes on through the way down`() = test { screen ->
        screen.settled()
        screen.hide()
        ready { screen.show(isLocked = true, hasSlept = true) }
        assertTrue(screen.pass(3.0) > 80)
        screen.unlock()
        assertTrue(screen.pass(4.9) > 130)
        screen.pass(0.2)
        assertNull(glass.asked)
    }

    @Test
    fun `behind an app the air is gone at once and is not back within the minute`() = test { screen ->
        screen.settled()
        time += 100
        ready {
            screen.hide()
            screen.show()
        }
        assertTrue(screen.pass(3.0) > 80)
        screen.hide()
        assertNull(glass.asked)
        val before = glass.frames
        ready { screen.show() }
        screen.pass(9.0)
        assertTrue("${glass.frames - before}", glass.frames - before <= 2)
    }

    @Test
    fun `a touch on the water adds no frame at the end`() = test { screen ->
        screen.settled()
        screen.hide()
        ready { screen.show(isLocked = false, hasSlept = true) }
        screen.pass(3.0)
        screen.touch(63f, 80f)
        screen.pass(5.1)
        assertNull(glass.asked)
    }

    @Test
    fun `whoever is choosing it sees the air too`() = test { screen ->
        ready { screen.show(isPreview = true) }
        assertTrue(screen.pass(7.9) > 200)
        screen.pass(0.2)
        assertNull(glass.asked)
    }

    @Test
    fun `without a painting no frame is spent on the air`() = test { screen ->
        fakes.fails = true
        ready { screen.show(isLocked = true, hasSlept = true) }
        assertTrue(screen.pass(9.0) <= 1)
    }

    /** The phone was put down by day and wakes in the evening. */
    @Test
    fun `another light brings its own air, and the one before fades with its painting`() = test { screen ->
        fun air(name: String) = ReflectionHelpers.getField<Any?>(screen, name)
        screen.settled()
        val day = air("air")
        screen.hide()
        now = EmakiWalks.hour(21.0, day = 5, moon = 334)
        ready { screen.show(isLocked = false, hasSlept = true) }
        assertSame(day, air("airBefore"))
        assertNotSame(day, air("air"))
        screen.pass(1.6)
        assertNull(air("airBefore"))
    }

    @Test
    fun `closed it lets go of its small pictures`() = test { screen ->
        screen.settled()
        assertNotNull(ReflectionHelpers.getField<Any?>(screen, "air"))
        screen.close()
        assertNull(ReflectionHelpers.getField<Any?>(screen, "air"))
    }

    @Test
    fun `locked it waits without a frame, and unlocked it comes down`() = test { screen ->
        now = clear
        screen.settled { show(isLocked = true, hasSlept = true) }
        assertTrue(screen.isWaiting)
        assertEquals(0, screen.pass(600.0))
        screen.unlock()
        assertTrue(screen.pass(1.1) > 50)
        screen.pass(0.9)
        assertEquals(0, screen.pass(60.0))
    }

    @Test
    fun `saving power there is no movement at all`() = test { screen ->
        screen.settled { show(isStill = true) }
        screen.hide()
        glass.frames = 0
        ready {
            screen.show(isLocked = true, hasSlept = true, isStill = true)
            assertEquals(1, glass.frames)
        }
        screen.pass(5.0)
        screen.unlock()
        assertEquals("one picture for the land", 1, screen.pass(5.0))
        screen.offset(0.1f)
        screen.offset(0.9f)
        assertEquals(0, screen.pass(5.0))
        now = EmakiWalks.hour(20.0, day = 5, moon = 334)
        ready { papers.value = InkPaper.DARK }
        assertTrue("another hour is another picture and no more", screen.pass(5.0) in 0..2)
    }

    @Test
    fun `it stops at once when the power runs low`() = test { screen ->
        screen.settled()
        screen.touch(63f, 80f)
        screen.still(true)
        assertEquals(1, screen.pass(5.0))
    }

    @Test
    fun `a swipe draws one frame and not one for every message`() = test { screen ->
        screen.settled()
        repeat(5) { screen.offset(0.5f + it * 0.01f) }
        assertEquals(1, screen.pass(1.0))
        screen.offset(0.54f)
        assertEquals("nothing has moved", 0, screen.pass(1.0))
        screen.offset(Float.NaN)
    }

    @Test
    fun `a touch on the water sends out a ring and one beside it does not`() = test { screen ->
        screen.settled()
        val page = InkWallPage(90, 198)
        val today = InkToday(
            InkPaper.LIGHT, org.walktalkmeditate.pilgrim.domain.WalkMode.Wander, page.room, 1.0, 40.0, InkToday.Moon(0.0, true), null, emptyList(), 0.0, emptyList(),
        )
        val x = ((InkToday.WATER_X - InkWallPage.SIDE) * page.unit).toFloat()
        val y = ((today.waterY - page.top(1.0)) * page.unit).toFloat()
        screen.touch(x, y - 60)
        assertEquals(1, screen.pass(5.0))
        screen.touch(x, y)
        assertTrue(screen.pass(3.0) > 60)
        screen.pass(0.1)
        assertEquals(0, screen.pass(60.0))
    }

    @Test
    fun `plugged in after dark a light comes up, and by day none`() = test { screen ->
        screen.settled()
        screen.plug(true)
        assertEquals(1, screen.pass(5.0))
        screen.hide()
        now = EmakiWalks.hour(21.0, day = 5, moon = 334)
        screen.settled { show(isPlugged = false) }
        screen.plug(true)
        assertTrue(screen.pass(0.9) > 10)
        assertEquals(0, screen.pass(60.0))
    }

    @Test
    fun `sitting by the water after dark nobody has steps to take`() = test { screen ->
        now = clear.plusSeconds(9 * 3600)
        screen.settled()
        screen.hide()
        time += 3600
        ready { screen.show() }
        assertTrue(screen.pass(5.0) <= 1)
    }

    /** The brightest of what is on the lake, where the painting itself is all of one color. */
    private fun brightestOnTheLake(): Int {
        val page = InkWallPage(90, 198)
        val y = ((page.room.stand - 262 - page.top(1.0)) * page.unit).toInt()
        return (y - 4..y + 4).flatMap { row -> (50..75).map { Color.blue(glass.image.getPixel(it, row)) } }.max()
    }

    @Test
    fun `the full moon lies on the lake and asks for no frame`() = test { screen ->
        now = EmakiWalks.hour(21.0, day = 5, moon = 334)
        screen.settled()
        val without = brightestOnTheLake()
        screen.hide()
        now = EmakiWalks.hour(21.0, day = 15, moon = 334)
        screen.settled()
        assertTrue("$without ${brightestOnTheLake()}", brightestOnTheLake() > without + 60)
        assertNull(glass.asked)
        assertEquals(0, screen.pass(3600.0))
        screen.hide()
        now = EmakiWalks.hour(12.0, day = 16, moon = 334)
        screen.settled()
        assertEquals("by day it is gone", without, brightestOnTheLake())
    }

    @Test
    fun `an hour that passes before somebody's eyes is a few frames`() = test { screen ->
        screen.settled()
        assertEquals(0, screen.pass(3000.0))
        now = now.plusSeconds(3600)
        ready { hours.send(Unit) }
        assertTrue(screen.pass(1.9) > 20)
        screen.pass(0.1)
        assertEquals(0, screen.pass(3000.0))
        assertEquals("the light is the same", 2, fakes.windows.size)
    }

    @Test
    fun `during a walk it is not painted again, and the picture stays`() = test { screen ->
        screen.settled()
        fakes.resting.value = true
        walking.value = now
        delay(100)
        screen.pass(1.0)
        papers.value = InkPaper.DARK
        delay(300)
        assertEquals(2, fakes.windows.size)
        assertNotNull(screen.colors)
        walking.value = null
        fakes.resting.value = false
        until { fakes.windows.size == 4 }
    }

    @Test
    fun `a walk that is forgotten is gone before the next frame`() = test { screen ->
        screen.settled()
        screen.hide()
        val water = glass.image.getPixel(45, 100)
        fakes.shelf.forget(listOf(now))
        screen.show()
        assertFalse("only paper", water == glass.image.getPixel(45, 100))
        assertNull(screen.colors)
        until { screen.colors != null }
    }

    @Test
    fun `hidden it lets go of a walk that is forgotten at once`() = test { screen ->
        screen.settled()
        screen.hide()
        val before = glass.frames
        assertNotNull(ReflectionHelpers.getField<Any?>(screen, "shown"))
        fakes.shelf.forget(listOf(now))
        until { ReflectionHelpers.getField<Any?>(screen, "shown") == null }
        assertNull(screen.colors)
        assertNull(ReflectionHelpers.getField<Any?>(screen, "day"))
        assertEquals("and draws nothing", before, glass.frames)
        assertNull(glass.asked)
    }

    @Test
    fun `hidden in the middle of a painting it stops painting`() = test { screen ->
        fakes.whilePainting = { Thread.sleep(200) }
        screen.show()
        until { fakes.windows.size == 1 }
        screen.hide()
        delay(700)
        assertEquals(1, fakes.windows.size)
        assertNull(screen.colors)
        screen.show()
        until { screen.colors != null }
    }

    @Test
    fun `the preview and the wallpaper are there together`() = test { screen ->
        val other = Glass()
        val scope = CoroutineScope(coroutineContext + Job())
        val preview = InkWallScreen(InkWallKeeper(fakes.shelf, fakes.studio(), { now }, { ZoneOffset.UTC }), InkWallScreen.Sources(papers, walking, walks), scope, other, { time }, { now }, { ZoneOffset.UTC })
        preview.resize(90, 198)
        screen.show()
        preview.show(isPreview = true)
        until { screen.colors != null && preview.colors != null }
        preview.close()
        assertNull(preview.colors)
        assertNotNull(screen.colors)
        scope.cancel()
    }

    @Test
    fun `without a surface nothing is drawn, and with another shape it is painted again`() = test { screen ->
        glass.hasSurface = false
        screen.show()
        until { screen.colors != null }
        assertEquals(0, glass.frames)
        glass.hasSurface = true
        val before = fakes.windows.size
        screen.resize(198, 90)
        until { fakes.windows.size > before }
        assertTrue(glass.asked != null)
    }

    @Test
    fun `the phone hears of its colors once for each painting`() = test { screen ->
        screen.settled()
        screen.hide()
        ready { screen.show() }
        assertEquals(1, glass.colors)
    }
}
