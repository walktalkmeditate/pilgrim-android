// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.celestial

/**
 * The sentences a [LightReading] is chosen from, word for word those of
 * iOS `LightReadingTemplates.swift:27-157@6b112a5`. Their order is part
 * of the contract: a walk's uuid picks by index, so a sentence moved is
 * another sentence on a walk already read.
 */
internal object LightReadingTemplates {
    val lunarEclipse: List<String> = listOf(
        "This walk happened during a total lunar eclipse. The moon turned red.",
        "A lunar eclipse was in progress. The moon moved through Earth's shadow while you walked.",
        "The moon was partially eclipsed during this walk. A piece of Earth's shadow crossed its face.",
        "This walk coincided with a lunar eclipse. The moon dimmed to copper.",
        "Earth stood between the sun and moon while you walked. A lunar eclipse was unfolding overhead.",
    )

    val supermoon: List<String> = listOf(
        "You walked under the {month} supermoon — the full moon at its closest to Earth this orbit.",
        "The moon was {distanceKm} km away when you walked. One of its closest passes of the year.",
        "This was a supermoon night. The moon hung {pct}% illuminated and nearer than usual.",
        "You walked under a supermoon in {month} {year}. The closest full moon in months.",
        "The moon was near perigee during this walk — {distanceKm} km out, pulling the tides a little stronger than most nights.",
    )

    val meteorShowerPeak: List<String> = listOf(
        "This walk coincided with the peak of the {showerName} — up to {zhr} meteors per hour on a clear night.",
        "The {showerName} meteor shower peaked around this walk. Earth was passing through a trail of comet debris.",
        "Your walk happened on the peak night of the {showerName}. Whether or not you looked up, the sky was busy.",
        "The {showerName} were at their peak. Up to {zhr} meteors per hour, if the sky was clear above you.",
        "This walk fell on the peak night of the {showerName} shower. The particles burning above were shed by a comet centuries ago.",
    )

    val fullMoon: List<String> = listOf(
        "The full moon watched over this walk — {pct}% illuminated.",
        "You walked under a full moon. The sky was bright enough to cast shadows.",
        "A nearly full moon lit this walk — {pct}% illuminated, bright enough to read by.",
        "The moon was {pct}% illuminated during this walk. Full enough to see the path clearly.",
        "You walked by the light of a full moon in {month}.",
    )

    val newMoon: List<String> = listOf(
        "This walk happened under the dark of the new moon. Stars at their clearest.",
        "No moon tonight. The sky belonged to the stars.",
        "The moon was new — absent from the sky, barely {pct}% illuminated. The dark was complete.",
        "A new moon night. The darkest the sky gets on a cloudless evening.",
        "You walked without the moon. It was new — lost in the sun's glare, invisible from Earth.",
    )

    val deepNight: List<String> = listOf(
        "You walked in astronomical night — the sun far enough below the horizon that no twilight remains.",
        "The sky was fully dark during this walk. No sun glow, no moon to speak of.",
        "This walk happened in the deep of the night, past all three layers of twilight.",
        "Astronomical night. The sun was more than 18 degrees below the horizon when you walked.",
        "You walked under a proper dark sky — sun well gone, moon absent. The kind of night astronomers wait for.",
    )

    val sunrisePool: List<String> = listOf(
        "Your walk began {N} {unit} before sunrise. The sun rose at {time}.",
        "The sun rose at {time}, just {N} {unit} after this walk started.",
        "You walked into sunrise. The sun cleared the horizon at {time}.",
    )

    val sunsetPool: List<String> = listOf(
        "The sun had set at {time}, {N} {unit} before this walk began.",
        "You walked out of sunset. The sun dropped below the horizon at {time}.",
        "This walk began {N} {unit} after the sun went down at {time}.",
    )

    val twilight: List<String> = listOf(
        "You walked through civil twilight — the blue hour between day and night.",
        "This walk happened in nautical twilight. The sun was well below the horizon but night had not fully fallen.",
        "You walked through astronomical twilight, the faintest blush of light before true darkness.",
        "The walk was in twilight — the sun below the horizon, the sky still holding color.",
        "Civil twilight. The light was dim but the sky still bright enough to navigate without a lamp.",
    )

    val goldenHour: List<String> = listOf(
        "Golden hour followed you the whole way.",
        "You walked in the last hour of warm light before the sun touched the horizon.",
        "This walk happened in the golden hour — the hour around sunrise when the light runs low and warm.",
        "The sun was close to the horizon during this walk. The light was long and amber.",
        "You walked in golden light. The sun was within an hour of rising or setting, casting long shadows.",
    )

    val moonPhase: List<String> = listOf(
        "You walked under a {phaseName} moon, {pct}% illuminated.",
        "The moon was {phaseName} during this walk — {pct}% lit.",
        "A {phaseName} moon was up when you walked. {pct}% of its face in sunlight.",
        "The moon was in its {phaseName} phase — {pct}% illuminated.",
        "You walked by {phaseName} moonlight. The moon showed {pct}% of its face.",
    )

    val daylight: List<String> = listOf(
        "You walked in the open light of {season}.",
        "A {timeOfDay} walk in {season}. The sun was your company.",
        "You walked beneath a quiet {season} sky.",
        "The sun was your company on this walk.",
        "A simple {timeOfDay} walk under a plain sky.",
        "You walked in the {timeOfDay} light.",
    )

    fun seasonal(marker: SeasonalMarker): String = when (marker) {
        SeasonalMarker.SpringEquinox ->
            "You walked on the spring equinox. The year is beginning its long turn toward warmth."
        SeasonalMarker.SummerSolstice ->
            "This walk happened on the summer solstice — the longest day of the year."
        SeasonalMarker.AutumnEquinox ->
            "You walked on the autumn equinox. The year tipping toward winter."
        SeasonalMarker.WinterSolstice ->
            "You walked on the winter solstice. The longest night of the year. Light begins to return tomorrow."
        SeasonalMarker.Imbolc ->
            "This walk fell on Imbolc — the old Celtic midpoint between winter solstice and spring. The light is coming back."
        SeasonalMarker.Beltane ->
            "You walked on Beltane. The old midpoint between spring and summer, when fires were lit on hillsides."
        SeasonalMarker.Lughnasadh ->
            "This walk happened on Lughnasadh — the beginning of the harvest season in the old calendar."
        SeasonalMarker.Samhain ->
            "You walked on Samhain. The midpoint between autumn equinox and winter solstice, the old year's end."
    }
}
