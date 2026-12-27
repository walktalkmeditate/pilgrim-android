// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.etegami

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.graphics.Color
import org.walktalkmeditate.pilgrim.ui.design.seals.SealPainter
import org.walktalkmeditate.pilgrim.ui.design.seals.SealSpec

/**
 * Draws a goshuin seal off screen, into its own bitmap or onto a card.
 * Callers pass the tint, since the spec's own `ink` may still be the
 * `Color.Transparent` placeholder.
 */
internal object EtegamiSealBitmapRenderer {

    /** A new [Bitmap] of [sizePx] × [sizePx] holding the seal alone. */
    fun renderToBitmap(
        spec: SealSpec,
        ink: Color,
        sizePx: Int,
        context: Context,
    ): Bitmap {
        require(sizePx > 0) { "sizePx must be > 0 (got $sizePx)" }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        SealPainter(spec, context).draw(Canvas(bitmap), ink, sizePx.toFloat())
        return bitmap
    }

    /** The seal on an existing [canvas], [sizePx] across, centered on ([cx], [cy]). */
    fun drawCentered(
        canvas: Canvas,
        spec: SealSpec,
        ink: Color,
        cx: Float,
        cy: Float,
        sizePx: Float,
        context: Context,
    ) {
        canvas.save()
        canvas.translate(cx - sizePx / 2f, cy - sizePx / 2f)
        SealPainter(spec, context).draw(canvas, ink, sizePx)
        canvas.restore()
    }
}
