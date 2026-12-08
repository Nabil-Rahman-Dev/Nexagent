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
    val bounds: Rect,
    val hint: String = ""
)

data class ScreenSnapshot(
    val packageName: String,
    val nodes: List<UiNodeSummary>,
    val capturedAt: Long = System.currentTimeMillis()
) {
    /** Cheap signature used to detect when the screen has stopped changing. */
    fun fingerprint(): Int =
        (packageName + nodes.joinToString("|") { it.text + it.contentDesc + it.hint }).hashCode()

    fun summarizeForAgent(maxItems: Int = 60): String {
        val visible = nodes
            .filter { !it.isPassword && (it.text.isNotBlank() || it.contentDesc.isNotBlank() || it.hint.isNotBlank() || it.editable || it.clickable || it.scrollable) }
            .take(maxItems)
        AccessibilityBridge.lastAgentView = visible
        if (visible.isEmpty()) return "Active App: $packageName (no readable UI elements - the screen may be a game, video or custom-drawn view)"
        return buildString {
            appendLine("Active App: $packageName")
            visible.forEachIndexed { idx, node ->
                val idName = node.viewId.substringAfterLast('/').take(32)
                val label = node.text.ifBlank { node.contentDesc }.ifBlank { node.hint }.ifBlank { if (idName.isNotBlank()) "<$idName>" else "<unlabeled>" }
                val kind = when {
                    node.editable -> "input"
                    node.scrollable -> "list"
                    node.clickable -> "button"
                    else -> "text"
                }
                appendLine("[$idx] $kind \"${label.take(80)}\" @(${node.bounds.centerX()},${node.bounds.centerY()})")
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

    /** The indexed items the AI last saw, so "click_element(index)" taps exactly what it meant. */
    @Volatile
    var lastAgentView: List<UiNodeSummary> = emptyList()

    fun labelAt(index: Int): String =
        lastAgentView.getOrNull(index)?.let { it.text.ifBlank { it.contentDesc }.ifBlank { it.hint } }.orEmpty()

    suspend fun tapElement(index: Int): Boolean {
        val node = lastAgentView.getOrNull(index) ?: return false
        return serviceInstance?.dispatchTap(node.bounds.exactCenterX(), node.bounds.exactCenterY()) == true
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

    suspend fun clickSmart(label: String): Boolean =
        serviceInstance?.clickSmart(label) == true

    suspend fun typeSmart(text: String, hint: String?, submit: Boolean): Pair<Boolean, String> =
        serviceInstance?.typeSmart(text, hint, submit)
            ?: (false to "Accessibility Service is not enabled.")

    suspend fun pressEnter(): Boolean =
        serviceInstance?.pressEnter() == true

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
        // Cheap by design: the screen is read on demand. Events are only subscribed to while recording a routine.
        if (event != null && MacroRecorder.isRecording) MacroRecorder.onEvent(this, event)
    }

    /** Subscribes to taps/typing/scrolling only while the user is recording a routine. */
    fun setRecordingEvents(enabled: Boolean) {
        val info = serviceInfo ?: return
        info.eventTypes = if (enabled) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_VIEW_CLICKED or
                AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED or AccessibilityEvent.TYPE_VIEW_SCROLLED
        } else {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        }
        serviceInfo = info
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
        traverseNode(root, collected, maxNodes = 140)
        return ScreenSnapshot(packageName = pkg, nodes = collected)
    }

    private fun traverseNode(
        node: AccessibilityNodeInfo?,
        out: MutableList<UiNodeSummary>,
        maxNodes: Int
    ) {
        if (node == null || out.size >= maxNodes) return
        if (!node.isVisibleToUser) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val isPwd = node.isPassword
        val text = if (isPwd) "" else (node.text?.toString() ?: "")
        val desc = if (isPwd) "" else (node.contentDescription?.toString() ?: "")
        val hintText = if (isPwd || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) "" else (node.hintText?.toString() ?: "")
        if (text.isNotBlank() || desc.isNotBlank() || hintText.isNotBlank() || node.isClickable || node.isEditable || node.isScrollable) {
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
                    bounds = rect,
                    hint = hintText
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
        val all = mutableListOf<AccessibilityNodeInfo>()
        collectScrollable(root, all)
        // The biggest scrollable area is almost always the main content list.
        val target = all.maxByOrNull {
            val r = Rect(); it.getBoundsInScreen(r); r.width().toLong() * r.height()
        } ?: return false
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return target.performAction(action)
    }

    private fun collectScrollable(node: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>) {
        if (node == null || !node.isVisibleToUser) return
        if (node.isScrollable) out.add(node)
        for (i in 0 until node.childCount) collectScrollable(node.getChild(i), out)
    }

    /**
     * Taps the best match for [query]: exact label > prefix > contains, looking at text, content
     * description, hint and view id. Clicks the element (or a clickable parent); if that is not
     * possible it taps the element's centre with a gesture.
     */
    suspend fun clickSmart(query: String): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return false
        val root = rootInActiveWindow ?: return false
        var bestNode: AccessibilityNodeInfo? = null
        var bestScore = 0

        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || !n.isVisibleToUser) return
            val labels = listOf(
                n.text?.toString().orEmpty(),
                n.contentDescription?.toString().orEmpty(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) n.hintText?.toString().orEmpty() else ""
            ).map { it.lowercase() }.filter { it.isNotEmpty() }
            var score = 0
            for (label in labels) {
                score = maxOf(
                    score,
                    when {
                        label == q -> 100
                        label.startsWith(q) -> 80
                        label.contains(q) -> 60
                        label.length >= 3 && q.contains(label) -> 40
                        else -> 0
                    }
                )
            }
            if (score == 0) {
                val id = n.viewIdResourceName.orEmpty().lowercase().substringAfterLast('/')
                if (id.isNotEmpty() && id.contains(q.replace(' ', '_'))) score = 50
            }
            if (score > 0) {
                if (n.isClickable) score += 10
                if (score > bestScore) {
                    bestScore = score
                    bestNode = n
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)

        val target = bestNode ?: return false
        var cur: AccessibilityNodeInfo? = target
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur.isClickable && cur.isEnabled && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            cur = cur.parent
            depth++
        }
        val r = Rect()
        target.getBoundsInScreen(r)
        return if (r.width() > 0 && r.height() > 0) dispatchTap(r.exactCenterX(), r.exactCenterY()) else false
    }

    /** Types into the best editable field (never passwords), optionally pressing search/enter afterwards. */
    suspend fun typeSmart(text: String, hintQuery: String?, submit: Boolean): Pair<Boolean, String> {
        val root = rootInActiveWindow ?: return false to "No active window found."
        val editables = mutableListOf<AccessibilityNodeInfo>()
        collectEditable(root, editables)
        if (editables.isEmpty()) {
            return false to "No input field on screen. Tap the search or text box first, then type."
        }
        val target = (if (!hintQuery.isNullOrBlank()) {
            editables.firstOrNull {
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) it.hintText?.toString().orEmpty() else ""
                hint.contains(hintQuery, true) ||
                    it.contentDescription?.toString().orEmpty().contains(hintQuery, true) ||
                    it.viewIdResourceName.orEmpty().contains(hintQuery, true)
            }
        } else null) ?: editables.firstOrNull { it.isFocused } ?: editables.first()

        if (target.isPassword) return false to "Blocked: target field is a password input. Manual entry required."

        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        kotlinx.coroutines.delay(150L)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        var ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!ok) {
            // Some apps reject SET_TEXT: paste through the clipboard instead.
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("NexAgent", text))
                ok = target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            }
        }
        if (!ok) return false to "The field rejected text entry."
        if (submit) {
            kotlinx.coroutines.delay(300L)
            pressEnter()
        }
        return true to if (submit) "Typed and submitted '${text.take(40)}'." else "Typed '${text.take(40)}'."
    }

    /** Presses the keyboard's enter/search action on the focused field, or taps a Search/Go button. */
    suspend fun pressEnter(): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) return true
        }
        // Deliberately no "Send": sending messages goes through the confirmation policy.
        for (label in listOf("Search", "Go", "Done", "সার্চ", "খুঁজুন")) {
            if (clickSmart(label)) return true
        }
        return false
    }

    private fun collectEditable(node: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>) {
        if (node == null || !node.isVisibleToUser) return
        if (node.isEditable && !node.isPassword) out.add(node)
        for (i in 0 until node.childCount) collectEditable(node.getChild(i), out)
    }

    fun typeIntoNonPasswordField(text: String, hintQuery: String?): Pair<Boolean, String> {
        val root = rootInActiveWindow ?: return false to "No active window found."
        val editables = mutableListOf<AccessibilityNodeInfo>()
        collectEditable(root, editables)
        val target = editables.firstOrNull { it.isFocused } ?: editables.firstOrNull()
            ?: return false to "No editable text field found on screen."
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) true to "Entered text into field."
        else false to "Target field rejected programmatic text entry."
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
