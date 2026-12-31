// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.content.res.ResourcesCompat
import kotlin.math.min
import kotlin.math.roundToInt
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.ink.InkAir
import org.walktalkmeditate.pilgrim.core.ink.InkFilm
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkWalker

/**
 * One picture of the film of a year, for the screen and for the file alike.
 *
 * Ported from `Pilgrim/Scenes/Ink/InkFilmPainter.swift`.
 *
 * @param figures those of the Journal, with the greeting.
 * @param words stand under the year at the end.
 */
internal class InkFilmPainter(context: Context, val film: InkFilm, picture: Bitmap, figures: List<Bitmap>, private val paper: InkPaper, private val words: String?) {
    /** Not every phone can draw one picture as tall as a year. */
    private val pieces: List<ImageBitmap> = (0 until picture.height step PIECE).map { top ->
        Bitmap.createBitmap(picture, 0, top, picture.width, min(PIECE, picture.height - top)).asImageBitmap()
    }
    private val figures = figures.map { it.asImageBitmap() }
    private val isDark = paper != InkPaper.LIGHT
    private val title = "${film.year.year}"
    private val large = letters(context, R.font.cormorant_garamond_variable, 600, 148f, InkColors.ink(paper))
    private val small = letters(context, R.font.lato_regular, 400, 36f, InkColors.quiet(paper))

    private fun letters(context: Context, font: Int, weight: Int, size: Float, color: Color) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(ResourcesCompat.getFont(context, font), weight, false)
        textSize = size
        this.color = color.toArgb()
        textAlign = Paint.Align.CENTER
        setShadowLayer(26f, 0f, 0f, InkColors.paper(paper).toArgb())
    }

    fun DrawScope.paint(time: Double) {
        val now = film.at(time)
        val scale = size.width / now.width.toFloat()
        val top = now.bottom + now.height
        drawRect(InkColors.paper(paper))
        // On whole pixels, or a hair of paper would show between two pieces.
        val first = ((top - film.height) * scale).roundToInt()
        val left = (-now.left * scale).roundToInt()
        pieces.forEachIndexed { index, piece ->
            val from = first + (index * PIECE * scale).roundToInt()
            val to = first + ((index * PIECE + piece.height) * scale).roundToInt()
            if (to > 0 && from < size.height) drawImage(
                piece, dstOffset = IntOffset(left, from), dstSize = IntSize((piece.width * scale).roundToInt(), to - from), filterQuality = FilterQuality.Medium,
            )
        }
        paintAir(now, time, scale)
        paintWalker(now, Offset(((now.x - now.left) * scale).toFloat(), ((top - now.up) * scale).toFloat()), scale)
        write(title, large, now.opening, size.height * 0.2f)
        if (now.closing <= 0) return
        // It rises from below, so that the year stands on paper and not on hills.
        val mist = InkColors.paper(paper)
        val strength = now.closing.toFloat()
        drawRect(
            Brush.verticalGradient(
                0f to mist.copy(alpha = 0f), 0.45f to mist.copy(alpha = 0.86f * strength), 1f to mist.copy(alpha = 0.96f * strength), startY = size.height * 0.6f, endY = size.height,
            ),
            topLeft = Offset(0f, size.height * 0.6f),
        )
        write(title, large, now.closing, size.height * (if (words == null) 0.86f else 0.83f))
        words?.let { write(it, small, now.closing, size.height * 0.83f + size.width * 0.13f) }
    }

    /** Between two seasons the air clears before the next comes. */
    private fun DrawScope.paintAir(now: InkFilm.Moment, time: Double, scale: Float) {
        val air = InkAir.of(now.day, isDark) ?: return
        val since = (0 until 12).firstOrNull { InkAir.of(film.at(time - it * 0.1).day, isDark) != air } ?: 12
        for (index in 0 until air.count) {
            // The land counts upward here, and what falls falls all the same.
            val mote = air.mote(index, time, -now.bottom, now.height)
            val alpha = (mote.alpha * since / 12).toFloat()
            if (alpha < 0.01f) continue
            val at = Offset(((mote.x - now.left) * scale).toFloat(), ((mote.y + now.bottom) * scale).toFloat())
            drawMote(air, at, (mote.size * scale * MOTE_POINT).toFloat(), mote.turn, isDark, alpha)
        }
    }

    private fun DrawScope.paintWalker(now: InkFilm.Moment, feet: Offset, scale: Float) {
        val figure = figures.getOrNull(now.figure) ?: return
        val unit = 104 * scale / InkWalker.HEIGHT.toFloat()
        withTransform({
            translate(feet.x, feet.y)
            scale(if (now.isTurned) -1f else 1f, 1f, Offset.Zero)
        }) {
            drawImage(
                figure, dstOffset = IntOffset((-InkWalker.FEET.x * unit).roundToInt(), (-InkWalker.FEET.y * unit).roundToInt()),
                dstSize = IntSize((InkWalker.WIDE * unit).roundToInt(), (InkWalker.TALL * unit).roundToInt()), filterQuality = FilterQuality.Medium,
            )
        }
    }

    /** Letters are measured for a page as wide as the file. [y] is their middle. */
    private fun DrawScope.write(text: String, all: Paint, alpha: Double, y: Float) {
        if (alpha < 0.01) return
        // The screen and the file may be painted at the same time.
        val letters = Paint(all)
        val scale = size.width / InkFilm.WIDE
        letters.alpha = (alpha * 255).roundToInt()
        val canvas = drawContext.canvas.nativeCanvas
        canvas.save()
        canvas.translate(size.width / 2, y)
        canvas.scale(scale, scale)
        val down = -(letters.ascent() + letters.descent()) / 2
        repeat(2) { canvas.drawText(text, 0f, down, letters) }
        canvas.restore()
    }

    private companion object { const val PIECE = 1000 }
}
