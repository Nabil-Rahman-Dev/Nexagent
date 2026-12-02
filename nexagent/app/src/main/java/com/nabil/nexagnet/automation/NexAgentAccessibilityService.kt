package com.nabil.nexagnet.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

data class UiNodeSummary(
    val text: String,
    val contentDesc: String,
    val viewId: String,
    val className: String,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val isPassword: Boolean,
    val bounds: Rect
)

data class ScreenSnapshot(
    val packageName: String,
    val nodes: List<UiNodeSummary>,
    val capturedAt: Long = System.currentTimeMillis()
) {
    fun summarizeForAgent(maxItems: Int = 30): String {
        val visible = nodes.filter { !it.isPassword && (it.text.isNotBlank() || it.contentDesc.isNotBlank() || it.editable) }
            .take(maxItems)
        if (visible.isEmpty()) return "Package: $packageName (no readable non-sensitive UI text nodes)"
        return buildString {
            appendLine("Active App: $packageName")
            visible.forEachIndexed { idx, node ->
                val label = node.text.ifBlank { node.contentDesc }
                val flags = buildList {
                    if (node.clickable) add("clickable")
                    if (node.editable) add("editable")
                    if (node.scrollable) add("scrollable")
                }.joinToString(",")
                appendLine("[$idx] \"$label\" ($flags) @(${node.bounds.centerX()},${node.bounds.centerY()})")
            }
        }
    }
}

object AccessibilityBridge {
    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _latestScreen = MutableStateFlow<ScreenSnapshot?>(null)
    val latestScreen: StateFlow<ScreenSnapshot?> = _latestScreen.asStateFlow()

    @Volatile
    internal var serviceInstance: NexAgentAccessibilityService? = null

    fun setConnected(service: NexAgentAccessibilityService?) {
        serviceInstance = service
        _isConnected.value = service != null
    }

    fun updateScreen(snapshot: ScreenSnapshot) {
        _latestScreen.value = snapshot
    }

    fun captureCurrentScreen(): ScreenSnapshot? = serviceInstance?.extractScreenSnapshot()

    fun performGlobalHome(): Boolean =
        serviceInstance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) == true

    fun performGlobalBack(): Boolean =
        serviceInstance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) == true

    fun performGlobalRecents(): Boolean =
        serviceInstance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS) == true

    fun performGlobalNotifications(): Boolean =
        serviceInstance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) == true

    fun performGlobalQuickSettings(): Boolean =
        serviceInstance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS) == true

    fun performGlobalPowerDialog(): Boolean =
        serviceInstance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG) == true

    fun performGlobalLockScreen(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return serviceInstance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) == true
    }

    fun performSystemScreenshot(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return serviceInstance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT) == true
    }

    suspend fun tapAt(x: Float, y: Float): Boolean =
        serviceInstance?.dispatchTap(x, y) == true

    suspend fun longPressAt(x: Float, y: Float): Boolean =
        serviceInstance?.dispatchLongPress(x, y) == true

    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 320L): Boolean =
        serviceInstance?.dispatchSwipe(x1, y1, x2, y2, durationMs) == true

    fun clickNodeByText(query: String): Boolean =
        serviceInstance?.clickByText(query) == true

    fun scrollScreen(forward: Boolean): Boolean =
        serviceInstance?.scrollActiveWindow(forward) == true

    fun typeTextSafely(text: String, targetFieldHint: String? = null): Pair<Boolean, String> =
        serviceInstance?.typeIntoNonPasswordField(text, targetFieldHint)
            ?: (false to "Accessibility Service is not enabled.")

    fun copyToClipboard(context: Context, label: String, text: String): Boolean {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        return true
    }
}

class NexAgentAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        AccessibilityBridge.setConnected(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            extractScreenSnapshot()?.let { AccessibilityBridge.updateScreen(it) }
        }
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        AccessibilityBridge.setConnected(null)
        super.onDestroy()
    }

    fun extractScreenSnapshot(): ScreenSnapshot? {
        val root = rootInActiveWindow ?: return null
        val pkg = root.packageName?.toString() ?: "unknown"
        val collected = mutableListOf<UiNodeSummary>()
        traverseNode(root, collected, maxNodes = 80)
        return ScreenSnapshot(packageName = pkg, nodes = collected)
    }

    private fun traverseNode(
        node: AccessibilityNodeInfo?,
        out: MutableList<UiNodeSummary>,
        maxNodes: Int
    ) {
        if (node == null || out.size >= maxNodes) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val isPwd = node.isPassword
        val text = if (isPwd) "" else (node.text?.toString() ?: "")
        val desc = if (isPwd) "" else (node.contentDescription?.toString() ?: "")
        if (text.isNotBlank() || desc.isNotBlank() || node.isClickable || node.isEditable || node.isScrollable) {
            out.add(
                UiNodeSummary(
                    text = text,
                    contentDesc = desc,
                    viewId = node.viewIdResourceName ?: "",
                    className = node.className?.toString() ?: "",
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    scrollable = node.isScrollable,
                    isPassword = isPwd,
                    bounds = rect
                )
            )
        }
        for (i in 0 until node.childCount) {
            if (out.size >= maxNodes) break
            traverseNode(node.getChild(i), out, maxNodes)
        }
    }

    fun clickByText(query: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val matches = root.findAccessibilityNodeInfosByText(query)
        for (node in matches) {
            var current: AccessibilityNodeInfo? = node
            while (current != null) {
                if (current.isClickable) {
                    return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
                current = current.parent
            }
        }
        return false
    }

    fun scrollActiveWindow(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val scrollable = findFirstScrollable(root) ?: return false
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        return scrollable.performAction(action)
    }

    private fun findFirstScrollable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            findFirstScrollable(node.getChild(i))?.let { return it }
        }
        return null
    }

    fun typeIntoNonPasswordField(text: String, hintQuery: String?): Pair<Boolean, String> {
        val root = rootInActiveWindow ?: return false to "No active window found."
        val target = findEditableNode(root, hintQuery)
            ?: return false to "No editable text field found on screen."

        if (target.isPassword) {
            return false to "Blocked: target field is a password input. Manual entry required."
        }

        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (ok) {
            true to "Entered text into field."
        } else {
            false to "Target field rejected programmatic text entry."
        }
    }

    private fun findEditableNode(node: AccessibilityNodeInfo?, hintQuery: String?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && !node.isPassword) {
            if (hintQuery.isNullOrBlank()) return node
            val hint = node.hintText?.toString().orEmpty()
            val desc = node.contentDescription?.toString().orEmpty()
            val id = node.viewIdResourceName.orEmpty()
            if (hint.contains(hintQuery, true) || desc.contains(hintQuery, true) || id.contains(hintQuery, true)) {
                return node
            }
        }
        for (i in 0 until node.childCount) {
            findEditableNode(node.getChild(i), hintQuery)?.let { return it }
        }
        // Fallback: if hint didn't match, return any focused non-password editable node
        if (!hintQuery.isNullOrBlank()) {
            return findFocusedEditable(rootInActiveWindow)
        }
        return null
    }

    private fun findFocusedEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && node.isFocused && !node.isPassword) return node
        for (i in 0 until node.childCount) {
            findFocusedEditable(node.getChild(i))?.let { return it }
        }
        return null
    }

    suspend fun dispatchTap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        return dispatchGestureAwait(GestureDescription.Builder().addStroke(stroke).build())
    }

    suspend fun dispatchLongPress(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 650L)
        return dispatchGestureAwait(GestureDescription.Builder().addStroke(stroke).build())
    }

    suspend fun dispatchSwipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long
    ): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(100L, 1500L))
        return dispatchGestureAwait(GestureDescription.Builder().addStroke(stroke).build())
    }

    private suspend fun dispatchGestureAwait(gesture: GestureDescription): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        val started = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    deferred.complete(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    deferred.complete(false)
                }
            },
            null
        )
        if (!started) return false
        return withTimeoutOrNull(2500L) { deferred.await() } ?: false
    }
}
