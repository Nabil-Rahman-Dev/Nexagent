package com.nabil.nexagnet

import android.app.Application
import android.content.Context
import com.nabil.nexagnet.agents.MasterOrchestrator
import com.nabil.nexagnet.agents.SkillRegistry
import com.nabil.nexagnet.ai.brain.BrainEngine
import com.nabil.nexagnet.ai.cloud.GeminiCloudClient
import com.nabil.nexagnet.ai.cloud.GeminiTtsClient
import com.nabil.nexagnet.ai.local.LocalIntentEngine
import com.nabil.nexagnet.ai.router.HybridAiRouter
import com.nabil.nexagnet.automation.AutoReplyEngine
import com.nabil.nexagnet.automation.CustomWakeWordEngine
import com.nabil.nexagnet.automation.MaintenanceWorker
import com.nabil.nexagnet.automation.PermissionManager
import com.nabil.nexagnet.automation.PhoneHardwareController
import com.nabil.nexagnet.automation.ScreenCaptureManager
import com.nabil.nexagnet.automation.VoiceAgentController
import com.nabil.nexagnet.data.MemoryRepository
import com.nabil.nexagnet.data.NexAgentDatabase
import com.nabil.nexagnet.data.UserPreferencesRepository
import com.nabil.nexagnet.security.ApiKeyVault
import com.nabil.nexagnet.security.EmergencyStopController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val emergencyStopController = EmergencyStopController()
    val apiKeyVault = ApiKeyVault(appContext, fallbackKey = BuildConfig.GEMINI_API_KEY)
    val preferencesRepository = UserPreferencesRepository(appContext)
    val database = NexAgentDatabase.getInstance(appContext)
    val memoryRepository = MemoryRepository(
        conversationDao = database.conversationDao(),
        taskRecordDao = database.taskRecordDao(),
        memoryEntryDao = database.memoryEntryDao(),
        securityAuditDao = database.securityAuditDao()
    )

    val permissionManager = PermissionManager(appContext)
    val hardwareController = PhoneHardwareController(appContext)
    val screenCaptureManager = ScreenCaptureManager(appContext)
    val wakeWordEngine = CustomWakeWordEngine(appContext)
    val voiceAgentController = VoiceAgentController(appContext, wakeWordEngine)

    val geminiCloudClient = GeminiCloudClient()
    val geminiTtsClient = GeminiTtsClient()
    val localIntentEngine = LocalIntentEngine()
    val hybridAiRouter = HybridAiRouter(localIntentEngine, geminiCloudClient)
    val skillRegistry = SkillRegistry()
    val brainEngine = BrainEngine(appContext, memoryRepository)
    val autoReplyEngine = AutoReplyEngine(
        context = appContext,
        prefsRepo = preferencesRepository,
        vault = apiKeyVault,
        gemini = geminiCloudClient,
        memory = memoryRepository,
        brain = brainEngine,
        emergency = emergencyStopController
    )

    val masterOrchestrator = MasterOrchestrator(
        appContext = appContext,
        skillRegistry = skillRegistry,
        router = hybridAiRouter,
        apiKeyVault = apiKeyVault,
        preferencesRepository = preferencesRepository,
        memoryRepository = memoryRepository,
        permissionManager = permissionManager,
        hardwareController = hardwareController,
        screenCaptureManager = screenCaptureManager,
        voiceController = voiceAgentController,
        emergencyStopController = emergencyStopController,
        brain = brainEngine
    )
}

class NexAgentApp : Application() {
    private val appScope = CoroutineScope(Dispatchers.IO)

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        com.nabil.nexagnet.automation.MacroStore.init(this)
        // Sweet Gemini female voice (falls back to the phone voice when offline / no key).
        container.voiceAgentController.attachCloudVoice(container.geminiTtsClient) {
            container.apiKeyVault.readApiKey()
        }
        appScope.launch {
            container.preferencesRepository.settingsFlow.collect { container.voiceAgentController.voiceName = it.voiceName }
        }
        MaintenanceWorker.schedule(this)
        // Open the TLS connection early so the first answer is not slow.
        appScope.launch { container.geminiCloudClient.warmUp() }
    }
}
