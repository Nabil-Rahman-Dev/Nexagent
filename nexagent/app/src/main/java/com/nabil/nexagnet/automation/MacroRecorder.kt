package com.nabil.nexagnet.automation

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Watches what the user does in other apps (taps, typing, scrolling, opening apps) and turns it into replayable
 * steps. Events are only subscribed to while recording, so normal use costs nothing. Passwords are never recorded.
 */
object MacroRecorder {
    private val lock = Any()
    private val steps = mutableListOf<MacroStep>()
    private var lastPackage: String? = null
    private var lastTypedKey: String? = null

    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording.asStateFlow()

    private val _stepCount = MutableStateFlow(0)
    val stepCount: StateFlow<Int> = _stepCount.asStateFlow()

    val isRecording: Boolean get() = _recording.value

    /** Returns false when the accessibility service is not running (nothing could be recorded). */
    fun start(): Boolean {
        val service = AccessibilityBridge.serviceInstance ?: return false
        synchronized(lock) {
            steps.clear()
            lastPackage = null
            lastTypedKey = null
            _stepCount.value = 0
        }
        _recording.value = true
        service.setRecordingEvents(true)
        return true
    }

    /** Stops recording and returns the captured steps (not saved yet). */
    fun stop(): List<MacroStep> {
        _recording.value = false
        AccessibilityBridge.serviceInstance?.setRecordingEvents(false)
        return synchronized(lock) { steps.toList() }
    }

    fun stopAndSave(context: Context, name: String? = null): Macro? {
        val captured = stop()
        if (captured.isEmpty()) return null
        val finalName = name?.trim().takeUnless { it.isNullOrEmpty() } ?: MacroStore.nextDefaultName(context)
        return MacroStore.save(
            context,
            Macro(
                name = finalName,
                description = "Recorded: " + MacroStore.describe(captured),
                createdAt = System.currentTimeMillis(),
                steps = captured
            )
        )
    }

    private fun add(step: MacroStep) {
        synchronized(lock) {
            steps.add(step)
            _stepCount.value = steps.size
        }
    }

    fun onEvent(service: AccessibilityService, event: AccessibilityEvent) {
        if (!isRecording) return
        val pkg = event.packageName?.toString() ?: return
        // Ignore our own screens (e.g. the stop button) and the system UI.
        if (pkg == service.packageName || pkg == "com.android.systemui") return

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                if (pkg != lastPackage) {
                    val label = appLabel(service, pkg)
                    // Only real, launchable apps become an "open app" step (keyboards/dialogs are skipped).
                    if (label != null) {
                        lastPackage = pkg
                        lastTypedKey = null
                        add(MacroStep("open_app", mapOf("app_name" to label)))
                    }
                }
            }

            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                val src = event.source ?: return
                if (src.isPassword) return
                lastTypedKey = null
                val label = labelOf(src)
                if (label.isNotBlank()) {
                    add(MacroStep("click_by_text", mapOf("label" to label)))
                } else {
                    val r = Rect()
                    src.getBoundsInScreen(r)
                    if (r.width() > 0) {
                        add(MacroStep("tap_screen", mapOf("x" to r.exactCenterX().toDouble(), "y" to r.exactCenterY().toDouble())))
                    }
                }
            }

            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                if (event.isPassword) return
                val text = event.text?.joinToString("") ?: return
                if (text.isBlank()) return
                val src = event.source
                val key = (src?.viewIdResourceName ?: "") + "|" + (src?.hashCode() ?: 0)
                synchronized(lock) {
                    val last = steps.lastOrNull()
                    if (last != null && last.skill == "type_text" && lastTypedKey == key) {
                        // still typing in the same box: keep only the final text
                        steps[steps.lastIndex] = MacroStep("type_text", mapOf("text" to text))
                    } else {
                        steps.add(MacroStep("type_text", mapOf("text" to text)))
                        _stepCount.value = steps.size
                    }
                    lastTypedKey = key
                }
            }

            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                val dy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) event.scrollDeltaY else 0
                val direction = when {
                    dy > 0 -> "down"
                    dy < 0 -> "up"
                    event.scrollY > 0 || event.toIndex > event.fromIndex -> "down"
                    else -> return
                }
                synchronized(lock) {
                    val last = steps.lastOrNull()
                    // collapse one long swipe into a single scroll step
                    if (last != null && last.skill == "scroll_screen" && last.args["direction"] == direction) return
                    steps.add(MacroStep("scroll_screen", mapOf("direction" to direction)))
                    _stepCount.value = steps.size
                }
            }
        }
    }

    private fun labelOf(node: AccessibilityNodeInfo, depth: Int = 0): String {
        val own = node.text?.toString().orEmpty().ifBlank { node.contentDescription?.toString().orEmpty() }
        if (own.isNotBlank()) return own.take(60)
        if (depth >= 2) return ""
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val l = labelOf(child, depth + 1)
            if (l.isNotBlank()) return l
        }
        return ""
    }

    private fun appLabel(context: Context, pkg: String): String? {
        val pm = context.packageManager
        if (pm.getLaunchIntentForPackage(pkg) == null) return null
        return runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA)).toString() }
            .getOrNull()
    }
}
