// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.paintPilgrim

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
    private const val ACROSS = 3

    /** Standing first, then the steps, each a little further than the one before. */
    fun paint(paper: InkPaper, isNight: Boolean): List<Bitmap> {
        val box = EmakiCanvas.Box(0.0, 0.0, (WIDE * ACROSS).toDouble(), TALL * 3.0)
        val sheet = InkCutOut.image(box, light = light(paper, isNight)) { stage ->
            for (index in 0..STEPS) {
                stage.paintPilgrim(
                    index % ACROSS * WIDE + FEET.x, index / ACROSS * TALL + FEET.y, HEIGHT, facing = 1.0,
                    step = if (index == 0) null else (index - 1) / STEPS.toDouble(),
                )
            }
        }
        return (0..STEPS).map { Bitmap.createBitmap(sheet, it % ACROSS * WIDE, it / ACROSS * TALL, WIDE, TALL) }
    }

    private fun light(paper: InkPaper, isNight: Boolean) = when (paper) {
        InkPaper.LIGHT -> if (isNight) EmakiPigment(0.86, 0.9, 0.96) else EmakiPigment(1.0, 1.0, 1.0)
        InkPaper.DARK -> EmakiPigment(0.66, 0.68, 0.72)
        InkPaper.CONSTELLATION -> EmakiPigment(0.6, 0.61, 0.78)
    }
}
