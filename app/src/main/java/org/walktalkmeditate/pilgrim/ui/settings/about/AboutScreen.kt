// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.settings.about

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowOutward
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.rounded.Signpost
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.walktalkmeditate.pilgrim.BuildConfig
import org.walktalkmeditate.pilgrim.R
import org.walktalkmeditate.pilgrim.data.units.UnitSystem
import org.walktalkmeditate.pilgrim.ui.design.PilgrimDetailScaffold
import org.walktalkmeditate.pilgrim.ui.home.scenery.TreeScenery
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimColors
import org.walktalkmeditate.pilgrim.ui.theme.pilgrimType
import org.walktalkmeditate.pilgrim.ui.theme.seasonal.SeasonalColorEngine
import org.walktalkmeditate.pilgrim.ui.util.CustomTabs
import org.walktalkmeditate.pilgrim.ui.util.PlayStore

/**
 * Material draws a glyph in 20 of its 24 units, so 17 dp shows the 14 pt
 * of ink iOS's link icons have (`AboutView.swift:289@7c200bf`).
 */
private val LINK_GLYPH_SIZE = 17.dp

/** Shows iOS's 10 pt tall chevron, moved out by its own blank edge to end at the margin. */
private val LINK_ARROW_SIZE = 20.dp
private val LINK_ARROW_INSET = 6.dp

/** The body's own 20.7 plus iOS's `lineSpacing(8)` (`AboutView.swift:373@7c200bf`). */
private val MOTTO_LINE_HEIGHT = 28.7.sp

@Composable
fun AboutScreen(
    onBack: () -> Unit,
    viewModel: AboutViewModel = hiltViewModel(),
) {
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val units by viewModel.distanceUnits.collectAsStateWithLifecycle()
    val iconVariant by viewModel.iconVariant.collectAsStateWithLifecycle()
    val activeGuideId = org.walktalkmeditate.pilgrim.data.voiceguide
        .LocalActiveVoiceGuideId.current
    var showIconDialog by androidx.compose.runtime.saveable
        .rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }

    PilgrimDetailScaffold(
        title = stringResource(R.string.about_title),
        onBack = onBack,
        backContentDescription = stringResource(R.string.about_back_content_description),
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
        ) {
            HeroSection(
                onLogoTap = {
                    viewModel.refreshIconVariant()
                    showIconDialog = true
                },
            )
            if (showIconDialog) {
                AppIconChoiceDialog(
                    currentVariant = iconVariant,
                    activeGuideId = activeGuideId,
                    onPick = {
                        viewModel.setIconVariant(it)
                        showIconDialog = false
                    },
                    onDismiss = { showIconDialog = false },
                )
            }
            SectionDivider()
            PillarsSection()
            SectionDivider()
            if (stats.hasWalks) {
                StatsWhisperSection(stats = stats, units = units)
                FootprintTrailSection()
                SectionDivider()
            }
            OpenSourceSection()
            SectionDivider()
            DataSourcesSection()
            SectionDivider()
            MottoSection()
            SeasonalVignetteSection()
            VersionSection()
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun HeroSection(onLogoTap: () -> Unit = {}) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 40.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        PilgrimLogo(
            size = 80.dp,
            breathing = true,
            modifier = Modifier.clickable(
                onClick = onLogoTap,
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ),
        )
        Text(
            text = stringResource(R.string.about_hero_title),
            style = pilgrimType.displayMedium.copy(fontStyle = FontStyle.Italic),
            color = pilgrimColors.ink,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.about_hero_body),
            style = pilgrimType.body,
            color = pilgrimColors.fog,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

@Composable
private fun PillarsSection() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.about_pillars_caption),
            style = pilgrimType.caption.copy(letterSpacing = 3.sp),
            color = pilgrimColors.stone,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        )
        PillarRow(
            icon = Icons.AutoMirrored.Filled.DirectionsWalk,
            tint = pilgrimColors.moss,
            title = stringResource(R.string.about_pillar_walk_title),
            description = stringResource(R.string.about_pillar_walk_description),
        )
        PillarRow(
            icon = Icons.Outlined.ChatBubbleOutline,
            tint = pilgrimColors.dawn,
            title = stringResource(R.string.about_pillar_talk_title),
            description = stringResource(R.string.about_pillar_talk_description),
        )
        PillarRow(
            icon = Icons.Filled.NightsStay,
            tint = pilgrimColors.stone,
            title = stringResource(R.string.about_pillar_meditate_title),
            description = stringResource(R.string.about_pillar_meditate_description),
        )
    }
}

@Composable
private fun PillarRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    description: String,
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp),
            )
        }
        Column(
            modifier = Modifier.padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = pilgrimType.heading,
                color = pilgrimColors.ink,
            )
            Text(
                text = description,
                style = pilgrimType.caption,
                color = pilgrimColors.fog,
            )
        }
    }
}

@Composable
private fun StatsWhisperSection(stats: AboutStats, units: UnitSystem) {
    var phase by rememberSaveable { mutableIntStateOf(0) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp)
            .clickable { phase = (phase + 1) % 3 },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AnimatedContent(
            targetState = phase,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "about-stats-value",
        ) { current ->
            Text(
                text = when (current) {
                    1 -> stats.walkCount.toString()
                    2 -> formatSinceDate(stats)
                    else -> formatDistance(stats.totalDistanceMeters, units)
                },
                style = pilgrimType.statValue,
                color = pilgrimColors.stone,
            )
        }
        AnimatedContent(
            targetState = phase,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "about-stats-label",
        ) { current ->
            Text(
                text = stringResource(
                    when (current) {
                        1 -> if (stats.walkCount == 1) {
                            R.string.about_stats_walk_taken
                        } else {
                            R.string.about_stats_walks_taken
                        }
                        2 -> R.string.about_stats_walking_since
                        else -> R.string.about_stats_walked_with
                    },
                ),
                style = pilgrimType.caption.copy(fontStyle = FontStyle.Italic),
                color = pilgrimColors.fog,
            )
        }
    }
}

@Composable
private fun FootprintTrailSection() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(4) { index ->
            val alpha = 0.08f + index * 0.04f
            val flipX = if (index % 2 == 0) 1f else -1f
            val rotation = if (index % 2 == 0) -10f else 10f
            val tintColor = pilgrimColors.stone.copy(alpha = alpha)
            Canvas(
                modifier = Modifier
                    .size(width = 12.dp, height = 18.dp)
                    .scale(scaleX = flipX, scaleY = 1f)
                    .rotate(rotation),
            ) {
                drawPath(
                    path = FootprintShape.path(size.width, size.height),
                    color = tintColor,
                )
            }
        }
    }
}

/**
 * iOS parity v1.6.0 — About section listing the third-party data
 * sources backing per-walk telemetry. iOS uses WeatherKit and
 * attributes Apple Weather; Android uses Open-Meteo (CC-BY 4.0) and
 * surfaces a link to their attribution terms. The Mapbox and
 * OpenStreetMap credits follow the weather row, as on iOS
 * (`AboutView.swift:306-363@7c200bf`).
 */
@Composable
internal fun DataSourcesSection() {
    val context = LocalContext.current
    LinkSection(header = stringResource(R.string.about_data_sources_header)) {
        Text(
            text = stringResource(R.string.about_data_sources_body),
            style = pilgrimType.body,
            color = pilgrimColors.ink,
        )
        OpenSourceLinkRow(
            icon = Icons.Filled.Public,
            label = stringResource(R.string.about_data_sources_weather_link),
            external = false,
            onClick = {
                CustomTabs.launch(
                    context,
                    Uri.parse("https://open-meteo.com/en/license"),
                )
            },
        )
        Text(
            text = stringResource(R.string.about_data_sources_maps_body),
            style = pilgrimType.body,
            color = pilgrimColors.ink,
        )
        OpenSourceLinkRow(
            icon = Icons.Outlined.Map,
            label = stringResource(R.string.about_data_sources_mapbox_link),
            external = false,
            onClick = {
                CustomTabs.launch(context, Uri.parse("https://www.mapbox.com/about/maps/"))
            },
        )
        OpenSourceLinkRow(
            icon = Icons.Outlined.Route,
            label = stringResource(R.string.about_data_sources_osm_link),
            external = false,
            onClick = {
                CustomTabs.launch(context, Uri.parse("https://www.openstreetmap.org/copyright"))
            },
        )
        Text(
            text = stringResource(R.string.about_data_sources_routes_body),
            style = pilgrimType.body,
            color = pilgrimColors.ink,
        )
        OpenSourceLinkRow(
            icon = Icons.Rounded.Signpost,
            label = stringResource(R.string.about_data_sources_routes_link),
            external = false,
            onClick = {
                CustomTabs.launch(
                    context,
                    Uri.parse("https://github.com/walktalkmeditate/open-pilgrimages"),
                )
            },
        )
        OpenSourceLinkRow(
            icon = Icons.Filled.Description,
            label = stringResource(R.string.about_data_sources_odbl_link),
            external = false,
            onClick = {
                CustomTabs.launch(
                    context,
                    Uri.parse("https://opendatacommons.org/licenses/odbl/1-0/"),
                )
            },
        )
    }
}

@Composable
private fun OpenSourceSection() {
    val context = LocalContext.current
    LinkSection(header = stringResource(R.string.about_open_source_header)) {
        Text(
            text = stringResource(R.string.about_open_source_body),
            style = pilgrimType.body,
            color = pilgrimColors.ink,
        )
        OpenSourceLinkRow(
            icon = Icons.Outlined.Language,
            label = stringResource(R.string.about_link_website),
            external = false,
            onClick = {
                CustomTabs.launch(context, Uri.parse("https://walktalkmeditate.org"))
            },
        )
        OpenSourceLinkRow(
            icon = Icons.Filled.Code,
            label = stringResource(R.string.about_link_github),
            external = false,
            onClick = {
                CustomTabs.launch(
                    context,
                    Uri.parse("https://github.com/walktalkmeditate/pilgrim-android"),
                )
            },
        )
        OpenSourceLinkRow(
            icon = Icons.Outlined.FavoriteBorder,
            label = stringResource(R.string.about_link_rate),
            external = true,
            onClick = { PlayStore.openListing(context) },
        )
    }
}

/**
 * Open Source and Data Sources share iOS's even spacing: 24 above and
 * below, 12 between the children (`AboutView.swift:237-363@7c200bf`).
 */
@Composable
private fun LinkSection(header: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = header,
            style = pilgrimType.caption.copy(letterSpacing = 2.sp),
            color = pilgrimColors.stone.copy(alpha = 0.6f),
        )
        content()
    }
}

@Composable
private fun OpenSourceLinkRow(
    icon: ImageVector,
    label: String,
    external: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = label, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(modifier = Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = pilgrimColors.stone,
                modifier = Modifier.size(LINK_GLYPH_SIZE),
            )
        }
        Text(
            text = label,
            style = pilgrimType.body,
            color = pilgrimColors.stone,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = if (external) {
                Icons.Filled.ArrowOutward
            } else {
                Icons.AutoMirrored.Filled.KeyboardArrowRight
            },
            contentDescription = null,
            tint = pilgrimColors.stone.copy(alpha = 0.3f),
            modifier = Modifier.offset(x = LINK_ARROW_INSET).size(LINK_ARROW_SIZE),
        )
    }
}

@Composable
private fun MottoSection() {
    Text(
        text = stringResource(R.string.about_motto),
        style = pilgrimType.body.copy(fontStyle = FontStyle.Italic, lineHeight = MOTTO_LINE_HEIGHT),
        color = pilgrimColors.stone,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp),
    )
}

@Composable
private fun SeasonalVignetteSection() {
    // Replace the static SeasonalTree mushroom with the animated
    // TreeScenery from the journal scenery pack — matches iOS About
    // page's bottom tree decoration.
    val nowMs = remember { System.currentTimeMillis() }
    val today = remember { LocalDate.now() }
    val tintColor = SeasonalColorEngine.applySeasonalShift(
        base = pilgrimColors.moss,
        intensity = SeasonalColorEngine.Intensity.Full,
        date = today,
        hemisphere = org.walktalkmeditate.pilgrim.ui.theme.seasonal.Hemisphere.Northern,
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Match journal scenery size range (20-36 dp). 32 dp reads as
        // a small accent decoration consistent with the journal dots
        // — too large reads as a hero element.
        Box(modifier = Modifier.size(32.dp)) {
            TreeScenery(
                sizeDp = 32.dp,
                tintColor = tintColor,
                walkDateMs = nowMs,
            )
        }
    }
}

@Composable
private fun VersionSection() {
    Text(
        text = BuildConfig.VERSION_NAME.removeSuffix("-debug"),
        style = pilgrimType.caption,
        color = pilgrimColors.fog.copy(alpha = 0.3f),
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 32.dp),
    )
}

@Composable
private fun SectionDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        Color.Transparent,
                        pilgrimColors.stone.copy(alpha = 0.2f),
                        Color.Transparent,
                    ),
                ),
            ),
    )
}

private fun formatDistance(meters: Double, units: UnitSystem): String {
    return when (units) {
        UnitSystem.Metric -> {
            if (meters >= 1_000) {
                String.format(Locale.US, "%.1f km", meters / 1_000)
            } else {
                String.format(Locale.US, "%.0f m", meters)
            }
        }
        UnitSystem.Imperial -> {
            val miles = meters / 1_609.344
            if (miles >= 1) {
                String.format(Locale.US, "%.1f mi", miles)
            } else {
                String.format(Locale.US, "%.0f ft", meters * 3.28084)
            }
        }
    }
}

private fun formatSinceDate(stats: AboutStats): String {
    val instant = stats.firstWalkInstant ?: return ""
    // Reviewer-flagged: `Locale.getDefault()` applies the device's
    // DecimalStyle to `yyyy`, producing non-ASCII digits on Arabic/
    // Persian/Hindi (e.g. ٢٠٢٥ instead of 2025). `Locale.ROOT` keeps
    // ASCII digits + English month names (acceptable since the app
    // is English-only per CLAUDE.md). Matches Stage 6-A/6-B precedent.
    val formatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ROOT)
    return formatter.format(instant.atZone(ZoneId.systemDefault()))
}

/**
 * iOS parity `AboutView.swift:63-90@v1.6.0` — confirmation dialog
 * surfaced on PilgrimLogo tap. iOS exposes these buttons (each hidden
 * when its variant is already current):
 *  - "Use as app icon" — only when voice guide enabled + selected pack
 *    has a matching themed icon AND that icon is NOT already current
 *  - "Use dark icon" — when current is NOT already Dark
 *  - "Use constellation icon" — UNCONDITIONAL (iOS offers it
 *    regardless of appearance mode), hidden only when already current
 *  - "Reset to default" — when current is NOT already Default
 *
 * Material 3 doesn't have a `confirmationDialog`-equivalent multi-button
 * stack; we use `AlertDialog` with a `Column` of `TextButton`s so the
 * conditional buttons can each be hidden independently.
 */
@Composable
private fun AppIconChoiceDialog(
    currentVariant: org.walktalkmeditate.pilgrim.data.launcher.IconVariant,
    activeGuideId: String?,
    onPick: (org.walktalkmeditate.pilgrim.data.launcher.IconVariant) -> Unit,
    onDismiss: () -> Unit,
) {
    val matchingGuideVariant = org.walktalkmeditate.pilgrim.data.launcher
        .IconVariant.forGuideId(activeGuideId)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.about_app_icon_title),
                style = pilgrimType.heading,
                color = pilgrimColors.ink,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (matchingGuideVariant != null &&
                    currentVariant != matchingGuideVariant
                ) {
                    androidx.compose.material3.TextButton(
                        onClick = { onPick(matchingGuideVariant) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.about_app_icon_use_guide))
                    }
                }
                if (currentVariant != org.walktalkmeditate.pilgrim.data.launcher
                        .IconVariant.Dark
                ) {
                    androidx.compose.material3.TextButton(
                        onClick = {
                            onPick(org.walktalkmeditate.pilgrim.data.launcher
                                .IconVariant.Dark)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.about_app_icon_use_dark))
                    }
                }
                if (currentVariant != org.walktalkmeditate.pilgrim.data.launcher
                        .IconVariant.Constellation
                ) {
                    androidx.compose.material3.TextButton(
                        onClick = {
                            onPick(org.walktalkmeditate.pilgrim.data.launcher
                                .IconVariant.Constellation)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.about_app_icon_use_constellation))
                    }
                }
                if (currentVariant != org.walktalkmeditate.pilgrim.data.launcher
                        .IconVariant.Default
                ) {
                    androidx.compose.material3.TextButton(
                        onClick = {
                            onPick(org.walktalkmeditate.pilgrim.data.launcher
                                .IconVariant.Default)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.about_app_icon_reset))
                    }
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.about_app_icon_cancel))
            }
        },
        containerColor = pilgrimColors.parchment,
        titleContentColor = pilgrimColors.ink,
        textContentColor = pilgrimColors.ink,
    )
}
