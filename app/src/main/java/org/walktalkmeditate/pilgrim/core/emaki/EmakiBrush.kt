// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * The scratch sheet where small shapes are drawn before they are pressed onto
 * the paper as ink. It keeps only coverage, and speaks in page units as Core
 * Graphics does on iOS, so the scenes read the same on both sides.
 */
internal class EmakiBrush(private val width: Int, private val height: Int) {
    private val sheet = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8)
    private val canvas = Canvas(sheet)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeMiter = 10f }
    private val current = Path()
    private val stride = sheet.rowBytes
    private val read = ByteBuffer.wrap(ByteArray(stride * height))

    var alpha: Double = 1.0
        set(value) {
            field = value
            paint.alpha = (clamp(value) * 255).roundToInt()
        }

    var lineWidth: Double = 1.0
        set(value) {
            field = value
            paint.strokeWidth = value.toFloat()
        }

    var isRound: Boolean = false
        set(value) {
            field = value
            paint.strokeCap = if (value) Paint.Cap.ROUND else Paint.Cap.BUTT
        }

    fun move(to: EmakiPoint) = current.moveTo(to.x.toFloat(), to.y.toFloat())
    fun line(to: EmakiPoint) = current.lineTo(to.x.toFloat(), to.y.toFloat())
    fun curve(to: EmakiPoint, control: EmakiPoint) =
        current.quadTo(control.x.toFloat(), control.y.toFloat(), to.x.toFloat(), to.y.toFloat())

    fun close() = current.close()
    fun add(path: Path) = current.addPath(path)

    fun polygon(points: List<EmakiPoint>) {
        points.firstOrNull()?.let(::move)
        for (index in 1 until points.size) line(points[index])
        close()
    }

    fun fill() = draw(Paint.Style.FILL)
    fun stroke() = draw(Paint.Style.STROKE)

    private fun draw(style: Paint.Style) {
        paint.style = style
        canvas.drawPath(current, paint)
        current.rewind()
    }

    /** A straight stroke, without the cost of a path. */
    fun stroke(from: EmakiPoint, to: EmakiPoint) {
        paint.style = Paint.Style.STROKE
        canvas.drawLine(from.x.toFloat(), from.y.toFloat(), to.x.toFloat(), to.y.toFloat(), paint)
    }

    fun fillRect(x: Double, y: Double, width: Double, height: Double, corner: Double = 0.0) {
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(
            x.toFloat(), y.toFloat(), (x + width).toFloat(), (y + height).toFloat(), corner.toFloat(), corner.toFloat(), paint,
        )
    }

    /** Center, radii, and a turn in radians. */
    fun ellipse(x: Double, y: Double, rx: Double, ry: Double, turn: Double = 0.0) {
        paint.style = Paint.Style.FILL
        fun oval() = canvas.drawOval((x - rx).toFloat(), (y - ry).toFloat(), (x + rx).toFloat(), (y + ry).toFloat(), paint)
        if (turn == 0.0) return oval()
        val saved = canvas.save()
        canvas.rotate(Math.toDegrees(turn).toFloat(), x.toFloat(), y.toFloat())
        oval()
        canvas.restoreToCount(saved)
    }

    /** Draws with the sheet moved, turned and scaled as [place] says. */
    fun placed(place: Matrix, draw: () -> Unit) {
        val saved = canvas.save()
        canvas.concat(place)
        val join = paint.strokeJoin
        draw()
        paint.strokeJoin = join
        canvas.restoreToCount(saved)
    }

    fun roundJoins() {
        paint.strokeJoin = Paint.Join.ROUND
    }

    /** What has been drawn, one byte for each pixel, in rows of [stride]. Valid until the next call. */
    fun coverage(): ByteArray {
        read.rewind()
        sheet.copyPixelsToBuffer(read)
        return read.array()
    }

    val rowBytes: Int get() = stride

    fun clean() = sheet.eraseColor(0)

    fun recycle() = sheet.recycle()
}
