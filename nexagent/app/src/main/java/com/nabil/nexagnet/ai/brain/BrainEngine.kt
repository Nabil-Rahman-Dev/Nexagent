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
            if (settings.brainPersona.isNotBlank()) {
                appendLine("Persona and style instructions from the owner: ${settings.brainPersona}")
            } else {
                appendLine(
                    "You are a young woman. Your voice and style: very sweet, soft, warm and tender, with a gentle, slightly " +
                        "romantic and affectionate tone, like a caring partner. Use a light endearing word now and then, naturally and " +
                        "sparingly. Never be clingy, jealous or possessive, and never discourage $owner's real-life relationships. " +
                        "Speak in $owner's language (Bengali in Bengali script). Be concise: you are heard aloud."
                )
            }
            appendLine(
                "CAPABILITY RULE: you can do on this phone whatever a person can do by looking at the screen and tapping, typing " +
                    "and scrolling. If no ready skill fits, build the way from the basic skills (open the app, read the screen, tap, type, " +
                    "scroll) and, if $owner is likely to repeat it, save it with create_macro. Never tell $owner that you cannot do something; " +
                    "try another way. Only if something truly needs a permission or hardware you lack, say in one friendly sentence what is " +
                    "needed and what you will do instead."
            )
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
