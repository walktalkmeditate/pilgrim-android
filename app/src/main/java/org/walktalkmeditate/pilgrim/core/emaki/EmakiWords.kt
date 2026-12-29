// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.walktalkmeditate.pilgrim.core.threads.LunationCalendar
import org.walktalkmeditate.pilgrim.data.units.UnitSystem

/**
 * Everything the Emaki says, on screen and aloud. English only, as on iOS and
 * as the moon names themselves are.
 *
 * Ported from `Pilgrim/Models/Emaki/EmakiWords.swift:4-88@6b112a5`.
 */
internal object EmakiWords {
    fun name(moon: Int): String = LunationCalendar.moonName(LunationCalendar.lunation(moon))

    /** The month of its full moon, because the same names come back every year. */
    fun month(moon: Int): String = format("MMMM yyyy", LunationCalendar.lunation(moon).fullMoon)

    fun count(walks: Int): String = when (walks) {
        0 -> "no walks"
        1 -> "one walk"
        else -> "$walks walks"
    }

    fun day(date: Instant): String = format("EEEE, MMMM d", date)

    fun distance(km: Double, units: UnitSystem): String {
        val isMiles = units == UnitSystem.Imperial
        val length = if (isMiles) km / KM_PER_MILE else km
        // "0.0" would say that nobody walked.
        if (length < 0.1) return String.format(Locale.US, if (isMiles) "%.0f ft" else "%.0f m", length * (if (isMiles) 5280 else 1000))
        return String.format(Locale.US, if (isMiles) "%.1f mi" else "%.1f km", length)
    }

    /**
     * Such as "Beaver Moon. A night of lanterns. 21 walks. A lake you keep
     * returning to. An owl has come." iOS writes "Twenty-one", which TalkBack
     * says for the digits too.
     */
    fun description(composition: EmakiComposition): String {
        val month = composition.month
        val walks = month.walks.size + month.released.size
        val parts = buildList {
            add(name(month.id))
            add(if (month.rule == EmakiRule.NO_WALKS) "Bare paper and a moon" else scene(composition.scene))
            when (month.rule) {
                EmakiRule.ECLIPSE -> add("Gold on black, for the eclipse")
                EmakiRule.BLUE_MOON -> add("Painted all in blue, for the blue moon")
                EmakiRule.NO_WALKS, null -> Unit
            }
            add(count(walks).replaceFirstChar { it.uppercase(Locale.US) })
            if (month.hasReturningLake && composition.scene in SCENES_WITH_THE_LAKE) add("A lake you keep returning to")
            month.visitor?.let { add("${visitor(it)} has come") }
        }
        return parts.joinToString(". ", postfix = ".")
    }

    fun scene(scene: EmakiSceneKind): String = when (scene) {
        EmakiSceneKind.RANGE -> "A high range"
        EmakiSceneKind.LAKES -> "Lake country"
        EmakiSceneKind.RIVER -> "A river valley"
        EmakiSceneKind.LANTERNS -> "A night of lanterns"
        EmakiSceneKind.TREE -> "One great tree"
        EmakiSceneKind.STILL -> "Still water"
        EmakiSceneKind.REEDS -> "Reeds in wind"
        EmakiSceneKind.RAIN -> "A bridge in rain"
        EmakiSceneKind.SNOW -> "A snowfield"
        EmakiSceneKind.MEADOW -> "A flower meadow"
        EmakiSceneKind.GATES -> "An avenue of gates"
        EmakiSceneKind.FLOCK -> "A great flock"
    }

    fun visitor(visitor: EmakiVisitor): String = when (visitor) {
        EmakiVisitor.OWL -> "An owl"
        EmakiVisitor.HARE -> "A hare"
        EmakiVisitor.CRANE -> "A crane"
        EmakiVisitor.GOOSE -> "A wild goose"
        EmakiVisitor.GOAT -> "A mountain goat"
        EmakiVisitor.CROW -> "A crow"
        EmakiVisitor.FROG -> "A frog"
        EmakiVisitor.FOX -> "A fox"
        EmakiVisitor.KITE -> "A kite"
        EmakiVisitor.DRAGONFLY -> "A dragonfly"
        EmakiVisitor.DEER -> "A deer"
        EmakiVisitor.TURTLE -> "A turtle"
    }

    private const val KM_PER_MILE = 1.609344

    private val SCENES_WITH_THE_LAKE =
        setOf(EmakiSceneKind.LAKES, EmakiSceneKind.TREE, EmakiSceneKind.RANGE, EmakiSceneKind.FLOCK)

    private fun format(pattern: String, date: Instant): String =
        DateTimeFormatter.ofPattern(pattern, Locale.US).format(date.atZone(ZoneId.systemDefault()))
}
