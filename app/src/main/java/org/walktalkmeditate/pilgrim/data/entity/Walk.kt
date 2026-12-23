// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "walks",
    indices = [
        Index("start_timestamp"),
        Index("end_timestamp"),
        Index("uuid", unique = true),
    ],
)
data class Walk(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val uuid: String = UUID.randomUUID().toString(),
    @ColumnInfo(name = "start_timestamp")
    val startTimestamp: Long,
    @ColumnInfo(name = "end_timestamp")
    val endTimestamp: Long? = null,
    val intention: String? = null,
    val favicon: String? = null,
    val notes: String? = null,
    @ColumnInfo(name = "distance_meters")
    val distanceMeters: Double? = null,
    @ColumnInfo(name = "meditation_seconds")
    val meditationSeconds: Long? = null,
    @ColumnInfo(name = "weather_condition")
    val weatherCondition: String? = null,
    @ColumnInfo(name = "weather_temperature")
    val weatherTemperature: Double? = null,
    @ColumnInfo(name = "weather_humidity")
    val weatherHumidity: Double? = null,
    @ColumnInfo(name = "weather_wind_speed")
    val weatherWindSpeed: Double? = null,
    /**
     * iOS parity Walk.steps (`Walk.swift:122@db4196e`). Cumulative step
     * count for the walk, populated at finishWalk by [StepCounter] (diff
     * of [android.hardware.Sensor.TYPE_STEP_COUNTER] cumulative reading
     * between start + finish). Null when:
     *   - sensor unavailable on device
     *   - ACTIVITY_RECOGNITION permission denied
     *   - device rebooted mid-walk (cumulative count reset → negative diff)
     * Gate: WalkStatsRow renders the Steps mini-stat only when `steps > 0`
     * (iOS parity `if let steps = walk.steps, steps > 0`).
     */
    @ColumnInfo(name = "steps")
    val steps: Int? = null,
    /**
     * What an imported walk's seal was drawn from on the phone that recorded
     * it. The import keeps whole milliseconds and measures the distance
     * again, so the rows can't give these numbers back. Null for a walk
     * recorded here, whose rows can.
     */
    @Embedded(prefix = "seal_")
    val sealNumbers: SealNumbers? = null,
)
