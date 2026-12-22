package com.cyeam.medicine.health

import android.content.Context
import com.cyeam.medicine.data.ExerciseRecord
import com.cyeam.medicine.data.HealthSyncTask
import com.cyeam.medicine.data.MedicineDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class HealthSyncManager(context: Context) {
    private val appContext = context.applicationContext
    private val database = MedicineDatabase.getDatabase(appContext)
    private val settings = HealthSyncSettings(appContext)

    suspend fun saveExercise(record: ExerciseRecord) = withContext(Dispatchers.IO) {
        database.exerciseRecordDao().insert(record)
        enqueue(record.uuid)
    }

    suspend fun enableProvider(provider: String) = withContext(Dispatchers.IO) {
        settings.setEnabled(provider, true)
        database.healthSyncTaskDao().resetProvider(
            provider,
            HealthSyncTask.STATUS_PENDING,
            HealthSyncTask.STATUS_SYNCED,
            System.currentTimeMillis()
        )
        database.exerciseRecordDao().getAll().forEach { enqueue(it.uuid) }
        HealthSyncScheduler.enqueue(appContext)
    }

    fun disableProvider(provider: String) {
        settings.setEnabled(provider, false)
    }

    private fun enqueue(exerciseUuid: String) {
        listOf(HealthProviderId.HEALTH_CONNECT, HealthProviderId.XIAOMI)
            .filter { settings.isEnabled(it) }
            .forEach { provider ->
                database.healthSyncTaskDao().insertIgnore(
                    HealthSyncTask(exerciseUuid = exerciseUuid, provider = provider)
                )
            }
        HealthSyncScheduler.enqueue(appContext)
    }
}
