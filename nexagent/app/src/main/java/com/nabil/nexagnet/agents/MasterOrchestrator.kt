package com.nabil.nexagnet.agents

import android.content.Context
import com.nabil.nexagnet.ai.brain.BrainEngine
import com.nabil.nexagnet.ai.cloud.ChatTurn
import com.nabil.nexagnet.ai.cloud.PlannedSkillCall
import com.nabil.nexagnet.ai.router.HybridAiRouter
import com.nabil.nexagnet.automation.AccessibilityBridge
import com.nabil.nexagnet.automation.AgentActivityBus
import com.nabil.nexagnet.automation.AgentActivityState
import com.nabil.nexagnet.automation.PermissionManager
import com.nabil.nexagnet.automation.PhoneHardwareController
import com.nabil.nexagnet.automation.ScreenCaptureBridge
import com.nabil.nexagnet.automation.ScreenCaptureManager
import com.nabil.nexagnet.automation.VoiceAgentController
import com.nabil.nexagnet.automation.VoiceListeningService
import com.nabil.nexagnet.data.MemoryRepository
import com.nabil.nexagnet.data.TaskRecordEntity
import com.nabil.nexagnet.data.UserPreferencesRepository
import com.nabil.nexagnet.domain.AgentRole
import com.nabil.nexagnet.domain.AgentRuntimeState
import com.nabil.nexagnet.domain.AgentStatusInfo
import com.nabil.nexagnet.domain.NexAgentError
import com.nabil.nexagnet.domain.PendingConfirmation
import com.nabil.nexagnet.domain.RouteMode
import com.nabil.nexagnet.domain.SafetyLevel
import com.nabil.nexagnet.domain.TaskExecutionState
import com.nabil.nexagnet.domain.TaskStep
import com.nabil.nexagnet.security.ApiKeyVault
import com.nabil.nexagnet.security.EmergencyStopController
import com.nabil.nexagnet.security.SecurityPolicyValidator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.util.UUID

data class ActiveTaskSnapshot(
    val taskId: String,
    val command: String,
    val state: TaskExecutionState,
    val routeMode: RouteMode,
    val steps: List<TaskStep>,
    val currentStepIndex: Int,
    val isPaused: Boolean = false
)

private const val MAX_TASK_ROUNDS = 40
private const val MAX_NORMAL_ROUNDS = 8

/** Skills that change what is on screen: after them we wait for the UI to settle before looking again. */
private val UI_CHANGING_SKILLS = setOf(
    "open_app", "click_by_text", "click_element", "tap_screen", "swipe_screen", "scroll_screen", "type_text", "press_enter",
    "navigate_home", "navigate_back", "play_on_youtube", "open_url", "web_search", "open_settings_page",
    "system_action", "navigate_to", "open_wifi_settings", "open_bluetooth_settings"
)
private const val CONFIRMATION_TIMEOUT_MS = 60_000L

/**
 * Coordinates the 9 logical NexAgent agents:
 * Master Controller, Voice, Phone, Vision, App, Web, Memory, Task, and Security.
 */
class MasterOrchestrator(
    private val appContext: Context,
    val skillRegistry: SkillRegistry,
    private val router: HybridAiRouter,
    private val apiKeyVault: ApiKeyVault,
    private val preferencesRepository: UserPreferencesRepository,
    private val memoryRepository: MemoryRepository,
    private val permissionManager: PermissionManager,
    private val hardwareController: PhoneHardwareController,
    private val screenCaptureManager: ScreenCaptureManager,
    private val voiceController: VoiceAgentController,
    private val emergencyStopController: EmergencyStopController,
    private val brain: BrainEngine
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _agentStatuses = MutableStateFlow(initialAgentStatuses())
    val agentStatuses: StateFlow<List<AgentStatusInfo>> = _agentStatuses.asStateFlow()

    private val _activeTasks = MutableStateFlow<List<ActiveTaskSnapshot>>(emptyList())
    val activeTasks: StateFlow<List<ActiveTaskSnapshot>> = _activeTasks.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingConfirmation?>(null)
    val pendingConfirmation: StateFlow<PendingConfirmation?> = _pendingConfirmation.asStateFlow()

    private val runningJobs = mutableMapOf<String, Job>()
    private val confirmationWaiters = mutableMapOf<String, CompletableDeferred<Boolean>>()
    private val pausedTaskIds = mutableSetOf<String>()

    init {
        emergencyStopController.registerStopHook {
            cancelAllRunningTasks(byEmergencyStop = true)
            VoiceListeningService.stop(appContext)
            voiceController.stopSpeechRecognition()
            voiceController.stopSpeaking()
            scope.launch {
                memoryRepository.logSecurityEvent(
                    eventType = "EMERGENCY_STOP",
                    agentName = AgentRole.SECURITY_AGENT.displayName,
                    skillId = "global_emergency_stop",
                    decision = "ALLOWED",
                    detail = "Emergency STOP activated: halted all running tasks and microphone services."
                )
            }
        }
    }

    private fun initialAgentStatuses(): List<AgentStatusInfo> {
        return AgentRole.entries.map { role ->
            val count = when (role) {
                AgentRole.MASTER_CONTROLLER -> 1
                AgentRole.VOICE_AGENT -> 3
                AgentRole.TASK_AGENT -> 2
                AgentRole.SECURITY_AGENT -> 2
                else -> skillRegistry.getSkillsForAgent(role).size
            }
            AgentStatusInfo(role = role, skillCount = count)
        }
    }

    private fun setAgentState(role: AgentRole, state: AgentRuntimeState, action: String) {
        _agentStatuses.value = _agentStatuses.value.map { info ->
            if (info.role == role) {
                info.copy(state = state, currentAction = action, lastUpdatedAt = System.currentTimeMillis())
            } else {
                info
            }
        }
    }

    /**
     * Runs one user command through the full agent loop:
     * brain context -> plan (Gemini or local) -> secured execution -> observe results -> re-plan (max 4 rounds)
     * -> final reply. [onFinished] receives the final human-readable reply (also when failed/cancelled).
     */
    fun processCommand(
        rawCommand: String,
        isVoice: Boolean = false,
        includeScreenVision: Boolean = false,
        speakReply: Boolean = true,
        onFinished: ((String) -> Unit)? = null
    ): String {
        val command = rawCommand.trim()
        if (command.isEmpty()) {
            onFinished?.invoke("")
            return ""
        }

        emergencyStopController.resetEmergencyFlag()
        val taskId = UUID.randomUUID().toString().take(8)
        val lang = if (command.any { it in '\u0980'..'\u09FF' }) "bn" else "en"

        val job = scope.launch {
            var finalReply = ""
            AgentActivityBus.setState(AgentActivityState.THINKING)
            try {
                finalReply = runAgentLoop(taskId, command, lang, isVoice && speakReply, includeScreenVision)
            } catch (c: kotlinx.coroutines.CancellationException) {
                finalReply = "Cancelled."
                throw c
            } catch (t: Throwable) {
                finalReply = "Something went wrong: ${t.localizedMessage ?: "unknown error"}"
                runCatching {
                    memoryRepository.upsertTask(
                        TaskRecordEntity(
                            id = taskId, title = command.take(60), command = command,
                            state = TaskExecutionState.FAILED.name, stepsSummary = "Crashed",
                            errorMessage = finalReply
                        )
                    )
                    memoryRepository.addMessage("ASSISTANT", finalReply, lang)
                }
                removeActiveTask(taskId)
                resetAgentsToIdle()
            } finally {
                if (AgentActivityBus.state.value == AgentActivityState.THINKING) {
                    AgentActivityBus.setState(AgentActivityState.IDLE)
                }
                onFinished?.invoke(finalReply)
            }
        }

        runningJobs[taskId] = job
        return taskId
    }

    private suspend fun runAgentLoop(
        taskId: String,
        command: String,
        lang: String,
        isVoice: Boolean,
        includeScreenVision: Boolean
    ): String {
        val prefs = preferencesRepository.settingsFlow.first()

        // Brain context is read BEFORE saving the new message so the history does not contain it twice.
        // Independent reads run in parallel; DB writes run alongside the first AI call instead of before it.
        val taskMode = prefs.assistantMode == com.nabil.nexagnet.domain.AssistantMode.TASK
        val maxRounds = if (taskMode) MAX_TASK_ROUNDS else MAX_NORMAL_ROUNDS
        val kind = com.nabil.nexagnet.ai.brain.TaskClassifier.classify(command)
        // Intelligent routing: deep requests (and Task mode) get the stronger model, quick chat gets the fastest.
        val useStrongModel = taskMode || com.nabil.nexagnet.ai.brain.TaskClassifier.needsStrongModel(kind)
        val (basePrompt, history, memorySummary) = kotlinx.coroutines.coroutineScope {
            val a = async { brain.buildBrainPrompt(prefs) }
            val b = async { brain.buildHistory() }
            val c = async { brain.buildMemorySummary() }
            Triple(a.await(), b.await(), c.await())
        }
        val modeText = if (taskMode) {
            "MODE: TASK (deep). The owner gave you a job. First understand the whole goal, silently plan every step, then do it " +
                "completely without stopping to ask unless something is genuinely ambiguous. Verify on screen that each step worked, " +
                "recover from problems, split big jobs into phases and keep track of what is done and what remains. Finish the entire job."
        } else {
            "MODE: NORMAL (fast). Reply immediately like a great chat assistant: answer questions directly in 1-3 spoken sentences, " +
                "chat naturally, and still do any action the owner asks without asking permission."
        }
        val routines = com.nabil.nexagnet.automation.MacroStore.summaryForPrompt(appContext)
        val brainPrompt = buildString {
            append(basePrompt)
            append("\n").append(modeText)
            com.nabil.nexagnet.ai.brain.SpecialistRoles.instructionsFor(kind).takeIf { it.isNotBlank() }?.let { append("\n").append(it) }
            if (routines.isNotBlank()) append("\nSaved routines you can run with run_macro (name, times):\n").append(routines)
        }
        val persistJob = scope.launch {
            memoryRepository.addMessage(role = "USER", content = command, language = lang)
        }

        setAgentState(AgentRole.MASTER_CONTROLLER, AgentRuntimeState.ACTIVE, "Interpreting command")
        setAgentState(AgentRole.TASK_AGENT, AgentRuntimeState.ACTIVE, "Creating execution plan")
        if (isVoice) setAgentState(AgentRole.VOICE_AGENT, AgentRuntimeState.ACTIVE, "Processed voice transcript")

        val screenSnapshot = if (AccessibilityBridge.isConnected.value) {
            AccessibilityBridge.captureCurrentScreen()?.summarizeForAgent(60)
        } else null

        val screenshotB64 = if (includeScreenVision && prefs.allowCloudScreenAnalysis) {
            setAgentState(AgentRole.VISION_AGENT, AgentRuntimeState.ACTIVE, "Capturing screen frame")
            ScreenCaptureBridge.lastCapturedFrame.value?.jpegBase64
        } else null

        val initialRecord = TaskRecordEntity(
            id = taskId,
            title = command.take(60),
            command = command,
            state = TaskExecutionState.PLANNING.name,
            stepsSummary = "Planning...",
            routeMode = RouteMode.LOCAL_ENGINE.name
        )
        val persistTaskJob = scope.launch { memoryRepository.upsertTask(initialRecord) }
        updateActiveTask(
            ActiveTaskSnapshot(taskId, command, TaskExecutionState.PLANNING, RouteMode.LOCAL_ENGINE, emptyList(), 0)
        )

        val apiKey = apiKeyVault.readApiKey()
        val online = permissionManager.checkInternetAvailable()
        val skillCatalog = skillRegistry.buildPromptSchemaCatalog()

        val allSteps = mutableListOf<TaskStep>()
        val loopTurns = mutableListOf<ChatTurn>()
        var currentInput = command
        var round = 0
        var lastRoute = RouteMode.LOCAL_ENGINE
        var lastLanguage = lang
        var finalReply = ""
        var overallSuccess = true
        val allOutputs = mutableListOf<String>()
        var routeError: NexAgentError? = null
        var nextScreen: String? = null
        var consecutiveFailures = 0
        val doneSoFar = mutableListOf<String>()
        var verifications = 0

        while (true) {
            val outcome = router.routeCommand(
                command = currentInput,
                apiKey = apiKey,
                // Follow-up rounds only decide the next small step, so they use the fastest model.
                modelId = if (round == 0 && useStrongModel) prefs.selectedModelId
                else com.nabil.nexagnet.domain.GeminiModelOption.GEMINI_3_5_FLASH_LITE.modelId,
                isOnline = online,
                localOnlyMode = prefs.localOnlyMode,
                skillCatalog = skillCatalog,
                memorySummary = memorySummary,
                screenContext = if (round == 0) screenSnapshot else nextScreen,
                screenshotBase64 = if (round == 0) screenshotB64 else null,
                history = history + loopTurns,
                brainPrompt = brainPrompt,
                forceCloud = round > 0
            )
            if (round == 0) {
                persistJob.join()
                persistTaskJob.join()
            }
            lastRoute = outcome.routeMode
            routeError = outcome.error
            val plan = outcome.plan
            lastLanguage = plan.language
            if (plan.reply.isNotBlank()) finalReply = plan.reply
            if (plan.learned.isNotEmpty()) {
                setAgentState(AgentRole.MEMORY_AGENT, AgentRuntimeState.ACTIVE, "Learning from conversation")
                brain.learn(plan.learned)
            }

            if (plan.steps.isEmpty()) {
                if (outcome.error != null) overallSuccess = false
                break
            }

            val offset = allSteps.size
            plan.steps.forEachIndexed { idx, call ->
                val owner = skillRegistry.getSkill(call.skillId)?.agentOwner ?: AgentRole.APP_AGENT
                allSteps.add(
                    TaskStep(
                        index = offset + idx,
                        title = call.title,
                        skillId = call.skillId,
                        agentRole = owner,
                        argsSummary = call.args.entries.joinToString(", ") { "${it.key}=${it.value}" }
                    )
                )
            }

            val stepsOutcome = runSteps(
                taskId = taskId,
                command = command,
                routeMode = outcome.routeMode,
                calls = plan.steps,
                steps = allSteps,
                offset = offset,
                requireConfirmation = prefs.requireConfirmationForSensitive,
                allowCloudScreen = prefs.allowCloudScreenAnalysis
            )
            allOutputs.addAll(stepsOutcome.outputs)
            // A failed step is not the end: the agent looks at the screen again and tries another way.
            overallSuccess = stepsOutcome.success
            if (stepsOutcome.cancelled) return "Cancelled."
            if (stepsOutcome.permissionBlocked) {
                overallSuccess = false
                finalReply = if (lang == "bn") {
                    "অ্যাপের ভেতরে কাজ করতে NexAgent-এর Accessibility চালু করতে হবে। সেটিংস খুলে দিচ্ছি।"
                } else {
                    "I need the Accessibility permission to work inside apps. Opening the settings for you."
                }
                runCatching { appContext.startActivity(permissionManager.accessibilitySettingsIntent()) }
                break
            }
            consecutiveFailures = if (stepsOutcome.success) 0 else consecutiveFailures + 1
            if (stepsOutcome.success) doneSoFar.addAll(plan.steps.map { it.title })
            if (stepsOutcome.outputs.any { it.contains("Denied by user") }) break

            val isCloud = outcome.routeMode == RouteMode.CLOUD_GEMINI
            val wantsMore = plan.continueLoop || !stepsOutcome.success
            val canLoop = isCloud && wantsMore && consecutiveFailures < 3 && round < maxRounds - 1

            // Result verification (Task mode): before accepting "done", a quick check against the real screen.
            if (!canLoop && taskMode && isCloud && stepsOutcome.success && !plan.continueLoop &&
                round < maxRounds - 1 && verifications < 2 && !apiKey.isNullOrBlank() &&
                AccessibilityBridge.isConnected.value && plan.steps.any { it.skillId in UI_CHANGING_SKILLS }
            ) {
                val screenNow = AccessibilityBridge.captureCurrentScreen()?.summarizeForAgent(60)
                val verdict = router.askQuick(
                    apiKey = apiKey,
                    modelId = com.nabil.nexagnet.domain.GeminiModelOption.GEMINI_3_5_FLASH_LITE.modelId,
                    system = "You verify whether a phone automation task is finished. You get the task, what was done and the " +
                        "current screen. Reply with exactly DONE if the goal is clearly achieved; otherwise reply " +
                        "'CONTINUE: <one sentence on what is still missing>'. Be strict, but do not invent extra work.",
                    userText = "Task: $command\nDone so far: ${doneSoFar.takeLast(30).joinToString(" > ")}\n" +
                        "Draft reply: ${plan.reply}\nCurrent screen:\n${screenNow ?: "(not readable)"}"
                )
                if (verdict != null && verdict.trim().uppercase().startsWith("CONTINUE")) {
                    verifications++
                    nextScreen = screenNow
                    loopTurns.add(ChatTurn("user", currentInput))
                    loopTurns.add(ChatTurn("model", "Plan: ${plan.steps.joinToString("; ") { it.title }}"))
                    currentInput = "VERIFIER: the task is NOT finished yet. ${verdict.trim()}\n" +
                        "Original task: $command\nDone so far: ${doneSoFar.takeLast(40).joinToString(" > ")}\n" +
                        "Continue the task; when it is really finished set continue=false and give the final reply."
                    round++
                    continue
                }
            }
            if (!canLoop) break

            // Re-read the screen once it has settled so the next plan sees the real current state.
            nextScreen = AccessibilityBridge.captureCurrentScreen()?.summarizeForAgent(60)
                ?: "Screen not readable (is the Accessibility service enabled?)"
            loopTurns.add(ChatTurn("user", currentInput))
            loopTurns.add(ChatTurn("model", "Plan: ${plan.steps.joinToString("; ") { it.title }}"))
            currentInput = "OBSERVATION from the steps you just ran:\n${stepsOutcome.observation}\n" +
                "The new screen is in Active Screen Context.\n" +
                "Original task: $command\n" +
                (if (doneSoFar.isNotEmpty()) "Done so far: ${doneSoFar.takeLast(40).joinToString(" > ")}\n" else "") +
                "Do the next step toward the goal. If the task is fully done, set continue=false and give a short final reply."
            round++
            setAgentState(AgentRole.TASK_AGENT, AgentRuntimeState.ACTIVE, "Working on it (step ${round + 1})")
        }

        val finalState = if (overallSuccess) TaskExecutionState.COMPLETED else TaskExecutionState.FAILED
        val combinedSummary = buildString {
            if (finalReply.isNotBlank()) appendLine(finalReply)
            allOutputs.forEach { appendLine(it) }
        }.trim().ifBlank { "Done." }

        memoryRepository.upsertTask(
            TaskRecordEntity(
                id = taskId,
                title = command.take(60),
                command = command,
                state = finalState.name,
                stepsSummary = if (allSteps.isEmpty()) "Direct AI response"
                else allSteps.joinToString(" -> ") { "${it.title} [${it.state.label}]" },
                currentStepIndex = allSteps.size,
                totalSteps = allSteps.size,
                resultSummary = combinedSummary,
                errorMessage = if (overallSuccess) "" else (routeError?.detail ?: allOutputs.lastOrNull().orEmpty()),
                routeMode = lastRoute.name,
                updatedAt = System.currentTimeMillis()
            )
        )

        if (overallSuccess && allSteps.isNotEmpty()) {
            setAgentState(AgentRole.MEMORY_AGENT, AgentRuntimeState.ACTIVE, "Updating habit history")
            memoryRepository.saveMemory("COMMAND_HABIT", command.take(40), allSteps.joinToString(",") { it.skillId })
        }

        removeActiveTask(taskId)
        memoryRepository.addMessage(
            role = "ASSISTANT",
            content = combinedSummary,
            language = lastLanguage,
            routeMode = lastRoute.name,
            agentTrace = if (allSteps.isEmpty()) "Master Controller (${lastRoute.displayName})"
            else allSteps.joinToString(" • ") { it.agentRole.codename }
        )
        runCatching { memoryRepository.pruneConversation() }

        // What is spoken / shown on the bubble: the model's natural reply, else the first outcome line.
        val spoken = finalReply.ifBlank {
            allOutputs.firstOrNull()?.removePrefix("✓ ")?.take(200) ?: combinedSummary
        }
        AgentActivityBus.publishReply(spoken)
        if (prefs.voiceFeedbackEnabled && isVoice) {
            voiceController.speak(spoken, prefs.preferredLanguage)
        }
        resetAgentsToIdle()
        return spoken
    }

    private data class StepsOutcome(
        val success: Boolean,
        val cancelled: Boolean,
        val outputs: List<String>,
        val observation: String,
        val permissionBlocked: Boolean = false
    )

    /** Waits until the foreground screen stops changing (or a short timeout) so the next read is reliable. */
    private suspend fun settleUi(initialDelayMs: Long, packageBefore: String? = null) {
        if (!AccessibilityBridge.isConnected.value) {
            kotlinx.coroutines.delay(initialDelayMs)
            return
        }
        if (packageBefore != null) {
            // Launching an app: continue the moment it is on screen (usually well under a second).
            val deadline = System.currentTimeMillis() + 2_500L
            while (System.currentTimeMillis() < deadline) {
                val pkg = AccessibilityBridge.captureCurrentScreen()?.packageName
                if (pkg != null && pkg != packageBefore) break
                kotlinx.coroutines.delay(80L)
            }
        } else {
            kotlinx.coroutines.delay(initialDelayMs)
        }
        var last = AccessibilityBridge.captureCurrentScreen()?.fingerprint()
        repeat(14) {
            kotlinx.coroutines.delay(100L)
            val now = AccessibilityBridge.captureCurrentScreen()?.fingerprint()
            if (now != null && now == last) return
            last = now
        }
    }

    private suspend fun runSteps(
        taskId: String,
        command: String,
        routeMode: RouteMode,
        calls: List<PlannedSkillCall>,
        steps: MutableList<TaskStep>,
        offset: Int,
        requireConfirmation: Boolean,
        allowCloudScreen: Boolean
    ): StepsOutcome {
        var overallSuccess = true
        var permissionBlocked = false
        val stepOutputs = mutableListOf<String>()
        val observation = StringBuilder()

        val execContext = SkillExecutionContext(
            appContext = appContext,
            hardware = hardwareController,
            permissionManager = permissionManager,
            screenCaptureManager = screenCaptureManager,
            memoryRepository = memoryRepository,
            allowCloudScreenAnalysis = allowCloudScreen
        )

        for (i in calls.indices) {
            val gi = offset + i
            if (emergencyStopController.emergencyHalted.value) {
                markCancelled(taskId, command, routeMode, steps, gi)
                return StepsOutcome(false, true, stepOutputs, observation.toString())
            }

            while (pausedTaskIds.contains(taskId)) {
                kotlinx.coroutines.delay(250L)
                if (emergencyStopController.emergencyHalted.value) {
                    markCancelled(taskId, command, routeMode, steps, gi)
                    return StepsOutcome(false, true, stepOutputs, observation.toString())
                }
            }

            val call = calls[i]
            val skill = skillRegistry.getSkill(call.skillId)
            val agentRole = skill?.agentOwner ?: AgentRole.TASK_AGENT
            setAgentState(agentRole, AgentRuntimeState.ACTIVE, call.title)
            setAgentState(AgentRole.SECURITY_AGENT, AgentRuntimeState.ACTIVE, "Validating ${call.skillId}")

            val safetyLevel = skill?.safetyLevel ?: SafetyLevel.RESTRICTED
            var validation = SecurityPolicyValidator.validateToolExecution(
                skillId = call.skillId,
                skillSafety = safetyLevel,
                arguments = call.args,
                userConfirmed = !requireConfirmation
            )

            if (validation.requiresUserConfirmation) {
                steps[gi] = steps[gi].copy(state = TaskExecutionState.WAITING_FOR_CONFIRMATION)
                updateTaskProgress(taskId, command, routeMode, TaskExecutionState.WAITING_FOR_CONFIRMATION, steps, gi)

                val waiter = CompletableDeferred<Boolean>()
                confirmationWaiters[taskId] = waiter
                _pendingConfirmation.value = PendingConfirmation(
                    taskId = taskId,
                    stepIndex = gi,
                    skillId = call.skillId,
                    actionTitle = call.title,
                    explanation = "Security Agent paused '${call.title}' for explicit user authorization.",
                    riskNotice = "Sensitive actions (messages, calls, files, screen capture, account changes) never execute silently.",
                    argsPreview = call.args.mapValues { it.value?.toString().orEmpty() }
                )

                // Denied automatically if nobody answers within 60s (e.g. phone is in a pocket).
                val approved = withTimeoutOrNull(CONFIRMATION_TIMEOUT_MS) { waiter.await() } ?: false
                _pendingConfirmation.value = null
                confirmationWaiters.remove(taskId)

                memoryRepository.logSecurityEvent(
                    eventType = "CONFIRMATION",
                    agentName = AgentRole.SECURITY_AGENT.displayName,
                    skillId = call.skillId,
                    decision = if (approved) "CONFIRMED" else "DENIED",
                    detail = if (approved) "User authorized '${call.title}'." else "User denied or did not answer '${call.title}'."
                )

                if (!approved) {
                    steps[gi] = steps[gi].copy(state = TaskExecutionState.CANCELLED, outputMessage = "Denied by user.")
                    overallSuccess = false
                    stepOutputs.add("Step ${i + 1} (${call.title}): Denied by user.")
                    observation.appendLine("${call.skillId}: DENIED by the user - do not retry; tell the user it was not done.")
                    break
                }

                validation = SecurityPolicyValidator.validateToolExecution(
                    skillId = call.skillId,
                    skillSafety = safetyLevel,
                    arguments = call.args,
                    userConfirmed = true
                )
            }

            if (!validation.allowed) {
                memoryRepository.logSecurityEvent(
                    eventType = "TOOL_VALIDATION",
                    agentName = AgentRole.SECURITY_AGENT.displayName,
                    skillId = call.skillId,
                    decision = "BLOCKED",
                    detail = validation.reason
                )
                steps[gi] = steps[gi].copy(state = TaskExecutionState.FAILED, outputMessage = validation.reason)
                overallSuccess = false
                stepOutputs.add("Step ${i + 1} blocked: ${validation.reason}")
                observation.appendLine("${call.skillId}: BLOCKED - ${validation.reason}")
                break
            }

            memoryRepository.logSecurityEvent(
                eventType = "TOOL_VALIDATION",
                agentName = AgentRole.SECURITY_AGENT.displayName,
                skillId = call.skillId,
                decision = "ALLOWED",
                detail = "Executed '${call.skillId}' via ${agentRole.displayName}."
            )

            steps[gi] = steps[gi].copy(state = TaskExecutionState.RUNNING)
            updateTaskProgress(taskId, command, routeMode, TaskExecutionState.RUNNING, steps, gi)

            val packageBefore = if (call.skillId == "open_app" && AccessibilityBridge.isConnected.value) {
                AccessibilityBridge.captureCurrentScreen()?.packageName
            } else null
            when (val result = skillRegistry.executeSkill(call.skillId, call.args, execContext)) {
                is SkillResult.Success -> {
                    steps[gi] = steps[gi].copy(state = TaskExecutionState.COMPLETED, outputMessage = result.summary)
                    stepOutputs.add("✓ ${call.title}: ${result.summary}")
                    observation.appendLine("${call.skillId}: OK - ${result.summary}")
                    result.data.forEach { (k, v) -> observation.appendLine("  $k: ${v.take(1800)}") }
                    if (call.skillId in UI_CHANGING_SKILLS) {
                        settleUi(
                            when (call.skillId) {
                                "type_text" -> 60L
                                else -> 120L
                            },
                            packageBefore
                        )
                    }
                }
                is SkillResult.Failure -> {
                    val isPerm = result.error is NexAgentError.AccessibilityDisabled ||
                        result.error is NexAgentError.MicrophonePermissionDenied ||
                        result.error is NexAgentError.ScreenCaptureMissing
                    val failState = if (isPerm) TaskExecutionState.WAITING_FOR_PERMISSION else TaskExecutionState.FAILED
                    steps[gi] = steps[gi].copy(
                        state = failState,
                        outputMessage = "${result.message} (${result.error.solution})"
                    )
                    overallSuccess = false
                    if (result.error is NexAgentError.AccessibilityDisabled) permissionBlocked = true
                    stepOutputs.add("✗ ${call.title}: ${result.message}\nFix: ${result.error.solution}")
                    observation.appendLine("${call.skillId}: FAILED - ${result.message}")
                    break
                }
            }
        }
        return StepsOutcome(overallSuccess, false, stepOutputs, observation.toString(), permissionBlocked)
    }

    fun respondToPendingConfirmation(approved: Boolean) {
        val pending = _pendingConfirmation.value ?: return
        confirmationWaiters[pending.taskId]?.complete(approved)
    }

    fun togglePauseTask(taskId: String) {
        if (pausedTaskIds.contains(taskId)) {
            pausedTaskIds.remove(taskId)
        } else {
            pausedTaskIds.add(taskId)
        }
        _activeTasks.value = _activeTasks.value.map {
            if (it.taskId == taskId) it.copy(isPaused = pausedTaskIds.contains(taskId)) else it
        }
    }

    fun cancelTask(taskId: String) {
        confirmationWaiters[taskId]?.complete(false)
        pausedTaskIds.remove(taskId)
        runningJobs[taskId]?.cancel()
        runningJobs.remove(taskId)
        removeActiveTask(taskId)
        scope.launch {
            memoryRepository.updateTaskState(
                taskId = taskId,
                state = TaskExecutionState.CANCELLED.name,
                errorMessage = "Cancelled by user."
            )
        }
    }

    /** Stops whatever the agent is doing right now (loops included) without shutting the listener down. */
    fun stopCurrentTasks() = cancelAllRunningTasks(byEmergencyStop = false)

    private fun cancelAllRunningTasks(byEmergencyStop: Boolean) {
        confirmationWaiters.values.forEach { it.complete(false) }
        confirmationWaiters.clear()
        _pendingConfirmation.value = null
        pausedTaskIds.clear()
        val ids = runningJobs.keys.toList()
        ids.forEach { id ->
            runningJobs[id]?.cancel()
            runningJobs.remove(id)
        }
        _activeTasks.value = emptyList()
        if (byEmergencyStop) {
            ids.forEach { id ->
                scope.launch {
                    memoryRepository.updateTaskState(
                        taskId = id,
                        state = TaskExecutionState.CANCELLED.name,
                        errorMessage = "Halted by Emergency STOP."
                    )
                }
            }
        }
        resetAgentsToIdle()
    }

    private suspend fun markCancelled(
        taskId: String,
        command: String,
        routeMode: RouteMode,
        steps: List<TaskStep>,
        index: Int
    ) {
        memoryRepository.upsertTask(
            TaskRecordEntity(
                id = taskId,
                title = command.take(60),
                command = command,
                state = TaskExecutionState.CANCELLED.name,
                stepsSummary = steps.joinToString(" -> ") { it.title },
                currentStepIndex = index,
                totalSteps = steps.size,
                errorMessage = "Halted by Emergency STOP.",
                routeMode = routeMode.name
            )
        )
        removeActiveTask(taskId)
        resetAgentsToIdle()
    }

    private suspend fun updateTaskProgress(
        taskId: String,
        command: String,
        routeMode: RouteMode,
        state: TaskExecutionState,
        steps: List<TaskStep>,
        index: Int
    ) {
        updateActiveTask(
            ActiveTaskSnapshot(
                taskId = taskId,
                command = command,
                state = state,
                routeMode = routeMode,
                steps = steps,
                currentStepIndex = index,
                isPaused = pausedTaskIds.contains(taskId)
            )
        )
        memoryRepository.upsertTask(
            TaskRecordEntity(
                id = taskId,
                title = command.take(60),
                command = command,
                state = state.name,
                stepsSummary = steps.joinToString(" -> ") { "${it.title} [${it.state.label}]" },
                currentStepIndex = index,
                totalSteps = steps.size,
                routeMode = routeMode.name
            )
        )
    }

    private fun updateActiveTask(snapshot: ActiveTaskSnapshot) {
        val current = _activeTasks.value.toMutableList()
        val existingIdx = current.indexOfFirst { it.taskId == snapshot.taskId }
        if (existingIdx >= 0) {
            current[existingIdx] = snapshot
        } else {
            current.add(0, snapshot)
        }
        _activeTasks.value = current
    }

    private fun removeActiveTask(taskId: String) {
        runningJobs.remove(taskId)
        pausedTaskIds.remove(taskId)
        _activeTasks.value = _activeTasks.value.filterNot { it.taskId == taskId }
    }

    private fun resetAgentsToIdle() {
        _agentStatuses.value = _agentStatuses.value.map {
            it.copy(state = AgentRuntimeState.IDLE, currentAction = "Standby", lastUpdatedAt = System.currentTimeMillis())
        }
    }
}
