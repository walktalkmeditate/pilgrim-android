// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.sounds

import kotlinx.coroutines.flow.MutableStateFlow

/** In-memory [SittingMuteRepository]; a test sets the saved sitting directly. */
class FakeSittingMuteRepository(muted: Long? = null) : SittingMuteRepository {
    override val mutedSitting = MutableStateFlow(muted)

    override suspend fun toggle(sittingStartedAt: Long) {
        mutedSitting.value = if (mutedSitting.value == sittingStartedAt) null else sittingStartedAt
    }

    override suspend fun unmute() {
        mutedSitting.value = null
    }
}
