// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWords
import org.walktalkmeditate.pilgrim.core.ink.InkLand
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

/** The colors of words and bare paper, by the paper and not by the phone's own light or dark. */
internal object InkColors {
    fun paper(paper: InkPaper) = when (paper) {
        InkPaper.LIGHT -> Color(0.953f, 0.943f, 0.913f)
        InkPaper.DARK -> Color(0.18f, 0.25f, 0.31f)
        InkPaper.CONSTELLATION -> Color(0.12f, 0.16f, 0.3f)
    }

    fun ink(paper: InkPaper) = if (paper == InkPaper.LIGHT) Color(0.17f, 0.14f, 0.12f) else Color(0.96f, 0.94f, 0.88f)

    fun quiet(paper: InkPaper) = if (paper == InkPaper.LIGHT) Color(0.33f, 0.3f, 0.27f) else Color(0.83f, 0.84f, 0.84f)
}

/** A moon's name in its own sky. [unit] is one thousandth of the page's width. */
@Composable
internal fun InkTitle(moon: InkLand.Moon, count: Int, paper: InkPaper, unit: Dp, modifier: Modifier = Modifier) {
    // Over a night sky the words are light on every paper.
    val isNight = moon.hasSky && moon.sunElevation < -3
    val isRight = moon.hasSky && !moon.isMoonLeft
    val below = if (moon.hasSky) "${EmakiWords.month(moon.index)} · ${EmakiWords.count(count)}" else stringResource(R.string.ink_still_being_painted)
    val name = EmakiWords.name(moon.index)
    val left = if (!moon.hasSky) 72 else if (isRight) 280 else 278
    Column(
        modifier = modifier
            .offset(x = unit * left)
            .width(unit * (if (moon.hasSky) 440 else 620))
            .clearAndSetSemantics {
                heading()
                contentDescription = "$name, $below"
            },
        horizontalAlignment = if (isRight) Alignment.End else Alignment.Start,
    ) {
        val align = if (isRight) TextAlign.End else TextAlign.Start
        // One word on each line in large text, and no word broken.
        val words = if (LocalDensity.current.fontScale > LARGE) name.replace(' ', '\n') else name
        Text(
            words, style = pilgrimType.heading.copy(fontSize = 23.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold), textAlign = align,
            color = if (isNight) InkColors.ink(InkPaper.DARK) else InkColors.ink(paper),
        )
        Text(below, style = pilgrimType.caption, textAlign = align, color = if (isNight) InkColors.ink(InkPaper.DARK) else InkColors.quiet(paper))
    }
}

/** One walk: its water, which is in the painting, and the words under it. All of it can be touched. */
@Composable
internal fun InkWalkSign(
    place: InkLand.Place,
    trail: Double,
    y: Dp,
    unit: Dp,
    paper: InkPaper,
    units: UnitSystem,
    strength: (down: Float) -> Float,
    onOpen: (String) -> Unit,
) {
    val walk = place.walk
    val distance = EmakiWords.distance(walk.km, units)
    // Large words stand on two short lines.
    val isLarge = LocalDensity.current.fontScale > LARGE
    val text = if (isLarge) "${day("MMM d", walk.start)}\n$distance" else "${day("MMMM d", walk.start)} · $distance"
    val spoken = if (walk.isReleased) {
        stringResource(R.string.ink_released_walk, EmakiWords.day(walk.start), distance)
    } else {
        "${EmakiWords.day(walk.start)}, $distance"
    }
    val width = unit * (if (place.hasWater) 330 else 300)
    val middle = if (place.hasWater) place.x else if (place.x < 500) trail - 175 else trail + 175
    val water = if (place.hasWater) unit * 92 else 0.dp
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .offset(x = unit * middle.toFloat() - width / 2, y = y - water)
            // A walk without water has its words beside its dot, and not below.
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minHeight = 0))
                layout(placeable.width, placeable.height) { placeable.place(0, if (place.hasWater) 0 else -placeable.height / 2) }
            }
            .width(width)
            .testTag("ink_walk")
            .then(
                if (walk.isReleased) Modifier else Modifier.clickable(interaction, indication = null, role = Role.Button) { onOpen(walk.id) },
            )
            .clearAndSetSemantics {
                contentDescription = spoken
                if (!walk.isReleased) {
                    role = Role.Button
                    onClick { onOpen(walk.id); true }
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(water * 2))
        Text(
            text, style = pilgrimType.caption, textAlign = TextAlign.Center,
            // The water stays, and so does the touch.
            modifier = Modifier.graphicsLayer { alpha = strength(if (place.hasWater) (y + water).toPx() else y.toPx() - size.height / 2) },
            color = InkColors.quiet(paper).copy(alpha = if (walk.isReleased) 0.75f else 1f),
        )
    }
}

private const val LARGE = 1.3f

private fun day(pattern: String, date: Instant): String =
    DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH).withZone(ZoneId.systemDefault()).format(date)
