package com.cyeam.medicine.helper

import com.cyeam.medicine.data.CycleType
import com.cyeam.medicine.data.Medicine
import java.util.Calendar
import java.util.TimeZone

object ReminderScheduleHelper {

    fun startOfDayMillis(timeMillis: Long = System.currentTimeMillis(), timeZone: TimeZone = TimeZone.getDefault()): Long {
        return Calendar.getInstance(timeZone).apply {
            timeInMillis = timeMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    fun calculateNextReminderTime(
        medicine: Medicine,
        afterTimeMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val reminderCalendar = Calendar.getInstance(timeZone).apply {
            timeInMillis = medicine.startDate
            set(Calendar.HOUR_OF_DAY, medicine.timeHour)
            set(Calendar.MINUTE, medicine.timeMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        while (reminderCalendar.timeInMillis <= afterTimeMillis) {
            when (medicine.cycleType) {
                CycleType.DAILY -> reminderCalendar.add(Calendar.DAY_OF_YEAR, 1)
                CycleType.WEEKLY -> reminderCalendar.add(Calendar.WEEK_OF_YEAR, 1)
                CycleType.MONTHLY -> reminderCalendar.add(Calendar.MONTH, 1)
                CycleType.YEARLY -> reminderCalendar.add(Calendar.YEAR, 1)
            }
        }
        return reminderCalendar.timeInMillis
    }

    fun isScheduledForDate(
        medicine: Medicine,
        dayStartMs: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val nextOnOrAfterStart = calculateNextReminderTime(medicine, dayStartMs - 1L, timeZone)
        val nextDayStartMs = Calendar.getInstance(timeZone).apply {
            timeInMillis = dayStartMs
            add(Calendar.DAY_OF_YEAR, 1)
        }.timeInMillis
        return nextOnOrAfterStart in dayStartMs until nextDayStartMs
    }

    fun isScheduledForToday(
        medicine: Medicine,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        return isScheduledForDate(medicine, startOfDayMillis(nowMillis, timeZone), timeZone)
    }
}
