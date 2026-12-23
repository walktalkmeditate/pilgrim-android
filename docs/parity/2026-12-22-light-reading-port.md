# Light Reading: port of the iOS card

- **iOS pin:** `6b112a5` (`Pilgrim/Models/LightReading/`, `Pilgrim/Models/Astrology/AstronomicalEvents.swift`, `SolarHorizon.swift`, `Pilgrim/Views/WalkLightReadingCard.swift`)
- **Android:** `core/celestial/LightReading.kt`, `LightReadingTemplates.kt`, `AstronomicalEvents.kt`, `SolarHorizon.kt`, `ui/walk/WalkLightReadingCard.kt`

## What was wrong

The two cards shared a name and a caption and nothing else. Android's showed a koan, the moon's phase, a planetary hour and the sun times. iOS's says one sentence about the sky the walk was made under. The parity ledger listed the iOS card as "koan/moon/celestial", so no audit saw it.

## What it is now

The first of these that is true of the walk is told, in one of its sentences:

| | Tier | When |
|---|---|---|
| 1 | Lunar eclipse | on the walker's own day |
| 2 | Supermoon | within three days |
| 3 | Seasonal marker | sun within 1.5° of a solstice, an equinox or a midpoint |
| 4 | Meteor shower | within a day of its yearly peak |
| 5, 6 | Full moon, new moon | lit 95% or more, 5% or less, with the sun down |
| 7 | Deep night | sun 18° down, moon lit 10% or less |
| 8 | Sunrise, sunset | begun within 30 minutes of either |
| 9 | Golden hour | sun within 6° of the horizon |
| 10 | Twilight | sun 6° to 18° down |
| 11 | Moon phase | sun down, or the walk's place unknown |
| 12 | Daylight | every other walk |

The walk's uuid picks the sentence, so a walk reads the same on both phones and forever. The order of the sentences is part of that.

The koans are gone from the app; nothing else used them. The etegami's moon came by way of the old card's data and now asks `MoonCalc` itself, with the same result.

## How it is held to iOS

`app/src/test/resources/light-reading/` holds 700 made-up walks read by iOS's own code, in seven time zones and in every tier, and the event tables as iOS has them. The tests compare tier, sentence and symbol word for word, and the tables entry by entry.

## Kept as iOS has it, though it is not quite right

These are the same on both phones. Each is better mended on both together.

- **Sunrise and sunset sentences don't ask which came first.** "Your walk began 20 minutes before sunrise" may be told of a walk begun 20 minutes after it.
- **The eclipse sentence doesn't know the eclipse.** One may say the moon turned red when the eclipse was penumbral, or was over before the walk, or on the far side of the Earth.
- **The sun's day is the UTC one**, so a walk at sunset in the Americas is compared with the next day's sunset and gets another tier.
- **Daylight's seasons are northern.** A walk in July in New Zealand is told of summer.
