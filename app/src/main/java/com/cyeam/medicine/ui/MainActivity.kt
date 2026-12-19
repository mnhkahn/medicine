package com.cyeam.medicine.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Button
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.cyeam.medicine.update.AppUpdateViewModel
import com.cyeam.medicine.update.UpdateStage
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cyeam.medicine.R
import com.cyeam.medicine.data.CycleType
import com.cyeam.medicine.data.Medicine
import com.cyeam.medicine.data.MedicineDatabase
import com.cyeam.medicine.data.MedicineRecord
import com.cyeam.medicine.data.MedicineType
import com.cyeam.medicine.helper.AlarmHelper
import com.cyeam.medicine.kegel.KegelExerciseActivity
import com.google.android.material.floatingactionbutton.FloatingActionButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Date

class MainActivity : AppCompatActivity() {
    private val PERMISSION_REQUEST_CODE = 1001
    private val TAG = "MainActivity_TAG"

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.e(TAG, "===== MainActivity 开始启动 =====")
        setContentView(R.layout.activity_main)

        checkAndRequestPermissions()
        requestIgnoreBatteryOptimization()

        val rv = findViewById<RecyclerView>(R.id.recyclerView)
        val fab = findViewById<FloatingActionButton>(R.id.fab)

        adapter = MedicineAdapter(
            onDeleteClick = { medicine -> deleteMedicine(medicine) },
            onItemClick = { medicine ->
                if (medicine.type == MedicineType.KEGEL) {
                    startActivity(
                        KegelExerciseActivity.createIntent(
                            context = this,
                            medId = medicine.id,
                            medName = medicine.name
                        )
                    )
                } else {
                    showMedicineConfirmDialog(medicine)
                }
            }
        )
        rv.adapter = adapter
        rv.layoutManager = LinearLayoutManager(this)

        viewModel = ViewModelProvider(
            this,
            MedicineViewModelFactory(db)
        )[MedicineViewModel::class.java]

        viewModel.medicines.observe(this) {
            adapter.submitList(it)
        }

        // 绑定历史记录按钮
        val btnHistory = findViewById<com.google.android.material.floatingactionbutton.FloatingActionButton>(R.id.btn_history)
        btnHistory.setOnClickListener {
            // 跳转到服药历史页面
            startActivity(Intent(this, MedicineHistoryActivity::class.java))
        }

        // 绑定未来提醒查询按钮
        val btnFutureReminders = findViewById<com.google.android.material.floatingactionbutton.FloatingActionButton>(R.id.btn_future_reminders)
        btnFutureReminders.setOnClickListener {
            showFutureRemindersDialog()
        }

        fab.setOnClickListener {
            showAddMedicineDialog()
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

    private fun showAddMedicineDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_add, null)
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(true)
            .create()

        val rgMedicineType = dialogView.findViewById<RadioGroup>(R.id.rgMedicineType)
        val etName = dialogView.findViewById<EditText>(R.id.etName)
        val etDosage = dialogView.findViewById<EditText>(R.id.etDosage)
        val btnTime = dialogView.findViewById<Button>(R.id.btnTime)
        val btnStartDate = dialogView.findViewById<Button>(R.id.btnStartDate)
        val btnCycleType = dialogView.findViewById<Button>(R.id.btnCycleType)
        val btnSave = dialogView.findViewById<Button>(R.id.btnSave)

        var selectedType = MedicineType.MEDICINE
        var selectedHour = 8
        var selectedMinute = 0
        var selectedStartDate = Calendar.getInstance().timeInMillis // 默认今天
        var selectedCycleType = CycleType.DAILY // 默认每天

        val kegelDefaultName = getString(R.string.kegel_default_name)
        val kegelDefaultDosage = getString(R.string.kegel_default_dosage)

        rgMedicineType.setOnCheckedChangeListener { _, checkedId ->
            if (checkedId == R.id.rbTypeKegel) {
                selectedType = MedicineType.KEGEL
                etName.hint = getString(R.string.kegel_name_hint)
                etDosage.hint = getString(R.string.kegel_dosage_hint)
                if (etName.text.toString().trim().isEmpty()) {
                    etName.setText(kegelDefaultName)
                }
                if (etDosage.text.toString().trim().isEmpty()) {
                    etDosage.setText(kegelDefaultDosage)
                }
            } else {
                selectedType = MedicineType.MEDICINE
                etName.hint = getString(R.string.add_item_name_hint)
                etDosage.hint = getString(R.string.add_item_count_hit)
                if (etName.text.toString().trim() == kegelDefaultName) {
                    etName.setText("")
                }
                if (etDosage.text.toString().trim() == kegelDefaultDosage) {
                    etDosage.setText("")
                }
            }
        }
        
        // 初始化按钮文本（使用多语言）
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
        btnStartDate.text = getString(R.string.select_start_date) + ": " + sdf.format(Date(selectedStartDate))
        btnCycleType.text = getString(R.string.reminder_period_text) + getString(R.string.cycle_daily)

        // 时间选择
        btnTime.setOnClickListener {
            val cal = Calendar.getInstance()
            TimePickerDialog(this, { _, h, m ->
                selectedHour = h
                selectedMinute = m
                btnTime.text = String.format("%02d:%02d", h, m)
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
        }

        // 开始日期选择
        btnStartDate.setOnClickListener {
            val cal = Calendar.getInstance()
            cal.timeInMillis = selectedStartDate
            DatePickerDialog(
                this,
                DatePickerDialog.OnDateSetListener {
                    _, year, month, dayOfMonth ->
                    val selectedCal = Calendar.getInstance()
                    selectedCal.set(year, month, dayOfMonth, 0, 0, 0)
                    selectedCal.set(Calendar.MILLISECOND, 0)
                    selectedStartDate = selectedCal.timeInMillis
                    
                    val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                    btnStartDate.text = getString(R.string.select_start_date) + ": " + sdf.format(Date(selectedStartDate))
                },
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)
            ).show()
        }

        // 周期类型选择
        btnCycleType.setOnClickListener {
            val items = arrayOf(
                getString(R.string.cycle_daily),
                getString(R.string.cycle_weekly),
                getString(R.string.cycle_monthly),
                getString(R.string.cycle_yearly)
            )
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.title_select_cycle))
                .setItems(items) { _, which ->
                    selectedCycleType = when (which) {
                        0 -> CycleType.DAILY
                        1 -> CycleType.WEEKLY
                        2 -> CycleType.MONTHLY
                        3 -> CycleType.YEARLY
                        else -> CycleType.DAILY
                    }
                    btnCycleType.text = getString(R.string.reminder_period_text) + items[which]
                }
                .show()
        }

        btnSave.setOnClickListener {
            val name = etName.text.toString().trim()
            val dosage = etDosage.text.toString().trim()

            if (name.isEmpty()) {
                Toast.makeText(this, getString(R.string.toast_input_medicine_name), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            CoroutineScope(Dispatchers.IO).launch {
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
                AlarmHelper.setDailyAlarm(this@MainActivity, newMedicine)
            }

            dialog.dismiss()
            Toast.makeText(this, getString(R.string.toast_medicine_add_success), Toast.LENGTH_SHORT).show()
        }

        dialog.show()
    }

    private fun deleteMedicine(medicine: Medicine) {
        CoroutineScope(Dispatchers.IO).launch {
            db.medicineDao().delete(medicine)
            AlarmHelper.cancelAlarm(this@MainActivity, medicine.id)
        }
        Toast.makeText(this, getString(R.string.toast_medicine_delete_success), Toast.LENGTH_SHORT).show()
    }

    private fun showFutureRemindersDialog() {
        CoroutineScope(Dispatchers.IO).launch {
            val allMedicines = db.medicineDao().getAllMedicinesSync()
            val futureReminders = mutableListOf<Pair<Long, String>>() // 存储 (提醒时间, 提醒信息)
            val currentTime = System.currentTimeMillis()

            for (medicine in allMedicines) {
                // 计算下一次提醒时间
                val nextReminderTime = calculateNextReminderTime(medicine, currentTime)
                if (nextReminderTime > currentTime) {
                    val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                    val reminderTimeStr = sdf.format(Date(nextReminderTime))
                    val cycleTypeStr = when (medicine.cycleType) {
                        CycleType.DAILY -> getString(R.string.cycle_daily)
                        CycleType.WEEKLY -> getString(R.string.cycle_weekly)
                        CycleType.MONTHLY -> getString(R.string.cycle_monthly)
                        CycleType.YEARLY -> getString(R.string.cycle_yearly)
                    }
                    val reminderInfo = "${medicine.name}（${medicine.dosage}）\n${getString(R.string.next_reminder_text)}$reminderTimeStr\n${getString(R.string.reminder_period_text)}$cycleTypeStr"
                    futureReminders.add(Pair(nextReminderTime, reminderInfo))
                }
            }

            // 按照提醒时间排序，最近的放在前面
            futureReminders.sortBy { it.first }

            runOnUiThread {
                val dialogBuilder = androidx.appcompat.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle(getString(R.string.dialog_title_future_reminders))

                if (futureReminders.isEmpty()) {
                    dialogBuilder.setMessage(getString(R.string.no_future_reminders))
                } else {
                    val message = futureReminders.map { it.second }.joinToString("\n\n")
                    dialogBuilder.setMessage(message)
                }

                dialogBuilder.setPositiveButton(getString(R.string.btn_confirm)) { dialog, _ ->
                    dialog.dismiss()
                }

                dialogBuilder.show()
            }
        }
    }

    private fun calculateNextReminderTime(medicine: Medicine, currentTime: Long): Long {
        val calendar = Calendar.getInstance()
        calendar.timeInMillis = currentTime

        val reminderCalendar = Calendar.getInstance()
        reminderCalendar.timeInMillis = medicine.startDate
        reminderCalendar.set(Calendar.HOUR_OF_DAY, medicine.timeHour)
        reminderCalendar.set(Calendar.MINUTE, medicine.timeMinute)
        reminderCalendar.set(Calendar.SECOND, 0)
        reminderCalendar.set(Calendar.MILLISECOND, 0)

        // 如果提醒时间已过，计算下一次提醒时间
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

    private fun showMedicineConfirmDialog(medicine: Medicine) {
        val dialogBuilder = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_title_medicine_confirm))
            .setMessage(getString(R.string.dialog_message_medicine_confirm, medicine.name, medicine.dosage))
            .setPositiveButton(getString(R.string.had_medicine)) { dialog, _ ->
                // 记录服药历史
                CoroutineScope(Dispatchers.IO).launch {
                    val record = MedicineRecord(
                        medicineId = medicine.id,
                        medicineName = medicine.name,
                        takeTime = System.currentTimeMillis(),
                        isCompleted = true
                    )
                    db.recordDao().insertRecord(record)
                }
                Toast.makeText(this, getString(R.string.toast_medicine_taken_record_added), Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.btn_cancel)) { dialog, _ ->
                dialog.dismiss()
            }

        dialogBuilder.show()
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

    // 显示右上角菜单
    override fun onCreateOptionsMenu(menu: android.view.Menu?): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    // 点击菜单跳转历史页面
    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        if (item.itemId == R.id.menu_update) {
            showUpdateDialog()
            if (updater.state.value.stage == UpdateStage.IDLE || updater.state.value.stage == UpdateStage.FAILED) {
                updater.checkForUpdate()
            }
            return true
        }
        if (item.itemId == R.id.menu_history) {
            startActivity(android.content.Intent(this, MedicineHistoryActivity::class.java))
            return true
        }
        return super.onOptionsItemSelected(item)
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
                            installPermission.launch(Intent(
                                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                android.net.Uri.parse("package:$packageName")
                            ))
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

// ViewModel
class MedicineViewModel(private val db: MedicineDatabase) : ViewModel() {
    val medicines = db.medicineDao().getAllMedicines()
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
