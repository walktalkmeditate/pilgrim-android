// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.ink

import java.time.Instant
import java.time.ZoneId
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk

/** A walk on this day in an earlier year (`InkRemembered` in `Pilgrim/Models/Ink/InkPath.swift`). */
internal data class InkRemembered(val walk: String, val years: Int, val intention: String?) {
    companion object {
        /** The latest year, and on that day the walk with words, or else the longest. */
        fun of(walks: List<EmakiWalk>, now: Instant, zone: ZoneId = ZoneId.systemDefault()): InkRemembered? {
            val today = now.atZone(zone).toLocalDate()
            // In most years there is no 29 February, and the walks of that day are remembered on the last one.
            val isLastOfFebruary = today.monthValue == 2 && today.dayOfMonth == 28 && !today.isLeapYear
            return walks.mapNotNull { walk ->
                val day = walk.start.atZone(zone).toLocalDate()
                val isThisDay = day.dayOfMonth == today.dayOfMonth || isLastOfFebruary && day.dayOfMonth == 29
                (walk to today.year - day.year).takeIf { !walk.isReleased && day.year < today.year && day.monthValue == today.monthValue && isThisDay }
            }.maxWithOrNull(compareBy({ (_, years) -> -years }, { (walk, _) -> walk.intention != null }, { (walk, _) -> walk.km }))
                ?.let { (walk, years) -> InkRemembered(walk.id, years, walk.intention) }
        }
    }
}
