// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import android.graphics.Matrix
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStage
import org.walktalkmeditate.pilgrim.core.emaki.clamp

/**
 * A picture with nothing behind it.
 *
 * Ported from `Pilgrim/Models/Ink/InkCutOut.swift`.
 */
internal object InkCutOut {
    /**
     * Painted once on white and once on black. Where the two agree the paint
     * is thick, and where they differ the land shows through.
     *
     * @param shift how far left of its place the paint is put, where the canvas ends before the picture does.
     */
    fun image(box: EmakiCanvas.Box, shift: Double = 0.0, light: EmakiPigment, paint: (EmakiStage) -> Unit): Bitmap {
        val width = (box.x1 - box.x0).toInt()
        val height = (box.y1 - box.y0).toInt()
        val left = (box.x0 - shift).toInt()
        val top = box.y0.toInt()

        /** Only this part is kept, so that there is never more than one whole canvas. */
        fun painted(color: Double): FloatArray {
            val stage = InkPainter.stage()
            stage.canvas.fill(EmakiPigment(color, color, color))
            stage.brush.placed(Matrix().apply { setTranslate(-shift.toFloat(), 0f) }) { paint(stage) }
            stage.brush.recycle()
            val pixels = stage.canvas.pixels
            return FloatArray(width * height * 3) { pixels[((it / 3 / width + top) * EmakiCanvas.WIDTH + it / 3 % width + left) * 3 + it % 3] }
        }
        val onWhite = painted(1.0)
        val onBlack = painted(0.0)
        val lights = doubleArrayOf(light.x, light.y, light.z)
        val colors = IntArray(width * height) { place ->
            val from = place * 3
            val through = (0..2).sumOf { (onWhite[from + it] - onBlack[from + it]).toDouble() } / 3
            val alpha = clamp(1 - through)
            (0..2).fold((255 * alpha).toInt()) { color, channel ->
                // Android wants colors as they are before the paint is thinned.
                (color shl 8) or (if (alpha > 0.004) (255 * clamp(onBlack[from + channel] * lights[channel] / alpha)).toInt() else 0)
            }
        }
        return Bitmap.createBitmap(colors, width, height, Bitmap.Config.ARGB_8888)
    }
}
