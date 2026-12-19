package com.cyeam.medicine.kegel

import com.cyeam.medicine.data.Converters
import com.cyeam.medicine.data.MedicineType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KegelProtocolTest {

    @Test
    fun standardTimeline_matchesMedicalPrescriptionExactly() {
        val timeline = KegelProtocol.buildTimeline(KegelDifficulty.STANDARD)

        assertEquals(50, timeline.notes.size)
        assertEquals(30, timeline.notes.count { it.type == KegelNoteType.SLOW })
        assertEquals(20, timeline.notes.count { it.type == KegelNoteType.FAST })
        assertEquals(4, timeline.restBands.size)
        assertEquals(348_000L, timeline.totalDurationMs)

        // 验证重提长条与轻提短块时长精确为 4:1
        val slowNote = timeline.notes.first { it.type == KegelNoteType.SLOW }
        val fastNote = timeline.notes.first { it.type == KegelNoteType.FAST }
        assertEquals(4_000L, slowNote.durationMs)
        assertEquals(1_000L, fastNote.durationMs)
    }

    @Test
    fun allDifficulties_haveValidCountsOrderingAndNoOverlaps() {
        val expectedTotals = mapOf(
            KegelDifficulty.BEGINNER to 318_000L,
            KegelDifficulty.STANDARD to 348_000L,
            KegelDifficulty.ADVANCED to 482_000L
        )

        for (difficulty in KegelDifficulty.values()) {
            val timeline = KegelProtocol.buildTimeline(difficulty)
            assertEquals(expectedTotals[difficulty], timeline.totalDurationMs)
            assertEquals(50, timeline.notes.size)
            assertEquals(30, timeline.notes.count { it.type == KegelNoteType.SLOW })
            assertEquals(20, timeline.notes.count { it.type == KegelNoteType.FAST })
            assertEquals(4, timeline.restBands.size)

            // 验证 5 组交错编排与每组 10 次
            for (setIndex in 1..5) {
                val setNotes = timeline.notes.filter { it.setIndex == setIndex }
                assertEquals(10, setNotes.size)
                val expectedType = KegelProtocol.SET_TYPES[setIndex - 1]
                assertTrue(setNotes.all { it.type == expectedType })
            }

            // 验证音符严格递增且无重叠
            for (i in 1 until timeline.notes.size) {
                val prev = timeline.notes[i - 1]
                val curr = timeline.notes[i]
                assertTrue("Note $i should not overlap previous note", curr.startMs > prev.endMs)
                assertEquals(prev.globalIndex + 1, curr.globalIndex)
            }

            // 验证休息带不与任何音符重叠且时长精确
            for (band in timeline.restBands) {
                assertEquals(difficulty.setRestMs, band.durationMs)
                assertTrue(timeline.notes.none { it.startMs < band.endMs && it.endMs > band.startMs })
            }

            // 第 50 枚音符结束后直接衔接 10s 收尾
            val lastNote = timeline.notes.last()
            assertEquals(timeline.cooldownStartMs, lastNote.endMs)
            assertEquals(KegelProtocol.COOLDOWN_DURATION_MS, timeline.totalDurationMs - lastNote.endMs)
        }
    }

    @Test
    fun evaluate_reportsAccuratePhasesAtKeyTimestamps() {
        val timeline = KegelProtocol.buildTimeline(KegelDifficulty.STANDARD)

        // 未开始
        val idle = timeline.evaluate(0L, isStarted = false)
        assertEquals(KegelPhase.IDLE, idle.phase)
        assertEquals(0, idle.completedReps)
        assertEquals(348_000L, idle.remainingTotalMs)

        // 准备期 (0..3000)
        val prep = timeline.evaluate(1_500L)
        assertEquals(KegelPhase.PREP, prep.phase)
        assertEquals(1_500L, prep.phaseRemainingMs)
        assertEquals(1, prep.currentSetIndex)

        // 第 1 组第 1 次慢肌重提 (3000..7000)
        val slow1 = timeline.evaluate(3_000L)
        assertEquals(KegelPhase.HOLD_SLOW, slow1.phase)
        assertNotNull(slow1.activeNote)
        assertEquals(1, slow1.activeNote?.globalIndex)
        assertEquals(0, slow1.completedReps)

        // 第 1 组第 1 次后放松 (7000..11000)
        val relax1 = timeline.evaluate(7_500L)
        assertEquals(KegelPhase.RELAX, relax1.phase)
        assertNull(relax1.activeNote)
        assertEquals(1, relax1.completedReps)
        assertEquals(2, relax1.nextNote?.globalIndex)

        // 第 1 组第 10 次结束于 3000 + 76000 = 79000，直接进入第 1 次组间休息 (79000..94000)
        val rest1 = timeline.evaluate(80_000L)
        assertEquals(KegelPhase.SET_REST, rest1.phase)
        assertEquals(10, rest1.completedReps)
        assertEquals(14_000L, rest1.phaseRemainingMs)
        assertEquals(11, rest1.nextNote?.globalIndex)

        // 第 2 组第 1 次快肌轻提 (94000..95000)
        val fast1 = timeline.evaluate(94_200L)
        assertEquals(KegelPhase.HOLD_FAST, fast1.phase)
        assertEquals(2, fast1.currentSetIndex)
        assertEquals(11, fast1.activeNote?.globalIndex)

        // 收尾阶段 (338000..348000)
        val cooldown = timeline.evaluate(340_000L)
        assertEquals(KegelPhase.COOLDOWN, cooldown.phase)
        assertEquals(50, cooldown.completedReps)
        assertEquals(8_000L, cooldown.phaseRemainingMs)

        // 完成
        val done = timeline.evaluate(348_000L)
        assertEquals(KegelPhase.COMPLETED, done.phase)
        assertEquals(50, done.completedReps)
        assertEquals(0L, done.remainingTotalMs)
    }

    @Test
    fun medicineTypeConverter_fallsBackSafelyOnUnknownValues() {
        val converters = Converters()
        assertEquals("KEGEL", converters.fromMedicineType(MedicineType.KEGEL))
        assertEquals(MedicineType.KEGEL, converters.toMedicineType("KEGEL"))
        assertEquals(MedicineType.MEDICINE, converters.toMedicineType("MEDICINE"))
        assertEquals(MedicineType.MEDICINE, converters.toMedicineType("UNKNOWN_VALUE"))
        assertEquals(MedicineType.MEDICINE, converters.toMedicineType(null))
    }
}
