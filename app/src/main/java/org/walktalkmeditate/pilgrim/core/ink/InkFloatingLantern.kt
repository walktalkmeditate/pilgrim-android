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
 * A paper lantern afloat, for a walk on this day in another year. A picture
 * with nothing behind it, because the water stays when it goes.
 *
 * Ported from `Pilgrim/Models/Ink/InkPainter+Lantern.swift`.
 */
internal object InkFloatingLantern {
    const val WIDE = 150
    const val TALL = 190
    val WATERLINE = EmakiPoint(75.0, 128.0)

    fun paint(isDark: Boolean): Bitmap {
        val box = EmakiCanvas.Box(0.0, 0.0, WIDE.toDouble(), TALL.toDouble())
        return InkCutOut.image(box, light = EmakiPigment(1.0, 1.0, 1.0)) { stage ->
            val brush = stage.brush
            val x = WATERLINE.x
            val y = WATERLINE.y
            val h = 66.0
            fun at(u: Double, v: Double) = EmakiPoint(x + u * h, y - v * h)
            // Its light on the water, broken by the ripples.
            for (step in 0 until 5) {
                brush.alpha = 0.55 - step * 0.09
                brush.ellipse(x + (if (step % 2 == 0) 2 else -3), y + 10 + step * 9.0, h * (0.36 - step * 0.045), 2.4)
            }
            stage.canvas.wipe(EmakiPigment(1.0, 0.82, 0.48), if (isDark) 0.8 else 0.95, box)
            val body = EmakiShape().move(at(-0.3, 0.08)).curve(at(-0.27, 0.92), control = at(-0.36, 0.5)).line(at(0.27, 0.92))
                .curve(at(0.3, 0.08), control = at(0.36, 0.5)).close()
            brush.alpha = 1.0
            brush.fill(body)
            stage.canvas.wipe(EmakiPigment(1.0, 0.87, 0.6), 1.0, box)
            // Brightest where the flame is.
            brush.alpha = 0.85
            brush.ellipse(x, y - h * 0.4, h * 0.16, h * 0.24)
            stage.canvas.wipe(EmakiPigment(1.0, 0.97, 0.84), 0.9, box)
            brush.alpha = 0.7
            for (v in listOf(0.08, 0.92)) stage.taper(listOf(at(-0.3, v), at(0.3, v)), from = 3.0, to = 3.0)
            for (u in listOf(-0.1, 0.1)) stage.taper(curve(at(u, 0.08), at(u * 1.2, 0.5), at(u, 0.92)), from = 1.4, to = 1.4)
            brush.lineWidth = 2.0
            brush.stroke(body)
            stage.canvas.press(EmakiPigment.RUST.blended(EmakiPigment.SUMI, 0.35), 1.1, box, grain = 0.2)
            // The board that carries it.
            brush.alpha = 1.0
            stage.taper(listOf(at(-0.46, 0.03), at(0.46, 0.03)), from = 6.0, to = 6.0)
            stage.canvas.press(EmakiPigment.SUMI.blended(EmakiPigment.RUST, 0.3), 1.2, box, grain = 0.2)
        }
    }
}
