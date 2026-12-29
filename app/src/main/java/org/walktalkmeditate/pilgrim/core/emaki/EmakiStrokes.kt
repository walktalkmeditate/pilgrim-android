// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** A path in page units (`CGMutablePath` on iOS). */
internal class EmakiShape {
    val path = Path()

    fun move(to: EmakiPoint) = apply { path.moveTo(to.x.toFloat(), to.y.toFloat()) }
    fun line(to: EmakiPoint) = apply { path.lineTo(to.x.toFloat(), to.y.toFloat()) }
    fun curve(to: EmakiPoint, control: EmakiPoint) =
        apply { path.quadTo(control.x.toFloat(), control.y.toFloat(), to.x.toFloat(), to.y.toFloat()) }

    fun close() = apply { path.close() }
}

internal fun EmakiBrush.fill(shape: EmakiShape) {
    add(shape.path)
    fill()
}

internal fun EmakiBrush.stroke(shape: EmakiShape) {
    add(shape.path)
    stroke()
}

/** Ported from `Pilgrim/Models/Emaki/EmakiStage+Strokes.swift:44-122@6b112a5`. */
internal fun EmakiStage.strokeCurve(from: EmakiPoint, control: EmakiPoint, to: EmakiPoint) {
    brush.move(from)
    brush.curve(to, control)
    brush.stroke()
}

/** One loaded stroke through the points, thinning or swelling as it goes. */
internal fun EmakiStage.taper(points: List<EmakiPoint>, from: Double, to: Double, belly: Double = 0.0) {
    brush.isRound = true
    val last = (points.size - 1).toDouble()
    for (index in 0 until points.size - 1) {
        val q = index / last
        val swell = if (belly == 0.0) 0.0 else belly * sin(q * PI)
        brush.lineWidth = max(0.35, mix(from, to, q) + swell)
        brush.stroke(points[index], points[index + 1])
    }
}

internal fun curve(a: EmakiPoint, b: EmakiPoint, c: EmakiPoint, steps: Int = 12): List<EmakiPoint> = List(steps + 1) { step ->
    val t = step.toDouble() / steps
    val u = 1 - t
    EmakiPoint(u * u * a.x + 2 * u * t * b.x + t * t * c.x, u * u * a.y + 2 * u * t * b.y + t * t * c.y)
}

internal inline fun EmakiStage.wash(pigment: EmakiPigment, crossinline density: (x: Double, y: Double) -> Double) {
    val canvas = this.canvas
    canvas.rows(0 until EmakiCanvas.HEIGHT) { row ->
        for (column in 0 until EmakiCanvas.WIDTH) {
            val amount = density(column.toDouble(), row.toDouble())
            if (amount > 0.002) canvas.ink(row * EmakiCanvas.WIDTH + column, amount, pigment)
        }
    }
}

/** @param step how far through a step they are, from 0 to 1, or null where they stand. */
internal fun EmakiStage.paintPilgrim(x: Double, y: Double, height: Double, facing: Double, step: Double? = null) {
    val h = height
    val turn = (step ?: 0.0) * 2 * PI
    val swing = sin(turn)
    val rise = if (step == null) 0.0 else cos(turn)
    fun lift(amount: Double) = max(0.0, amount) * 0.045
    pilgrim = EmakiHat(x, y - h * 0.85, h * 0.5)
    val box = EmakiCanvas.Box(x - h, y - h * 1.4, x + h, y + h * 0.3)
    fun at(a: Double, c: Double) = EmakiPoint(x + a * h * facing, y - c * h)
    val robe = EmakiShape().move(at(-0.05, 0.74)).curve(at(-0.21 - 0.02 * swing, 0.05), at(-0.24 - 0.015 * swing, 0.4))
        .line(at(0.17 + 0.012 * swing, 0.05))
        .curve(at(0.08, 0.74), at(0.19, 0.45)).close()
    brush.alpha = 1.0
    brush.fill(robe)
    canvas.wipe(EmakiPigment(0.97, 0.955, 0.92), 0.95, box)
    brush.lineWidth = max(0.8, h * 0.028)
    brush.stroke(robe)
    val far = if (step == null) -0.1 else -0.03 + 0.1 * swing
    val near = if (step == null) 0.11 else 0.04 - 0.1 * swing
    taper(listOf(at(far * 0.5 - 0.03, 0.1), at(far, lift(rise))), from = h * 0.07, to = h * 0.05)
    taper(listOf(at(near * 0.5 + 0.025, 0.1), at(near, lift(-rise))), from = h * 0.07, to = h * 0.05)
    taper(listOf(at(0.02, 0.6), at(0.15 + 0.02 * swing, 0.46), at(0.27 + 0.03 * swing, 0.5)), from = h * 0.045, to = h * 0.03)
    val staff = if (step == null) 0.25 else 0.26 + 0.09 * swing
    taper(listOf(at(0.29 + 0.03 * swing, 0.92), at(staff, lift(rise) * 0.7)), from = h * 0.028, to = h * 0.024)
    canvas.press(EmakiPigment.SUMI, 1.5, box, grain = 0.25)

    val hat = EmakiShape().move(at(-0.31, 0.7)).curve(at(0.02, 1.02), at(-0.06, 0.86)).curve(at(0.34, 0.72), at(0.12, 0.86))
        .curve(at(-0.31, 0.7), at(0.02, 0.63))
    brush.alpha = 1.0
    brush.fill(hat)
    canvas.wipe(canvas.paper, 0.95, box)
    brush.fill(hat)
    canvas.press(EmakiPigment.HAT_RED, 1.5, box, grain = 0.15)
}
