// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.celestial.bannerTextRes
import org.walktalkmeditate.pilgrim.core.celestial.kanji
import org.walktalkmeditate.pilgrim.core.celestial.turningMarkerForToday
import org.walktalkmeditate.pilgrim.core.emaki.EmakiAlmanac
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWords
import org.walktalkmeditate.pilgrim.core.ink.InkLand
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

/** The colors of words and bare paper, by the paper and not by the phone's own light or dark. */
internal object InkColors {
    fun paper(paper: InkPaper) = when (paper) {
        InkPaper.LIGHT -> Color(0.953f, 0.943f, 0.913f)
        InkPaper.DARK -> Color(0.18f, 0.25f, 0.31f)
        InkPaper.CONSTELLATION -> Color(0.12f, 0.16f, 0.3f)
    }

    /** A card on that paper, for the pages that are read. */
    fun card(paper: InkPaper) = when (paper) {
        InkPaper.LIGHT -> Color(0.918f, 0.903f, 0.862f)
        InkPaper.DARK -> Color(0.13f, 0.185f, 0.235f)
        InkPaper.CONSTELLATION -> Color(0.085f, 0.115f, 0.225f)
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
    val below = if (moon.hasSky) "${EmakiWords.month(moon.index)} · ${EmakiWords.count(count)}"
        // As a line under a title it has no full stop.
        else turningMarkerForToday()?.bannerTextRes()?.let { stringResource(it).removeSuffix(".") } ?: stringResource(R.string.ink_still_being_painted)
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

/**
 * The sign of a solstice or an equinox, one above the other as they are
 * written. It is spoken with the walk.
 */
@Composable
internal fun InkTurningSign(sun: InkLand.Sun, y: Dp, unit: Dp, paper: InkPaper, modifier: Modifier = Modifier) {
    val color = EmakiAlmanac.turningColor(sun.turning)?.let { (red, green, blue) -> Color((red / 255).toFloat(), (green / 255).toFloat(), (blue / 255).toFloat()) } ?: return
    val half = unit * ((sun.sign.top - sun.sign.bottom) / 2).toFloat()
    // It is part of the picture, and does not grow with the text.
    val size = with(LocalDensity.current) { (half * 0.9f).toSp() }
    Column(
        modifier.offset(x = unit * sun.sign.left.toFloat(), y = y).width(unit * (sun.sign.right - sun.sign.left).toFloat()).clearAndSetSemantics {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        for (letter in sun.turning.kanji().orEmpty()) {
            Text(
                "$letter", Modifier.height(half).wrapContentSize(unbounded = true), softWrap = false,
                style = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = size, lineHeight = size),
                color = if (paper == InkPaper.LIGHT) color else lerp(color, Color.White, 0.5f),
            )
        }
    }
}

/**
 * Under the house: when it all began. Touching the house opens the years.
 * [y] is where the house begins and [words] where the words do.
 */
@Composable
internal fun InkDoorSign(start: Instant, y: Dp, words: Dp, unit: Dp, paper: InkPaper, strength: (down: Float) -> Float, onOpen: () -> Unit) {
    val name = stringResource(R.string.ink_where_it_began)
    val day = remember(start) { day("MMMM d, yyyy", start) }
    Column(
        Modifier.offset(x = unit * 270, y = y).width(unit * 460).testTag("ink_doorstep")
            .clickable(
                remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClickLabel = stringResource(R.string.ink_open_years), onClick = onOpen,
            )
            .semantics(mergeDescendants = true) { contentDescription = "$name, $day" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(words - y))
        val fading = Modifier.graphicsLayer { alpha = strength(words.toPx()) }
        Text(
            name, fading.clearAndSetSemantics {}, style = pilgrimType.heading.copy(fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
            color = InkColors.ink(paper), maxLines = 1, autoSize = TextAutoSize.StepBased(10.sp, 20.sp, 0.5.sp),
        )
        Text(
            day, fading.clearAndSetSemantics {}, style = pilgrimType.caption, color = InkColors.quiet(paper), maxLines = 1,
            autoSize = TextAutoSize.StepBased(7.sp, pilgrimType.caption.fontSize, 0.25.sp),
        )
    }
}

/**
 * One walk: its water, which is in the painting, and the words under it: why
 * they set out, when and how far. All of it can be touched, and the water
 * answers with a ring.
 */
@Composable
internal fun InkWalkSign(
    place: InkLand.Place,
    middle: Double,
    y: Dp,
    unit: Dp,
    paper: InkPaper,
    units: UnitSystem,
    strength: (down: Float) -> Float,
    onNext: (() -> Unit)? = null,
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
    } + place.turning?.let { ", ${it.displayName}" }.orEmpty()
    val next = stringResource(R.string.ink_next_walk)
    val width = unit * (if (place.hasWater) 330 else 300)
    val water = if (place.hasWater) unit * 92 else 0.dp
    val interaction = remember { MutableInteractionSource() }
    val isStill = LocalReduceMotion.current
    val ring = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val ringColor = if (paper == InkPaper.LIGHT) Color(0.16f, 0.33f, 0.45f) else InkColors.ink(paper)
    val open = {
        if (!isStill) {
            scope.launch {
                ring.snapTo(0f)
                ring.animateTo(1f, tween(900, easing = LinearOutSlowInEasing))
            }
        }
        onOpen(walk.id)
    }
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
                if (walk.isReleased) Modifier else Modifier.clickable(interaction, indication = null, role = Role.Button, onClick = open),
            )
            .clearAndSetSemantics {
                contentDescription = spoken
                // Spoken in full, also where there was no room to write it.
                walk.intention?.let { stateDescription = it }
                if (onNext != null) customActions = listOf(CustomAccessibilityAction(next) { onNext(); true })
                if (!walk.isReleased) {
                    role = Role.Button
                    onClick { open(); true }
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(
            Modifier.fillMaxWidth().height(water * 2).drawBehind {
                // It goes out over the water, or from the words where there is none.
                if (ring.value >= 1f) return@drawBehind
                val across = 12.dp.toPx() + ring.value * size.width * 0.64f
                val down = 6.dp.toPx() + ring.value * size.width * 0.28f
                drawOval(
                    ringColor, topLeft = Offset((size.width - across) / 2, (size.height - down) / 2), size = Size(across, down),
                    alpha = 0.8f * (1 - ring.value), style = Stroke(1.5.dp.toPx()),
                )
            },
        )
        val fading = Modifier.graphicsLayer { alpha = strength(if (place.hasWater) (y + water).toPx() else y.toPx() - size.height / 2) }
        place.intention?.let { intention ->
            Text(
                intention, style = pilgrimType.body.copy(fontSize = 17.sp, lineHeight = 20.sp), textAlign = TextAlign.Center, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = fading, color = InkColors.ink(paper).copy(alpha = if (walk.isReleased) 0.75f else 1f),
            )
        }
        Text(
            text, style = pilgrimType.caption, textAlign = TextAlign.Center,
            // A little smaller where a long date does not fit, or its last word would stand alone.
            maxLines = if (isLarge) 2 else 1, autoSize = TextAutoSize.StepBased(7.sp, pilgrimType.caption.fontSize, 0.25.sp),
            // The water stays, and so does the touch.
            modifier = fading,
            color = InkColors.quiet(paper).copy(alpha = if (walk.isReleased) 0.75f else 1f),
        )
    }
}

private const val LARGE = 1.3f

private fun day(pattern: String, date: Instant): String =
    DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH).withZone(ZoneId.systemDefault()).format(date)
