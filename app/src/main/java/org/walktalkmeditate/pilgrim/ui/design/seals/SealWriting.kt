// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.design.seals

import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.walktalkmeditate.pilgrim.ui.settings.about.AboutSeasonHelpers

/**
 * The words around a seal's edge, "PILGRIM · WINTER 2026" over
 * "MORNING WALK". English on every phone, as on iOS
 * (`SealRenderer.swift:299-322@6089500`, `SealTimeHelpers`).
 */
data class SealWriting(val top: String, val bottom: String) {

    companion object {
        fun of(startMillis: Long, latitude: Double, zone: ZoneId = ZoneId.systemDefault()): SealWriting {
            val instant = Instant.ofEpochMilli(startMillis)
            val local = instant.atZone(zone)
            val season = AboutSeasonHelpers.season(instant, latitude, zone).name.uppercase(Locale.ROOT)
            return SealWriting(
                top = "PILGRIM · $season ${local.year}",
                bottom = "${timeOfDay(local.hour)} WALK",
            )
        }

        private fun timeOfDay(hour: Int): String = when (hour) {
            in 5..7 -> "EARLY MORNING"
            in 8..10 -> "MORNING"
            in 11..13 -> "MIDDAY"
            in 14..16 -> "AFTERNOON"
            in 17..19 -> "EVENING"
            else -> "NIGHT"
        }
    }
}
