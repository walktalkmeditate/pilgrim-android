// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.design.seals

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.R

/**
 * Draws one seal, on screen and into every bitmap. Port of iOS
 * `SealRenderer.render` (`SealRenderer.swift:26-50@6089500`), layer for
 * layer in iOS's 512 units: weather, the ghost route, the hills, rings,
 * lines, arcs and dots turn together with the seal; the words around the
 * edge and the distance stay upright. The walk's geometry and its paints
 * are worked out once, so a redraw allocates nothing.
 */
internal class SealPainter(private val spec: SealSpec, context: Context) {

    private val geometry = sealGeometry(spec)
    private val weather = sealWeather(spec.weather, spec.hash)
    private val watermark = spec.watermark?.let { it.wayLine?.let(::path) to path(it.walkLine) }
    private val hills = spec.elevation?.line?.let(::path)
    private val dashes = geometry.rings.map { ring -> ring.dash?.let { DashPathEffect(it.toFloatArray(), 0f) } }

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    private val lato = font(context, R.font.lato_regular)
    private val distancePaint = text(font(context, R.font.cormorant_garamond_variable), SIZE * 0.09f).apply {
        fontVariationSettings = CORMORANT_LIGHT
        textAlign = Paint.Align.CENTER
    }
    private val unitPaint = text(lato, SIZE * 0.032f).apply { textAlign = Paint.Align.CENTER }
    private val writingPaint = text(lato, SIZE * 0.022f)
    private val top = spec.writing?.let { letters(it.top, clockwise = true) }.orEmpty()
    private val bottom = spec.writing?.let { letters(it.bottom, clockwise = false) }.orEmpty()

    /** Fills the square from the canvas's origin to [sizePx]. */
    fun draw(canvas: Canvas, ink: Color, sizePx: Float) {
        if (sizePx <= 0f) return
        canvas.save()
        canvas.scale(sizePx / SIZE, sizePx / SIZE)

        canvas.save()
        canvas.rotate(geometry.rotationDeg, CENTER, CENTER)
        drawWeather(canvas, ink)
        drawWatermark(canvas, ink)
        drawRings(canvas, ink)
        drawLines(canvas, ink)
        canvas.restore()

        drawWriting(canvas, ink)
        drawDistance(canvas, ink)
        canvas.restore()
    }

    private fun drawWeather(canvas: Canvas, ink: Color) {
        val look = weather ?: return
        val color = ink.faded(look.opacity)
        fill.color = color
        ready(color, look.strokeWidth)
        look.marks.forEach { mark ->
            if (look.strokeWidth == 0f) {
                canvas.drawCircle(mark.x, mark.y, mark.reach, fill)
            } else {
                val dx = (cos(mark.angle) * mark.reach).toFloat()
                val dy = (sin(mark.angle) * mark.reach).toFloat()
                canvas.drawLine(mark.x - dx, mark.y - dy, mark.x + dx, mark.y + dy, stroke)
            }
        }
    }

    /** Each line is one path, so its own crossings don't darken; the Way's lies beneath. */
    private fun drawWatermark(canvas: Canvas, ink: Color) {
        val (way, walk) = watermark ?: return
        way?.let {
            ready(ink.faded(SealWatermark.WAY_ALPHA), 1f, Paint.Cap.ROUND, Paint.Join.ROUND)
            canvas.drawPath(it, stroke)
        }
        ready(ink.faded(SealWatermark.WALK_ALPHA), 1f, Paint.Cap.ROUND, Paint.Join.ROUND)
        canvas.drawPath(walk, stroke)
    }

    private fun drawRings(canvas: Canvas, ink: Color) {
        hills?.let {
            val ring = geometry.rings[SealElevation.RING_INDEX]
            ready(ink.faded(ring.opacity), ring.strokeWidth)
            canvas.drawPath(it, stroke)
        }
        geometry.rings.forEachIndexed { i, ring ->
            if (i == SealElevation.RING_INDEX && spec.elevation != null) return@forEachIndexed
            ready(ink.faded(ring.opacity), ring.strokeWidth)
            stroke.pathEffect = dashes[i]
            canvas.drawCircle(CENTER, CENTER, ring.radius, stroke)
        }
        stroke.pathEffect = null
    }

    private fun drawLines(canvas: Canvas, ink: Color) {
        geometry.radialLines.forEach { line ->
            ready(ink.faded(line.opacity), line.strokeWidth, Paint.Cap.ROUND)
            canvas.drawLine(line.x1, line.y1, line.x2, line.y2, stroke)
        }
        ready(ink.faded(ARC_OPACITY), ARC_WIDTH, Paint.Cap.ROUND)
        geometry.arcs.forEach { arc ->
            val near = CENTER - arc.radius
            val far = CENTER + arc.radius
            canvas.drawArc(near, near, far, far, arc.startDeg, arc.sweepDeg, false, stroke)
        }
        fill.color = ink.faded(DOT_OPACITY)
        geometry.dots.forEach { canvas.drawCircle(it.x, it.y, it.radius, fill) }
    }

    private fun drawWriting(canvas: Canvas, ink: Color) {
        writingPaint.color = ink.toArgb()
        (top + bottom).forEach { letter ->
            canvas.save()
            canvas.rotate(letter.turnDeg, CENTER, CENTER)
            canvas.drawText(letter.text, letter.x, letter.baseline, writingPaint)
            canvas.restore()
        }
    }

    private fun drawDistance(canvas: Canvas, ink: Color) {
        distancePaint.color = ink.toArgb()
        unitPaint.color = ink.faded(UNIT_OPACITY)
        canvas.drawText(spec.displayDistance, CENTER, CENTER + DISTANCE_BASELINE, distancePaint)
        canvas.drawText(spec.unitLabel, CENTER, CENTER + UNIT_BASELINE, unitPaint)
    }

    private fun ready(
        color: Int,
        width: Float,
        cap: Paint.Cap = Paint.Cap.BUTT,
        join: Paint.Join = Paint.Join.MITER,
    ) {
        stroke.color = color
        stroke.strokeWidth = width
        stroke.strokeCap = cap
        stroke.strokeJoin = join
    }

    private class Letter(val text: String, val turnDeg: Float, val x: Float, val baseline: Float)

    /**
     * [words] laid along the writing's circle and centered on the top
     * ([clockwise]) or the bottom of the seal, each letter upright and
     * half a capital across the circle.
     */
    private fun letters(words: String, clockwise: Boolean): List<Letter> {
        val widths = FloatArray(words.length).also { writingPaint.getTextWidths(words, it) }
        val capital = Rect().also { font ->
            Paint(writingPaint).apply { textSize = 1_000f }.getTextBounds("H", 0, 1, font)
        }.height() / 1_000f * writingPaint.textSize
        val edge = if (clockwise) -WRITING_RADIUS else WRITING_RADIUS
        val direction = if (clockwise) 1 else -1
        var along = -widths.sum() / 2f
        return words.mapIndexed { i, letter ->
            val middle = along + widths[i] / 2f
            along += widths[i]
            Letter(
                text = letter.toString(),
                turnDeg = (direction * middle / WRITING_RADIUS * 180 / PI).toFloat(),
                x = CENTER - widths[i] / 2f,
                baseline = CENTER + edge + capital / 2f,
            )
        }
    }

    private fun path(unitLine: FloatArray): Path = Path().apply {
        moveTo(unitLine[0] * SIZE, unitLine[1] * SIZE)
        for (i in 2 until unitLine.size step 2) {
            lineTo(unitLine[i] * SIZE, unitLine[i + 1] * SIZE)
        }
    }

    private companion object {
        const val SIZE = SealGeometry.SIZE
        const val CENTER = SealGeometry.CENTER
        const val WRITING_RADIUS = SealGeometry.OUTER_RADIUS * 0.88f
        const val ARC_OPACITY = 0.65f
        const val ARC_WIDTH = 0.8f
        const val DOT_OPACITY = 0.6f
        const val UNIT_OPACITY = 0.9f

        /**
         * Where iOS sets the two lines at 512, from Core Text's bounds of
         * its fonts (55.803 and 19.661 tall, a 4.096 gap): each baseline is
         * the foot of its own box, the pair centered on the seal.
         */
        const val DISTANCE_BASELINE = 16.023f
        const val UNIT_BASELINE = 39.780f

        /** The variable font's 'wght' axis at iOS's CormorantGaramond-Light. */
        const val CORMORANT_LIGHT = "'wght' 300"

        fun font(context: Context, id: Int): Typeface = ResourcesCompat.getFont(context, id) ?: Typeface.DEFAULT

        fun text(face: Typeface, size: Float) =
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
                typeface = face
                textSize = size
            }

        fun Color.faded(opacity: Float): Int = copy(alpha = (alpha * opacity).coerceIn(0f, 1f)).toArgb()
    }
}

/** One fleck of weather: a dot of radius [reach], or a line reaching that far each way at [angle]. */
internal class WeatherMark(val x: Float, val y: Float, val reach: Float, val angle: Double)

/** [strokeWidth] 0 means dots. */
internal class WeatherLook(val marks: List<WeatherMark>, val opacity: Float, val strokeWidth: Float)

/**
 * Rain, snow or wind around the seal's edge, drawn from the seal's own
 * chance in iOS's order (`SealRenderer.swift:52-109@6089500`); null for every
 * other sky. Walks are saved with [org.walktalkmeditate.pilgrim.data.weather.WeatherCondition]'s
 * raw values.
 */
internal fun sealWeather(condition: String?, hash: String): WeatherLook? {
    val random = SealRandom(sealHashBytes(hash))

    fun marks(count: Int, near: Double, far: Double, rest: (x: Float, y: Float) -> WeatherMark) = List(count) {
        val angle = random.next(0.0, 2 * PI)
        val distance = SealGeometry.OUTER_RADIUS * random.next(near, far)
        rest(
            (SealGeometry.CENTER + cos(angle) * distance).toFloat(),
            (SealGeometry.CENTER + sin(angle) * distance).toFloat(),
        )
    }

    return when (condition?.lowercase(Locale.ROOT)) {
        "lightrain", "heavyrain", "thunderstorm" -> WeatherLook(
            marks(60, 0.9, 1.05) { x, y -> WeatherMark(x, y, random.next(0.5, 1.5).toFloat(), 0.0) },
            opacity = 0.08f,
            strokeWidth = 0f,
        )
        "snow" -> WeatherLook(
            marks(40, 0.92, 1.04) { x, y ->
                val angle = random.next(0.0, 2 * PI)
                WeatherMark(x, y, random.next(1.5, 3.0).toFloat(), angle)
            },
            opacity = 0.06f,
            strokeWidth = 0.5f,
        )
        "wind" -> WeatherLook(
            marks(30, 0.93, 1.03) { x, y -> WeatherMark(x, y, random.next(3.0, 8.0).toFloat() / 2f, 0.0) },
            opacity = 0.07f,
            strokeWidth = 0.4f,
        )
        else -> null
    }
}
