// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import java.util.Locale
import org.walktalkmeditate.pilgrim.R

/**
 * The still image that leaves the phone: the painting on its paper, the
 * moon's name, and a seal once the moon has ended.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiPrint.swift:4-40@6b112a5`.
 */
internal class EmakiPrint(private val context: Context) {
    fun image(painting: EmakiPainting, name: String, isFinished: Boolean): Bitmap {
        val image = createBitmap(WIDTH, HEIGHT)
        val canvas = Canvas(image)
        canvas.drawColor(PAPER)
        canvas.drawBitmap(painting.image, MARGIN, MARGIN, Paint(Paint.FILTER_BITMAP_FLAG))
        val middle = MARGIN + EmakiCanvas.HEIGHT + 75f
        val words = text(ResourcesCompat.getFont(context, R.font.cormorant_garamond_variable), 38f, INK)
        canvas.drawText(name, MARGIN, middle - words.middle(), words)
        if (isFinished) stamp(canvas, left = WIDTH - MARGIN - SEAL, top = middle - SEAL / 2)
        return image
    }

    /** A walker's seal: 歩, to walk. */
    private fun stamp(canvas: Canvas, left: Float, top: Float) {
        canvas.drawRoundRect(left, top, left + SEAL, top + SEAL, 9f, 9f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = VERMILION })
        val sign = text(Typeface.create(Typeface.SERIF, 600, false), 50f, PAPER).apply {
            // Or a phone set to Chinese draws it in the Chinese way.
            textLocale = Locale.JAPANESE
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("歩", left + SEAL / 2, top + SEAL / 2 - sign.middle(), sign)
    }

    private fun text(face: Typeface?, size: Float, ink: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = face
        textSize = size
        color = ink
    }

    private fun Paint.middle() = (ascent() + descent()) / 2

    companion object {
        const val MARGIN = 60f
        const val SEAL = 72f
        const val WIDTH = EmakiCanvas.WIDTH + 120
        const val HEIGHT = EmakiCanvas.HEIGHT + 210
        val PAPER = Color.rgb(246, 241, 231)
        private val INK = Color.argb(204, 43, 38, 36)
        private val VERMILION = Color.rgb(179, 56, 41)
    }
}
