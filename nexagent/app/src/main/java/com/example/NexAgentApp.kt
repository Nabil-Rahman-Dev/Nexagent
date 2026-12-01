package com.example

import android.app.Application
import android.content.Context
import com.example.agents.MasterOrchestrator
import com.example.agents.SkillRegistry
import com.example.ai.brain.BrainEngine
import com.example.ai.cloud.GeminiCloudClient
import com.example.ai.cloud.GeminiTtsClient
import com.example.ai.local.LocalIntentEngine
import com.example.ai.router.HybridAiRouter
import com.example.automation.AutoReplyEngine
import com.example.automation.CustomWakeWordEngine
import com.example.automation.MaintenanceWorker
import com.example.automation.PermissionManager
import com.example.automation.PhoneHardwareController
import com.example.automation.ScreenCaptureManager
import com.example.automation.VoiceAgentController
import com.example.data.MemoryRepository
import com.example.data.NexAgentDatabase
import com.example.data.UserPreferencesRepository
import com.example.security.ApiKeyVault
import com.example.security.EmergencyStopController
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
        // Sweet Gemini female voice (falls back to the phone voice when offline / no key).
        container.voiceAgentController.attachCloudVoice(container.geminiTtsClient) {
            container.apiKeyVault.readApiKey()
        }
        MaintenanceWorker.schedule(this)
        // Open the TLS connection early so the first answer is not slow.
        appScope.launch { container.geminiCloudClient.warmUp() }
    }
}
