// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLedger
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLine
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMark
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRoll
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalks
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWishes
import org.walktalkmeditate.pilgrim.wallpaper.InkWallAir

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkWallPictureTest {
    private val now: Instant = LocalDate.of(2026, 12, 28).atTime(12, 0).toInstant(ZoneOffset.UTC)

    /** A bent round walk, a tree and a gate, under a moon that is nearly whole. */
    private val land by lazy {
        val bent = checkNotNull(
            EmakiLine.of(EmakiWalks.fixes((0..160).map { step ->
                val turn = step / 160.0 * 2 * PI
                val wide = 1 + 0.16 * sin(turn * 2 + 0.7) + 0.12 * sin(turn * 3 + 2)
                EmakiWalks.Step(420 * cos(turn) * wide, 300 * sin(turn) * wide)
            })),
        )
        val walks = (12L downTo 1).map { ago ->
            EmakiWalks.walk(now.minusSeconds(ago * 86_400), latitude = 48.0) {
                copy(line = if (ago % 3 == 0L) bent else EmakiWalks.line, km = if (ago == 3L) 9.0 else 4.0, mark = listOf(null, EmakiMark.TRANSFORMATIVE, EmakiMark.PEACEFUL)[(ago % 3).toInt()])
            }
        }
        val book = EmakiBook(walks, EmakiLedger(), EmakiWishes(), now)
        InkWallLand.of(EmakiRoll(book, 0), InkLand.of(book), now, ZoneOffset.UTC)
    }

    private fun figures(paper: InkPaper, isNight: Boolean): InkWallFigures {
        val all = InkWalker.paint(paper, isNight)
        return InkWallFigures(all.first(), all.subList(1, 1 + InkWalker.STEPS), all.last(), InkFloatingLantern.paint(isDark = paper != InkPaper.LIGHT || isNight), InkPainter.reflection())
    }

    private fun at(hour: Double) = LocalDate.of(2026, 12, 28).atStartOfDay().toInstant(ZoneOffset.UTC).plusSeconds((hour * 3600).toLong())

    /** Hours from the same midnight, on the evening when the moon was full. */
    private val full = 21.0 - 4 * 24

    private fun painting(page: InkWallPage, paper: InkPaper, hour: Double, land: InkWallLand = this.land): InkWallPainting {
        val today = land.today(page.room, paper, land.hour(at(hour), ZoneOffset.UTC))
        val windows = (0 until InkWallPicture.windows(page)).map { checkNotNull(InkPainter.paint(today, it)) }
        return InkWallPainting(InkWallPicture.whole(page, windows), today, land, 0)
    }

    private fun draw(
        page: InkWallPage, painting: InkWallPainting, figures: InkWallFigures, hour: Double, down: Double = 1.0, valley: Double = 0.5, since: Instant? = null, isLit: Boolean = false,
        ring: Double? = null, lantern: Boolean = false, air: Double = 0.0,
    ): Bitmap {
        val picture = InkWallPicture(page, painting)
        val day = painting.land.moment(at(hour), since, ZoneOffset.UTC)
        val moment = InkWallMoment(
            page.top(down), valley, 1.0, day.walker, lantern, feet = (day.walker as? InkHomeMoment.Walker.Walking)?.let { picture.places.feet(it.part) } ?: 0.0, picture = 0,
            lit = if (isLit) 1.0 else 0.0, ring = ring?.let { part -> picture.water?.let { it.middle to checkNotNull(InkBreath.Ring.at(part)) } }, unrest = 0.0, time = 4321.0, air = air,
        )
        val out = Bitmap.createBitmap(page.wide, page.high, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        picture.drawLand(canvas, moment, 1.0, figures.reflection.takeIf { day.isMoonOnWater })
        picture.drawLife(canvas, moment, figures)
        InkWallAir.of(painting.today, page.unit)?.draw(canvas, page, moment, air)
        return out
    }

    private fun keep(image: Bitmap, name: String) = System.getenv("INK_PICTURES")?.let { folder ->
        File(folder, "wall-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `lock and home by day, dusk and night`() {
        val page = InkWallPage(720, 1584)
        for ((name, hour) in listOf("morning" to 8.6, "day" to 13.0, "dusk" to 16.05, "night" to 21.0)) {
            val painting = painting(page, InkPaper.LIGHT, hour)
            val figures = figures(InkPaper.LIGHT, painting.today.night > 0.5)
            for ((view, down) in listOf("lock" to 0.0, "home" to 1.0)) keep(draw(page, painting, figures, hour, down), "$name-$view")
            if (name == "day") {
                keep(draw(page, painting, figures, hour, 0.5), "day-between")
                keep(draw(page, painting, figures, hour, valley = 0.0), "day-first")
                keep(draw(page, painting, figures, hour, valley = 1.0), "day-last")
                keep(draw(page, painting, figures, hour, since = at(12.5)), "day-away")
                keep(draw(page, painting, figures, hour, ring = 0.25, lantern = true), "day-ring")
            }
            if (name == "night") keep(draw(page, painting, figures, hour, isLit = true, lantern = true), "night-light")
        }
    }

    @Test
    fun `other papers and other shapes`() {
        val page = InkWallPage(720, 1584)
        for (paper in listOf(InkPaper.DARK, InkPaper.CONSTELLATION)) for ((name, hour) in listOf("day" to 13.0, "night" to 21.0)) {
            val painting = painting(page, paper, hour)
            val figures = figures(paper, painting.today.night > 0.5)
            for ((view, down) in listOf("lock" to 0.0, "home" to 1.0)) keep(draw(page, painting, figures, hour, down, isLit = name == "night"), "${paper.key}-$name-$view")
        }
        val figures = figures(InkPaper.LIGHT, isNight = false)
        for ((name, shape) in listOf("short" to InkWallPage(720, 1280), "tall" to InkWallPage(720, 1760), "unfolded" to InkWallPage(1038, 1076), "side" to InkWallPage(1584, 720))) {
            val painting = painting(shape, InkPaper.LIGHT, 13.0)
            for ((view, down) in listOf("lock" to 0.0, "home" to 1.0)) keep(draw(shape, painting, figures, 13.0, down), "$name-$view")
        }
        keep(draw(page, painting(page, InkPaper.LIGHT, 13.0, InkWallLand.of(null, null, now, ZoneOffset.UTC)), figures, 13.0), "bare-home")
    }

    @Test
    fun `the full moon on the lake`() {
        val page = InkWallPage(720, 1584)
        for (paper in listOf(InkPaper.LIGHT, InkPaper.DARK)) {
            val painting = painting(page, paper, full)
            val figures = figures(paper, isNight = true)
            for ((view, down) in listOf("lock" to 0.0, "between" to 0.5, "home" to 1.0)) keep(draw(page, painting, figures, full, down), "full-${paper.key}-$view")
            if (paper == InkPaper.LIGHT) keep(draw(page, painting, figures, full, lantern = true, ring = 0.25, isLit = true), "full-ring")
        }
    }

    /** Where the moon on the lake is on the screen: the middle of all that is different without it. Null when nothing is. */
    private fun moonOnWater(page: InkWallPage, painting: InkWallPainting, down: Double = 1.0, valley: Double = 0.5): EmakiPoint? {
        val moment = InkWallMoment(page.top(down), valley, 1.0, InkHomeMoment.Walker.Away, false, 0.0, 0, 0.0, null, 0.0, 0.0)
        fun pixels(reflection: Bitmap?) = Bitmap.createBitmap(page.wide, page.high, Bitmap.Config.ARGB_8888).let { image ->
            InkWallPicture(page, painting).drawLand(Canvas(image), moment, 1.0, reflection)
            IntArray(page.wide * page.high).also { image.getPixels(it, 0, page.wide, 0, 0, page.wide, page.high) }
        }
        val with = pixels(InkPainter.reflection())
        val without = pixels(null)
        val seen = with.indices.filter { with[it] != without[it] }.ifEmpty { return null }
        return EmakiPoint(seen.map { it % page.wide }.average(), seen.map { it / page.wide }.average())
    }

    private fun bareLand(page: InkWallPage, hour: Double) = land.today(page.room, InkPaper.LIGHT, land.hour(at(hour), ZoneOffset.UTC)).let { today ->
        InkWallPainting(white(page).apply { eraseColor(Color.rgb(40, 60, 90)) }, today, land, 0)
    }

    @Test
    fun `the moon on the lake goes with the ground`() {
        val page = InkWallPage(960, 2110)
        val painting = bareLand(page, full)
        val home = checkNotNull(moonOnWater(page, painting))
        val y = home.y + page.top(1.0)
        assertTrue("on the water", InkWallWater.of(painting.today)!!.holds(home.x + InkWallPage.SIDE, y))
        val horizon = painting.today.horizon
        val first = checkNotNull(moonOnWater(page, painting, valley = 0.0))
        val last = checkNotNull(moonOnWater(page, painting, valley = 1.0))
        assertEquals("along the valley", page.shift(y, 0.0, horizon) - page.shift(y, 1.0, horizon), first.x - last.x, 1.5)
        val between = checkNotNull(moonOnWater(page, painting, down = 0.8))
        assertEquals("and on the way down", page.top(1.0) - page.top(0.8), between.y - home.y, 1.5)
    }

    /** The phone was put down by day, and the first frame of the night still shows the day. */
    @Test
    fun `the moon never lies on a lake in daylight`() {
        val page = InkWallPage(480, 1055)
        assertNull(moonOnWater(page, bareLand(page, 13.0)))
    }

    @Test
    fun `the air of every season`() {
        val page = InkWallPage(1440, 3168)
        val days = listOf(Triple("snow", 5.0, null), Triple("petals", 100.0, null), Triple("summer", 200.0, null), Triple("leaves", 300.0, null), Triple("rain", 257.0, InkToday.Weather.RAIN))
        for ((name, day, weather) in days) for ((light, hour) in listOf("day" to 13.0, "night" to 21.0)) {
            val land = land.copy(dayOfYear = day, weather = weather, weatherUntil = Long.MAX_VALUE)
            val painting = painting(page, InkPaper.LIGHT, hour, land)
            val figures = figures(InkPaper.LIGHT, painting.today.night > 0.5)
            for ((view, down) in listOf("lock" to 0.0, "home" to 1.0)) {
                val still = draw(page, painting, figures, hour, down)
                val moving = draw(page, painting, figures, hour, down, air = 1.0)
                keep(moving, "air-$name-$light-$view")
                val (before, after) = listOf(still, moving).map { image -> IntArray(page.wide * page.high).also { image.getPixels(it, 0, page.wide, 0, 0, page.wide, page.high) } }
                val covered = before.indices.count { before[it] != after[it] } / before.size.toDouble()
                assertTrue("$name $light $view $covered", covered in 0.0003..0.05)
            }
        }
    }

    /** Black below everything, so that whatever is not painted can be seen. */
    private fun bare(page: InkWallPage, image: Bitmap, down: Double, valley: Double, ring: Pair<EmakiPoint, InkBreath.Ring>? = null): Bitmap {
        val today = land.today(page.room, InkPaper.LIGHT, land.hour(now, ZoneOffset.UTC))
        val picture = InkWallPicture(page, InkWallPainting(image, today, land, 0))
        val out = Bitmap.createBitmap(page.wide, page.high, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
        val moment = InkWallMoment(page.top(down), valley, 1.0, InkHomeMoment.Walker.Sitting, false, 0.0, 0, 0.0, ring, 0.0, 0.0)
        Canvas(out).let {
            picture.drawLand(it, moment, 1.0)
            picture.drawLife(it, moment, null)
        }
        return out
    }

    private fun white(page: InkWallPage) = Bitmap.createBitmap(1000, page.tall, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

    @Test
    fun `no edge and no seam shows, wherever it is looked at`() {
        for (page in listOf(InkWallPage(144, 317), InkWallPage(207, 215), InkWallPage(317, 144))) for (down in listOf(0.0, 0.37, 1.0)) for (valley in listOf(0.0, 0.33, 1.0)) {
            val image = bare(page, white(page), down, valley)
            val pixels = IntArray(page.wide * page.high).also { image.getPixels(it, 0, page.wide, 0, 0, page.wide, page.high) }
            assertEquals("${page.wide} $down $valley", 0, pixels.count { it != Color.WHITE })
        }
    }

    @Test
    fun `along the valley the mountains stay and the ground goes by`() {
        val page = InkWallPage(960, 2110)
        val horizon = land.today(page.room, InkPaper.LIGHT, land.hour(now, ZoneOffset.UTC)).horizon
        // One dark line from the top to the bottom.
        val line = white(page).apply { Canvas(this).drawRect(498f, 0f, 502f, height.toFloat(), Paint().apply { color = Color.BLACK }) }
        fun middle(image: Bitmap, y: Double) = (0 until page.wide).minByOrNull { Color.red(image.getPixel(it, (y - page.top(1.0)).toInt())) }!!
        val first = bare(page, line, 1.0, 0.0)
        val last = bare(page, line, 1.0, 1.0)
        assertEquals(middle(first, horizon - 200).toDouble(), middle(last, horizon - 200).toDouble(), 1.0)
        assertEquals(20.0, (middle(first, (horizon + page.tall) / 2) - middle(last, (horizon + page.tall) / 2)).toDouble(), 3.0)
        assertEquals(40.0, (middle(first, page.tall - 4.0) - middle(last, page.tall - 4.0)).toDouble(), 3.0)
    }

    @Test
    fun `the ring stays on the water`() {
        val page = InkWallPage(960, 2110)
        val water = checkNotNull(InkWallWater.of(land.today(page.room, InkPaper.LIGHT, land.hour(now, ZoneOffset.UTC))))
        val dark = white(page).apply { eraseColor(Color.BLACK) }
        val image = bare(page, dark, 1.0, 0.5, water.middle to checkNotNull(InkBreath.Ring.at(0.35)))
        var seen = 0
        for (x in 0 until page.wide step 2) for (y in 0 until page.high step 2) if (Color.red(image.getPixel(x, y)) > 40) {
            seen += 1
            assertTrue("$x $y", water.holds(x + InkWallPage.SIDE, y + page.top(1.0)) || water.touched(x + InkWallPage.SIDE, y + page.top(1.0))!!.let { hypot(it.x - x - InkWallPage.SIDE, it.y - y - page.top(1.0)) < 12 })
        }
        assertTrue("$seen", seen > 20)
    }

    @Test
    fun `the phone's colors come from the home screen`() {
        val page = InkWallPage(1440, 3168)
        val image = white(page).apply { Canvas(this).drawRect(0f, page.top(1.0).toFloat(), 1000f, height.toFloat(), Paint().apply { color = Color.BLUE }) }
        val small = InkWallPicture.small(page, image)
        assertTrue(small.width * small.height < 40_000)
        assertEquals(Color.BLUE, small.getPixel(50, 3))
        assertEquals(Color.BLUE, small.getPixel(50, small.height - 1))
    }
}
