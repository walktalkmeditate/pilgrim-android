// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.data.appearance.AppearanceMode

/**
 * Settings → Atmosphere card. Surfaces the 3-option appearance picker,
 * the master Sounds toggle, and (when sounds are enabled) a nav row
 * leading into the Bells & Soundscapes sub-screen. Visually mirrors
 * iOS's flat parchment card (no border) via the shared [settingsCard]
 * modifier.
 *
 * Stage 10-B added the conditional nav row. The row is only visible
 * when [soundsEnabled] is true — when the master toggle is off there
 * is nothing to configure inside, so iOS hides the affordance to
 * avoid leading the user into a dead-end sub-screen.
 */
@Composable
fun AtmosphereCard(
    currentMode: AppearanceMode,
    soundsEnabled: Boolean,
    onSetSoundsEnabled: (Boolean) -> Unit,
    onAction: (SettingsAction) -> Unit,
    modifier: Modifier = Modifier,
    inkEnabled: Boolean = false,
    onSetInkEnabled: (Boolean) -> Unit = {},
    /** Hears where the switch of Ink is, in the window. */
    onPlaceInkSwitch: (Offset) -> Unit = {},
    /** With Ink on, the themes are chosen by their pictures. */
    themes: (@Composable () -> Unit)? = null,
    /** With Ink on, Path can come onto the home screen. */
    onOpenHome: (() -> Unit)? = null,
) {
    // `settingsCard()` bakes in both the 16dp horizontal screen indent
    // AND the 16dp card-internal padding (32dp total content-from-edge).
    // Matches iOS, where the parent VStack supplies the screen indent
    // once and each card's `.settingsCard()` adds its internal — but
    // doing it via the modifier means callers can't forget the outer.
    Column(
        modifier = modifier
            .fillMaxWidth()
            .settingsCard(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CardHeader(
            title = stringResource(R.string.settings_atmosphere_title),
            subtitle = stringResource(R.string.settings_atmosphere_subtitle),
        )
        SettingToggle(
            label = stringResource(R.string.settings_ink_label),
            description = stringResource(R.string.settings_ink_description),
            checked = inkEnabled,
            onCheckedChange = onSetInkEnabled,
            modifier = Modifier.onGloballyPositioned { row -> row.boundsInWindow().let { onPlaceInkSwitch(Offset(it.right - it.height * 0.45f, it.center.y)) } },
        )
        if (onOpenHome != null) {
            SettingNavRow(label = stringResource(R.string.ink_home_title), onClick = onOpenHome, modifier = Modifier.fillMaxWidth().testTag("ink_home_row"))
        }
        SettingsDivider()
        // Resolve string resources once, then remember the resulting
        // List<Pair<String, AppearanceMode>> so SingleChoiceSegmentedButtonRow
        // doesn't see a freshly-allocated List on every PilgrimTheme
        // recompose (which would force re-measure of the segmented row).
        // iOS v1.6.0 added Constellation as a 4th appearance mode. Four
        // labels won't fit single-line in the 220dp-capped segmented
        // row, so this card surfaces a nav row to the AppearanceScreen
        // detail view (matching iOS's converted NavigationLink pattern).
        // The currently-selected mode shows as trailing detail caption.
        val modeLabel = when (currentMode) {
            AppearanceMode.System -> stringResource(R.string.settings_appearance_auto)
            AppearanceMode.Light -> stringResource(R.string.settings_appearance_light)
            AppearanceMode.Dark -> stringResource(R.string.settings_appearance_dark)
            AppearanceMode.Constellation ->
                stringResource(R.string.settings_appearance_constellation)
        }
        if (themes != null) {
            themes()
        } else {
            SettingNavRow(
                label = stringResource(R.string.settings_appearance_label),
                detail = modeLabel,
                onClick = { onAction(SettingsAction.OpenAppearance) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        SettingsDivider()
        SettingToggle(
            label = stringResource(R.string.settings_sounds_label),
            description = stringResource(R.string.settings_sounds_description),
            checked = soundsEnabled,
            onCheckedChange = onSetSoundsEnabled,
        )
        // Stage 10-B: when sounds are enabled, surface the nav row to
        // the SoundSettingsScreen sub-surface. AnimatedVisibility
        // matches iOS's easeInOut(0.2) reveal — same animation spec as
        // the SoundSettingsScreen's section gating, so toggling the
        // master from inside Atmosphere feels consistent with toggling
        // it from inside the sub-screen.
        AnimatedVisibility(
            visible = soundsEnabled,
            enter = fadeIn(animationSpec = tween(200)) +
                expandVertically(animationSpec = tween(200)),
            exit = fadeOut(animationSpec = tween(200)) +
                shrinkVertically(animationSpec = tween(200)),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsDivider()
                SettingNavRow(
                    label = stringResource(R.string.settings_atmosphere_bells_soundscapes_row),
                    detail = stringResource(R.string.settings_atmosphere_bells_soundscapes_subtitle),
                    onClick = { onAction(SettingsAction.OpenBellsAndSoundscapes) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
