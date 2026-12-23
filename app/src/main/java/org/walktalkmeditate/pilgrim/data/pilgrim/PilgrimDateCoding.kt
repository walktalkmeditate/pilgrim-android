// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.pilgrim

import java.time.Instant
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Encodes [Instant] as seconds-since-epoch `Double` to match iOS
 * `JSONEncoder.dateEncodingStrategy = .secondsSince1970`.
 *
 * Fractional precision: an iOS `Date` is `Double` seconds; we
 * preserve nanoseconds via the same Double representation. Round-trip
 * tolerance is bounded by IEEE-754 mantissa precision (~1ns at
 * post-2000 timestamps).
 */
object EpochSecondsInstantSerializer : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor(
        "EpochSecondsInstant", PrimitiveKind.DOUBLE,
    )

    override fun serialize(encoder: Encoder, value: Instant) {
        val seconds = value.epochSecond + value.nano / 1_000_000_000.0
        encoder.encodeDouble(seconds)
    }

    override fun deserialize(decoder: Decoder): Instant {
        val seconds = decoder.decodeDouble()
        // `floor` (not `toLong`, which truncates toward zero) keeps
        // the fractional part non-negative for pre-1970 timestamps —
        // `Instant.ofEpochSecond` requires `0 <= nanos < 1e9` and
        // throws `DateTimeException` otherwise.
        val whole = kotlin.math.floor(seconds).toLong()
        val nanos = ((seconds - whole) * 1_000_000_000).toLong()
            .coerceIn(0, 999_999_999)
        return Instant.ofEpochSecond(whole, wholeMillisecond(nanos) ?: nanos)
    }

    /**
     * Android's times are whole milliseconds, and most have no exact Double:
     * 0.123 s comes back as 0.122999906 s, a millisecond early once cut to
     * milliseconds. A value this close to one was one.
     */
    private fun wholeMillisecond(nanos: Long): Long? {
        val nearest = (nanos + NANOS_PER_MILLI / 2) / NANOS_PER_MILLI * NANOS_PER_MILLI
        return nearest.takeIf { it < NANOS_PER_SECOND && kotlin.math.abs(nanos - it) < DOUBLE_ERROR_NANOS }
    }

    private const val NANOS_PER_MILLI = 1_000_000L
    private const val NANOS_PER_SECOND = 1_000_000_000L

    /** Twice the step between neighboring Doubles at today's epoch seconds (238 ns). */
    private const val DOUBLE_ERROR_NANOS = 500L
}
