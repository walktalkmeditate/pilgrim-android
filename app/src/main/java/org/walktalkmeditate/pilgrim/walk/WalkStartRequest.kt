// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.walk

import org.walktalkmeditate.pilgrim.domain.WalkMode
import org.walktalkmeditate.pilgrim.walk.seek.SeekStart

/**
 * Everything a walk start carries to the `:tracker` controller.
 *
 * [walkUuid] is the uuid the Honor Begin use case minted for the new walk,
 * so the staged Way, the link file, and the marker all key by the same
 * string as the walk row; a seek walk's Begin mints one too when it hands
 * [seek] to `:tracker`. Callers leave it null on every other start, and
 * [UiWalkController] mints one as it sends the start. It is the replay
 * guard for a redelivered start: a uuid already in Room is never inserted
 * twice.
 *
 * [seek] is the pre-departure seek session `:tracker` restarts with the
 * release flag on (plan U25); null on every other start.
 */
data class WalkStartRequest(
    val intention: String? = null,
    val mode: WalkMode = WalkMode.Wander,
    val walkUuid: String? = null,
    val honor: HonorStart? = null,
    val seek: SeekStart? = null,
)

/** The Way an honor walk follows, and the preferences frozen for it at Start. */
data class HonorStart(
    val wayId: String,
    val settings: HonorSettings,
)

/**
 * The three Honor preferences, read once at Start and frozen for the walk
 * (parity spec D §11; iOS reads them in `startHonorEngineIfNeeded`,
 * `ActiveWalkViewModel+Honor.swift:53-59@7c200bf`).
 */
data class HonorSettings(
    val voicesEnabled: Boolean,
    val softTapEnabled: Boolean,
) {
    companion object {
        /**
         * The master Sounds switch silences a Way's voices too. The soft tap
         * has no switch on iOS (pilgrim-ios #109), so it stays off.
         */
        fun atStart(
            honorVoicesEnabled: Boolean,
            soundsEnabled: Boolean,
            honorSoftTapEnabled: Boolean = false,
        ) = HonorSettings(
            voicesEnabled = honorVoicesEnabled && soundsEnabled,
            softTapEnabled = honorSoftTapEnabled,
        )
    }
}
