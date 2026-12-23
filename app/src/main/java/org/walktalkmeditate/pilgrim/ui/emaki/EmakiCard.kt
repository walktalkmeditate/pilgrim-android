// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.emaki

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPainting
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPart
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWords
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimSpacing
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimColors
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

/**
 * The moon a walk belongs to, near the end of its summary.
 *
 * Ported from `Pilgrim/Scenes/Emaki/EmakiCard.swift:5-86@6b112a5`.
 *
 * @param walk the walk's uuid.
 * @param isNew just walked: it inks itself in, once.
 * @param onOpen gets the moon.
 */
@Composable
internal fun EmakiCard(
    walkId: Long,
    walk: String,
    isNew: Boolean,
    onOpen: (Int) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: EmakiViewModel = hiltViewModel(),
) {
    EmakiCardContent(viewModel.unrolling, remember(walkId) { viewModel.changes(walkId) }, walk, isNew, onOpen, modifier)
}

@Composable
internal fun EmakiCardContent(
    unrolling: EmakiUnrolling,
    changes: Flow<List<String>>,
    walk: String,
    isNew: Boolean,
    onOpen: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by unrolling.state.collectAsStateWithLifecycle()
    val changed by changes.collectAsStateWithLifecycle(initialValue = null)
    val place = remember(state.roll, walk) { state.roll?.place(walk) }
    var shown by remember { mutableStateOf<Pair<EmakiPainting, Bitmap?>?>(null) }
    var isHidden by remember { mutableStateOf(false) }
    var isInView by remember { mutableStateOf(false) }
    var hasInked by rememberSaveable { mutableStateOf(false) }
    val isStill = LocalReduceMotion.current
    val settled = if (isNew) 1f else 0.3f
    val bloom = remember { Animatable(if (hasInked) 1f else 0f) }
    val rest = remember { Animatable(if (hasInked) settled else 0f) }

    LaunchedEffect(state.renewals) { if (state.renewals > 0) shown = null }
    LaunchedEffect(changed, state.renewals) {
        if (changed == null) return@LaunchedEffect
        unrolling.open()
        val now = unrolling.state.value.roll?.place(walk)
        if (now == null) {
            isHidden = true
            return@LaunchedEffect
        }
        unrolling.paint(now.leaf.moon)
        val painting = unrolling.state.value.paintings[now.leaf.moon]
        if (painting != null) {
            // Together, or the whole painting would show for a moment before the walk does.
            shown = painting to EmakiPart.mask(now.owner, painting.owners)
        } else if (!unrolling.isStale) {
            // When it is stale this begins again.
            isHidden = true
        }
    }
    LaunchedEffect(isInView && shown != null) {
        if (!isInView || shown == null || hasInked) return@LaunchedEffect
        hasInked = true
        // The walk first, alone on the paper, and then the moon around it.
        coroutineScope {
            launch { bloom.animateTo(1f, tween(if (isStill) 800 else 2600, easing = EaseOut)) }
            launch {
                if (isNew && !isStill) delay(1600)
                rest.animateTo(settled, tween(if (isStill) 800 else 2200, easing = EaseInOut))
            }
        }
    }

    if (isHidden) return
    val caption = stringResource(
        when {
            shown == null -> R.string.emaki_card_wet
            isNew -> R.string.emaki_card_today
            else -> R.string.emaki_card_part
        },
    )
    val label = place?.let { state.description(it.leaf.moon) } ?: stringResource(R.string.emaki_card_label)
    val hint = stringResource(R.string.emaki_card_open)
    val open = { place?.let { onOpen(it.leaf.moon) } }
    val isReady = shown != null
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("emaki_card")
            .onGloballyPositioned { card ->
                isInView = card.size.height > 0 && card.boundsInWindow().height >= card.size.height / 2f
            }
            .clickable(enabled = isReady) { open() }
            .clearAndSetSemantics {
                contentDescription = label
                stateDescription = caption
                role = Role.Button
                if (isReady) onClick(hint) { open(); true }
            },
        colors = CardDefaults.cardColors(containerColor = pilgrimColors.parchmentSecondary),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = PilgrimSpacing.normal),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(PilgrimSpacing.small),
        ) {
            EmakiPage(
                painting = shown?.first,
                part = shown?.second,
                rest = rest::value,
                bloom = bloom::value,
                isStill = isStill,
                modifier = Modifier.padding(horizontal = PilgrimSpacing.big),
            )
            Text(
                text = place?.let { EmakiWords.name(it.leaf.moon) } ?: " ",
                style = pilgrimType.displayMedium,
                color = pilgrimColors.ink,
                textAlign = TextAlign.Center,
            )
            Text(text = caption, style = pilgrimType.caption, color = pilgrimColors.fog, textAlign = TextAlign.Center)
        }
    }
}
