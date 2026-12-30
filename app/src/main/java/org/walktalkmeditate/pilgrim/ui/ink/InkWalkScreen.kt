// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.view.Window
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.times
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.lang.ref.WeakReference
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.WeakHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWords
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkScene
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.data.weather.WeatherCondition
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.design.seals.SealSpec
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType
import org.walktalkmeditate.pilgrim.ui.walk.formatTemperature

/** What the opened walk shows besides its painting. */
internal class InkOpened(
    val walk: Walk,
    val km: Double,
    val activeSeconds: Long,
    val sitSeconds: Long,
    val seal: SealSpec,
    val voices: InkVoices,
)

/**
 * One walk, opened: its water as large as the page, then its words and seal,
 * then the numbers.
 *
 * Ported from `Pilgrim/Scenes/Ink/InkWalkView.swift`.
 *
 * @param way where the way back leads.
 */
@Composable
internal fun InkWalkScreen(
    scene: InkScene,
    opened: InkOpened?,
    units: UnitSystem,
    top: Dp,
    bottom: Dp,
    image: suspend (InkScene) -> Bitmap?,
    way: String,
    onClose: () -> Unit,
    onOpenSummary: () -> Unit,
) {
    val paper = InkColors.paper(scene.paper)
    val ink = InkColors.ink(scene.paper)
    val scroll = rememberScrollState()
    var painting by remember { mutableStateOf<ImageBitmap?>(null) }
    // Until there is a sky the words stand on paper.
    val isDarkAbove = if (painting == null) scene.paper != InkPaper.LIGHT else scene.isDarkAbove
    val above by animateColorAsState(InkColors.ink(if (isDarkAbove) InkPaper.DARK else InkPaper.LIGHT), tween(500), label = "words in the sky")
    LaunchedEffect(scene) { image(scene)?.let { painting = it.asImageBitmap() } }
    DisposableEffect(opened) { onDispose { opened?.voices?.stop() } }
    // Nothing of the land behind can be touched through it.
    Box(Modifier.fillMaxSize().background(paper).clickable(remember { MutableInteractionSource() }, indication = null) {}.testTag("ink_opened_walk")) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Painting(scene, opened, painting, units, paper, above, top)
            if (opened != null) Details(scene, opened, units, onOpenSummary)
            Box(Modifier.height(bottom + 24.dp))
        }
        val far = with(LocalDensity.current) { 50.dp.toPx() }
        val isOverSky by remember(far) { derivedStateOf { scroll.value < far / 2 } }
        ClockColor(isDark = if (isOverSky) isDarkAbove else scene.paper != InkPaper.LIGHT)
        Back(way, top, paper, above, ink, cover = { (scroll.value / far).coerceIn(0f, 1f) }, onClose)
    }
}

/** The clock and its neighbors must be read over a night sky by day, too. */
@Composable
internal fun ClockColor(isDark: Boolean) {
    val view = LocalView.current
    val window = view.context.findActivity()?.window ?: return
    val bars = remember(window) { WindowCompat.getInsetsController(window, view) }
    val wishes = remember(window) {
        clocks.getOrPut(window) {
            ClockWishes({ !bars.isAppearanceLightStatusBars }, clear = strip(window)) { bars.isAppearanceLightStatusBars = !it }
        }
    }
    val wish = remember(wishes) { ClockWishes.Wish() }
    DisposableEffect(wishes, wish, isDark) {
        wishes.put(wish, isDark)
        onDispose { }
    }
    DisposableEffect(wishes, wish) { onDispose { wishes.take(wish) } }
}

private val clocks = WeakHashMap<Window, ClockWishes>()

/**
 * Until Android 14 the app lays a strip of its own paper behind the clock.
 * Over the painted land it would hide the sky, and a light clock with it.
 */
@Suppress("DEPRECATION")
private fun strip(window: Window): (Boolean) -> Unit {
    val own = WeakReference(window)
    var before = 0
    return { isClear ->
        own.get()?.let {
            if (isClear) before = it.statusBarColor
            it.statusBarColor = if (isClear) android.graphics.Color.TRANSPARENT else before
        }
    }
}

/**
 * What the pages on the screen want the clock to be. While one gives way to
 * another there are two of them: the later one counts, and when the earlier
 * one goes nothing changes. After the last the clock is as it was found.
 */
internal class ClockWishes(private val isDark: () -> Boolean, private val clear: (Boolean) -> Unit = {}, private val set: (Boolean) -> Unit) {
    class Wish { var isDark = false }

    private val all = mutableListOf<Wish>()
    private var found = false

    fun put(wish: Wish, isDark: Boolean) {
        if (all.isEmpty()) {
            found = this.isDark()
            clear(true)
        }
        wish.isDark = isDark
        if (wish !in all) all += wish
        set(all.last().isDark)
    }

    fun take(wish: Wish) {
        if (!all.remove(wish)) return
        if (all.isEmpty()) clear(false)
        set(all.lastOrNull()?.isDark ?: found)
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun Painting(
    scene: InkScene,
    opened: InkOpened?,
    painting: ImageBitmap?,
    units: UnitSystem,
    paper: Color,
    above: Color,
    top: Dp,
) {
    val strength by animateFloatAsState(if (painting == null) 0f else 1f, tween(if (LocalReduceMotion.current) 0 else 500), label = "painting")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val unit = maxWidth / EmakiCanvas.WIDTH
        Box(Modifier.fillMaxWidth().height(unit * EmakiCanvas.HEIGHT)) {
            if (painting != null) {
                Image(
                    painting, contentDescription = null, contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = strength }.drawWithContent {
                        drawContent()
                        // Into the paper the words below stand on.
                        drawRect(Brush.verticalGradient(0.9f to paper.copy(alpha = 0f), 0.99f to paper))
                    },
                )
            }
            if (opened != null) {
                val intention = opened.walk.intention?.trim()?.ifEmpty { null }
                Column(Modifier.width(unit * 700).padding(start = 26.dp, top = top + 52.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(whenAndWeather(opened.walk, units), style = pilgrimType.caption, color = above)
                    Text(
                        intention ?: day("MMMM d", opened.walk.startTimestamp),
                        style = pilgrimType.heading.copy(
                            fontSize = if ((intention?.length ?: 0) > 70) 22.sp else 30.sp, lineHeight = if ((intention?.length ?: 0) > 70) 26.sp else 34.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = above, modifier = Modifier.semantics { heading() },
                    )
                }
                if (scene.hasBirds && !opened.voices.isEmpty) {
                    // The same as the button below, for whoever touches the birds.
                    val birds = InkScene.BIRDS
                    Box(
                        Modifier.offset(x = birds.x0.toFloat() * unit, y = birds.y0.toFloat() * unit)
                            .size((birds.x1 - birds.x0).toFloat() * unit, (birds.y1 - birds.y0).toFloat() * unit)
                            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = opened.voices::toggle)
                            .clearAndSetSemantics { },
                    )
                }
            }
        }
    }
}

@Composable
private fun whenAndWeather(walk: Walk, units: UnitSystem): String {
    val day = day("EEEE, MMMM d, yyyy", walk.startTimestamp)
    val condition = WeatherCondition.fromRawValue(walk.weatherCondition) ?: return day
    val temperature = walk.weatherTemperature ?: return day
    return "$day\n${stringResource(condition.labelRes)}, ${formatTemperature(temperature, imperial = units == UnitSystem.Imperial)}"
}

@Composable
private fun Back(way: String, top: Dp, paper: Color, above: Color, ink: Color, cover: () -> Float, onClose: () -> Unit) {
    val density = LocalDensity.current
    Box(
        Modifier.fillMaxWidth().drawBehind {
            // Words pass under it once the page is scrolled.
            val amount = cover()
            drawRect(Brush.verticalGradient(0.8f to paper.copy(alpha = amount), 1f to paper.copy(alpha = 0f)))
        }.padding(top = top, start = 14.dp, bottom = 10.dp),
    ) {
        val color = if (cover() < 0.5f) above else ink
        Row(
            Modifier.heightIn(min = 48.dp).clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClose)
                .testTag("ink_close_walk"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
            // It must not reach the words below it, however large those are.
            val most = 1.6f / density.fontScale.coerceAtLeast(1.6f)
            Text(way, style = pilgrimType.button.copy(fontSize = pilgrimType.button.fontSize * most), color = color)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Details(scene: InkScene, opened: InkOpened, units: UnitSystem, onOpenSummary: () -> Unit) {
    val ink = InkColors.ink(scene.paper)
    val quiet = InkColors.quiet(scene.paper)
    val context = LocalContext.current
    val seal by produceState<ImageBitmap?>(null, opened, scene.paper) {
        value = withContext(Dispatchers.Default) { sealPrint(opened.seal, context, onDark = scene.paper != InkPaper.LIGHT) }
    }
    val voices = opened.voices
    val isPlaying by voices.isPlaying.collectAsStateWithLifecycle()
    Column(Modifier.padding(horizontal = 26.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Box(Modifier.size(92.dp)) { seal?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) } }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    voices.words?.let { "“$it”" } ?: stringResource(if (voices.isEmpty) R.string.ink_nothing_said else R.string.ink_said),
                    style = pilgrimType.body.copy(fontSize = 19.sp, lineHeight = 24.sp), color = ink,
                )
                if (!voices.isEmpty) {
                    Row(
                        Modifier.heightIn(min = 48.dp).clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = voices::toggle)
                            .testTag("ink_listen"),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = null, tint = quiet, modifier = Modifier.size(20.dp))
                        Text(
                            if (isPlaying) stringResource(R.string.ink_pause) else stringResource(R.string.ink_listen, duration(maxOf(60, voices.seconds))),
                            style = pilgrimType.button, color = quiet,
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = quiet.copy(alpha = 0.4f))
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((value, name) in numbers(opened, units)) {
                Column(Modifier.padding(end = 14.dp).semantics(mergeDescendants = true) { }) {
                    Text(value, style = pilgrimType.statValue, color = ink)
                    Text(name, style = pilgrimType.caption, color = quiet)
                }
            }
        }
        Text(
            stringResource(R.string.ink_whole_walk), style = pilgrimType.button, color = ink, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().border(1.dp, quiet.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onOpenSummary)
                .padding(vertical = 14.dp).testTag("ink_whole_walk"),
        )
    }
}

@Composable
private fun numbers(opened: InkOpened, units: UnitSystem): List<Pair<String, String>> = buildList {
    val isMiles = units == UnitSystem.Imperial
    val length = if (isMiles) opened.km / 1.609344 else opened.km
    add(EmakiWords.distance(opened.km, units) to stringResource(R.string.ink_walked))
    add(duration(opened.activeSeconds) to stringResource(R.string.ink_on_the_way))
    if (length >= 0.1 && opened.activeSeconds > 0) {
        val pace = (opened.activeSeconds / length).toInt()
        add(String.format(Locale.US, "%d:%02d", pace / 60, pace % 60) to stringResource(if (isMiles) R.string.ink_per_mile else R.string.ink_per_km))
    }
    if (opened.sitSeconds >= 60) add(duration(opened.sitSeconds) to stringResource(R.string.ink_sitting))
}

private fun duration(seconds: Long): String {
    val hours = seconds / 3600
    val minutes = seconds % 3600 / 60
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}

private fun day(pattern: String, at: Long): String =
    DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(at))
