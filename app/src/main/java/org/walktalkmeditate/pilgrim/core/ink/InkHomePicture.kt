// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import java.io.File
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint

/**
 * Path as the home screen shows it, in one bitmap: the land in its light, and
 * on it the moon, the walker and whatever this day brings.
 *
 * iPhone puts them together in `Pilgrim/Scenes/Ink/InkHomeView.swift`, as a
 * view. An Android widget knows only bitmaps.
 */
internal class InkHomePicture(private val shelf: InkHomeShelf, private val note: InkHomeNote, isDark: Boolean) {
    /** The paper for a phone in the dark comes after the other, and until then the other will do. */
    private val papers = if (isDark) listOf(note.darkPaper, note.paper) else listOf(note.paper)

    /** False until the app has painted [size], and with Ink off. */
    fun isReady(size: InkHomeSize): Boolean = paper(size) != null

    private fun paper(size: InkHomeSize) = if (note.isOn) papers.firstOrNull { shelf.lights(size, it, note.land).isNotEmpty() } else null

    /** The one that is painted already and closest to this hour. */
    fun light(size: InkHomeSize, moment: InkHomeMoment): InkHomeLight? = paper(size)?.let { InkHomeLight.closest(moment.sun, shelf.lights(size, it, note.land)) }

    fun figure(figure: InkHomeShelf.Figure, size: InkHomeSize, moment: InkHomeMoment): Bitmap? =
        paper(size)?.let { read(shelf.figure(figure, it, moment.isNight)) }

    /**
     * Reads files, so callers must stay off the main thread.
     *
     * @param wide and [high] are in pixels, and the picture comes out smaller where it holds no more than that, or than [bytes].
     * @param hasWalker false for whoever lets them move by themselves.
     */
    fun paint(window: InkHomeWindow, moment: InkHomeMoment, wide: Int, bytes: Int = Int.MAX_VALUE, hasWalker: Boolean = true): Bitmap? {
        val size = window.size
        val paper = paper(size) ?: return null
        val light = light(size, moment) ?: return null
        val isDark = paper != LIGHT || moment.isNight
        val land = read(shelf.picture(size, paper, light, note.land)) ?: return null
        val scale = minOf(wide / window.width, size.pixels / 1000.0, sqrt(bytes / 4 / (window.width * window.height)))
        val out = Bitmap.createBitmap(
            ceil(window.width * scale).toInt().coerceAtLeast(1), ceil(window.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888,
        )
        out.setHasAlpha(false)
        val canvas = Canvas(out)
        canvas.scale(scale.toFloat(), scale.toFloat())
        canvas.translate(-window.left.toFloat(), -window.top.toFloat())
        // A little beyond its edge, or the last row of pixels is only half covered and dark.
        val more = (1 / scale).toFloat()
        canvas.drawBitmap(land, null, RectF(0f, 0f, 1000 + more, size.tall.toFloat() + more), FILTER)
        land.recycle()
        used(shelf.moon) { canvas.drawInkMoon(it, window.moon, moment, alpha = if (paper == LIGHT) 1.0 else 0.92) }
        if (hasWalker && moment.walker == InkHomeMoment.Walker.Away) canvas.drawInkFootprints(window, isDark)
        note.reflections[size.key]?.takeIf { moment.isMoonOnWater }?.let { at -> used(shelf.reflection) { canvas.drawInkReflection(it, at) } }
        if (moment.lantern != null) used(shelf.figure(InkHomeShelf.Figure.LANTERN, paper, moment.isNight)) { canvas.drawInkLantern(it, window) }
        if (hasWalker) when (val walker = moment.walker) {
            InkHomeMoment.Walker.Away -> Unit
            InkHomeMoment.Walker.Sitting -> used(shelf.figure(InkHomeShelf.Figure.SITTING, paper, moment.isNight)) { canvas.drawInkFigure(it, size.seat) }
            is InkHomeMoment.Walker.Walking ->
                used(shelf.figure(InkHomeShelf.Figure.STANDING, paper, moment.isNight)) { canvas.drawInkFigure(it, window.walker(walker.part)) }
        }
        return out
    }

    private inline fun used(file: File, draw: (Bitmap) -> Unit) = read(file)?.let {
        draw(it)
        it.recycle()
    }

    private fun read(file: File): Bitmap? = if (file.exists()) BitmapFactory.decodeFile(file.path) else null

    private companion object { const val LIGHT = "light" }
}

private val FILTER = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

// All of these are on a page 1000 wide.

/** The picture of a walker is 280 by 320, for one of 240 whose feet are at (134, 298). */
internal fun Canvas.drawInkFigure(image: Bitmap, at: InkHomeSize.Place) {
    val k = at.height / InkWalker.HEIGHT
    val left = at.x - InkWalker.FEET.x * k
    val top = at.y - InkWalker.FEET.y * k
    drawBitmap(image, null, RectF(left.toFloat(), top.toFloat(), (left + InkWalker.WIDE * k).toFloat(), (top + InkWalker.TALL * k).toFloat()), FILTER)
}

private fun Canvas.drawInkLantern(image: Bitmap, window: InkHomeWindow) {
    val k = window.size.figure / 330 * 0.8
    val at = window.lantern
    val left = at.x - InkFloatingLantern.WATERLINE.x * k
    val top = at.y - InkFloatingLantern.WATERLINE.y * k
    drawBitmap(image, null, RectF(left.toFloat(), top.toFloat(), (left + InkFloatingLantern.WIDE * k).toFloat(), (top + InkFloatingLantern.TALL * k).toFloat()), FILTER)
}

/** The full moon as it lies on a lake, [shown] of it from 0 to 1. */
internal fun Canvas.drawInkReflection(image: Bitmap, at: InkHomeSize.Moon, shown: Double = 1.0) {
    val k = at.radius / InkReflection.RADIUS
    val left = at.x - InkReflection.WIDTH * k / 2
    val top = at.y - InkReflection.MIDDLE * k
    val box = RectF(left.toFloat(), top.toFloat(), (left + InkReflection.WIDTH * k).toFloat(), (top + InkReflection.HEIGHT * k).toFloat())
    drawBitmap(image, null, box, Paint(FILTER).apply { alpha = (255 * 0.88 * shown).toInt() })
}

/** As much of the moon as the sun reaches, and its light in the air around it. */
private fun Canvas.drawInkMoon(image: Bitmap, moon: InkHomeSize.Moon, moment: InkHomeMoment, alpha: Double) {
    val wide = (moon.radius * InkWholeMoon.MIDDLE * 2 / InkWholeMoon.RADIUS).toFloat()
    val x = moon.x.toFloat()
    val y = moon.y.toFloat()
    val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        val bright = Color.argb((255 * 0.4 * moment.lit).toInt(), 255, 255, 255)
        shader = RadialGradient(x, y, wide, intArrayOf(bright, bright, Color.argb(0, 255, 255, 255)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
    }
    drawCircle(x, y, wide, halo)

    val side = if (moment.isRightSide) 1 else -1
    val lit = Path()
    val turns = (0..40).map { -PI / 2 + it / 40.0 * PI }
    fun add(turn: Double, width: Double) {
        val px = (moon.x + side * cos(turn) * moon.radius * width).toFloat()
        val py = (moon.y + sin(turn) * moon.radius).toFloat()
        if (lit.isEmpty) lit.moveTo(px, py) else lit.lineTo(px, py)
    }
    turns.forEach { add(it, 1.0) }
    turns.asReversed().forEach { add(it, 1 - 2 * moment.lit) }
    lit.close()
    val box = RectF(x - wide / 2, y - wide / 2, x + wide / 2, y + wide / 2)
    val layer = saveLayer(box, Paint().apply { this.alpha = (255 * alpha).toInt() })
    // The line between light and shadow is soft.
    drawPath(lit, Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(2f, BlurMaskFilter.Blur.NORMAL) })
    drawBitmap(image, null, box, Paint(FILTER).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) })
    restoreToCount(layer)
}

/** Away from here, along the trail, and smaller the farther they are. */
private fun Canvas.drawInkFootprints(window: InkHomeWindow, isDark: Boolean) {
    for (step in 0 until 9) {
        val part = window.part(0.12 + 0.075 * step)
        drawInkFootprint(step, window.size.trail(part), window.size.trail(part + 0.02), window.size.trailWidth, near = part.pow(0.8), isDark)
    }
}

/** One of a pair, on the way from [here] to [next]. [near] is 1 where the trail leaves the picture, and it is [half] of itself wide there. */
internal fun Canvas.drawInkFootprint(step: Int, here: EmakiPoint, next: EmakiPoint, half: Double, near: Double, isDark: Boolean) {
    val side = if (step % 2 == 0) 1 else -1
    val x = (here.x + side * half * 0.42 * (0.25 + near)).toFloat()
    val y = here.y.toFloat()
    val wide = (half * 0.5 * (0.3 + near) / 2).toFloat()
    val long = (half * 0.95 * (0.3 + near) / 2).toFloat()
    save()
    rotate(Math.toDegrees(atan2(next.y - here.y, next.x - here.x) + PI / 2).toFloat(), x, y)
    drawOval(RectF(x - wide, y - long, x + wide, y + long), Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (isDark) Color.WHITE else Color.rgb(61, 69, 84)
        alpha = (255 * min(1.0, 0.25 + 0.4 * near)).toInt()
    })
    restore()
}
