package com.nabil.nexagnet.data

import com.nabil.nexagnet.security.SecurityPolicyValidator
import kotlinx.coroutines.flow.Flow

/**
 * Memory & Audit Repository backing the Memory Agent and Security Agent.
 * Strictly blocks storing OTPs, passwords, or API keys in memory or logs.
 */
class MemoryRepository(
    private val conversationDao: ConversationDao,
    private val taskRecordDao: TaskRecordDao,
    private val memoryEntryDao: MemoryEntryDao,
    private val securityAuditDao: SecurityAuditDao
) {
    val messages: Flow<List<ConversationMessageEntity>> = conversationDao.observeMessages()
    val allTasks: Flow<List<TaskRecordEntity>> = taskRecordDao.observeAllTasks()
    val activeTasks: Flow<List<TaskRecordEntity>> = taskRecordDao.observeActiveTasks()
    val memories: Flow<List<MemoryEntryEntity>> = memoryEntryDao.observeAllMemories()
    val auditLogs: Flow<List<SecurityAuditLogEntity>> = securityAuditDao.observeAuditLogs()

    suspend fun addMessage(
        role: String,
        content: String,
        language: String = "en",
        routeMode: String = "LOCAL_ENGINE",
        agentTrace: String = ""
    ) {
        val safeContent = SecurityPolicyValidator.redactSensitiveText(content)
        conversationDao.insertMessage(
            ConversationMessageEntity(
                role = role,
                content = safeContent,
                language = language,
                routeMode = routeMode,
                agentTrace = agentTrace
            )
        )
    }

    suspend fun clearConversation() = conversationDao.clearConversation()

    /** Newest-last list of the most recent chat messages (user + assistant) for brain context. */
    suspend fun recentConversation(limit: Int): List<ConversationMessageEntity> =
        conversationDao.recentMessages(limit).asReversed()

    suspend fun pruneConversation(keep: Int = 400) = conversationDao.pruneKeepingLatest(keep)

    suspend fun topMemories(limit: Int): List<MemoryEntryEntity> = memoryEntryDao.topMemories(limit)

    /** Per-contact rolling chat transcript used by message auto-reply (stored as CONTACT_THREAD memory). */
    suspend fun readContactThread(threadKey: String): List<String> =
        memoryEntryDao.findByKey("thread:$threadKey")?.memoryValue?.split("\n")?.filter { it.isNotBlank() }.orEmpty()

    suspend fun appendContactThread(threadKey: String, line: String, maxLines: Int = 12) {
        val lines = (readContactThread(threadKey) + line.replace("\n", " ").take(300)).takeLast(maxLines)
        saveMemory("CONTACT_THREAD", "thread:$threadKey", lines.joinToString("\n"), expiresInDays = 30)
    }

    suspend fun upsertTask(task: TaskRecordEntity) = taskRecordDao.upsertTask(task)

    suspend fun updateTaskState(
        taskId: String,
        state: String,
        resultSummary: String = "",
        errorMessage: String = ""
    ) = taskRecordDao.updateTaskState(taskId, state, resultSummary, errorMessage)

    suspend fun clearCompletedTasks() = taskRecordDao.clearCompletedTasks()

    /**
     * Saves or reinforces a user memory entry. Returns false if blocked by Security Policy (e.g., OTP/password).
     */
    suspend fun saveMemory(
        category: String,
        key: String,
        value: String,
        expiresInDays: Int? = null
    ): Boolean {
        if (!SecurityPolicyValidator.canStoreInMemory(key, value)) {
            logSecurityEvent(
                eventType = "MEMORY_GUARD",
                agentName = "Security Agent",
                skillId = "memory_store",
                decision = "BLOCKED",
                detail = "Blocked attempt to store sensitive credential/OTP pattern in memory key '$key'."
            )
            return false
        }

        val now = System.currentTimeMillis()
        val expiresAt = expiresInDays?.let { now + it * 86_400_000L }
        val existing = memoryEntryDao.findByKey(key.trim())
        if (existing != null) {
            memoryEntryDao.updateMemory(
                existing.copy(
                    category = category,
                    memoryValue = value.trim(),
                    usageCount = existing.usageCount + 1,
                    expiresAt = expiresAt ?: existing.expiresAt,
                    updatedAt = now
                )
            )
        } else {
            memoryEntryDao.insertMemory(
                MemoryEntryEntity(
                    category = category,
                    memoryKey = key.trim(),
                    memoryValue = value.trim(),
                    expiresAt = expiresAt,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        return true
    }

    suspend fun updateMemoryEntry(entry: MemoryEntryEntity): Boolean {
        if (!SecurityPolicyValidator.canStoreInMemory(entry.memoryKey, entry.memoryValue)) {
            return false
        }
        memoryEntryDao.updateMemory(entry.copy(updatedAt = System.currentTimeMillis()))
        return true
    }

    suspend fun deleteMemory(id: Long) = memoryEntryDao.deleteMemoryById(id)

    suspend fun purgeExpiredMemories(): Int = memoryEntryDao.deleteExpiredMemories()

    suspend fun clearAllMemories() = memoryEntryDao.clearAllMemories()

    suspend fun logSecurityEvent(
        eventType: String,
        agentName: String,
        skillId: String,
        decision: String,
        detail: String
    ) {
        val redacted = SecurityPolicyValidator.redactSensitiveText(detail)
        securityAuditDao.insertLog(
            SecurityAuditLogEntity(
                eventType = eventType,
                agentName = agentName,
                skillId = skillId,
                decision = decision,
                detail = redacted
            )
        )
    }

    suspend fun clearAuditLogs() = securityAuditDao.clearLogs()
}
