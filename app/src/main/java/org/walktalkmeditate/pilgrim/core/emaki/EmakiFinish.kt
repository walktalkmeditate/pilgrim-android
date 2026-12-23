// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * A moon that breaks the rules repaints the finished page in other inks.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiStage+Finish.swift:6-83@6b112a5`.
 */
internal fun EmakiStage.finish(rule: EmakiRule) = when (rule) {
    EmakiRule.BLUE_MOON -> finishInBlue()
    EmakiRule.ECLIPSE -> finishInGold()
    EmakiRule.NO_WALKS -> Unit
}

/** How much of the paper still shows through. */
private fun EmakiStage.light(index: Int): Double {
    val pixels = canvas.pixels
    val paper = canvas.paper
    return pixels[index * 3] / paper.x * 0.36 + pixels[index * 3 + 1] / paper.y * 0.44 + pixels[index * 3 + 2] / paper.z * 0.2
}

private fun EmakiStage.isNearWalker(x: Double, y: Double): Boolean {
    val hat = pilgrim ?: return false
    val dx = x - hat.x
    val dy = y - hat.y
    return sqrt(dx * dx + dy * dy) < hat.reach * 1.2
}

/** The whole page in blues, after the all-blue prints called aizuri-e. Only the hat stays red. */
private fun EmakiStage.finishInBlue() {
    val pixels = canvas.pixels
    val paper = canvas.paper
    canvas.rows(0 until EmakiCanvas.HEIGHT) { row ->
        for (column in 0 until EmakiCanvas.WIDTH) {
            val k = (row * EmakiCanvas.WIDTH + column) * 3
            val isRed = pixels[k].toDouble() - pixels[k + 1] > 0.26 && pixels[k].toDouble() - pixels[k + 2] > 0.26
            if (isRed && isNearWalker(column.toDouble(), row.toDouble())) continue
            val density = -ln(clamp(light(k / 3), 0.03, 1.0))
            pixels[k] = (paper.x * exp(-density * 1.75)).toFloat()
            pixels[k + 1] = (paper.y * exp(-density * 1.02)).toFloat()
            pixels[k + 2] = (paper.z * exp(-density * 0.42)).toFloat()
        }
    }
}

private val night = EmakiPigment(0.052, 0.05, 0.058)
private val gold = EmakiPigment(0.9, 0.7, 0.36)

/** Gold ink on black paper, under a copper moon. */
private fun EmakiStage.finishInGold() {
    val pixels = canvas.pixels
    canvas.rows(0 until EmakiCanvas.HEIGHT) { row ->
        val y = row.toDouble()
        for (column in 0 until EmakiCanvas.WIDTH) {
            val x = column.toDouble()
            val k = (row * EmakiCanvas.WIDTH + column) * 3
            val redness = pixels[k].toDouble() - pixels[k + 1]
            if (smoothstep(0.26, 0.42, redness) > 0.5 && isNearWalker(x, y)) continue
            val light = light(k / 3)
            val density = clamp(1 - light).pow(0.85) * 1.18
            val gilt = clamp(density * (0.78 + 0.44 * EmakiNoise(x * 0.5, y * 0.5)))
            val color = reflectedMoon(x, y, gilt) ?: gilded(x, y, gilt, light)
            for (channel in 0 until 3) pixels[k + channel] = color[channel].toFloat()
        }
    }
}

/** The copper moon again, in still water. */
private fun EmakiStage.reflectedMoon(x: Double, y: Double, gilt: Double): EmakiPigment? {
    val level = reflectionY ?: return null
    if (gilt >= 0.5) return null
    val radius = moon.radius * EmakiCanvas.W
    val ripple = (EmakiNoise.fractal(x * 0.01, y * 0.22, 2) - 0.5) * 40
    val dx = x + ripple - moon.x * EmakiCanvas.W
    val dy = y - level
    val away = sqrt(dx * dx + dy * dy)
    if (away >= radius + 2) return null
    val amount = (1 - smoothstep(radius - 2, radius + 2, away)) * 0.55
    return night.blended(EmakiPigment(0.74, 0.31, 0.17), amount) + gold * (gilt * 0.5)
}

private fun EmakiStage.gilded(x: Double, y: Double, gilt: Double, light: Double): EmakiPigment {
    val radius = moon.radius * EmakiCanvas.W
    val dx = x - moon.x * EmakiCanvas.W
    val dy = y - moon.y * EmakiCanvas.H
    val away = sqrt(dx * dx + dy * dy)
    val inside = 1 - smoothstep(radius - 1.4, radius + 1.4, away)
    val glow = 0.1 * exp(-max(0.0, away - radius) / (radius * 0.9)) * (1 - inside)
    val leaf = 0.88 + 0.16 * EmakiNoise(x * 0.03, y * 0.06) + 0.06 * EmakiNoise(x * 0.7, y * 0.7)
    val page = (night + EmakiPigment(1.0, 0.42, 0.2) * glow).blended(gold * leaf, gilt)
    if (inside <= 0 || light <= 0.3 || gilt >= 0.55) return page
    val sea = smoothstep(0.46, 0.72, EmakiNoise.fractal(x * 0.017 + 3, y * 0.017 + 9))
    val shadow = smoothstep(-radius * 0.9, radius * 0.9, dx * 0.7 + dy * 0.7)
    val copper = EmakiPigment(0.8, 0.36, 0.2) - EmakiPigment(0.42, 0.22, 0.12) * shadow - EmakiPigment(0.1, 0.06, 0.03) * sea
    return page.blended(copper, inside)
}
