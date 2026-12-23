// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.design.seals

import kotlin.math.cos
import kotlin.math.sin

/**
 * A seal's rings, lines, arcs and dots, worked out from its hash and from
 * how much of the walk was spent sitting and talking. Port of iOS
 * `SealGeometry.swift:40-133@6089500`, in iOS's own units: a seal [SIZE]
 * across, centered on [CENTER]. The renderer scales it.
 */
internal data class SealGeometry(
    val rotationDeg: Float,
    val rings: List<Ring>,
    val radialLines: List<Radial>,
    val arcs: List<ArcSegment>,
    val dots: List<Dot>,
) {
    companion object {
        const val SIZE = 512f
        const val CENTER = SIZE / 2f
        const val OUTER_RADIUS = SIZE * 0.44f
    }
}

internal data class Ring(
    val radius: Float,
    val strokeWidth: Float,
    val opacity: Float,
    /** Dash and gap, or null for the solid outer ring. */
    val dash: List<Float>?,
)

internal data class Radial(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val strokeWidth: Float,
    val opacity: Float,
)

internal data class ArcSegment(val startDeg: Float, val sweepDeg: Float, val radius: Float)

internal data class Dot(val x: Float, val y: Float, val radius: Float)

internal fun sealGeometry(spec: SealSpec): SealGeometry =
    sealGeometry(spec.hash, spec.meditateRatio, spec.talkRatio)

internal fun sealGeometry(hash: String, meditateRatio: Double, talkRatio: Double): SealGeometry {
    val b = sealHashBytes(hash)
    return SealGeometry(
        rotationDeg = (b.part(0) * 360.0).toFloat(),
        rings = rings(b, meditateRatio),
        radialLines = radialLines(b, talkRatio),
        arcs = arcs(b),
        dots = dots(b),
    )
}

private const val CENTER = 256.0
private const val OUTER = 512 * 0.44
private const val MIN_RING_RADIUS = 512 * 0.15
private const val MAX_RINGS = 8
private const val MAX_LINES = 12

/** The byte as a share of 255. */
private fun ByteArray.part(index: Int): Double = u(index) / 255.0

/** Sitting for more than a fifth of the walk adds ripples. */
private fun rings(b: ByteArray, meditateRatio: Double): List<Ring> {
    val ripples = if (meditateRatio > 0.2) (meditateRatio * 6).toInt() else 0
    val count = (3 + b.u(1) % 3 + ripples).coerceAtMost(MAX_RINGS)
    return (0 until count).map { i ->
        val dashByte = b.u(6 + i % 6)
        Ring(
            radius = (OUTER - i * (512 * (0.04 + b.part(2 + i % 6) * 0.08 * 0.02))).toFloat(),
            strokeWidth = if (i == 0) 2f else (0.8 + b.u(i) % 3 * 0.3).toFloat(),
            opacity = (0.9 - i * 0.05).toFloat(),
            dash = if (i == 0) null else listOf(2f + dashByte % 8, 1f + (dashByte shr 4) % 6),
        )
    }.takeWhile { it.radius >= MIN_RING_RADIUS }
}

/** Talking for more than a tenth of the walk adds lines. Their angles are uneven on purpose: it is what keeps a seal from looking ruled. */
private fun radialLines(b: ByteArray, talkRatio: Double): List<Radial> {
    val spoken = if (talkRatio > 0.1) (talkRatio * 8).toInt() else 0
    val count = (4 + b.u(8) % 5 + spoken).coerceAtMost(MAX_LINES)
    return (0 until count).map { i ->
        val angle = Math.toRadians(b.part(8 + i % 8) * 360.0 + i * (360.0 / count))
        val inner = OUTER * (0.25 + b.part(16 + i % 4) * 0.15)
        val outer = OUTER * (0.85 + b.part(20 + i % 4) * 0.15)
        Radial(
            x1 = (CENTER + cos(angle) * inner).toFloat(),
            y1 = (CENTER + sin(angle) * inner).toFloat(),
            x2 = (CENTER + cos(angle) * outer).toFloat(),
            y2 = (CENTER + sin(angle) * outer).toFloat(),
            strokeWidth = (0.5 + b.u(i) % 3 * 0.3).toFloat(),
            opacity = (0.5 + b.part(i + 12) * 0.3).toFloat(),
        )
    }
}

private fun arcs(b: ByteArray): List<ArcSegment> = (0 until 2 + b.u(24) % 3).map { i ->
    ArcSegment(
        startDeg = (b.part(24 + i) * 360.0).toFloat(),
        sweepDeg = (20.0 + b.part(26 + i % 2) * 60.0).toFloat(),
        radius = (OUTER * (0.55 + b.part(28 + i % 2) * 0.25)).toFloat(),
    )
}

private fun dots(b: ByteArray): List<Dot> = (0 until 3 + b.u(28) % 5).map { i ->
    val angle = Math.toRadians(b.part(28 + i % 4) * 360.0 + i * 47.0)
    val distance = OUTER * (0.3 + b.part(29 + i % 3) * 0.5)
    Dot(
        x = (CENTER + cos(angle) * distance).toFloat(),
        y = (CENTER + sin(angle) * distance).toFloat(),
        radius = 1f + b.u(i) % 2,
    )
}
