package com.nabil.nexagnet.domain

enum class AgentRole(
    val displayName: String,
    val codename: String,
    val summary: String
) {
    MASTER_CONTROLLER(
        displayName = "Master Controller",
        codename = "ORCH-01",
        summary = "Bilingual NLU (EN/BN), intent routing, planning, and recovery"
    ),
    VOICE_AGENT(
        displayName = "Voice Agent",
        codename = "VOX-02",
        summary = "Custom wake word, VAD, bilingual STT/TTS, listening modes"
    ),
    PHONE_AGENT(
        displayName = "Phone Agent",
        codename = "SYS-03",
        summary = "Hardware controls, gestures, accessibility navigation, screenshots"
    ),
    VISION_AGENT(
        displayName = "Vision Agent",
        codename = "VIS-04",
        summary = "Screen tree inspection, MediaProjection capture, OCR & layout"
    ),
    APP_AGENT(
        displayName = "App Agent",
        codename = "APP-05",
        summary = "App launching, search workflows, form & message drafting"
    ),
    WEB_AGENT(
        displayName = "Web Agent",
        codename = "WEB-06",
        summary = "Web search, HTTPS page extraction, summarization & links"
    ),
    MEMORY_AGENT(
        displayName = "Memory Agent",
        codename = "MEM-07",
        summary = "Room & DataStore preferences, habits, nicknames, expiration"
    ),
    TASK_AGENT(
        displayName = "Task Agent",
        codename = "TSK-08",
        summary = "Step breakdown, state machine, retries, pause/resume/cancel"
    ),
    SECURITY_AGENT(
        displayName = "Security Agent",
        codename = "SEC-09",
        summary = "Tool schema checks, OTP/payment guard, audit logs, emergency stop"
    )
}

enum class AgentRuntimeState {
    IDLE,
    ACTIVE,
    WAITING,
    ERROR,
    DISABLED
}

data class AgentStatusInfo(
    val role: AgentRole,
    val state: AgentRuntimeState = AgentRuntimeState.IDLE,
    val currentAction: String = "Standby",
    val skillCount: Int = 0,
    val lastUpdatedAt: Long = System.currentTimeMillis()
)

enum class TaskExecutionState(val label: String, val isTerminal: Boolean) {
    PENDING("Pending", false),
    PLANNING("Planning", false),
    RUNNING("Running", false),
    WAITING_FOR_PERMISSION("Waiting for Permission", false),
    WAITING_FOR_CONFIRMATION("Waiting for Confirmation", false),
    COMPLETED("Completed", true),
    FAILED("Failed", true),
    CANCELLED("Cancelled", true)
}

enum class RouteMode(val displayName: String) {
    LOCAL_ENGINE("Local Engine"),
    CLOUD_GEMINI("Gemini Cloud"),
    LOCAL_FALLBACK("Local Fallback")
}

enum class SafetyLevel(val label: String) {
    SAFE("Safe"),
    SENSITIVE("Requires Confirmation"),
    RESTRICTED("Blocked / Guarded")
}

enum class ListeningMode(val displayName: String, val description: String) {
    TAP_TO_TALK("Tap to Talk", "Starts microphone only when you press the mic button"),
    ALWAYS_LISTENING("Always Listening", "Runs foreground microphone service with persistent notification"),
    HEADPHONE_ONLY("Headphone Mode", "Activates hands-free listening only when wired/Bluetooth headset is connected")
}

enum class AutoReplyMode(val displayName: String, val description: String) {
    OFF("Off", "Never reply to incoming messages"),
    ASK("Ask me first", "Reads the message aloud, drafts a reply and waits for your voice approval"),
    AUTO("Automatic", "Replies to direct messages on its own using the AI brain")
}

enum class PreferredLanguage(val displayName: String, val localeTag: String) {
    AUTO("Auto (EN + বাংলা)", "auto"),
    ENGLISH("English", "en-US"),
    BENGALI("বাংলা (Bengali)", "bn-BD")
}

enum class GeminiModelOption(
    val modelId: String,
    val displayName: String,
    val description: String
) {
    GEMINI_3_6_FLASH(
        modelId = "gemini-3.6-flash",
        displayName = "Gemini 3.6 Flash (Free, Default)",
        description = "Free-tier fast reasoning and tool planning"
    ),
    GEMINI_3_8_FLASH(
        modelId = "gemini-3.8-flash",
        displayName = "Gemini 3.8 Flash (Free)",
        description = "Newest free Flash model, strongest reasoning on free tier"
    ),
    GEMINI_3_5_FLASH_LITE(
        modelId = "gemini-3.5-flash-lite",
        displayName = "Gemini 3.5 Flash-Lite (Free)",
        description = "Lowest latency, best for quick replies and auto-reply"
    ),
    GEMINI_3_1_FLASH_LITE(
        modelId = "gemini-3.1-flash-lite",
        displayName = "Gemini 3.1 Flash-Lite (Free)",
        description = "Lightweight free fallback model"
    );

    companion object {
        val DEFAULT = GEMINI_3_6_FLASH

        /** Ordered list tried automatically when the selected model is unavailable or rate limited. */
        val FALLBACK_CHAIN: List<String> = listOf(
            GEMINI_3_6_FLASH.modelId,
            GEMINI_3_5_FLASH_LITE.modelId,
            GEMINI_3_1_FLASH_LITE.modelId,
            "gemini-flash-latest"
        )

        fun fromId(id: String): GeminiModelOption {
            return entries.firstOrNull { it.modelId == id } ?: DEFAULT
        }
    }
}

data class TaskStep(
    val index: Int,
    val title: String,
    val skillId: String,
    val agentRole: AgentRole,
    val argsSummary: String,
    val state: TaskExecutionState = TaskExecutionState.PENDING,
    val outputMessage: String = ""
)

data class PendingConfirmation(
    val taskId: String,
    val stepIndex: Int,
    val skillId: String,
    val actionTitle: String,
    val explanation: String,
    val riskNotice: String,
    val argsPreview: Map<String, String>
)

sealed class NexAgentError(
    val code: String,
    val title: String,
    val detail: String,
    val solution: String
) {
    data object InvalidApiKey : NexAgentError(
        code = "ERR_INVALID_API_KEY",
        title = "Invalid Gemini API Key",
        detail = "Google Gemini rejected the configured BYOK API key.",
        solution = "Open Gemini Configuration, verify your key from Google AI Studio, and run Test Connection."
    )

    data object QuotaExceeded : NexAgentError(
        code = "ERR_QUOTA_EXCEEDED",
        title = "API Quota or Rate Limit Exceeded",
        detail = "Your personal Gemini API quota or per-minute rate limit has been reached.",
        solution = "Wait a minute (free tier is rate limited), switch to gemini-3.5-flash-lite, or check quota in Google AI Studio. Local commands remain active."
    )

    data object NoInternet : NexAgentError(
        code = "ERR_NO_INTERNET",
        title = "No Internet Connection",
        detail = "Cloud Gemini requires an active internet connection.",
        solution = "Reconnect to Wi-Fi or mobile data, or continue using offline Local Engine commands."
    )

    data class UnsupportedModel(val modelId: String) : NexAgentError(
        code = "ERR_UNSUPPORTED_MODEL",
        title = "Unsupported Gemini Model",
        detail = "Model '$modelId' is unavailable for your key or API endpoint.",
        solution = "Switch to gemini-3.6-flash in Gemini Configuration. Older 2.5 models are no longer available to new API keys."
    )

    data object MicrophonePermissionDenied : NexAgentError(
        code = "ERR_MIC_DENIED",
        title = "Microphone Permission Denied",
        detail = "Voice recognition and custom wake word require Microphone access.",
        solution = "Grant Microphone permission in Permissions Dashboard or Android App Settings."
    )

    data object AccessibilityDisabled : NexAgentError(
        code = "ERR_ACCESSIBILITY_OFF",
        title = "Accessibility Service Disabled",
        detail = "Screen navigation, tapping, scrolling, and text entry require NexAgent AccessibilityService.",
        solution = "Open Android Accessibility Settings from Permissions Dashboard and enable NexAgent."
    )

    data object WakeWordNotDetected : NexAgentError(
        code = "ERR_WAKE_WORD_MISS",
        title = "Wake Word Not Detected",
        detail = "Ambient noise or low sensitivity prevented wake-phrase detection.",
        solution = "Speak clearly in a quiet room, adjust sensitivity in Wake Word Settings, or use Tap to Talk."
    )

    data object ScreenCaptureMissing : NexAgentError(
        code = "ERR_MEDIA_PROJECTION_MISSING",
        title = "Screen Capture Permission Missing",
        detail = "Pixel-level screen capture requires explicit MediaProjection consent.",
        solution = "Grant screen capture when prompted, or rely on Accessibility UI tree inspection."
    )

    data class AppNotFound(val appName: String) : NexAgentError(
        code = "ERR_APP_NOT_FOUND",
        title = "Target App Not Found",
        detail = "No installed launchable app matched '$appName'.",
        solution = "Check that the app is installed on this device and try its exact launcher name."
    )

    data class AutomationFailed(val reason: String) : NexAgentError(
        code = "ERR_AUTOMATION_FAILED",
        title = "Automation Step Failed",
        detail = reason,
        solution = "Verify the target screen is visible and required permissions are enabled."
    )

    data object TaskCancelled : NexAgentError(
        code = "ERR_TASK_CANCELLED",
        title = "Task Cancelled",
        detail = "Execution was halted by user request or Emergency Stop.",
        solution = "Issue a new command whenever you are ready."
    )

    data object BackgroundServiceRestricted : NexAgentError(
        code = "ERR_BG_RESTRICTED",
        title = "Background Service Restricted",
        detail = "Android 14+ or OEM battery optimization (e.g. Tecno HiOS) restricted background execution.",
        solution = "Disable battery optimization for NexAgent and enable Auto-start in OEM Phone Master settings."
    )
}

/** NORMAL = fast, chat-like replies. TASK = deep planning and finishing long jobs. */
enum class AssistantMode { NORMAL, TASK }
