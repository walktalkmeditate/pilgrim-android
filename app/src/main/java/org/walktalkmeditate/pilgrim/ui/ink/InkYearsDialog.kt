// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWords
import org.walktalkmeditate.pilgrim.core.ink.InkFilm
import org.walktalkmeditate.pilgrim.core.ink.InkPaper
import org.walktalkmeditate.pilgrim.core.ink.InkYear
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.etegami.share.EtegamiShareIntentFactory
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimSpacing
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

/**
 * The years as tall pictures, one beside the other, each seen whole at first
 * and larger after a touch. Another [edition] means that a walk is gone.
 *
 * Ported from `Pilgrim/Scenes/Ink/InkYearsView.swift`.
 */
@Composable
internal fun InkYearsDialog(years: InkYears, edition: Int, first: Int, paper: InkPaper, units: UnitSystem, ambience: InkAmbience? = null, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.let {
                WindowCompat.getInsetsController(it, it.decorView).apply {
                    isAppearanceLightStatusBars = paper == InkPaper.LIGHT
                    isAppearanceLightNavigationBars = paper == InkPaper.LIGHT
                }
            }
        }
        InkYearsContent(years, edition, first, paper, units, ambience, onClose)
    }
}

/** Such as "281 walks · 647.0 km". */
private fun line(year: InkYear?, units: UnitSystem) =
    year?.let { "${EmakiWords.count(it.walkCount)} · ${EmakiWords.distance(it.km, units)}" }.orEmpty()

@Composable
internal fun InkYearsContent(years: InkYears, edition: Int, first: Int, paper: InkPaper, units: UnitSystem, ambience: InkAmbience? = null, onClose: () -> Unit) {
    val state by years.state.collectAsStateWithLifecycle()
    val pager = rememberPagerState(initialPage = state.all.indexOf(first).takeIf { it >= 0 } ?: state.all.lastIndex.coerceAtLeast(0)) { state.all.size }
    val chosen = state.all.getOrNull(pager.settledPage) ?: return
    var isLarge by rememberSaveable { mutableStateOf(false) }
    var hasWords by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(chosen, paper, edition) { years.look(chosen, paper) }
    LaunchedEffect(pager.settledPage) { isLarge = false }
    var isFilm by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val told = line(state.years[chosen], units).takeIf { hasWords }
    val film by produceState<InkFilmPainter?>(null, isFilm, chosen, chosen in state.finished, told) {
        // Until the new one is there the old one stays, but never that of another year.
        if (!isFilm || value?.film?.year?.year != chosen) value = null
        if (isFilm) value = years.film(context, chosen, paper, told)
    }
    Column(Modifier.fillMaxSize().background(InkColors.paper(paper)).systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Header(years, state.all.getOrElse(pager.targetPage) { chosen }, chosen, state, paper, units, hasWords, isFilm, film, onClose)
        // The year as a picture or as a film.
        Row(Modifier.selectableGroup()) {
            for (kind in listOf(false, true)) CappedText(1.6f) {
                val name = stringResource(if (kind) R.string.ink_film else R.string.ink_picture)
                Box(
                    Modifier.heightIn(min = 48.dp).selectable(isFilm == kind, role = Role.Tab) { isFilm = kind }.testTag(if (kind) "ink_year_film" else "ink_year_picture")
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        name, Modifier.drawBehind { if (isFilm == kind) drawLine(InkColors.ink(paper), Offset(0f, size.height + 1.dp.toPx()), Offset(size.width, size.height + 1.dp.toPx()), 1.dp.toPx(), alpha = 0.5f) },
                        style = pilgrimType.body, color = if (isFilm == kind) InkColors.ink(paper) else InkColors.quiet(paper),
                    )
                }
            }
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { number ->
            val year = state.all.getOrNull(number) ?: return@HorizontalPager
            val shown = film?.takeIf { isFilm && year == chosen }
            if (shown != null) BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val shape = InkFilm.WIDE / InkFilm.TALL.toFloat()
                val width = min(maxWidth - 40.dp, (maxHeight - 16.dp) * shape)
                InkFilmStage(shown, ambience, Modifier.shadow(8.dp).size(width, width / shape))
            }
            else Page(year, state, units, isLarge = isLarge && year == chosen) { isLarge = !isLarge }
        }
        Text(line(state.years[chosen], units), Modifier.padding(top = PilgrimSpacing.small), style = pilgrimType.caption, color = InkColors.quiet(paper))
        Row(
            Modifier.toggleable(hasWords, role = Role.Switch) { hasWords = it }.heightIn(min = 48.dp).padding(horizontal = PilgrimSpacing.normal),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.ink_share_with_words), style = pilgrimType.caption, color = InkColors.ink(paper))
            Switch(hasWords, onCheckedChange = null)
        }
    }
}

@Composable
private fun Header(
    years: InkYears, name: Int, chosen: Int, state: InkYears.State, paper: InkPaper, units: UnitSystem, hasWords: Boolean, isFilm: Boolean, film: InkFilmPainter?, onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isSharing by remember { mutableStateOf(false) }
    val share = stringResource(R.string.emaki_share)
    val failed = stringResource(R.string.emaki_share_failed)
    val canShare = chosen in state.finished && !isSharing && (!isFilm || film != null)
    // How much of the film is written.
    var part by remember { mutableStateOf<Double?>(null) }
    var writing by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(chosen, isFilm) { writing?.cancel() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    val isWriting = part != null
    DisposableEffect(isWriting) {
        if (isWriting) view.keepScreenOn = true
        onDispose { if (isWriting) view.keepScreenOn = false }
    }
    fun shareFilm(painter: InkFilmPainter) {
        part = 0.0
        writing = scope.launch {
            try {
                val file = years.file(painter) { part = it }
                // From the background nothing opens, and nobody would hear of it.
                lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
                if (file == null) Toast.makeText(context, failed, Toast.LENGTH_SHORT).show()
                else context.startActivity(EtegamiShareIntentFactory.buildFromFile(context, file, share, mime = "video/mp4"))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, failed, Toast.LENGTH_SHORT).show()
            } finally {
                part = null
            }
        }
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = PilgrimSpacing.small)) {
        IconButton(onClose, Modifier.align(Alignment.CenterStart)) { Icon(Icons.Filled.Close, stringResource(R.string.ink_close), tint = InkColors.ink(paper)) }
        Box(Modifier.align(Alignment.Center)) {
            CappedText(1.6f) {
                Text(
                    "$name", Modifier.semantics { heading() }, style = pilgrimType.heading.copy(fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
                    color = InkColors.ink(paper),
                )
            }
        }
        val done = part
        if (done != null) {
            // The film is painted once more for the file, and a touch gives it up.
            val stop = stringResource(R.string.ink_film_writing, (done * 100).toInt())
            IconButton({ writing?.cancel() }, Modifier.align(Alignment.CenterEnd).semantics { contentDescription = stop }) {
                Canvas(Modifier.size(22.dp)) {
                    drawArc(InkColors.ink(paper), 0f, 360f, false, style = Stroke(2.5.dp.toPx()), alpha = 0.2f)
                    drawArc(InkColors.ink(paper), -90f, (360 * done).toFloat().coerceAtLeast(8f), false, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
                }
            }
        } else IconButton(
            enabled = canShare, modifier = Modifier.align(Alignment.CenterEnd).testTag("ink_years_share"),
            onClick = click@{
                if (isFilm) {
                    film?.let(::shareFilm)
                    return@click
                }
                isSharing = true
                scope.launch {
                    try {
                        val file = years.file(context, chosen, paper, words = if (hasWords) "$chosen" to line(state.years[chosen], units) else null)
                        if (file == null) Toast.makeText(context, failed, Toast.LENGTH_SHORT).show()
                        else context.startActivity(EtegamiShareIntentFactory.buildFromFile(context, file, share))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, failed, Toast.LENGTH_SHORT).show()
                    } finally {
                        isSharing = false
                    }
                }
            },
        ) { Icon(Icons.Filled.Share, share, tint = InkColors.ink(paper).copy(alpha = if (canShare) 1f else 0.4f)) }
    }
}

@Composable
private fun Page(year: Int, state: InkYears.State, units: UnitSystem, isLarge: Boolean, onTouch: () -> Unit) {
    val isStill = LocalReduceMotion.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val picture = state.pictures[year] ?: return@BoxWithConstraints
        val shape = picture.width / picture.height.toFloat()
        val whole = min(maxWidth - 40.dp, (maxHeight - 24.dp) * shape)
        val width by animateDpAsState(if (isLarge) maxWidth else whole, tween(if (isStill) 0 else 450), label = "how large")
        val moons = state.years[year]?.moons?.size ?: 0
        val spoken = stringResource(R.string.ink_year_picture, year, line(state.years[year], units), pluralStringResource(R.plurals.ink_moons, moons, moons))
        Box(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = isLarge).heightIn(min = maxHeight)
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onTouch)
                .testTag("ink_year_$year")
                .clearAndSetSemantics {
                    contentDescription = spoken
                    role = Role.Image
                },
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(picture, animationSpec = tween(if (isStill) 0 else 700), label = "year", modifier = Modifier.shadow(if (isLarge) 0.dp else 8.dp)) { shown ->
                Image(remember(shown) { shown.asImageBitmap() }, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.size(width, width / shape))
            }
        }
    }
}
