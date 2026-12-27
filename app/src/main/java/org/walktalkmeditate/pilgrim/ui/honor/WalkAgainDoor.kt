// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.honor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Signpost
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.flags.ReleaseFlags
import org.walktalkmeditate.pilgrim.honor.OwnWalkWays
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimColors

/**
 * The summary's door shows when the release flag is on, the host opens an
 * older walk and can open the overview afterwards (the journal, Goshuin, and
 * widget summaries; not a walk just finished, and not the Recordings list),
 * and a Way can be made of the walk (`WalkSummaryView.swift:9-12@a9bfbe9`).
 */
fun walkAgainDoorShows(honorEnabled: Boolean, hostOffersDoor: Boolean, makesWay: Boolean): Boolean =
    honorEnabled && hostOffersDoor && makesWay

/** The signpost in the corner of the summary's map (`WalkSummaryView+Map.swift:48-70@a9bfbe9`). */
@Composable
fun WalkAgainDoor(onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedIconButton(
        onClick = onClick,
        modifier = modifier.size(DOOR_SIZE),
        shape = CircleShape,
        colors = IconButtonDefaults.outlinedIconButtonColors(
            containerColor = pilgrimColors.parchmentSecondary,
            contentColor = pilgrimColors.stone,
        ),
        border = BorderStroke(1.dp, pilgrimColors.stone.copy(alpha = 0.3f)),
    ) {
        Icon(
            imageVector = Icons.Outlined.Signpost,
            contentDescription = stringResource(R.string.honor_walk_this_again),
            modifier = Modifier.size(20.dp),
        )
    }
}

/** iOS draws 44 points; Android asks for 48 to touch, and the circle fills it. */
private val DOOR_SIZE = 48.dp

/** The answer to one "walk this again" tap: whether the walk built a Way. */
data class WalkAgainResult(val sourceWalkId: Long, val built: Boolean)

/**
 * Builds the Way for "walk this again" before the summary closes: a Way
 * opens the overview; no Way (a route under 20 m, say) closes the summary
 * and opens nothing, with no alert, as iOS ships it (pilgrim-ios #110,
 * matched).
 */
@HiltViewModel
class WalkAgainViewModel @Inject constructor(
    private val releaseFlags: ReleaseFlags,
    private val ownWalkWays: OwnWalkWays,
) : ViewModel() {

    val honorEnabled: Boolean get() = releaseFlags.honor

    private val _results = MutableSharedFlow<WalkAgainResult>(extraBufferCapacity = 1)
    val results: SharedFlow<WalkAgainResult> = _results.asSharedFlow()

    private val building = AtomicBoolean(false)

    fun walkAgain(sourceWalkId: Long) {
        if (!honorEnabled || !building.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val built = ownWalkWays.build(sourceWalkId) is OwnWalkWays.Built.Ready
                _results.emit(WalkAgainResult(sourceWalkId, built))
            } finally {
                building.set(false)
            }
        }
    }
}
