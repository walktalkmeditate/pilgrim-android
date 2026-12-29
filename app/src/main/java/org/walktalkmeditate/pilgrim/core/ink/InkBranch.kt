// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import android.graphics.Bitmap
import android.graphics.Matrix
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPigment
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPoint
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRandom
import org.walktalkmeditate.pilgrim.core.emaki.EmakiShape
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStage
import org.walktalkmeditate.pilgrim.core.emaki.clamp
import org.walktalkmeditate.pilgrim.core.emaki.curve
import org.walktalkmeditate.pilgrim.core.emaki.fill
import org.walktalkmeditate.pilgrim.core.emaki.mix
import org.walktalkmeditate.pilgrim.core.emaki.taper

/**
 * The branch that leans in beside the Journal, with the latest seal on a
 * thread. Measured on a page 1000 wide whose lower edge is the lower edge of
 * the screen.
 *
 * Ported from `Pilgrim/Models/Ink/InkBranch.swift`.
 */
internal object InkBranch {
    enum class Season {
        WINTER, SPRING, SUMMER, AUTUMN;

        companion object {
            fun on(date: LocalDate, isSouthern: Boolean) = entries[(date.monthValue + (if (isSouthern) 6 else 0)) % 12 / 3]
        }
    }

    /** What is painted. It reaches beyond the edge of the screen, so that no end shows when it bends. */
    val FRAME = EmakiCanvas.Box(640.0, 900.0, 1060.0, 1250.0)

    /** Where it grows from, and where the thread is tied. */
    val ROOT = EmakiPoint(1030.0, 1052.0)
    val KNOT = EmakiPoint(885.0, 1100.0)
    val TAG = EmakiPoint(886.0, 1330.0)
    const val TAG_RADIUS = 76.0
    val TAG_FRAME = EmakiCanvas.Box(TAG.x - 96, TAG.y - 96, TAG.x + 96, TAG.y + 96)

    /** How high above the lower edge the leaves are, and how far in they reach. */
    val LEAVES = 290.0..540.0
    const val REACH = 690.0
    private const val MOST_LIFT = 250
    private const val MOST_DIP = 60
    private const val AIR = 10.0

    /** The canvas ends at 1000, and the branch does not. */
    private const val SHIFT = 60.0

    /** How far the branch must rise to leave these words free, less than nothing when it must dip, or null when neither helps. */
    fun lift(words: List<ClosedFloatingPointRange<Double>>): Double? =
        (0..MOST_LIFT step 5).asSequence().flatMap { sequenceOf(it, -it) }.filter { it >= -MOST_DIP }.firstOrNull { lift ->
            words.none { it.start <= LEAVES.endInclusive + lift + AIR && it.endInclusive >= LEAVES.start + lift - AIR }
        }?.toDouble()

    /** The painted parts, with nothing behind them. */
    class Picture(val leaves: Bitmap, val wood: Bitmap)

    /** Slow enough that callers must stay off the main thread. */
    fun picture(season: Season, isNight: Boolean) = Picture(paint(season, isNight), paintTag(isNight))

    fun paint(season: Season, isNight: Boolean): Bitmap = cutOut(FRAME, isNight) { InkBranchBrush(it).paint(season) }

    /** The round of wood, before a seal is printed on it. */
    fun paintTag(isNight: Boolean): Bitmap = cutOut(TAG_FRAME, isNight) { InkBranchBrush(it).paintTag() }

    /**
     * Painted once on white and once on black. Where the two agree the paint
     * is thick, and where they differ the land shows through.
     */
    private fun cutOut(box: EmakiCanvas.Box, isNight: Boolean, paint: (EmakiStage) -> Unit): Bitmap {
        val width = (box.x1 - box.x0).toInt()
        val height = (box.y1 - box.y0).toInt()
        val left = (box.x0 - SHIFT).toInt()
        val top = box.y0.toInt()

        /** Only this part is kept, so that there is never more than one whole canvas. */
        fun painted(color: Double): FloatArray {
            val stage = InkPainter.stage()
            stage.canvas.fill(EmakiPigment(color, color, color))
            stage.brush.placed(Matrix().apply { setTranslate(-SHIFT.toFloat(), 0f) }) { paint(stage) }
            stage.brush.recycle()
            val pixels = stage.canvas.pixels
            return FloatArray(width * height * 3) { pixels[((it / 3 / width + top) * EmakiCanvas.WIDTH + it / 3 % width + left) * 3 + it % 3] }
        }
        val onWhite = painted(1.0)
        val onBlack = painted(0.0)
        val light = if (isNight) 0.86 else 1.0
        val colors = IntArray(width * height) { place ->
            val from = place * 3
            val through = (0..2).sumOf { (onWhite[from + it] - onBlack[from + it]).toDouble() } / 3
            val alpha = clamp(1 - through)
            (0..2).fold((255 * alpha).toInt()) { color, channel ->
                // Android wants colors as they are before the paint is thinned.
                (color shl 8) or (if (alpha > 0.004) (255 * clamp(onBlack[from + channel] * light / alpha)).toInt() else 0)
            }
        }
        return Bitmap.createBitmap(colors, width, height, Bitmap.Config.ARGB_8888)
    }

    /** Thin ink would let the land's own colors through and turn dark on them, so most of this is painted thick. */
    private class InkBranchBrush(private val stage: EmakiStage) {
        private val canvas = stage.canvas
        private val brush = stage.brush
        private val r = EmakiRandom(41)

        fun paint(season: Season) {
            val (wood, twigs) = paintWood()
            val leafy = twigs.flatMap { twig -> twig.filterIndexed { index, _ -> index > twig.size * 0.35 && index % 2 == 1 } }
            val spots = leafy + (16 until wood.size step 3).map { wood[it] }
            when (season) {
                Season.WINTER -> paintSnowyPine(spots, wood, twigs)
                Season.SPRING -> spots.forEach(::paintBlossom)
                Season.SUMMER -> with(EmakiPigment) { paintMaple(spots, listOf(MOSS, MOSS.blended(MATSU, 0.5), MOSS.blended(OCHRE, 0.4))) }
                Season.AUTUMN -> paintMaple(spots, listOf(EmakiPigment(0.16, 1.05, 1.35), EmakiPigment(0.12, 0.72, 1.3), EmakiPigment(0.26, 1.2, 1.3)))
            }
        }

        private class Twig(val at: Int, val dx: Double, val dy: Double)

        private fun paintWood(): Pair<List<EmakiPoint>, List<List<EmakiPoint>>> {
            val wood = curve(EmakiPoint(1030.0, 1052.0), EmakiPoint(955.0, 1062.0), EmakiPoint(893.0, 1100.0), steps = 14) +
                curve(EmakiPoint(893.0, 1100.0), EmakiPoint(835.0, 1134.0), EmakiPoint(768.0, 1128.0), steps = 14).drop(1)
            val twigs = mutableListOf<List<EmakiPoint>>()
            brush.alpha = 1.0
            stage.taper(listOf(EmakiPoint(1062.0, 1050.0)) + wood, from = 20.0, to = 4.0)
            for (grown in listOf(Twig(4, -62.0, -46.0), Twig(9, -82.0, -44.0), Twig(15, -80.0, -36.0), Twig(21, -58.0, 30.0), Twig(26, -56.0, -18.0))) {
                val a = wood[grown.at]
                val b = EmakiPoint(a.x + grown.dx, a.y + grown.dy)
                val twig = curve(a, EmakiPoint((a.x + b.x) / 2 + 14, mix(a.y, b.y, 0.62)), b)
                stage.taper(twig, from = 6.5, to = 1.6)
                twigs += twig
                for ((from, side) in listOf(5 to 1.0, 8 to -1.0)) {
                    val c = twig[from]
                    val d = EmakiPoint(c.x + grown.dx * 0.36 + side * 20, c.y + grown.dy * 0.3 + side * 16)
                    val end = curve(c, EmakiPoint((c.x + d.x) / 2, c.y), d, steps = 6)
                    stage.taper(end, from = 4.0, to = 1.2)
                    twigs += end
                }
            }
            canvas.wipe(EmakiPigment(0.27, 0.23, 0.2), 0.94)
            repeat(60) {
                val a = wood[(r() * 26).toInt()]
                brush.alpha = 0.5
                brush.ellipse(a.x, a.y + (r() - 0.5) * 12, 6.0, 1.6, turn = r())
            }
            canvas.press(EmakiPigment.SUMI, 0.9)
            return wood to twigs
        }

        private fun box(x: Double, y: Double, reach: Double) = EmakiCanvas.Box(x - SHIFT - reach, y - reach, x - SHIFT + reach, y + reach)

        private fun paintBlossom(spot: EmakiPoint) {
            if (r() >= 0.8) return
            val x = spot.x + (r() - 0.5) * 26
            val y = spot.y + (r() - 0.5) * 24
            val size = 13 + r() * 7
            val turn = r() * 6
            val open = 0.7 + 0.3 * r()
            val box = box(x, y, size * 1.6)
            fun petals(size: Double, alpha: Double) {
                brush.alpha = alpha
                for (petal in 0 until 5) {
                    val place = Matrix().apply {
                        setTranslate(x.toFloat(), y.toFloat())
                        preRotate(Math.toDegrees(turn + petal * 1.2566).toFloat())
                        preScale(1f, open.toFloat())
                    }
                    brush.placed(place) { brush.ellipse(0.0, -size * 0.62, size * 0.44, size * 0.56) }
                }
            }
            petals(size, alpha = 1.0)
            canvas.wipe(EmakiPigment(0.99, 0.94, 0.935), 0.97, box)
            petals(size, alpha = 0.5)
            canvas.press(EmakiPigment.ROSE, 0.55, box, grain = 0.4)
            petals(size * 0.42, alpha = 0.8)
            canvas.press(EmakiPigment.ROSE, 0.8, box, grain = 0.3)
            brush.alpha = 1.0
            for (thread in 0 until 5) {
                val angle = thread * 1.3 + turn
                brush.ellipse(x + cos(angle) * size * 0.32, y + sin(angle) * size * 0.3, 1.5, 1.5)
            }
            canvas.press(EmakiPigment.OCHRE, 1.6, box, grain = 0.1)
        }

        private fun paintMaple(spots: List<EmakiPoint>, pigments: List<EmakiPigment>) = repeat(2) {
            for (spot in spots) {
                if (r() < 0.42) continue
                val x = spot.x + (r() - 0.5) * 44
                val y = spot.y + (r() - 0.3) * 40
                val size = 17 + r() * 12
                val turn = 3.14 + (r() - 0.5) * 2.2
                val pigment = pigments[(r() * 3).toInt()]
                val box = box(x, y, size * 1.4)
                val leaf = EmakiShape()
                for (step in 0..28) {
                    val angle = -2.3 + 4.6 * step / 28
                    val lobe = abs(cos(angle * 3.35)).pow(1.6)
                    val out = size * (0.3 + 0.82 * lobe * (1 - abs(angle) * 0.17))
                    val across = sin(angle) * out
                    val down = -cos(angle) * out
                    val point = EmakiPoint(x + across * cos(turn) - down * sin(turn), y + across * sin(turn) + down * cos(turn))
                    if (step == 0) leaf.move(point) else leaf.line(point)
                }
                leaf.close()
                brush.alpha = 0.9
                brush.fill(leaf)
                canvas.wipe(EmakiPigment(0.95, 0.93, 0.88), 0.92, box)
                brush.fill(leaf)
                canvas.press(pigment, 0.95, box, grain = 0.45)
            }
        }

        private class Drift(val x: Double, val y: Double, val rx: Double, val ry: Double, val turn: Double)

        private fun paintSnowyPine(spots: List<EmakiPoint>, wood: List<EmakiPoint>, twigs: List<List<EmakiPoint>>) {
            for (spot in spots) {
                repeat(46) {
                    val angle = -1.57 + (r() + r() - 1) * 1.5
                    val length = 20 + r() * 22
                    brush.alpha = 0.35 + 0.6 * r()
                    val from = EmakiPoint(spot.x + (r() - 0.5) * 12, spot.y + (r() - 0.5) * 8)
                    stage.taper(listOf(from, EmakiPoint(spot.x + cos(angle) * length, spot.y + sin(angle) * length)), from = 1.9, to = 0.7)
                }
            }
            canvas.wipe(EmakiPigment(0.2, 0.31, 0.25), 0.95)
            val drifts = spots.mapNotNull {
                if (r() < 0.55) Drift(it.x + (r() - 0.5) * 16, it.y - 14 - r() * 9, 15 + r() * 9, 5 + r() * 3.5, (r() - 0.5) * 0.4) else null
            }
            fun snow(lower: Double) {
                brush.alpha = 1.0
                stage.taper(wood.mapIndexed { index, it -> EmakiPoint(it.x, it.y - mix(9.0, 3.0, index.toDouble() / wood.size) + lower) }, from = 9.0, to = 4.0)
                twigs.filterIndexed { index, _ -> index % 3 == 0 }.forEach { twig ->
                    stage.taper(twig.map { EmakiPoint(it.x, it.y - 3 + lower) }, from = 5.0, to = 2.5)
                }
                // Three soft lumps make one drift.
                for (drift in drifts) for ((across, size) in listOf(-0.45 to 0.62, 0.1 to 0.9, 0.55 to 0.55)) {
                    brush.ellipse(drift.x + across * drift.rx, drift.y + abs(across) * 3 + lower, drift.rx * size, drift.ry * size * 1.25, turn = drift.turn)
                }
            }
            // Its own shadow first, a little lower.
            snow(lower = 2.5)
            canvas.wipe(EmakiPigment(0.74, 0.8, 0.86), 0.95)
            snow(lower = 0.0)
            canvas.wipe(EmakiPigment(0.985, 0.985, 0.98), 0.97)
        }

        fun paintTag() {
            fun round(radius: Double, lower: Double = 0.0) = brush.ellipse(TAG.x, TAG.y + lower, radius, radius)
            for (ring in 0 until 7) {
                brush.alpha = 0.05
                round(TAG_RADIUS + 1 + ring * 2, lower = 5.0)
            }
            canvas.press(EmakiPigment.SUMI, 0.6, grain = 0.1)
            // The rim first, and the wood inside it.
            brush.alpha = 1.0
            round(TAG_RADIUS)
            canvas.wipe(EmakiPigment(0.72, 0.58, 0.46), 1.0)
            brush.alpha = 1.0
            round(TAG_RADIUS - 3)
            canvas.wipe(EmakiPigment(0.97, 0.935, 0.86), 1.0)
            brush.alpha = 0.28
            round(TAG_RADIUS - 3)
            canvas.press(EmakiPigment.OCHRE, 0.3, grain = 1.0)
            brush.alpha = 1.0
            brush.ellipse(TAG.x, TAG.y - TAG_RADIUS + 11, 4.5, 4.5)
            canvas.wipe(EmakiPigment(0.72, 0.2, 0.14), 1.0)
        }
    }
}
