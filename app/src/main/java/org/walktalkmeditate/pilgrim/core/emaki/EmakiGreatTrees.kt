// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.graphics.Matrix
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Broad, bare and ginkgo.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiStage+GreatTrees.swift:8-231@6b112a5`.
 */
internal fun EmakiStage.paintCrown(dress: GreatTree, foot: EmakiPoint, height: Double, leaning: Double) {
    val h = height
    val tips = mutableListOf<EmakiPoint>()
    if (dress.kind == EmakiTree.GINKGO) {
        sketchGinkgo(foot, h, tips)
    } else {
        val tall = h * (0.92 + r() * 0.12)
        val angle = -1.57 + leaning * (0.08 + r() * 0.22)
        sketchTrunk(foot, tall, r, tips, angle)
    }
    sketchRoots(foot, RootSpread(count = 7, knee = 13.0, toe = 34.0, drop = 9.0, rise = h * 0.05, thickness = h * 0.022))
    canvas.press(EmakiPigment.SUMI, if (dress.isCold) 1.2 else 1.05, grain = 0.2)
    if (!dress.isCold) paintLeaves(dress.pigment, tips, h)
}

private class Leaves(val count: Int, val size: Double, val spread: Double, val alpha: Double, val strength: Double)

/** Wash, then lit clusters, then single leaves. */
private val leafPasses = listOf(
    Leaves(1, 0.085, 0.07, 0.045, 0.45), Leaves(2, 0.026, 0.08, 0.11, 0.55), Leaves(5, 0.008, 0.095, 0.55, 0.62),
)

private fun EmakiStage.paintLeaves(pigment: EmakiPigment, tips: List<EmakiPoint>, h: Double) {
    for (pass in leafPasses) {
        brush.alpha = pass.alpha
        for (tip in tips) repeat(pass.count) {
            val q = h * pass.size * (0.45 + r() * 0.9)
            val x = tip.x + (r() + r() - 1) * h * pass.spread
            val y = tip.y + (r() + r() - 1) * h * pass.spread
            brush.ellipse(x, y, q, q * 0.8, turn = r() * 3)
        }
        canvas.press(pigment, pass.strength, grain = 0.35)
        if (pass.count == 2) liftLightLeaves(pigment, tips, h)
    }
}

private fun EmakiStage.liftLightLeaves(pigment: EmakiPigment, tips: List<EmakiPoint>, h: Double) {
    brush.alpha = 0.55
    for (tip in tips) repeat(3) {
        val q = h * 0.013 * (0.5 + r())
        val x = tip.x + (r() + r() - 1) * h * 0.085
        val y = tip.y + (r() + r() - 1) * h * 0.075 - h * 0.01
        brush.ellipse(x, y, q, q * 0.8, turn = r() * 3)
    }
    val light = EmakiPigment(exp(-pigment.x * 0.3), exp(-pigment.y * 0.3), exp(-pigment.z * 0.3))
    canvas.wipe(canvas.paper.blended(light, 0.75), 0.85)
}

internal fun EmakiStage.paintFallenLeaves(pigment: EmakiPigment, foot: EmakiPoint, height: Double) {
    brush.alpha = 0.65
    repeat(130) {
        val q = r()
        val radius = 2 + r() * 3.4
        val isFalling = r() < 0.3
        val x = foot.x + (r() + r() - 1) * EmakiCanvas.W * 0.46
        val y = if (isFalling) foot.y - r() * height * 0.5 else foot.y + 10 + q * 60
        brush.ellipse(x, y, radius * 1.25, radius * 0.7, turn = r() * 3)
    }
    canvas.press(pigment, 0.9)
}

private class RootSpread(
    val count: Int,
    val knee: Double,
    val toe: Double,
    val drop: Double,
    val rise: Double,
    val thickness: Double,
)

private fun EmakiStage.sketchRoots(foot: EmakiPoint, roots: RootSpread) {
    for (index in 0 until roots.count) {
        val side = index - (roots.count - 1) / 2.0
        val root = curve(
            EmakiPoint(foot.x, foot.y - roots.rise), EmakiPoint(foot.x + side * roots.knee, foot.y - 2),
            EmakiPoint(foot.x + side * roots.toe, foot.y + roots.drop + r() * 6),
        )
        taper(root, from = roots.thickness, to = 2.0)
    }
}

/** Ginkgo: a tall flame of a tree. */
private fun EmakiStage.sketchGinkgo(foot: EmakiPoint, h: Double, tips: MutableList<EmakiPoint>) {
    brush.alpha = 1.0
    val spine = curve(
        foot, EmakiPoint(foot.x + 14, foot.y - h * 0.5), EmakiPoint(foot.x + (r() - 0.5) * 40, foot.y - h * 1.12), steps = 24,
    )
    taper(spine, from = h * 0.06, to = 2.0)
    for (index in 0 until 17) {
        val q = 0.24 + 0.72 * index / 17 + (r() - 0.5) * 0.04
        val a = spine[max(0, min(24, (q * 24).toInt()))]
        val side = if (index % 2 == 1) 1 else -1
        val flame = sin(PI * clamp(0.2 + q * 0.74)).pow(0.8)
        val length = h * 0.33 * flame * (0.55 + r() * 0.6)
        val end = EmakiPoint(a.x + side * length, a.y - length * (0.75 + r() * 0.6))
        val bend = EmakiPoint(a.x + side * length * (0.35 + r() * 0.3), a.y - length * r() * 0.3)
        val limb = curve(a, bend, end)
        taper(limb, from = h * 0.019 * (1.2 - q), to = 1.0)
        for (step in 4..10 step 3) {
            val from = limb[step]
            val twig = EmakiPoint(from.x + side * length * (0.1 + r() * 0.25), from.y - length * (0.25 + r() * 0.3))
            taper(curve(from, EmakiPoint(mix(from.x, twig.x, 0.6), from.y), twig, steps = 5), from = h * 0.007, to = 0.8)
            repeat(7) { tips += EmakiPoint(twig.x + (r() - 0.5) * h * 0.09, twig.y + (r() - 0.5) * h * 0.09) }
        }
        for (step in 2 until 13) repeat(2) {
            tips += EmakiPoint(limb[step].x + (r() - 0.5) * h * 0.11, limb[step].y + (r() - 0.5) * h * 0.11)
        }
    }
}

/** An old pine, leaning out, its needles in level clouds. */
internal fun EmakiStage.paintGreatPine(foot: EmakiPoint, height: Double, leaning: Double, isSnowy: Boolean) {
    val h = height
    val d = leaning
    val (x, y) = foot
    val waist = EmakiPoint(x + d * h * 0.17, y - h * 0.44)
    val spine = curve(foot, EmakiPoint(x - d * h * 0.02, y - h * 0.26), waist, steps = 14) +
        curve(waist, EmakiPoint(x + d * h * 0.36, y - h * 0.64), EmakiPoint(x + d * h * 0.1, y - h * 0.88), steps = 14).drop(1)
    brush.alpha = 1.0
    taper(spine, from = h * 0.088, to = h * 0.018)
    sketchRoots(foot, RootSpread(count = 6, knee = 16.0, toe = 42.0, drop = 10.0, rise = h * 0.06, thickness = h * 0.028))
    val clouds = sketchPineLimbs(spine, h, d)
    canvas.press(EmakiPigment.SUMI.blended(EmakiPigment.RUST, 0.22), 1.15, grain = 0.28)
    paintBark(spine, h)
    for (cloud in clouds) paintNeedles(cloud, isSnowy)
}

private class NeedleCloud(val x: Double, val y: Double, val width: Double)

private class PineLimb(val step: Int, val dx: Double, val dy: Double, val width: Double)

private fun EmakiStage.sketchPineLimbs(spine: List<EmakiPoint>, h: Double, d: Double): List<NeedleCloud> {
    val limbs = listOf(
        PineLimb(8, d * 0.4, -0.05, 0.19), PineLimb(12, -d * 0.36, -0.09, 0.2), PineLimb(15, d * 0.3, -0.1, 0.16),
        PineLimb(18, -d * 0.3, -0.07, 0.17), PineLimb(21, d * 0.2, -0.1, 0.15), PineLimb(24, -d * 0.17, -0.09, 0.15),
        PineLimb(28, 0.0, -0.03, 0.16),
    )
    val clouds = mutableListOf<NeedleCloud>()
    for (each in limbs) {
        val a = spine[min(each.step, spine.size - 1)]
        val b = EmakiPoint(a.x + each.dx * h * (0.85 + r() * 0.3), a.y + each.dy * h)
        val limb = curve(a, EmakiPoint((a.x + b.x) / 2, a.y + (r() - 0.3) * h * 0.05), b)
        taper(limb, from = h * 0.026, to = h * 0.008)
        clouds += NeedleCloud(b.x, b.y, each.width * h * (0.85 + r() * 0.3))
        if (abs(each.dx) > 0.25) {
            clouds += NeedleCloud(mix(a.x, b.x, 0.5), mix(a.y, b.y, 0.5) - h * 0.05, each.width * h * 0.62)
        }
    }
    return clouds.sortedBy { it.y }
}

private fun EmakiStage.paintBark(spine: List<EmakiPoint>, h: Double) {
    brush.alpha = 0.5
    brush.lineWidth = 1.2
    repeat(130) {
        val a = spine[(r() * 20).toInt()]
        val place = Matrix().apply {
            setScale((h * 0.009).toFloat(), (h * 0.013).toFloat())
            postRotate(degrees(0.4))
            postTranslate((a.x + (r() - 0.5) * h * 0.05).toFloat(), a.y.toFloat())
        }
        val scale = EmakiShape()
        scale.path.addArc(-1f, -1f, 1f, 1f, 0f, degrees(5.0))
        scale.path.transform(place)
        brush.stroke(scale)
    }
    canvas.press(EmakiPigment.SUMI, 0.8)
}

private fun EmakiStage.paintNeedles(cloud: NeedleCloud, isSnowy: Boolean) {
    val w = cloud.width
    val x = cloud.x
    val y = cloud.y
    val box = EmakiCanvas.Box(x - w * 1.5, y - w, x + w * 1.5, y + w)
    fun puffs(count: Int, alpha: Double, rise: Double) {
        brush.alpha = alpha
        repeat(count) {
            val o = r() * 2 - 1
            brush.ellipse(x + o * w * 0.85, y - (1 - o * o) * w * rise * r(), w * 0.24, w * 0.11)
        }
    }
    puffs(26, alpha = 0.5, rise = 0.22)
    canvas.wipe(canvas.paper, 0.75, box)
    puffs(22, alpha = 0.13, rise = 0.2)
    canvas.press(EmakiPigment.MATSU.blended(ground.land, if (isSnowy) 0.5 else 0.15), 0.9, box, grain = 0.4)
    repeat(330) {
        val o = (r() + r() - 1) * 1.02
        val px = x + o * w
        val py = y + (r() - 0.5) * w * 0.1 - (1 - o * o) * w * 0.26 * r()
        val angle = -1.57 + o * 0.95 + (r() - 0.5) * 0.6
        val length = w * (0.09 + r() * 0.1)
        brush.alpha = 0.35 + r() * 0.55
        taper(listOf(EmakiPoint(px, py), EmakiPoint(px + cos(angle) * length, py + sin(angle) * length)), from = 1.7, to = 0.7)
    }
    canvas.press(EmakiPigment.MATSU.blended(EmakiPigment.SUMI, 0.35), 1.2, box)
    if (!isSnowy) return
    brush.alpha = 0.9
    repeat(16) {
        val o = r() * 2 - 1
        brush.ellipse(x + o * w * 0.8, y - (1 - o * o) * w * 0.3 - w * 0.05, w * 0.17, w * 0.035)
    }
    canvas.wipe(EmakiPigment(0.985, 0.985, 0.975), 0.95, box)
}

internal fun EmakiStage.paintGreatWillow(foot: EmakiPoint, height: Double, leaning: Double) {
    val h = height
    val d = leaning
    val (x, y) = foot
    val spine = curve(foot, EmakiPoint(x - d * h * 0.05, y - h * 0.4), EmakiPoint(x + d * h * 0.13, y - h * 0.72), steps = 16)
    brush.alpha = 1.0
    taper(spine, from = h * 0.08, to = h * 0.026)
    sketchRoots(foot, RootSpread(count = 6, knee = 15.0, toe = 38.0, drop = 9.0, rise = h * 0.06, thickness = h * 0.026))
    val limbs = List(15) { index ->
        val u = r()
        val a = spine[8 + (r() * 8).toInt()]
        val q = clamp((index + 0.5) / 15 * 2 - 1 + (r() - 0.5) * 0.14, -1.0, 1.0)
        val top = y - h * (1 - q * q * 0.22 + (r() - 0.5) * 0.1)
        val b = EmakiPoint(a.x + q * h * (0.36 + r() * 0.12), top + h * 0.1 * abs(q))
        val limb = curve(a, EmakiPoint(mix(a.x, b.x, 0.55 + u * 0.2), top - h * 0.03), b, steps = 14)
        if (index % 2 == 0) taper(limb, from = h * 0.017, to = 1.0)
        limb
    }
    canvas.press(EmakiPigment.SUMI, 1.1, grain = 0.25)
    repeat(420) { sketchWithy(limbs, floor = y - 14, h = h, d = d, alpha = 0.5) }
    canvas.press(EmakiPigment.MATSU.blended(EmakiPigment.OCHRE, 0.5), 0.55, grain = 0.35)
    repeat(330) { sketchWithy(limbs, floor = y - 14, h = h, d = d, alpha = 0.75) }
    canvas.press(EmakiPigment.MATSU.blended(EmakiPigment.OCHRE, 0.22), 1.0, grain = 0.35)
}

/** One hanging branch and its leaves. */
private fun EmakiStage.sketchWithy(limbs: List<List<EmakiPoint>>, floor: Double, h: Double, d: Double, alpha: Double) {
    val limb = limbs[(r() * 15).toInt()]
    val a = limb[5 + (r() * 10).toInt()]
    val length = h * (0.3 + r() * 0.42)
    val sway = (r() - 0.5) * h * 0.05 + d * h * 0.035
    val end = min(floor, a.y + length)
    val knee = EmakiPoint(a.x + sway * 0.4, mix(a.y, end, 0.35))
    val withy = curve(a, EmakiPoint(a.x + (r() - 0.5) * h * 0.05, a.y - h * 0.015), knee, steps = 5) +
        curve(knee, EmakiPoint(a.x + sway * 0.7, mix(a.y, end, 0.7)), EmakiPoint(a.x + sway * 1.6, end), steps = 6)
    brush.alpha = alpha * (0.5 + r() * 0.5)
    taper(withy, from = 1.3, to = 0.6)
    for (step in 3 until 13) {
        val from = withy[min(step, withy.size - 1)]
        for (side in -1..1 step 2) {
            val leaf = h * 0.02 * (0.6 + r() * 0.6)
            taper(listOf(from, EmakiPoint(from.x + side * leaf * 0.5, from.y + leaf)), from = 2.6, to = 0.5)
        }
    }
}
