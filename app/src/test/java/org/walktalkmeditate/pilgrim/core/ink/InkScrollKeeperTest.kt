// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import android.graphics.Bitmap
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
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
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf.Picture
import org.walktalkmeditate.pilgrim.core.ink.InkScrollShelf.Pose
import org.walktalkmeditate.pilgrim.core.ink.InkTile.Kind
import org.walktalkmeditate.pilgrim.domain.LocationPoint
import org.walktalkmeditate.pilgrim.domain.WalkMode

/** `UnitTests/Ink/InkTileKeeperTests.swift`, for both halves: who orders the pictures, and who paints them. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InkScrollKeeperTest {
    @get:Rule val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var shelf: InkScrollShelf
    private val painted = mutableListOf<InkScrollScene>()
    private val orders = mutableListOf<InkScrollOrder>()
    private var now = Instant.parse("2026-06-20T12:00:00Z")
    private var isSaving = false
    private var lastPlace: InkHomeKeeper.Place? = null
    private val place = LocationPoint(timestamp = 0, latitude = 43.0, longitude = 0.0)

    @Before
    fun setUp() {
        shelf = InkScrollShelf(folder.root.resolve("scroll"))
        shelf.show(InkScrollShelf.Look(InkPaper.LIGHT, InkPaper.DARK))
        // The figures are not what is tested here, and they take their time.
        for (isNight in listOf(false, true)) {
            for (paper in InkPaper.entries) for (pose in Pose.entries) shelf.keep(byteArrayOf(1), shelf.pose(pose, paper, isNight))
            for (visitor in InkTile.Visitor.entries) shelf.keep(byteArrayOf(1), shelf.visitor(visitor, isNight))
        }
    }

    @After
    fun tearDown() = scope.cancel()

    private val brush by lazy {
        InkScrollBrush(shelf, scope, isSaving = { isSaving }, isDark = { false }, isSouthern = { false }, now = { now }) { scene, _ ->
            painted += scene
            Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        }
    }

    private fun keeper(walk: Long = WALK, mode: WalkMode = WalkMode.Wander) = InkScrollKeeper(walk, mode, shelf, order = { orders += it }, now = { now }, zone = ZoneOffset.UTC, lastPlace = { lastPlace })

    private fun InkScrollKeeper.next(meters: Int, isMeditating: Boolean = false) = next(meters.toDouble(), isMeditating, isSpeaking = false, seek = null, honor = null, place = place)

    private fun paint() = runBlocking {
        orders.forEach { brush.order(it).join() }
        orders.clear()
    }

    private fun isThere(kind: Kind, light: InkHomeLight, paper: InkPaper = InkPaper.LIGHT, walk: Long = WALK, isMisty: Boolean = false) =
        shelf.scene(Picture(kind, isMisty), paper, light, walk).exists()

    @Test
    fun `everything a walk may need is ordered when it begins`() {
        keeper(mode = WalkMode.Seek).next(0)
        paint()
        for (paper in listOf(InkPaper.LIGHT, InkPaper.DARK)) for (kind in Kind.entries - Kind.GATE) assertTrue("$kind $paper", isThere(kind, InkHomeLight.NOON, paper))
        assertTrue(isThere(Kind.CLEARING, InkHomeLight.NOON, isMisty = true))
        assertFalse("nobody walks through a gate on a Seek", isThere(Kind.GATE, InkHomeLight.NOON))
    }

    @Test
    fun `when the light changes the scene and the next one are painted in it`() {
        val keeper = keeper()
        keeper.next(100)
        paint()
        val before = painted.size
        now += Duration.ofMinutes(1)
        keeper.next(200)
        assertEquals("nothing is ordered twice", emptyList<InkScrollOrder>(), orders)
        now += Duration.ofHours(11)
        val tile = keeper.next(1300)
        val kinds = orders.single().pictures.map { it.kind }
        assertEquals("what is seen soon comes first", listOf(tile.scene.kind, tile.coming.kind, Kind.WATER, Kind.HOME).distinct(), kinds.take(4).let { first -> if (Kind.WATER in listOf(tile.scene.kind, tile.coming.kind)) first.take(3) else first })
        paint()
        assertEquals(InkHomeLight.NIGHT, tile.light)
        for (kind in ORDINARY) assertTrue("$kind", isThere(kind, InkHomeLight.NIGHT))
        assertEquals("all of the walk again", before, painted.size - before)
    }

    @Test
    fun `in every light a Seek has its clearing and an Honor walk its gate`() {
        for ((mode, own) in listOf(WalkMode.Seek to listOf(Picture(Kind.CLEARING), Picture(Kind.CLEARING, isMisty = true)), WalkMode.Honor to listOf(Picture(Kind.GATE)))) {
            val keeper = keeper(mode = mode)
            repeat(3) {
                orders.clear()
                keeper.next(100)
                assertEquals(ORDINARY.map { Picture(it) }.toSet() + own, orders.single().pictures.toSet())
                now += Duration.ofHours(8)
            }
        }
    }

    @Test
    fun `until the first fix the sun is that of the last walk`() {
        now = Instant.parse("2026-06-20T19:15:00Z")
        fun light() = keeper().next(0.0, isMeditating = false, isSpeaking = false, seek = null, honor = null, place = null).light
        assertEquals("by the clock alone it would be dark", InkHomeLight.LATE, light())
        assertNull(orders.last().isSouthern)
        lastPlace = InkHomeKeeper.Place(43.0, 0.0)
        assertEquals(keeper().next(0).light, light())
        assertTrue(light() in listOf(InkHomeLight.LOW, InkHomeLight.DUSK))
        assertEquals("and so is the half of the earth", false, orders.last().isSouthern)
    }

    @Test
    fun `an order that may not be painted now does not stop the one before`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val begun = CompletableDeferred<Unit>()
        val brush = InkScrollBrush(shelf, scope, isSaving = { isSaving }, isDark = { false }, isSouthern = { false }, now = { now }) { scene, isWanted ->
            begun.complete(Unit)
            runBlocking { gate.await() }
            painted += scene
            if (isWanted()) Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888) else null
        }
        val one = brush.order(InkScrollOrder(WALK, InkHomeLight.NOON, false, listOf(Picture(Kind.HOME))))
        begun.await()
        isSaving = true
        val two = brush.order(InkScrollOrder(WALK, InkHomeLight.LOW, false, listOf(Picture(Kind.TREE))))
        gate.complete(Unit)
        joinAll(one, two)
        assertTrue(isThere(Kind.HOME, InkHomeLight.NOON))
        assertFalse(isThere(Kind.TREE, InkHomeLight.LOW))
    }

    // The settings

    /** What was read last is not known yet when the process begins. */
    @Test
    fun `what the settings say for a moment is not written down`() = runTest {
        val real = InkScrollShelf.Look(InkPaper.CONSTELLATION, InkPaper.CONSTELLATION, isImperial = true)
        val looks = MutableStateFlow<InkScrollShelf.Look?>(null)
        val following = backgroundScope.launch { shelf.follow(looks) }
        runCurrent()
        looks.value = InkScrollShelf.Look(InkPaper.LIGHT, InkPaper.LIGHT)
        advanceTimeBy(100)
        looks.value = real
        runCurrent()
        assertEquals("as it was before", InkScrollShelf.Look(InkPaper.LIGHT, InkPaper.DARK), shelf.look)
        advanceTimeBy(1000)
        assertEquals(real, shelf.look)
        looks.value = null
        advanceTimeBy(1000)
        assertFalse(shelf.isOn)
        following.cancel()
    }

    @Test
    fun `with nobody looking and a low battery the light it was painted in stays`() {
        val keeper = keeper()
        keeper.next(100)
        paint()
        isSaving = true
        now += Duration.ofHours(11)
        val before = painted.size
        val tile = keeper.next(300)
        paint()
        assertEquals(before, painted.size)
        assertEquals(InkHomeLight.NOON, shelf.painted(Picture(tile.scene.kind), InkPaper.LIGHT, tile.light, WALK))
        assertNotNull(InkScrollPicture.of(tile, WALK, shelf, isDark = false))
    }

    @Test
    fun `an order that nobody filled is repeated, but not with every step`() {
        val keeper = keeper()
        for (meters in 0..150 step 15) {
            keeper.next(meters)
            now += Duration.ofSeconds(12)
        }
        assertEquals(1, orders.size)
        now += InkScrollKeeper.PATIENCE
        keeper.next(165)
        assertEquals(2, orders.size)
    }

    @Test
    fun `an unexpected scene is there at once, because nothing moves`() {
        for (walk in 1L..12L) {
            val tile = keeper(walk * 1000).run {
                next(600)
                next(600, isMeditating = true)
            }
            assertEquals(Kind.WATER to InkTile.Figure.SITTING, tile.scene.kind to tile.figure)
        }
    }

    // The tracker is killed in the middle of a walk

    @Test
    fun `another process goes on where the scroll was`() {
        val whole = keeper()
        val expected = (0..6000 step 15).map { whole.next(it, isMeditating = it in 2400..2500) }.map { it.scene }
        folder.root.resolve("scroll/Walk").deleteRecursively()
        var one = keeper()
        val pieces = (0..6000 step 15).map { meters ->
            if (meters % 900 == 0) one = keeper()
            one.next(meters, isMeditating = meters in 2400..2500).scene
        }
        assertEquals(expected, pieces)
    }

    @Test
    fun `one scene stays as long as it was`() {
        shelf.show(InkScrollShelf.Look(InkPaper.LIGHT, InkPaper.DARK, isImperial = true))
        keeper().next(100)
        shelf.show(InkScrollShelf.Look(InkPaper.LIGHT, InkPaper.DARK, isImperial = false))
        assertEquals("a mile is not over yet", Kind.HOME, keeper().next(1500).scene.kind)
    }

    @Test
    fun `what cannot be read is as if it were not there`() {
        keeper().next(5200)
        val file = folder.root.resolve("scroll/Walk/$WALK/scroll.json")
        assertTrue(file.exists())
        file.writeText("{")
        assertNull(shelf.kept(WALK))
        val tile = keeper().next(5250)
        assertTrue("it begins from the present distance", tile.scene.kind != Kind.HOME && tile.x in 290..320)
    }

    @Test
    fun `another walk has a scroll of its own`() {
        keeper().next(5200)
        assertNull(shelf.kept(WALK + 1))
        file(WALK).copyTo(file(WALK + 1))
        assertNull("even where its file lies", shelf.kept(WALK + 1))
    }

    private fun file(walk: Long) = File(folder.root, "scroll/Walk/$walk/scroll.json").also { it.parentFile?.mkdirs() }

    // Nothing is left

    @Test
    fun `pictures of an older walk go`() {
        keeper().next(0)
        paint()
        keeper(WALK + 1).next(0)
        paint()
        assertFalse(isThere(Kind.HOME, InkHomeLight.NOON))
        assertTrue(isThere(Kind.HOME, InkHomeLight.NOON, walk = WALK + 1))
        shelf.tidy(null)
        assertFalse(isThere(Kind.HOME, InkHomeLight.NOON, walk = WALK + 1))
    }

    @Test
    fun `with Ink off there is nothing, and nothing is ordered or painted`() {
        val keeper = keeper()
        keeper.next(0)
        val order = orders.single()
        shelf.hide()
        assertFalse(folder.root.resolve("scroll").exists())
        orders.clear()
        keeper().next(100)
        assertEquals(emptyList<InkScrollOrder>(), orders)
        runBlocking { brush.order(order).join() }
        assertEquals(emptyList<InkScrollScene>(), painted)
    }

    private companion object {
        const val WALK = 1_798_000_000_123L
        val ORDINARY = listOf(Kind.HOME, Kind.TREE, Kind.WATER, Kind.PINES, Kind.LANTERN)
    }
}
