package com.cyeam.medicine.kegel

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Choreographer
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import com.cyeam.medicine.R
import com.cyeam.medicine.data.ExerciseRecord
import com.cyeam.medicine.data.MedicineDatabase
import com.cyeam.medicine.data.MedicineRecord
import com.cyeam.medicine.health.HealthSyncActivity
import com.cyeam.medicine.health.HealthSyncManager
import com.cyeam.medicine.health.HealthConnectProvider
import com.cyeam.medicine.health.HealthProviderId
import com.cyeam.medicine.health.HealthSyncSettings
import com.cyeam.medicine.helper.NotificationActionReceiver
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.ceil

class KegelExerciseActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MED_ID = "KEGEL_MED_ID"
        const val EXTRA_MED_NAME = "KEGEL_MED_NAME"
        const val EXTRA_NOTIFICATION_ID = "KEGEL_NOTIFICATION_ID"

        private const val STATE_ELAPSED_MS = "state_elapsed_ms"
        private const val STATE_DIFFICULTY = "state_difficulty"
        private const val STATE_RECORD_SAVED = "state_record_saved"
        private const val STATE_STARTED_AT = "state_started_at"
        private const val STATE_VIBRATE = "state_vibrate"
        private const val STATE_SOUND = "state_sound"

        fun createIntent(
            context: Context,
            medId: Int,
            medName: String,
            notificationId: Int = -1
        ): Intent {
            return Intent(context, KegelExerciseActivity::class.java).apply {
                putExtra(EXTRA_MED_ID, medId)
                putExtra(EXTRA_MED_NAME, medName)
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            }
        }
    }

    private lateinit var tvTitle: TextView
    private lateinit var btnToggleVibrate: TextView
    private lateinit var btnToggleSound: TextView
    private lateinit var btnDiffBeginner: TextView
    private lateinit var btnDiffStandard: TextView
    private lateinit var btnDiffAdvanced: TextView
    private lateinit var tvSetProgress: TextView
    private lateinit var tvRepsProgress: TextView
    private lateinit var tvRemainingTime: TextView
    private lateinit var tvActionPrompt: TextView
    private lateinit var tvCue: TextView
    private lateinit var rhythmView: KegelRhythmView
    private lateinit var btnStartPause: MaterialButton
    private lateinit var btnReset: MaterialButton

    private var medId: Int = 0
    private var medName: String = ""
    private var notificationId: Int = -1

    private var difficulty: KegelDifficulty = KegelDifficulty.STANDARD
    private var timeline: KegelTimeline = KegelProtocol.buildTimeline(difficulty)

    private var isRunning: Boolean = false
    private var elapsedMs: Long = 0L
    private var sessionStartRealtimeMs: Long = 0L
    private var lastPhase: KegelPhase = KegelPhase.IDLE
    private var lastActiveNoteId: Int = -1
    private var recordSaved: Boolean = false
    private var sessionStartedAtMs: Long = 0L

    private var vibrateEnabled: Boolean = true
    private var soundEnabled: Boolean = true
    private var toneGenerator: ToneGenerator? = null

    private lateinit var cues: List<String>

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!isRunning) return
            val now = SystemClock.elapsedRealtime()
            elapsedMs = (now - sessionStartRealtimeMs).coerceIn(0L, timeline.totalDurationMs)
            val state = timeline.evaluate(elapsedMs, isStarted = true)
            handleTransitions(state)
            renderState(state)

            if (state.phase == KegelPhase.COMPLETED) {
                onTrainingCompleted()
            } else {
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_kegel_exercise)
        configureSystemBars()

        medId = intent.getIntExtra(EXTRA_MED_ID, 0)
        medName = intent.getStringExtra(EXTRA_MED_NAME).orEmpty().ifBlank {
            getString(R.string.kegel_title_default)
        }
        notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)

        if (savedInstanceState != null) {
            difficulty = runCatching {
                KegelDifficulty.valueOf(
                    savedInstanceState.getString(STATE_DIFFICULTY, KegelDifficulty.STANDARD.name)
                )
            }.getOrDefault(KegelDifficulty.STANDARD)
            timeline = KegelProtocol.buildTimeline(difficulty)
            elapsedMs = savedInstanceState.getLong(STATE_ELAPSED_MS, 0L)
                .coerceIn(0L, timeline.totalDurationMs)
            recordSaved = savedInstanceState.getBoolean(STATE_RECORD_SAVED, false)
            sessionStartedAtMs = savedInstanceState.getLong(STATE_STARTED_AT, 0L)
            vibrateEnabled = savedInstanceState.getBoolean(STATE_VIBRATE, true)
            soundEnabled = savedInstanceState.getBoolean(STATE_SOUND, true)
        }

        cues = listOf(
            getString(R.string.kegel_cue_breath),
            getString(R.string.kegel_cue_posture),
            getString(R.string.kegel_cue_focus)
        )

        bindViews()
        setupListeners()

        val initialState = timeline.evaluate(elapsedMs, isStarted = elapsedMs > 0L)
        lastPhase = initialState.phase
        lastActiveNoteId = initialState.activeNote?.globalIndex ?: -1
        rhythmView.setTimeline(timeline, initialState)
        renderDifficultyChips()
        renderFeedbackToggles()
        renderState(initialState)
        updateControls()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newMedId = intent.getIntExtra(EXTRA_MED_ID, 0)
        val newMedName = intent.getStringExtra(EXTRA_MED_NAME).orEmpty().ifBlank {
            getString(R.string.kegel_title_default)
        }
        val newNotificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)

        if (newMedId != medId) {
            resetTraining()
        }
        medId = newMedId
        medName = newMedName
        notificationId = newNotificationId
        tvTitle.text = medName
    }

    private fun configureSystemBars() {
        window.statusBarColor = Color.parseColor("#0B1120")
        window.navigationBarColor = Color.parseColor("#0F172A")
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
    }

    private fun bindViews() {
        tvTitle = findViewById(R.id.tvTitle)
        btnToggleVibrate = findViewById(R.id.btnToggleVibrate)
        btnToggleSound = findViewById(R.id.btnToggleSound)
        btnDiffBeginner = findViewById(R.id.btnDiffBeginner)
        btnDiffStandard = findViewById(R.id.btnDiffStandard)
        btnDiffAdvanced = findViewById(R.id.btnDiffAdvanced)
        tvSetProgress = findViewById(R.id.tvSetProgress)
        tvRepsProgress = findViewById(R.id.tvRepsProgress)
        tvRemainingTime = findViewById(R.id.tvRemainingTime)
        tvActionPrompt = findViewById(R.id.tvActionPrompt)
        tvCue = findViewById(R.id.tvCue)
        rhythmView = findViewById(R.id.rhythmView)
        btnStartPause = findViewById(R.id.btnStartPause)
        btnReset = findViewById(R.id.btnReset)

        tvTitle.text = medName
    }

    private fun setupListeners() {
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener {
            finish()
        }

        findViewById<ImageButton>(R.id.btnGuide).setOnClickListener {
            showGuideDialog()
        }

        btnToggleVibrate.setOnClickListener {
            vibrateEnabled = !vibrateEnabled
            renderFeedbackToggles()
        }

        btnToggleSound.setOnClickListener {
            soundEnabled = !soundEnabled
            renderFeedbackToggles()
        }

        btnDiffBeginner.setOnClickListener { selectDifficulty(KegelDifficulty.BEGINNER) }
        btnDiffStandard.setOnClickListener { selectDifficulty(KegelDifficulty.STANDARD) }
        btnDiffAdvanced.setOnClickListener { selectDifficulty(KegelDifficulty.ADVANCED) }

        btnStartPause.setOnClickListener {
            when {
                isRunning -> pauseTraining()
                elapsedMs >= timeline.totalDurationMs -> {
                    resetTraining()
                    startTraining()
                }
                else -> startTraining()
            }
        }

        btnReset.setOnClickListener {
            resetTraining()
        }
    }

    private fun selectDifficulty(newDifficulty: KegelDifficulty) {
        if (isRunning || elapsedMs > 0L) return
        if (difficulty == newDifficulty) return
        difficulty = newDifficulty
        timeline = KegelProtocol.buildTimeline(difficulty)
        val initialState = timeline.evaluate(0L, isStarted = false)
        lastPhase = initialState.phase
        lastActiveNoteId = -1
        rhythmView.setTimeline(timeline, initialState)
        renderDifficultyChips()
        renderState(initialState)
    }

    private fun startTraining() {
        if (isRunning) return
        if (elapsedMs == 0L) sessionStartedAtMs = System.currentTimeMillis()
        isRunning = true
        sessionStartRealtimeMs = SystemClock.elapsedRealtime() - elapsedMs
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        renderDifficultyChips()
        updateControls()

        val state = timeline.evaluate(elapsedMs, isStarted = true)
        handleTransitions(state)
        renderState(state)
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun pauseTraining() {
        if (!isRunning) return
        isRunning = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        updateControls()
    }

    private fun resetTraining() {
        isRunning = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        elapsedMs = 0L
        recordSaved = false
        sessionStartedAtMs = 0L
        val initialState = timeline.evaluate(0L, isStarted = false)
        lastPhase = initialState.phase
        lastActiveNoteId = -1
        rhythmView.updateState(initialState)
        renderDifficultyChips()
        renderState(initialState)
        updateControls()
    }

    private fun onTrainingCompleted() {
        isRunning = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        updateControls()
        saveCompletionRecordIfNeeded()
        showHealthSyncPromptIfNeeded()
    }

    private fun showHealthSyncPromptIfNeeded() {
        val preferences = getSharedPreferences("health_sync", Context.MODE_PRIVATE)
        if (preferences.getBoolean("onboarding_shown", false)) return
        if (HealthSyncSettings(this).isEnabled(HealthProviderId.HEALTH_CONNECT)) return
        if (!HealthConnectProvider.isAvailable(this)) return

        preferences.edit().putBoolean("onboarding_shown", true).apply()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.health_sync_prompt_title))
            .setMessage(getString(R.string.health_sync_prompt_message))
            .setPositiveButton(getString(R.string.health_sync_prompt_connect)) { dialog, _ ->
                startActivity(Intent(this, HealthSyncActivity::class.java))
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.health_sync_prompt_later)) { dialog, _ ->
                dialog.dismiss()
            }
            .show()
    }

    private fun saveCompletionRecordIfNeeded() {
        if (recordSaved) return
        recordSaved = true
        val appContext = applicationContext
        val recordMedId = medId
        val recordMedName = medName
        val targetNotifId = if (notificationId > 0) notificationId else recordMedId

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching {
                val completedAt = System.currentTimeMillis()
                val startedAt = sessionStartedAtMs.takeIf { it > 0L }
                    ?: (completedAt - timeline.totalDurationMs)
                MedicineDatabase.getDatabase(appContext).recordDao().insertRecord(
                    MedicineRecord(
                        medicineId = recordMedId,
                        medicineName = recordMedName,
                        takeTime = completedAt,
                        isCompleted = true
                    )
                )
                HealthSyncManager(appContext).saveExercise(
                    ExerciseRecord(
                        medicineId = recordMedId,
                        name = recordMedName,
                        startedAt = startedAt,
                        endedAt = completedAt,
                        activeDurationMs = timeline.totalDurationMs,
                        difficulty = difficulty.name,
                        repetitions = KegelProtocol.TOTAL_REPS
                    )
                )
            }
            if (targetNotifId > 0) {
                runCatching {
                    val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.cancel(targetNotifId)
                }
                runCatching {
                    NotificationActionReceiver.cancelSnooze(appContext, targetNotifId)
                }
            }
        }
        Toast.makeText(this, getString(R.string.kegel_toast_record_saved), Toast.LENGTH_LONG).show()
    }

    private fun handleTransitions(state: KegelEvalState) {
        val currentNoteId = state.activeNote?.globalIndex ?: -1
        val phaseChanged = state.phase != lastPhase
        val noteChanged = currentNoteId != -1 && currentNoteId != lastActiveNoteId

        if (phaseChanged || noteChanged) {
            when (state.phase) {
                KegelPhase.HOLD_SLOW -> {
                    triggerHaptic(80L, 180)
                    triggerTone(ToneGenerator.TONE_PROP_BEEP, 120)
                }
                KegelPhase.HOLD_FAST -> {
                    triggerHaptic(35L, 150)
                    triggerTone(ToneGenerator.TONE_PROP_ACK, 70)
                }
                KegelPhase.RELAX, KegelPhase.SET_REST -> {
                    if (lastPhase == KegelPhase.HOLD_SLOW || lastPhase == KegelPhase.HOLD_FAST) {
                        triggerHaptic(20L, 80)
                    }
                }
                KegelPhase.COMPLETED -> {
                    triggerCompletionHaptic()
                    triggerTone(ToneGenerator.TONE_PROP_BEEP2, 220)
                }
                else -> Unit
            }
            lastPhase = state.phase
            lastActiveNoteId = currentNoteId
        }
    }

    private fun renderState(state: KegelEvalState) {
        rhythmView.updateState(state)

        val setTypeLabel = if (state.currentSetType == KegelNoteType.SLOW) {
            getString(R.string.kegel_set_type_slow)
        } else {
            getString(R.string.kegel_set_type_fast)
        }
        tvSetProgress.text = getString(
            R.string.kegel_set_progress,
            state.currentSetIndex,
            KegelProtocol.TOTAL_SETS,
            setTypeLabel
        )
        tvRepsProgress.text = getString(
            R.string.kegel_reps_progress,
            state.completedReps,
            KegelProtocol.TOTAL_REPS
        )
        tvRemainingTime.text = formatDurationMmSs(state.remainingTotalMs)

        when (state.phase) {
            KegelPhase.IDLE -> {
                tvActionPrompt.text = getString(R.string.kegel_action_idle)
                tvActionPrompt.setTextColor(Color.parseColor("#F8FAFC"))
            }
            KegelPhase.PREP -> {
                val sec = state.phaseRemainingMs / 1000f
                tvActionPrompt.text = getString(R.string.kegel_action_prep, sec)
                tvActionPrompt.setTextColor(Color.parseColor("#E2E8F0"))
            }
            KegelPhase.HOLD_SLOW -> {
                val sec = state.phaseRemainingMs / 1000f
                tvActionPrompt.text = getString(R.string.kegel_action_hold_slow, sec)
                tvActionPrompt.setTextColor(Color.parseColor("#FB923C"))
            }
            KegelPhase.HOLD_FAST -> {
                tvActionPrompt.text = getString(R.string.kegel_action_hold_fast)
                tvActionPrompt.setTextColor(Color.parseColor("#38BDF8"))
            }
            KegelPhase.RELAX -> {
                tvActionPrompt.text = getString(R.string.kegel_action_relax)
                tvActionPrompt.setTextColor(Color.parseColor("#34D399"))
            }
            KegelPhase.SET_REST -> {
                val sec = ceil(state.phaseRemainingMs / 1000.0).toInt().coerceAtLeast(1)
                tvActionPrompt.text = getString(R.string.kegel_action_rest, sec)
                tvActionPrompt.setTextColor(Color.parseColor("#34D399"))
            }
            KegelPhase.COOLDOWN -> {
                val sec = ceil(state.phaseRemainingMs / 1000.0).toInt().coerceAtLeast(1)
                tvActionPrompt.text = getString(R.string.kegel_action_cooldown, sec)
                tvActionPrompt.setTextColor(Color.parseColor("#A7F3D0"))
            }
            KegelPhase.COMPLETED -> {
                tvActionPrompt.text = getString(R.string.kegel_action_completed)
                tvActionPrompt.setTextColor(Color.parseColor("#FDE047"))
            }
        }

        // 每 8 秒轮播发力与呼吸口诀
        val cueIdx = ((state.elapsedMs / 8_000L) % cues.size).toInt()
        tvCue.text = cues[cueIdx]
    }

    private fun renderDifficultyChips() {
        val canSwitch = !isRunning && elapsedMs == 0L
        val chipAlpha = if (canSwitch) 1.0f else 0.45f
        bindChip(btnDiffBeginner, difficulty == KegelDifficulty.BEGINNER, canSwitch, chipAlpha)
        bindChip(btnDiffStandard, difficulty == KegelDifficulty.STANDARD, canSwitch, chipAlpha)
        bindChip(btnDiffAdvanced, difficulty == KegelDifficulty.ADVANCED, canSwitch, chipAlpha)
    }

    private fun bindChip(view: TextView, selected: Boolean, enabled: Boolean, alpha: Float) {
        view.setBackgroundResource(
            if (selected) R.drawable.bg_kegel_chip_selected else R.drawable.bg_kegel_chip_unselected
        )
        view.setTextColor(if (selected) Color.WHITE else Color.parseColor("#CBD5E1"))
        view.isEnabled = enabled
        view.alpha = alpha
    }

    private fun renderFeedbackToggles() {
        btnToggleVibrate.text = getString(
            if (vibrateEnabled) R.string.kegel_toggle_vibrate_on else R.string.kegel_toggle_vibrate_off
        )
        btnToggleVibrate.setTextColor(
            if (vibrateEnabled) Color.parseColor("#38BDF8") else Color.parseColor("#64748B")
        )
        btnToggleSound.text = getString(
            if (soundEnabled) R.string.kegel_toggle_sound_on else R.string.kegel_toggle_sound_off
        )
        btnToggleSound.setTextColor(
            if (soundEnabled) Color.parseColor("#38BDF8") else Color.parseColor("#64748B")
        )
    }

    private fun updateControls() {
        btnStartPause.text = when {
            isRunning -> getString(R.string.kegel_btn_pause)
            elapsedMs >= timeline.totalDurationMs -> getString(R.string.kegel_btn_restart)
            elapsedMs > 0L -> getString(R.string.kegel_btn_resume)
            else -> getString(R.string.kegel_btn_start)
        }
        btnReset.isEnabled = elapsedMs > 0L || isRunning
        btnReset.alpha = if (btnReset.isEnabled) 1.0f else 0.45f
    }

    private fun showGuideDialog() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.kegel_guide_title))
            .setMessage(getString(R.string.kegel_guide_content))
            .setPositiveButton(getString(R.string.btn_confirm)) { d, _ -> d.dismiss() }
            .show()
    }

    private fun getVibrator(): Vibrator? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        }.getOrNull()
    }

    private fun triggerHaptic(durationMs: Long, amplitude: Int) {
        if (!vibrateEnabled) return
        runCatching {
            val vibrator = getVibrator() ?: return
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val amp = if (vibrator.hasAmplitudeControl()) amplitude else VibrationEffect.DEFAULT_AMPLITUDE
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, amp))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
        }
    }

    private fun triggerCompletionHaptic() {
        if (!vibrateEnabled) return
        runCatching {
            val vibrator = getVibrator() ?: return
            if (!vibrator.hasVibrator()) return
            val timings = longArrayOf(0L, 90L, 80L, 140L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(timings, -1)
            }
        }
    }

    private fun triggerTone(toneType: Int, durationMs: Int) {
        if (!soundEnabled) return
        runCatching {
            val tg = toneGenerator ?: ToneGenerator(AudioManager.STREAM_MUSIC, 35).also {
                toneGenerator = it
            }
            tg.startTone(toneType, durationMs)
        }
    }

    private fun formatDurationMmSs(ms: Long): String {
        val totalSeconds = ceil(ms.coerceAtLeast(0L) / 1000.0).toInt()
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format("%02d:%02d", minutes, seconds)
    }

    override fun onPause() {
        super.onPause()
        if (isRunning) {
            pauseTraining()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong(STATE_ELAPSED_MS, elapsedMs)
        outState.putString(STATE_DIFFICULTY, difficulty.name)
        outState.putBoolean(STATE_RECORD_SAVED, recordSaved)
        outState.putLong(STATE_STARTED_AT, sessionStartedAtMs)
        outState.putBoolean(STATE_VIBRATE, vibrateEnabled)
        outState.putBoolean(STATE_SOUND, soundEnabled)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        runCatching { toneGenerator?.release() }
        toneGenerator = null
        super.onDestroy()
    }
}
