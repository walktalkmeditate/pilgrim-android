// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.design.seals

import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.truncate

/**
 * The seal's fingerprint: SHA-256, as 64 hex digits, over the walk's
 * whole route, its distance, its three durations, and its start.
 * Byte-exact port of iOS `SealHashComputer.computeHash`
 * (`SealHashComputer.swift:8-37@6089500`), so the same walk makes the same
 * seal on either platform. Distances are meters, durations seconds.
 */
internal fun sealHash(
    route: List<SealRoutePoint>,
    distanceMeters: Double,
    activeSeconds: Double,
    meditateSeconds: Double,
    talkSeconds: Double,
    startMillis: Long,
): String {
    val text = StringBuilder(route.size * 20 + 80)
    route.forEach { point ->
        text.append(sealDecimal(point.latitude, 5)).append(',')
            .append(sealDecimal(point.longitude, 5)).append('|')
    }
    listOf(distanceMeters, activeSeconds, meditateSeconds, talkSeconds).forEach {
        text.append(sealNumber(it)).append('|')
    }
    text.append(Instant.ofEpochMilli(startMillis).truncatedTo(ChronoUnit.SECONDS))
    val digest = MessageDigest.getInstance("SHA-256").digest(text.toString().toByteArray(Charsets.UTF_8))
    return buildString(64) {
        digest.forEach { byte ->
            val u = byte.toInt() and 0xFF
            append(HEX[u shr 4]).append(HEX[u and 15])
        }
    }
}

/** The 32 bytes behind a [sealHash]. */
internal fun sealHashBytes(hash: String): ByteArray =
    ByteArray(hash.length / 2) { hash.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

/** Read a byte as an unsigned int in [0, 255]. */
internal fun ByteArray.u(index: Int): Int = this[index].toInt() and 0xFF

/**
 * [value] to [places] decimals as C's `printf` writes it, in any locale:
 * the binary value itself is rounded, half to even, where Java's
 * formatter rounds the shortest decimal and half up. A book of seals
 * writes hundreds of thousands of these, so the exact arithmetic runs
 * only when plain arithmetic is too close to a half to tell.
 */
internal fun sealDecimal(value: Double, places: Int): String {
    val unit = POWERS_OF_TEN[places]
    val scaled = abs(value) * unit
    val whole = floor(scaled)
    val rest = scaled - whole
    if (!(scaled < 1e10) || abs(rest - 0.5) < 1e-4) {
        val text = BigDecimal(value).setScale(places, RoundingMode.HALF_EVEN).toPlainString()
        return if (value < 0 && !text.startsWith('-')) "-$text" else text
    }
    val rounded = whole.toLong() + if (rest > 0.5) 1 else 0
    return buildString {
        if (value < 0) append('-')
        append(rounded / unit).append('.')
        append((rounded % unit).toString().padStart(places, '0'))
    }
}

/** A whole number without its point, any other as Swift's `String(Double)`. */
internal fun sealNumber(value: Double): String =
    if (value == truncate(value)) {
        value.toLong().toString()
    } else {
        BigDecimal(value.toString()).stripTrailingZeros().toPlainString()
    }

private const val HEX = "0123456789abcdef"
private val POWERS_OF_TEN = longArrayOf(1, 10, 100, 1_000, 10_000, 100_000)

/**
 * iOS `SeededRNG` (SplitMix64) seeded from the hash's first four bytes,
 * drawn from as Swift's `CGFloat.random(in: low...high, using:)` draws,
 * so a seal's rain falls in the same places on both platforms.
 */
internal class SealRandom(bytes: ByteArray) {

    private var state: ULong =
        (0..3).fold(0UL) { seed, i -> seed or (bytes.u(i).toULong() shl (8 * i)) }

    private fun next(): ULong {
        state += 0x9E3779B97F4A7C15UL
        var z = state
        z = (z xor (z shr 30)) * 0xBF58476D1CE4E5B9UL
        z = (z xor (z shr 27)) * 0x94D049BB133111EBUL
        return z xor (z shr 31)
    }

    fun next(low: Double, high: Double): Double = (high - low) * (step().toDouble() / STEPS.toDouble()) + low

    /** Swift's `next(upperBound: 2^53 + 1)`: the high word of a 128-bit product, redrawn when biased. */
    private fun step(): ULong {
        while (true) {
            val r = next()
            val shifted = r shl 53
            val low = shifted + r
            val carry = if (low < shifted) 1UL else 0UL
            if (low >= BIAS) return (r shr 11) + carry
        }
    }

    private companion object {
        val STEPS: ULong = 1UL shl 53
        val BIAS: ULong = (0UL - (STEPS + 1UL)) % (STEPS + 1UL)
    }
}
