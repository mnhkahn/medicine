package com.cyeam.medicine.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface ExerciseRecordDao {
    @Insert
    fun insert(record: ExerciseRecord): Long

    @Query("SELECT * FROM exercise_records WHERE uuid = :uuid LIMIT 1")
    fun getByUuid(uuid: String): ExerciseRecord?

    @Query("SELECT * FROM exercise_records ORDER BY startedAt ASC")
    fun getAll(): List<ExerciseRecord>
}
