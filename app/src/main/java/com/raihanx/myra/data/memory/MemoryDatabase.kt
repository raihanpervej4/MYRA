package com.raihanx.myra.data.memory

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.raihanx.myra.data.contacts.PersonalContactDao
import com.raihanx.myra.data.contacts.PersonalContactEntity
import com.raihanx.myra.data.memory.timetravel.MemorySummaryEntity
import com.raihanx.myra.data.memory.timetravel.TimeTravelMemoryDao
import com.raihanx.myra.data.memory.timetravel.TimeTravelMemoryEntity
import com.raihanx.myra.devstudio.build.BuildTaskDao
import com.raihanx.myra.devstudio.build.BuildTaskEntity
import com.raihanx.myra.devstudio.data.DevProjectDao
import com.raihanx.myra.devstudio.data.DevProjectEntity

@Database(
    entities = [
        MemoryEntity::class,
        DevProjectEntity::class,
        TimeTravelMemoryEntity::class,
        MemorySummaryEntity::class,
        BuildTaskEntity::class,
        PersonalContactEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class MemoryDatabase : RoomDatabase() {

    abstract fun memoryDao(): MemoryDao
    abstract fun devProjectDao(): DevProjectDao
    abstract fun timeTravelMemoryDao(): TimeTravelMemoryDao
    abstract fun buildTaskDao(): BuildTaskDao
    abstract fun personalContactDao(): PersonalContactDao

    companion object {
        private const val DATABASE_NAME = "jarvis_memory.db"

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS dev_projects (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        projectType TEXT NOT NULL,
                        rootPath TEXT NOT NULL,
                        packageName TEXT NOT NULL,
                        languages TEXT NOT NULL,
                        frameworks TEXT NOT NULL,
                        dependenciesSummary TEXT NOT NULL,
                        lastBuildStatus TEXT NOT NULL,
                        lastBuildError TEXT NOT NULL,
                        completedFeatures TEXT NOT NULL,
                        pendingTasks TEXT NOT NULL,
                        lastWorkingSummary TEXT NOT NULL,
                        latestApkPath TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS time_travel_memories (
                        id TEXT NOT NULL PRIMARY KEY,
                        timestamp INTEGER NOT NULL,
                        dateKey TEXT NOT NULL,
                        category TEXT NOT NULL,
                        projectId TEXT NOT NULL,
                        projectName TEXT NOT NULL,
                        content TEXT NOT NULL,
                        importanceScore INTEGER NOT NULL,
                        completionStatus TEXT NOT NULL,
                        isCurrent INTEGER NOT NULL,
                        topicKey TEXT NOT NULL,
                        relatedMemoryIds TEXT NOT NULL,
                        keywords TEXT NOT NULL,
                        embeddingJson TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_time_travel_memories_timestamp ON time_travel_memories(timestamp)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_time_travel_memories_dateKey ON time_travel_memories(dateKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_time_travel_memories_category ON time_travel_memories(category)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_time_travel_memories_projectId ON time_travel_memories(projectId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_time_travel_memories_isCurrent ON time_travel_memories(isCurrent)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS memory_summaries (
                        id TEXT NOT NULL PRIMARY KEY,
                        sessionDateKey TEXT NOT NULL,
                        projectId TEXT NOT NULL,
                        projectName TEXT NOT NULL,
                        mainDiscussion TEXT NOT NULL,
                        importantDecisions TEXT NOT NULL,
                        projectState TEXT NOT NULL,
                        completedWork TEXT NOT NULL,
                        pendingWork TEXT NOT NULL,
                        nextAction TEXT NOT NULL,
                        linkedMemoryIds TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_summaries_sessionDateKey ON memory_summaries(sessionDateKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_summaries_projectId ON memory_summaries(projectId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_summaries_createdAt ON memory_summaries(createdAt)")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS build_tasks (
                        taskId TEXT NOT NULL PRIMARY KEY,
                        projectName TEXT NOT NULL,
                        projectPath TEXT NOT NULL,
                        projectType TEXT NOT NULL,
                        packageName TEXT NOT NULL,
                        buildType TEXT NOT NULL,
                        status TEXT NOT NULL,
                        currentStage TEXT NOT NULL,
                        startTimeMs INTEGER NOT NULL,
                        completionTimeMs INTEGER,
                        errorSummary TEXT,
                        apkOutputPath TEXT,
                        apkSizeBytes INTEGER,
                        buildLogs TEXT NOT NULL,
                        commandListJson TEXT NOT NULL,
                        zipSha256 TEXT NOT NULL,
                        retryCount INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_build_tasks_status ON build_tasks(status)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_build_tasks_zipSha256 ON build_tasks(zipSha256)")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS personal_contacts (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        phoneNumber TEXT NOT NULL,
                        normalizedPhone TEXT NOT NULL,
                        aliases TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_personal_contacts_normalizedPhone ON personal_contacts(normalizedPhone)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_personal_contacts_name ON personal_contacts(name)")
            }
        }

        @Volatile
        private var instance: MemoryDatabase? = null

        fun getInstance(context: Context): MemoryDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MemoryDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
