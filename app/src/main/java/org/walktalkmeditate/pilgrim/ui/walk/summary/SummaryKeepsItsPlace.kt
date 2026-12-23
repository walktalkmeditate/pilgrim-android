// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.walk.summary

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.delay

/**
 * Lets a sheet remember through the page that opened it.
 *
 * A bottom sheet is its own window with its own saved state, and that is
 * dropped when another screen takes the page's place, so a walk's summary
 * would come back from the scroll of moons at its top and opening afresh.
 * On iOS the scroll is a sheet over the summary, which never leaves. Read
 * [pageRegistry] (`LocalSaveableStateRegistry.current`) outside the sheet.
 */
@Composable
internal fun RemembersThroughPage(
    pageRegistry: SaveableStateRegistry?,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalSaveableStateRegistry provides pageRegistry, content = content)
}

/**
 * Where a summary is in its opening (iOS `startRevealSequence`,
 * `WalkSummaryView.swift:431-452@6b112a5`). It plays once per visit: a
 * finished opening stays finished when the summary comes back into view or
 * the phone is turned, and one that was cut short starts again.
 *
 * @param walkId the loaded walk, or null while it loads.
 * @param showsAtOnce nothing to play: no route, or the phone asks for less motion.
 */
@Composable
internal fun rememberRevealPhase(walkId: Long?, showsAtOnce: Boolean): State<RevealPhase> {
    val phase = rememberSaveable(walkId, stateSaver = RevealPhaseSaver) { mutableStateOf(RevealPhase.Hidden) }
    LaunchedEffect(walkId) {
        if (walkId == null || phase.value == RevealPhase.Revealed) return@LaunchedEffect
        if (!showsAtOnce) {
            phase.value = RevealPhase.Zoomed
            delay(ZOOM_HOLD_MS)
        }
        phase.value = RevealPhase.Revealed
    }
    return phase
}
