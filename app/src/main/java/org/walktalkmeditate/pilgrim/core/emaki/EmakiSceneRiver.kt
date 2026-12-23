// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.abs
import kotlin.math.pow
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Gold
import org.walktalkmeditate.pilgrim.core.emaki.EmakiSpots.Place

/**
 * River valley: the longest walk comes down from the hills to your feet.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiScene+River.swift:5-77@6b112a5`.
 */
internal fun paintRiver(month: EmakiMonth, isWanted: () -> Boolean): EmakiStage {
    val setting = EmakiSetting(horizon = 0.33, glow = 1.1, skyReach = 0.34, moonY = 0.13, moonRadius = 0.07)
    val stage = EmakiStage(month, setting, isWanted)
    val r = stage.r
    val height = EmakiCanvas.H
    val facing = if (stage.isLeft) 1.0 else -1.0
    stage.paintReleasedRange(0.345)
    stage.paintAir(horizon = 0.36)
    stage.place(EmakiSpots(birds = Place(stage.across(-0.18), 0.235, 0.15)))
    val longest = month.walks.maxByOrNull { it.km } ?: return stage
    val shape = EmakiRiverShape(
        startX = 0.5 + facing * r() * 0.3,
        endX = 0.5 + (r() - 0.5) * 0.44,
        sway = 0.18 + r() * 0.16,
        nearWidth = 70 + r() * 55,
        power = 1.45 + r() * 0.3,
    )
    val stream = riverPoints(longest, far = height * 0.375, near = height * 1.04, shape = shape)
    stage.owned(longest) { stage.paintFlow(stream) }
    paintBanks(month.walks.filter { it.index != longest.index }.ifEmpty { listOf(longest) }, stream, stage)
    paintShore(stream, facing, stage)
    return stage
}

/** The step of a stream that crosses this height on the page. */
internal fun crossing(stream: List<EmakiRiverPoint>, y: Double): EmakiRiverPoint =
    stream.minByOrNull { abs(it.y - y) } ?: EmakiRiverPoint(EmakiCanvas.W / 2, y, 0.0)

private fun paintBanks(walks: List<EmakiMonth.Walk>, stream: List<EmakiRiverPoint>, stage: EmakiStage) {
    val count = 8 + (stage.r() * 4).toInt()
    val beat = (stage.r() * 3).toInt()
    for (index in 0 until count) {
        stage.shared(EmakiStage.turn(index, count, walks)) { paintBank(index, count, beat, stream, stage) }
    }
}

private fun paintBank(index: Int, count: Int, beat: Int, stream: List<EmakiRiverPoint>, stage: EmakiStage) {
    val r = stage.r
    val q = index.toDouble() / (count - 1)
    val y = EmakiCanvas.H * mix(0.395, 0.9, q.pow(1.3))
    val water = crossing(stream, y)
    val side = if (water.x > EmakiCanvas.W * 0.5) -1 else 1
    val width = EmakiCanvas.W * mix(0.22, 0.4, q)
    val turned = if ((index + beat) % 3 == 2) -side else side
    stage.canvas.paintRidge(
        EmakiRidge(
            x = water.x + turned * (water.halfWidth * 0.8 + width * 0.9), width = width,
            height = EmakiCanvas.H * mix(0.04, 0.135, q) * (0.8 + r() * 0.4), base = y,
            seed = stage.month.id + index * 5.7, tone = mix(0.42, 0.92, q),
            pigment = stage.ground.land, foot = stage.ground.foot, sharp = mix(0.9, 0.5, q), mist = 0.95,
        ),
    )
    if (index % 3 != 1) return
    val scale = mix(0.45, 1.2, q)
    for (pine in 0 until 3) {
        val away = water.halfWidth + (40 + pine * 34) * scale
        val height = 125 * scale * (0.7 + r() * 0.5)
        val tilt = (r() - 0.5) * 0.5
        stage.canvas.sketchPine(water.x - turned * away, y + pine * 4, height, r, tilt)
    }
    stage.canvas.press(stage.ground.land, 1.2, grain = 0.35)
}

private fun paintShore(stream: List<EmakiRiverPoint>, facing: Double, stage: EmakiStage) {
    val end = crossing(stream, EmakiCanvas.H * 0.935)
    val side = if (end.x > EmakiCanvas.W * 0.5) -1.0 else 1.0
    fun bank(y: Double, side: Double, gap: Double): Double {
        val water = crossing(stream, EmakiCanvas.H * y)
        return clamp((water.x + side * (water.halfWidth + gap)) / EmakiCanvas.W, 0.07, 0.93)
    }
    stage.place(
        EmakiSpots(
            gate = Place(bank(0.845, -side, 85.0), 0.85, 105.0),
            grove = Place(bank(0.5, side, 110.0), 0.5, 0.55),
            red = Place(bank(0.735, side, 110.0), 0.745, 0.105),
            bloom = Place(bank(0.6, -side, 90.0), 0.61, 0.085),
            stones = Place(bank(0.945, -side, 90.0), 0.965, 1.0),
            flowers = Place(bank(0.91, side, 120.0), 0.975, 1.1),
            gold = Gold(0.52, facing),
        ),
    )
    val x = clamp(end.x + side * (end.halfWidth + 70), 60.0, EmakiCanvas.W - 60)
    stage.paintPilgrim(x, EmakiCanvas.H * 0.945, height = 62.0, facing = -side)
}
