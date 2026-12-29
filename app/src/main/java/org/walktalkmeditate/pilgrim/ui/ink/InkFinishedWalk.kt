// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRoll
import org.walktalkmeditate.pilgrim.core.emaki.EmakiStudio
import org.walktalkmeditate.pilgrim.core.ink.InkLand
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkScene
import org.walktalkmeditate.pilgrim.core.ink.InkSpread
import org.walktalkmeditate.pilgrim.data.entity.Walk
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

/** What a walk that just ended needs to paint itself in. */
internal class InkFinishing(private val studio: EmakiStudio) {
    sealed interface State {
        data object Waiting : State
        class Painted(val land: Bitmap, val whole: Bitmap, val scene: InkScene) : State

        /** The walk cannot be found or painted. The screen is as usual then. */
        data object None : State
    }

    private val mutable = MutableStateFlow<State>(State.Waiting)
    val state: StateFlow<State> = mutable.asStateFlow()

    suspend fun paint(walk: String, paper: InkPaper, now: Instant = Instant.now()) {
        mutable.value = try {
            val roll = studio.open(now)
            val scene = withContext(Dispatchers.Default) { InkScene.of(walk, roll, InkLand.of(roll.book, 1.0, roll.shared, roll.colors), paper) }
            val bare = scene?.let { studio.image(it, isBare = true) }
            val whole = scene?.let { studio.image(it) }
            if (scene == null || bare == null || whole == null) State.None else State.Painted(bare, whole, scene)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Ink", "Could not paint the finished walk", e)
            State.None
        }
    }
}

/** As small as a stamp, for the invitation. Null when it cannot be painted. */
internal suspend fun inkStamp(walk: String, roll: EmakiRoll, studio: EmakiStudio, paper: InkPaper): Bitmap? {
    val scene = withContext(Dispatchers.Default) { InkScene.of(walk, roll, InkLand.of(roll.book, 1.0, roll.shared), paper) } ?: return null
    return studio.image(scene)?.let { Bitmap.createScaledBitmap(it, 186, 279, true) }
}

@HiltViewModel
internal class InkFinishingViewModel @Inject constructor(studio: EmakiStudio, private val preferences: InkPreferences) : ViewModel() {
    val finishing = InkFinishing(studio)

    suspend fun isOn(): Boolean = preferences.isOn.first()
}

/**
 * The walk that just ended, at the top of the screen after it. The hills come
 * first, then the water runs along the way that was walked, and then the
 * words. Once, and afterward it is a picture.
 *
 * Ported from `Pilgrim/Scenes/Ink/InkFinishedWalk.swift`.
 */
@Composable
internal fun InkFinishedWalk(walk: Walk, isCovered: Boolean, modifier: Modifier = Modifier, viewModel: InkFinishingViewModel = hiltViewModel()) {
    val paper = inkPaper()
    var isOn by remember { mutableStateOf(false) }
    LaunchedEffect(walk.uuid, paper) {
        isOn = viewModel.isOn()
        if (isOn) viewModel.finishing.paint(walk.uuid, paper)
    }
    val state by viewModel.finishing.state.collectAsStateWithLifecycle()
    if (!isOn || state == InkFinishing.State.None) return
    val label = stringResource(R.string.ink_finished_walk)
    Box(
        // On a wide screen it would push everything else far down.
        modifier.fillMaxWidth().wrapContentWidth().widthIn(max = 480.dp).fillMaxWidth().aspectRatio(SHAPE).clip(RoundedCornerShape(16.dp)).background(InkColors.paper(paper)).testTag("ink_finished_walk")
            .clearAndSetSemantics {
                contentDescription = label
                walk.intention?.let { stateDescription = it }
            },
        contentAlignment = Alignment.TopStart,
    ) {
        // Nobody would see it happen under the seal.
        if (!isCovered) (state as? InkFinishing.State.Painted)?.let { Painting(it, walk) }
    }
}

/** Down to the walker's feet, where the painting begins to fade for the words of an opened walk. */
private const val SHAPE = 1000f / 1412

@Composable
private fun Painting(painted: InkFinishing.State.Painted, walk: Walk) {
    val isStill = LocalReduceMotion.current
    var isDone by rememberSaveable { mutableStateOf(false) }
    var hasWords by remember { mutableStateOf(isDone || isStill) }
    val whole = remember(painted) { painted.whole.asImageBitmap() }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Taller than its frame, and what is too much goes at the bottom.
        val page = Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).height(maxWidth * 1.5f)
        Box(page, contentAlignment = Alignment.TopStart) {
            if (isDone || isStill) {
                Image(whole, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = page)
            } else {
                val scene = painted.scene
                val land = remember(painted) { painted.land.asImageBitmap() }
                InkUncovering(land, { InkSpread.from(174.0, 278.0, height = 300, seed = scene.seed) }, delayMillis = 0, millis = 1300, page)
                InkUncovering(whole, { InkSpread.along(scene.way(200.0), height = 300, seed = scene.seed) }, delayMillis = 900, millis = 2800, page) { isDone = true }
            }
        }
        LaunchedEffect(Unit) { hasWords = true }
        val strength by animateFloatAsState(if (hasWords) 1f else 0f, tween(900, delayMillis = if (isStill) 0 else 2700), label = "words")
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.5f))) {
            Words(walk, painted.scene.isDarkAbove, Modifier.width(maxWidth * 0.62f).graphicsLayer { alpha = strength })
        }
    }
}

@Composable
private fun Words(walk: Walk, isDark: Boolean, modifier: Modifier) {
    val color = InkColors.ink(if (isDark) InkPaper.DARK else InkPaper.LIGHT)
    Column(modifier.padding(start = 22.dp, top = 22.dp).height(200.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val day = remember(walk.startTimestamp) {
            DateTimeFormatter.ofPattern("EEEE, MMMM d", Locale.getDefault()).format(Instant.ofEpochMilli(walk.startTimestamp).atZone(ZoneId.systemDefault()))
        }
        Text(day, style = pilgrimType.caption, color = color)
        walk.intention?.trim()?.takeIf { it.isNotEmpty() }?.let { intention ->
            val size = if (intention.length > 70) 21.sp else 28.sp
            Text(
                intention, style = pilgrimType.displayMedium.copy(fontSize = size, lineHeight = 1.12.em, fontWeight = FontWeight.SemiBold), color = color,
                maxLines = 6, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(14.sp, size, 1.sp),
            )
        }
    }
}
