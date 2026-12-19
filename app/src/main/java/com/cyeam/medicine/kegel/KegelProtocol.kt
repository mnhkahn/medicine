package com.cyeam.medicine.kegel

/**
 * 医学专家确认的科学提肛训练难度档位。
 * 5 组 × 10 次 = 50 次，慢肌（重提）30 次 + 快肌（轻快提）20 次交错编排。
 */
enum class KegelDifficulty(
    val slowHoldMs: Long,
    val slowRelaxMs: Long,
    val fastHoldMs: Long,
    val fastRelaxMs: Long,
    val setRestMs: Long
) {
    BEGINNER(
        slowHoldMs = 3_000L,
        slowRelaxMs = 4_000L,
        fastHoldMs = 1_000L,
        fastRelaxMs = 1_500L,
        setRestMs = 15_000L
    ),
    STANDARD(
        slowHoldMs = 4_000L,
        slowRelaxMs = 4_000L,
        fastHoldMs = 1_000L,
        fastRelaxMs = 1_500L,
        setRestMs = 15_000L
    ),
    ADVANCED(
        slowHoldMs = 6_000L,
        slowRelaxMs = 6_000L,
        fastHoldMs = 1_000L,
        fastRelaxMs = 1_500L,
        setRestMs = 20_000L
    )
}

enum class KegelNoteType {
    SLOW, // 慢肌持久收缩（重提长条）
    FAST  // 快肌快速收缩（轻快提短块）
}

enum class KegelPhase {
    IDLE,
    PREP,
    HOLD_SLOW,
    HOLD_FAST,
    RELAX,
    SET_REST,
    COOLDOWN,
    COMPLETED
}

data class KegelNote(
    val globalIndex: Int, // 1..50
    val setIndex: Int,    // 1..5
    val repInSet: Int,    // 1..10
    val type: KegelNoteType,
    val startMs: Long,
    val endMs: Long
) {
    val durationMs: Long get() = endMs - startMs
}

data class KegelRestBand(
    val afterSetIndex: Int, // 1..4
    val startMs: Long,
    val endMs: Long
) {
    val durationMs: Long get() = endMs - startMs
}

data class KegelEvalState(
    val phase: KegelPhase,
    val elapsedMs: Long,
    val remainingTotalMs: Long,
    val phaseRemainingMs: Long,
    val phaseProgress: Float,
    val currentSetIndex: Int,
    val currentSetType: KegelNoteType,
    val completedReps: Int,
    val activeNote: KegelNote?,
    val nextNote: KegelNote?,
    val activeRestBand: KegelRestBand?
)

class KegelTimeline(
    val difficulty: KegelDifficulty,
    val prepDurationMs: Long,
    val cooldownDurationMs: Long,
    val notes: List<KegelNote>,
    val restBands: List<KegelRestBand>,
    val totalDurationMs: Long
) {
    val cooldownStartMs: Long = totalDurationMs - cooldownDurationMs

    fun evaluate(rawElapsedMs: Long, isStarted: Boolean = true): KegelEvalState {
        val elapsedMs = rawElapsedMs.coerceIn(0L, totalDurationMs)
        val remainingTotalMs = (totalDurationMs - elapsedMs).coerceAtLeast(0L)
        val completedReps = notes.count { it.endMs <= elapsedMs }

        if (!isStarted && elapsedMs == 0L) {
            val firstNote = notes.first()
            return KegelEvalState(
                phase = KegelPhase.IDLE,
                elapsedMs = 0L,
                remainingTotalMs = totalDurationMs,
                phaseRemainingMs = prepDurationMs,
                phaseProgress = 0f,
                currentSetIndex = 1,
                currentSetType = firstNote.type,
                completedReps = 0,
                activeNote = null,
                nextNote = firstNote,
                activeRestBand = null
            )
        }

        if (elapsedMs >= totalDurationMs) {
            val lastNote = notes.last()
            return KegelEvalState(
                phase = KegelPhase.COMPLETED,
                elapsedMs = totalDurationMs,
                remainingTotalMs = 0L,
                phaseRemainingMs = 0L,
                phaseProgress = 1f,
                currentSetIndex = KegelProtocol.TOTAL_SETS,
                currentSetType = lastNote.type,
                completedReps = notes.size,
                activeNote = null,
                nextNote = null,
                activeRestBand = null
            )
        }

        if (elapsedMs < prepDurationMs) {
            val firstNote = notes.first()
            val progress = if (prepDurationMs > 0L) elapsedMs.toFloat() / prepDurationMs else 1f
            return KegelEvalState(
                phase = KegelPhase.PREP,
                elapsedMs = elapsedMs,
                remainingTotalMs = remainingTotalMs,
                phaseRemainingMs = prepDurationMs - elapsedMs,
                phaseProgress = progress.coerceIn(0f, 1f),
                currentSetIndex = 1,
                currentSetType = firstNote.type,
                completedReps = 0,
                activeNote = null,
                nextNote = firstNote,
                activeRestBand = null
            )
        }

        if (elapsedMs >= cooldownStartMs) {
            val lastNote = notes.last()
            val intoCooldown = elapsedMs - cooldownStartMs
            val progress = if (cooldownDurationMs > 0L) intoCooldown.toFloat() / cooldownDurationMs else 1f
            return KegelEvalState(
                phase = KegelPhase.COOLDOWN,
                elapsedMs = elapsedMs,
                remainingTotalMs = remainingTotalMs,
                phaseRemainingMs = totalDurationMs - elapsedMs,
                phaseProgress = progress.coerceIn(0f, 1f),
                currentSetIndex = KegelProtocol.TOTAL_SETS,
                currentSetType = lastNote.type,
                completedReps = notes.size,
                activeNote = null,
                nextNote = null,
                activeRestBand = null
            )
        }

        // 检查是否处于某枚音符的收缩期内：[startMs, endMs)
        val activeIndex = notes.indexOfFirst { elapsedMs >= it.startMs && elapsedMs < it.endMs }
        if (activeIndex >= 0) {
            val note = notes[activeIndex]
            val nextNote = notes.getOrNull(activeIndex + 1)
            val progress = (elapsedMs - note.startMs).toFloat() / note.durationMs.coerceAtLeast(1L)
            return KegelEvalState(
                phase = if (note.type == KegelNoteType.SLOW) KegelPhase.HOLD_SLOW else KegelPhase.HOLD_FAST,
                elapsedMs = elapsedMs,
                remainingTotalMs = remainingTotalMs,
                phaseRemainingMs = note.endMs - elapsedMs,
                phaseProgress = progress.coerceIn(0f, 1f),
                currentSetIndex = note.setIndex,
                currentSetType = note.type,
                completedReps = completedReps,
                activeNote = note,
                nextNote = nextNote,
                activeRestBand = null
            )
        }

        // 检查是否处于组间休息带内：[startMs, endMs)
        val restBand = restBands.firstOrNull { elapsedMs >= it.startMs && elapsedMs < it.endMs }
        if (restBand != null) {
            val nextNote = notes.firstOrNull { it.startMs >= elapsedMs }
            val progress = (elapsedMs - restBand.startMs).toFloat() / restBand.durationMs.coerceAtLeast(1L)
            return KegelEvalState(
                phase = KegelPhase.SET_REST,
                elapsedMs = elapsedMs,
                remainingTotalMs = remainingTotalMs,
                phaseRemainingMs = restBand.endMs - elapsedMs,
                phaseProgress = progress.coerceIn(0f, 1f),
                currentSetIndex = restBand.afterSetIndex,
                currentSetType = KegelProtocol.SET_TYPES[restBand.afterSetIndex - 1],
                completedReps = completedReps,
                activeNote = null,
                nextNote = nextNote,
                activeRestBand = restBand
            )
        }

        // 否则处于组内两次收缩之间的放松期
        val nextIndex = notes.indexOfFirst { it.startMs > elapsedMs }
        val nextNote = notes.getOrNull(nextIndex)
        val prevNote = if (nextIndex > 0) notes[nextIndex - 1] else notes.last()
        val relaxStart = prevNote.endMs
        val relaxEnd = nextNote?.startMs ?: cooldownStartMs
        val relaxDuration = (relaxEnd - relaxStart).coerceAtLeast(1L)
        val progress = (elapsedMs - relaxStart).toFloat() / relaxDuration
        return KegelEvalState(
            phase = KegelPhase.RELAX,
            elapsedMs = elapsedMs,
            remainingTotalMs = remainingTotalMs,
            phaseRemainingMs = (relaxEnd - elapsedMs).coerceAtLeast(0L),
            phaseProgress = progress.coerceIn(0f, 1f),
            currentSetIndex = prevNote.setIndex,
            currentSetType = prevNote.type,
            completedReps = completedReps,
            activeNote = null,
            nextNote = nextNote,
            activeRestBand = null
        )
    }
}

object KegelProtocol {
    const val PREP_DURATION_MS = 3_000L
    const val COOLDOWN_DURATION_MS = 10_000L
    const val REPS_PER_SET = 10
    const val TOTAL_SETS = 5
    const val TOTAL_REPS = TOTAL_SETS * REPS_PER_SET

    val SET_TYPES: List<KegelNoteType> = listOf(
        KegelNoteType.SLOW, // 第 1 组：慢肌重提·激活
        KegelNoteType.FAST, // 第 2 组：快肌轻提·唤醒
        KegelNoteType.SLOW, // 第 3 组：慢肌重提·耐力
        KegelNoteType.FAST, // 第 4 组：快肌轻提·敏捷
        KegelNoteType.SLOW  // 第 5 组：慢肌重提·巩固
    )

    fun buildTimeline(difficulty: KegelDifficulty = KegelDifficulty.STANDARD): KegelTimeline {
        val notes = ArrayList<KegelNote>(TOTAL_REPS)
        val restBands = ArrayList<KegelRestBand>(TOTAL_SETS - 1)
        var cursorMs = PREP_DURATION_MS
        var globalIndex = 0

        SET_TYPES.forEachIndexed { setZeroIdx, noteType ->
            val setIndex = setZeroIdx + 1
            val holdMs = if (noteType == KegelNoteType.SLOW) difficulty.slowHoldMs else difficulty.fastHoldMs
            val relaxMs = if (noteType == KegelNoteType.SLOW) difficulty.slowRelaxMs else difficulty.fastRelaxMs

            for (rep in 1..REPS_PER_SET) {
                globalIndex++
                val startMs = cursorMs
                val endMs = startMs + holdMs
                notes.add(
                    KegelNote(
                        globalIndex = globalIndex,
                        setIndex = setIndex,
                        repInSet = rep,
                        type = noteType,
                        startMs = startMs,
                        endMs = endMs
                    )
                )
                cursorMs = endMs
                // 每组前 9 次后衔接单次放松；第 10 次结束后直接衔接组间休息或收尾
                if (rep < REPS_PER_SET) {
                    cursorMs += relaxMs
                }
            }

            if (setIndex < TOTAL_SETS) {
                val restStart = cursorMs
                val restEnd = restStart + difficulty.setRestMs
                restBands.add(
                    KegelRestBand(
                        afterSetIndex = setIndex,
                        startMs = restStart,
                        endMs = restEnd
                    )
                )
                cursorMs = restEnd
            }
        }

        val totalDurationMs = cursorMs + COOLDOWN_DURATION_MS
        return KegelTimeline(
            difficulty = difficulty,
            prepDurationMs = PREP_DURATION_MS,
            cooldownDurationMs = COOLDOWN_DURATION_MS,
            notes = notes,
            restBands = restBands,
            totalDurationMs = totalDurationMs
        )
    }
}
