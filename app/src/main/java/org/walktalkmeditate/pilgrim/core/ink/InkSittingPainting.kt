// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import android.graphics.Canvas
import kotlin.math.min
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiGround
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLake
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMonth
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.paintLake
import org.walktalkmeditate.pilgrim.core.emaki.paintMoonIn
import org.walktalkmeditate.pilgrim.core.emaki.shore
import org.walktalkmeditate.pilgrim.core.emaki.veiled

// Ported from `Pilgrim/Models/Ink/InkPainter+Sitting.swift`.

/** Slow enough that callers must stay off the main thread. Null when it is no longer wanted. */
internal fun InkPainter.paint(sitting: InkSitting, isWanted: () -> Boolean = { true }): Bitmap? {
    val sheet = Bitmap.createBitmap(EmakiCanvas.WIDTH, sitting.tall.toInt(), Bitmap.Config.ARGB_8888)
    // Nothing shines through it, and the phone has less to do for every picture.
    sheet.setHasAlpha(false)
    val whole = Canvas(sheet)
    for (window in 0 until sitting.windowCount) {
        val image = paint(sitting, window, isWanted)
        if (image == null) {
            sheet.recycle()
            return null
        }
        whole.drawBitmap(image, 0f, window * EmakiCanvas.HEIGHT.toFloat(), null)
        image.recycle()
    }
    return sheet
}

private class NearHill(val x: Double, val width: Double, val height: Double, val down: Double, val seed: Double)

private val NEAR_HILLS = listOf(
    NearHill(960.0, 420.0, 90.0, -20.0, 11.1), NearHill(90.0, 560.0, 110.0, 55.0, 4.2), NearHill(620.0, 520.0, 100.0, 340.0, 6.6),
    NearHill(200.0, 520.0, 100.0, 540.0, 9.9),
)

private fun InkPainter.paint(sitting: InkSitting, window: Int, isWanted: () -> Boolean): Bitmap? {
    val stage = stage(isWanted)
    val today = sitting.land
    val canvas = stage.canvas
    val isDark = today.paper != InkPaper.LIGHT
    val land = ground(today)
    canvas.paper = PAPER
    canvas.damp = 1.0
    canvas.isWindow = true
    canvas.top = window * EmakiCanvas.H
    canvas.fill(PAPER)
    stage.ground = EmakiGround.on(today.dayOfYear)
    canvas.paintSky(today)
    stage.paintMountains(today)
    canvas.darken(today)
    val place = sitting.place
    val y = place.y - canvas.top
    if (y > -400 && y < EmakiCanvas.H + 400) {
        stage.veiled(if (isDark || today.night > 0.5) NIGHT_WATER else land) {
            stage.paintLake(sitting.water, x = place.x, y = y, width = place.width, tilt = place.tilt, depth = 0.62, tone = if (isDark) 0.75 else 0.95)
        }
    }
    stage.veiled(land) {
        for (hill in NEAR_HILLS) {
            stage.paintRidge(
                hill.x, hill.width, hill.height, base = sitting.seat.y + hill.down, seed = hill.seed, tone = 0.34, sharp = 0.45, mist = 1.05,
                snow = if (hasSnow(today)) 0.38 else 0.0,
            )
        }
    }
    return canvas.image().also { stage.brush.recycle() }
}

/** How large the moon is in the picture of [reflection], where its middle lies, and where all of it lies on a lake. */
internal object InkReflection {
    const val WIDTH = 420
    const val HEIGHT = 520
    const val RADIUS = 122.0
    const val MIDDLE = 130.0

    /** The widest water of a round walk's lake. Null on a stream, which is too narrow for it. */
    fun on(walk: EmakiMonth.Walk?, x: Double, y: Double, width: Double, tilt: Double): InkHomeSize.Moon? {
        if (walk == null || !walk.isLoop) return null
        val shore = shore(walk.route, x, y, width, tilt)
        val widest = InkSitting.widest(shore)
        val largest = min(widest.away * 0.6, width * 0.11)
        // Its broken light reaches far down and to both sides, and none of it may lie on the land.
        fun isWater(down: Double) = SIDES.all { InkSitting.holds(shore, widest.x + it * largest, down) }
        val bottom = generateSequence(widest.y) { it + 1 }.first { !isWater(it) }
        val top = generateSequence(widest.y) { it - 1 }.first { !isWater(it) }
        val high = bottom - top
        if (high <= 0) return null
        val radius = min(largest, high * 0.92 / 3.2)
        return InkHomeSize.Moon(widest.x, top + high * 0.04 + radius * 0.66, radius)
    }

    private val SIDES = listOf(-0.7, 0.0, 0.7)
}

/** The moon as it lies on the water, with its broken light below it. A picture with nothing behind it, to be cut into strips. */
internal fun InkPainter.reflection(): Bitmap {
    val everywhere = EmakiLake(outline = emptyList(), x = 500.0, y = 500.0, width = 0.0, tilt = 1.0) { _, _ -> true }
    val left = 500.0 - InkReflection.WIDTH / 2
    val top = 500 - InkReflection.MIDDLE
    val box = EmakiCanvas.Box(left, top, left + InkReflection.WIDTH, top + InkReflection.HEIGHT)
    return InkCutOut.image(box, light = EmakiPigment(1.0, 1.0, 1.0)) { it.paintMoonIn(everywhere, InkReflection.RADIUS / 58) }
}
