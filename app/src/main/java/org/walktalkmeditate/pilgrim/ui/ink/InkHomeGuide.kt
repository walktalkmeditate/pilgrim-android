// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiCanvas
import org.walktalkmeditate.pilgrim.core.ink.InkHomeKeeper
import org.walktalkmeditate.pilgrim.core.ink.InkHomeLight
import org.walktalkmeditate.pilgrim.core.ink.InkHomeMoment
import org.walktalkmeditate.pilgrim.core.ink.InkHomeNote
import org.walktalkmeditate.pilgrim.core.ink.InkHomePicture
import org.walktalkmeditate.pilgrim.core.ink.InkHomeShelf
import org.walktalkmeditate.pilgrim.core.ink.InkHomeSize
import org.walktalkmeditate.pilgrim.core.ink.InkHomeWindow
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkWallKeeper
import org.walktalkmeditate.pilgrim.core.ink.drawInkFigure
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimSpacing
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType
import org.walktalkmeditate.pilgrim.wallpaper.InkWallpaper
import org.walktalkmeditate.pilgrim.widget.InkHomeWidget

@HiltViewModel
internal class InkHomeGuideViewModel @Inject constructor(val keeper: InkHomeKeeper, val wall: InkWallKeeper) : ViewModel()

/**
 * The way to the widget, with a day passing in it. The launcher asks once more
 * and adds it. Some launchers cannot be asked, and then it says how to. Below
 * it, where the phone has live wallpapers, the way to Path as one.
 *
 * Ported from `Pilgrim/Scenes/Ink/InkHomeGuide.swift`. No iPhone app may add a
 * widget, so there it is always the steps.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InkHomeGuide(paper: InkPaper, onDismiss: () -> Unit, viewModel: InkHomeGuideViewModel = hiltViewModel()) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = InkColors.paper(paper)) {
        val context = LocalContext.current
        // The phone's preview shows bare paper for as long as nothing is painted.
        LaunchedEffect(viewModel) { if (InkWallpaper.canChoose(context)) InkWallpaper.page(context)?.let { viewModel.wall.prepare(it, paper) } }
        InkHomeOffer(viewModel.keeper, paper, onAdded = onDismiss)
    }
}

/** [canAdd] and [add] are the launcher's, [canChoose] and [choose] the phone's. */
@Composable
internal fun InkHomeOffer(
    keeper: InkHomeKeeper, paper: InkPaper, onAdded: () -> Unit, canAdd: (Context) -> Boolean = InkHomeWidget::canAdd, add: (Context) -> Boolean = InkHomeWidget::add,
    canChoose: (Context) -> Boolean = InkWallpaper::canChoose, choose: (Context) -> Boolean = InkWallpaper::choose,
) {
    val context = LocalContext.current
    val ink = InkColors.ink(paper)
    var isOffered by remember { mutableStateOf(canAdd(context)) }
    var isWallpaperOffered by remember { mutableStateOf(canChoose(context)) }
    LaunchedEffect(keeper) { withContext(Dispatchers.IO) { keeper.ask() } }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 26.dp, end = 26.dp, bottom = 26.dp).testTag("ink_home_guide"),
        verticalArrangement = Arrangement.spacedBy(PilgrimSpacing.normal),
    ) {
        Text(
            stringResource(R.string.ink_home_title), style = pilgrimType.displayMedium.copy(fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold), color = ink,
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(R.string.ink_home_about), style = pilgrimType.body, color = InkColors.quiet(paper))
        Box(Modifier.fillMaxWidth().aspectRatio((1000 / InkHomeSize.MEDIUM.tall).toFloat()).clip(RoundedCornerShape(24.dp)).background(InkColors.card(paper))) {
            InkHomeDay(keeper)
        }
        if (isOffered) {
            Button(
                onClick = { if (add(context)) onAdded() else isOffered = false },
                colors = ButtonDefaults.buttonColors(containerColor = ink, contentColor = InkColors.paper(paper)), shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ink_home_add"),
            ) { Text(stringResource(R.string.ink_home_add), style = pilgrimType.button) }
        } else {
            for (step in listOf(R.string.ink_home_step_hold, R.string.ink_home_step_widgets, R.string.ink_home_step_choose)) {
                Text(stringResource(step), style = pilgrimType.body, color = ink)
            }
        }
        if (isWallpaperOffered) {
            OutlinedButton(
                onClick = { if (choose(context)) onAdded() else isWallpaperOffered = false },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ink), border = BorderStroke(1.dp, InkColors.quiet(paper)), shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ink_wall_choose"),
            ) { Text(stringResource(R.string.ink_wall_choose), style = pilgrimType.button) }
        }
    }
}

/** The steps of the preview, each two seconds long, from morning until the walker sits by the water. */
private const val STEPS = 10
private const val STEP = 2000

internal fun inkHomeHour(opened: Instant, step: Int, zone: ZoneId = ZoneId.systemDefault()): Instant =
    opened.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().plusSeconds(((6 + step * 1.8) * 3600).toLong())

/** A day in twenty seconds. With removed animations it is a picture of now. Nothing until the first pictures are there. */
@Composable
private fun InkHomeDay(keeper: InkHomeKeeper) {
    val isStill = LocalReduceMotion.current
    val change by keeper.changes.collectAsStateWithLifecycle()
    val opened = remember { Instant.now() }
    // Whoever looks at it in the middle of a walk sees the walker all the same.
    val note by produceState<InkHomeNote?>(null, change) { value = withContext(Dispatchers.IO) { keeper.home.note.copy(walkingSince = null) } }
    val isDark = LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    var step by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(isStill, lifecycle) {
        if (!isStill) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(STEP.toLong())
                step = (step + 1) % STEPS
            }
        }
    }
    val known = note ?: return
    val moment = remember(known, step, isStill) { InkHomeMoment.of(if (isStill) opened else inkHomeHour(opened, step), known) }
    val picture = remember(known, isDark) { InkHomePicture(keeper.home, known, isDark) }
    // The land is another only when its light is, and not at every step.
    val light by produceState<Pair<InkHomePicture, InkHomeLight?>?>(null, picture, moment) { value = withContext(Dispatchers.IO) { picture to picture.light(InkHomeSize.MEDIUM, moment) } }
    val land by produceState<Bitmap?>(null, light) {
        val (from, painted) = light ?: return@produceState
        if (painted != null) {
            val window = InkHomeWindow(InkHomeSize.MEDIUM, InkHomeSize.MEDIUM.tall / 1000, moment.walker)
            value = withContext(Dispatchers.IO) { from.paint(window, moment, EmakiCanvas.WIDTH, hasWalker = false) } ?: value
        }
    }
    if (land == null) return
    val words = stringResource(
        if (moment.lantern == null) R.string.ink_home_words else R.string.ink_home_words_lantern,
        stringResource(if (moment.walker == InkHomeMoment.Walker.Sitting) R.string.ink_home_sitting else R.string.ink_home_walking),
    )
    val ease = if (isStill) tween<Float>(0) else tween(STEP, easing = EaseInOut)
    Box(Modifier.fillMaxSize().semantics { contentDescription = words }) {
        Crossfade(land, animationSpec = ease, label = "light") { shown ->
            if (shown != null) Image(remember(shown) { shown.asImageBitmap() }, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        }
        // Where they were last, for as long as they can still be seen going.
        var part by remember { mutableDoubleStateOf(InkHomeMoment.FIRST) }
        (moment.walker as? InkHomeMoment.Walker.Walking)?.let { if (part != it.part) part = it.part }
        Crossfade(moment.walker == InkHomeMoment.Walker.Sitting, animationSpec = ease, label = "walker") { sits ->
            val figure = if (sits) InkHomeShelf.Figure.SITTING else InkHomeShelf.Figure.STANDING
            val image by produceState<Bitmap?>(null, picture, figure, moment.isNight) {
                value = withContext(Dispatchers.IO) { picture.figure(figure, InkHomeSize.MEDIUM, moment) } ?: value
            }
            val here by animateFloatAsState(part.toFloat(), ease, label = "trail")
            Canvas(Modifier.fillMaxSize()) {
                val shown = image ?: return@Canvas
                val place = if (sits) InkHomeSize.MEDIUM.seat else InkHomeSize.MEDIUM.walker(here.toDouble())
                scale(size.width / 1000f, pivot = Offset.Zero) { drawIntoCanvas { it.nativeCanvas.drawInkFigure(shown, place) } }
            }
        }
    }
}
