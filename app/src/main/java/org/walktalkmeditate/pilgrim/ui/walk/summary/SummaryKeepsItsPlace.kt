// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.walk.summary

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimColors

/**
 * The sheet a walk's summary stands in (iOS's own `.sheet`).
 *
 * A bottom sheet is its own window, and what it remembers is dropped when
 * another screen takes the page's place: the summary would come back from the
 * scroll of moons at its top and opening afresh. On iOS the scroll is a sheet
 * over the summary, which never leaves. So the page remembers for it, through
 * a holder that also keeps it when the phone is turned, which takes the sheet
 * down before the page saves.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SummarySheet(
    onDismiss: () -> Unit,
    sheetState: SheetState,
    content: @Composable () -> Unit,
) {
    val memory = rememberSaveableStateHolder()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = null,
        containerColor = pilgrimColors.parchmentSecondary,
        contentWindowInsets = { WindowInsets(0) },
    ) {
        memory.SaveableStateProvider(SHEET, content)
    }
}

private const val SHEET = "sheet"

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
