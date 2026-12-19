package com.cyeam.medicine.data

import androidx.room.TypeConverter

// 周期类型枚举
enum class CycleType {
    DAILY,   // 每天
    WEEKLY,  // 每周
    MONTHLY, // 每月
    YEARLY   // 每年
}

// 提醒项目类型枚举
enum class MedicineType {
    MEDICINE, // 普通药品
    KEGEL     // 提肛训练
}

// Room 类型转换器，用于处理枚举类型
class Converters {
    @TypeConverter
    fun fromCycleType(cycleType: CycleType): String {
        return cycleType.name
    }

    @TypeConverter
    fun toCycleType(value: String): CycleType {
        return runCatching { CycleType.valueOf(value) }.getOrDefault(CycleType.DAILY)
    }

    @TypeConverter
    fun fromMedicineType(type: MedicineType): String {
        return type.name
    }

    @TypeConverter
    fun toMedicineType(value: String?): MedicineType {
        if (value.isNullOrBlank()) return MedicineType.MEDICINE
        return runCatching { MedicineType.valueOf(value) }.getOrDefault(MedicineType.MEDICINE)
    }
}
