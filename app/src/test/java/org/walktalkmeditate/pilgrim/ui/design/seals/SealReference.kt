// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.ui.design.seals

import androidx.compose.ui.graphics.Color
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Seals worked out by iOS's own code (`SealHashComputer`, `SealGeometry`,
 * `SealRenderer`, `SeededRNG` with the writing fix) from made-up walks:
 * numbers in `seal-reference.json`, pictures in `ref-<name>.png` (512 px,
 * on [PAPER]).
 */
@Serializable
internal data class SealReference(
    val cases: List<Case>,
    val trickyPoints: List<List<Double>>,
    val trickyText: List<List<String>>,
    val numberInputs: List<Double>,
    val numbers: List<String>,
) {
    @Serializable
    data class Case(
        val name: String,
        val route: List<List<Double>>,
        val altitudes: List<Double>,
        val distance: Double,
        val active: Double,
        val meditate: Double,
        val talk: Double,
        val start: String,
        val hash: String,
        val weather: String?,
        val season: String,
        val timeOfDay: String,
        val rotation: Double,
        val random: List<Double>,
        val rings: List<List<Double>>,
        val lines: List<List<Double>>,
        val arcs: List<List<Double>>,
        val dots: List<List<Double>>,
    ) {
        val points get() = route.map { SealRoutePoint(it[0], it[1]) }
        val startMillis get() = Instant.parse(start).toEpochMilli()

        val ink
            get() = when (name) {
                "a" -> Color(0xFFA0634B)
                "b" -> Color(0xFF6B8E8E)
                "c" -> Color(0xFF4B5A78)
                else -> Color(0xFF8B7355)
            }

        fun hashed() = sealHash(points, distance, active, meditate, talk, startMillis)

        fun geometry() = sealGeometry(hash, meditate / active, talk / active)

        fun spec() = SealSpec(
            uuid = name,
            startMillis = startMillis,
            distanceMeters = distance,
            durationSeconds = active,
            displayDistance = sealDecimal(distance / 1000, 1),
            unitLabel = "KM",
            ink = ink,
            watermark = SealWatermark.of(points, null),
            hash = hash,
            meditateRatio = meditate / active,
            talkRatio = talk / active,
            elevation = SealElevation.of(altitudes, geometry()),
            weather = weather,
            writing = SealWriting.of(startMillis, latitude = points.first().latitude, zone = ZoneOffset.UTC),
        )
    }

    companion object {
        val PAPER = Color(0.96f, 0.94f, 0.9f)

        fun load(): SealReference = Json.decodeFromString(
            requireNotNull(SealReference::class.java.getResource("/seal/seal-reference.json")).readText(),
        )
    }
}
