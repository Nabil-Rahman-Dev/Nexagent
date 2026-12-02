package com.nabil.nexagnet.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ConversationMessageEntity::class,
        TaskRecordEntity::class,
        MemoryEntryEntity::class,
        SecurityAuditLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class NexAgentDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
    abstract fun taskRecordDao(): TaskRecordDao
    abstract fun memoryEntryDao(): MemoryEntryDao
    abstract fun securityAuditDao(): SecurityAuditDao

    companion object {
        @Volatile
        private var instance: NexAgentDatabase? = null

        fun getInstance(context: Context): NexAgentDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    NexAgentDatabase::class.java,
                    "nexagent_local.db"
                ).build().also { instance = it }
            }
        }
    }
}
