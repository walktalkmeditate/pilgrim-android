// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.emaki

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimSpacing
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimColors
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

/** The scroll, opened from a walk (`Pilgrim/Scenes/Emaki/EmakiCard.swift:88-115@6b112a5`). */
@Composable
internal fun EmakiScreen(moon: Int, onOpenWalk: (Long) -> Unit, onDone: () -> Unit) {
    Column(Modifier.fillMaxSize().background(pilgrimColors.parchment)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = PilgrimSpacing.small)) {
            Text(
                stringResource(R.string.emaki_title),
                style = pilgrimType.heading,
                color = pilgrimColors.ink,
                modifier = Modifier.align(Alignment.Center),
            )
            TextButton(onClick = onDone, modifier = Modifier.align(Alignment.CenterEnd)) {
                Text(stringResource(R.string.emaki_done), style = pilgrimType.button, color = pilgrimColors.stone)
            }
        }
        EmakiScroll(onOpenWalk = onOpenWalk, moon = moon, modifier = Modifier.padding(vertical = PilgrimSpacing.normal))
    }
}
