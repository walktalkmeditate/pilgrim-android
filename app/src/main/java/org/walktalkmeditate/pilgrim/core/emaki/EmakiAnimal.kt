// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.graphics.Matrix
import kotlin.math.max
import kotlin.math.min

/**
 * An animal as a few brush strokes, in a 100-unit box with its feet on 100, facing right.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiAnimal.swift:5-82@6b112a5`.
 *
 * @property rise how far above its feet it is drawn, for one that brings its own perch.
 */
internal class EmakiAnimal(vararg val strokes: Stroke, val rise: Double = 0.0) {
    sealed interface Stroke {
        val data: String
    }

    /** A loaded silhouette. */
    class Fill(override val data: String, val pigment: EmakiPigment, val strength: Double) : Stroke

    class Line(override val data: String, val width: Double, val pigment: EmakiPigment, val strength: Double) : Stroke

    /** Bare paper inside a shape. */
    class Lift(override val data: String, val amount: Double) : Stroke

    /** Bare paper along a line of some width. */
    class LiftLine(override val data: String, val width: Double, val amount: Double) : Stroke

    companion object {
        val HERON = EmakiAnimal(
            Line("M48 62L46 82L47 100M55 62L58 82L56 100", 1.7, EmakiPigment.SUMI, 1.9),
            Fill("M8 66C26 40 50 36 66 44C70 56 54 66 36 64C26 63 16 66 8 66Z", EmakiPigment.SLATE.blended(EmakiPigment.INDIGO, 0.4), 0.95),
            Line("M64 47C82 42 60 28 72 14", 5.0, EmakiPigment.SLATE.blended(EmakiPigment.INDIGO, 0.3), 0.9),
            Fill("M66 13C69 7 78 7 82 12L100 17L80 18C74 20 68 18 66 13Z", EmakiPigment.SUMI, 1.5),
            Line("M68 12C60 10 54 12 46 18", 1.5, EmakiPigment.SUMI, 1.8),
            Line("M14 65C28 56 44 54 60 58", 1.4, EmakiPigment.SUMI, 1.1),
        )
    }
}

internal fun EmakiStage.paintAnimal(animal: EmakiAnimal, x: Double, y: Double, height: Double, facing: Double) {
    val h = height
    val scale = h / 100
    val box = EmakiCanvas.Box(x - h * 0.7, y - h * 1.25, x + h * 0.7, y + h * 0.35)
    val place = Matrix().apply {
        setTranslate(-50f, -100f)
        postScale((scale * facing).toFloat(), scale.toFloat())
        postTranslate(x.toFloat(), (y - h * animal.rise).toFloat())
    }
    fun draw(data: String, lineWidth: Double? = null) {
        val path = checkNotNull(EmakiSvgPath.path(data)) { "unreadable animal path: $data" }
        brush.placed(place) {
            brush.isRound = true
            brush.roundJoins()
            brush.alpha = 1.0
            brush.add(path)
            if (lineWidth == null) {
                brush.fill()
            } else {
                brush.lineWidth = lineWidth
                brush.stroke()
            }
        }
    }
    // Clear the paper under the body first, so hills behind do not show through.
    for (stroke in animal.strokes) if (stroke is EmakiAnimal.Fill) draw(stroke.data)
    canvas.wipe(EmakiPigment(0.95, 0.93, 0.88), 0.88, box)
    for (stroke in animal.strokes) when (stroke) {
        is EmakiAnimal.Fill -> {
            draw(stroke.data)
            canvas.pool(stroke.pigment, stroke.strength, box)
        }
        is EmakiAnimal.Line -> {
            draw(stroke.data, lineWidth = max(stroke.width, 0.8 / scale))
            canvas.pool(stroke.pigment, stroke.strength, box)
        }
        is EmakiAnimal.Lift -> {
            draw(stroke.data)
            canvas.wipe(EmakiPigment(0.965, 0.95, 0.91), stroke.amount, box)
        }
        is EmakiAnimal.LiftLine -> {
            draw(stroke.data, lineWidth = stroke.width)
            canvas.wipe(EmakiPigment(0.86, 0.88, 0.78), stroke.amount, box)
        }
    }
}

/**
 * The month's one animal: in the air, or standing where this scene has open
 * ground (`EmakiStage+Visitor.swift:6-63@6b112a5`).
 */
internal fun EmakiStage.paintVisitor(visitor: EmakiVisitor, scene: EmakiSceneKind) {
    val side = if (moon.x < 0.5) 1.0 else -1.0
    val flight = when (visitor) {
        EmakiVisitor.GOOSE -> 190.0 to horizon * 0.62
        EmakiVisitor.KITE -> 150.0 to horizon * 0.62
        EmakiVisitor.DRAGONFLY -> 120.0 to min(0.66, horizon + 0.16)
        else -> null
    }
    if (flight != null) {
        val (tall, level) = flight
        paintAnimal(visitor.animal, EmakiCanvas.W * (0.5 + side * 0.2), EmakiCanvas.H * level, tall, facing = -side)
        return
    }
    val spot = perch(scene)
    val distant = if (scene == EmakiSceneKind.MEADOW) 0.55 else 1.0
    // It looks toward the walker.
    val facing = if (spot.x < (pilgrim?.x ?: 0.0)) 1.0 else -1.0
    paintAnimal(visitor.animal, spot.x, spot.y, standingHeight(visitor) * distant, facing)
}

private fun standingHeight(visitor: EmakiVisitor) = when (visitor) {
    EmakiVisitor.CRANE -> 150.0
    EmakiVisitor.DEER -> 135.0
    EmakiVisitor.GOAT -> 125.0
    EmakiVisitor.HARE, EmakiVisitor.FROG -> 84.0
    EmakiVisitor.CROW -> 80.0
    EmakiVisitor.TURTLE -> 62.0
    else -> 100.0
}

/** In the rain this also paints the bank it sits on. */
private fun EmakiStage.perch(scene: EmakiSceneKind): EmakiPoint {
    val walker = (pilgrim?.x ?: (EmakiCanvas.W / 2)) / EmakiCanvas.W
    val inward = if (walker < 0.5) 1.0 else -1.0
    val (x, y) = when (scene) {
        EmakiSceneKind.RANGE -> across(0.24) to 0.955
        EmakiSceneKind.LAKES -> across(-0.06) to 0.985
        EmakiSceneKind.RIVER -> walker + inward * 0.58 to 0.965
        EmakiSceneKind.LANTERNS -> walker - inward * 0.1 to 0.985
        EmakiSceneKind.TREE -> across(0.29) to 0.782
        EmakiSceneKind.STILL -> across(0.34) to 0.902
        EmakiSceneKind.REEDS -> across(0.2) to 0.955
        EmakiSceneKind.RAIN -> across(0.33) to 0.966
        EmakiSceneKind.SNOW -> across(-0.22) to 0.885
        EmakiSceneKind.MEADOW -> across(-0.3) to 0.445
        EmakiSceneKind.GATES -> across(-0.13) to 0.955
        EmakiSceneKind.FLOCK -> walker - inward * 0.1 to 0.916
    }
    if (scene == EmakiSceneKind.RAIN) {
        canvas.paintRidge(
            EmakiRidge(
                x = x * EmakiCanvas.W, width = EmakiCanvas.W * 0.3, height = 40.0, base = EmakiCanvas.H * 0.985, seed = 5.0,
                tone = 1.2, pigment = ground.land, foot = ground.land, sharp = 0.1, mist = 0.3,
            ),
        )
    }
    return EmakiPoint(clamp(x, 0.1, 0.9) * EmakiCanvas.W, y * EmakiCanvas.H)
}
