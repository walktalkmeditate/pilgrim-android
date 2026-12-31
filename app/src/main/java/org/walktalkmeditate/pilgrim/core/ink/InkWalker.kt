// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import kotlin.math.max
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiShape
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStage
import org.walktalkmeditate.pilgrim.core.emaki.curve
import org.walktalkmeditate.pilgrim.core.emaki.fill
import org.walktalkmeditate.pilgrim.core.emaki.mix
import org.walktalkmeditate.pilgrim.core.emaki.paintPilgrim
import org.walktalkmeditate.pilgrim.core.emaki.smoothstep
import org.walktalkmeditate.pilgrim.core.emaki.stroke
import org.walktalkmeditate.pilgrim.core.emaki.taper

/**
 * The walker as pictures with nothing behind them, so that they can stand in
 * front of any land.
 *
 * Ported from `Pilgrim/Models/Ink/InkWalker.swift`.
 */
internal object InkWalker {
    /** Around the feet, for a walker of [HEIGHT]. */
    const val HEIGHT = 240.0
    const val WIDE = 280
    const val TALL = 320
    val FEET = EmakiPoint(134.0, 298.0)
    const val STEPS = 8
    const val SEATS = 3
    const val GREETINGS = 5
    private const val ACROSS = 3

    /** Standing first, then the steps, each a little further than the one before, and then the pictures of sitting down. */
    fun paint(paper: InkPaper, isNight: Boolean): List<Bitmap> {
        val box = EmakiCanvas.Box(0.0, 0.0, (WIDE * ACROSS).toDouble(), TALL * 4.0)
        val sheet = InkCutOut.image(box, light = light(paper, isNight)) { stage ->
            for (index in 0..STEPS + SEATS) {
                val x = index % ACROSS * WIDE + FEET.x
                val y = index / ACROSS * TALL + FEET.y
                if (index > STEPS) stage.paintResting(x, y, HEIGHT, depth = listOf(0.4, 0.75, 1.0)[index - STEPS - 1])
                else stage.paintPilgrim(x, y, HEIGHT, facing = 1.0, step = if (index == 0) null else (index - 1) / STEPS.toDouble())
            }
        }
        return (0..STEPS + SEATS).map { Bitmap.createBitmap(sheet, it % ACROSS * WIDE, it / ACROSS * TALL, WIDE, TALL) }
    }

    fun light(paper: InkPaper, isNight: Boolean) = when (paper) {
        InkPaper.LIGHT -> if (isNight) EmakiPigment(0.86, 0.9, 0.96) else EmakiPigment(1.0, 1.0, 1.0)
        InkPaper.DARK -> EmakiPigment(0.66, 0.68, 0.72)
        InkPaper.CONSTELLATION -> EmakiPigment(0.6, 0.61, 0.78)
    }
}

/** The walker on their way down to the ground, [depth] from 0 to 1, with the staff laid beside them at the end. */
private fun EmakiStage.paintResting(x: Double, y: Double, h: Double, depth: Double) {
    val box = EmakiCanvas.Box(x - h, y - h * 1.4, x + h * 1.1, y + h * 0.3)
    val lower = 0.31 * depth
    fun at(a: Double, c: Double) = EmakiPoint(x + a * h, y - c * h)
    val robe = EmakiShape().move(at(-0.05, 0.74 - lower))
        .curve(at(-0.21 - 0.13 * depth, 0.05 - 0.04 * depth), at(-0.24 - 0.03 * depth, 0.4 - lower * 0.7))
        .curve(at(0.17 + 0.17 * depth, 0.05 - 0.04 * depth), at(0.0, 0.05 - 0.09 * depth))
        .curve(at(0.08, 0.74 - lower), at(0.19 + 0.05 * depth, 0.45 - lower)).close()
    brush.alpha = 1.0
    brush.fill(robe)
    canvas.wipe(EmakiPigment(0.97, 0.955, 0.92), 0.95, box)
    brush.lineWidth = max(0.8, h * 0.028)
    brush.stroke(robe)
    if (depth < 0.6) {
        taper(listOf(at(-0.08, 0.1), at(-0.1, 0.0)), from = h * 0.07, to = h * 0.05)
        taper(listOf(at(0.08, 0.1), at(0.11, 0.0)), from = h * 0.07, to = h * 0.05)
        taper(listOf(at(0.02, 0.6 - lower), at(0.15, 0.46 - lower), at(0.27, 0.5 - lower)), from = h * 0.045, to = h * 0.03)
    } else {
        taper(listOf(at(0.05, 0.56 - lower), at(0.13, 0.42 - lower), at(0.02, 0.36 - lower)), from = h * 0.042, to = h * 0.03)
    }
    val fall = smoothstep(0.3, 1.0, depth)
    taper(
        listOf(at(mix(0.29, 0.6, fall), mix(0.92, 0.02, fall)), at(mix(0.25, -0.34, fall), mix(0.0, -0.015, fall))), from = h * 0.028, to = h * 0.024,
    )
    canvas.press(EmakiPigment.SUMI, 1.5, box, grain = 0.25)

    val hat = EmakiShape().move(at(-0.31, 0.7 - lower)).curve(at(0.02, 1.02 - lower), at(-0.06, 0.86 - lower))
        .curve(at(0.34, 0.72 - lower), at(0.12, 0.86 - lower)).curve(at(-0.31, 0.7 - lower), at(0.02, 0.63 - lower))
    brush.fill(hat)
    canvas.wipe(canvas.paper, 0.95, box)
    brush.fill(hat)
    canvas.press(EmakiPigment.HAT_RED, 1.5, box, grain = 0.15)
}
