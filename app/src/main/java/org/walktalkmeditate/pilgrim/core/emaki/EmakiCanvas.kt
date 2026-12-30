// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.graphics.Bitmap
import java.lang.ref.SoftReference
import java.util.stream.IntStream
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One sheet of paper: a float buffer that pigments multiply into, and a
 * scratch sheet where shapes are drawn before they are pressed onto the paper
 * as ink.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiCanvas.swift:7-191@6b112a5`.
 *
 * @param isWanted asked before every pass over the page. Once it says no,
 * the rest is skipped and the painting comes to nothing. On iOS a task-local
 * answers this (`EmakiWork.swift:4-18@6b112a5`).
 */
internal class EmakiCanvas(
    /** What mist and water lift toward. Night scenes change it part way. */
    var paper: EmakiPigment,
    private val isWanted: () -> Boolean,
) {
    data class Box(val x0: Double, val y0: Double, val x1: Double, val y1: Double)

    val pixels = FloatArray(WIDTH * HEIGHT * 3)
    var damp = 1.0

    /** Where this sheet begins in a longer painting. What crosses the edge between two sheets then has the same noise on both. */
    var top = 0.0

    /** One sheet of a longer painting has no edges of its own to shade. */
    var isWindow = false
    val owners = EmakiOwnerMap()

    /** Whose marks are being painted right now. */
    var claimants: List<EmakiOwner> = emptyList()
    val brush = EmakiBrush(WIDTH, HEIGHT)

    /** Some of the painting was skipped, so none of it may be shown. */
    private var isAbandoned = false

    init {
        for (index in 0 until WIDTH * HEIGHT) for (channel in 0 until 3) pixels[index * 3 + channel] = paper[channel].toFloat()
    }

    fun ink(index: Int, density: Double, pigment: EmakiPigment) {
        val k = index * 3
        pixels[k] = (pixels[k] * exp(-density * pigment.x)).toFloat()
        pixels[k + 1] = (pixels[k + 1] * exp(-density * pigment.y)).toFloat()
        pixels[k + 2] = (pixels[k + 2] * exp(-density * pigment.z)).toFloat()
    }

    fun lift(index: Int, amount: Double, color: EmakiPigment) {
        val k = index * 3
        pixels[k] += ((color.x - pixels[k]) * amount).toFloat()
        pixels[k + 1] += ((color.y - pixels[k + 1]) * amount).toFloat()
        pixels[k + 2] += ((color.z - pixels[k + 2]) * amount).toFloat()
    }

    /**
     * Runs [row] for every y in the range, several rows at once. A row may
     * touch only its own pixels and must not draw from an [EmakiRandom].
     */
    fun rows(range: IntRange, row: (Int) -> Unit) {
        if (range.isEmpty() || isAbandoned) return
        if (!isWanted()) {
            isAbandoned = true
            return
        }
        val count = range.last - range.first + 1
        val bands = min(12, count)
        IntStream.range(0, bands).parallel().forEach { band ->
            for (y in range.first + count * band / bands until range.first + count * (band + 1) / bands) row(y)
        }
    }

    /**
     * Reads the scratch sheet inside [box], hands each touched pixel to
     * [apply], then wipes the scratch sheet clean.
     */
    private inline fun consume(box: Box, crossinline apply: (index: Int, x: Int, y: Int, alpha: Double) -> Unit) {
        val x0 = max(0, box.x0.toInt())
        val y0 = max(0, box.y0.toInt())
        val x1 = min(WIDTH, box.x1.toInt())
        val y1 = min(HEIGHT, box.y1.toInt())
        if (x1 <= x0 || y1 <= y0) return
        val mask = brush.coverage()
        val stride = brush.rowBytes
        rows(y0 until y1) { y ->
            for (x in x0 until x1) {
                val value = mask[y * stride + x].toInt() and 0xFF
                if (value != 0) apply(y * WIDTH + x, x, y, value / 255.0)
            }
        }
        claim(box) { x, y -> isMarked(mask, stride, x, y) }
        brush.clean()
    }

    /** Asked of every cell under every mark, so it is written without the ranges that would make garbage. */
    private fun isMarked(mask: ByteArray, stride: Int, x: Int, y: Int): Boolean {
        var row = y
        while (row < y + OWNER_CELL) {
            var column = x
            while (column < x + OWNER_CELL) {
                if ((mask[row * stride + column].toInt() and 0xFF) > 60) return true
                column += 3
            }
            row += 3
        }
        return false
    }

    /** Which pixels of a patch the scratch sheet covers, row by row. Wipes the scratch sheet clean. */
    fun readScratch(columns: IntRange, rows: IntRange): BooleanArray {
        val mask = brush.coverage()
        val across = columns.count()
        val covered = BooleanArray(rows.count() * across) { place ->
            val at = (rows.first + place / across) * brush.rowBytes + columns.first + place % across
            (mask[at].toInt() and 0xFF) > 127
        }
        brush.clean()
        return covered
    }

    /** Stamps the scratch sheet as pigment. [grain] is how much the paper breaks it up. */
    fun press(pigment: EmakiPigment, strength: Double, box: Box = PAGE, grain: Double = 0.5) {
        consume(box) { index, x, y, alpha ->
            val speckle = 1 - grain + 2 * grain * EmakiNoise(x * 0.4, (y + top) * 0.4)
            ink(index, alpha * strength * speckle, pigment)
        }
    }

    /** Lifts the paper toward a color wherever the scratch sheet was drawn on. */
    fun wipe(color: EmakiPigment, amount: Double, box: Box = PAGE) {
        consume(box) { index, _, _, alpha -> lift(index, alpha * amount, color) }
    }

    /** Like [press], with the ink pooling, so a flat silhouette reads as one loaded brush. */
    fun pool(pigment: EmakiPigment, strength: Double, box: Box) {
        val x0 = max(0, box.x0.toInt()).toDouble()
        // One sheet of a longer painting may show only the lower half of a shape, which pools as the whole does.
        val y0 = if (isWindow) floor(box.y0) else max(0, box.y0.toInt()).toDouble()
        val scale = 110 / (box.y1 - box.y0)
        consume(box) { index, x, y, alpha ->
            val pooled = 0.55 + 0.95 * EmakiNoise.fractal((x - x0) * 0.07 * scale * 1.4 + 3, (y - y0) * 0.10 * scale * 1.4, 3)
            val speckle = 0.86 + 0.28 * EmakiNoise(x * 0.4, (y + top) * 0.4)
            ink(index, alpha * strength * pooled * speckle, pigment)
        }
    }

    /** The finished picture, or null when the painting stopped being wanted. */
    fun image(): Bitmap? {
        val grain = EmakiPaper.grain()
        // Every other sheet has its paper upside down, so the grain runs on across the edge.
        val isTurned = isWindow && Math.rint(this.top / H).toInt() % 2 != 0
        val picture = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        // A strip at a time, so that no second copy of the whole page is needed.
        val strip = IntArray(WIDTH * STRIP)
        for (top in 0 until HEIGHT step STRIP) {
            rows(top until top + STRIP) { y ->
                val dy = (y - H / 2) / H
                for (x in 0 until WIDTH) {
                    val index = y * WIDTH + x
                    val dx = (x - W / 2) / W
                    val away = sqrt(dx * dx + dy * dy) * 1.45
                    val vignette = if (isWindow) 1.0 else 1 - 0.055 * away * away * away
                    val tooth = grain[if (isTurned) (HEIGHT - 1 - y) * WIDTH + x else index]
                    var color = 0xFF
                    for (channel in 0 until 3) {
                        val value = pixels[index * 3 + channel].toDouble()
                        val lit = value * vignette + tooth * (0.45 + 0.75 * value)
                        color = (color shl 8) or Math.rint(255 * clamp(lit)).toInt()
                    }
                    strip[(y - top) * WIDTH + x] = color
                }
            }
            if (isAbandoned) {
                picture.recycle()
                return null
            }
            picture.setPixels(strip, 0, WIDTH, 0, top, WIDTH, STRIP)
        }
        return picture
    }

    companion object {
        const val WIDTH = 1000
        const val HEIGHT = 1500
        const val W = 1000.0
        const val H = 1500.0
        val PAGE = Box(0.0, 0.0, W, H)

        /** How many pixels one cell of the owner map is wide and tall. */
        const val OWNER_CELL = WIDTH / EmakiOwnerMap.COLUMNS
        private const val STRIP = 100
    }
}

/**
 * The sheet's own tooth and fibers, the same under every painting. Six
 * megabytes, so Android may take it back between paintings.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiCanvas.swift:194-224@6b112a5`.
 */
internal object EmakiPaper {
    private var kept = SoftReference<FloatArray>(null)

    @Synchronized
    fun grain(): FloatArray = kept.get() ?: made().also { kept = SoftReference(it) }

    private fun made(): FloatArray {
        val width = EmakiCanvas.WIDTH
        val height = EmakiCanvas.HEIGHT
        val grain = FloatArray(width * height)
        IntStream.range(0, height).parallel().forEach { row ->
            val y = row.toDouble()
            for (column in 0 until width) {
                val x = column.toDouble()
                val tooth = (EmakiNoise(x * 0.9, y * 0.9) - 0.5) * 0.03
                val cloud = (EmakiNoise.fractal(x * 0.012, y * 0.012, 3) - 0.5) * 0.05
                val laid = (EmakiNoise(x * 0.02, y * 0.55) - 0.5) * 0.014
                grain[row * width + column] = (tooth + cloud + laid).toFloat()
            }
        }
        val r = EmakiRandom(99)
        repeat(520) {
            var x = r() * EmakiCanvas.W
            var y = r() * EmakiCanvas.H
            var angle = r() * 6.28
            val sign = if (r() < 0.5) -1.0 else 1.0
            val shade = sign * (0.012 + r() * 0.022)
            val length = 20 + r() * 90
            var step = 0.0
            while (step < length) {
                angle += (r() - 0.5) * 0.16
                x += cos(angle)
                y += sin(angle)
                if (x > 0 && x < EmakiCanvas.W && y > 0 && y < EmakiCanvas.H) {
                    val index = y.toInt() * width + x.toInt()
                    grain[index] = (grain[index] + shade).toFloat()
                }
                step += 1
            }
        }
        return grain
    }
}
