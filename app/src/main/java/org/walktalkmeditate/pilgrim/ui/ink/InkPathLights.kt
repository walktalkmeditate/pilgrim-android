// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlin.math.sin
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.ink.InkFloatingLantern
import org.walktalkmeditate.pilgrim.core.ink.InkToday
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

private val GLOW = Color(1f, 0.76f, 0.4f)

/**
 * Two small lights on Path that are not in its painting, because they come and
 * go: somebody else at the far end of the trail, and a lantern on the water
 * for a walk on this day in another year. Without movement both only shine.
 *
 * Ported from `InkPathLights` in `Pilgrim/Scenes/Ink/InkPathStage.swift`.
 */
@Composable
internal fun InkPathLights(state: InkPath.State, beat: InkBeat, position: () -> Double, unit: Float) {
    val today = state.shown ?: return
    val change = tween<Float>(if (LocalReduceMotion.current) 0 else 1200)
    val out by animateFloatAsState(if (state.isSomeoneOut) 1f else 0f, change, label = "somebody out")
    val lantern = state.lantern?.takeIf { state.remembered != null }
    val afloat by animateFloatAsState(if (lantern != null) 1f else 0f, change, label = "lantern")
    // It fades with its picture still there.
    val last = remember { mutableStateOf(lantern) }.apply { if (lantern != null) value = lantern }
    val picture = remember(last.value) { last.value?.asImageBitmap() }
    val isDark = today.isDarkBelow
    Canvas(Modifier.fillMaxSize()) {
        val top = position()
        if (top > today.end) return@Canvas
        val strength = beat.strength
        val time = if (strength > 0) beat.time else 0.0
        val flicker = (1 + strength * (0.12 * sin(time * 2.3) + 0.07 * sin(time * 5.1 + 1))).toFloat()
        fun at(x: Double, y: Double) = Offset((x * unit).toFloat(), ((y - top) * unit).toFloat())
        if (out > 0) {
            val middle = at(today.farthest.x, today.farthest.y)
            drawLight(middle, 62 * unit * flicker, out * (if (isDark) 0.95f else 0.8f))
            drawCircle(Color(1f, 0.93f, 0.72f), 5.5f * unit, middle, out)
            if (!isDark) drawCircle(Color(0.86f, 0.42f, 0.16f), 5.5f * unit, middle, out, Stroke(1.6f * unit))
        }
        if (afloat > 0 && picture != null) {
            val water = today.floating
            drawLight(at(water.x, water.y - 20), 95 * unit * (2 - flicker), afloat * (if (isDark) 0.7f else 0.4f))
            val small = unit * 0.72f
            val place = at(water.x + strength * 3 * sin(time * 0.31), water.y + strength * 2.2 * sin(time * 0.9))
            rotate((strength * 1.7 * sin(time * 0.7)).toFloat(), place) {
                drawImage(
                    picture,
                    dstOffset = IntOffset(
                        (place.x - InkFloatingLantern.WATERLINE.x * small).roundToInt(), (place.y - InkFloatingLantern.WATERLINE.y * small).roundToInt(),
                    ),
                    dstSize = IntSize((InkFloatingLantern.WIDE * small).roundToInt(), (InkFloatingLantern.TALL * small).roundToInt()), alpha = afloat,
                    filterQuality = FilterQuality.Medium,
                )
            }
        }
    }
}

private fun DrawScope.drawLight(middle: Offset, reach: Float, alpha: Float) = drawCircle(
    Brush.radialGradient(0f to GLOW.copy(alpha = 0.9f), 0.35f to GLOW.copy(alpha = 0.4f), 1f to GLOW.copy(alpha = 0f), center = middle, radius = reach),
    reach, middle, alpha.coerceIn(0f, 1f),
)

/** What of the two lights can be read and touched. [unit] is one thousandth of the page's width. */
@Composable
internal fun InkPathLightWords(state: InkPath.State, unit: Dp, quiet: Color, onRemember: (String) -> Unit) {
    val today = state.shown ?: return
    fun Modifier.middleAt(x: Double, y: Double) = offset(unit * x.toFloat(), unit * y.toFloat()).layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(0, 0) { placeable.place(-placeable.width / 2, -placeable.height / 2) }
    }
    if (state.isSomeoneOut) {
        val someone = stringResource(R.string.ink_someone_out)
        Box(Modifier.middleAt(today.farthest.x, today.farthest.y).size(44.dp).testTag("ink_someone_out").semantics { contentDescription = someone })
    }
    val remembered = state.remembered?.takeIf { state.lantern != null } ?: return
    CappedText(1.35f) {
        Text(
            pluralStringResource(R.plurals.ink_years_ago, remembered.years, remembered.years), style = pilgrimType.caption.copy(fontSize = 11.sp), color = quiet,
            maxLines = 1, softWrap = false,
            modifier = Modifier.middleAt(InkToday.FLOATING_WORDS + 25, today.floating.y + 16)
                .clickable(
                    remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClickLabel = stringResource(R.string.ink_open_walk),
                ) { onRemember(remembered.walk) }
                .testTag("ink_remembered").semantics { remembered.intention?.let { stateDescription = it } }
                .padding(top = unit * 84, start = 14.dp, end = 14.dp + unit * 50, bottom = 8.dp),
        )
    }
}
