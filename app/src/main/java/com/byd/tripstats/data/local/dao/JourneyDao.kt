package com.byd.tripstats.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.byd.tripstats.data.local.entity.JourneyEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface JourneyDao {
    /** Each slot's newest journey: what Trip 1 and Trip 2 show. */
    @Query("SELECT * FROM journeys WHERE id IN (SELECT MAX(id) FROM journeys GROUP BY slot)")
    fun observeLatestPerSlot(): Flow<List<JourneyEntity>>

    @Query("SELECT * FROM journeys WHERE slot = :slot ORDER BY id DESC LIMIT 1")
    suspend fun getLatest(slot: Int): JourneyEntity?

    @Query("SELECT * FROM journeys WHERE endTime IS NULL")
    suspend fun getRunning(): List<JourneyEntity>

    @Insert
    suspend fun insert(journey: JourneyEntity): Long

    @Update
    suspend fun update(journey: JourneyEntity)
}
