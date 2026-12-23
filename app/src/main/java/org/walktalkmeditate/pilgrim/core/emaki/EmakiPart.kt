// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where one walk is in a painting, as a soft mask a hundredth the size of the page.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiPart.swift:5-38@6b112a5`.
 */
internal object EmakiPart {
    /** Opaque over what [owner] painted, clear elsewhere. Null when it painted nothing that can be told apart. */
    fun mask(owner: EmakiOwner, owners: EmakiOwnerMap): Bitmap? {
        val columns = EmakiOwnerMap.COLUMNS
        val rows = EmakiOwnerMap.ROWS
        var cells = DoubleArray(columns * rows) { if (owners.owner(it % columns, it / columns) == owner) 1.0 else 0.0 }
        if (cells.none { it == 1.0 }) return null
        // Spread first, so that blurring the edge does not eat into thin water.
        cells = spread(cells, columns, rows) { a, b -> max(a, b) }
        repeat(2) { cells = spread(cells, columns, rows) { a, b -> a + b / 9 } }
        val colors = IntArray(cells.size) { ((clamp(cells[it]) * 255).roundToInt() shl 24) or 0xFFFFFF }
        return Bitmap.createBitmap(colors, columns, rows, Bitmap.Config.ARGB_8888)
    }

    private fun spread(cells: DoubleArray, columns: Int, rows: Int, add: (Double, Double) -> Double) =
        DoubleArray(rows * columns) { index ->
            val row = index / columns
            val column = index % columns
            var value = 0.0
            for (y in max(0, row - 1)..min(rows - 1, row + 1)) {
                for (x in max(0, column - 1)..min(columns - 1, column + 1)) value = add(value, cells[y * columns + x])
            }
            value
        }
}
