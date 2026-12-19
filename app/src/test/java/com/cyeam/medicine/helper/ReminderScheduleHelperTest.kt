package com.cyeam.medicine.helper

import com.cyeam.medicine.data.CycleType
import com.cyeam.medicine.data.Medicine
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ReminderScheduleHelperTest {

    private val tz: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

    private fun millisOf(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0): Long {
        return Calendar.getInstance(tz).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun dailyReminderStartedEarlier_isScheduledForToday() {
        val med = Medicine(
            id = 1,
            name = "维D",
            dosage = "1粒",
            timeHour = 8,
            timeMinute = 0,
            startDate = millisOf(2026, 12, 1),
            cycleType = CycleType.DAILY
        )
        val today = millisOf(2026, 12, 19, 19, 0)
        assertTrue(ReminderScheduleHelper.isScheduledForToday(med, today, tz))
    }

    @Test
    fun monthlyReminderOnDifferentDay_isNotScheduledForToday() {
        val med = Medicine(
            id = 2,
            name = "月度任务",
            dosage = "1次",
            timeHour = 9,
            timeMinute = 0,
            startDate = millisOf(2026, 12, 1),
            cycleType = CycleType.MONTHLY
        )
        val today = millisOf(2026, 12, 19, 19, 0)
        assertFalse(ReminderScheduleHelper.isScheduledForToday(med, today, tz))
    }

    @Test
    fun monthlyReminderOnMatchingDay_isScheduledForToday() {
        val med = Medicine(
            id = 3,
            name = "月度任务",
            dosage = "1次",
            timeHour = 9,
            timeMinute = 0,
            startDate = millisOf(2026, 11, 19),
            cycleType = CycleType.MONTHLY
        )
        val today = millisOf(2026, 12, 19, 19, 0)
        assertTrue(ReminderScheduleHelper.isScheduledForToday(med, today, tz))
    }

    @Test
    fun futureStartDate_isNotScheduledForToday() {
        val med = Medicine(
            id = 4,
            name = "未来任务",
            dosage = "1次",
            timeHour = 8,
            timeMinute = 0,
            startDate = millisOf(2026, 12, 25),
            cycleType = CycleType.DAILY
        )
        val today = millisOf(2026, 12, 19, 19, 0)
        assertFalse(ReminderScheduleHelper.isScheduledForToday(med, today, tz))
    }

    @Test
    fun midnightReminderToday_isScheduledForToday() {
        val med = Medicine(
            id = 5,
            name = "零点任务",
            dosage = "1次",
            timeHour = 0,
            timeMinute = 0,
            startDate = millisOf(2026, 12, 19),
            cycleType = CycleType.DAILY
        )
        val today = millisOf(2026, 12, 19, 19, 0)
        assertTrue(ReminderScheduleHelper.isScheduledForToday(med, today, tz))
    }
}
