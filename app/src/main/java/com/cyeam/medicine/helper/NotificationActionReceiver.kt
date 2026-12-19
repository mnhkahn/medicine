package com.cyeam.medicine.helper

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import com.cyeam.medicine.data.MedicineDatabase
import com.cyeam.medicine.data.MedicineRecord
import com.cyeam.medicine.data.MedicineType
import com.google.firebase.analytics.FirebaseAnalytics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_TAKE = "ACTION_TAKE_MEDICINE"
        const val ACTION_LATER = "ACTION_REMIND_LATER"
        private const val ACTION_SNOOZED = "ACTION_SHOW_SNOOZED_MEDICINE"
        const val EXTRA_NOTIFICATION_ID = "NOTIFICATION_ID"
        const val EXTRA_MED_ID = "MED_ID"
        const val EXTRA_MED_NAME = "MED_NAME"
        const val EXTRA_MED_DOSAGE = "MED_DOSAGE"
        const val EXTRA_MED_TYPE = "MED_TYPE"
        private const val TAG = "NotificationAction"

        fun cancelSnooze(context: Context, notificationId: Int) {
            if (notificationId <= 0) return
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val reminder = Intent(context, NotificationActionReceiver::class.java).apply {
                action = ACTION_SNOOZED
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                notificationId,
                reminder,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager.cancel(pendingIntent)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        val medId = intent.getIntExtra(EXTRA_MED_ID, 0)
        val medName = intent.getStringExtra(EXTRA_MED_NAME) ?: ""
        val medDosage = intent.getStringExtra(EXTRA_MED_DOSAGE) ?: ""
        val medType = runCatching {
            MedicineType.valueOf(intent.getStringExtra(EXTRA_MED_TYPE).orEmpty())
        }.getOrDefault(MedicineType.MEDICINE)
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        when (intent.action) {
            ACTION_TAKE -> {
                // 广播完成前保护异步写入；只有保存成功，才关闭通知并记录完成事件。
                val pendingResult = goAsync()
                val appContext = context.applicationContext
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        MedicineDatabase.getDatabase(appContext).recordDao().insertRecord(
                            MedicineRecord(
                                medicineId = medId,
                                medicineName = medName,
                                takeTime = System.currentTimeMillis(),
                                isCompleted = true
                            )
                        )
                        alarmManager.cancel(snoozePendingIntent(appContext, intent, notificationId))
                        notificationManager.cancel(notificationId)
                        logAction(appContext, "medicine_taken")
                    } catch (e: Exception) {
                        Log.e(TAG, "Could not save medicine confirmation", e)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            ACTION_LATER -> {
                val reminder = snoozePendingIntent(context, intent, notificationId)
                val triggerAt = SystemClock.elapsedRealtime() + 15 * 60 * 1000L
                // 系统闹钟可以在进程被回收后继续提醒，不影响原有的周期闹钟。
                try {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()) {
                        alarmManager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, reminder)
                    } else {
                        alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, reminder)
                    }
                } catch (_: SecurityException) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, reminder)
                }
                notificationManager.cancel(notificationId)
                logAction(context, "medicine_reminder_snoozed")
            }
            ACTION_SNOOZED -> NotificationHelper.showUnDismissibleNotification(
                context, notificationId, medName, medDosage, medType
            )
        }
    }

    private fun snoozePendingIntent(context: Context, original: Intent, notificationId: Int): PendingIntent {
        val reminder = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_SNOOZED
            putExtras(original)
        }
        return PendingIntent.getBroadcast(
            context, notificationId, reminder,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun logAction(context: Context, event: String) {
        // 仅记录操作和入口，避免将药名、剂量等健康信息发送到 Analytics。
        try {
            FirebaseAnalytics.getInstance(context.applicationContext).logEvent(event, Bundle().apply {
                putString("source", "notification")
            })
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not log notification action", e)
        }
    }
}
