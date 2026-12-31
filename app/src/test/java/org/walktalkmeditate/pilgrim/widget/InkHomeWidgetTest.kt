// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.widget

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.LocalSize
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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
import org.walktalkmeditate.pilgrim.core.ink.InkHomeKeeper
import org.walktalkmeditate.pilgrim.core.ink.InkHomeLight
import org.walktalkmeditate.pilgrim.core.ink.InkHomeMoment
import org.walktalkmeditate.pilgrim.core.ink.InkHomeNote
import org.walktalkmeditate.pilgrim.core.ink.InkHomeShelf
import org.walktalkmeditate.pilgrim.core.ink.InkHomeSize

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkHomeWidgetTest {
    @get:Rule val folder = TemporaryFolder()
    @get:Rule val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var keeper: InkHomeKeeper
    private lateinit var widget: InkHomeWidget
    private val zone = ZoneId.systemDefault()
    private var clock: Instant = LocalDate.of(2026, 12, 28).atTime(12, 0).atZone(zone).toInstant()
    private val medium = DpSize(360.dp, 168.dp)
    private var isSouthern = false

    @Before
    fun setUp() {
        val fakes = EmakiStudioFakes(folder.root)
        keeper = InkHomeKeeper(fakes.shelf, fakes.studio(), { emptySet() }, {}, { clock })
        widget = InkHomeWidget(context, keeper, InkHomeHours(context), { isSouthern }) { clock }
    }

    private fun paint(vararg sizes: InkHomeSize = InkHomeSize.entries.toTypedArray(), change: InkHomeNote.() -> InkHomeNote = { this }) {
        for (size in sizes) for (light in InkHomeLight.entries) {
            val file = keeper.home.picture(size, "light", light, "a").also { checkNotNull(it.parentFile).mkdirs() }
            Bitmap.createBitmap(size.pixels, (size.pixels * size.tall / 1000).toInt(), Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF000000.toInt() or light.ordinal * 40) }
                .let { image -> file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }
        keeper.home.change { InkHomeNote(isOn = true, land = "a").change() }
    }

    private fun draw(size: DpSize, count: Int = 1) = runBlocking { widget.draw(size, count) }

    private fun color(shown: InkHomeShown?) = checkNotNull(shown).image.let { it.getPixel(it.width / 2, it.height - 2) }

    @Test
    fun `until their own land is painted it is the one that comes with the app`() {
        val plain = color(draw(medium))
        paint { copy(isOn = false) }
        assertEquals("Ink is off", plain, color(draw(medium)))
        keeper.home.change { it.copy(isOn = true) }
        assertNotEquals(plain, color(draw(medium)))
        keeper.home.forget()
        assertEquals("a walk is gone", plain, color(draw(medium)))
    }

    /** On 28 December 2026 most of the moon is lit, but not all of it. */
    @Test
    fun `whoever has never walked sees the moon of their half of the world`() {
        val north = checkNotNull(draw(medium)).image
        isSouthern = true
        assertFalse(north.sameAs(checkNotNull(draw(medium)).image))
    }

    @Test
    fun `the place of the last walk decides which side of the moon is lit`() {
        val north = checkNotNull(draw(medium)).image
        keeper.home.change { it.copy(latitude = -34.0, longitude = 0.0) }
        assertFalse(north.sameAs(checkNotNull(draw(medium)).image))
    }

    @Test
    fun `the numbers that an earlier widget kept are gone`() {
        val kept = File(context.filesDir, "datastore/widget_state.preferences_pb").apply { parentFile?.mkdirs(); writeText("a walk") }
        InkHomeWidget.forgetNumbers(context)
        assertFalse(kept.exists())
        InkHomeWidget.forgetNumbers(context)
    }

    @Test
    fun `the land that comes with the app is there in every size, on both papers`() {
        val plain = InkHomeShelf.plain(context.assets)
        for (size in InkHomeSize.entries) {
            assertNotNull(plain.note.reflections[size.key])
            for (paper in listOf("light", "dark")) assertTrue(plain.lights(size, paper, plain.note.land).containsAll(listOf(InkHomeLight.DAY, InkHomeLight.NIGHT)))
        }
        for (paper in listOf("light", "dark")) for (isNight in listOf(true, false)) for (figure in listOf(InkHomeShelf.Figure.STANDING, InkHomeShelf.Figure.SITTING)) {
            assertNotNull(plain.bitmap(plain.figure(figure, paper, isNight)))
        }
        assertNotNull(plain.bitmap(plain.moon))
        assertNotNull(plain.bitmap(plain.reflection))
    }

    @Test
    fun `the picture has the shape of the widget`() {
        paint()
        for (size in listOf(medium, DpSize(170.dp, 210.dp), DpSize(410.dp, 130.dp), DpSize(360.dp, 390.dp))) {
            val image = checkNotNull(draw(size)).image
            assertEquals("$size", size.height / size.width, image.height.toFloat() / image.width, 0.01f)
        }
    }

    /** Beyond one and a half screens Android refuses the whole widget. */
    @Test
    fun `together the pictures are small enough for any phone`() {
        paint()
        val screen = context.resources.displayMetrics
        for (count in 1..4) {
            val all = (1..count).sumOf { checkNotNull(draw(DpSize(360.dp, 390.dp), count)).image.allocationByteCount.toLong() }
            assertTrue("$count: $all", all < screen.widthPixels.toLong() * screen.heightPixels * 6 * 0.8)
        }
    }

    @Test
    fun `TalkBack hears where the walker is`() {
        paint { copy(lanterns = mapOf(InkHomeMoment.day(12, 28) to "walk")) }
        assertEquals("Path. The walker is on the trail. A lantern floats for a walk on this day in another year", draw(medium)?.words)
        clock = clock.plusSeconds(13 * 3600)
        assertEquals("Path. The walker sits by the water", draw(medium)?.words)
        keeper.home.change { it.copy(walkingSince = clock.toEpochMilli()) }
        assertEquals("Path. Out walking with you", draw(medium)?.words)
    }

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    @Test
    fun `on the day of a lantern the whole lake opens its walk`() {
        paint { copy(lanterns = mapOf(InkHomeMoment.day(12, 28) to "walk")) }
        val shown = checkNotNull(draw(medium))
        val views = runBlocking { GlanceRemoteViews().compose(context, medium) { InkHomeContent(shown) } }.remoteViews
        val host = FrameLayout(context)
        val root = views.apply(context, host)
        host.addView(root)
        host.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(168, View.MeasureSpec.EXACTLY))
        host.layout(0, 0, 360, 168)
        val described = all(root).filter { it.contentDescription != null }
        assertEquals(listOf(shown.words, "A walk on this day in another year"), described.map { it.contentDescription })
        // Glance lays what can be touched around what is described.
        assertTrue(described.all { (it.parent as View).hasOnClickListeners() })
        val above = generateSequence(described[1]) { it.parent as? View }.toList()
        val scale = 0.36
        val lake = InkHomeSize.MEDIUM.lake
        assertEquals((lake.x - lake.width / 2) * scale, above.sumOf { it.left }.toDouble(), 1.5)
        assertEquals(lake.width * scale, described[1].width.toDouble(), 1.5)
        assertEquals("wide enough for a finger, too", 48, described[1].height)
        assertEquals(lake.y * scale, above.sumOf { it.top } + described[1].height / 2.0, 1.5)
    }

    @Test
    fun `the lake stays inside the widget at any shape`() {
        paint { copy(lanterns = mapOf(InkHomeMoment.day(12, 28) to "walk")) }
        for (size in listOf(medium, DpSize(110.dp, 110.dp), DpSize(130.dp, 400.dp), DpSize(410.dp, 110.dp), DpSize(360.dp, 390.dp))) {
            val lake = checkNotNull(draw(size)?.lake)
            assertTrue("$size", lake.x >= 0.dp && lake.y >= 0.dp && lake.x + lake.size.width <= size.width + 0.01.dp && lake.y + lake.size.height <= size.height + 0.01.dp)
            assertTrue("$size", lake.size.width >= 48.dp && lake.size.height >= 48.dp)
        }
    }

    private fun all(view: View): List<View> = listOf(view) + ((view as? ViewGroup)?.let { group -> (0 until group.childCount).flatMap { all(group.getChildAt(it)) } } ?: emptyList())

    /** An update does not begin a widget anew that has just been drawn. */
    @Test
    fun `a widget that is under way follows a change`() {
        paint()
        val first = runBlocking { InkHomeWidget.First(keeper.changes.value, 1, mapOf(medium to widget.draw(medium, 1))) }
        var shown: InkHomeShown? = null
        compose.setContent { CompositionLocalProvider(LocalSize provides medium) { shown = widget.shown(first) } }
        compose.waitForIdle()
        assertEquals("Path. The walker is on the trail", shown?.words)
        runBlocking { keeper.walk(clock) }
        compose.waitUntil(10_000) { shown?.words == "Path. Out walking with you" }
        val own = color(shown)
        runBlocking { keeper.turnOff() }
        compose.waitUntil(10_000) { color(shown) != own }
    }
}
