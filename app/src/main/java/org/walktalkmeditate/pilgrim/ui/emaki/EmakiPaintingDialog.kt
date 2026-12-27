// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.emaki

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import kotlinx.coroutines.launch
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.core.emaki.EmakiBook
import org.walktalkmeditate.pilgrim.core.emaki.EmakiOwner
import org.walktalkmeditate.pilgrim.core.emaki.EmakiPart
import org.walktalkmeditate.pilgrim.core.emaki.EmakiRoll
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWalk
import org.walktalkmeditate.pilgrim.core.emaki.EmakiWords
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.ui.design.LocalReduceMotion
import org.walktalkmeditate.pilgrim.ui.etegami.share.EtegamiShareIntentFactory
import org.walktalkmeditate.pilgrim.ui.theme.LocalPilgrimDarkTheme
import org.walktalkmeditate.pilgrim.ui.theme.PilgrimSpacing
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimColors
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType

private class Found(val owner: EmakiOwner, val walk: EmakiWalk, val part: Bitmap?)

/**
 * One moon as large as the screen allows. Touching something in it finds the
 * walk that painted it.
 *
 * Ported from `Pilgrim/Scenes/Emaki/EmakiPaintingView.swift:4-135@6b112a5`.
 */
@Composable
internal fun EmakiPaintingDialog(
    unrolling: EmakiUnrolling,
    moon: Int,
    units: UnitSystem,
    onOpenWalk: (String) -> Unit,
    onClose: () -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val isDark = LocalPilgrimDarkTheme.current
        SideEffect {
            window?.let {
                WindowCompat.getInsetsController(it, it.decorView).apply {
                    isAppearanceLightStatusBars = !isDark
                    isAppearanceLightNavigationBars = !isDark
                }
            }
        }
        EmakiPaintingContent(unrolling, moon, units, onOpenWalk, onClose)
    }
}

@Composable
internal fun EmakiPaintingContent(
    unrolling: EmakiUnrolling,
    moon: Int,
    units: UnitSystem,
    onOpenWalk: (String) -> Unit,
    onClose: () -> Unit,
) {
    val state by unrolling.state.collectAsStateWithLifecycle()
    val painting = state.paintings[moon]
    val roll = state.roll
    val leaf = roll?.leaf(moon)
    var found by remember(state.renewals) { mutableStateOf<Found?>(null) }
    // Stays after the walk is let go, while the page around it comes back.
    var part by remember(state.renewals) { mutableStateOf<Bitmap?>(null) }
    val rest by animateFloatAsState(
        if (found?.part == null) 1f else 0.3f, tween(if (LocalReduceMotion.current) 0 else 500), label = "rest",
    )
    LaunchedEffect(moon, state.renewals) { unrolling.look(moon) }

    fun find(owner: EmakiOwner?) {
        val walk = owner?.takeIf { it != found?.owner }?.let { if (roll == null || leaf == null) null else roll.walk(leaf, it) }
        found = if (owner == null || walk == null) null else Found(owner, walk, painting?.let { EmakiPart.mask(owner, it.owners) })
        found?.part?.let { part = it }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(pilgrimColors.parchment).systemBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Bar(unrolling, moon, isPainted = painting != null, roll, leaf, units, onFind = ::find, onClose)
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(PilgrimSpacing.normal),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(PilgrimSpacing.normal, Alignment.CenterVertically),
        ) {
            val label = state.description(moon)
            val month = EmakiWords.month(moon)
            // The page gives way before its words do.
            Box(Modifier.weight(1f, fill = false), contentAlignment = Alignment.Center) {
                EmakiPage(
                    painting = painting,
                    part = part,
                    rest = { rest },
                    modifier = Modifier
                        .shadow(6.dp, EmakiPageShape)
                        .testTag("emaki_painting")
                        .pointerInput(painting, found) {
                            detectTapGestures { touch ->
                                find(painting?.owners?.ownerNear(touch.x / size.width.toDouble(), touch.y / size.height.toDouble()))
                            }
                        }
                        .clearAndSetSemantics {
                            contentDescription = label
                            stateDescription = month
                            role = Role.Image
                        },
                )
            }
            Caption(found?.walk, moon, leaf, units, onOpenWalk)
        }
    }
}

@Composable
private fun Caption(walk: EmakiWalk?, moon: Int, leaf: EmakiBook.Leaf?, units: UnitSystem, onOpenWalk: (String) -> Unit) {
    val (title, line) = when {
        walk == null -> EmakiWords.name(moon) to "${EmakiWords.month(moon)} · ${EmakiWords.count(leaf?.range?.count() ?: 0)}"
        walk.isReleased -> stringResource(R.string.emaki_released_walk) to EmakiWords.day(walk.start)
        else -> EmakiWords.day(walk.start) to EmakiWords.distance(walk.km, units)
    }
    Column(
        modifier = Modifier.fillMaxWidth().heightIn(min = 104.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(PilgrimSpacing.xs),
    ) {
        EmakiCappedText {
            Text(title, style = pilgrimType.displayMedium, color = pilgrimColors.ink, textAlign = TextAlign.Center)
        }
        Text(line, style = pilgrimType.caption, color = pilgrimColors.fog, textAlign = TextAlign.Center)
        if (walk != null && !walk.isReleased) {
            TextButton(onClick = { onOpenWalk(walk.id) }) {
                Text(stringResource(R.string.emaki_open_walk), style = pilgrimType.button, color = pilgrimColors.stone)
            }
        }
    }
}

@Composable
private fun Bar(
    unrolling: EmakiUnrolling,
    moon: Int,
    isPainted: Boolean,
    roll: EmakiRoll?,
    leaf: EmakiBook.Leaf?,
    units: UnitSystem,
    onFind: (EmakiOwner) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isSharing by remember { mutableStateOf(false) }
    val title = stringResource(R.string.emaki_share)
    val failed = stringResource(R.string.emaki_share_failed)
    Row(Modifier.fillMaxWidth().padding(horizontal = PilgrimSpacing.small), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.emaki_back), tint = pilgrimColors.ink)
        }
        Spacer(Modifier.weight(1f))
        if (roll != null && leaf != null && !leaf.range.isEmpty()) WalkMenu(roll, leaf, units, onFind)
        IconButton(
            enabled = isPainted && !isSharing,
            onClick = {
                isSharing = true
                scope.launch {
                    try {
                        val file = unrolling.picture(moon)
                        if (file == null || !share(context, file, title)) Toast.makeText(context, failed, Toast.LENGTH_SHORT).show()
                    } finally {
                        isSharing = false
                    }
                }
            },
        ) {
            Icon(Icons.Filled.Share, title, tint = pilgrimColors.stone.copy(alpha = if (isPainted && !isSharing) 1f else 0.4f))
        }
    }
}

private fun share(context: Context, picture: File, title: String): Boolean = try {
    context.startActivity(EtegamiShareIntentFactory.buildFromFile(context, picture, title))
    true
} catch (_: ActivityNotFoundException) {
    false
}

/** The same walks as in the painting, for anyone who cannot see it or cannot tell them apart. */
@Composable
private fun WalkMenu(roll: EmakiRoll, leaf: EmakiBook.Leaf, units: UnitSystem, onFind: (EmakiOwner) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    val people = remember(roll, leaf) { roll.book.people(leaf) }
    Box {
        IconButton(onClick = { isOpen = true }) {
            Icon(Icons.AutoMirrored.Filled.FormatListBulleted, stringResource(R.string.emaki_walks), tint = pilgrimColors.stone)
        }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }, containerColor = pilgrimColors.parchmentSecondary) {
            @Composable
            fun entry(text: String, owner: EmakiOwner) = DropdownMenuItem(
                text = { Text(text, style = pilgrimType.body, color = pilgrimColors.ink) },
                onClick = {
                    isOpen = false
                    onFind(owner)
                },
            )
            people.kept.forEachIndexed { index, walk ->
                entry("${EmakiWords.day(walk.start)}, ${EmakiWords.distance(walk.km, units)}", EmakiOwner.Walk(index))
            }
            people.released.forEachIndexed { index, walk ->
                entry(stringResource(R.string.emaki_released_entry, EmakiWords.day(walk.start)), EmakiOwner.Released(index))
            }
        }
    }
}
