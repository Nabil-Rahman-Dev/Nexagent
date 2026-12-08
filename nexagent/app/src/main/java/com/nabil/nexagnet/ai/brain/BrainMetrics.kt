package com.nabil.nexagnet.ai.brain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BrainCallStat(
    val model: String,
    val latencyMs: Long,
    val promptTokens: Int?,
    val outputTokens: Int?,
    val at: Long
)

/** Latency and token usage of the AI calls, so slowness can be measured instead of guessed. */
object BrainMetrics {
    private val _last = MutableStateFlow<BrainCallStat?>(null)
    val last: StateFlow<BrainCallStat?> = _last.asStateFlow()

    private val recent = ArrayDeque<BrainCallStat>()

    fun record(stat: BrainCallStat) {
        synchronized(recent) {
            recent.addLast(stat)
            while (recent.size > 30) recent.removeFirst()
        }
        _last.value = stat
    }

    fun averageLatencyMs(): Long = synchronized(recent) {
        if (recent.isEmpty()) 0L else recent.sumOf { it.latencyMs } / recent.size
    }
}
