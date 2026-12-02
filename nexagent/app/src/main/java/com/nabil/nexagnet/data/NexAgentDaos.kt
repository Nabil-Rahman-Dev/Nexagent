package com.nabil.nexagnet.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversation_messages ORDER BY timestamp ASC")
    fun observeMessages(): Flow<List<ConversationMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ConversationMessageEntity): Long

    @Query("SELECT * FROM conversation_messages ORDER BY timestamp DESC, id DESC LIMIT :limit")
    suspend fun recentMessages(limit: Int): List<ConversationMessageEntity>

    @Query("DELETE FROM conversation_messages WHERE id NOT IN (SELECT id FROM conversation_messages ORDER BY timestamp DESC, id DESC LIMIT :keep)")
    suspend fun pruneKeepingLatest(keep: Int)

    @Query("DELETE FROM conversation_messages")
    suspend fun clearConversation()
}

@Dao
interface TaskRecordDao {
    @Query("SELECT * FROM task_records ORDER BY updatedAt DESC")
    fun observeAllTasks(): Flow<List<TaskRecordEntity>>

    @Query("SELECT * FROM task_records WHERE state IN ('PENDING','PLANNING','RUNNING','WAITING_FOR_PERMISSION','WAITING_FOR_CONFIRMATION') ORDER BY updatedAt DESC")
    fun observeActiveTasks(): Flow<List<TaskRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: TaskRecordEntity)

    @Query("UPDATE task_records SET state = :newState, resultSummary = :resultSummary, errorMessage = :errorMessage, updatedAt = :updatedAt WHERE id = :taskId")
    suspend fun updateTaskState(
        taskId: String,
        newState: String,
        resultSummary: String,
        errorMessage: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM task_records WHERE state IN ('COMPLETED','FAILED','CANCELLED')")
    suspend fun clearCompletedTasks()
}

@Dao
interface MemoryEntryDao {
    @Query("SELECT * FROM memory_entries ORDER BY updatedAt DESC")
    fun observeAllMemories(): Flow<List<MemoryEntryEntity>>

    @Query("SELECT * FROM memory_entries WHERE memoryKey LIKE '%' || :query || '%' OR memoryValue LIKE '%' || :query || '%' ORDER BY usageCount DESC")
    fun searchMemories(query: String): Flow<List<MemoryEntryEntity>>

    @Query("SELECT * FROM memory_entries WHERE category != 'CONTACT_THREAD' AND (expiresAt IS NULL OR expiresAt > :now) ORDER BY usageCount DESC, updatedAt DESC LIMIT :limit")
    suspend fun topMemories(limit: Int, now: Long = System.currentTimeMillis()): List<MemoryEntryEntity>

    @Query("SELECT * FROM memory_entries WHERE memoryKey = :key LIMIT 1")
    suspend fun findByKey(key: String): MemoryEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemory(entry: MemoryEntryEntity): Long

    @Update
    suspend fun updateMemory(entry: MemoryEntryEntity)

    @Query("DELETE FROM memory_entries WHERE id = :id")
    suspend fun deleteMemoryById(id: Long)

    @Query("DELETE FROM memory_entries WHERE expiresAt IS NOT NULL AND expiresAt < :now")
    suspend fun deleteExpiredMemories(now: Long = System.currentTimeMillis()): Int

    @Query("DELETE FROM memory_entries")
    suspend fun clearAllMemories()
}

@Dao
interface SecurityAuditDao {
    @Query("SELECT * FROM security_audit_logs ORDER BY timestamp DESC LIMIT 200")
    fun observeAuditLogs(): Flow<List<SecurityAuditLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: SecurityAuditLogEntity): Long

    @Query("DELETE FROM security_audit_logs")
    suspend fun clearLogs()
}
