// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import android.graphics.Path

/**
 * Reads the small part of SVG path syntax the animals are drawn in.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiSVGPath.swift:5-49@6b112a5`.
 */
internal object EmakiSvgPath {
    private val token = Regex("""[A-Za-z]|-?\d*\.?\d+""")

    fun path(data: String): Path? {
        val tokens = token.findAll(data).map { it.value }.toList()
        var next = 0
        fun numbers(count: Int): List<Float>? {
            val values = tokens.drop(next).take(count).mapNotNull { it.toFloatOrNull() }
            next += count
            return values.takeIf { it.size == count }
        }
        val path = Path()
        var x = 0f
        var y = 0f
        while (next < tokens.size) {
            val command = tokens[next++]
            if (path.isEmpty && command != "M") return null
            when (command) {
                "M", "L" -> {
                    val (toX, toY) = numbers(2) ?: return null
                    if (command == "M") path.moveTo(toX, toY) else path.lineTo(toX, toY)
                    x = toX
                    y = toY
                }
                "l" -> {
                    val (byX, byY) = numbers(2) ?: return null
                    x += byX
                    y += byY
                    path.lineTo(x, y)
                }
                "C" -> {
                    val n = numbers(6) ?: return null
                    path.cubicTo(n[0], n[1], n[2], n[3], n[4], n[5])
                    x = n[4]
                    y = n[5]
                }
                "A" -> {
                    // Only full circles are drawn this way: they hang below their start point.
                    val n = numbers(7) ?: return null
                    path.addOval(x - n[0], y, x + n[0], y + n[1] * 2, Path.Direction.CW)
                    path.moveTo(x, y)
                }
                "Z" -> path.close()
                else -> return null
            }
        }
        return path
    }
}
