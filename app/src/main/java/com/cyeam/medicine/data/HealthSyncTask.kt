package com.cyeam.medicine.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "health_sync_tasks",
    indices = [Index(value = ["exerciseUuid", "provider"], unique = true)]
)
data class HealthSyncTask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val exerciseUuid: String,
    val provider: String,
    val remoteId: String? = null,
    val status: String = STATUS_PENDING,
    val attempts: Int = 0,
    val lastError: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val STATUS_PENDING = "PENDING"
        const val STATUS_SYNCED = "SYNCED"
        const val STATUS_BLOCKED = "BLOCKED"
        const val STATUS_FAILED = "FAILED"
    }
}
