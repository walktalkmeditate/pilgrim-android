// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.meditation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.ink.InkBreath
import org.walktalkmeditate.pilgrim.ui.ink.InkColors
import org.walktalkmeditate.pilgrim.ui.ink.InkSittingBackground
import org.walktalkmeditate.pilgrim.ui.ink.InkSittingPage
import org.walktalkmeditate.pilgrim.ui.ink.InkSittingPlace
import org.walktalkmeditate.pilgrim.ui.ink.behindBars
import org.walktalkmeditate.pilgrim.ui.ink.inkPaper
import org.walktalkmeditate.pilgrim.ui.ink.inkSittingInk
import org.walktalkmeditate.pilgrim.ui.ink.inkWaterName
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimSpacing

/**
 * The water they sit by with Ink on.
 *
 * @property here where the walker is, latitude and longitude, to choose the water by.
 */
internal class MeditationWater(val place: InkSittingPlace, val breath: InkBreath, val here: Pair<Double, Double>?)

/**
 * The meditation screen with Ink on: the painting behind everything, the words
 * below the water, and the water itself only touched and read here.
 *
 * Ported from `breathingPlace` and the `place` branches of `MeditationView.swift`.
 */
@Composable
internal fun MeditationByTheWater(
    water: MeditationWater,
    words: SittingWords,
    voicePlaying: Boolean,
    isClosing: Boolean,
    closingPhrase: String,
    labelsAlpha: Float,
    summaryAlpha: Float,
    fadeOverlayAlpha: Float,
    enabled: Boolean,
    onDone: () -> Unit,
    onLongPress: (() -> Unit)?,
) {
    val state by water.place.state.collectAsStateWithLifecycle()
    val paper = inkPaper()
    val ink = inkSittingInk(state, paper)
    val quiet = InkColors.quiet(ink.below)
    // Fog is quiet on paper, and could not be read on a painting.
    val faint = { amount: Float -> quiet.copy(alpha = (amount + 0.45f).coerceAtMost(1f)) }
    val bars = WindowInsets.systemBars.asPaddingValues()
    val clock = bars.calculateTopPadding()
    val optionsActionLabel = stringResource(R.string.meditation_options_action)
    val waterDescription = stringResource(R.string.ink_water)
    val waterName = inkWaterName(state.walkedAt)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        InkSittingBackground(
            water.place, state, water.here, water.breath, words.elapsedSeconds, voicePlaying, isClosing, ink, waterName, clock,
            Modifier.behindBars(bars).fillMaxSize(),
        )
        val wordsTop = with(LocalDensity.current) {
            val high = constraints.maxHeight + clock.roundToPx() + bars.calculateBottomPadding().roundToPx()
            (InkSittingPage(constraints.maxWidth, high).words.toDp() - clock).coerceAtLeast(0.dp)
        }
        Column(Modifier.fillMaxSize().padding(horizontal = PilgrimSpacing.big), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    // Gives way to the words where they are large and the screen is small.
                    Modifier.weight(1f, fill = false).height(wordsTop).fillMaxWidth()
                        .pointerInput(Unit) { detectTapGestures(onLongPress = { currentOnLongPress?.invoke() }) }
                        .semantics {
                            contentDescription = waterDescription
                            waterName?.let { stateDescription = it }
                            onLongPress?.let { open -> customActions = listOf(CustomAccessibilityAction(optionsActionLabel) { open(); true }) }
                        },
                )
                if (summaryAlpha > 0f) {
                    ClosingSummary(words.elapsedSeconds, closingPhrase, faint(1f), faint(1f), Modifier.graphicsLayer { alpha = summaryAlpha })
                } else {
                    SittingLabels(words, faint, Modifier.graphicsLayer { alpha = labelsAlpha }, gap = 2.dp, lastGap = 4.dp)
                }
            }
            if (!isClosing) DoneButton(enabled, onDone, quiet, BorderStroke(1.dp, faint(0.3f)), Modifier.padding(top = 4.dp, bottom = 18.dp))
        }
        if (fadeOverlayAlpha > 0f) Box(Modifier.behindBars(bars).fillMaxSize().background(InkColors.paper(paper).copy(alpha = fadeOverlayAlpha)))
    }
}
