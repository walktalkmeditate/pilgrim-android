// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import java.time.Instant
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.core.threads.LunationCalendar

/**
 * Made-up walks for the Emaki tests. The places are in the open sea
 * (`UnitTests/Emaki/EmakiWalks.swift:5@6b112a5`).
 */
internal object EmakiWalks {
    /** Meters east and north of a place. */
    data class Step(val east: Double, val north: Double)

    fun moonOf(date: Instant): Int = LunationCalendar.lunationContaining(date).index

    /** A date this many days into a moon. */
    fun day(day: Double, moon: Int): Instant = LunationCalendar.lunation(moon).start.plusMillis((day * 86_400_000).toLong())

    /** Noon by the sun on that day is 12. */
    fun hour(hours: Double, day: Int, moon: Int, longitude: Double = 0.0): Instant {
        val midnight = floor(day(day.toDouble(), moon).toEpochMilli() / 86_400_000.0) * 86_400_000
        return Instant.ofEpochMilli((midnight + (hours - longitude / 15) * 3_600_000).toLong())
    }

    fun walk(start: Instant, latitude: Double? = 40.0, longitude: Double? = 0.0, change: EmakiWalk.() -> EmakiWalk = { this }) =
        EmakiWalk(
            id = UUID.randomUUID().toString(),
            start = start,
            end = start.plusSeconds(3600),
            km = 3.0,
            latitude = latitude,
            longitude = longitude,
        ).change()

    /** Walks at noon on days 1, 2, 3… of a moon. */
    fun moon(moon: Int, count: Int, change: EmakiWalk.(Int) -> EmakiWalk = { this }): List<EmakiWalk> =
        List(count) { index -> walk(hour(12.0, day = 1 + index, moon = moon)).change(index) }

    /** One fix every ten seconds. */
    fun fixes(meters: List<Step>, latitude: Double = 40.0, longitude: Double = 0.0): List<EmakiFix> =
        meters.mapIndexed { index, place ->
            EmakiFix(
                latitude = latitude + place.north / 111_320,
                longitude = longitude + place.east / 111_320 / cos(Math.toRadians(latitude)),
                altitude = 0.0,
                time = Instant.ofEpochSecond(1_800_000_000 + index * 10L),
            )
        }

    fun circle(radius: Double = 300.0, east: Double = 0.0, from: Double = 0.0): List<Step> = (0..120).map { step ->
        val angle = (step / 120.0 + from) * 2 * PI
        Step(east + cos(angle) * radius, sin(angle) * radius)
    }

    fun straight(length: Double = 1000.0, heading: Double = 0.0, back: Boolean = false): List<Step> {
        val out = (0..60).map { it / 60.0 * length }
        val all = if (back) out + out.reversed() else out
        return all.map { Step(it * cos(Math.toRadians(heading)), it * sin(Math.toRadians(heading))) }
    }

    val loop = checkNotNull(EmakiLine.of(fixes(circle())))
    val line = checkNotNull(EmakiLine.of(fixes(straight())))
}

/** The walk as it is once it has been archived. */
internal fun EmakiWalk.archived() =
    EmakiWalk(id = id, start = start, end = end, km = km, sitMinutes = sitMinutes, talkMinutes = talkMinutes, isReleased = true)
