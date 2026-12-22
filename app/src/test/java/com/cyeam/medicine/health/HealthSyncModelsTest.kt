package com.cyeam.medicine.health

import com.cyeam.medicine.data.ExerciseRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthSyncModelsTest {
    @Test
    fun exerciseRecordsHaveDistinctStableIds() {
        val first = exerciseRecord()
        val second = exerciseRecord()

        assertNotEquals(first.uuid, second.uuid)
        assertTrue(first.uuid.isNotBlank())
    }

    @Test
    fun providersDoNotSupportMedicationByDefault() = runBlocking {
        val provider = object : HealthSyncProvider {
            override val id = "test"
            override suspend fun upsertExercise(
                record: ExerciseRecord,
                remoteId: String?
            ): HealthSyncResult = HealthSyncResult.Success("remote")
        }

        val result = provider.upsertMedication(
            MedicationSyncRecord("local", "name", "dose", 1L)
        )

        assertFalse(provider.supportsMedication)
        assertTrue(result is HealthSyncResult.Blocked)
    }

    private fun exerciseRecord() = ExerciseRecord(
        medicineId = 1,
        name = "Kegel",
        startedAt = 1_000L,
        endedAt = 61_000L,
        activeDurationMs = 60_000L,
        difficulty = "STANDARD",
        repetitions = 50
    )
}
