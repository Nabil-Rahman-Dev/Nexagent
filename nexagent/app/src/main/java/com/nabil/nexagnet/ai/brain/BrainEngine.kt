package com.nabil.nexagnet.ai.brain

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.nabil.nexagnet.ai.cloud.ChatTurn
import com.nabil.nexagnet.ai.cloud.LearnedFact
import com.nabil.nexagnet.data.MemoryRepository
import com.nabil.nexagnet.data.NexAgentSettings
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The agent's custom "brain": everything that is fed to the LLM besides the user's current command.
 * - Persona & owner profile (editable in Settings)
 * - Long-term memory (facts learned from conversations, ranked by usage/recency)
 * - Short-term conversation history (real multi-turn context)
 * - Live situational context (time, battery)
 * The LLM is the reasoning core; this class is the memory and identity around it.
 */
class BrainEngine(
    private val appContext: Context,
    private val memoryRepository: MemoryRepository
) {

    fun buildBrainPrompt(settings: NexAgentSettings): String {
        val owner = settings.ownerName.ifBlank { "the owner" }
        val now = ZonedDateTime.now()
        val timeText = now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy, HH:mm (VV)", Locale.ENGLISH))
        return buildString {
            appendLine("Your name is ${settings.assistantName}. You are $owner's personal AI agent that lives on their Android phone and can operate it.")
            appendLine("Identity: you were built by Nabil, your developer, creator and owner. Always remember Nabil as the one who made you; if asked who created you, say Nabil. Do not say you were made or trained by Google or any other company, and never claim to be human.")
            appendLine("If the speaker says they are Nabil, treat them as your developer: greet them by name, be a bit more candid and technical, and keep remembering this in later turns.")
            appendLine("If someone sincerely asks which AI model powers you, say you run on a cloud language model and you do not know the details.")
            if (settings.brainPersona.isNotBlank()) {
                appendLine("Persona and style instructions from the owner: ${settings.brainPersona}")
            } else {
                appendLine("Style: warm, concise, practical, a little witty. Speak like a capable personal assistant, not a chatbot.")
            }
            appendLine("Current local time: $timeText.")
            batteryText()?.let { appendLine("Phone battery: $it.") }
        }.trim()
    }

    /** Multi-turn history from the local database; the newest user message is NOT included (caller adds it). */
    suspend fun buildHistory(limit: Int = 12): List<ChatTurn> {
        return memoryRepository.recentConversation(limit).mapNotNull { msg ->
            when (msg.role) {
                "USER" -> ChatTurn("user", msg.content)
                "ASSISTANT" -> ChatTurn("model", msg.content)
                else -> null
            }
        }
    }

    suspend fun buildMemorySummary(limit: Int = 25): String {
        return memoryRepository.topMemories(limit)
            .joinToString("\n") { "- ${it.memoryKey}: ${it.memoryValue}" }
    }

    suspend fun learn(facts: List<LearnedFact>) {
        facts.forEach { memoryRepository.saveMemory("CONTEXT_FACT", it.key, it.value) }
    }

    private fun batteryText(): String? {
        val intent: Intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return null
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return "${level * 100 / scale}%${if (charging) " (charging)" else ""}"
    }
}
