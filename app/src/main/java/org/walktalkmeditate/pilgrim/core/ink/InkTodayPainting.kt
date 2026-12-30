// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiGround
import org.walktalkmeditate.pilgrim.core.emaki.EmakiInk
import org.walktalkmeditate.pilgrim.core.emaki.EmakiLight
import org.walktalkmeditate.pilgrim.core.emaki.EmakiNoise
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRandom
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRidge
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRiverPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStage
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.emaki.mix
import org.walktalkmeditate.pilgrim.core.emaki.paintBlossom
import org.walktalkmeditate.pilgrim.core.emaki.paintDot
import org.walktalkmeditate.pilgrim.core.emaki.paintFlow
import org.walktalkmeditate.pilgrim.core.emaki.paintGate
import org.walktalkmeditate.pilgrim.core.emaki.paintLake
import org.walktalkmeditate.pilgrim.core.emaki.paintPilgrim
import org.walktalkmeditate.pilgrim.core.emaki.paintRidge
import org.walktalkmeditate.pilgrim.core.emaki.smoothstep
import org.walktalkmeditate.pilgrim.core.emaki.span
import org.walktalkmeditate.pilgrim.core.emaki.veiled
import org.walktalkmeditate.pilgrim.domain.WalkMode

// Path's painting. It is taller than a sheet, so it is painted in windows, as the land is.
// Ported from `Pilgrim/Models/Ink/InkPainter+Today.swift`.

/** How much darker the land is at night. */
private const val DUSK = 0.62

/**
 * Slow enough that callers must stay off the main thread. The last window ends
 * in nothing, and the land shows through.
 */
internal fun InkPainter.paint(today: InkToday, window: Int, isWanted: () -> Boolean = { true }): Bitmap? {
    val stage = stage(isWanted)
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
    canvas.paintWeather(today, if (isDark) NIGHT_WATER else land)
    canvas.darken(today)
    if (today.weather == InkToday.Weather.RAIN) stage.paintRain(today)
    if (today.weather == InkToday.Weather.SNOW) canvas.paintFlakes(today)
    stage.veiled(if (isDark) NIGHT_WATER else land) { stage.paintWater(today, tone = if (isDark) 0.75 else 0.95) }
    stage.veiled(land) { stage.paintLowLand(today) }
    stage.veiled(if (isDark) NIGHT_TRAIL else land) { stage.paintTrail(today, tone = if (isDark) 0.45 else 0.75) }
    if (today.room.hasChoices) canvas.quiet(today, land)
    stage.paintMarks(today, land)
    stage.paintMode(today, land, light = if (isDark) NIGHT_WATER else land)
    val image = canvas.image() ?: return null
    return if (today.end < canvas.top + EmakiCanvas.H) image.faded(today.room.foot - canvas.top, today.end - canvas.top) else image
}

/** What the land looks like here with nothing on it. */
internal fun ground(today: InkToday): EmakiPigment {
    if (today.paper != InkPaper.LIGHT) return InkPainter.land(today.paper)
    val paper = InkPainter.PAPER
    val dusk = DUSK * today.night
    val ink = EmakiPigment.INDIGO
    return EmakiPigment(paper.x * exp(-dusk * ink.x), paper.y * exp(-dusk * ink.y), paper.z * exp(-dusk * ink.z))
}

internal fun hasSnow(today: InkToday) = today.dayOfYear > 335 || today.dayOfYear < 60 || today.weather == InkToday.Weather.SNOW

internal fun EmakiStage.paintRidge(
    x: Double, width: Double, height: Double, base: Double, seed: Double, tone: Double, sharp: Double = 1.3, mist: Double = 1.0, snow: Double = 0.0,
) {
    val y = base - canvas.top
    if (y - height * 1.5 >= EmakiCanvas.H || y + height * 0.6 + 40 <= 0) return
    canvas.paintRidge(
        EmakiRidge(
            x = x, width = width, height = height, base = y, seed = seed, tone = tone, pigment = ground.land, foot = ground.foot, snow = snow,
            sharp = sharp, mist = mist,
        ),
    )
}

internal fun EmakiStage.paintMountains(today: InkToday) {
    val far = today.horizon
    val k = today.scale
    val snow = if (hasSnow(today)) 0.75 else 0.0
    paintRidge(120.0, 330.0, 250 * k, far + 10, seed = 8.7, tone = 0.34, sharp = 1.3, mist = 1.2, snow = snow)
    paintRidge(860.0, 360.0, 330 * k, far + 14, seed = 2.1, tone = 0.38, sharp = 1.7, mist = 1.2, snow = snow)
    paintRidge(480.0, 300.0, 130 * k, far + 16, seed = 5.4, tone = 0.36, sharp = 1.3, mist = 1.2, snow = snow)
    paintRidge(20.0, 330.0, 250 * k, far + 90, seed = 21.3, tone = 0.66, snow = snow * 0.6)
    paintRidge(1000.0, 330.0, 210 * k, far + 96, seed = 33.7, tone = 0.66, snow = snow * 0.6)
    paintRidge(300.0, 300.0, 80.0, far + 130, seed = 47.3, tone = 0.6, sharp = 0.5)
    paintRidge(760.0, 330.0, 70.0, far + 140, seed = 57.3, tone = 0.6, sharp = 0.5)
}

private class LowHill(val x: Double, val width: Double, val height: Double, val down: Double)

private val LOW_HILLS = listOf(
    LowHill(960.0, 380.0, 90.0, 196.0), LowHill(40.0, 400.0, 100.0, 346.0), LowHill(900.0, 420.0, 110.0, 516.0),
    LowHill(150.0, 420.0, 80.0, 686.0), LowHill(800.0, 420.0, 80.0, 836.0),
)

/** Something to pass on the way to the Journal, and quiet enough for the choices to stand on. */
private fun EmakiStage.paintLowLand(today: InkToday) {
    for (hill in LOW_HILLS) {
        if (today.room.stand + hill.down >= today.end) continue
        paintRidge(
            hill.x, hill.width, hill.height, today.room.stand + hill.down, seed = hill.x * 0.01 + hill.down * 0.003, tone = 0.3, sharp = 0.45,
            mist = 1.05, snow = if (hasSnow(today)) 0.38 else 0.0,
        )
    }
}

private fun EmakiStage.paintTrail(today: InkToday, tone: Double) {
    val top = canvas.top
    val from = max(today.trailStart, top - 120)
    val to = min(today.end + 60, top + EmakiCanvas.H + 120)
    if (to <= from) return
    val before = ground
    ground = before.copy(water = EmakiPigment.OCHRE.blended(EmakiPigment.SLATE, mix(0.4, 0.7, today.night)), land = EmakiGround.on(300.0).land)
    // The same steps in every window.
    val steps = (ceil(from / 6).toInt()..floor(to / 6).toInt()).map { step ->
        val y = step * 6.0
        EmakiRiverPoint(today.trail(y), y - top, halfWidth = today.trailHalfWidth(y))
    }
    paintFlow(steps, tone)
    ground = before
}

private fun EmakiStage.paintWater(today: InkToday, tone: Double) {
    val walk = today.water ?: return
    val y = today.waterY - canvas.top
    if (y <= -150 || y >= EmakiCanvas.H + 150) return
    paintLake(walk, x = InkToday.WATER_X, y = y, width = InkToday.WATER_WIDTH, tilt = today.waterTilt, depth = 0.5, tone = tone)
}

private fun EmakiStage.paintMarks(today: InkToday, land: EmakiPigment) {
    val isDark = today.paper != InkPaper.LIGHT || today.night > 0.5
    for ((left, spot) in today.marks.zip(InkToday.SPOTS)) {
        val y = today.room.stand + spot.down - canvas.top
        if (y <= -60 || y - spot.height * 1.6 >= EmakiCanvas.H) continue
        val mark = InkPage.Mark(x = spot.x, base = 0.0, height = spot.height, trace = left.trace, dayOfYear = today.dayOfYear, seed = left.seed)
        veiled(if (isDark) InkPainter.NIGHT_WATER else land) { paint(mark, y, land, isDark) }
    }
}

private fun EmakiStage.paintMode(today: InkToday, land: EmakiPigment, light: EmakiPigment) {
    val top = canvas.top
    val stand = today.room.stand
    when (today.mode) {
        WalkMode.Wander -> Unit
        WalkMode.Honor -> {
            // A gate, and someone who went through it before.
            val gate = stand - 205
            val ahead = stand - 172
            if (ahead - top <= -40 || gate - 400 - top >= EmakiCanvas.H) return
            veiled(light) {
                paintGate(today.trail(gate - 6), gate - top, 300.0, tone = 0.95)
                paintPilgrim(today.trail(ahead) + 4, ahead - top, 84.0, facing = 1.0)
            }
        }
        WalkMode.Seek -> {
            val tree = stand - 262
            if (tree - 420 - top < EmakiCanvas.H && tree - top > -60) {
                veiled(light) { paintBlossom(590.0, tree - top, 250.0, EmakiRandom(31), EmakiPigment.ROSE) }
            }
            canvas.paintMist(stand - 252, land)
        }
    }
}

private fun Bitmap.faded(from: Double, to: Double): Bitmap {
    val image = copy(Bitmap.Config.ARGB_8888, true)
    image.setHasAlpha(true)
    // Slow at both ends, or the eye finds the line where it begins.
    val steps = List(9) { it / 8f }
    val colors = steps.map { Color.argb(((1 - smoothstep(0.0, 1.0, it.toDouble())) * 255).toInt(), 0, 0, 0) }.toIntArray()
    val paint = Paint().apply {
        shader = LinearGradient(0f, from.toFloat(), 0f, to.toFloat(), colors, steps.toFloatArray(), Shader.TileMode.CLAMP)
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    Canvas(image).drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    return image
}

/** How dark the moon's own patches are. By day they would have the color of the sky, and one at its edge would look like a bite. */
internal fun moonPatches(night: Double): Double = mix(0.04, 0.085, night)

internal fun EmakiCanvas.paintSky(today: InkToday) {
    val start = top
    val far = today.horizon
    val light = EmakiLight.at(today.sunElevation)
    val ground = EmakiGround.on(today.dayOfYear)
    val day = smoothstep(-12.0, -2.0, today.sunElevation)
    val radius = today.moonRadius
    val moon = InkMoonDisc(today)
    val patches = moonPatches(today.night)
    val high = light.high.blended(ground.high, 0.45 * day)
    val low = EmakiInk.clean(light.low.blended(ground.air, 0.5 * day + 0.1))
    rows(span(-start, far * 1.25 - start, EmakiCanvas.HEIGHT)) { row ->
        val y = row + start
        for (column in 0 until EmakiCanvas.WIDTH) {
            val x = column.toDouble()
            val index = row * EmakiCanvas.WIDTH + column
            val at = y / far + (EmakiNoise.fractal(x * 0.0024, y * 0.0065) - 0.5) * 0.22
            val streak = 0.86 + 0.28 * EmakiNoise(x * 0.005, y * 0.045)
            var wash = light.density * (1 - smoothstep(0.0, 1.02, at)).pow(1.25) * streak
            val offGlow = (at - 0.8) / 0.16
            var glow = light.glow * 0.5 * exp(-offGlow * offGlow)
            val halo = exp(-max(0.0, moon.distance(x, y) - radius) / (radius * 1.1)) * 0.5 * today.moon.lit
            wash *= 1 - halo
            glow *= 1 - halo * 0.4
            val lit = moon.light(x, y)
            if (lit > 0) {
                wash = mix(wash, 0.015 + smoothstep(0.46, 0.72, EmakiNoise.fractal(x * 0.02 + 3, y * 0.02 + 9)) * patches, lit)
                glow *= 1 - lit
            }
            ink(index, wash, high)
            if (glow > 0.002) ink(index, glow, low)
        }
    }
    if (light.stars <= 0) return
    val r = EmakiRandom(5)
    repeat((260 * light.stars).toInt()) {
        val x = r() * EmakiCanvas.W
        val y = r().pow(1.4) * far * 0.8
        val size = 0.5 + r() * r() * r() * 2.6
        val amount = 0.35 + r() * 0.6
        if (moon.distance(x, y) > radius * 1.4) paintDot(x, y - start, size, amount, EmakiStage.STARLIGHT)
    }
}

/** Night on the land, and the papers that are always read by moonlight. The moon and its sky keep more of their light. */
internal fun EmakiCanvas.darken(today: InkToday) {
    val start = top
    val far = today.horizon
    if (today.paper == InkPaper.LIGHT) {
        if (today.night <= 0) return
        rows(span(far - 350 - start, EmakiCanvas.H, EmakiCanvas.HEIGHT)) { row ->
            val y = row + start
            val depth = DUSK * today.night * smoothstep(far - 350, far + 120, y)
            for (column in 0 until EmakiCanvas.WIDTH) {
                ink(row * EmakiCanvas.WIDTH + column, depth * (0.85 + 0.3 * EmakiNoise.fractal(column * 0.004, y * 0.012, 3)), EmakiPigment.INDIGO)
            }
        }
        return
    }
    val moon = InkMoonDisc(today)
    val radius = today.moonRadius
    val shade = shade(today.paper)
    rows(0 until EmakiCanvas.HEIGHT) { row ->
        val y = row + start
        val sky = 1 - smoothstep(far * 0.72, far * 1.02, y)
        for (column in 0 until EmakiCanvas.WIDTH) {
            val x = column.toDouble()
            val index = row * EmakiCanvas.WIDTH + column
            val halo = 0.35 * today.moon.lit * exp(-max(0.0, moon.distance(x, y) - radius) / 160)
            val glow = max(halo, 0.88 * moon.light(x, y))
            val cloud = 0.7 + 0.2 * EmakiNoise.fractal(x * 0.004, y * 0.012, 3)
            ink(index, cloud * (1 - glow) * (1 - 0.35 * sky), shade)
            ink(index, 0.62 * (1 - glow) * (1 - 0.6 * sky), EmakiPigment.INDIGO)
        }
    }
    if (today.paper != InkPaper.CONSTELLATION) return
    val r = EmakiRandom(15)
    repeat(330) {
        val x = r() * EmakiCanvas.W
        val y = r().pow(1.2) * far
        val size = 0.5 + r() * r() * r() * 3
        val amount = 0.3 + r() * 0.65
        if (moon.distance(x, y) > radius * 1.3) paintDot(x, y - start, size, amount, EmakiPigment(0.93, 0.9, 1.0))
    }
}

/** Clouds for rain and snow, and mist that lies between the mountains. */
private fun EmakiCanvas.paintWeather(today: InkToday, land: EmakiPigment) {
    val weather = today.weather ?: return
    val start = top
    val far = today.horizon
    val moon = InkMoonDisc(today)
    val isDark = today.isDarkAbove
    rows(span(-start, far + 680 - start, EmakiCanvas.HEIGHT)) { row ->
        val y = row + start
        for (column in 0 until EmakiCanvas.WIDTH) {
            val x = column.toDouble()
            val index = row * EmakiCanvas.WIDTH + column
            if (weather == InkToday.Weather.MIST) {
                val at = (y - far - 40 + (EmakiNoise.fractal(x * 0.003, y * 0.008) - 0.5) * 300) / 210
                lift(index, 0.82 * exp(-at * at) * (0.75 + 0.4 * EmakiNoise.fractal(x * 0.004 + 7, y * 0.012, 3)), land)
            } else {
                val cloud = smoothstep(0.34, 0.62, EmakiNoise.fractal(x * 0.0022 + 3, y * 0.006)) * (1 - smoothstep(far * 0.75, far * 1.12, y))
                val light = exp(-max(0.0, moon.distance(x, y) - today.moonRadius) / 90)
                // By day clouds are darker than the sky, and at night there is none to see but where the moon is.
                ink(index, cloud * (if (isDark) 0.5 else 0.3) * (1 - 0.7 * light), EmakiPigment.SLATE)
            }
        }
    }
}

/** Whole flakes that hang in the air of the picture. The falling ones come in front of them. */
private fun EmakiCanvas.paintFlakes(today: InkToday) {
    val r = EmakiRandom(43)
    val color = if (today.isDarkAbove) EmakiPigment(0.95, 0.96, 1.0) else EmakiPigment(1.0, 1.0, 1.0)
    repeat(230) {
        val x = r() * EmakiCanvas.W
        val y = r() * (today.horizon + 160) - top
        val radius = 1.2 + r() * r() * 4
        paintDot(x, y, radius, amount = 0.35 + r() * 0.5, color = color)
    }
}

/** Far away and slanting, where the mountains stand. */
private fun EmakiStage.paintRain(today: InkToday) {
    val r = EmakiRandom(41)
    val top = canvas.top
    repeat(420) {
        val x = r() * 1100 - 20
        val y = today.horizon * (0.18 + 0.9 * r()) - top
        val length = 46 + r() * 90
        val thin = 0.7 + r() * 1.1
        val alpha = 0.14 + r() * 0.3
        if (y <= -160 || y >= EmakiCanvas.H + 20) return@repeat
        brush.alpha = alpha
        brush.lineWidth = thin
        brush.stroke(EmakiPoint(x, y), EmakiPoint(x - length * 0.2, y + length))
    }
    if (today.isDarkAbove) canvas.wipe(EmakiPigment(0.72, 0.78, 0.86), 0.7) else canvas.press(EmakiPigment.SLATE, 0.8, grain = 0.2)
}

/** The trail goes on behind the choices, in mist, so that it can be seen and they can be read. */
private fun EmakiCanvas.quiet(today: InkToday, land: EmakiPigment) {
    val start = top
    val from = today.room.stand + 20
    val to = today.room.foot - 60
    rows(span(from - start, to - start, EmakiCanvas.HEIGHT)) { row ->
        val y = row + start
        val amount = 0.62 * smoothstep(from, from + 90, y) * (1 - smoothstep(to - 220, to, y))
        for (column in 0 until EmakiCanvas.WIDTH) {
            lift(row * EmakiCanvas.WIDTH + column, amount * (0.8 + 0.4 * EmakiNoise.fractal(column * 0.004, y * 0.012, 3)), land)
        }
    }
}

private fun EmakiCanvas.paintMist(middle: Double, land: EmakiPigment) {
    val start = top
    rows(span(middle - 300 - start, middle + 300 - start, EmakiCanvas.HEIGHT)) { row ->
        val y = row + start
        for (column in 0 until EmakiCanvas.WIDTH) {
            val x = column.toDouble()
            val at = (y - middle + (EmakiNoise.fractal(x * 0.004, y * 0.01) - 0.5) * 260) / 125
            val amount = 1.05 * exp(-at * at) * (0.86 + 0.2 * smoothstep(100.0, 420.0, abs(x - 590)))
            lift(row * EmakiCanvas.WIDTH + column, clamp(amount, 0.0, 0.96), land)
        }
    }
}

/** Tonight's moon, with the part of it that the sun reaches. */
private class InkMoonDisc(today: InkToday) {
    private val x = today.moonX
    private val y = today.moonY
    private val radius = today.moonRadius
    private val side = if (today.moon.isRightSide) 1 else -1
    private val edge = 2 * today.moon.lit - 1
    private val isHidden = today.moon.isHidden

    fun distance(x: Double, y: Double) = sqrt((x - this.x) * (x - this.x) + (y - this.y) * (y - this.y))

    /** 1 on the lit part, with a soft line between light and shadow. */
    fun light(x: Double, y: Double): Double {
        val away = distance(x, y)
        if (away >= radius + 3 || isHidden) return 0.0
        val ragged = EmakiNoise(x * 0.05, y * 0.05) - 0.5
        val down = y - this.y
        val shadow = -sqrt(max(0.0, radius * radius - down * down)) * edge + ragged * 3
        return (1 - smoothstep(radius + ragged * 1.6 - 1.4, radius + ragged * 1.6 + 1.4, away)) *
            smoothstep(shadow - 5, shadow + 5, (x - this.x) * side)
    }
}
