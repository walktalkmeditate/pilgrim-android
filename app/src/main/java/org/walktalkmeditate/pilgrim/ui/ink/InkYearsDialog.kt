// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.ink

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWords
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
internal fun InkYearsDialog(years: InkYears, edition: Int, first: Int, paper: InkPaper, units: UnitSystem, onClose: () -> Unit) {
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
        InkYearsContent(years, edition, first, paper, units, onClose)
    }
}

/** Such as "281 walks · 647.0 km". */
private fun line(year: InkYear?, units: UnitSystem) =
    year?.let { "${EmakiWords.count(it.walkCount)} · ${EmakiWords.distance(it.km, units)}" }.orEmpty()

@Composable
internal fun InkYearsContent(years: InkYears, edition: Int, first: Int, paper: InkPaper, units: UnitSystem, onClose: () -> Unit) {
    val state by years.state.collectAsStateWithLifecycle()
    val pager = rememberPagerState(initialPage = state.all.indexOf(first).takeIf { it >= 0 } ?: state.all.lastIndex.coerceAtLeast(0)) { state.all.size }
    val chosen = state.all.getOrNull(pager.settledPage) ?: return
    var isLarge by rememberSaveable { mutableStateOf(false) }
    var hasWords by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(chosen, paper, edition) { years.look(chosen, paper) }
    LaunchedEffect(pager.settledPage) { isLarge = false }
    Column(Modifier.fillMaxSize().background(InkColors.paper(paper)).systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Header(years, state.all.getOrElse(pager.targetPage) { chosen }, chosen, state, paper, units, hasWords, onClose)
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { number ->
            val year = state.all.getOrNull(number) ?: return@HorizontalPager
            Page(year, state, units, isLarge = isLarge && year == chosen) { isLarge = !isLarge }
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
    years: InkYears, name: Int, chosen: Int, state: InkYears.State, paper: InkPaper, units: UnitSystem, hasWords: Boolean, onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isSharing by remember { mutableStateOf(false) }
    val share = stringResource(R.string.emaki_share)
    val failed = stringResource(R.string.emaki_share_failed)
    val canShare = chosen in state.finished && !isSharing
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
        IconButton(
            enabled = canShare, modifier = Modifier.align(Alignment.CenterEnd).testTag("ink_years_share"),
            onClick = {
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
