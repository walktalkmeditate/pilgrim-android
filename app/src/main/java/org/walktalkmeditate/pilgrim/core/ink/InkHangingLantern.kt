// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiShape
import org.walktalkmeditate.pilgrim.core.emaki.curve
import org.walktalkmeditate.pilgrim.core.emaki.fill
import org.walktalkmeditate.pilgrim.core.emaki.stroke
import org.walktalkmeditate.pilgrim.core.emaki.taper

/**
 * The paper lantern on the branch, dark by day and lit at dusk. Its thread is
 * tied where the picture begins.
 *
 * Ported from `Pilgrim/Models/Ink/InkHangingLantern.swift`.
 */
internal object InkHangingLantern {
    const val WIDE = 130
    const val TALL = 160

    fun paint(isLit: Boolean): Bitmap {
        val box = EmakiCanvas.Box(0.0, 0.0, WIDE.toDouble(), TALL.toDouble())
        return InkCutOut.image(box, light = EmakiPigment(1.0, 1.0, 1.0)) { stage ->
            val x = WIDE / 2.0
            val y = 134.0
            val h = 104.0
            val brush = stage.brush
            fun at(u: Double, v: Double) = EmakiPoint(x + u * h, y - v * h)
            val paper = EmakiShape().move(at(-0.24, 0.05)).curve(at(-0.24, 0.95), at(-0.56, 0.5)).line(at(0.24, 0.95)).curve(at(0.24, 0.05), at(0.56, 0.5)).close()
            brush.alpha = 1.0
            brush.fill(paper)
            stage.canvas.wipe(if (isLit) EmakiPigment(1.0, 0.84, 0.53) else EmakiPigment(0.965, 0.935, 0.86), 1.0, box)
            // Brightest where the flame is.
            if (isLit) for ((reach, alpha) in listOf(0.3 to 0.5, 0.2 to 0.7, 0.11 to 0.9)) {
                brush.alpha = alpha
                brush.ellipse(x, y - h * 0.42, h * reach, h * reach * 1.3)
                stage.canvas.wipe(EmakiPigment(1.0, 0.96, 0.8), 0.6, box)
            }
            // Ribs of bamboo under the paper.
            brush.alpha = if (isLit) 0.4 else 0.55
            for (step in 0..4) {
                val v = 0.2 + step * 0.15
                val wide = 0.24 + 0.32 * 2 * v * (1 - v)
                stage.taper(curve(at(-wide, v), at(0.0, v - 0.045), at(wide, v)), from = 1.5, to = 1.5)
            }
            brush.alpha = 0.9
            brush.lineWidth = 2.2
            brush.stroke(paper)
            stage.canvas.press(EmakiPigment.RUST.blended(EmakiPigment.SUMI, 0.4), 1.1, box, grain = 0.2)
            brush.alpha = 1.0
            for (v in listOf(0.02, 0.98)) stage.taper(listOf(at(-0.27, v), at(0.27, v)), from = 9.0, to = 9.0)
            stage.taper(listOf(at(0.0, 1.0), EmakiPoint(x, 0.0)), from = 2.6, to = 2.6)
            stage.taper(listOf(at(0.0, 0.0), at(0.01, -0.2)), from = 5.0, to = 2.0)
            stage.canvas.press(EmakiPigment.SUMI.blended(EmakiPigment.RUST, 0.25), 1.3, box, grain = 0.15)
        }
    }
}
