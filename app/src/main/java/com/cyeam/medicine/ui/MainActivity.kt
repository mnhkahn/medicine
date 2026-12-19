package com.cyeam.medicine.ui

import android.app.DatePickerDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.switchMap
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cyeam.medicine.R
import com.cyeam.medicine.data.CycleType
import com.cyeam.medicine.data.Medicine
import com.cyeam.medicine.data.MedicineDatabase
import com.cyeam.medicine.data.MedicineRecord
import com.cyeam.medicine.data.MedicineType
import com.cyeam.medicine.helper.AlarmHelper
import com.cyeam.medicine.helper.NotificationActionReceiver
import com.cyeam.medicine.kegel.KegelExerciseActivity
import com.cyeam.medicine.update.AppUpdateViewModel
import com.cyeam.medicine.update.UpdateStage
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private val PERMISSION_REQUEST_CODE = 1001
    private val TAG = "MainActivity_TAG"

    private enum class HomeFilter { ALL, MEDICINE, KEGEL }

    private val updater by lazy { ViewModelProvider(this)[AppUpdateViewModel::class.java] }
    private var updateDialog: AlertDialog? = null
    private var promptedUpdateId = -1L
    private val installPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (packageManager.canRequestPackageInstalls() && updater.state.value.stage == UpdateStage.READY) {
            launchUpdateInstaller()
        }
    }

    private val db by lazy { MedicineDatabase.getDatabase(this) }
    private lateinit var viewModel: MedicineViewModel
    private lateinit var adapter: MedicineAdapter

    private lateinit var tvTodayDate: TextView
    private lateinit var tvDashboardTitle: TextView
    private lateinit var tvDashboardCount: TextView
    private lateinit var progressToday: LinearProgressIndicator
    private lateinit var tvNextReminder: TextView
    private lateinit var chipFilterAll: TextView
    private lateinit var chipFilterMedicine: TextView
    private lateinit var chipFilterKegel: TextView
    private lateinit var recyclerView: RecyclerView
    private lateinit var layoutEmpty: View
    private lateinit var tvEmptyTitle: TextView
    private lateinit var tvEmptySubtitle: TextView

    private var allMedicines: List<Medicine> = emptyList()
    private var completedTodayIds: Set<Int> = emptySet()
    private var currentFilter: HomeFilter = HomeFilter.ALL

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.e(TAG, "===== MainActivity 开始启动 =====")
        setContentView(R.layout.activity_main)
        configureSystemBars()

        checkAndRequestPermissions()
        requestIgnoreBatteryOptimization()

        bindViews()
        setupRecyclerView()
        setupListeners()

        viewModel = ViewModelProvider(
            this,
            MedicineViewModelFactory(db)
        )[MedicineViewModel::class.java]

        viewModel.medicines.observe(this) { list ->
            allMedicines = list
            renderHomeState()
        }

        viewModel.todayRecords.observe(this) { records ->
            completedTodayIds = records.filter { it.isCompleted }.map { it.medicineId }.toSet()
            renderHomeState()
        }

        promptedUpdateId = savedInstanceState?.getLong("promptedUpdateId", -1L) ?: -1L
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                updater.state.collect { state ->
                    if (state.stage == UpdateStage.READY && promptedUpdateId != state.id) {
                        promptedUpdateId = state.id
                        showUpdateDialog()
                    }
                    renderUpdateDialog()
                }
            }
        }

        AlarmHelper.initAllAlarms(this)
        Log.i(TAG, "===== MainActivity 启动完成 =====")
    }

    override fun onResume() {
        super.onResume()
        if (::viewModel.isInitialized) {
            viewModel.refreshTodayStartIfNeeded()
        }
        updateHeaderDate()
        renderDashboard()
    }

    private fun configureSystemBars() {
        window.statusBarColor = ContextCompat.getColor(this, R.color.bg_primary)
        window.navigationBarColor = ContextCompat.getColor(this, R.color.bg_secondary)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
    }

    private fun bindViews() {
        tvTodayDate = findViewById(R.id.tvTodayDate)
        tvDashboardTitle = findViewById(R.id.tvDashboardTitle)
        tvDashboardCount = findViewById(R.id.tvDashboardCount)
        progressToday = findViewById(R.id.progressToday)
        tvNextReminder = findViewById(R.id.tvNextReminder)
        chipFilterAll = findViewById(R.id.chipFilterAll)
        chipFilterMedicine = findViewById(R.id.chipFilterMedicine)
        chipFilterKegel = findViewById(R.id.chipFilterKegel)
        recyclerView = findViewById(R.id.recyclerView)
        layoutEmpty = findViewById(R.id.layoutEmpty)
        tvEmptyTitle = findViewById(R.id.tvEmptyTitle)
        tvEmptySubtitle = findViewById(R.id.tvEmptySubtitle)
        updateHeaderDate()
    }

    private fun updateHeaderDate() {
        val locale = Locale.getDefault()
        val pattern = if (locale.language == Locale.CHINESE.language) "M月d日 · EEEE" else "EEE, MMM d"
        tvTodayDate.text = SimpleDateFormat(pattern, locale).format(Date())
    }

    private fun setupRecyclerView() {
        adapter = MedicineAdapter(
            onPrimaryAction = { cardItem -> handleCardPrimaryAction(cardItem) },
            onMoreClick = { anchor, medicine -> showCardMoreMenu(anchor, medicine) }
        )
        recyclerView.adapter = adapter
        recyclerView.layoutManager = LinearLayoutManager(this)
    }

    private fun setupListeners() {
        findViewById<ImageButton>(R.id.btnFutureReminders).setOnClickListener {
            showFutureRemindersBottomSheet()
        }
        findViewById<View>(R.id.rowNextReminder).setOnClickListener {
            showFutureRemindersBottomSheet()
        }
        findViewById<ImageButton>(R.id.btnHistory).setOnClickListener {
            startActivity(Intent(this, MedicineHistoryActivity::class.java))
        }
        findViewById<ImageButton>(R.id.btnUpdate).setOnClickListener {
            showUpdateDialog()
            if (updater.state.value.stage == UpdateStage.IDLE || updater.state.value.stage == UpdateStage.FAILED) {
                updater.checkForUpdate()
            }
        }

        chipFilterAll.setOnClickListener { selectFilter(HomeFilter.ALL) }
        chipFilterMedicine.setOnClickListener { selectFilter(HomeFilter.MEDICINE) }
        chipFilterKegel.setOnClickListener { selectFilter(HomeFilter.KEGEL) }

        findViewById<ExtendedFloatingActionButton>(R.id.fab).setOnClickListener {
            showReminderBottomSheet(
                editing = null,
                initialType = if (currentFilter == HomeFilter.KEGEL) MedicineType.KEGEL else MedicineType.MEDICINE
            )
        }
        findViewById<MaterialButton>(R.id.btnQuickAddMedicine).setOnClickListener {
            showReminderBottomSheet(editing = null, initialType = MedicineType.MEDICINE)
        }
        findViewById<MaterialButton>(R.id.btnQuickAddKegel).setOnClickListener {
            showReminderBottomSheet(editing = null, initialType = MedicineType.KEGEL)
        }
    }

    private fun selectFilter(filter: HomeFilter) {
        if (currentFilter == filter) return
        currentFilter = filter
        renderFilterChips()
        renderList()
    }

    private fun renderHomeState() {
        renderFilterChips()
        renderDashboard()
        renderList()
    }

    private fun renderFilterChips() {
        bindFilterChip(chipFilterAll, currentFilter == HomeFilter.ALL, isKegelAccent = false)
        bindFilterChip(chipFilterMedicine, currentFilter == HomeFilter.MEDICINE, isKegelAccent = false)
        bindFilterChip(chipFilterKegel, currentFilter == HomeFilter.KEGEL, isKegelAccent = true)
    }

    private fun bindFilterChip(view: TextView, selected: Boolean, isKegelAccent: Boolean) {
        if (selected) {
            view.setBackgroundResource(
                if (isKegelAccent) R.drawable.bg_chip_selected_orange else R.drawable.bg_chip_selected_blue
            )
            view.setTextColor(
                ContextCompat.getColor(this, if (isKegelAccent) R.color.white else R.color.bg_primary)
            )
        } else {
            view.setBackgroundResource(R.drawable.bg_chip_unselected_dark)
            view.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        }
    }

    private fun renderDashboard() {
        val totalCount = allMedicines.size
        val doneCount = allMedicines.count { it.id in completedTodayIds }

        if (totalCount == 0) {
            tvDashboardTitle.text = getString(R.string.dashboard_today_title)
            tvDashboardCount.text = getString(R.string.dashboard_today_empty)
            tvDashboardCount.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            progressToday.setProgressCompat(0, true)
            progressToday.setIndicatorColor(ContextCompat.getColor(this, R.color.accent_medicine))
        } else if (doneCount >= totalCount) {
            tvDashboardTitle.text = getString(R.string.dashboard_today_all_done)
            tvDashboardCount.text = getString(R.string.dashboard_today_progress, doneCount, totalCount)
            tvDashboardCount.setTextColor(ContextCompat.getColor(this, R.color.accent_done))
            progressToday.setProgressCompat(100, true)
            progressToday.setIndicatorColor(ContextCompat.getColor(this, R.color.accent_done))
        } else {
            tvDashboardTitle.text = getString(R.string.dashboard_today_title)
            tvDashboardCount.text = getString(R.string.dashboard_today_progress, doneCount, totalCount)
            tvDashboardCount.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            val percent = ((doneCount * 100f) / totalCount).toInt().coerceIn(0, 100)
            progressToday.setProgressCompat(percent, true)
            progressToday.setIndicatorColor(ContextCompat.getColor(this, R.color.accent_medicine))
        }

        // 计算最近一次即将到来的提醒
        val now = System.currentTimeMillis()
        val nextPair = allMedicines
            .map { med -> med to calculateNextReminderTime(med, now) }
            .filter { it.second > now }
            .minByOrNull { it.second }

        if (nextPair == null) {
            tvNextReminder.text = getString(R.string.dashboard_no_next_reminder)
            tvNextReminder.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
        } else {
            val (med, nextMs) = nextPair
            val timeStr = String.format("%02d:%02d", med.timeHour, med.timeMinute)
            val relativeStr = formatRelativeCountdown(nextMs - now)
            tvNextReminder.text = getString(R.string.dashboard_next_reminder, timeStr, med.name, relativeStr)
            tvNextReminder.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
        }
    }

    private fun renderList() {
        val filtered = when (currentFilter) {
            HomeFilter.ALL -> allMedicines
            HomeFilter.MEDICINE -> allMedicines.filter { it.type == MedicineType.MEDICINE }
            HomeFilter.KEGEL -> allMedicines.filter { it.type == MedicineType.KEGEL }
        }
        val items = filtered.map { med ->
            MedicineCardItem(
                medicine = med,
                isCompletedToday = med.id in completedTodayIds
            )
        }
        adapter.submitList(items)

        val isEmpty = items.isEmpty()
        layoutEmpty.visibility = if (isEmpty) View.VISIBLE else View.GONE
        recyclerView.visibility = if (isEmpty) View.GONE else View.VISIBLE

        if (isEmpty) {
            if (allMedicines.isEmpty()) {
                tvEmptyTitle.text = getString(R.string.empty_title)
                tvEmptySubtitle.text = getString(R.string.empty_subtitle)
            } else {
                tvEmptyTitle.text = getString(R.string.empty_filter_title)
                tvEmptySubtitle.text = getString(R.string.empty_filter_subtitle)
            }
        }
    }

    private fun handleCardPrimaryAction(cardItem: MedicineCardItem) {
        val medicine = cardItem.medicine
        if (medicine.type == MedicineType.KEGEL) {
            startActivity(
                KegelExerciseActivity.createIntent(
                    context = this,
                    medId = medicine.id,
                    medName = medicine.name
                )
            )
            return
        }

        if (!cardItem.isCompletedToday) {
            // 未打卡：一键完成服药打卡并同步清除通知与 Snooze
            recordMedicineTaken(medicine)
        } else {
            // 已打卡：弹窗确认是否补记一次
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.dialog_title_medicine_confirm))
                .setMessage(getString(R.string.dialog_message_medicine_reconfirm, medicine.name))
                .setPositiveButton(getString(R.string.btn_confirm)) { dialog, _ ->
                    recordMedicineTaken(medicine)
                    dialog.dismiss()
                }
                .setNegativeButton(getString(R.string.btn_cancel)) { dialog, _ ->
                    dialog.dismiss()
                }
                .show()
        }
    }

    private fun recordMedicineTaken(medicine: Medicine) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.decorView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        } else {
            window.decorView.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
        val appContext = applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching {
                db.recordDao().insertRecord(
                    MedicineRecord(
                        medicineId = medicine.id,
                        medicineName = medicine.name,
                        takeTime = System.currentTimeMillis(),
                        isCompleted = true
                    )
                )
            }
            runCatching {
                val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(medicine.id)
            }
            runCatching {
                NotificationActionReceiver.cancelSnooze(appContext, medicine.id)
            }
        }
        Toast.makeText(this, getString(R.string.toast_medicine_taken_record_added), Toast.LENGTH_SHORT).show()
    }

    private fun showCardMoreMenu(anchor: View, medicine: Medicine) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add(0, 1, 0, getString(R.string.menu_edit_reminder))
        popup.menu.add(0, 2, 1, getString(R.string.menu_delete_reminder))
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> {
                    showReminderBottomSheet(editing = medicine, initialType = medicine.type)
                    true
                }
                2 -> {
                    showDeleteConfirmDialog(medicine)
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun showDeleteConfirmDialog(medicine: Medicine) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_delete_title))
            .setMessage(getString(R.string.dialog_delete_message, medicine.name))
            .setPositiveButton(getString(R.string.btn_delete)) { dialog, _ ->
                deleteMedicine(medicine)
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.btn_cancel)) { dialog, _ ->
                dialog.dismiss()
            }
            .show()
    }

    private fun deleteMedicine(medicine: Medicine) {
        val appContext = applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            db.medicineDao().delete(medicine)
            AlarmHelper.cancelAlarm(appContext, medicine.id)
            runCatching {
                val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(medicine.id)
            }
            runCatching {
                NotificationActionReceiver.cancelSnooze(appContext, medicine.id)
            }
        }
        Toast.makeText(this, getString(R.string.toast_medicine_delete_success), Toast.LENGTH_SHORT).show()
    }

    /**
     * 现代 BottomSheet：同时支持新建与编辑提醒
     */
    private fun showReminderBottomSheet(
        editing: Medicine?,
        initialType: MedicineType = MedicineType.MEDICINE
    ) {
        val sheetDialog = BottomSheetDialog(this)
        val sheetView = layoutInflater.inflate(R.layout.dialog_add, null)
        sheetDialog.setContentView(sheetView)
        sheetDialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheetDialog.behavior.skipCollapsed = true

        val tvSheetTitle = sheetView.findViewById<TextView>(R.id.tvSheetTitle)
        val btnSegmentMedicine = sheetView.findViewById<TextView>(R.id.btnSegmentMedicine)
        val btnSegmentKegel = sheetView.findViewById<TextView>(R.id.btnSegmentKegel)
        val tilName = sheetView.findViewById<TextInputLayout>(R.id.tilName)
        val tilDosage = sheetView.findViewById<TextInputLayout>(R.id.tilDosage)
        val etName = sheetView.findViewById<TextInputEditText>(R.id.etName)
        val etDosage = sheetView.findViewById<TextInputEditText>(R.id.etDosage)
        val cardPickTime = sheetView.findViewById<View>(R.id.cardPickTime)
        val tvSelectedTime = sheetView.findViewById<TextView>(R.id.tvSelectedTime)
        val chipCycleDaily = sheetView.findViewById<TextView>(R.id.chipCycleDaily)
        val chipCycleWeekly = sheetView.findViewById<TextView>(R.id.chipCycleWeekly)
        val chipCycleMonthly = sheetView.findViewById<TextView>(R.id.chipCycleMonthly)
        val chipCycleYearly = sheetView.findViewById<TextView>(R.id.chipCycleYearly)
        val rowStartDate = sheetView.findViewById<View>(R.id.rowStartDate)
        val tvStartDateValue = sheetView.findViewById<TextView>(R.id.tvStartDateValue)
        val btnSave = sheetView.findViewById<MaterialButton>(R.id.btnSave)

        val isEditing = editing != null
        var selectedType = editing?.type ?: initialType
        var selectedHour = editing?.timeHour ?: 8
        var selectedMinute = editing?.timeMinute ?: 0
        var selectedStartDate = editing?.startDate ?: Calendar.getInstance().timeInMillis
        var selectedCycleType = editing?.cycleType ?: CycleType.DAILY

        val kegelDefaultName = getString(R.string.kegel_default_name)
        val kegelDefaultDosage = getString(R.string.kegel_default_dosage)
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())

        tvSheetTitle.text = getString(if (isEditing) R.string.sheet_title_edit else R.string.sheet_title_add)
        btnSave.text = getString(if (isEditing) R.string.sheet_btn_save_edit else R.string.sheet_btn_save_add)

        if (editing != null) {
            etName.setText(editing.name)
            etDosage.setText(editing.dosage)
        }
        tvSelectedTime.text = String.format("%02d:%02d", selectedHour, selectedMinute)
        tvStartDateValue.text = sdf.format(Date(selectedStartDate))

        fun applyCycleChips() {
            val isKegel = selectedType == MedicineType.KEGEL
            val selectedBg = if (isKegel) R.drawable.bg_chip_selected_orange else R.drawable.bg_chip_selected_blue
            val selectedTextColor = ContextCompat.getColor(this, if (isKegel) R.color.white else R.color.bg_primary)
            val unselectedTextColor = ContextCompat.getColor(this, R.color.text_secondary)

            val pairs = listOf(
                chipCycleDaily to CycleType.DAILY,
                chipCycleWeekly to CycleType.WEEKLY,
                chipCycleMonthly to CycleType.MONTHLY,
                chipCycleYearly to CycleType.YEARLY
            )
            for ((chip, cycle) in pairs) {
                if (cycle == selectedCycleType) {
                    chip.setBackgroundResource(selectedBg)
                    chip.setTextColor(selectedTextColor)
                } else {
                    chip.setBackgroundResource(R.drawable.bg_chip_unselected_dark)
                    chip.setTextColor(unselectedTextColor)
                }
            }
        }

        fun applyTypeUi(autoFillDefaults: Boolean) {
            val isKegel = selectedType == MedicineType.KEGEL
            if (isKegel) {
                btnSegmentKegel.setBackgroundResource(R.drawable.bg_chip_selected_orange)
                btnSegmentKegel.setTextColor(ContextCompat.getColor(this, R.color.white))
                btnSegmentMedicine.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                btnSegmentMedicine.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))

                tilName.hint = getString(R.string.kegel_name_hint)
                tilDosage.hint = getString(R.string.kegel_dosage_hint)
                btnSave.backgroundTintList = ContextCompat.getColorStateList(this, R.color.accent_kegel)
                btnSave.setTextColor(ContextCompat.getColor(this, R.color.white))

                if (autoFillDefaults) {
                    if (etName.text.toString().trim().isEmpty()) {
                        etName.setText(kegelDefaultName)
                    }
                    if (etDosage.text.toString().trim().isEmpty()) {
                        etDosage.setText(kegelDefaultDosage)
                    }
                }
            } else {
                btnSegmentMedicine.setBackgroundResource(R.drawable.bg_chip_selected_blue)
                btnSegmentMedicine.setTextColor(ContextCompat.getColor(this, R.color.bg_primary))
                btnSegmentKegel.setBackgroundColor(android.graphics.Color.TRANSPARENT)
                btnSegmentKegel.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))

                tilName.hint = getString(R.string.add_item_name_hint)
                tilDosage.hint = getString(R.string.add_item_count_hit)
                btnSave.backgroundTintList = ContextCompat.getColorStateList(this, R.color.accent_medicine)
                btnSave.setTextColor(ContextCompat.getColor(this, R.color.bg_primary))

                if (autoFillDefaults) {
                    if (etName.text.toString().trim() == kegelDefaultName) {
                        etName.setText("")
                    }
                    if (etDosage.text.toString().trim() == kegelDefaultDosage) {
                        etDosage.setText("")
                    }
                }
            }
            applyCycleChips()
        }

        // 初始化 UI 状态
        applyTypeUi(autoFillDefaults = !isEditing && selectedType == MedicineType.KEGEL)

        btnSegmentMedicine.setOnClickListener {
            if (selectedType != MedicineType.MEDICINE) {
                selectedType = MedicineType.MEDICINE
                applyTypeUi(autoFillDefaults = !isEditing)
            }
        }
        btnSegmentKegel.setOnClickListener {
            if (selectedType != MedicineType.KEGEL) {
                selectedType = MedicineType.KEGEL
                applyTypeUi(autoFillDefaults = !isEditing)
            }
        }

        cardPickTime.setOnClickListener {
            TimePickerDialog(
                this,
                { _, h, m ->
                    selectedHour = h
                    selectedMinute = m
                    tvSelectedTime.text = String.format("%02d:%02d", h, m)
                },
                selectedHour,
                selectedMinute,
                true
            ).show()
        }

        chipCycleDaily.setOnClickListener { selectedCycleType = CycleType.DAILY; applyCycleChips() }
        chipCycleWeekly.setOnClickListener { selectedCycleType = CycleType.WEEKLY; applyCycleChips() }
        chipCycleMonthly.setOnClickListener { selectedCycleType = CycleType.MONTHLY; applyCycleChips() }
        chipCycleYearly.setOnClickListener { selectedCycleType = CycleType.YEARLY; applyCycleChips() }

        rowStartDate.setOnClickListener {
            val cal = Calendar.getInstance().apply { timeInMillis = selectedStartDate }
            DatePickerDialog(
                this,
                { _, year, month, dayOfMonth ->
                    val selectedCal = Calendar.getInstance().apply {
                        set(year, month, dayOfMonth, 0, 0, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    selectedStartDate = selectedCal.timeInMillis
                    tvStartDateValue.text = sdf.format(Date(selectedStartDate))
                },
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)
            ).show()
        }

        btnSave.setOnClickListener {
            val name = etName.text.toString().trim()
            val dosage = etDosage.text.toString().trim()

            if (name.isEmpty()) {
                Toast.makeText(this, getString(R.string.toast_input_medicine_name), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val appContext = applicationContext
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                if (editing != null) {
                    val updated = editing.copy(
                        name = name,
                        dosage = dosage,
                        timeHour = selectedHour,
                        timeMinute = selectedMinute,
                        startDate = selectedStartDate,
                        cycleType = selectedCycleType,
                        type = selectedType
                    )
                    db.medicineDao().update(updated)
                    AlarmHelper.setDailyAlarm(appContext, updated)
                } else {
                    val medicine = Medicine(
                        name = name,
                        dosage = dosage,
                        timeHour = selectedHour,
                        timeMinute = selectedMinute,
                        startDate = selectedStartDate,
                        cycleType = selectedCycleType,
                        type = selectedType
                    )
                    val medId = db.medicineDao().insert(medicine)
                    val newMedicine = medicine.copy(id = medId.toInt())
                    AlarmHelper.setDailyAlarm(appContext, newMedicine)
                }
            }

            sheetDialog.dismiss()
            Toast.makeText(
                this,
                getString(if (isEditing) R.string.toast_medicine_update_success else R.string.toast_medicine_add_success),
                Toast.LENGTH_SHORT
            ).show()
        }

        sheetDialog.show()
    }

    /**
     * 未来提醒 BottomSheet（结构化深色卡片列表）
     */
    private fun showFutureRemindersBottomSheet() {
        val sheetDialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.dialog_future_reminders, null)
        sheetDialog.setContentView(view)

        val rv = view.findViewById<RecyclerView>(R.id.rvFutureReminders)
        val tvEmpty = view.findViewById<TextView>(R.id.tvFutureEmpty)

        val now = System.currentTimeMillis()
        val items = allMedicines
            .map { med ->
                val nextTime = calculateNextReminderTime(med, now)
                FutureReminderItem(
                    medicine = med,
                    nextTriggerMs = nextTime,
                    formattedTime = formatFutureTimeLabel(nextTime, now),
                    relativeCountdown = formatRelativeCountdown(nextTime - now),
                    cycleLabel = cycleLabel(med.cycleType)
                )
            }
            .filter { it.nextTriggerMs > now }
            .sortedBy { it.nextTriggerMs }

        if (items.isEmpty()) {
            tvEmpty.visibility = View.VISIBLE
            rv.visibility = View.GONE
        } else {
            tvEmpty.visibility = View.GONE
            rv.visibility = View.VISIBLE
            rv.layoutManager = LinearLayoutManager(this)
            rv.adapter = FutureReminderAdapter(items)
        }

        sheetDialog.show()
    }

    private fun cycleLabel(cycleType: CycleType): String = when (cycleType) {
        CycleType.DAILY -> getString(R.string.cycle_daily)
        CycleType.WEEKLY -> getString(R.string.cycle_weekly)
        CycleType.MONTHLY -> getString(R.string.cycle_monthly)
        CycleType.YEARLY -> getString(R.string.cycle_yearly)
    }

    private fun formatFutureTimeLabel(targetMs: Long, nowMs: Long): String {
        val timeOnly = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(targetMs))
        val targetCal = Calendar.getInstance().apply { timeInMillis = targetMs }
        val todayCal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val tomorrowCal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            add(Calendar.DAY_OF_YEAR, 1)
        }

        return when {
            isSameDay(targetCal, todayCal) -> getString(R.string.future_today, timeOnly)
            isSameDay(targetCal, tomorrowCal) -> getString(R.string.future_tomorrow, timeOnly)
            else -> SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(targetMs))
        }
    }

    private fun isSameDay(a: Calendar, b: Calendar): Boolean {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    private fun formatRelativeCountdown(diffMs: Long): String {
        val totalMinutes = (diffMs / 60_000L).coerceAtLeast(0L)
        return when {
            totalMinutes < 1L -> getString(R.string.relative_soon)
            totalMinutes < 60L -> getString(R.string.relative_minutes, totalMinutes.toInt())
            totalMinutes < 24L * 60L -> {
                val hours = (totalMinutes / 60L).toInt()
                val mins = (totalMinutes % 60L).toInt()
                if (mins == 0) getString(R.string.relative_hours, hours)
                else getString(R.string.relative_hours_minutes, hours, mins)
            }
            else -> {
                val days = ((totalMinutes + 12 * 60L) / (24L * 60L)).toInt().coerceAtLeast(1)
                getString(R.string.relative_days, days)
            }
        }
    }

    private fun calculateNextReminderTime(medicine: Medicine, currentTime: Long): Long {
        val reminderCalendar = Calendar.getInstance().apply {
            timeInMillis = medicine.startDate
            set(Calendar.HOUR_OF_DAY, medicine.timeHour)
            set(Calendar.MINUTE, medicine.timeMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        while (reminderCalendar.timeInMillis <= currentTime) {
            when (medicine.cycleType) {
                CycleType.DAILY -> reminderCalendar.add(Calendar.DAY_OF_YEAR, 1)
                CycleType.WEEKLY -> reminderCalendar.add(Calendar.WEEK_OF_YEAR, 1)
                CycleType.MONTHLY -> reminderCalendar.add(Calendar.MONTH, 1)
                CycleType.YEARLY -> reminderCalendar.add(Calendar.YEAR, 1)
            }
        }
        return reminderCalendar.timeInMillis
    }

    private fun checkAndRequestPermissions() {
        val permissionsToRequest = mutableListOf<String>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                permissionsToRequest.add(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = getSystemService(ALARM_SERVICE) as android.app.AlarmManager
            if (!alarmManager.canScheduleExactAlarms()) {
                permissionsToRequest.add(android.Manifest.permission.SCHEDULE_EXACT_ALARM)
            }
        }

        if (permissionsToRequest.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, permissionsToRequest.toTypedArray(), PERMISSION_REQUEST_CODE)
        }
    }

    private fun requestIgnoreBatteryOptimization() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val powerManager = getSystemService(POWER_SERVICE) as android.os.PowerManager
            val packageName = packageName

            if (!powerManager.isIgnoringBatteryOptimizations(packageName)) {
                val intent = Intent().apply {
                    action = android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                    data = android.net.Uri.parse("package:$packageName")
                }
                startActivity(intent)
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST_CODE) {
            grantResults.forEachIndexed { index, result ->
                val permission = permissions[index]
                if (result == PackageManager.PERMISSION_GRANTED) {
                    Log.i(TAG, "权限申请成功：$permission")
                } else {
                    Log.e(TAG, "权限申请被拒绝：$permission（可能导致提醒功能失效）")
                }
            }
        }
    }

    private fun showUpdateDialog() {
        if (updateDialog?.isShowing == true) return
        updateDialog = AlertDialog.Builder(this)
            .setTitle("应用更新")
            .setMessage("正在检查更新…")
            .setPositiveButton("检查更新", null)
            .setNegativeButton("稍后", null)
            .create().also { dialog ->
                updateDialog = dialog
                dialog.setOnDismissListener { updateDialog = null }
                dialog.show()
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    if (updater.state.value.stage == UpdateStage.READY) {
                        if (packageManager.canRequestPackageInstalls()) launchUpdateInstaller()
                        else runCatching {
                            installPermission.launch(
                                Intent(
                                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    android.net.Uri.parse("package:$packageName")
                                )
                            )
                        }.onFailure { Toast.makeText(this, "无法打开安装权限设置", Toast.LENGTH_LONG).show() }
                    } else updater.checkForUpdate()
                }
                renderUpdateDialog()
            }
    }

    private fun renderUpdateDialog() {
        val dialog = updateDialog ?: return
        val state = updater.state.value
        dialog.setTitle(if (state.version.isBlank()) "应用更新" else "更新至 ${state.version}")
        val progress = if (state.stage == UpdateStage.DOWNLOADING) "\n${(state.progress * 100).toInt()}%" else ""
        val installHint = if (state.stage == UpdateStage.READY) "\n首次安装需允许安装未知应用，安装由系统确认。" else ""
        dialog.setMessage(listOf(state.notes, state.message + progress + installHint).filter { it.isNotBlank() }.joinToString("\n\n"))
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
            text = when (state.stage) {
                UpdateStage.READY -> "安装更新"
                UpdateStage.FAILED -> "重试"
                else -> "检查更新"
            }
            isEnabled = state.stage != UpdateStage.CHECKING && state.stage != UpdateStage.DOWNLOADING
        }
    }

    private fun launchUpdateInstaller() {
        runCatching { startActivity(updater.installIntent()) }
            .onFailure { Toast.makeText(this, "无法打开系统安装器，请重试", Toast.LENGTH_LONG).show() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong("promptedUpdateId", promptedUpdateId)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        updateDialog?.dismiss()
        super.onDestroy()
    }
}

private data class FutureReminderItem(
    val medicine: Medicine,
    val nextTriggerMs: Long,
    val formattedTime: String,
    val relativeCountdown: String,
    val cycleLabel: String
)

private class FutureReminderAdapter(
    private val items: List<FutureReminderItem>
) : RecyclerView.Adapter<FutureReminderAdapter.VH>() {

    inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val tvName: TextView = itemView.findViewById(R.id.tvFutureName)
        val tvTypeBadge: TextView = itemView.findViewById(R.id.tvFutureTypeBadge)
        val tvDosageCycle: TextView = itemView.findViewById(R.id.tvFutureDosageCycle)
        val tvTime: TextView = itemView.findViewById(R.id.tvFutureTime)
        val tvRelative: TextView = itemView.findViewById(R.id.tvFutureRelative)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_future_reminder, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val context = holder.itemView.context
        val isKegel = item.medicine.type == MedicineType.KEGEL

        holder.tvName.text = item.medicine.name
        if (isKegel) {
            holder.tvTypeBadge.text = context.getString(R.string.type_kegel)
            holder.tvTypeBadge.setBackgroundResource(R.drawable.bg_pill_kegel)
            holder.tvTypeBadge.setTextColor(ContextCompat.getColor(context, R.color.accent_kegel))
            holder.tvRelative.setTextColor(ContextCompat.getColor(context, R.color.accent_kegel))
        } else {
            holder.tvTypeBadge.text = context.getString(R.string.card_badge_medicine)
            holder.tvTypeBadge.setBackgroundResource(R.drawable.bg_pill_medicine)
            holder.tvTypeBadge.setTextColor(ContextCompat.getColor(context, R.color.accent_medicine))
            holder.tvRelative.setTextColor(ContextCompat.getColor(context, R.color.accent_medicine))
        }

        val dosage = item.medicine.dosage.ifBlank { "-" }
        holder.tvDosageCycle.text = "$dosage · ${item.cycleLabel}"
        holder.tvTime.text = item.formattedTime
        holder.tvRelative.text = item.relativeCountdown
    }

    override fun getItemCount(): Int = items.size
}

// ViewModel
class MedicineViewModel(private val db: MedicineDatabase) : ViewModel() {
    private val todayStartMs = MutableLiveData(startOfTodayMillis())
    val medicines = db.medicineDao().getAllMedicines()
    val todayRecords = todayStartMs.switchMap { db.recordDao().getRecordsSince(it) }

    fun refreshTodayStartIfNeeded() {
        val currentStart = startOfTodayMillis()
        if (todayStartMs.value != currentStart) {
            todayStartMs.value = currentStart
        }
    }

    private fun startOfTodayMillis(): Long {
        return Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}

// ViewModelFactory
class MedicineViewModelFactory(private val db: MedicineDatabase) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(MedicineViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return MedicineViewModel(db) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
