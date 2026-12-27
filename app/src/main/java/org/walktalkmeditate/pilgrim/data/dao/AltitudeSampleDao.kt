// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import org.walktalkmeditate.pilgrim.data.entity.AltitudeSample

@Dao
interface AltitudeSampleDao {
    @Insert
    suspend fun insert(sample: AltitudeSample): Long

    @Insert
    suspend fun insertAll(samples: List<AltitudeSample>)

    /**
     * The walk's heights in time order. An imported walk carries them on
     * its route points alone, so a walk with no rows here reads those
     * (iOS reads every walk's heights from its route).
     */
    @Query(
        """
        SELECT id, uuid, walk_id, timestamp, altitude_meters, vertical_accuracy
        FROM altitude_samples WHERE walk_id = :walkId
        UNION ALL
        SELECT id, uuid, walk_id, timestamp, altitude_meters, vertical_accuracy
        FROM route_data_samples WHERE walk_id = :walkId AND altitude_meters IS NOT NULL
        AND NOT EXISTS (SELECT 1 FROM altitude_samples WHERE walk_id = :walkId)
        ORDER BY timestamp ASC, id ASC
        """,
    )
    suspend fun getForWalk(walkId: Long): List<AltitudeSample>

    /**
     * Cross-process Flow of altitude samples for [walkId]. Backs the
     * active walk screen's live ascent display: the `:tracker`
     * process inserts samples via [WalkEffect.PersistLocation];
     * multi-instance Room invalidation re-emits this flow in the UI
     * process so the stats sheet can recompute ascend on every new
     * sample.
     */
    @Query("SELECT * FROM altitude_samples WHERE walk_id = :walkId ORDER BY timestamp ASC")
    fun observeForWalk(walkId: Long): Flow<List<AltitudeSample>>
}
