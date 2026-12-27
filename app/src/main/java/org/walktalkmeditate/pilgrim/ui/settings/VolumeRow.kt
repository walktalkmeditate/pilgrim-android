// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimColors
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

/** A labeled 0–100% slider, as iOS's settings draw their volumes. */
@Composable
internal fun VolumeRow(
    label: String,
    volume: Float,
    onChange: (Float) -> Unit,
    testTag: String,
) {
    // Hold a local drag-state so onValueChange updates only Compose
    // state. The DataStore write fires once on `onValueChangeFinished`
    // — without this, every drag tick (dozens per gesture) would
    // dispatch a `viewModelScope.launch { dataStore.edit { } }`,
    // hammering the I/O bus and visually lagging the slider on
    // low-end devices under battery saver. Re-sync local with the
    // VM value when it changes externally (live re-emit on toggle
    // OFF/ON, rotation, etc.).
    var dragValue by remember(volume) { mutableStateOf(volume) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            Text(
                text = label,
                style = pilgrimType.body,
                color = pilgrimColors.ink,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(
                    R.string.settings_volume_percent_format,
                    (dragValue * 100f).toInt(),
                ),
                style = pilgrimType.caption,
                color = pilgrimColors.fog,
            )
        }
        // M3 Slider has no direct `tint(.stone)` equivalent; use
        // SliderDefaults.colors with stone for the thumb + active
        // track and parchmentTertiary for the inactive track to
        // approximate iOS's flat stone tint on parchment.
        Slider(
            value = dragValue,
            onValueChange = { dragValue = it },
            onValueChangeFinished = { onChange(dragValue) },
            valueRange = 0f..1f,
            steps = 19,
            colors = SliderDefaults.colors(
                thumbColor = pilgrimColors.stone,
                activeTrackColor = pilgrimColors.stone,
                inactiveTrackColor = pilgrimColors.parchmentTertiary,
            ),
            modifier = Modifier.fillMaxWidth().testTag(testTag),
        )
    }
}
