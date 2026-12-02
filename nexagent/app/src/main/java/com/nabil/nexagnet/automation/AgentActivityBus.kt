package com.nabil.nexagnet.automation

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AgentActivityState { IDLE, LISTENING, THINKING, SPEAKING }

/**
 * Process-wide activity feed. The orchestrator, voice session and message auto-reply publish here;
 * the floating bubble and notifications subscribe. Keeps the UI layer decoupled from the agent core.
 */
object AgentActivityBus {
    private val _state = MutableStateFlow(AgentActivityState.IDLE)
    val state: StateFlow<AgentActivityState> = _state.asStateFlow()

    private val _replies = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val replies: SharedFlow<String> = _replies.asSharedFlow()

    /** True while the full app UI is visible, so the service does not duplicate dialogs. */
    private val _appInForeground = MutableStateFlow(false)
    val appInForeground: StateFlow<Boolean> = _appInForeground.asStateFlow()

    fun setState(newState: AgentActivityState) {
        _state.value = newState
    }

    fun publishReply(text: String) {
        if (text.isNotBlank()) _replies.tryEmit(text)
    }

    fun setAppInForeground(visible: Boolean) {
        _appInForeground.value = visible
    }
}
