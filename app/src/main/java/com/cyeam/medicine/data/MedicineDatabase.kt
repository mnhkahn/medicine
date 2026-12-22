package com.cyeam.medicine.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Medicine::class, MedicineRecord::class, ExerciseRecord::class, HealthSyncTask::class],
    version = 5,
    exportSchema = true // 开启Schema导出，方便后续迁移
)
@TypeConverters(Converters::class)
abstract class MedicineDatabase : RoomDatabase() {
    abstract fun medicineDao(): MedicineDao
    abstract fun recordDao(): RecordDao
    abstract fun exerciseRecordDao(): ExerciseRecordDao
    abstract fun healthSyncTaskDao(): HealthSyncTaskDao

    companion object {
        // 定义数据库迁移规则（版本1→2，新增MedicineRecord表）
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // 创建服药历史表（和实体类结构一致）
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `medicine_records` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `medicineId` INTEGER NOT NULL,
                        `medicineName` TEXT NOT NULL,
                        `takeTime` INTEGER NOT NULL,
                        `isCompleted` INTEGER NOT NULL
                    )
                """.trimIndent()
                )
            }
        }

        // 定义数据库迁移规则（版本2→3，新增startDate和cycleType字段）
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                // 新增startDate字段，默认值为2025年3月13日，NOT NULL
                database.execSQL("ALTER TABLE medicines ADD COLUMN startDate INTEGER NOT NULL DEFAULT 1741872000000")
                // 新增cycleType字段，默认值为DAILY，NOT NULL
                database.execSQL("ALTER TABLE medicines ADD COLUMN cycleType TEXT NOT NULL DEFAULT 'DAILY'")
            }
        }

        // 定义数据库迁移规则（版本3→4，新增type字段区分普通药品与提肛训练）
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE medicines ADD COLUMN type TEXT NOT NULL DEFAULT 'MEDICINE'")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `exercise_records` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `uuid` TEXT NOT NULL,
                        `medicineId` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `startedAt` INTEGER NOT NULL,
                        `endedAt` INTEGER NOT NULL,
                        `activeDurationMs` INTEGER NOT NULL,
                        `difficulty` TEXT NOT NULL,
                        `repetitions` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_exercise_records_uuid` ON `exercise_records` (`uuid`)")
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `health_sync_tasks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `exerciseUuid` TEXT NOT NULL,
                        `provider` TEXT NOT NULL,
                        `remoteId` TEXT,
                        `status` TEXT NOT NULL,
                        `attempts` INTEGER NOT NULL,
                        `lastError` TEXT,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                database.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_health_sync_tasks_exerciseUuid_provider` ON `health_sync_tasks` (`exerciseUuid`, `provider`)")
            }
        }

        @Volatile
        private var INSTANCE: MedicineDatabase? = null

        fun getDatabase(context: Context): MedicineDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    MedicineDatabase::class.java,
                    "cyeam_medicine_db" // 数据库文件名固定，升级不改名
                )
                    // 关键：添加迁移规则，替代破坏性迁移
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    // 仅当迁移规则缺失时，才允许破坏性迁移（兜底，避免崩溃）
                    .fallbackToDestructiveMigrationOnDowngrade()
                    .allowMainThreadQueries() // 新手友好，正式版可替换为协程
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}