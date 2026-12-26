// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.sounds

import kotlinx.coroutines.flow.MutableStateFlow

/** In-memory [SittingMuteRepository]; a test sets the saved sittings directly. */
class FakeSittingMuteRepository(
    muted: Long? = null,
    paused: Long? = null,
) : SittingMuteRepository {
    override val mutedSoundscape = MutableStateFlow(muted)
    override val pausedGuide = MutableStateFlow(paused)

    override suspend fun toggle(sittingStartedAt: Long) {
        val next = if (mutedSoundscape.value == sittingStartedAt) null else sittingStartedAt
        mutedSoundscape.value = next
        pausedGuide.value = next
    }

    override suspend fun unmuteSoundscape() {
        mutedSoundscape.value = null
    }
}
