// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.walk

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import org.walktalkmeditate.pilgrim.domain.WalkState

/**
 * Drives [SheetState] transitions from observed [walkState] changes.
 *
 * Key on `walkState::class` so location-sample-driven Active → Active
 * recompositions don't re-fire the Minimized side-effect.
 */
@Composable
fun SheetStateController(
    walkState: WalkState,
    onUpdateState: (SheetState) -> Unit,
) {
    val onUpdate by rememberUpdatedState(onUpdateState)
    LaunchedEffect(walkState::class) {
        when (walkState) {
            is WalkState.Active -> onUpdate(SheetState.Minimized)
            is WalkState.Meditating -> onUpdate(SheetState.Expanded)
            WalkState.Idle, is WalkState.Finished -> Unit
        }
    }
}
