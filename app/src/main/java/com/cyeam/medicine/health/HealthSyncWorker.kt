package com.cyeam.medicine.health

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.cyeam.medicine.data.HealthSyncTask
import com.cyeam.medicine.data.MedicineDatabase

class HealthSyncWorker(
    appContext: Context,
    workerParameters: WorkerParameters
) : CoroutineWorker(appContext, workerParameters) {
    override suspend fun doWork(): Result {
        val database = MedicineDatabase.getDatabase(applicationContext)
        val taskDao = database.healthSyncTaskDao()
        val settings = HealthSyncSettings(applicationContext)
        val providers = listOf(HealthConnectProvider(applicationContext))
        var shouldRetry = false

        providers.forEach { provider ->
            if (!settings.isEnabled(provider.id)) return@forEach
            val tasks = taskDao.getByStatus(provider.id, HealthSyncTask.STATUS_PENDING)
            tasks.forEach { task ->
                val record = database.exerciseRecordDao().getByUuid(task.exerciseUuid)
                if (record == null) {
                    taskDao.updateState(
                        task.id, HealthSyncTask.STATUS_BLOCKED, null, task.attempts,
                        "Local exercise record is missing", System.currentTimeMillis()
                    )
                    return@forEach
                }

                val result = provider.upsertExercise(record, task.remoteId)
                val attempts = task.attempts + 1
                when (result) {
                    is HealthSyncResult.Success -> taskDao.updateState(
                        task.id, HealthSyncTask.STATUS_SYNCED, result.remoteId, attempts,
                        null, System.currentTimeMillis()
                    )
                    is HealthSyncResult.Blocked -> taskDao.updateState(
                        task.id, HealthSyncTask.STATUS_BLOCKED, task.remoteId, attempts,
                        result.message, System.currentTimeMillis()
                    )
                    is HealthSyncResult.Retry -> {
                        val failed = attempts >= MAX_ATTEMPTS || runAttemptCount >= MAX_WORKER_RUNS
                        taskDao.updateState(
                            task.id,
                            if (failed) HealthSyncTask.STATUS_FAILED else HealthSyncTask.STATUS_PENDING,
                            task.remoteId,
                            attempts,
                            result.message,
                            System.currentTimeMillis()
                        )
                        shouldRetry = shouldRetry || !failed
                    }
                }
            }
        }
        return if (shouldRetry) Result.retry() else Result.success()
    }

    companion object {
        private const val MAX_ATTEMPTS = 5
        private const val MAX_WORKER_RUNS = 5
    }
}
