// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf

/**
 * Whether the brush rests, because somebody is out walking.
 *
 * Only opening the app ends a walk that nobody records any more, and that
 * may be days away. Until then the wallpaper is still looked at, so a walk
 * counts only while its tracker is there or on its way.
 *
 * @param isTracked asked again every quarter of an hour of a walk.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun restsDuring(walks: Flow<Boolean>, isTracked: () -> Boolean): Flow<Boolean> = walks.distinctUntilChanged().flatMapLatest { isOn ->
    if (!isOn) return@flatMapLatest flowOf(false)
    flow {
        while (true) {
            emit(isTracked())
            delay(15.minutes)
        }
    }
}.distinctUntilChanged()
