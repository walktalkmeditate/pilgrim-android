// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.graphics.Matrix
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What a place walked again and again has grown, at the counts cairns already use.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiStage+ReturningLake.swift:5-207@6b112a5`.
 */
internal enum class EmakiLakeStage(val visits: Int, val depth: Double, val tone: Double, val leaves: Int) {
    PALE(1, 0.12, 0.62, 0),
    DEEPER(3, 0.75, 1.0, 0),
    LOTUS(7, 0.8, 1.0, 16),
    FLOWERING(12, 0.85, 1.0, 26),
    HERON(42, 0.92, 1.05, 34),
    BOAT(77, 1.0, 1.08, 38),
    MOONLIT(108, 1.05, 1.1, 40),
    ;

    companion object {
        fun of(visits: Int): EmakiLakeStage = entries.lastOrNull { visits >= it.visits } ?: PALE
    }
}

private class LotusLeaf(val x: Double, val y: Double, val radius: Double, val turn: Double)

internal fun EmakiStage.paintReturningLake(
    walk: EmakiMonth.Walk,
    x: Double,
    y: Double,
    width: Double,
    tilt: Double = 0.42,
    visits: Int = month.visits,
    tone: Double = 1.0,
): EmakiLake {
    val stage = EmakiLakeStage.of(visits)
    val s = width / 760
    // Seeded by the place and not the moon, so its leaves stay where they were.
    val landmark = (walk.route.getOrNull(40) ?: walk.route.lastOrNull())?.get(0) ?: 0.0
    val r = EmakiRandom(floor((landmark + 9) * 1000 + 0.5).toLong().toInt() + 77)
    val lake = paintLake(walk, x, y, width, tilt, stage.depth, stage.tone * tone)
    val box = EmakiCanvas.Box(x - width * 0.6, y - width * 0.5, x + width * 0.6, y + width * 0.4)
    if (stage >= EmakiLakeStage.MOONLIT) paintMoonIn(lake, s)
    if (stage >= EmakiLakeStage.LOTUS) {
        val leaves = scatterLeaves(lake, stage.leaves, s, r)
        paintLotusLeaves(leaves, s, box)
        if (stage >= EmakiLakeStage.FLOWERING) {
            val flowers = leaves.filterIndexed { index, _ -> index % 3 == 1 }.take(if (stage >= EmakiLakeStage.HERON) 9 else 7)
            for (leaf in flowers) paintLotus(leaf, s, box, r)
        }
    }
    val boat = EmakiPoint(x - width * 0.2, y + width * 0.015)
    if (stage >= EmakiLakeStage.BOAT && lake.contains(boat.x, boat.y)) paintBoat(boat.x, boat.y, length = 82 * s, scale = s)
    if (stage >= EmakiLakeStage.HERON && lake.outline.isNotEmpty()) {
        val hx = x + width * 0.335
        val hy = y - width * 0.015
        paintAnimal(EmakiAnimal.HERON, hx, hy, height = 205 * s, facing = -1.0)
        brush.alpha = 0.4
        for (index in 0 until 4) {
            val level = hy + index * 6 * s
            taper(listOf(EmakiPoint(hx - 24 * s, level), EmakiPoint(hx + 22 * s, level)), from = 1.6 * s, to = 0.8)
        }
        canvas.press(EmakiPigment.SUMI, 0.6, box)
    }
    return lake
}

/** The moon lies in it, whatever the hour. */
internal fun EmakiStage.paintMoonIn(lake: EmakiLake, s: Double) {
    val radius = 58 * s
    val mx = lake.x + lake.width * 0.1
    val my = lake.y + lake.width * 0.02
    val canvas = this.canvas
    val moonlight = EmakiPigment(0.985, 0.965, 0.9)
    val columns = span(mx - radius * 1.5, mx + radius * 1.5, EmakiCanvas.WIDTH)
    canvas.rows(span(my - radius, my + radius * 3, EmakiCanvas.HEIGHT)) { row ->
        val y = row.toDouble()
        val v = (y - my) / radius
        for (column in columns) {
            val x = column.toDouble()
            if (!lake.contains(x, y)) continue
            val dx = x - mx + (EmakiNoise(x * 0.02, (y + canvas.top) * 0.35) - 0.5) * 14 * s
            val dy = (y - my) / 0.62
            val disc = 1 - smoothstep(radius - 2, radius + 2, sqrt(dx * dx + dy * dy))
            var trail = 0.0
            if (v > 0.5) {
                val broken = smoothstep(0.52, 0.66, EmakiNoise(3.0, (y + canvas.top) * 0.22 / s))
                val ragged = abs(x - mx) / radius + (EmakiNoise(x * 0.05, (y + canvas.top) * 0.3) - 0.5) * 0.5
                val narrow = 1 - smoothstep(0.3, 0.9, ragged)
                trail = broken * narrow * (1 - smoothstep(0.8, 2.6, v)) * 0.75
            }
            canvas.lift(row * EmakiCanvas.WIDTH + column, max(disc * 0.96, trail), moonlight)
        }
    }
}

private fun scatterLeaves(lake: EmakiLake, count: Int, s: Double, r: EmakiRandom): List<LotusLeaf> {
    fun distance(dx: Double, dy: Double) = sqrt(dx * dx + dy * dy)
    val leaves = mutableListOf<LotusLeaf>()
    repeat(900) {
        if (leaves.size >= count) return@repeat
        val a = r() * 6.28
        val q = 0.52 + 0.42 * r()
        val x = lake.x + cos(a) * q * lake.width * 0.47
        val y = lake.y + sin(a) * q * lake.width * lake.tilt * 0.47
        val near = mix(0.75, 1.2, (y - lake.y) / (lake.width * lake.tilt) + 0.5)
        val radius = (15 + 17 * r()) * s * near
        val floats = lake.contains(x - radius, y) && lake.contains(x + radius, y) && lake.contains(x, y + radius * 0.4)
        if (!floats || leaves.any { distance(it.x - x, (it.y - y) * 2.2) < (it.radius + radius) * 0.86 }) return@repeat
        // The middle stays open for the boat and the moon.
        if (distance(x - lake.x - lake.width * 0.1, (y - lake.y) * 1.6) < 92 * s) return@repeat
        leaves += LotusLeaf(x, y, radius, turn = r() * 6.28)
    }
    return leaves.sortedBy { it.y }
}

private fun EmakiStage.paintLotusLeaves(leaves: List<LotusLeaf>, s: Double, box: EmakiCanvas.Box) {
    fun fill(leaf: LotusLeaf) {
        val flat = EmakiShape().move(EmakiPoint(0.0, 0.0))
        flat.path.arcTo(-1f, -1f, 1f, 1f, degrees(leaf.turn + 0.22), degrees(6.283 - 0.44), false)
        flat.close()
        flat.path.transform(
            Matrix().apply {
                setScale(leaf.radius.toFloat(), (leaf.radius * 0.42).toFloat())
                postTranslate(leaf.x.toFloat(), leaf.y.toFloat())
            },
        )
        brush.fill(flat)
    }
    brush.alpha = 1.0
    leaves.forEach(::fill)
    canvas.wipe(canvas.paper, 0.8, box)
    for (leaf in leaves) {
        brush.alpha = 0.55 + 0.4 * EmakiNoise(leaf.x, leaf.y + canvas.top)
        fill(leaf)
    }
    canvas.press(EmakiPigment.MOSS.blended(EmakiPigment.MATSU, 0.5), 1.0, box, grain = 0.4)
    brush.alpha = 0.6
    for (leaf in leaves) for (vein in 0 until 9) {
        val a = leaf.turn + 0.5 + vein * 0.66
        val tip = EmakiPoint(leaf.x + cos(a) * leaf.radius * 0.86, leaf.y + sin(a) * leaf.radius * 0.36)
        taper(listOf(EmakiPoint(leaf.x, leaf.y), tip), from = 0.9 * s, to = 0.4)
    }
    canvas.press(EmakiPigment.MATSU.blended(EmakiPigment.SUMI, 0.4), 0.9, box)
}

internal fun degrees(radians: Double): Float = Math.toDegrees(radians).toFloat()

private val lotusTurns = doubleArrayOf(-1.15, 1.15, -0.62, 0.62, 0.0)

private fun EmakiStage.paintLotus(leaf: LotusLeaf, s: Double, box: EmakiCanvas.Box, r: EmakiRandom) {
    val x = leaf.x + leaf.radius * 0.3
    val h = (20 + r() * 16) * s
    val y = leaf.y
    val radius = 14 * s * mix(0.8, 1.2, r())
    brush.alpha = 0.8
    taper(curve(EmakiPoint(x, y), EmakiPoint(x + 2, y - h * 0.5), EmakiPoint(x, y - h)), from = 2 * s, to = 1.4 * s)
    canvas.press(EmakiPigment.MOSS.blended(EmakiPigment.SUMI, 0.3), 1.2, box)
    fun petals(size: Double) {
        val petal = EmakiShape().move(EmakiPoint(0.0, radius * 0.25))
            .curve(EmakiPoint(0.0, -radius * 1.45 * size), control = EmakiPoint(-radius * 0.62 * size, -radius * 0.5))
            .curve(EmakiPoint(0.0, radius * 0.25), control = EmakiPoint(radius * 0.62 * size, -radius * 0.5))
        for (turn in lotusTurns) {
            val place = Matrix().apply {
                setRotate(degrees(turn))
                postTranslate(x.toFloat(), (y - h).toFloat())
            }
            brush.placed(place) { brush.fill(petal) }
        }
    }
    brush.alpha = 1.0
    petals(1.0)
    canvas.wipe(EmakiPigment(0.985, 0.955, 0.93), 0.97, box)
    brush.alpha = 0.3
    petals(1.0)
    canvas.press(EmakiPigment.ROSE, 0.85, box, grain = 0.3)
    brush.alpha = 0.45
    petals(0.55)
    canvas.press(EmakiPigment.ROSE, 0.7, box, grain = 0.3)
}

private fun EmakiStage.paintBoat(x: Double, y: Double, length: Double, scale: Double) {
    val l = length
    val s = scale
    val box = EmakiCanvas.Box(x - l * 1.6, y - l * 1.4, x + l * 1.6, y + l * 0.8)
    val hull = EmakiShape().move(EmakiPoint(x - l, y - l * 0.16))
        .curve(EmakiPoint(x, y + l * 0.19), control = EmakiPoint(x - l * 0.55, y + l * 0.2))
        .curve(EmakiPoint(x + l * 1.05, y - l * 0.22), control = EmakiPoint(x + l * 0.6, y + l * 0.19))
        .curve(EmakiPoint(x - l, y - l * 0.16), control = EmakiPoint(x + l * 0.3, y + l * 0.02))
        .close()
    brush.alpha = 1.0
    brush.fill(hull)
    canvas.wipe(canvas.paper, 0.95, box)
    brush.fill(hull)
    canvas.pool(EmakiPigment.RUST.blended(EmakiPigment.SUMI, 0.55), 1.3, box)
    brush.lineWidth = 2 * s
    brush.stroke(hull)
    taper(listOf(EmakiPoint(x + l * 0.55, y + l * 0.22), EmakiPoint(x + l * 0.1, y - l * 0.95)), from = 2.4 * s, to = 1.8 * s)
    canvas.press(EmakiPigment.SUMI, 1.5, box)
    brush.alpha = 0.4
    for (step in 0 until 5) {
        val level = y + l * (0.27 + step * 0.07)
        val ripple = listOf(EmakiPoint(x - l * (0.8 - step * 0.1), level), EmakiPoint(x + l * (0.8 - step * 0.12), level))
        taper(ripple, from = 2 * s, to = 1.0)
    }
    canvas.press(EmakiPigment.SUMI, 0.6, box)
}
