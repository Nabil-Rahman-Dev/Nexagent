package com.nabil.nexagnet.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Global Emergency Stop controller accessible from the dashboard, floating notifications,
 * and Security Center. Immediately cancels all running automation jobs and listening services.
 */
class EmergencyStopController {
    private val _emergencyHalted = MutableStateFlow(false)
    val emergencyHalted: StateFlow<Boolean> = _emergencyHalted.asStateFlow()

    private val _lastStopTimestamp = MutableStateFlow<Long?>(null)
    val lastStopTimestamp: StateFlow<Long?> = _lastStopTimestamp.asStateFlow()

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun registerStopHook(onStop: () -> Unit): () -> Unit {
        listeners.add(onStop)
        return { listeners.remove(onStop) }
    }

    fun triggerEmergencyStop() {
        _emergencyHalted.value = true
        _lastStopTimestamp.value = System.currentTimeMillis()
        listeners.forEach { hook ->
            runCatching { hook() }
        }
    }

    fun resetEmergencyFlag() {
        _emergencyHalted.value = false
    }
}
