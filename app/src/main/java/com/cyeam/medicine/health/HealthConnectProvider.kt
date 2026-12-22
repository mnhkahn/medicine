package com.cyeam.medicine.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import com.cyeam.medicine.data.ExerciseRecord
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset

class HealthConnectProvider(private val context: Context) : HealthSyncProvider {
    override val id: String = HealthProviderId.HEALTH_CONNECT

    private val client: HealthConnectClient?
        get() = if (isAvailable(context)) HealthConnectClient.getOrCreate(context) else null

    override suspend fun upsertExercise(record: ExerciseRecord, remoteId: String?): HealthSyncResult {
        val healthClient = client ?: return HealthSyncResult.Blocked("Health Connect is unavailable")
        if (remoteId != null) return HealthSyncResult.Success(remoteId)
        if (!healthClient.permissionController.getGrantedPermissions().containsAll(PERMISSIONS)) {
            return HealthSyncResult.Blocked("Exercise write permission was not granted")
        }

        val start = Instant.ofEpochMilli(record.startedAt)
        val end = Instant.ofEpochMilli(record.endedAt)
        val zone = ZoneOffset.systemDefault()
        val metadata = Metadata.activelyRecorded(
            device = Device(type = Device.TYPE_PHONE),
            clientRecordId = record.uuid
        )
        val session = ExerciseSessionRecord(
            startTime = start,
            startZoneOffset = zone.rules.getOffset(start),
            endTime = end,
            endZoneOffset = zone.rules.getOffset(end),
            exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS,
            title = record.name,
            notes = "Kegel · ${record.difficulty} · ${record.repetitions} repetitions",
            metadata = metadata
        )

        return try {
            val response = healthClient.insertRecords(listOf(session))
            HealthSyncResult.Success(response.recordIdsList.firstOrNull())
        } catch (e: SecurityException) {
            HealthSyncResult.Blocked(e.message ?: "Exercise write permission was revoked")
        } catch (e: IOException) {
            HealthSyncResult.Retry(e.message ?: "Health Connect I/O error")
        } catch (e: IllegalArgumentException) {
            HealthSyncResult.Blocked(e.message ?: "Invalid exercise record")
        } catch (e: Exception) {
            HealthSyncResult.Retry(e.message ?: "Health Connect write failed")
        }
    }

    companion object {
        val PERMISSIONS = setOf(
            HealthPermission.getWritePermission(ExerciseSessionRecord::class)
        )

        fun isAvailable(context: Context): Boolean {
            return HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
        }

        suspend fun hasPermissions(context: Context): Boolean {
            if (!isAvailable(context)) return false
            return HealthConnectClient.getOrCreate(context)
                .permissionController.getGrantedPermissions().containsAll(PERMISSIONS)
        }
    }
}
