// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.walk

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WbTwilight
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.celestial.LightReading
import org.walktalkmeditate.pilgrim.data.sounds.LocalSoundsEnabled
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimSpacing
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimColors
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

/**
 * The sentence about a walk's sky, shown once the walk has been shared
 * (iOS `WalkLightReadingCard.swift@6b112a5`): a symbol, the sentence and
 * a small caption, nothing else. A long press copies the sentence, and
 * the haptic is the only sign of it.
 */
@Composable
fun WalkLightReadingCard(
    reading: LightReading,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val soundsEnabled = LocalSoundsEnabled.current
    val copy = {
        clipboard.setText(AnnotatedString(reading.sentence))
        if (soundsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    val description = stringResource(R.string.light_reading_description, reading.sentence)
    val copyLabel = stringResource(R.string.light_reading_copy)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(reading.sentence) { detectTapGestures(onLongPress = { copy() }) }
            // A long press is out of a screen reader's reach, so TalkBack
            // is offered the copying as an action.
            .clearAndSetSemantics {
                contentDescription = description
                customActions = listOf(CustomAccessibilityAction(copyLabel) { copy(); true })
            },
        colors = CardDefaults.cardColors(containerColor = pilgrimColors.parchmentSecondary),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PilgrimSpacing.normal, vertical = PilgrimSpacing.big),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(PilgrimSpacing.normal),
        ) {
            Icon(
                imageVector = reading.symbol.icon(),
                contentDescription = null,
                tint = pilgrimColors.stone,
                modifier = Modifier.size(SYMBOL_SIZE),
            )
            Text(
                text = reading.sentence,
                style = pilgrimType.body,
                color = pilgrimColors.ink,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = PilgrimSpacing.normal),
            )
            Text(
                text = stringResource(R.string.light_reading_caption),
                style = pilgrimType.caption,
                color = pilgrimColors.fog.copy(alpha = 0.6f),
                fontStyle = FontStyle.Italic,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** The nearest Material symbol to each iOS one. */
private fun LightReading.Symbol.icon(): ImageVector = when (this) {
    LightReading.Symbol.Eclipse, LightReading.Symbol.Moon -> Icons.Filled.DarkMode
    LightReading.Symbol.MoonAndStars -> Icons.Filled.NightsStay
    LightReading.Symbol.NewMoon, LightReading.Symbol.CrossQuarter -> Icons.Outlined.Circle
    LightReading.Symbol.Equinox -> Icons.Filled.Contrast
    LightReading.Symbol.Meteors -> Icons.Filled.AutoAwesome
    LightReading.Symbol.Star -> Icons.Filled.Star
    LightReading.Symbol.Sunrise, LightReading.Symbol.Sunset -> Icons.Filled.WbTwilight
    LightReading.Symbol.Twilight -> Icons.Outlined.WbTwilight
    LightReading.Symbol.LowSun -> Icons.Outlined.WbSunny
    LightReading.Symbol.Sun -> Icons.Filled.LightMode
}

private val SYMBOL_SIZE = 28.dp
