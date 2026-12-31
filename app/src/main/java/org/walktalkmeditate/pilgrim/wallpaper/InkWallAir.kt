// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.wallpaper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.ceil
import org.walktalkmeditate.pilgrim.core.ink.InkAir
import org.walktalkmeditate.pilgrim.core.ink.InkToday
import org.walktalkmeditate.pilgrim.core.ink.InkWallMoment
import org.walktalkmeditate.pilgrim.core.ink.InkWallPage
import org.walktalkmeditate.pilgrim.ui.ink.MOTE_POINT
import org.walktalkmeditate.pilgrim.ui.ink.drawMote

/**
 * The air over the wallpaper, the same as over Path. What falls is painted
 * once, as small as it is, and that picture is put wherever one of them is:
 * nothing is made while it moves.
 */
internal class InkWallAir private constructor(private val kind: InkAir, private val isDark: Boolean, private val unit: Double) {
    private val image: Bitmap
    private val half: Float
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val mote = InkAir.Mote()

    init {
        val point = (InkAir.LARGEST * MOTE_POINT * unit).toFloat()
        val side = 2 * ceil(point * (if (kind == InkAir.RAIN) 16 else 8)).toInt()
        half = side / 2f
        image = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = androidx.compose.ui.graphics.Canvas(image.asImageBitmap())
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(side.toFloat(), side.toFloat())) {
            drawMote(kind, Offset(half, half), point, 0.0, isDark, 1f)
        }
        // Now, and not in the first frame that shows it.
        image.prepareToDraw()
    }

    /** It has its place on the land and comes down with it. The way along the valley does not move it. */
    fun draw(canvas: Canvas, page: InkWallPage, moment: InkWallMoment, strength: Double) {
        for (index in 0 until kind.count) {
            kind.mote(index, moment.time, moment.top, page.seen, mote)
            val alpha = mote.alpha * strength
            if (alpha < 0.01) continue
            val scale = (mote.size / InkAir.LARGEST).toFloat()
            canvas.save()
            canvas.translate(((mote.x - InkWallPage.SIDE) * page.unit).toFloat(), ((mote.y - moment.top) * page.unit).toFloat())
            canvas.rotate((mote.turn * 180 / PI).toFloat())
            canvas.scale(scale, scale)
            paint.alpha = (255 * alpha).toInt()
            canvas.drawBitmap(image, -half, -half, paint)
            canvas.restore()
        }
    }

    companion object {
        /** Null while the air is clear, and [last] when it is the same. */
        fun of(today: InkToday, unit: Double, last: InkWallAir? = null): InkWallAir? {
            val kind = today.air ?: return null
            return last?.takeIf { it.kind == kind && it.isDark == today.isDarkInAir && it.unit == unit } ?: InkWallAir(kind, today.isDarkInAir, unit)
        }
    }
}
