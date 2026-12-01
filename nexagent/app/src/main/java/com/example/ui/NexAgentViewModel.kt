package com.example.ui

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.agents.ActiveTaskSnapshot
import com.example.agents.AgentSkill
import com.example.agents.SkillResult
import com.example.ai.cloud.ConnectionTestResult
import com.example.ai.local.LocalAiCapabilityStatus
import com.example.automation.AccessibilityBridge
import com.example.automation.AgentNotificationItem
import com.example.automation.NotificationBridge
import com.example.automation.PermissionManager
import com.example.automation.ScreenCaptureBridge
import com.example.automation.SystemAutomationSnapshot
import com.example.automation.UiSystemLauncherRequest
import com.example.automation.VoiceListeningService
import com.example.automation.VoiceServiceState
import com.example.automation.WakeWordTelemetry
import com.example.data.ConversationMessageEntity
import com.example.data.MemoryEntryEntity
import com.example.data.NexAgentSettings
import com.example.data.SecurityAuditLogEntity
import com.example.data.TaskRecordEntity
import com.example.domain.AgentStatusInfo
import com.example.domain.AutoReplyMode
import com.example.domain.GeminiModelOption
import com.example.domain.ListeningMode
import com.example.domain.PendingConfirmation
import com.example.domain.PreferredLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class NexAgentViewModel(
    private val appContext: Context,
    private val container: AppContainer
) : ViewModel() {

    val settings: StateFlow<NexAgentSettings> = container.preferencesRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, NexAgentSettings())

    val permissions: StateFlow<SystemAutomationSnapshot> = container.permissionManager.snapshot
    val agentStatuses: StateFlow<List<AgentStatusInfo>> = container.masterOrchestrator.agentStatuses
    val activeTasks: StateFlow<List<ActiveTaskSnapshot>> = container.masterOrchestrator.activeTasks
    val pendingConfirmation: StateFlow<PendingConfirmation?> = container.masterOrchestrator.pendingConfirmation
    val emergencyHalted: StateFlow<Boolean> = container.emergencyStopController.emergencyHalted

    val messages: StateFlow<List<ConversationMessageEntity>> = container.memoryRepository.messages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val taskHistory: StateFlow<List<TaskRecordEntity>> = container.memoryRepository.allTasks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val memories: StateFlow<List<MemoryEntryEntity>> = container.memoryRepository.memories
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val auditLogs: StateFlow<List<SecurityAuditLogEntity>> = container.memoryRepository.auditLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val wakeWordTelemetry: StateFlow<WakeWordTelemetry> = container.wakeWordEngine.telemetry
    val voiceServiceRunning: StateFlow<Boolean> = VoiceServiceState.isRunning
    val isRecordingSpeech: StateFlow<Boolean> = container.voiceAgentController.isRecordingSpeech
    val partialTranscript: StateFlow<String> = container.voiceAgentController.partialTranscript
    val voiceError: StateFlow<String?> = container.voiceAgentController.voiceError
    val recentNotifications: StateFlow<List<AgentNotificationItem>> = NotificationBridge.recentNotifications
    val launcherRequests: SharedFlow<UiSystemLauncherRequest> = container.hardwareController.launcherRequests

    private val _hasSavedApiKey = MutableStateFlow(container.apiKeyVault.hasApiKey())
    val hasSavedApiKey: StateFlow<Boolean> = _hasSavedApiKey.asStateFlow()

    private val _maskedApiKey = MutableStateFlow(container.apiKeyVault.maskedKeyPreview())
    val maskedApiKey: StateFlow<String?> = _maskedApiKey.asStateFlow()

    private val _connectionTestResult = MutableStateFlow<ConnectionTestResult?>(null)
    val connectionTestResult: StateFlow<ConnectionTestResult?> = _connectionTestResult.asStateFlow()

    private val _isTestingConnection = MutableStateFlow(false)
    val isTestingConnection: StateFlow<Boolean> = _isTestingConnection.asStateFlow()

    private val _localAiStatus = MutableStateFlow(container.localIntentEngine.probeLocalAiStatus(appContext))
    val localAiStatus: StateFlow<LocalAiCapabilityStatus> = _localAiStatus.asStateFlow()

    private val _wakeWordTestStatus = MutableStateFlow<String?>(null)
    val wakeWordTestStatus: StateFlow<String?> = _wakeWordTestStatus.asStateFlow()

    private val _skillTestBanner = MutableStateFlow<String?>(null)
    val skillTestBanner: StateFlow<String?> = _skillTestBanner.asStateFlow()

    val allSkills: List<AgentSkill> = container.skillRegistry.getAllSkills()
    val permissionManager: PermissionManager = container.permissionManager

    fun refreshSystemStatus() {
        container.permissionManager.refresh()
        _localAiStatus.value = container.localIntentEngine.probeLocalAiStatus(appContext)
        _hasSavedApiKey.value = container.apiKeyVault.hasApiKey()
        _maskedApiKey.value = container.apiKeyVault.maskedKeyPreview()
    }

    fun sendCommand(command: String, isVoice: Boolean = false, includeScreenVision: Boolean = false) {
        container.masterOrchestrator.processCommand(command, isVoice, includeScreenVision)
    }

    fun startTapToTalk(onTranscriptCaptured: ((String) -> Unit)? = null) {
        val currentSettings = settings.value
        container.voiceAgentController.startSingleSpeechRecognition(
            language = currentSettings.preferredLanguage,
            listeningMode = currentSettings.listeningMode,
            onResult = { transcript ->
                onTranscriptCaptured?.invoke(transcript)
                if (onTranscriptCaptured == null) {
                    sendCommand(transcript, isVoice = true)
                }
            },
            onError = { /* exposed via voiceError StateFlow */ }
        )
    }

    fun stopTapToTalk() {
        container.voiceAgentController.stopSpeechRecognition()
    }

    fun testCustomWakeWordLive() {
        val current = settings.value
        _wakeWordTestStatus.value = "Listening... Say \"${current.wakeWordPhrase}\""
        container.voiceAgentController.startSingleSpeechRecognition(
            language = current.preferredLanguage,
            listeningMode = ListeningMode.TAP_TO_TALK,
            onResult = { heard ->
                val matched = container.wakeWordEngine.reportPhraseVerification(
                    transcript = heard,
                    targetPhrase = current.wakeWordPhrase,
                    sensitivity = current.wakeWordSensitivity
                )
                _wakeWordTestStatus.value = if (matched) {
                    "Matched \"$heard\" against \"${current.wakeWordPhrase}\""
                } else {
                    "Heard \"$heard\" — did not match \"${current.wakeWordPhrase}\""
                }
            },
            onError = { err ->
                _wakeWordTestStatus.value = err
            }
        )
    }

    fun testWakeWordWithText(simulatedHeard: String) {
        val current = settings.value
        val matched = container.wakeWordEngine.reportPhraseVerification(
            transcript = simulatedHeard,
            targetPhrase = current.wakeWordPhrase,
            sensitivity = current.wakeWordSensitivity
        )
        _wakeWordTestStatus.value = if (matched) {
            "Matched \"$simulatedHeard\" against \"${current.wakeWordPhrase}\""
        } else {
            "Did not match \"$simulatedHeard\" (threshold sensitivity ${(current.wakeWordSensitivity * 100).toInt()}%)"
        }
    }

    fun validateWakeWordPhrase(phrase: String): Pair<Boolean, String> {
        return container.wakeWordEngine.validatePhrase(phrase)
    }

    fun saveWakeWordConfig(phrase: String, enabled: Boolean, sensitivity: Float) {
        viewModelScope.launch {
            container.preferencesRepository.setWakeWordConfig(phrase, enabled, sensitivity)
            if (enabled && permissions.value.microphone == com.example.automation.PermissionState.GRANTED) {
                container.preferencesRepository.setListeningMode(ListeningMode.ALWAYS_LISTENING)
                VoiceListeningService.start(appContext)
            } else if (!enabled) {
                VoiceListeningService.stop(appContext)
            }
            refreshSystemStatus()
        }
    }

    fun setListeningMode(mode: ListeningMode) {
        viewModelScope.launch {
            container.preferencesRepository.setListeningMode(mode)
            if (mode == ListeningMode.ALWAYS_LISTENING &&
                settings.value.wakeWordEnabled &&
                permissions.value.microphone == com.example.automation.PermissionState.GRANTED
            ) {
                VoiceListeningService.start(appContext)
            } else if (mode != ListeningMode.ALWAYS_LISTENING) {
                VoiceListeningService.stop(appContext)
            }
        }
    }

    fun saveApiKey(rawKey: String, modelId: String) {
        viewModelScope.launch {
            container.apiKeyVault.saveApiKey(rawKey)
            container.preferencesRepository.setSelectedModel(modelId)
            _hasSavedApiKey.value = container.apiKeyVault.hasApiKey()
            _maskedApiKey.value = container.apiKeyVault.maskedKeyPreview()
            container.memoryRepository.logSecurityEvent(
                eventType = "API_KEY_OP",
                agentName = "Security Agent",
                skillId = "keystore_vault",
                decision = "ALLOWED",
                detail = "Encrypted and saved BYOK Gemini API key in Android Keystore AES-256-GCM vault."
            )
        }
    }

    fun testGeminiConnection(rawOrSavedKey: String?, modelId: String) {
        viewModelScope.launch {
            _isTestingConnection.value = true
            val keyToUse = rawOrSavedKey?.takeIf { it.isNotBlank() } ?: container.apiKeyVault.readApiKey().orEmpty()
            val result = container.geminiCloudClient.testConnection(keyToUse, modelId)
            _connectionTestResult.value = result
            if (result.success) {
                container.preferencesRepository.setLastConnectionVerifiedAt(System.currentTimeMillis())
            }
            _isTestingConnection.value = false
        }
    }

    fun deleteApiKey() {
        viewModelScope.launch {
            container.apiKeyVault.deleteApiKey()
            _hasSavedApiKey.value = false
            _maskedApiKey.value = null
            _connectionTestResult.value = null
            container.memoryRepository.logSecurityEvent(
                eventType = "API_KEY_OP",
                agentName = "Security Agent",
                skillId = "keystore_vault",
                decision = "INFO",
                detail = "Deleted BYOK Gemini API key from private encrypted storage."
            )
        }
    }

    fun setSelectedModel(model: GeminiModelOption) {
        viewModelScope.launch {
            container.preferencesRepository.setSelectedModel(model.modelId)
        }
    }

    fun setPreferredLanguage(language: PreferredLanguage) {
        viewModelScope.launch {
            container.preferencesRepository.setPreferredLanguage(language)
        }
    }

    fun setLocalOnlyMode(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setLocalOnlyMode(enabled)
        }
    }

    fun setAllowCloudScreenAnalysis(allowed: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setAllowCloudScreenAnalysis(allowed)
        }
    }

    fun setVoiceFeedbackEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setVoiceFeedbackEnabled(enabled)
        }
    }

    fun setRequireConfirmation(required: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setRequireConfirmationForSensitive(required)
        }
    }

    fun setShizukuEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setShizukuEnabled(enabled)
        }
    }

    fun setAutoCloseOnLaunch(v: Boolean) { viewModelScope.launch { container.preferencesRepository.setAutoCloseOnLaunch(v) } }

    fun setFloatingBubbleEnabled(v: Boolean) { viewModelScope.launch { container.preferencesRepository.setFloatingBubbleEnabled(v) } }

    fun setAutoReplyMode(m: AutoReplyMode) { viewModelScope.launch { container.preferencesRepository.setAutoReplyMode(m) } }

    fun setAutoReplyDisclose(v: Boolean) { viewModelScope.launch { container.preferencesRepository.setAutoReplyDisclose(v) } }

    fun setFollowUpListening(v: Boolean) { viewModelScope.launch { container.preferencesRepository.setFollowUpListening(v) } }

    fun saveBrainProfile(assistantName: String, ownerName: String, persona: String) {
        viewModelScope.launch { container.preferencesRepository.setBrainProfile(assistantName, ownerName, persona) }
    }

    fun startBackgroundAgent() { VoiceListeningService.start(appContext) }

    fun stopBackgroundAgent() { VoiceListeningService.stop(appContext) }

    fun completeSetupWizard() {
        viewModelScope.launch {
            container.preferencesRepository.setSetupCompleted(true)
        }
    }

    fun reopenSetupWizard() {
        viewModelScope.launch {
            container.preferencesRepository.setSetupCompleted(false)
        }
    }

    fun triggerEmergencyStop() {
        container.emergencyStopController.triggerEmergencyStop()
    }

    fun resetEmergencyStop() {
        container.emergencyStopController.resetEmergencyFlag()
    }

    fun respondToPendingConfirmation(approved: Boolean) {
        container.masterOrchestrator.respondToPendingConfirmation(approved)
    }

    fun togglePauseTask(taskId: String) {
        container.masterOrchestrator.togglePauseTask(taskId)
    }

    fun cancelTask(taskId: String) {
        container.masterOrchestrator.cancelTask(taskId)
    }

    fun clearCompletedTasks() {
        viewModelScope.launch { container.memoryRepository.clearCompletedTasks() }
    }

    fun clearConversation() {
        viewModelScope.launch { container.memoryRepository.clearConversation() }
    }

    fun saveMemoryEntry(category: String, key: String, value: String) {
        viewModelScope.launch { container.memoryRepository.saveMemory(category, key, value) }
    }

    fun updateMemoryEntry(entry: MemoryEntryEntity) {
        viewModelScope.launch { container.memoryRepository.updateMemoryEntry(entry) }
    }

    fun deleteMemoryEntry(id: Long) {
        viewModelScope.launch { container.memoryRepository.deleteMemory(id) }
    }

    fun clearAllMemories() {
        viewModelScope.launch { container.memoryRepository.clearAllMemories() }
    }

    fun clearAuditLogs() {
        viewModelScope.launch { container.memoryRepository.clearAuditLogs() }
    }

    fun requestMediaProjectionConsent() {
        viewModelScope.launch {
            container.screenCaptureManager.requestConsentIfNeeded()
            refreshSystemStatus()
        }
    }

    fun testSafeSkill(skillId: String, args: Map<String, Any?> = emptyMap()) {
        viewModelScope.launch {
            val ctx = com.example.agents.SkillExecutionContext(
                appContext = appContext,
                hardware = container.hardwareController,
                permissionManager = container.permissionManager,
                screenCaptureManager = container.screenCaptureManager,
                memoryRepository = container.memoryRepository,
                allowCloudScreenAnalysis = settings.value.allowCloudScreenAnalysis
            )
            val result = container.skillRegistry.executeSkill(skillId, args, ctx)
            _skillTestBanner.value = when (result) {
                is SkillResult.Success -> "[$skillId] ${result.summary}"
                is SkillResult.Failure -> "[$skillId] Failed: ${result.message}"
            }
        }
    }

    fun clearSkillTestBanner() {
        _skillTestBanner.value = null
    }

    fun openSystemSettings(intent: Intent) {
        container.permissionManager.launchSettingsSafely(intent)
    }

    fun isHeadphoneConnected(): Boolean = container.voiceAgentController.isHeadphoneConnected()

    fun getAccessibilitySnapshotSummary(): String {
        return AccessibilityBridge.latestScreen.value?.summarizeForAgent()
            ?: "No accessibility screen snapshot captured yet."
    }

    fun hasMediaProjectionFrame(): Boolean = ScreenCaptureBridge.lastCapturedFrame.value != null

    class Factory(
        private val context: Context,
        private val container: AppContainer
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return NexAgentViewModel(context.applicationContext, container) as T
        }
    }
}
