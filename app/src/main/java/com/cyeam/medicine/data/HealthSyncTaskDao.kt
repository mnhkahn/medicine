package com.cyeam.medicine.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface HealthSyncTaskDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun insertIgnore(task: HealthSyncTask): Long

    @Query("SELECT * FROM health_sync_tasks WHERE provider = :provider AND status = :status ORDER BY id ASC")
    fun getByStatus(provider: String, status: String): List<HealthSyncTask>

    @Query("SELECT COUNT(*) FROM health_sync_tasks WHERE status = :status")
    fun countByStatus(status: String): Int

    @Query(
        "UPDATE health_sync_tasks SET status = :status, remoteId = :remoteId, attempts = :attempts, " +
            "lastError = :error, updatedAt = :updatedAt WHERE id = :id"
    )
    fun updateState(
        id: Long,
        status: String,
        remoteId: String?,
        attempts: Int,
        error: String?,
        updatedAt: Long
    )

    @Query("UPDATE health_sync_tasks SET status = :status, lastError = NULL, updatedAt = :updatedAt WHERE provider = :provider AND status != :syncedStatus")
    fun resetProvider(provider: String, status: String, syncedStatus: String, updatedAt: Long)
}
