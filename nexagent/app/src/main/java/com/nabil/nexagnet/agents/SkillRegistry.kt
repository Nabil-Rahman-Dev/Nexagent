package com.nabil.nexagnet.agents

import android.content.Context
import com.nabil.nexagnet.automation.AccessibilityBridge
import com.nabil.nexagnet.automation.NotificationBridge
import com.nabil.nexagnet.automation.PermissionManager
import com.nabil.nexagnet.automation.PhoneHardwareController
import com.nabil.nexagnet.automation.ScreenCaptureManager
import com.nabil.nexagnet.data.MemoryRepository
import com.nabil.nexagnet.domain.AgentRole
import com.nabil.nexagnet.domain.NexAgentError
import com.nabil.nexagnet.domain.SafetyLevel
import kotlinx.coroutines.withTimeoutOrNull

enum class SkillParamType {
    STRING,
    INT,
    FLOAT,
    BOOLEAN
}

data class SkillParamSpec(
    val name: String,
    val type: SkillParamType,
    val required: Boolean,
    val description: String
)

sealed class SkillResult {
    data class Success(
        val summary: String,
        val data: Map<String, String> = emptyMap()
    ) : SkillResult()

    data class Failure(
        val error: NexAgentError,
        val message: String
    ) : SkillResult()
}

data class SkillExecutionContext(
    val appContext: Context,
    val hardware: PhoneHardwareController,
    val permissionManager: PermissionManager,
    val screenCaptureManager: ScreenCaptureManager,
    val memoryRepository: MemoryRepository,
    val allowCloudScreenAnalysis: Boolean
)

data class AgentSkill(
    val id: String,
    val name: String,
    val description: String,
    val agentOwner: AgentRole,
    val inputSchema: List<SkillParamSpec>,
    val outputSchema: String,
    val requiredPermissions: List<String>,
    val safetyLevel: SafetyLevel,
    val timeoutMs: Long = 8_000L,
    val handler: suspend (Map<String, Any?>, SkillExecutionContext) -> SkillResult
)

class SkillRegistry {

    private val skills = linkedMapOf<String, AgentSkill>()

    init {
        registerCoreSkills()
        registerExtendedSkills()
        registerMacroSkills()
    }

    fun getAllSkills(): List<AgentSkill> = skills.values.toList()

    fun getSkill(id: String): AgentSkill? = skills[id]

    fun getSkillsForAgent(role: AgentRole): List<AgentSkill> =
        skills.values.filter { it.agentOwner == role }

    /**
     * Validates raw AI-generated or local arguments strictly against the skill's input schema.
     */
    fun validateArguments(skill: AgentSkill, rawArgs: Map<String, Any?>): Pair<Boolean, String> {
        val allowedNames = skill.inputSchema.map { it.name }.toSet()
        val unknownKeys = rawArgs.keys.filter { it !in allowedNames }
        if (unknownKeys.isNotEmpty()) {
            return false to "Unexpected arguments for '${skill.id}': ${unknownKeys.joinToString()}"
        }

        for (param in skill.inputSchema) {
            val value = rawArgs[param.name]
            if (value == null) {
                if (param.required) {
                    return false to "Missing required argument '${param.name}' for '${skill.id}'."
                }
                continue
            }
            val typeOk = when (param.type) {
                SkillParamType.STRING -> value is String && (!param.required || value.isNotBlank())
                SkillParamType.INT -> value is Int || value is Long || (value is Number && value.toDouble() % 1.0 == 0.0) || (value is String && value.toIntOrNull() != null)
                SkillParamType.FLOAT -> value is Number || (value is String && value.toFloatOrNull() != null)
                SkillParamType.BOOLEAN -> value is Boolean || (value is String && (value.equals("true", true) || value.equals("false", true)))
            }
            if (!typeOk) {
                return false to "Invalid type for argument '${param.name}' (expected ${param.type.name})."
            }
        }
        return true to "Schema valid"
    }

    suspend fun executeSkill(
        skillId: String,
        rawArgs: Map<String, Any?>,
        context: SkillExecutionContext
    ): SkillResult {
        val skill = skills[skillId]
            ?: return SkillResult.Failure(
                NexAgentError.AutomationFailed("Unknown skill '$skillId'"),
                "Skill '$skillId' is not registered."
            )

        // LLMs sometimes send numbers/booleans where a string is expected; coerce so handlers can rely on types.
        val stringParams = skill.inputSchema.filter { it.type == SkillParamType.STRING }.map { it.name }.toSet()
        val args = rawArgs.mapValues { (k, v) ->
            when {
                k in stringParams && v is Number ->
                    if (v.toDouble() % 1.0 == 0.0) v.toLong().toString() else v.toString()
                k in stringParams && v is Boolean -> v.toString()
                else -> v
            }
        }

        val (schemaValid, schemaMsg) = validateArguments(skill, args)
        if (!schemaValid) {
            return SkillResult.Failure(
                NexAgentError.AutomationFailed(schemaMsg),
                schemaMsg
            )
        }

        val timedResult = withTimeoutOrNull(skill.timeoutMs) {
            runCatching { skill.handler(args, context) }.getOrElse { err ->
                SkillResult.Failure(
                    NexAgentError.AutomationFailed(err.localizedMessage ?: "Execution error"),
                    "Skill '${skill.name}' threw an error: ${err.localizedMessage}"
                )
            }
        }
        return timedResult ?: SkillResult.Failure(
            NexAgentError.AutomationFailed("Skill '${skill.name}' timed out after ${skill.timeoutMs}ms"),
            "Skill '${skill.name}' timed out."
        )
    }

    fun buildPromptSchemaCatalog(): String {
        return skills.values.joinToString("\n") { s ->
            val params = if (s.inputSchema.isEmpty()) {
                "none"
            } else {
                s.inputSchema.joinToString(", ") { p ->
                    "${p.name}:${p.type.name.lowercase()}${if (p.required) "*" else ""}"
                }
            }
            "- ${s.id} [${s.agentOwner.displayName}] (${s.safetyLevel.name}): ${s.description} | args: {$params}"
        }
    }

    internal fun register(skill: AgentSkill) {
        skills[skill.id] = skill
    }

    private fun registerCoreSkills() {
        // --- APP AGENT SKILLS ---
        register(
            AgentSkill(
                id = "open_app",
                name = "Open Installed App",
                description = "Launches an installed Android app by name or package.",
                agentOwner = AgentRole.APP_AGENT,
                inputSchema = listOf(SkillParamSpec("app_name", SkillParamType.STRING, true, "App name e.g. YouTube, WhatsApp, Chrome")),
                outputSchema = "{opened: boolean, detail: string}",
                requiredPermissions = emptyList(),
                safetyLevel = SafetyLevel.SAFE
            ) { args, ctx ->
                val name = args["app_name"] as String
                val (ok, msg) = ctx.hardware.openInstalledApp(name)
                if (ok) SkillResult.Success(msg) else SkillResult.Failure(NexAgentError.AppNotFound(name), msg)
            }
        )

        register(
            AgentSkill(
                id = "prepare_message_draft",
                name = "Prepare Message Draft",
                description = "Opens messaging app with a prefilled draft; never sends silently.",
                agentOwner = AgentRole.APP_AGENT,
                inputSchema = listOf(
                    SkillParamSpec("recipient", SkillParamType.STRING, false, "Recipient name or phone"),
                    SkillParamSpec("message", SkillParamType.STRING, true, "Draft message body")
                ),
                outputSchema = "{draft_opened: boolean}",
                requiredPermissions = emptyList(),
                safetyLevel = SafetyLevel.SENSITIVE
            ) { args, ctx ->
                val recipient = (args["recipient"] as? String).orEmpty()
                val body = args["message"] as String
                val (ok, msg) = ctx.hardware.prepareMessageDraft(recipient, body)
                if (ok) SkillResult.Success(msg) else SkillResult.Failure(NexAgentError.AutomationFailed(msg), msg)
            }
        )

        register(
            AgentSkill(
                id = "find_downloaded_file",
                name = "Find Downloaded File (SAF)",
                description = "Opens Android Storage Access Framework picker to locate PDFs or files.",
                agentOwner = AgentRole.APP_AGENT,
                inputSchema = listOf(SkillParamSpec("mime_type", SkillParamType.STRING, false, "MIME type e.g. application/pdf")),
                outputSchema = "{picker_launched: boolean}",
                requiredPermissions = emptyList(),
                safetyLevel = SafetyLevel.SAFE
            ) { args, ctx ->
                val mime = (args["mime_type"] as? String).orEmpty().ifBlank { "application/pdf" }
                val (ok, msg) = ctx.hardware.requestDocumentPicker(mime)
                if (ok) SkillResult.Success(msg) else SkillResult.Failure(NexAgentError.AutomationFailed(msg), msg)
            }
        )

        // --- PHONE AGENT SKILLS ---
        register(
            AgentSkill(
                id = "adjust_volume",
                name = "Adjust Media Volume",
                description = "Increases, decreases, mutes, or sets phone media volume.",
                agentOwner = AgentRole.PHONE_AGENT,
                inputSchema = listOf(
                    SkillParamSpec("action", SkillParamType.STRING, true, "up | down | mute | unmute | set"),
                    SkillParamSpec("level_percent", SkillParamType.INT, false, "0-100 when action=set")
                ),
                outputSchema = "{volume_updated: boolean}",
                requiredPermissions = emptyList(),
                safetyLevel = SafetyLevel.SAFE
            ) { args, ctx ->
                val action = args["action"] as String
                val level = (args["level_percent"] as? Number)?.toInt()
                    ?: (args["level_percent"] as? String)?.toIntOrNull()
                val (ok, msg) = ctx.hardware.adjustVolume(action, level)
                if (ok) SkillResult.Success(msg) else SkillResult.Failure(NexAgentError.AutomationFailed(msg), msg)
            }
        )

        register(
            AgentSkill(
                id = "toggle_flashlight",
                name = "Flashlight Control",
                description = "Turns the rear camera flashlight ON, OFF, or toggles it.",
                agentOwner = AgentRole.PHONE_AGENT,
                inputSchema = listOf(SkillParamSpec("enabled", SkillParamType.BOOLEAN, false, "true=on, false=off, omit=toggle")),
                outputSchema = "{torch_on: boolean}",
                requiredPermissions = emptyList(),
                safetyLevel = SafetyLevel.SAFE
            ) { args, ctx ->
                val enabled = when (val raw = args["enabled"]) {
                    is Boolean -> raw
                    is String -> raw.equals("true", true)
                    else -> null
                }
                val (ok, msg) = ctx.hardware.setFlashlight(enabled)
                if (ok) SkillResult.Success(msg) else SkillResult.Failure(NexAgentError.AutomationFailed(msg), msg)
            }
        )

        register(
            AgentSkill(
                id = "set_brightness",
                name = "Screen Brightness Control",
                description = "Sets screen brightness percentage (requires Modify System Settings).",
                agentOwner = AgentRole.PHONE_AGENT,
                inputSchema = listOf(SkillParamSpec("percent", SkillParamType.INT, true, "Brightness 5-100")),
                outputSchema = "{brightness_set: boolean}",
                requiredPermissions = listOf("WRITE_SETTINGS"),
                safetyLevel = SafetyLevel.SAFE
            ) { args, ctx ->
                val pct = (args["percent"] as? Number)?.toInt()
                    ?: (args["percent"] as? String)?.toIntOrNull() ?: 60
                val (ok, msg) = ctx.hardware.setBrightness(pct)
                if (ok) SkillResult.Success(msg) else SkillResult.Failure(NexAgentError.AutomationFailed(msg), msg)
            }
        )

        register(
            AgentSkill(
                id = "open_wifi_settings",
                name = "Open Wi-Fi Settings",
                description = "Opens Android Wi-Fi settings panel.",
                agentOwner = AgentRole.PHONE_AGENT,
                inputSchema = emptyList(),
                outputSchema = "{opened: boolean}",
                requiredPermissions = emptyList(),
                safetyLevel = SafetyLevel.SAFE
            ) { _, ctx ->
                val (ok, msg) = ctx.hardware.openWifiSettings()
                if (ok) SkillResult.Success(msg) else SkillResult.Failure(NexAgentError.AutomationFailed(msg), msg)
            }
        )

        register(
            AgentSkill(
                id = "open_bluetooth_settings",
                name = "Open Bluetooth Settings",
                description = "Opens Android Bluetooth settings panel.",
                agentOwner = AgentRole.PHONE_AGENT,
                inputSchema = emptyList(),
                outputSchema = "{opened: boolean}",
                requiredPermissions = emptyList(),
                safetyLevel = SafetyLevel.SAFE
            ) { _, ctx ->
                val (ok, msg) = ctx.hardware.openBluetoothSettings()
                if (ok) SkillResult.Success(msg) else SkillResult.Failure(NexAgentError.AutomationFailed(msg), msg)
            }
        )

        register(
            AgentSkill(
                id = "navigate_home",
                name = "Navigate Home",
                description = "Performs Android global Home button action via AccessibilityService.",
                agentOwner = AgentRole.PHONE_AGENT,
                inputSchema = emptyList(),
                outputSchema = "{navigated: boolean}",
                requiredPermissions = listOf("ACCESSIBILITY"),
                safetyLevel = SafetyLevel.SAFE
            ) { _, _ ->
                if (!AccessibilityBridge.isConnected.value) {
                    return@AgentSkill SkillResult.Failure(NexAgentError.AccessibilityDisabled, NexAgentError.AccessibilityDisabled.detail)
                }
                if (AccessibilityBridge.performGlobalHome()) {
                    SkillResult.Success("Navigated to Home screen.")
                } else {
                    SkillResult.Failure(NexAgentError.AutomationFailed("Home action failed"), "Could not perform Home navigation.")
                }
            }
        )

        register(
            AgentSkill(
                id = "navigate_back",
                name = "Navigate Back",
                description = "Performs Android global Back navigation via AccessibilityService.",
                agentOwner = AgentRole.PHONE_AGENT,
                inputSchema = emptyList(),
                outputSchema = "{navigated: boolean}",
                requiredPermissions = listOf("ACCESSIBILITY"),
                safetyLevel = SafetyLevel.SAFE
            ) { _, _ ->
                if (!AccessibilityBridge.isConnected.value) {
                    return@AgentSkill SkillResult.Failure(NexAgentError.AccessibilityDisabled, NexAgentError.AccessibilityDisabled.detail)
                }
                if (AccessibilityBridge.performGlobalBack()) {
                    SkillResult.Success("Performed Back navigation.")
                } else {
                    SkillResult.Failure(NexAgentError.AutomationFailed("Back action failed"), "Could not perform Back navigation.")
                }
            }
        )

        register(
            AgentSkill(
                id = "take_screenshot",
                name = "Take Screenshot",
                description = "Captures a system screenshot via AccessibilityService (Android 9+).",
                agentOwner = AgentRole.PHONE_AGENT,
                inputSchema = emptyList(),
                outputSchema = "{screenshot_taken: boolean}",
                requiredPermissions = listOf("ACCESSIBILITY"),
                safetyLevel = SafetyLevel.SAFE
            ) { _, _ ->
                if (!AccessibilityBridge.isConnected.value) {
                    return@AgentSkill SkillResult.Failure(NexAgentError.AccessibilityDisabled, NexAgentError.AccessibilityDisabled.detail)
                }
                if (AccessibilityBridge.performSystemScreenshot()) {
                    SkillResult.Success("System screenshot captured.")
                } else {
                    SkillResult.Failure(NexAgentError.AutomationFailed("Screenshot action failed"), "System screenshot failed or unsupported on this Android version.")
                }
            }
        )

        register(
            AgentSkill(
                id = "scroll_screen",
                name = "Scroll Screen",
                description = "Scrolls the active scrollable container forward or backward.",
                agentOwner = AgentRole.PHONE_AGENT,
                inputSchema = listOf(SkillParamSpec("direction", SkillParamType.STRING, true, "down | up")),
                outputSchema = "{scrolled: boolean}",
                requiredPermissions = listOf("ACCESSIBILITY"),
                safetyLevel = SafetyLevel.SAFE
            ) { args, _ ->
                if (!AccessibilityBridge.isConnected.value) {
                    return@AgentSkill SkillResult.Failure(NexAgentError.AccessibilityDisabled, NexAgentError.AccessibilityDisabled.detail)
                }
                val dir = (args["direction"] as String).lowercase()
                val ok = AccessibilityBridge.scrollScreen(forward = dir != "up" && dir != "backward")
                if (ok) SkillResult.Success("Scrolled screen $dir.") else SkillResult.Failure(NexAgentError.AutomationFailed("No scrollable element found"), "No scrollable view on screen.")
            }
        )

        register(
            AgentSkill(
                id = "click_by_text",
                name = "Tap UI Element by Text",
                description = "Taps the visible button, tab, icon or list item whose text/description best matches the label (also matches hints and ids). Use the exact label from the screen list.",
                agentOwner = AgentRole.PHONE_AGENT,
                inputSchema = listOf(SkillParamSpec("label", SkillParamType.STRING, true, "Visible button or label text")),
                outputSchema = "{clicked: boolean}",
                requiredPermissions = listOf("ACCESSIBILITY"),
                safetyLevel = SafetyLevel.SAFE
            ) { args, _ ->
                if (!AccessibilityBridge.isConnected.value) {
                    return@AgentSkill SkillResult.Failure(NexAgentError.AccessibilityDisabled, NexAgentError.AccessibilityDisabled.detail)
                }
                val label = args["label"] as String
                if (AccessibilityBridge.clickSmart(label)) {
                    SkillResult.Success("Tapped UI element '$label'.")
                } else {
                    SkillResult.Failure(NexAgentError.AutomationFailed("UI element '$label' not found"), "No clickable element matched '$label'.")
                }
            }
        )

        register(
            AgentSkill(
                id = "tap_screen",
                name = "Tap Screen Coordinates",
                description = "Dispatches an accessibility tap gesture at (x, y) screen coordinates.",
                agentOwner = AgentRole.PHONE_AGENT,
                inputSchema = listOf(
                    SkillParamSpec("x", SkillParamType.FLOAT, true, "X coordinate"),
                    SkillParamSpec("y", SkillParamType.FLOAT, true, "Y coordinate")
                ),
                outputSchema = "{tapped: boolean}",
                requiredPermissions = listOf("ACCESSIBILITY"),
                safetyLevel = SafetyLevel.SAFE
            ) { args, _ ->
                if (!AccessibilityBridge.isConnected.value) {
                    return@AgentSkill SkillResult.Failure(NexAgentError.AccessibilityDisabled, NexAgentError.AccessibilityDisabled.detail)
                }
                val x = (args["x"] as? Number)?.toFloat() ?: (args["x"] as String).toFloat()
                val y = (args["y"] as? Number)?.toFloat() ?: (args["y"] as String).toFloat()
                if (AccessibilityBridge.tapAt(x, y)) {
                    SkillResult.Success("Tapped coordinates ($x, $y).")
                } else {
                    SkillResult.Failure(NexAgentError.AutomationFailed("Gesture rejected"), "Tap gesture failed.")
                }
            }
        )

        register(
            AgentSkill(
                id = "swipe_screen",
                name = "Swipe Screen",
                description = "Dispatches a swipe gesture from (x1, y1) to (x2, y2).",
                agentOwner = AgentRole.PHONE_AGENT,
                inputSchema = listOf(
                    SkillParamSpec("x1", SkillParamType.FLOAT, true, "Start X"),
                    SkillParamSpec("y1", SkillParamType.FLOAT, true, "Start Y"),
                    SkillParamSpec("x2", SkillParamType.FLOAT, true, "End X"),
                    SkillParamSpec("y2", SkillParamType.FLOAT, true, "End Y")
                ),
                outputSchema = "{swiped: boolean}",
                requiredPermissions = listOf("ACCESSIBILITY"),
                safetyLevel = SafetyLevel.SAFE
            ) { args, _ ->
                if (!AccessibilityBridge.isConnected.value) {
                    return@AgentSkill SkillResult.Failure(NexAgentError.AccessibilityDisabled, NexAgentError.AccessibilityDisabled.detail)
                }
                val x1 = (args["x1"] as? Number)?.toFloat() ?: (args["x1"] as String).toFloat()
                val y1 = (args["y1"] as? Number)?.toFloat() ?: (args["y1"] as String).toFloat()
                val x2 = (args["x2"] as? Number)?.toFloat() ?: (args["x2"] as String).toFloat()
                val y2 = (args["y2"] as? Number)?.toFloat() ?: (args["y2"] as String).toFloat()
                if (AccessibilityBridge.swipe(x1, y1, x2, y2)) {
                    SkillResult.Success("Swiped from ($x1,$y1) to ($x2,$y2).")
                } else {
                    SkillResult.Failure(NexAgentError.AutomationFailed("Swipe rejected"), "Swipe gesture failed.")
                }
            }
        )

        register(
            AgentSkill(
                id = "type_text",
                name = "Type Text into Non-Password Field",
                description = "Enters text into focused or hinted editable field; blocks password/OTP inputs.",
                agentOwner = AgentRole.PHONE_AGENT,
                inputSchema = listOf(
                    SkillParamSpec("text", SkillParamType.STRING, true, "Text to enter"),
                    SkillParamSpec("field_hint", SkillParamType.STRING, false, "Optional field hint or label"),
                    SkillParamSpec("submit", SkillParamType.BOOLEAN, false, "true = press search/enter after typing")
                ),
                outputSchema = "{typed: boolean}",
                requiredPermissions = listOf("ACCESSIBILITY"),
                safetyLevel = SafetyLevel.SAFE
            ) { args, _ ->
                if (!AccessibilityBridge.isConnected.value) {
                    return@AgentSkill SkillResult.Failure(NexAgentError.AccessibilityDisabled, NexAgentError.AccessibilityDisabled.detail)
                }
                val text = args["text"] as String
                val hint = args["field_hint"] as? String
                val submit = when (val raw = args["submit"]) {
                    is Boolean -> raw
                    is String -> raw.equals("true", true)
                    else -> false
                }
                val (ok, msg) = AccessibilityBridge.typeSmart(text, hint, submit)
                if (ok) SkillResult.Success(msg) else SkillResult.Failure(NexAgentError.AutomationFailed(msg), msg)
            }
        )

        register(
            AgentSkill(
                id = "click_element",
                name = "Tap Screen Element",
                description = "Taps an item from the numbered screen list by its [index]. Best for unlabeled icons or when several items share the same label.",
                agentOwner = AgentRole.PHONE_AGENT,
                inputSchema = listOf(SkillParamSpec("index", SkillParamType.INT, true, "Index shown in the screen list")),
                outputSchema = "{tapped: boolean}",
                requiredPermissions = listOf("ACCESSIBILITY"),
                safetyLevel = SafetyLevel.SAFE
            ) { args, _ ->
                if (!AccessibilityBridge.isConnected.value) {
                    return@AgentSkill SkillResult.Failure(NexAgentError.AccessibilityDisabled, NexAgentError.AccessibilityDisabled.detail)
                }
                val idx = (args["index"] as? Number)?.toInt() ?: (args["index"] as? String)?.trim()?.toIntOrNull()
                    ?: return@AgentSkill SkillResult.Failure(NexAgentError.AutomationFailed("index is required"), "index is required")
                if (AccessibilityBridge.tapElement(idx)) SkillResult.Success("Tapped item [$idx].")
                else SkillResult.Failure(NexAgentError.AutomationFailed("Item [$idx] is not on the last screen list"), "Item [$idx] not found.")
            }
        )

        register(
            AgentSkill(
                id = "press_enter",
                name = "Press Enter / Search",
                description = "Presses the keyboard enter/search action on the focused field (or taps a Search/Go button).",
                agentOwner = AgentRole.PHONE_AGENT,
                inputSchema = emptyList(),
                outputSchema = "{pressed: boolean}",
                requiredPermissions = listOf("ACCESSIBILITY"),
                safetyLevel = SafetyLevel.SAFE
            ) { _, _ ->
                if (!AccessibilityBridge.isConnected.value) {
                    return@AgentSkill SkillResult.Failure(NexAgentError.AccessibilityDisabled, NexAgentError.AccessibilityDisabled.detail)
                }
                if (AccessibilityBridge.pressEnter()) SkillResult.Success("Pressed enter/search.")
                else SkillResult.Failure(NexAgentError.AutomationFailed("No enter/search action available"), "Could not press enter.")
            }
        )

        register(
            AgentSkill(
                id = "copy_text",
                name = "Copy Text to Clipboard",
                description = "Copies generated or extracted text into the system clipboard.",
                agentOwner = AgentRole.PHONE_AGENT,
                inputSchema = listOf(SkillParamSpec("text", SkillParamType.STRING, true, "Text to copy")),
                outputSchema = "{copied: boolean}",
                requiredPermissions = emptyList(),
                safetyLevel = SafetyLevel.SAFE
            ) { args, ctx ->
                val text = args["text"] as String
                if (AccessibilityBridge.copyToClipboard(ctx.appContext, "NexAgent", text)) {
                    SkillResult.Success("Copied text to clipboard.")
                } else {
                    SkillResult.Failure(NexAgentError.AutomationFailed("Clipboard error"), "Could not access clipboard.")
                }
            }
        )

        // --- VISION AGENT SKILLS ---
        register(
            AgentSkill(
                id = "inspect_screen_tree",
                name = "Inspect Screen UI Tree",
                description = "Extracts non-password UI elements, labels, and coordinates from current screen.",
                agentOwner = AgentRole.VISION_AGENT,
                inputSchema = emptyList(),
                outputSchema = "{screen_summary: string}",
                requiredPermissions = listOf("ACCESSIBILITY"),
                safetyLevel = SafetyLevel.SAFE
            ) { _, _ ->
                if (!AccessibilityBridge.isConnected.value) {
                    return@AgentSkill SkillResult.Failure(NexAgentError.AccessibilityDisabled, NexAgentError.AccessibilityDisabled.detail)
                }
                val snap = AccessibilityBridge.captureCurrentScreen()
                    ?: return@AgentSkill SkillResult.Failure(NexAgentError.AutomationFailed("No active window"), "Could not read active screen tree.")
                SkillResult.Success(
                    summary = "Extracted ${snap.nodes.size} UI nodes from ${snap.packageName}.",
                    data = mapOf("screen_summary" to snap.summarizeForAgent())
                )
            }
        )

        register(
            AgentSkill(
                id = "capture_screen_vision",
                name = "Capture Screen Frame (MediaProjection)",
                description = "Captures a single screen frame with explicit MediaProjection consent.",
                agentOwner = AgentRole.VISION_AGENT,
                inputSchema = emptyList(),
                outputSchema = "{width: int, height: int, luminance: float}",
                requiredPermissions = listOf("MEDIA_PROJECTION"),
                safetyLevel = SafetyLevel.SENSITIVE
            ) { _, ctx ->
                val granted = ctx.screenCaptureManager.requestConsentIfNeeded()
                if (!granted) {
                    return@AgentSkill SkillResult.Failure(NexAgentError.ScreenCaptureMissing, NexAgentError.ScreenCaptureMissing.detail)
                }
                val frame = ctx.screenCaptureManager.captureSingleFrame()
                    ?: return@AgentSkill SkillResult.Failure(NexAgentError.ScreenCaptureMissing, "Screen capture returned empty frame.")
                SkillResult.Success(
                    summary = "Captured ${frame.width}x${frame.height} screen frame (avg luminance ${(frame.meanLuminance * 100).toInt()}%).",
                    data = mapOf("width" to frame.width.toString(), "height" to frame.height.toString())
                )
            }
        )

        register(
            AgentSkill(
                id = "pick_gallery_photo",
                name = "Search / Pick Gallery Photo",
                description = "Opens zero-permission Android Photo Picker to select a gallery image.",
                agentOwner = AgentRole.VISION_AGENT,
                inputSchema = emptyList(),
                outputSchema = "{picker_launched: boolean}",
                requiredPermissions = emptyList(),
                safetyLevel = SafetyLevel.SAFE
            ) { _, ctx ->
                val (ok, msg) = ctx.hardware.requestPhotoPicker()
                if (ok) SkillResult.Success(msg) else SkillResult.Failure(NexAgentError.AutomationFailed(msg), msg)
            }
        )

        // --- WEB AGENT SKILLS ---
        register(
            AgentSkill(
                id = "web_search",
                name = "Web Search",
                description = "Searches the web using Chrome or default browser.",
                agentOwner = AgentRole.WEB_AGENT,
                inputSchema = listOf(
                    SkillParamSpec("query", SkillParamType.STRING, true, "Search query"),
                    SkillParamSpec("browser", SkillParamType.STRING, false, "Optional browser e.g. chrome")
                ),
                outputSchema = "{searched: boolean}",
                requiredPermissions = emptyList(),
                safetyLevel = SafetyLevel.SAFE
            ) { args, ctx ->
                val query = args["query"] as String
                val browser = args["browser"] as? String
                val (ok, msg) = ctx.hardware.openWebSearch(query, browser)
                if (ok) SkillResult.Success(msg) else SkillResult.Failure(NexAgentError.AutomationFailed(msg), msg)
            }
        )

        register(
            AgentSkill(
                id = "open_url",
                name = "Open Public URL",
                description = "Opens a validated public https:// webpage in browser.",
                agentOwner = AgentRole.WEB_AGENT,
                inputSchema = listOf(SkillParamSpec("url", SkillParamType.STRING, true, "Public URL")),
                outputSchema = "{opened: boolean}",
                requiredPermissions = emptyList(),
                safetyLevel = SafetyLevel.SAFE
            ) { args, ctx ->
                val url = args["url"] as String
                val (ok, msg) = ctx.hardware.openPublicUrl(url)
                if (ok) SkillResult.Success(msg) else SkillResult.Failure(NexAgentError.AutomationFailed(msg), msg)
            }
        )

        register(
            AgentSkill(
                id = "read_webpage",
                name = "Read & Extract Public Webpage",
                description = "Fetches a public HTTPS page and extracts readable text for summarization.",
                agentOwner = AgentRole.WEB_AGENT,
                inputSchema = listOf(SkillParamSpec("url", SkillParamType.STRING, true, "Public HTTPS URL")),
                outputSchema = "{title: string, text_excerpt: string}",
                requiredPermissions = listOf("INTERNET"),
                safetyLevel = SafetyLevel.SAFE,
                timeoutMs = 15_000L
            ) { args, ctx ->
                val url = args["url"] as String
                val res = ctx.hardware.fetchPublicWebPageText(url)
                res.fold(
                    onSuccess = { page ->
                        SkillResult.Success(
                            summary = "Read '${page.title}': ${page.extractedText.take(260)}...",
                            data = mapOf("title" to page.title, "text" to page.extractedText)
                        )
                    },
                    onFailure = { err ->
                        SkillResult.Failure(NexAgentError.AutomationFailed(err.localizedMessage ?: "Fetch failed"), "Failed to read webpage: ${err.localizedMessage}")
                    }
                )
            }
        )

        // --- NOTIFICATION & MEMORY SKILLS ---
        register(
            AgentSkill(
                id = "read_notifications",
                name = "Read Recent Notifications",
                description = "Reads recent non-sensitive notifications via NotificationListenerService.",
                agentOwner = AgentRole.APP_AGENT,
                inputSchema = emptyList(),
                outputSchema = "{count: int, summary: string}",
                requiredPermissions = listOf("NOTIFICATION_LISTENER"),
                safetyLevel = SafetyLevel.SAFE
            ) { _, ctx ->
                if (!ctx.permissionManager.isNotificationListenerEnabled()) {
                    return@AgentSkill SkillResult.Failure(
                        NexAgentError.AutomationFailed("Notification Access disabled"),
                        "Notification Listener permission is not enabled in Android Settings."
                    )
                }
                val list = NotificationBridge.recentNotifications.value
                if (list.isEmpty()) {
                    SkillResult.Success("No active notifications found right now.")
                } else {
                    val summary = list.take(6).joinToString("\n") { n ->
                        "• ${n.appName}: ${n.title} — ${n.text}"
                    }
                    SkillResult.Success("Found ${list.size} notification(s):\n$summary")
                }
            }
        )

        register(
            AgentSkill(
                id = "save_memory",
                name = "Save User Preference or Fact",
                description = "Stores non-sensitive preference or contact nickname in local Room Memory.",
                agentOwner = AgentRole.MEMORY_AGENT,
                inputSchema = listOf(
                    SkillParamSpec("key", SkillParamType.STRING, true, "Memory key"),
                    SkillParamSpec("value", SkillParamType.STRING, true, "Memory value"),
                    SkillParamSpec("category", SkillParamType.STRING, false, "PREFERENCE | CONTACT_NICKNAME | CONTEXT_FACT")
                ),
                outputSchema = "{saved: boolean}",
                requiredPermissions = emptyList(),
                safetyLevel = SafetyLevel.SAFE
            ) { args, ctx ->
                val key = args["key"] as String
                val value = args["value"] as String
                val category = (args["category"] as? String).orEmpty().ifBlank { "CONTEXT_FACT" }
                val ok = ctx.memoryRepository.saveMemory(category, key, value)
                if (ok) {
                    SkillResult.Success("Saved '$key' to local Memory Agent.")
                } else {
                    SkillResult.Failure(
                        NexAgentError.AutomationFailed("Blocked by Security Policy"),
                        "Blocked saving '$key' because it matched sensitive credential/OTP rules."
                    )
                }
            }
        )
    }
}
