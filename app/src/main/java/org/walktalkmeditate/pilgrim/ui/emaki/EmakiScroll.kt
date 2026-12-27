// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.emaki

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWords
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimSpacing
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimColors
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

/**
 * Every moon side by side, newest first, scrolling back in time.
 *
 * Ported from `Pilgrim/Scenes/Emaki/EmakiScrollView.swift:19-123@6b112a5`.
 *
 * @param moon null opens at the present.
 */
@Composable
internal fun EmakiScroll(
    onOpenWalk: (Long) -> Unit,
    modifier: Modifier = Modifier,
    moon: Int? = null,
    viewModel: EmakiViewModel = hiltViewModel(),
) {
    val units by viewModel.units.collectAsStateWithLifecycle()
    // Null until it is known, so that the invitation does not flash up.
    val hasScrolledBack by viewModel.hasScrolledBack.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    EmakiScrollContent(
        unrolling = viewModel.unrolling,
        hasScrolledBack = hasScrolledBack,
        units = units,
        onScrolledBack = viewModel::scrolledBack,
        onOpenWalk = { uuid -> scope.launch { viewModel.walkId(uuid)?.let(onOpenWalk) } },
        modifier = modifier,
        moon = moon,
    )
}

@Composable
internal fun EmakiScrollContent(
    unrolling: EmakiUnrolling,
    hasScrolledBack: Boolean?,
    units: UnitSystem,
    onScrolledBack: () -> Unit,
    onOpenWalk: (String) -> Unit,
    modifier: Modifier = Modifier,
    moon: Int? = null,
) {
    val state by unrolling.state.collectAsStateWithLifecycle()
    var opened by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) { if (state.phase != EmakiUnrolling.Phase.OPEN) unrolling.open() }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(PilgrimSpacing.normal, Alignment.CenterVertically),
    ) {
        when (state.phase) {
            EmakiUnrolling.Phase.OPENING -> Line(stringResource(R.string.emaki_opening))
            EmakiUnrolling.Phase.EMPTY -> Line(stringResource(R.string.emaki_empty))
            EmakiUnrolling.Phase.FAILED -> Line(stringResource(R.string.emaki_failed))
            EmakiUnrolling.Phase.OPEN -> Moons(unrolling, state, moon, hasScrolledBack, onScrolledBack) { opened = it }
        }
    }
    opened?.let { EmakiPaintingDialog(unrolling, it, units, onOpenWalk, onClose = { opened = null }) }
}

@Composable
private fun ColumnScope.Moons(
    unrolling: EmakiUnrolling,
    state: EmakiUnrolling.State,
    moon: Int?,
    hasScrolledBack: Boolean?,
    onScrolledBack: () -> Unit,
    onOpen: (Int) -> Unit,
) {
    val leaves = state.leaves
    val pager = rememberPagerState(initialPage = leaves.indexOfFirst { it.moon == state.present(moon) }.coerceAtLeast(0)) { leaves.size }
    val front = leaves.getOrNull(pager.currentPage)?.moon ?: leaves.last().moon
    LaunchedEffect(front, state.renewals) { unrolling.show(front) }
    var before by remember { mutableStateOf(front) }
    LaunchedEffect(front) {
        if (front < before && hasScrolledBack == false) onScrolledBack()
        before = front
    }

    HorizontalPager(
        state = pager,
        key = { leaves[it].moon },
        contentPadding = PaddingValues(horizontal = 40.dp),
        pageSpacing = PilgrimSpacing.normal,
        flingBehavior = rememberOneMoonAtATime(pager),
        modifier = Modifier.weight(1f).testTag("emaki_scroll"),
    ) { page -> Moon(leaves[page], state, onOpen) }

    // Its room stays until the scroll is opened again, so that nothing jumps.
    var isNewHere by remember { mutableStateOf<Boolean?>(null) }
    if (isNewHere == null && hasScrolledBack != null) isNewHere = !hasScrolledBack
    if (isNewHere == true && leaves.size > 1) {
        val isLearned = hasScrolledBack == true
        val visible by animateFloatAsState(if (isLearned) 0f else 1f, tween(800), label = "invitation")
        Line(
            stringResource(R.string.emaki_invitation),
            Modifier.alpha(visible).semantics { if (isLearned) hideFromAccessibility() },
        )
    }
}

@Composable
private fun Moon(leaf: EmakiBook.Leaf, state: EmakiUnrolling.State, onOpen: (Int) -> Unit) {
    val painting = state.paintings[leaf.moon]
    val bloom by animateFloatAsState(if (painting == null) 0f else 1f, tween(600), label = "painting")
    val label = state.description(leaf.moon)
    val month = EmakiWords.month(leaf.moon)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onOpen(leaf.moon) }
            .testTag("emaki_moon")
            .clearAndSetSemantics {
                contentDescription = label
                stateDescription = month
                role = Role.Button
                onClick { onOpen(leaf.moon); true }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(PilgrimSpacing.small, Alignment.CenterVertically),
    ) {
        // The page gives way before its words do.
        Box(Modifier.weight(1f, fill = false), contentAlignment = Alignment.Center) {
            EmakiPage(painting, Modifier.shadow(4.dp, EmakiPageShape), bloom = { bloom })
        }
        EmakiCappedText {
            Text(EmakiWords.name(leaf.moon), style = pilgrimType.displayMedium, color = pilgrimColors.ink, textAlign = TextAlign.Center)
        }
        Text(
            "$month · ${EmakiWords.count(leaf.range.count())}",
            style = pilgrimType.caption,
            color = pilgrimColors.fog,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Line(text: String, modifier: Modifier = Modifier) = EmakiCappedText(largest = 1.8f) {
    Text(
        text,
        style = pilgrimType.body,
        color = pilgrimColors.fog,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(horizontal = PilgrimSpacing.big),
    )
}
