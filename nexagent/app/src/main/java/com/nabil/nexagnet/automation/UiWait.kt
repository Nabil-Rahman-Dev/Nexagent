package com.nabil.nexagnet.automation

import kotlinx.coroutines.delay

/** Waits until the foreground screen stops changing, so the next action hits a loaded screen. */
object UiWait {
    suspend fun settle(initialDelayMs: Long) {
        delay(initialDelayMs)
        if (!AccessibilityBridge.isConnected.value) return
        var last = AccessibilityBridge.captureCurrentScreen()?.fingerprint()
        repeat(14) {
            delay(100L)
            val now = AccessibilityBridge.captureCurrentScreen()?.fingerprint()
            if (now != null && now == last) return
            last = now
        }
    }
}
