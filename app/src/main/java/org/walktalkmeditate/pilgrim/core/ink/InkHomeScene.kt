// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import java.time.Instant
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiGround
import org.walktalkmeditate.pilgrim.core.emaki.EmakiMonth
import org.walktalkmeditate.pilgrim.core.emaki.EmakiNoise
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRiverPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRoll
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStage
import org.walktalkmeditate.pilgrim.core.emaki.mix
import org.walktalkmeditate.pilgrim.core.emaki.paintFlow
import org.walktalkmeditate.pilgrim.core.emaki.paintLake
import org.walktalkmeditate.pilgrim.core.emaki.smoothstep
import org.walktalkmeditate.pilgrim.core.emaki.veiled
import org.walktalkmeditate.pilgrim.domain.WalkMode

// Ported from `Pilgrim/Models/Ink/InkHomeScene.swift`.

/** The land of this moon for the home screen, in one light, without the moon and the walker. Plain values. */
internal data class InkHomeScene(val land: Land, val size: InkHomeSize, val paper: InkPaper, val light: InkHomeLight) {
    /**
     * What stays the same in every size and light.
     *
     * @property water the largest water of this moon, or the still pond, and [mark] what its latest walk left.
     */
    @Serializable
    data class Land(val dayOfYear: Double, val water: EmakiMonth.Walk?, val mark: Mark?) {
        @Serializable
        data class Mark(val trace: InkTrace, val seed: Int)

        /** Where the full moon lies on the lake in this [size]. */
        fun reflection(size: InkHomeSize): InkHomeSize.Moon? = size.lake.let { InkReflection.on(water, it.x, it.y, it.width, it.tilt) }

        companion object {
            /** The same water and the same mark as on Path. A moon without water is bare paper there, and here it has the still pond. */
            fun of(roll: EmakiRoll, land: InkLand, now: Instant): Land {
                val room = InkToday.Room(stand = 1000.0, foot = 2174.0, clock = 0.0)
                val today = InkToday.of(roll, land.takeIf { it.places.isNotEmpty() }, InkPaper.LIGHT, WalkMode.Wander, room, now)
                return Land(today.dayOfYear, today.water ?: InkSitting.still(), today.marks.firstOrNull()?.let { Mark(it.trace, it.seed) })
            }
        }
    }

    /** For its sky and its hills, which are those of Path. */
    val today: InkToday by lazy {
        InkToday(
            paper = paper, mode = WalkMode.Wander, room = InkToday.Room(stand = size.horizon + 400, foot = 2174.0, clock = 0.0), dayOfYear = land.dayOfYear,
            sunElevation = light.sun, moon = InkToday.Moon(lit = 0.0, isRightSide = true, isHidden = true), water = null, marks = emptyList(), landHeight = 0.0,
            passes = emptyList(),
        )
    }
}

/** Slow enough that callers must stay off the main thread. Null when it is no longer wanted. */
internal fun InkPainter.paint(scene: InkHomeScene, isWanted: () -> Boolean = { true }): Bitmap? {
    val stage = stage(isWanted)
    val today = scene.today
    val size = scene.size
    val canvas = stage.canvas
    val isDark = today.paper != InkPaper.LIGHT
    val land = ground(today)
    val light = if (isDark || today.night > 0.5) NIGHT_WATER else land
    val snow = if (hasSnow(today)) 0.75 else 0.0
    val far = size.horizon
    val k = size.hills
    canvas.paper = PAPER
    canvas.damp = 1.0
    canvas.isWindow = true
    canvas.fill(PAPER)
    stage.ground = EmakiGround.on(today.dayOfYear)
    canvas.paintSky(today)
    stage.paintRidge(120.0, 330.0, 250 * k, far + 10, seed = 8.7, tone = 0.34, sharp = 1.3, mist = 1.2, snow = snow)
    stage.paintRidge(900.0, 360.0, 300 * k, far + 14, seed = 2.1, tone = 0.38, sharp = 1.7, mist = 1.2, snow = snow)
    stage.paintRidge(480.0, 300.0, 130 * k, far + 16, seed = 5.4, tone = 0.36, sharp = 1.3, mist = 1.2, snow = snow)
    stage.paintRidge(20.0, 330.0, 230 * k, far + 90 * k, seed = 21.3, tone = 0.66, snow = snow * 0.6)
    stage.paintRidge(1000.0, 330.0, 190 * k, far + 96 * k, seed = 33.7, tone = 0.66, snow = snow * 0.6)
    canvas.darken(today)
    val lake = size.lake
    scene.land.water?.let { water ->
        stage.veiled(light) { stage.paintLake(water, x = lake.x, y = lake.y, width = lake.width, tilt = lake.tilt, depth = 0.55, tone = if (isDark) 0.75 else 0.95) }
    }
    stage.veiled(if (isDark) NIGHT_TRAIL else land) { stage.paintTrail(size, today.night, tone = if (isDark) 0.45 else 0.75) }
    scene.land.mark?.let { left ->
        val mark = InkPage.Mark(x = 900.0, base = 0.0, height = size.figure * 0.9, trace = left.trace, dayOfYear = today.dayOfYear, seed = left.seed)
        stage.veiled(light) { stage.paint(mark, lake.y + lake.width * lake.tilt * 0.72, land, isDark || today.night > 0.5) }
    }
    val whole = canvas.image()
    stage.brush.recycle()
    return whole?.let { image -> image.top(size).also { image.recycle() } }
}

private fun EmakiStage.paintTrail(size: InkHomeSize, night: Double, tone: Double) {
    val before = ground
    ground = before.copy(water = EmakiPigment.OCHRE.blended(EmakiPigment.SLATE, mix(0.4, 0.7, night)), land = EmakiGround.on(300.0).land)
    paintFlow(
        (0..120).map { step ->
            val part = step / 120.0
            val place = size.trail(part)
            EmakiRiverPoint(place.x, place.y, halfWidth = mix(2.5, size.trailWidth, part))
        },
        tone,
    )
    ground = before
}

/** The canvas is taller than any of these pictures. */
private fun Bitmap.top(size: InkHomeSize): Bitmap {
    val tall = (size.tall * size.pixels / EmakiCanvas.W).roundToInt()
    val out = Bitmap.createBitmap(size.pixels, tall, Bitmap.Config.ARGB_8888)
    out.setHasAlpha(false)
    Canvas(out).drawBitmap(this, Rect(0, 0, width, size.tall.toInt()), Rect(0, 0, size.pixels, tall), Paint(Paint.FILTER_BITMAP_FLAG))
    return out
}

/** How large the moon is in the picture of [wholeMoon], and where its middle lies. */
internal object InkWholeMoon {
    const val RADIUS = 100.0
    const val MIDDLE = 105.0
}

/** The whole moon with nothing behind it. The widget shows as much of it as is lit that night. */
internal fun InkPainter.wholeMoon(): Bitmap {
    val radius = InkWholeMoon.RADIUS
    val middle = InkWholeMoon.MIDDLE
    val wide = (middle * 2).toInt()
    // The same moon by day and by night, so it has the lighter ones.
    val patches = moonPatches(night = 0.0)
    return InkCutOut.image(EmakiCanvas.Box(0.0, 0.0, middle * 2, middle * 2), light = EmakiPigment(1.0, 1.0, 1.0)) { stage ->
        val canvas = stage.canvas
        canvas.rows(0 until wide) { row ->
            val y = row.toDouble()
            for (column in 0 until wide) {
                val x = column.toDouble()
                val ragged = EmakiNoise(x * 0.05, y * 0.05) - 0.5
                val lit = 1 - smoothstep(radius + ragged * 1.6 - 1.4, radius + ragged * 1.6 + 1.4, hypot(x - middle, y - middle))
                if (lit <= 0) continue
                val index = row * EmakiCanvas.WIDTH + column
                canvas.lift(index, lit, PAPER)
                canvas.ink(index, lit * (0.015 + smoothstep(0.46, 0.72, EmakiNoise.fractal(x * 0.02 + 3, y * 0.02 + 9)) * patches), EmakiPigment.INDIGO)
            }
        }
    }
}
