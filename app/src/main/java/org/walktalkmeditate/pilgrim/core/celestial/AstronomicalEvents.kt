// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.celestial

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * The rare events a walk may fall on, 2026-2100: the tables and lookups of
 * iOS `AstronomicalEvents` (`AstronomicalEvents.swift:16-445@6b112a5`),
 * taken from it line by line. They are facts from published lists, so
 * nothing is computed: lunar eclipses from NASA's canon, supermoons from
 * Espenak's perigee tables, showers from the IMO's list of major ones.
 */
internal object AstronomicalEvents {

    enum class EclipseType { Penumbral, Partial, Total }

    /** [magnitude] is the umbral one, and 0 for a penumbral eclipse. */
    data class LunarEclipse(val epochSeconds: Long, val type: EclipseType, val magnitude: Double)

    data class Supermoon(val epochSeconds: Long, val distanceKm: Int)

    data class MeteorShower(val name: String, val peakMonth: Int, val peakDay: Int, val zhr: Int)

    /** The eclipse on the walker's own day, wherever in it either falls. */
    fun eclipseOn(instant: Instant, zone: ZoneId): LunarEclipse? {
        val day = instant.dayIn(zone)
        return lunarEclipses.firstOrNull { dayOf(it.epochSeconds, zone) == day }
    }

    /** The supermoon within three days of the walk, before or after. */
    fun supermoonNear(instant: Instant, zone: ZoneId): Supermoon? {
        val day = instant.dayIn(zone)
        return supermoons.firstOrNull { abs(ChronoUnit.DAYS.between(dayOf(it.epochSeconds, zone), day)) <= 3 }
    }

    /**
     * The shower whose yearly peak is within a day of the walk. No shower
     * here peaks within a day of a month's end, so the month must match.
     */
    fun meteorShowerOn(instant: Instant, zone: ZoneId): MeteorShower? {
        val day = instant.dayIn(zone)
        return meteorShowers.firstOrNull { it.peakMonth == day.monthValue && abs(day.dayOfMonth - it.peakDay) <= 1 }
    }

    private fun Instant.dayIn(zone: ZoneId): LocalDate = atZone(zone).toLocalDate()

    private fun dayOf(epochSeconds: Long, zone: ZoneId): LocalDate = Instant.ofEpochSecond(epochSeconds).dayIn(zone)

    val lunarEclipses: List<LunarEclipse> = listOf(
        LunarEclipse(1772537598L, EclipseType.Total, 1.151), // 2026-03-03T11:33:18Z
        LunarEclipse(1787890444L, EclipseType.Partial, 0.9299), // 2026-08-28T04:14:04Z
        LunarEclipse(1803165246L, EclipseType.Penumbral, 0.0), // 2027-02-20T23:14:06Z
        LunarEclipse(1815926649L, EclipseType.Penumbral, 0.0), // 2027-07-18T16:04:09Z
        LunarEclipse(1818486899L, EclipseType.Penumbral, 0.0), // 2027-08-17T07:14:59Z
        LunarEclipse(1831263253L, EclipseType.Partial, 0.0662), // 2028-01-12T04:14:13Z
        LunarEclipse(1846520457L, EclipseType.Partial, 0.3892), // 2028-07-06T18:20:57Z
        LunarEclipse(1861894395L, EclipseType.Total, 1.2463), // 2028-12-31T16:53:15Z
        LunarEclipse(1877138602L, EclipseType.Total, 1.8436), // 2029-06-26T03:23:22Z
        LunarEclipse(1892500992L, EclipseType.Total, 1.1174), // 2029-12-20T22:43:12Z
        LunarEclipse(1907778874L, EclipseType.Partial, 0.5025), // 2030-06-15T18:34:34Z
        LunarEclipse(1923085731L, EclipseType.Penumbral, 0.0), // 2030-12-09T22:28:51Z
        LunarEclipse(1935892322L, EclipseType.Penumbral, 0.0), // 2031-05-07T03:52:02Z
        LunarEclipse(1938426317L, EclipseType.Penumbral, 0.0), // 2031-06-05T11:45:17Z
        LunarEclipse(1951112805L, EclipseType.Penumbral, 0.0), // 2031-10-30T07:46:45Z
        LunarEclipse(1966518891L, EclipseType.Total, 1.1913), // 2032-04-25T15:14:51Z
        LunarEclipse(1981739020L, EclipseType.Total, 1.1028), // 2032-10-18T19:03:40Z
        LunarEclipse(1997118831L, EclipseType.Total, 1.0944), // 2033-04-14T19:13:51Z
        LunarEclipse(2012381783L, EclipseType.Total, 1.3497), // 2033-10-08T10:56:23Z
        LunarEclipse(2027704019L, EclipseType.Penumbral, 0.0), // 2034-04-03T19:06:59Z
        LunarEclipse(2043024457L, EclipseType.Partial, 0.0144), // 2034-09-28T02:47:37Z
        LunarEclipse(2055747972L, EclipseType.Penumbral, 0.0), // 2035-02-22T09:06:12Z
        LunarEclipse(2071098735L, EclipseType.Partial, 0.1037), // 2035-08-19T01:12:15Z
        LunarEclipse(2086380786L, EclipseType.Total, 1.2995), // 2036-02-11T22:13:06Z
        LunarEclipse(2101690352L, EclipseType.Total, 1.4544), // 2036-08-07T02:52:32Z
        LunarEclipse(2117023298L, EclipseType.Total, 1.2074), // 2037-01-31T14:01:38Z
        LunarEclipse(2132280593L, EclipseType.Partial, 0.8095), // 2037-07-27T04:09:53Z
        LunarEclipse(2147658592L, EclipseType.Penumbral, 0.0), // 2038-01-21T03:49:52Z
        LunarEclipse(2160355502L, EclipseType.Penumbral, 0.0), // 2038-06-17T02:45:02Z
        LunarEclipse(2162892956L, EclipseType.Penumbral, 0.0), // 2038-07-16T11:35:56Z
        LunarEclipse(2175702300L, EclipseType.Penumbral, 0.0), // 2038-12-11T17:45:00Z
        LunarEclipse(2190999265L, EclipseType.Partial, 0.8846), // 2039-06-06T18:54:25Z
        LunarEclipse(2206284988L, EclipseType.Partial, 0.9426), // 2039-11-30T16:56:28Z
        LunarEclipse(2221645582L, EclipseType.Total, 1.5348), // 2040-05-26T11:46:22Z
        LunarEclipse(2236878280L, EclipseType.Total, 1.3974), // 2040-11-18T19:04:40Z
        LunarEclipse(2252277783L, EclipseType.Partial, 0.0645), // 2041-05-16T00:43:03Z
        LunarEclipse(2267498105L, EclipseType.Partial, 0.1696), // 2041-11-08T04:35:05Z
        LunarEclipse(2280321011L, EclipseType.Penumbral, 0.0), // 2042-04-05T14:30:11Z
        LunarEclipse(2295600347L, EclipseType.Penumbral, 0.0), // 2042-09-29T10:45:47Z
        LunarEclipse(2310906724L, EclipseType.Total, 1.1142), // 2043-03-25T14:32:04Z
        LunarEclipse(2326240310L, EclipseType.Total, 1.2556), // 2043-09-19T01:51:50Z
        LunarEclipse(2341510713L, EclipseType.Total, 1.2031), // 2044-03-13T19:38:33Z
        LunarEclipse(2356860044L, EclipseType.Total, 1.0456), // 2044-09-07T11:20:44Z
        LunarEclipse(2372139806L, EclipseType.Penumbral, 0.0), // 2045-03-03T07:43:26Z
        LunarEclipse(2387454890L, EclipseType.Penumbral, 0.0), // 2045-08-27T13:54:50Z
        LunarEclipse(2400238957L, EclipseType.Partial, 0.0532), // 2046-01-22T13:02:37Z
        LunarEclipse(2415488765L, EclipseType.Partial, 0.2461), // 2046-07-18T01:06:05Z
        LunarEclipse(2430869174L, EclipseType.Total, 1.2341), // 2047-01-12T01:26:14Z
        LunarEclipse(2446108545L, EclipseType.Total, 1.7513), // 2047-07-07T10:35:45Z
        LunarEclipse(2461474435L, EclipseType.Total, 1.1280), // 2048-01-01T06:53:55Z
        LunarEclipse(2476749748L, EclipseType.Partial, 0.6388), // 2048-06-26T02:02:28Z
        LunarEclipse(2492058468L, EclipseType.Penumbral, 0.0), // 2048-12-20T06:27:48Z
        LunarEclipse(2504863599L, EclipseType.Penumbral, 0.0), // 2049-05-17T11:26:39Z
        LunarEclipse(2507397252L, EclipseType.Penumbral, 0.0), // 2049-06-15T19:14:12Z
        LunarEclipse(2520085931L, EclipseType.Penumbral, 0.0), // 2049-11-09T15:52:11Z
        LunarEclipse(2535489122L, EclipseType.Total, 1.0767), // 2050-05-06T22:32:02Z
        LunarEclipse(2550712907L, EclipseType.Total, 1.0538), // 2050-10-30T03:21:47Z
        LunarEclipse(2566088188L, EclipseType.Total, 1.2022), // 2051-04-26T02:16:28Z
        LunarEclipse(2581355510L, EclipseType.Total, 1.4118), // 2051-10-19T19:11:50Z
        LunarEclipse(2596673886L, EclipseType.Penumbral, 0.0), // 2052-04-14T02:18:06Z
        LunarEclipse(2611997158L, EclipseType.Partial, 0.0821), // 2052-10-08T10:45:58Z
        LunarEclipse(2624721730L, EclipseType.Penumbral, 0.0), // 2053-03-04T17:22:10Z
        LunarEclipse(2640067550L, EclipseType.Penumbral, 0.0), // 2053-08-29T08:05:50Z
        LunarEclipse(2655355887L, EclipseType.Total, 1.2769), // 2054-02-22T06:51:27Z
        LunarEclipse(2670657990L, EclipseType.Total, 1.3062), // 2054-08-18T09:26:30Z
        LunarEclipse(2685998777L, EclipseType.Total, 1.2246), // 2055-02-11T22:46:17Z
        LunarEclipse(2701248798L, EclipseType.Partial, 0.9594), // 2055-08-07T10:53:18Z
        LunarEclipse(2716633566L, EclipseType.Penumbral, 0.0), // 2056-02-01T12:26:06Z
        LunarEclipse(2729325789L, EclipseType.Penumbral, 0.0), // 2056-06-27T10:03:09Z
        LunarEclipse(2731862604L, EclipseType.Penumbral, 0.0), // 2056-07-26T18:43:24Z
        LunarEclipse(2744675336L, EclipseType.Penumbral, 0.0), // 2056-12-22T01:48:56Z
        LunarEclipse(2759970380L, EclipseType.Partial, 0.7555), // 2057-06-17T02:26:20Z
        LunarEclipse(2775257618L, EclipseType.Partial, 0.9181), // 2057-12-11T00:53:38Z
        LunarEclipse(2790616548L, EclipseType.Total, 1.6611), // 2058-06-06T19:15:48Z
        LunarEclipse(2805851778L, EclipseType.Total, 1.4260), // 2058-11-30T03:16:18Z
        LunarEclipse(2821247735L, EclipseType.Partial, 0.1829), // 2059-05-27T07:55:35Z
        LunarEclipse(2836472496L, EclipseType.Partial, 0.2079), // 2059-11-19T13:01:36Z
        LunarEclipse(2849290624L, EclipseType.Penumbral, 0.0), // 2060-04-15T21:37:04Z
        LunarEclipse(2864573612L, EclipseType.Penumbral, 0.0), // 2060-10-09T18:53:32Z
        LunarEclipse(2867112255L, EclipseType.Penumbral, 0.0), // 2060-11-08T04:04:15Z
        LunarEclipse(2879877245L, EclipseType.Total, 1.0341), // 2061-04-04T21:54:05Z
        LunarEclipse(2895212293L, EclipseType.Total, 1.1621), // 2061-09-29T09:38:13Z
        LunarEclipse(2910483230L, EclipseType.Total, 1.2695), // 2062-03-25T03:33:50Z
        LunarEclipse(2925830042L, EclipseType.Total, 1.1496), // 2062-09-18T18:34:02Z
        LunarEclipse(2941113949L, EclipseType.Partial, 0.0342), // 2063-03-14T16:05:49Z
        LunarEclipse(2956423272L, EclipseType.Penumbral, 0.0), // 2063-09-07T20:41:12Z
        LunarEclipse(2969214537L, EclipseType.Partial, 0.0377), // 2064-02-02T21:48:57Z
        LunarEclipse(2984457168L, EclipseType.Partial, 0.1038), // 2064-07-28T07:52:48Z
        LunarEclipse(2999843938L, EclipseType.Total, 1.2231), // 2065-01-22T09:58:58Z
        LunarEclipse(3015078520L, EclipseType.Total, 1.6121), // 2065-07-17T17:48:40Z
        LunarEclipse(3030447887L, EclipseType.Total, 1.1378), // 2066-01-11T15:04:47Z
        LunarEclipse(3045720629L, EclipseType.Partial, 0.7753), // 2066-07-07T09:30:29Z
        LunarEclipse(3061031410L, EclipseType.Penumbral, 0.0), // 2066-12-31T14:30:10Z
        LunarEclipse(3073834568L, EclipseType.Penumbral, 0.0), // 2067-05-28T18:56:08Z
        LunarEclipse(3076368066L, EclipseType.Penumbral, 0.0), // 2067-06-27T02:41:06Z
        LunarEclipse(3089059482L, EclipseType.Penumbral, 0.0), // 2067-11-21T00:04:42Z
        LunarEclipse(3104458937L, EclipseType.Partial, 0.9532), // 2068-05-17T05:42:17Z
        LunarEclipse(3119687220L, EclipseType.Total, 1.0149), // 2068-11-09T11:47:00Z
        LunarEclipse(3135056997L, EclipseType.Total, 1.3229), // 2069-05-06T09:09:57Z
        LunarEclipse(3150329706L, EclipseType.Total, 1.4616), // 2069-10-30T03:35:06Z
        LunarEclipse(3165643284L, EclipseType.Penumbral, 0.0), // 2070-04-25T09:21:24Z
        LunarEclipse(3180970272L, EclipseType.Partial, 0.1383), // 2070-10-19T18:51:12Z
        LunarEclipse(3193695069L, EclipseType.Penumbral, 0.0), // 2071-03-16T01:31:09Z
        LunarEclipse(3209036741L, EclipseType.Penumbral, 0.0), // 2071-09-09T15:05:41Z
        LunarEclipse(3224330587L, EclipseType.Total, 1.2441), // 2072-03-04T15:23:07Z
        LunarEclipse(3239625942L, EclipseType.Total, 1.1662), // 2072-08-28T16:05:42Z
        LunarEclipse(3254973893L, EclipseType.Total, 1.2503), // 2073-02-22T07:24:53Z
        LunarEclipse(3270217361L, EclipseType.Total, 1.1013), // 2073-08-17T17:42:41Z
        LunarEclipse(3285608158L, EclipseType.Penumbral, 0.0), // 2074-02-11T20:55:58Z
        LunarEclipse(3298296098L, EclipseType.Penumbral, 0.0), // 2074-07-08T17:21:38Z
        LunarEclipse(3300832563L, EclipseType.Penumbral, 0.0), // 2074-08-07T01:56:03Z
        LunarEclipse(3313648503L, EclipseType.Penumbral, 0.0), // 2075-01-02T09:55:03Z
        LunarEclipse(3328941335L, EclipseType.Partial, 0.6220), // 2075-06-28T09:55:35Z
        LunarEclipse(3344230555L, EclipseType.Partial, 0.9013), // 2075-12-22T08:55:55Z
        LunarEclipse(3359587187L, EclipseType.Total, 1.7943), // 2076-06-17T02:39:47Z
        LunarEclipse(3374825691L, EclipseType.Total, 1.4460), // 2076-12-10T11:34:51Z
        LunarEclipse(3390217192L, EclipseType.Partial, 0.3123), // 2077-06-06T14:59:52Z
        LunarEclipse(3405447353L, EclipseType.Partial, 0.2356), // 2077-11-29T21:35:53Z
        LunarEclipse(3418259744L, EclipseType.Penumbral, 0.0), // 2078-04-27T04:35:44Z
        LunarEclipse(3433547283L, EclipseType.Penumbral, 0.0), // 2078-10-21T03:08:03Z
        LunarEclipse(3436087204L, EclipseType.Penumbral, 0.0), // 2078-11-19T12:40:04Z
        LunarEclipse(3448847445L, EclipseType.Partial, 0.9451), // 2079-04-16T05:10:45Z
        LunarEclipse(3464184630L, EclipseType.Total, 1.0791), // 2079-10-10T17:30:30Z
        LunarEclipse(3479455418L, EclipseType.Total, 1.3460), // 2080-04-04T11:23:38Z
        LunarEclipse(3494800362L, EclipseType.Total, 1.2443), // 2080-09-29T01:52:42Z
        LunarEclipse(3510087721L, EclipseType.Partial, 0.0953), // 2081-03-25T00:22:01Z
        LunarEclipse(3525392126L, EclipseType.Penumbral, 0.0), // 2081-09-18T03:35:26Z
        LunarEclipse(3538189759L, EclipseType.Partial, 0.0134), // 2082-02-13T06:29:19Z
        LunarEclipse(3553426002L, EclipseType.Penumbral, 0.0), // 2082-08-08T14:46:42Z
        LunarEclipse(3568818406L, EclipseType.Total, 1.2052), // 2083-02-02T18:26:46Z
        LunarEclipse(3584048734L, EclipseType.Total, 1.4773), // 2083-07-29T01:05:34Z
        LunarEclipse(3599421180L, EclipseType.Total, 1.1513), // 2084-01-22T23:13:00Z
        LunarEclipse(3614691531L, EclipseType.Partial, 0.9119), // 2084-07-17T16:58:51Z
        LunarEclipse(3630004349L, EclipseType.Penumbral, 0.0), // 2085-01-10T22:32:29Z
        LunarEclipse(3642805056L, EclipseType.Penumbral, 0.0), // 2085-06-08T02:17:36Z
        LunarEclipse(3645338680L, EclipseType.Penumbral, 0.0), // 2085-07-07T10:04:40Z
        LunarEclipse(3658033535L, EclipseType.Penumbral, 0.0), // 2085-12-01T08:25:35Z
        LunarEclipse(3673428227L, EclipseType.Partial, 0.8180), // 2086-05-28T12:43:47Z
        LunarEclipse(3688661982L, EclipseType.Partial, 0.9865), // 2086-11-20T20:19:42Z
        LunarEclipse(3704025320L, EclipseType.Total, 1.4554), // 2087-05-17T15:55:20Z
        LunarEclipse(3719304333L, EclipseType.Total, 1.5006), // 2087-11-10T12:05:33Z
        LunarEclipse(3734612210L, EclipseType.Partial, 0.1019), // 2088-05-05T16:16:50Z
        LunarEclipse(3749943800L, EclipseType.Partial, 0.1831), // 2088-10-30T03:03:20Z
        LunarEclipse(3762668054L, EclipseType.Penumbral, 0.0), // 2089-03-26T09:34:14Z
        LunarEclipse(3778006277L, EclipseType.Penumbral, 0.0), // 2089-09-19T22:11:17Z
        LunarEclipse(3793304911L, EclipseType.Total, 1.2012), // 2090-03-15T23:48:31Z
        LunarEclipse(3808594349L, EclipseType.Total, 1.0377), // 2090-09-08T22:52:29Z
        LunarEclipse(3823948702L, EclipseType.Total, 1.2832), // 2091-03-05T15:58:22Z
        LunarEclipse(3839186305L, EclipseType.Total, 1.2351), // 2091-08-29T00:38:25Z
        LunarEclipse(3854582459L, EclipseType.Penumbral, 0.0), // 2092-02-23T05:20:59Z
        LunarEclipse(3869802839L, EclipseType.Penumbral, 0.0), // 2092-08-17T09:13:59Z
        LunarEclipse(3882621603L, EclipseType.Penumbral, 0.0), // 2093-01-12T18:00:03Z
        LunarEclipse(3897912258L, EclipseType.Partial, 0.4872), // 2093-07-08T17:24:18Z
        LunarEclipse(3913203606L, EclipseType.Partial, 0.8871), // 2094-01-01T17:00:06Z
        LunarEclipse(3928557717L, EclipseType.Total, 1.8234), // 2094-06-28T10:01:57Z
        LunarEclipse(3943799792L, EclipseType.Total, 1.4627), // 2094-12-21T19:56:32Z
        LunarEclipse(3959186411L, EclipseType.Partial, 0.4459), // 2095-06-17T22:00:11Z
        LunarEclipse(3974422502L, EclipseType.Partial, 0.2565), // 2095-12-11T06:15:02Z
        LunarEclipse(3987228282L, EclipseType.Penumbral, 0.0), // 2096-05-07T11:24:42Z
        LunarEclipse(4002521423L, EclipseType.Penumbral, 0.0), // 2096-10-31T11:30:23Z
        LunarEclipse(4005062542L, EclipseType.Penumbral, 0.0), // 2096-11-29T21:22:22Z
        LunarEclipse(4017817097L, EclipseType.Partial, 0.8420), // 2097-04-26T12:18:17Z
        LunarEclipse(4033157455L, EclipseType.Total, 1.0097), // 2097-10-21T01:30:55Z
        LunarEclipse(4048427088L, EclipseType.Total, 1.4369), // 2098-04-15T19:04:48Z
        LunarEclipse(4063771198L, EclipseType.Total, 1.3246), // 2098-10-10T09:19:58Z
        LunarEclipse(4079061056L, EclipseType.Partial, 0.1680), // 2099-04-05T08:30:56Z
        LunarEclipse(4094361398L, EclipseType.Penumbral, 0.0), // 2099-09-29T10:36:38Z
        LunarEclipse(4107164711L, EclipseType.Penumbral, 0.0), // 2100-02-24T15:05:11Z
        LunarEclipse(4122395098L, EclipseType.Penumbral, 0.0), // 2100-08-19T21:44:58Z
    )

    val supermoons: List<Supermoon> = listOf(
        Supermoon(1798075680L, 356_740), // 2026-12-24T01:28Z
        Supermoon(1800620220L, 357_644), // 2027-01-22T12:17Z
        Supermoon(1833807840L, 356_720), // 2028-02-10T15:04Z
        Supermoon(1836349560L, 358_074), // 2028-03-11T01:06Z
        Supermoon(1866993000L, 359_659), // 2029-02-28T17:10Z
        Supermoon(1869531960L, 356_683), // 2029-03-30T02:26Z
        Supermoon(1872067020L, 358_383), // 2029-04-28T10:37Z
        Supermoon(1902712800L, 359_654), // 2030-04-18T03:20Z
        Supermoon(1905247140L, 357_028), // 2030-05-17T11:19Z
        Supermoon(1907779260L, 358_779), // 2030-06-15T18:41Z
        Supermoon(1938427080L, 359_674), // 2031-06-05T11:58Z
        Supermoon(1940958060L, 357_018), // 2031-07-04T19:01Z
        Supermoon(1943487960L, 358_651), // 2031-08-03T01:46Z
        Supermoon(1974135060L, 359_511), // 2032-07-22T18:51Z
        Supermoon(1976665620L, 356_889), // 2032-08-21T01:47Z
        Supermoon(1979199000L, 358_652), // 2032-09-19T09:30Z
        Supermoon(2009845200L, 359_472), // 2033-09-09T02:20Z
        Supermoon(2012381880L, 356_827), // 2033-10-08T10:58Z
        Supermoon(2014921920L, 358_796), // 2033-11-06T20:32Z
        Supermoon(2045565720L, 358_884), // 2034-10-27T12:42Z
        Supermoon(2048106720L, 356_448), // 2034-11-25T22:32Z
        Supermoon(2050649640L, 358_941), // 2034-12-25T08:54Z
        Supermoon(2081291580L, 358_364), // 2035-12-15T00:33Z
        Supermoon(2083835760L, 356_531), // 2036-01-13T11:16Z
        Supermoon(2086380540L, 359_679), // 2036-02-11T22:09Z
        Supermoon(2117023440L, 358_080), // 2037-01-31T14:04Z
        Supermoon(2119566480L, 356_751), // 2037-03-02T00:28Z
        Supermoon(2152750140L, 357_776), // 2038-03-21T02:09Z
        Supermoon(2155286160L, 356_908), // 2038-04-19T10:36Z
        Supermoon(2188466400L, 357_983), // 2039-05-08T11:20Z
        Supermoon(2190998880L, 357_286), // 2039-06-06T18:48Z
        Supermoon(2224178340L, 357_992), // 2040-06-24T19:19Z
        Supermoon(2226708300L, 357_193), // 2040-07-24T02:05Z
        Supermoon(2259885840L, 357_825), // 2041-08-12T02:04Z
        Supermoon(2262417840L, 357_093), // 2041-09-10T09:24Z
        Supermoon(2295599640L, 357_726), // 2042-09-29T10:34Z
        Supermoon(2298138480L, 357_091), // 2042-10-28T19:48Z
        Supermoon(2331323520L, 357_170), // 2043-11-16T21:52Z
        Supermoon(2333865720L, 356_947), // 2043-12-16T08:02Z
        Supermoon(2367051600L, 356_920), // 2045-01-03T10:20Z
        Supermoon(2369595900L, 357_371), // 2045-02-01T21:05Z
        Supermoon(2402783040L, 356_890), // 2046-02-20T23:44Z
        Supermoon(2405323620L, 357_759), // 2046-03-22T09:27Z
        Supermoon(2438505300L, 356_843), // 2047-04-10T10:35Z
        Supermoon(2441039040L, 358_017), // 2047-05-09T18:24Z
        Supermoon(2474218620L, 357_158), // 2048-05-27T18:57Z
        Supermoon(2476750080L, 358_354), // 2048-06-26T02:08Z
        Supermoon(2509928940L, 357_102), // 2049-07-15T02:29Z
        Supermoon(2512459140L, 358_189), // 2049-08-13T09:19Z
        Supermoon(2545637460L, 356_936), // 2050-09-01T09:31Z
        Supermoon(2548171920L, 358_182), // 2050-09-30T17:32Z
        Supermoon(2578817460L, 359_997), // 2051-09-20T10:11Z
        Supermoon(2581355580L, 356_831), // 2051-10-19T19:13Z
        Supermoon(2583896760L, 358_326), // 2051-11-18T05:06Z
        Supermoon(2614540140L, 359_336), // 2052-11-06T21:09Z
        Supermoon(2617082280L, 356_429), // 2052-12-06T07:18Z
        Supermoon(2619625560L, 358_486), // 2053-01-04T17:46Z
        Supermoon(2650267380L, 358_788), // 2053-12-25T09:23Z
        Supermoon(2652811680L, 356_512), // 2054-01-23T20:08Z
        Supermoon(2655355620L, 359_205), // 2054-02-22T06:47Z
        Supermoon(2685998880L, 358_499), // 2055-02-11T22:48Z
        Supermoon(2688541020L, 356_709), // 2055-03-13T08:57Z
        Supermoon(2691079140L, 359_651), // 2055-04-11T17:59Z
        Supermoon(2721723900L, 358_205), // 2056-03-31T10:25Z
        Supermoon(2724258660L, 356_835), // 2056-04-29T18:31Z
        Supermoon(2726791080L, 359_933), // 2056-05-29T01:58Z
        Supermoon(2757438120L, 358_409), // 2057-05-18T19:02Z
        Supermoon(2759969940L, 357_166), // 2057-06-17T02:19Z
        Supermoon(2793149220L, 358_381), // 2058-07-06T02:47Z
        Supermoon(2795679480L, 357_027), // 2058-08-04T09:38Z
        Supermoon(2828857320L, 358_172), // 2059-08-23T09:42Z
        Supermoon(2831390340L, 356_901), // 2059-09-21T17:19Z
        Supermoon(2864572860L, 358_014), // 2060-10-09T18:41Z
        Supermoon(2867113080L, 356_875), // 2060-11-08T04:18Z
        Supermoon(2900298780L, 357_411), // 2061-11-27T06:33Z
        Supermoon(2902841580L, 356_731), // 2061-12-26T16:53Z
        Supermoon(2936027520L, 357_155), // 2063-01-14T19:12Z
        Supermoon(2938571340L, 357_149), // 2063-02-13T05:49Z
        Supermoon(2971757940L, 357_116), // 2064-03-03T08:19Z
        Supermoon(2974297200L, 357_492), // 2064-04-01T17:40Z
        Supermoon(3007478160L, 357_060), // 2065-04-20T18:36Z
        Supermoon(3010010760L, 357_701), // 2065-05-20T02:06Z
        Supermoon(3043189860L, 357_347), // 2066-06-08T02:31Z
        Supermoon(3045720900L, 357_985), // 2066-07-07T09:35Z
        Supermoon(3078899940L, 357_244), // 2067-07-26T09:59Z
        Supermoon(3081430620L, 357_783), // 2067-08-24T16:57Z
        Supermoon(3114609540L, 357_038), // 2068-09-11T17:19Z
        Supermoon(3117145200L, 357_770), // 2068-10-11T01:40Z
        Supermoon(3150329760L, 356_888), // 2069-10-30T03:36Z
        Supermoon(3152871960L, 357_913), // 2069-11-28T13:46Z
        Supermoon(3183514860L, 359_832), // 2070-11-18T05:41Z
        Supermoon(3186057960L, 356_466), // 2070-12-17T16:06Z
        Supermoon(3188601360L, 358_080), // 2071-01-16T02:36Z
        Supermoon(3219243180L, 359_264), // 2072-01-05T18:13Z
        Supermoon(3221787360L, 356_549), // 2072-02-04T04:56Z
        Supermoon(3224330280L, 358_773), // 2072-03-04T15:18Z
        Supermoon(3254974020L, 358_976), // 2073-02-22T07:27Z
        Supermoon(3257515080L, 356_722), // 2073-03-23T17:18Z
        Supermoon(3260051700L, 359_152), // 2073-04-22T01:55Z
        Supermoon(3290697060L, 358_695), // 2074-04-11T18:31Z
        Supermoon(3293230680L, 356_818), // 2074-05-11T02:18Z
        Supermoon(3295762080L, 359_375), // 2074-06-09T09:28Z
        Supermoon(3326409540L, 358_893), // 2075-05-30T02:39Z
        Supermoon(3328940820L, 357_104), // 2075-06-28T09:47Z
        Supermoon(3331472040L, 359_587), // 2075-07-27T16:54Z
        Supermoon(3362119920L, 358_826), // 2076-07-16T10:12Z
        Supermoon(3364650720L, 356_919), // 2076-08-14T17:12Z
        Supermoon(3367183140L, 359_382), // 2076-09-13T00:39Z
        Supermoon(3397829040L, 358_570), // 2077-09-02T17:24Z
        Supermoon(3400363260L, 356_765), // 2077-10-02T01:21Z
        Supermoon(3402902220L, 359_572), // 2077-10-31T10:37Z
        Supermoon(3433546500L, 358_350), // 2078-10-21T02:55Z
        Supermoon(3436087980L, 356_716), // 2078-11-19T12:53Z
        Supermoon(3438632100L, 359_943), // 2078-12-18T23:35Z
        Supermoon(3469274220L, 357_702), // 2079-12-08T15:17Z
        Supermoon(3471817500L, 356_570), // 2080-01-07T01:45Z
        Supermoon(3505003320L, 357_444), // 2081-01-25T04:02Z
        Supermoon(3507546480L, 356_979), // 2081-02-23T14:28Z
        Supermoon(3540732360L, 357_400), // 2082-03-14T16:46Z
        Supermoon(3543270360L, 357_275), // 2082-04-13T01:46Z
        Supermoon(3576450600L, 357_335), // 2083-05-02T02:30Z
        Supermoon(3578982180L, 357_437), // 2083-05-31T09:43Z
        Supermoon(3612160860L, 357_594), // 2084-06-18T10:01Z
        Supermoon(3614691720L, 357_671), // 2084-07-17T17:02Z
        Supermoon(3647871000L, 357_442), // 2085-08-05T17:30Z
        Supermoon(3650402520L, 357_437), // 2085-09-04T00:42Z
        Supermoon(3683582160L, 357_193), // 2086-09-23T01:16Z
        Supermoon(3686119020L, 357_417), // 2086-10-22T09:57Z
        Supermoon(3719304360L, 356_998), // 2087-11-10T12:06Z
        Supermoon(3721847520L, 357_557), // 2087-12-09T22:32Z
        Supermoon(3755033880L, 356_557), // 2088-12-28T00:58Z
        Supermoon(3757577160L, 357_727), // 2089-01-26T11:26Z
        Supermoon(3788219040L, 359_788), // 2090-01-16T03:04Z
        Supermoon(3790762800L, 356_642), // 2090-02-14T13:40Z
        Supermoon(3793304580L, 358_386), // 2090-03-15T23:43Z
        Supermoon(3823948800L, 359_508), // 2091-03-05T16:00Z
        Supermoon(3826488720L, 356_790), // 2091-04-04T01:32Z
        Supermoon(3829024020L, 358_699), // 2091-05-03T09:47Z
        Supermoon(3859669800L, 359_240), // 2092-04-22T02:30Z
        Supermoon(3862202460L, 356_856), // 2092-05-21T10:01Z
        Supermoon(3864733020L, 358_868), // 2092-06-19T16:57Z
        Supermoon(3895380600L, 359_433), // 2093-06-09T10:10Z
        Supermoon(3897911700L, 357_100), // 2093-07-08T17:15Z
        Supermoon(3900443040L, 359_037), // 2093-08-07T00:24Z
        Supermoon(3931090800L, 359_323), // 2094-07-27T17:40Z
        Supermoon(3933622380L, 356_868), // 2094-08-26T00:53Z
        Supermoon(3936155640L, 358_821), // 2094-09-24T08:34Z
        Supermoon(3966801120L, 359_015), // 2095-09-14T01:12Z
        Supermoon(3969336660L, 356_687), // 2095-10-13T09:31Z
        Supermoon(3971876760L, 359_027), // 2095-11-11T19:06Z
        Supermoon(4002520620L, 358_732), // 2096-10-31T11:17Z
        Supermoon(4005063300L, 356_614), // 2096-11-29T21:35Z
        Supermoon(4007607840L, 359_407), // 2096-12-29T08:24Z
        Supermoon(4038249900L, 358_044), // 2097-12-19T00:05Z
        Supermoon(4040793420L, 356_464), // 2098-01-17T10:37Z
        Supermoon(4043336460L, 359_873), // 2098-02-15T21:01Z
        Supermoon(4073979000L, 357_789), // 2099-02-05T12:50Z
        Supermoon(4076521260L, 356_861), // 2099-03-06T23:01Z
        Supermoon(4109706360L, 357_742), // 2100-03-26T01:06Z
        Supermoon(4112243100L, 357_109), // 2100-04-24T09:45Z
    )

    val meteorShowers: List<MeteorShower> = listOf(
        MeteorShower("Quadrantids", peakMonth = 1, peakDay = 3, zhr = 120),
        MeteorShower("Lyrids", peakMonth = 4, peakDay = 22, zhr = 18),
        MeteorShower("Eta Aquariids", peakMonth = 5, peakDay = 6, zhr = 50),
        MeteorShower("Perseids", peakMonth = 8, peakDay = 12, zhr = 100),
        MeteorShower("Orionids", peakMonth = 10, peakDay = 21, zhr = 20),
        MeteorShower("Leonids", peakMonth = 11, peakDay = 17, zhr = 15),
        MeteorShower("Geminids", peakMonth = 12, peakDay = 14, zhr = 150),
        MeteorShower("Ursids", peakMonth = 12, peakDay = 22, zhr = 10),
    )
}
