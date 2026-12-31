// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWords
import org.walktalkmeditate.pilgrim.core.ink.InkAsking
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

/**
 * Dusk on the land, and a word that lights the walks it was said on. Nothing
 * that was read or asked is kept when it is day again.
 *
 * @param before the word that was asked when somebody left for another screen at dusk.
 * Ported from `Pilgrim/Scenes/Ink/InkAsker.swift`.
 */
@Stable
internal class InkAsker(private val scope: CoroutineScope, private val stroller: InkStroller, before: String? = null) {
    /** What was written down of the recordings of every walk, and the words that come back in them. */
    var read: suspend () -> Pair<Map<String, List<String>>, List<String>> = { emptyMap<String, List<String>>() to emptyList() }

    var isDusk by mutableStateOf(before != null)
        private set
    var word by mutableStateOf(before.orEmpty())
        private set
    var lights by mutableStateOf<List<InkAsking.Light>>(emptyList())
        private set
    var offered by mutableStateOf<List<String>>(emptyList())
        private set

    /** Null until everything was read. */
    var asking by mutableStateOf<InkAsking?>(null)
        private set

    /** The word that [lights] are for. */
    var asked by mutableStateOf(before.orEmpty())
        private set
    val isDark: Boolean get() = asking != null && lights.isEmpty() && InkAsking.isEnough(asked)
    private var typing: Job? = null
    private var reading: Job? = null

    fun toggle() {
        if (isDusk) return day()
        if (stroller.ground?.isInJournal != true) return
        stroller.stop()
        isDusk = true
        look()
    }

    fun day() {
        isDusk = false
        typing?.cancel()
        reading?.cancel()
        asking = null
        lights = emptyList()
        offered = emptyList()
        word = ""
        asked = ""
    }

    /** Again, when the land is another because a walk was added or is gone. */
    fun look() {
        val land = stroller.ground?.land ?: return
        if (!isDusk) return
        reading?.cancel()
        reading = scope.launch {
            val (said, recurring) = read()
            val (found, words) = withContext(Dispatchers.Default) { InkAsking(land, said).let { it to it.suggestions(recurring) } }
            asking = found
            offered = words
            // Somebody may have been faster.
            if (word.isNotEmpty()) ask(word, isGoing = word != asked)
        }
    }

    fun type(text: String) {
        word = text
        typing?.cancel()
        typing = scope.launch {
            delay(350)
            ask(text)
        }
    }

    /** The land goes to the nearest light, unless it was only read again. */
    fun ask(text: String, isGoing: Boolean = true) {
        typing?.cancel()
        word = text
        val asking = asking ?: return
        asked = text
        lights = asking.lights(text)
        if (!isGoing) return
        val up = stroller.ground?.let(stroller::looking) ?: return
        lights.minByOrNull { abs(it.place.up - up) }?.let { stroller.glide(it.place) }
    }

    /** The next older light, and after the oldest the newest again. */
    fun goOn() {
        val up = stroller.ground?.let(stroller::looking) ?: return
        (lights.lastOrNull { it.place.up < up - 1 } ?: lights.lastOrNull())?.let { stroller.glide(it.place) }
    }
}

/** Deep blue and nearly black, or the white of the paper would lie over everything like milk. */
private fun dark(paper: InkPaper) = if (paper == InkPaper.LIGHT) Color(0f, 0.055f, 0.27f) else Color(0.02f, 0.03f, 0.1f)

private val GLOW = Color(1f, 0.81f, 0.44f)
private val SPOKEN = Color(1f, 0.955f, 0.83f)

/** How dark it is, from 0 to 1. */
@Composable
internal fun duskStrength(asker: InkAsker): Float {
    val strength by animateFloatAsState(if (asker.isDusk) 1f else 0f, tween(if (LocalReduceMotion.current) 300 else 1500), label = "dusk")
    return strength
}

/** Over the land and under what is lit. */
@Composable
internal fun InkDusk(paper: InkPaper, strength: () -> Float) {
    val isLight = paper == InkPaper.LIGHT
    val color = dark(paper)
    Canvas(Modifier.fillMaxSize()) { drawRect(color, alpha = strength() * (if (isLight) 0.7f else 0.5f)) }
}

/** The lanterns at the walks where the word was said. */
@Composable
internal fun InkLamps(asker: InkAsker, stroller: InkStroller, unit: Dp, clock: Dp, bar: Dp, onOpen: (String) -> Unit) {
    val lights = asker.lights
    if (lights.isEmpty()) return
    val ground = stroller.ground ?: return
    val px = with(LocalDensity.current) { unit.toPx() }
    // A word like "the" is everywhere, so only those near the screen are there.
    val part by remember(ground, lights) { derivedStateOf { floor(ground.ride.position / 700).toInt() } }
    val near = remember(part, lights, ground) { lights.filter { abs(ground.down(it.place.up) - (part + 0.5) * 700 - ground.way.room.foot / 2) < 2600 } }
    val first = remember(lights) { ground.walker }
    Box(Modifier.fillMaxSize()) {
        for (light in near) key(asker.asked, light.place.walk.id) {
            val order = remember { lights.sortedBy { abs(it.place.up - first) }.indexOf(light) }
            Lamp(light, order, ground, unit, px, onOpen)
        }
        Canvas(Modifier.fillMaxSize()) {
            val top = clock.toPx() + 24.dp.toPx()
            val bottom = size.height - bar.toPx() - 24.dp.toPx()
            for (y in lights.mapTo(LinkedHashSet()) { ((top + (bottom - top) * (1 - it.place.up / ground.land.height)) / 8).roundToInt() * 8f }) {
                glow(Offset(size.width - 10.dp.toPx(), y), 11.dp.toPx(), 1f)
            }
        }
    }
}

@Composable
private fun Lamp(light: InkAsking.Light, order: Int, ground: InkGround, unit: Dp, px: Float, onOpen: (String) -> Unit) {
    val place = light.place
    val come = remember { Animatable(0f) }
    LaunchedEffect(light) { come.animateTo(1f, tween(900, delayMillis = (order * 300).coerceIn(0, 2400))) }
    val width = unit * 440
    val middle = unit * (if (place.hasWater) place.x else ground.land.wordsMiddle(place)).toFloat()
    val left = (middle - width / 2).coerceIn(6.dp, (unit * 1000 - width - 6.dp).coerceAtLeast(6.dp))
    val day = remember(place) { DAY.format(place.walk.start.atZone(ZoneId.systemDefault())) }
    val words = "${EmakiWords.day(place.walk.start)}. ${light.sentence}"
    val open = { onOpen(place.walk.id) }
    Column(
        Modifier.offset { IntOffset(left.roundToPx(), ((ground.down(place.up) - ground.ride.position) * px - FLAME.toPx()).roundToInt()) }.width(width)
            .graphicsLayer { alpha = come.value }
            .drawBehind {
                val at = Offset((middle - left).toPx(), FLAME.toPx())
                glow(at, 64.dp.toPx(), 1f)
                val size = Size(13.dp.toPx(), 18.dp.toPx())
                val corner = at - Offset(size.width / 2, size.height / 2)
                drawRoundRect(Color(1f, 0.89f, 0.63f), corner, size, CornerRadius(3.5.dp.toPx()))
                drawRoundRect(Color(0.29f, 0.2f, 0.13f), corner, size, CornerRadius(3.5.dp.toPx()), style = Stroke(1.dp.toPx()))
            }
            .testTag("ink_lamp").clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = open)
            .clearAndSetSemantics {
                contentDescription = words
                role = Role.Button
                onClick { open(); true }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(FLAME + (if (place.hasWater) 26 else 16).dp))
        CappedText(1.6f) {
            Text(
                AnnotatedString(light.sentence, listOf(AnnotatedString.Range(SpanStyle(color = GLOW), light.word.first, light.word.last + 1))),
                style = pilgrimType.body.copy(fontSize = 18.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold), color = SPOKEN, textAlign = TextAlign.Center,
                maxLines = 4, overflow = TextOverflow.Ellipsis,
            )
        }
        CappedText(1.6f) { Text(day, Modifier.padding(top = 3.dp), style = pilgrimType.caption, color = SPOKEN.copy(alpha = 0.8f)) }
    }
}

private val FLAME = 30.dp
private val DAY = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)

private fun DrawScope.glow(at: Offset, reach: Float, strength: Float) = drawCircle(
    Brush.radialGradient(0f to GLOW.copy(alpha = 0.75f), 0.35f to GLOW.copy(alpha = 0.27f), 1f to GLOW.copy(alpha = 0f), center = at, radius = reach), reach, at, strength,
)

/** The line where the word is written, and what may be asked. */
@Composable
internal fun InkAskFront(asker: InkAsker, paper: InkPaper, clock: Dp, isCovered: Boolean, strength: () -> Float) {
    // A walk that is opened from its light is closed first.
    BackHandler(enabled = asker.isDusk && !isCovered) { asker.day() }
    if (!asker.isDusk) return
    val focus = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    // Where words are offered nobody needs the keyboard yet.
    LaunchedEffect(asker.asking != null) { if (asker.asking != null && asker.offered.isEmpty() && asker.word.isEmpty()) focus.requestFocus() }
    val name = stringResource(R.string.ink_ask)
    val small = pilgrimType.body.copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
    Column(
        Modifier.graphicsLayer { alpha = strength() }.drawBehind {
            // What is written on the land goes into the dark before it reaches the line.
            val end = size.height + 56.dp.toPx()
            drawRect(Brush.verticalGradient(0f to dark(paper).copy(alpha = 0.9f), 0.74f to dark(paper).copy(alpha = 0.86f), 1f to dark(paper).copy(alpha = 0f), endY = end), size = Size(size.width, end))
        }.padding(top = clock + 10.dp).fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        CappedText(1.6f) {
            val style: TextStyle = pilgrimType.heading.copy(fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold, color = SPOKEN, textAlign = TextAlign.Center)
            BasicTextField(
                asker.word, asker::type, Modifier.fillMaxWidth(0.8f).focusRequester(focus).testTag("ink_ask").semantics { contentDescription = name },
                textStyle = style, singleLine = true, cursorBrush = SolidColor(GLOW),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    manager.clearFocus()
                    asker.ask(asker.word)
                }),
                decorationBox = { field ->
                    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                        if (asker.word.isEmpty()) Text(name, Modifier.clearAndSetSemantics {}, style = style, color = SPOKEN.copy(alpha = 0.6f))
                        field()
                    }
                },
            )
        }
        Spacer(Modifier.fillMaxWidth(0.8f).height(1.dp).background(SPOKEN.copy(alpha = 0.45f)))
        CappedText(1.4f) {
            if (asker.offered.isNotEmpty()) Row(Modifier.fillMaxWidth(0.8f), horizontalArrangement = Arrangement.SpaceAround) {
                for (word in asker.offered) Choice(word, small, SPOKEN) {
                    manager.clearFocus()
                    asker.ask(word)
                }
            }
            val said = if (asker.isDark) stringResource(R.string.ink_stays_dark) else null
            val count = asker.lights.size
            val spoken = said ?: if (count > 0) pluralStringResource(R.plurals.ink_lights, count, count) else ""
            Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite; contentDescription = spoken }) {
                if (said != null) Text(said, Modifier.padding(top = 8.dp), style = small, color = SPOKEN)
            }
            if (count > 1) Choice(stringResource(R.string.ink_next_light), small, GLOW) {
                manager.clearFocus()
                asker.goOn()
            }
        }
    }
}

@Composable
private fun Choice(text: String, style: TextStyle, color: Color, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 48.dp).clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick).padding(horizontal = 10.dp),
    contentAlignment = Alignment.Center,
) { Text(text, style = style, color = color, maxLines = 1) }
