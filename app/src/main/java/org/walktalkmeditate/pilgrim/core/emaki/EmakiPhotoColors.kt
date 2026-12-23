// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round

/**
 * Finds the two colors a photo would leave as a flower.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiPhotoColors.swift:5-43@6b112a5`.
 */
internal object EmakiPhotoColors {
    private const val SIDE = 28
    private const val PILES = 18

    private class Pile {
        var weight = 0.0
        var red = 0.0
        var green = 0.0
        var blue = 0.0
        val color get() = listOf(round(red / weight), round(green / weight), round(blue / weight))
    }

    /** Null when nothing in the photo has a color of its own. */
    fun of(photo: Bitmap): List<List<Double>>? {
        val piles = List(PILES) { Pile() }
        for (pixel in middle(photo)) {
            val red = (pixel shr 16 and 0xFF).toDouble()
            val green = (pixel shr 8 and 0xFF).toDouble()
            val blue = (pixel and 0xFF).toDouble()
            val most = max(red, max(green, blue))
            val range = most - min(red, min(green, blue))
            if (most < 60 || range < 38) continue
            val hue = hue(red, green, blue, most, range)
            val depth = range / most
            // Leaves and sky fill most photos. Held back, they leave room for what the walker stopped for.
            val interest = if (hue >= 1 && hue < 2.9) 0.12 else if (hue >= 3 && hue < 4.25) 0.3 else 1.0
            val weight = depth * depth * (most / 255).pow(1.5) * interest
            piles[min(PILES - 1, (hue * 3).toInt())].apply {
                this.weight += weight
                this.red += red * weight
                this.green += green * weight
                this.blue += blue * weight
            }
        }
        return piles.filter { it.weight > 0 }.sortedByDescending { it.weight }.take(2).map { it.color }.ifEmpty { null }
    }

    /** The square in the middle, as few pixels. Halved step by step, or most of the photo would be skipped over. */
    private fun middle(photo: Bitmap): IntArray {
        val side = min(photo.width, photo.height)
        var square = Bitmap.createBitmap(photo, (photo.width - side) / 2, (photo.height - side) / 2, side, side)
        while (square.width > SIDE) {
            val next = max(SIDE, square.width / 2)
            square = Bitmap.createScaledBitmap(square, next, next, true)
        }
        return IntArray(square.width * square.height).also { square.getPixels(it, 0, square.width, 0, 0, square.width, square.height) }
    }

    /** 0 to 6: red, yellow, green, cyan, blue, magenta and back. */
    private fun hue(red: Double, green: Double, blue: Double, most: Double, range: Double): Double = when (most) {
        red -> ((green - blue) / range).let { if (it < 0) it + 6 else it }
        green -> (blue - red) / range + 2
        else -> (red - green) / range + 4
    }
}
