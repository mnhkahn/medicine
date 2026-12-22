package com.cyeam.medicine.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "exercise_records",
    indices = [Index(value = ["uuid"], unique = true)]
)
data class ExerciseRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String = UUID.randomUUID().toString(),
    val medicineId: Int,
    val name: String,
    val startedAt: Long,
    val endedAt: Long,
    val activeDurationMs: Long,
    val difficulty: String,
    val repetitions: Int
)
