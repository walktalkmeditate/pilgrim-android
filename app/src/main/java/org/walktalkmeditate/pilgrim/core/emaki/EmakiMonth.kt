// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal enum class EmakiSceneKind {
    @SerialName("range") RANGE,
    @SerialName("lakes") LAKES,
    @SerialName("river") RIVER,
    @SerialName("lanterns") LANTERNS,
    @SerialName("tree") TREE,
    @SerialName("still") STILL,
    @SerialName("reeds") REEDS,
    @SerialName("rain") RAIN,
    @SerialName("snow") SNOW,
    @SerialName("meadow") MEADOW,
    @SerialName("gates") GATES,
    @SerialName("flock") FLOCK,
}

@Serializable
internal enum class EmakiVisitor {
    @SerialName("owl") OWL,
    @SerialName("hare") HARE,
    @SerialName("crane") CRANE,
    @SerialName("goose") GOOSE,
    @SerialName("goat") GOAT,
    @SerialName("crow") CROW,
    @SerialName("frog") FROG,
    @SerialName("fox") FOX,
    @SerialName("kite") KITE,
    @SerialName("dragonfly") DRAGONFLY,
    @SerialName("deer") DEER,
    @SerialName("turtle") TURTLE,
}

@Serializable
internal enum class EmakiRule {
    @SerialName("eclipse") ECLIPSE,
    @SerialName("blueMoon") BLUE_MOON,
    @SerialName("noWalks") NO_WALKS,
}

@Serializable
internal enum class EmakiMark {
    @SerialName("transformative") TRANSFORMATIVE,
    @SerialName("peaceful") PEACEFUL,
    @SerialName("extraordinary") EXTRAORDINARY,
}

@Serializable
internal enum class EmakiElement {
    @SerialName("fire") FIRE,
    @SerialName("earth") EARTH,
    @SerialName("air") AIR,
    @SerialName("water") WATER,
}

@Serializable
internal enum class EmakiWeather {
    @SerialName("clear") CLEAR,
    @SerialName("overcast") OVERCAST,
    @SerialName("rain") RAIN,
    @SerialName("snow") SNOW,
    @SerialName("wind") WIND,
}

@Serializable
internal enum class EmakiSign {
    @SerialName("aries") ARIES,
    @SerialName("taurus") TAURUS,
    @SerialName("gemini") GEMINI,
    @SerialName("cancer") CANCER,
    @SerialName("leo") LEO,
    @SerialName("virgo") VIRGO,
    @SerialName("libra") LIBRA,
    @SerialName("scorpio") SCORPIO,
    @SerialName("sagittarius") SAGITTARIUS,
    @SerialName("capricorn") CAPRICORN,
    @SerialName("aquarius") AQUARIUS,
    @SerialName("pisces") PISCES,
}

@Serializable
internal enum class EmakiTree {
    @SerialName("bare") BARE,
    @SerialName("broad") BROAD,
    @SerialName("pine") PINE,
    @SerialName("willow") WILLOW,
    @SerialName("ginkgo") GINKGO,
}

/**
 * Everything one painting is made from. Plain values: no database rows, no
 * dates, no coordinates that could be placed on a map.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiMonth.swift:24-129@6b112a5`.
 *
 * @property id lunation index. Seeds every stream of chance in the painting.
 * @property visits visits so far to the place walked most.
 * @property returningWalk the walk whose water that place is.
 * @property visitorWalk the walk the visitor came for.
 * @property tree the great tree. Null leaves it to the brush, which may choose
 * another when the month's walks change.
 * @property seats how many walks the moon was finished with, so that one
 * archived since leaves its seat empty and the others where they are. Null
 * counts the walks that are here.
 * @property places the same for places.
 */
@Serializable
internal data class EmakiMonth(
    val id: Int,
    val dayOfYear: Double,
    val sunElevation: Double,
    val temperature: Double,
    val humidity: Double,
    val visits: Int,
    val returningWalk: Int? = null,
    val rule: EmakiRule? = null,
    val visitor: EmakiVisitor? = null,
    val visitorWalk: Int? = null,
    val meteors: Boolean,
    val supermoon: Boolean,
    val winterSolstice: Boolean,
    val turningPigment: List<Double>? = null,
    val element: EmakiElement? = null,
    val sign: EmakiSign? = null,
    val tree: EmakiTree? = null,
    val walks: List<Walk>,
    val released: List<Released>,
    val seats: Int? = null,
    val places: Int? = null,
) {
    /**
     * @property index position in [walks].
     * @property photos two colors for each photo, as 0...255 RGB.
     * @property dwell 161 values around 1: how long the walker lingered at each step along the route.
     * @property route shape only, already turned to its long axis. Empty when it was too short to draw.
     * @property profile 65 heights from 0 to 1, or null without altitude.
     * @property place walks with the same number were in the same place and share one lake. Null shares with nobody.
     * @property seat position among the walks the moon was finished with. Null is the same as [index].
     */
    @Serializable
    data class Walk(
        val index: Int,
        val km: Double,
        val climb: Double,
        val sitMinutes: Double,
        val talkMinutes: Double,
        val photos: List<List<List<Double>>>,
        val condition: EmakiWeather,
        val windSpeed: Double,
        val sunElevation: Double,
        val dwell: List<Double>,
        val route: List<List<Double>>,
        val profile: List<Double>? = null,
        val mark: EmakiMark? = null,
        val seekArrivals: Int,
        val honorArrival: Boolean,
        val waypoints: Int,
        val place: Int? = null,
        val seat: Int? = null,
    ) {
        /** Comes back to where it began and goes around something. Out and back along one road does not. */
        val isLoop: Boolean get() = isLoop(route)

        internal val isPaintable: Boolean
            get() {
                val numbers = listOf(km, climb, sitMinutes, talkMinutes, windSpeed, sunElevation) + dwell + profile.orEmpty()
                return numbers.all(Double::isFinite) && talkMinutes >= 0 && index in 0 until Short.MAX_VALUE &&
                    route.all { it.size == 2 && it.all(Double::isFinite) } &&
                    photos.all { photo -> photo.all { it.size == 3 && it.all(Double::isFinite) } }
            }

        /** Lakes take longer with every point, and more than this no longer shows. */
        internal fun shortened(): Walk {
            if (route.size <= LONGEST_ROUTE) return this
            val steps = LONGEST_ROUTE - 1
            return copy(route = (0..steps).map { route[(it.toLong() * (route.size - 1) / steps).toInt()] })
        }

        companion object {
            const val LONGEST_ROUTE = 181

            fun isLoop(route: List<List<Double>>): Boolean {
                val first = route.firstOrNull() ?: return false
                val last = route.last()
                val across = route.maxOf { it[0] } - route.minOf { it[0] }
                val down = route.maxOf { it[1] } - route.minOf { it[1] }
                val page = across * down
                if (page <= 0) return false
                val gap = hypot(last[0] - first[0], last[1] - first[1]) / max(across, down)
                var twiceInside = 0.0
                for (index in route.indices) {
                    val a = route[index]
                    val b = route[(index + 1) % route.size]
                    twiceInside += a[0] * b[1] - b[0] * a[1]
                }
                return gap < 0.35 && abs(twiceInside) / 2 / page > 0.12
            }
        }
    }

    @Serializable
    data class Released(val km: Double, val sunElevation: Double)

    val seatCount: Int get() = max(seats ?: 0, walks.size)

    /** Whether some place has been walked often enough for its water to grow. */
    val hasReturningLake: Boolean get() = visits >= 3 && returningWalk != null

    /** This month made ready for the painter, or null when a value in it cannot be painted. */
    fun prepared(): EmakiMonth? {
        val numbers = listOf(dayOfYear, sunElevation, temperature, humidity) + turningPigment.orEmpty() +
            released.flatMap { listOf(it.km, it.sunElevation) }
        val isPaintable = numbers.all(Double::isFinite) && (turningPigment == null || turningPigment.size == 3) &&
            abs(id.toLong()) < 1_000_000_000 && released.size < Short.MAX_VALUE && walks.all { it.isPaintable }
        return if (isPaintable) copy(walks = walks.map { it.shortened() }) else null
    }
}

@Serializable
internal data class EmakiComposition(val scene: EmakiSceneKind, val month: EmakiMonth)
