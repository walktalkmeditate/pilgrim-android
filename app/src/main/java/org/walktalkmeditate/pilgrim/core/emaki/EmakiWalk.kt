// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import java.time.Duration
import java.time.Instant
import org.walktalkmeditate.pilgrim.data.practice.ZodiacSystem
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition
import org.walktalkmeditate.pilgrim.ui.theme.seasonal.Hemisphere

/**
 * One walk as the Emaki needs it. Its place on the map stays here: a painting
 * gets only what [EmakiBook] puts into an [EmakiMonth].
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiWalk.swift:5-34@6b112a5`.
 *
 * @property isReleased archived: only its date, distance and sitting are left.
 * iOS keeps the talking too.
 * @property latitude where it began.
 * @property intention the walker's own words from before setting out. No painting ever gets them.
 * @property photos photo URIs, in the order they were taken.
 * @property line null when the walk was too short to draw.
 */
internal data class EmakiWalk(
    val id: String,
    val start: Instant,
    val end: Instant,
    val km: Double = 0.0,
    val climb: Double = 0.0,
    val sitMinutes: Double = 0.0,
    val talkMinutes: Double = 0.0,
    val isReleased: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val condition: WeatherCondition? = null,
    val temperature: Double? = null,
    val humidity: Double? = null,
    val windSpeed: Double? = null,
    val mark: EmakiMark? = null,
    val seekArrivals: Int = 0,
    val waypoints: Int = 0,
    val isHonor: Boolean = false,
    val honorArrival: Boolean = false,
    val intention: String? = null,
    val photos: List<String> = emptyList(),
    val line: EmakiLine? = null,
) {
    val middle: Instant get() = start.plus(Duration.between(start, end).dividedBy(2))

    val isLoop: Boolean get() = line != null && EmakiMonth.Walk.isLoop(line.route)
}

/**
 * What the walker has chosen in settings.
 *
 * @property zodiac null while Celestial awareness is off.
 * @property hemisphere for walks without a location.
 */
internal data class EmakiWishes(val zodiac: ZodiacSystem? = null, val hemisphere: Hemisphere = Hemisphere.Northern)
