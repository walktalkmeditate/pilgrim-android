// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import android.graphics.Path
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiShape
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStage
import org.walktalkmeditate.pilgrim.core.emaki.fill
import org.walktalkmeditate.pilgrim.core.emaki.stroke
import org.walktalkmeditate.pilgrim.core.emaki.taper

private const val ACROSS = 3

/**
 * From noticing somebody to the hat in the air.
 *
 * Ported from `Pilgrim/Models/Ink/InkWalker+Greeting.swift`.
 */
internal fun InkWalker.paintGreeting(paper: InkPaper, isNight: Boolean): List<Bitmap> {
    val box = EmakiCanvas.Box(0.0, 0.0, (WIDE * ACROSS).toDouble(), TALL * 2.0)
    val sheet = InkCutOut.image(box, light = light(paper, isNight)) { stage ->
        for (index in 0 until GREETINGS) {
            stage.paintGreeting(index % ACROSS * WIDE + FEET.x, index / ACROSS * TALL + FEET.y, HEIGHT, greet = (index + 1) / GREETINGS.toDouble())
        }
    }
    return (0 until GREETINGS).map { Bitmap.createBitmap(sheet, it % ACROSS * WIDE, it / ACROSS * TALL, WIDE, TALL) }
}

/** The staff set down, the hat lifted off a little, and the face turned up. [greet] from 0 to 1. */
private fun EmakiStage.paintGreeting(x: Double, y: Double, h: Double, greet: Double) {
    val box = EmakiCanvas.Box(x - h, y - h * 1.4, x + h, y + h * 0.3)
    fun at(a: Double, c: Double) = EmakiPoint(x + a * h, y - c * h)
    val robe = EmakiShape().move(at(-0.05, 0.74)).curve(at(-0.21, 0.05), at(-0.24, 0.4)).line(at(0.17, 0.05)).curve(at(0.08, 0.74), at(0.19, 0.45)).close()
    brush.alpha = 1.0
    brush.fill(robe)
    // The head is only seen while the hat is up.
    val head = EmakiShape().apply {
        path.addOval((x - 0.065 * h).toFloat(), (y - 0.9 * h).toFloat(), (x + 0.105 * h).toFloat(), (y - 0.72 * h).toFloat(), Path.Direction.CW)
    }
    brush.fill(head)
    canvas.wipe(EmakiPigment(0.97, 0.955, 0.92), 0.95, box)
    brush.lineWidth = max(0.8, h * 0.028)
    brush.stroke(robe)
    brush.stroke(head)
    taper(listOf(at(-0.08, 0.1), at(-0.1, 0.0)), from = h * 0.07, to = h * 0.05)
    taper(listOf(at(0.08, 0.1), at(0.11, 0.0)), from = h * 0.07, to = h * 0.05)
    // The staff comes upright.
    taper(listOf(at(0.02, 0.6), at(0.15, 0.46), at(0.27 + 0.02 * greet, 0.5 + 0.03 * greet)), from = h * 0.045, to = h * 0.03)
    taper(listOf(at(0.29 + 0.01 * greet, 0.92 + 0.02 * greet), at(0.25 + 0.05 * greet, 0.0)), from = h * 0.028, to = h * 0.024)
    val turn = -0.3 * greet
    fun hat(a: Double, c: Double): EmakiPoint {
        val dx = a - 0.02
        val dy = c - 0.78
        return at(0.02 - 0.05 * greet + dx * cos(turn) - dy * sin(turn), 0.78 + 0.17 * greet + dx * sin(turn) + dy * cos(turn))
    }
    if (greet > 0.05) {
        brush.alpha = 1.0
        taper(listOf(at(-0.06, 0.6), at(-0.2, 0.62 + 0.05 * greet), hat(-0.24, 0.72)), from = h * 0.045, to = h * 0.03)
    }
    canvas.press(EmakiPigment.SUMI, 1.5, box, grain = 0.25)

    val shape = EmakiShape().move(hat(-0.31, 0.7)).curve(hat(0.02, 1.02), hat(-0.06, 0.86)).curve(hat(0.34, 0.72), hat(0.12, 0.86))
        .curve(hat(-0.31, 0.7), hat(0.02, 0.63))
    brush.alpha = 1.0
    brush.fill(shape)
    canvas.wipe(canvas.paper, 0.95, box)
    brush.fill(shape)
    canvas.press(EmakiPigment.HAT_RED, 1.5, box, grain = 0.15)
}
