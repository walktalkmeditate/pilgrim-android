// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.core.emaki.EMAKI_WATER_SLANT
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint

/** The walker standing, their steps, sitting, and the lantern, for one paper and one light, and the moon as it lies on water. */
internal class InkWallFigures(val standing: Bitmap, val steps: List<Bitmap>, val sitting: Bitmap, val lantern: Bitmap, val reflection: Bitmap)

/** The land from the sky down to the lower edge, in one bitmap, and what it shows. */
internal class InkWallPainting(val image: Bitmap, val today: InkToday, val land: InkWallLand, val edition: Int)

/** One moment of the wallpaper. */
internal class InkWallMoment(
    val top: Double, val page: Double, val shown: Double, val walker: InkHomeMoment.Walker, val hasLantern: Boolean, val feet: Double, val picture: Int,
    val lit: Double, val ring: Pair<EmakiPoint, InkBreath.Ring>?, val unrest: Double, val time: Double, val air: Double = 0.0,
)

/**
 * Draws one moment. What is large is made when the painting comes, and not
 * for every frame.
 */
internal class InkWallPicture(private val page: InkWallPage, val painting: InkWallPainting) {
    val places = InkWallPlaces(painting.today)
    val water = InkWallWater.of(painting.today)
    private val horizon = painting.today.horizon
    private val shore = water?.let(::shore)

    /** Where the full moon lies on the lake. Never by the light of day, which is still shown when the night has only just begun. */
    private val moon = painting.today.takeIf { it.sunElevation < -6 }?.let { InkReflection.on(it.water, InkToday.WATER_X, it.waterY, InkToday.WATER_WIDTH, it.waterTilt) }
    private val isDark = painting.today.isDarkBelow
    private val corners = FloatArray((ROWS + 1) * 2 * 2)
    private val sheet = Paint(Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.4f
        color = Color.rgb(252, 250, 240)
    }
    private val oval = RectF()

    /**
     * The painting alone. Its rows are moved apart by the way along the valley, all at once and without a seam.
     *
     * @param reflection the moon for the lake, on nights when it is full. It comes and goes with the painting it lies on.
     */
    fun drawLand(canvas: Canvas, moment: InkWallMoment, alpha: Double, reflection: Bitmap? = null) {
        for (row in 0..ROWS) {
            val y = page.room.foot * row / ROWS
            val left = ((page.shift(y, moment.page, horizon) - InkWallPage.SIDE) * page.unit).toFloat()
            val down = ((y - moment.top) * page.unit).toFloat()
            val at = row * 4
            corners[at] = left
            corners[at + 1] = down
            corners[at + 2] = left + (1000 * page.unit).toFloat()
            corners[at + 3] = down
        }
        sheet.alpha = (255 * alpha).toInt()
        canvas.drawBitmapMesh(painting.image, 1, ROWS, corners, 0, null, 0, sheet)
        if (moon != null && reflection != null) onPage(canvas, moment) { at(canvas, moon.y, moment) { canvas.drawInkReflection(reflection, moon, alpha) } }
    }

    fun drawLife(canvas: Canvas, moment: InkWallMoment, figures: InkWallFigures?) = onPage(canvas, moment) {
        moment.ring?.let { (from, ring) -> drawRing(canvas, from, ring, moment) }
        if (moment.hasLantern && figures != null) at(canvas, painting.today.floating.y, moment) { drawFloating(canvas, figures.lantern, moment) }
        when (moment.walker) {
            InkHomeMoment.Walker.Away -> drawPrints(canvas, moment)
            InkHomeMoment.Walker.Sitting -> if (figures != null) at(canvas, places.seat.y, moment) {
                canvas.drawInkFigure(figures.sitting, places.seat)
                if (moment.lit > 0) drawLight(canvas, figures.lantern, moment.lit)
            }
            is InkHomeMoment.Walker.Walking -> if (figures != null) at(canvas, moment.feet, moment) {
                val place = places.at(moment.feet)
                if (places.isTurned(moment.feet)) canvas.scale(-1f, 1f, place.x.toFloat(), 0f)
                canvas.drawInkFigure(if (moment.picture == 0) figures.standing else figures.steps[moment.picture - 1], place)
            }
        }
    }

    /** For whatever is measured as the painting is. */
    private inline fun onPage(canvas: Canvas, moment: InkWallMoment, draw: () -> Unit) {
        canvas.save()
        canvas.scale(page.unit.toFloat(), page.unit.toFloat())
        canvas.translate(-InkWallPage.SIDE.toFloat(), -moment.top.toFloat())
        draw()
        canvas.restore()
    }

    /** Whoever stands on the ground goes with it, and does not lean. */
    private inline fun at(canvas: Canvas, y: Double, moment: InkWallMoment, draw: () -> Unit) {
        canvas.save()
        canvas.translate(page.shift(y, moment.page, horizon).toFloat(), 0f)
        draw()
        canvas.restore()
    }

    private fun drawRing(canvas: Canvas, from: EmakiPoint, ring: InkBreath.Ring, moment: InkWallMoment) = at(canvas, from.y, moment) {
        canvas.clipPath(shore ?: return@at)
        val wide = (10 + 250 * ring.reach).toFloat()
        oval.set(from.x.toFloat() - wide, from.y.toFloat() - wide * 0.36f, from.x.toFloat() + wide, from.y.toFloat() + wide * 0.36f)
        line.alpha = (255 * 0.9 * ring.alpha.pow(0.7)).toInt()
        canvas.drawOval(oval, line)
    }

    private fun drawFloating(canvas: Canvas, image: Bitmap, moment: InkWallMoment) {
        val x = painting.today.floating.x + moment.unrest * 3 * sin(moment.time * 0.9)
        val y = painting.today.floating.y + moment.unrest * 2.2 * sin(moment.time * 2.6)
        drawGlow(canvas, x, y - 20, 95.0, if (isDark) 0.7 else 0.4)
        canvas.save()
        canvas.rotate((moment.unrest * 1.7 * sin(moment.time * 1.9)).toFloat(), x.toFloat(), y.toFloat())
        val left = (x - InkFloatingLantern.WATERLINE.x * AFLOAT).toFloat()
        val top = (y - InkFloatingLantern.WATERLINE.y * AFLOAT).toFloat()
        oval.set(left, top, left + (InkFloatingLantern.WIDE * AFLOAT).toFloat(), top + (InkFloatingLantern.TALL * AFLOAT).toFloat())
        canvas.drawBitmap(image, null, oval, FILTER)
        canvas.restore()
    }

    /** The same lantern set down on the ground, without its light on the water. */
    private fun drawLight(canvas: Canvas, image: Bitmap, lit: Double) {
        val place = places.light
        drawGlow(canvas, place.x, place.y - place.height * 0.45, place.height * 3.4, 0.6 * lit)
        val k = place.height / 70
        val left = (place.x - InkFloatingLantern.WATERLINE.x * k).toFloat()
        val top = (place.y - InkFloatingLantern.WATERLINE.y * k).toFloat()
        oval.set(left, top, left + (InkFloatingLantern.WIDE * k).toFloat(), top + (GROUND.height() * k).toFloat())
        FAINT.alpha = (255 * lit).toInt()
        canvas.drawBitmap(image, GROUND, oval, FAINT)
    }

    private fun drawGlow(canvas: Canvas, x: Double, y: Double, reach: Double, alpha: Double) {
        canvas.save()
        canvas.translate(x.toFloat(), y.toFloat())
        canvas.scale(reach.toFloat(), reach.toFloat())
        GLOW.alpha = (255 * alpha).toInt()
        canvas.drawCircle(0f, 0f, 1f, GLOW)
        canvas.restore()
    }

    /** During a walk the walker is with their person, and here are only their footprints. */
    private fun drawPrints(canvas: Canvas, moment: InkWallMoment) {
        for (step in 0 until 9) {
            val part = 0.12 + 0.078 * step
            val y = places.feet(part)
            at(canvas, y, moment) {
                canvas.drawInkFootprint(step, places.at(y).let { EmakiPoint(it.x, it.y) }, places.at(y + 6).let { EmakiPoint(it.x, it.y) }, 19.0, part.pow(0.8), isDark)
            }
        }
    }

    private fun shore(water: InkWallWater): Path {
        val slant = EMAKI_WATER_SLANT.toFloat()
        val half = water.halfWidth
        val line = Path().apply {
            water.outline.forEachIndexed { index, point ->
                val y = point.y.toFloat() * (if (half == null) 1f else slant)
                if (index == 0) moveTo(point.x.toFloat(), y) else lineTo(point.x.toFloat(), y)
            }
        }
        if (half == null) return line.apply { close() }
        // Narrow water is a line with a brush of its own width, laid as flat as the lakes are.
        val brush = Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = (half * 2).toFloat()
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        return Path().also {
            brush.getFillPath(line, it)
            it.transform(Matrix().apply { setScale(1f, 1 / slant) })
        }
    }

    companion object {
        private const val ROWS = 40
        private const val AFLOAT = 0.72
        private val FILTER = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val FAINT = Paint(FILTER)
        private val GROUND = Rect(0, 0, InkFloatingLantern.WIDE, InkFloatingLantern.WATERLINE.y.toInt() + 5)
        private val GLOW = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                0f, 0f, 1f, intArrayOf(Color.argb(230, 255, 194, 102), Color.argb(102, 255, 194, 102), Color.argb(0, 255, 194, 102)), floatArrayOf(0f, 0.35f, 1f),
                Shader.TileMode.CLAMP,
            )
        }

        fun paper(paper: InkPaper): Int = InkPainter.land(paper).argb

        private val EmakiPigment.argb get() = Color.rgb((255 * x).toInt(), (255 * y).toInt(), (255 * z).toInt())

        /** Puts the windows one below the other. There is no more of the last one than the page is tall. */
        fun whole(page: InkWallPage, windows: List<Bitmap>): Bitmap {
            val out = Bitmap.createBitmap(EmakiCanvas.WIDTH, page.tall, Bitmap.Config.ARGB_8888)
            out.setHasAlpha(false)
            val canvas = Canvas(out)
            windows.forEachIndexed { number, window ->
                val top = number * EmakiCanvas.HEIGHT
                canvas.drawBitmap(window, null, Rect(0, top, EmakiCanvas.WIDTH, top + EmakiCanvas.HEIGHT), null)
            }
            // Now, and not in the first frame that shows it.
            out.prepareToDraw()
            return out
        }

        fun windows(page: InkWallPage): Int = ceil(page.tall / EmakiCanvas.H).toInt()

        /** The home screen in small, to take the phone's colors from. */
        fun small(page: InkWallPage, image: Bitmap): Bitmap {
            val top = page.top(1.0).toInt().coerceIn(0, page.tall - 1)
            val rows = page.seen.toInt().coerceIn(1, page.tall - top)
            val out = Bitmap.createBitmap(WIDE, (WIDE * rows / 1000).coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            Canvas(out).drawBitmap(image, Rect(0, top * image.height / page.tall, image.width, (top + rows) * image.height / page.tall), Rect(0, 0, out.width, out.height), FILTER)
            return out
        }

        private const val WIDE = 112
    }
}
