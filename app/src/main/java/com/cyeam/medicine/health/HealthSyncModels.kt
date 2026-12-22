package com.cyeam.medicine.health

import com.cyeam.medicine.data.ExerciseRecord

object HealthProviderId {
    const val HEALTH_CONNECT = "HEALTH_CONNECT"
    const val XIAOMI = "XIAOMI"
}

data class MedicationSyncRecord(
    val uuid: String,
    val name: String,
    val dosage: String,
    val takenAt: Long
)

sealed interface HealthSyncResult {
    data class Success(val remoteId: String?) : HealthSyncResult
    data class Retry(val message: String) : HealthSyncResult
    data class Blocked(val message: String) : HealthSyncResult
}

interface HealthSyncProvider {
    val id: String
    val supportsMedication: Boolean get() = false

    suspend fun upsertExercise(record: ExerciseRecord, remoteId: String?): HealthSyncResult

    suspend fun upsertMedication(record: MedicationSyncRecord): HealthSyncResult {
        return HealthSyncResult.Blocked("Medication records are not supported")
    }
}
