package com.nabil.nexagnet.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "conversation_messages")
data class ConversationMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String, // USER, ASSISTANT, SYSTEM, PLAN
    val content: String,
    val language: String = "en",
    val routeMode: String = "LOCAL_ENGINE",
    val agentTrace: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "task_records")
data class TaskRecordEntity(
    @PrimaryKey val id: String,
    val title: String,
    val command: String,
    val state: String, // TaskExecutionState.name
    val stepsSummary: String,
    val currentStepIndex: Int = 0,
    val totalSteps: Int = 0,
    val resultSummary: String = "",
    val errorMessage: String = "",
    val routeMode: String = "LOCAL_ENGINE",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "memory_entries")
data class MemoryEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String, // PREFERENCE, CONTACT_NICKNAME, COMMAND_HABIT, CUSTOM_ROUTINE, CONTEXT_FACT
    val memoryKey: String,
    val memoryValue: String,
    val usageCount: Int = 1,
    val expiresAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "security_audit_logs")
data class SecurityAuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val eventType: String, // TOOL_VALIDATION, API_KEY_OP, EMERGENCY_STOP, CONFIRMATION, PERMISSION_CHECK
    val agentName: String,
    val skillId: String,
    val decision: String, // ALLOWED, BLOCKED, CONFIRMED, DENIED, INFO
    val detail: String,
    val timestamp: Long = System.currentTimeMillis()
)
