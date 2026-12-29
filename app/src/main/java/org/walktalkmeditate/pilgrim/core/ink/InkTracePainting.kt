// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRandom
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRidge
import org.walktalkmeditate.pilgrim.core.emaki.EmakiShape
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStage
import org.walktalkmeditate.pilgrim.core.emaki.curve
import org.walktalkmeditate.pilgrim.core.emaki.fill
import org.walktalkmeditate.pilgrim.core.emaki.mix
import org.walktalkmeditate.pilgrim.core.emaki.paintBlossom
import org.walktalkmeditate.pilgrim.core.emaki.paintFlowers
import org.walktalkmeditate.pilgrim.core.emaki.paintGate
import org.walktalkmeditate.pilgrim.core.emaki.paintLantern
import org.walktalkmeditate.pilgrim.core.emaki.paintRidge
import org.walktalkmeditate.pilgrim.core.emaki.paintStones
import org.walktalkmeditate.pilgrim.core.emaki.paintVeil
import org.walktalkmeditate.pilgrim.core.emaki.sketchPine
import org.walktalkmeditate.pilgrim.core.emaki.sketchTrunk
import org.walktalkmeditate.pilgrim.core.emaki.stroke
import org.walktalkmeditate.pilgrim.core.emaki.taper
import org.walktalkmeditate.pilgrim.core.emaki.veiled
import org.walktalkmeditate.pilgrim.core.ink.InkTrace.Kind

private val STONE = EmakiPigment.SLATE.blended(EmakiPigment.SUMI, 0.3)

/**
 * What walks left on the land. Whatever is drawn here must come out the same
 * on both sheets that show it, so all chance comes from the walk and none
 * from the sheet. [land] is what the land looks like here with nothing on it,
 * by day or by night.
 *
 * Ported from `Pilgrim/Models/Ink/InkPainter+Traces.swift`.
 */
internal fun EmakiStage.paint(mark: InkPage.Mark, y: Double, land: EmakiPigment, isNight: Boolean) {
    val x = mark.x
    val h = mark.height
    val r = EmakiRandom(mark.seed)
    val kind = mark.trace.kind
    veiled(land) { paintMound(mark, y) }
    if (isNight && (kind == Kind.PINES || kind == Kind.STONE_GATE || kind == Kind.STAFFS)) {
        // Moonlight behind it, or it would be dark on dark.
        paintVeil(x, y - h * 0.5, radiusX = h * 0.5, radiusY = h * 0.42, amount = 0.45)
    }
    when (kind) {
        Kind.RED_GATE -> paintGate(x, y, h * 0.82, tone = 0.9)
        Kind.STONE_GATE -> paintGate(x, y, h * 0.82, tone = if (isNight) 0.45 else 0.8, pigment = STONE)
        Kind.CAIRN -> paintCairn(mark.trace.amount, x, y, h * 0.62, r)
        Kind.STAFFS -> paintStaffs(x, y, h * 0.72)
        Kind.TEAHOUSE -> paintTeahouse(x, y, h * 0.72, r)
        // Its crown reaches a fifth higher than its height.
        Kind.RED_TREE -> paintBlossom(x, y, h * 0.82, r, EmakiPigment.LEAF_RED)
        Kind.GOLDEN_TREE -> paintBlossom(x, y, h * 0.82, r, EmakiPigment(0.14, 0.44, 1.2))
        Kind.PINES -> paintPines(x, y, h * 0.92, r)
        Kind.PAPER -> paintTiedPaper(x, y, h * 0.85, r)
        Kind.FLOWERS -> {
            paintVeil(x, y - 6, radiusX = 70.0, radiusY = 26.0, amount = 0.7)
            paintFlowers(mark.trace.colors, EmakiPoint(x, y - 4), scale = h / 110, share = 1.0, r = r)
        }
        Kind.STONES -> paintStones(mark.trace.amount, x, y, min(h / 75, 145.0 / (24 * max(3, mark.trace.amount))), r)
        Kind.LANTERN -> paintStoneLantern(x, y, h * 0.56)
    }
}

/** Everything stands on something. */
private fun EmakiStage.paintMound(mark: InkPage.Mark, y: Double) = canvas.paintRidge(
    EmakiRidge(
        x = mark.x, width = 140.0, height = 32.0, base = y + 9, seed = (mark.seed % 971) * 0.37, tone = 0.6, pigment = ground.land,
        foot = ground.foot, rough = 1.6, sharp = 0.1, mist = 0.7,
    ),
)

private fun box(x: Double, y: Double, reach: Double) = EmakiCanvas.Box(x - reach, y - reach * 1.5, x + reach, y + reach * 0.4)

/** Clears the paper under a shape and paints it as one loaded brush, with an edge. */
internal fun EmakiStage.paintSolid(shape: EmakiShape, pigment: EmakiPigment, strength: Double, edge: Double, box: EmakiCanvas.Box) {
    brush.alpha = 1.0
    brush.fill(shape)
    canvas.wipe(canvas.paper, 0.95, box)
    brush.alpha = 0.6
    brush.fill(shape)
    canvas.press(pigment, strength, box, grain = 0.4)
    brush.alpha = 0.8
    brush.lineWidth = edge
    brush.stroke(shape)
    canvas.press(EmakiPigment.SUMI, 0.9, box, grain = 0.3)
}

private fun EmakiStage.paintPines(x: Double, y: Double, h: Double, r: EmakiRandom) {
    for ((offset, size) in listOf(-0.38 to 0.62, -0.12 to 1.0, 0.16 to 0.84, 0.42 to 0.56)) {
        canvas.sketchPine(x + offset * h, y, size * h, r, lean = (r() - 0.5) * 0.3)
    }
    canvas.press(ground.land, 1.3, box(x, y, h), grain = 0.35)
}

/** A rectangle hanging from a point, turned around it. */
private fun EmakiShape.strip(from: EmakiPoint, left: Double, width: Double, length: Double, turn: Double) {
    fun at(across: Double, down: Double) = EmakiPoint(from.x + across * cos(turn) - down * sin(turn), from.y + across * sin(turn) + down * cos(turn))
    move(at(left, 0.0))
    line(at(left + width, 0.0))
    line(at(left + width, length))
    line(at(left, length))
    close()
}

private fun EmakiStage.paintTiedPaper(x: Double, y: Double, h: Double, r: EmakiRandom) {
    val tips = mutableListOf<EmakiPoint>()
    val box = box(x, y, h)
    paintVeil(x, y - h * 0.6, radiusX = h * 0.5, radiusY = h * 0.4, amount = 0.7)
    sketchTrunk(EmakiPoint(x, y), h, r, tips)
    canvas.press(EmakiPigment.SUMI, 0.95, box)
    // Low branches, where a hand can reach them.
    val reachable = tips.filter { it.y > y - h * 0.86 && abs(it.x - x) > h * 0.08 }
    for (index in (reachable.indices step max(1, reachable.size / 6)).take(6)) {
        val tip = reachable[index]
        val long = h * (0.15 + r() * 0.05)
        val wide = h * 0.05
        val turn = (r() - 0.5) * 0.5
        val strips = EmakiShape().apply {
            strip(tip, -wide / 2, wide, long, turn)
            strip(tip, -wide * 0.4, wide * 0.8, long * 0.7, turn + 0.5)
        }
        brush.alpha = 1.0
        brush.fill(strips)
        canvas.wipe(EmakiPigment(0.99, 0.985, 0.965), 1.0, box)
        brush.alpha = 0.9
        brush.lineWidth = max(1.2, h * 0.01)
        brush.stroke(strips)
        canvas.press(EmakiPigment.SUMI, 0.9, box)
        brush.alpha = 1.0
        brush.ellipse(tip.x, tip.y, h * 0.028, h * 0.022)
        canvas.press(EmakiPigment.GATE_RED, 1.5, box, grain = 0.1)
    }
}

private fun EmakiStage.paintCairn(count: Int, x: Double, y: Double, h: Double, r: EmakiRandom) {
    val sizes = List(count.coerceIn(3, 5)) { 1 - it * 0.17 }
    val all = sizes.sum()
    var foot = y
    for (size in sizes) {
        val tall = h * size / all
        val wide = tall * (1.75 + r() * 0.5) + h * 0.12 * size
        val middle = x + (r() - 0.5) * h * 0.08
        val stone = EmakiShape()
        val across = (min(wide, tall) * 0.46).toFloat()
        stone.path.addRoundRect(
            (middle - wide / 2).toFloat(), (foot - tall).toFloat(), (middle + wide / 2).toFloat(), (foot + tall * 0.04).toFloat(),
            across, (tall * 0.46).toFloat(), android.graphics.Path.Direction.CW,
        )
        paintSolid(stone, EmakiPigment.SLATE.blended(EmakiPigment.SUMI, 0.35), 0.75 + r() * 0.3, edge = max(1.2, h * 0.014), box(x, y, h))
        foot -= tall * 0.94
    }
}

/** Two walkers' staffs, leaning on each other. */
private fun EmakiStage.paintStaffs(x: Double, y: Double, h: Double) {
    val box = box(x, y, h)
    val staffs = listOf(-0.24 to 0.1, 0.24 to -0.1).map { (foot, head) -> EmakiPoint(x + foot * h, y) to EmakiPoint(x + head * h, y - h) }
    fun sticks(width: Double) = staffs.forEach { (foot, head) -> taper(listOf(foot, head), from = h * width, to = h * width) }
    brush.alpha = 1.0
    sticks(0.075)
    canvas.wipe(canvas.paper, 0.95, box)
    sticks(0.055)
    canvas.press(EmakiPigment.RUST.blended(EmakiPigment.SUMI, 0.45), 1.25, box, grain = 0.3)
    // The red cloth each is held by.
    for ((foot, head) in staffs) {
        fun along(share: Double) = EmakiPoint(mix(foot.x, head.x, share), mix(foot.y, head.y, share))
        taper(listOf(along(0.76), along(0.92)), from = h * 0.085, to = h * 0.085)
    }
    canvas.press(EmakiPigment.GATE_RED, 1.3, box, grain = 0.2)
}

internal fun EmakiShape.rect(left: Double, top: Double, width: Double, height: Double) =
    path.addRect(left.toFloat(), top.toFloat(), (left + width).toFloat(), (top + height).toFloat(), android.graphics.Path.Direction.CW)

private fun EmakiStage.paintStoneLantern(x: Double, y: Double, h: Double) {
    val stone = EmakiShape().apply {
        rect(x - h * 0.2, y - h * 0.1, h * 0.4, h * 0.1)
        rect(x - h * 0.07, y - h * 0.5, h * 0.14, h * 0.42)
        rect(x - h * 0.18, y - h * 0.8, h * 0.36, h * 0.32)
        move(EmakiPoint(x - h * 0.34, y - h * 0.76))
        curve(EmakiPoint(x, y - h * 1.02), control = EmakiPoint(x - h * 0.1, y - h * 0.84))
        curve(EmakiPoint(x + h * 0.34, y - h * 0.76), control = EmakiPoint(x + h * 0.1, y - h * 0.84))
        close()
    }
    paintSolid(stone, STONE, 0.9, edge = max(1.2, h * 0.02), box(x, y, h * 1.6))
    paintLantern(x, y - h * 0.64, h * 0.2)
}

/** A low roof, a lit window and smoke, at the end of the longest day. */
private fun EmakiStage.paintTeahouse(x: Double, y: Double, h: Double, r: EmakiRandom) {
    val box = box(x, y, h * 1.5)
    fun at(u: Double, v: Double) = EmakiPoint(x + u * h, y - v * h)
    val walls = EmakiShape().apply { rect(x - 0.52 * h, y - 0.5 * h, 1.04 * h, 0.5 * h) }
    paintSolid(walls, EmakiPigment.RUST.blended(EmakiPigment.SUMI, 0.35), 0.45, edge = h * 0.014, box)
    brush.alpha = 1.0
    for (left in listOf(-0.4, -0.02)) brush.fillRect(x + left * h, y - 0.41 * h, 0.32 * h, 0.31 * h)
    canvas.wipe(EmakiPigment(1.0, 0.84, 0.52), 1.0, box)
    for (u in listOf(-0.52, -0.4, -0.24, -0.08, -0.02, 0.14, 0.3, 0.52)) taper(listOf(at(u, 0.0), at(u, 0.5)), from = h * 0.022, to = h * 0.022)
    taper(listOf(at(-0.4, 0.26), at(0.3, 0.26)), from = h * 0.014, to = h * 0.014)
    taper(listOf(at(-0.62, 0.01), at(0.62, 0.01)), from = h * 0.05, to = h * 0.05)
    canvas.press(EmakiPigment.SUMI.blended(EmakiPigment.RUST, 0.35), 1.2, box, grain = 0.2)
    val roof = EmakiShape().move(at(-0.8, 0.46)).curve(at(-0.34, 0.86), control = at(-0.5, 0.56)).line(at(0.34, 0.86))
        .curve(at(0.8, 0.46), control = at(0.5, 0.56)).curve(at(-0.8, 0.46), control = at(0.0, 0.4)).close()
    paintSolid(roof, EmakiPigment.SUMI.blended(EmakiPigment.SLATE, 0.5), 1.15, edge = h * 0.02, box)
    // Smoke that rises, bends and thins.
    for (strand in 0 until 3) {
        val start = at(0.2 + strand * 0.03, 0.88)
        val sway = (r() - 0.5) * 0.12
        val line = curve(start, at(0.42 + sway, 1.05), at(0.24 + sway, 1.2)) + curve(at(0.24 + sway, 1.2), at(0.1, 1.32), at(0.34 + sway, 1.44)).drop(1)
        brush.alpha = 0.22
        taper(line, from = h * 0.03, to = h * 0.1)
    }
    canvas.press(EmakiPigment.SLATE, 0.55, box, grain = 0.5)
}
