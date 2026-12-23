package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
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

@Dao
interface DriveLogDao {
    @Query("SELECT * FROM drive_logs ORDER BY timestampMs DESC LIMIT 20")
    fun observeRecentLogs(): Flow<List<DriveLogEntity>>

    @Insert
    suspend fun insertLog(log: DriveLogEntity)

    @Query("DELETE FROM drive_logs")
    suspend fun clearAll()
}
