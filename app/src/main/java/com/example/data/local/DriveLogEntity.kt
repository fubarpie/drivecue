package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "drive_logs")
data class DriveLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val triggerSource: String,
    val categoryName: String,
    val appLabel: String,
    val chosenTitle: String,
    val wasSuccessful: Boolean,
    val isTestMode: Boolean = false
)

/**
 * Remembers previously selected items (Plexamp mixes/playlists/radios, AntennaPod shows,
 * Absorb books) so DriveCue can surface smart personalized suggestions without folder navigation.
 */
@Entity(tableName = "media_history", primaryKeys = ["packageName", "mediaId"])
data class MediaHistoryEntity(
    val packageName: String,
    val mediaId: String,
    val categoryName: String,
    val appLabel: String,
    val title: String,
    val subtitle: String?,
    val isBrowsable: Boolean,
    val isPlayable: Boolean,
    val playCount: Int,
    val lastPlayedMs: Long
)

@Dao
interface DriveLogDao {
    @Query("SELECT * FROM drive_logs ORDER BY timestampMs DESC LIMIT 20")
    fun observeRecentLogs(): Flow<List<DriveLogEntity>>

    @Insert
    suspend fun insertLog(log: DriveLogEntity)

    @Query("DELETE FROM drive_logs")
    suspend fun clearAll()
}

@Dao
interface MediaHistoryDao {
    @Query(
        "SELECT * FROM media_history WHERE categoryName = :categoryName " +
            "ORDER BY (playCount * 1.5) DESC, lastPlayedMs DESC LIMIT 12"
    )
    suspend fun getTopForCategory(categoryName: String): List<MediaHistoryEntity>

    @Query("SELECT * FROM media_history ORDER BY lastPlayedMs DESC LIMIT 20")
    fun observeAll(): Flow<List<MediaHistoryEntity>>

    @Query("SELECT * FROM media_history ORDER BY lastPlayedMs DESC LIMIT 25")
    suspend fun getAllRecent(): List<MediaHistoryEntity>

    @Query("SELECT * FROM media_history WHERE packageName = :packageName AND mediaId = :mediaId LIMIT 1")
    suspend fun find(packageName: String, mediaId: String): MediaHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: MediaHistoryEntity)

    @Query("DELETE FROM media_history")
    suspend fun clearAll()
}
