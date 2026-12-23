// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

internal sealed interface EmakiOwner {
    /** [EmakiMonth.Walk.index]. */
    data class Walk(val index: Int) : EmakiOwner

    /** The position in [EmakiMonth.released]. */
    data class Released(val index: Int) : EmakiOwner
}

/**
 * Who painted each tenth of the page. Small, because a fingertip is large.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiOwnerMap.swift:9-55@6b112a5`.
 */
internal class EmakiOwnerMap private constructor(
    /** 0 is nobody, positive a walk, negative a released walk; both count from one. */
    private val cells: ShortArray,
) {
    constructor() : this(ShortArray(COLUMNS * ROWS))

    fun bytes(): ByteArray =
        ByteBuffer.allocate(BYTE_COUNT).order(ByteOrder.LITTLE_ENDIAN).also { it.asShortBuffer().put(cells) }.array()

    fun claim(column: Int, row: Int, owner: EmakiOwner) {
        if (column !in 0 until COLUMNS || row !in 0 until ROWS) return
        cells[row * COLUMNS + column] = when (owner) {
            is EmakiOwner.Walk -> owner.index + 1
            is EmakiOwner.Released -> -(owner.index + 1)
        }.toShort()
    }

    /** [x] and [y] are fractions of the page. */
    fun owner(x: Double, y: Double): EmakiOwner? {
        if (x < 0 || x >= 1 || y < 0 || y >= 1) return null
        return owner((x * COLUMNS).toInt(), (y * ROWS).toInt())
    }

    fun owner(column: Int, row: Int): EmakiOwner? {
        if (column !in 0 until COLUMNS || row !in 0 until ROWS) return null
        val value = cells[row * COLUMNS + column].toInt()
        return when {
            value == 0 -> null
            value > 0 -> EmakiOwner.Walk(value - 1)
            else -> EmakiOwner.Released(-value - 1)
        }
    }

    /** The nearest owner a fingertip there would cover. */
    fun ownerNear(x: Double, y: Double): EmakiOwner? {
        val column = floor(x * COLUMNS).toInt()
        val row = floor(y * ROWS).toInt()
        return fingertip.firstNotNullOfOrNull { (across, down) -> owner(column + across, row + down) }
    }

    companion object {
        const val COLUMNS = 100
        const val ROWS = 150
        const val BYTE_COUNT = COLUMNS * ROWS * Short.SIZE_BYTES
        private const val REACH = 4

        private val fingertip = (-REACH..REACH).flatMap { down -> (-REACH..REACH).map { across -> across to down } }
            .filter { (across, down) -> across * across + down * down <= REACH * REACH }
            .sortedBy { (across, down) -> across * across + down * down }

        fun from(bytes: ByteArray): EmakiOwnerMap? {
            if (bytes.size != BYTE_COUNT) return null
            val cells = ShortArray(COLUMNS * ROWS)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(cells)
            return EmakiOwnerMap(cells)
        }
    }
}

/**
 * Gives the claimants every cell in [box] that [isPainted] accepts. Several
 * claimants share the mark side by side. Call it after `rows`, never inside,
 * because rows run at the same time (`EmakiOwnerMap.swift:63-79@6b112a5`).
 */
internal fun EmakiCanvas.claim(box: EmakiCanvas.Box, isPainted: (x: Int, y: Int) -> Boolean) {
    if (claimants.isEmpty()) return
    val cell = EmakiCanvas.OWNER_CELL
    val size = cell.toDouble()
    val columns = span(box.x0 / size, box.x1 / size, EmakiOwnerMap.COLUMNS)
    val rows = span(box.y0 / size, box.y1 / size, EmakiOwnerMap.ROWS)
    val painted = BooleanArray(EmakiOwnerMap.COLUMNS * EmakiOwnerMap.ROWS)
    var left = Int.MAX_VALUE
    var right = -1
    for (row in rows) for (column in columns) {
        if (!isPainted(column * cell, row * cell)) continue
        painted[row * EmakiOwnerMap.COLUMNS + column] = true
        left = min(left, column)
        right = max(right, column)
    }
    if (right < 0) return
    for (row in rows) for (column in left..right) {
        if (painted[row * EmakiOwnerMap.COLUMNS + column]) {
            owners.claim(column, row, claimants[(column - left) * claimants.size / (right - left + 1)])
        }
    }
}

/** Like [claim], asking only about the middle of each cell. */
internal fun EmakiCanvas.claimMiddles(box: EmakiCanvas.Box, isInside: (x: Double, y: Double) -> Boolean) {
    val half = EmakiCanvas.OWNER_CELL / 2
    claim(box) { x, y -> isInside((x + half).toDouble(), (y + half).toDouble()) }
}
