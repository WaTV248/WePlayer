package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ProviderDao {
    @Query("SELECT * FROM providers ORDER BY id ASC")
    fun observeAll(): Flow<List<ProviderEntity>>

    @Query("SELECT * FROM providers ORDER BY id ASC")
    suspend fun getAll(): List<ProviderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(provider: ProviderEntity): Long

    @Update
    suspend fun update(provider: ProviderEntity)

    @Query("DELETE FROM providers WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface ChannelDao {
    @Query(
        """
        SELECT c.* FROM channels c
        INNER JOIN providers p ON c.providerId = p.id
        WHERE p.isEnabled = 1
        ORDER BY p.id ASC, c.channelNumber ASC, c.name ASC
        """
    )
    fun observeEnabledChannels(): Flow<List<ChannelEntity>>

    @Query("SELECT * FROM channels WHERE isFavorite = 1")
    suspend fun getFavorites(): List<ChannelEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(channels: List<ChannelEntity>)

    @Query("DELETE FROM channels WHERE providerId = :providerId")
    suspend fun deleteByProvider(providerId: Long)

    @Query("UPDATE channels SET isFavorite = :isFavorite WHERE id = :channelId")
    suspend fun setFavorite(channelId: String, isFavorite: Boolean)

    @Query("UPDATE channels SET preferredDecoder = :decoder WHERE id = :channelId")
    suspend fun setPreferredDecoder(channelId: String, decoder: String?)
}

@Dao
interface EpgDao {
    @Query("SELECT * FROM epg_programs WHERE endTimeMs >= :sinceMs ORDER BY startTimeMs ASC")
    fun observeActivePrograms(sinceMs: Long): Flow<List<EpgProgramEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(programs: List<EpgProgramEntity>)

    @Query("DELETE FROM epg_programs WHERE endTimeMs < :olderThanMs")
    suspend fun pruneOld(olderThanMs: Long)

    @Query("DELETE FROM epg_programs")
    suspend fun clearAll()
}

@Dao
interface RecordingDao {
    @Query("SELECT * FROM recordings ORDER BY startedAtMs DESC")
    fun observeAll(): Flow<List<RecordingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(recording: RecordingEntity): Long

    @Query("DELETE FROM recordings WHERE id = :id")
    suspend fun deleteById(id: Long)
}
