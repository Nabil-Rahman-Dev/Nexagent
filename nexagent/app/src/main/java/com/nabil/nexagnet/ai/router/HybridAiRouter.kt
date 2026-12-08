package com.nabil.nexagnet.ai.router

import com.nabil.nexagnet.ai.cloud.ChatTurn
import com.nabil.nexagnet.ai.cloud.CloudPlanResponse
import com.nabil.nexagnet.ai.cloud.GeminiCloudClient
import com.nabil.nexagnet.ai.cloud.GeminiException
import com.nabil.nexagnet.ai.local.CommandComplexity
import com.nabil.nexagnet.ai.local.LocalIntentEngine
import com.nabil.nexagnet.domain.NexAgentError
import com.nabil.nexagnet.domain.RouteMode

data class HybridRoutingOutcome(
    val routeMode: RouteMode,
    val plan: CloudPlanResponse,
    val error: NexAgentError? = null
)

/**
 * Hybrid AI Router:
 * - Simple commands -> LocalIntentEngine (fast, offline, zero quota)
 * - Complex reasoning/planning -> Gemini Cloud BYOK (when key + internet + consent are available)
 * - Missing key or offline -> LocalFallback cleanly with clear diagnostics
 */
class HybridAiRouter(
    private val localEngine: LocalIntentEngine,
    private val cloudClient: GeminiCloudClient
) {

    suspend fun routeCommand(
        command: String,
        apiKey: String?,
        modelId: String,
        isOnline: Boolean,
        localOnlyMode: Boolean,
        skillCatalog: String,
        memorySummary: String,
        screenContext: String?,
        screenshotBase64: String?,
        history: List<ChatTurn> = emptyList(),
        brainPrompt: String = "",
        /** True for follow-up rounds of the agent loop: always use the cloud brain, never the local parser. */
        forceCloud: Boolean = false
    ): HybridRoutingOutcome {
        val complexity = localEngine.classifyComplexity(command)
        val hasImage = !screenshotBase64.isNullOrBlank()

        if (!forceCloud && complexity == CommandComplexity.SIMPLE_LOCAL && !hasImage) {
            val localPlan = localEngine.parseLocalPlan(command)
            return HybridRoutingOutcome(
                routeMode = RouteMode.LOCAL_ENGINE,
                plan = localPlan
            )
        }

        // NOTE: `isOnline` is only a hint (Android's own probe can be wrong). We always TRY the cloud when a
        // key exists and let the real HTTPS call decide; only a genuine IOException falls back to local.
        if (localOnlyMode || apiKey.isNullOrBlank()) {
            val fallbackPlan = localEngine.parseLocalPlan(command)
            val fallbackReason = when {
                localOnlyMode -> "Local-Only mode is enabled in Local AI Settings."
                else -> "No BYOK Gemini API key configured. Using offline Local Fallback."
            }
            return HybridRoutingOutcome(
                routeMode = RouteMode.LOCAL_FALLBACK,
                plan = fallbackPlan.copy(
                    reply = if (fallbackPlan.steps.isNotEmpty()) {
                        "$fallbackReason ${fallbackPlan.reply}"
                    } else {
                        "$fallbackReason Could not parse complex command offline."
                    }
                ),
                error = null
            )
        }

        val cloudResult = cloudClient.generateExecutionPlan(
            apiKey = apiKey,
            modelId = modelId,
            userCommand = command,
            skillCatalog = skillCatalog,
            memorySummary = memorySummary,
            screenContext = screenContext,
            screenshotBase64 = screenshotBase64,
            history = history,
            brainPrompt = brainPrompt
        )

        return cloudResult.fold(
            onSuccess = { plan ->
                HybridRoutingOutcome(
                    routeMode = RouteMode.CLOUD_GEMINI,
                    plan = plan
                )
            },
            onFailure = { throwable ->
                val nexErr = (throwable as? GeminiException)?.nexError
                    ?: NexAgentError.AutomationFailed(throwable.localizedMessage ?: "Cloud error")
                val fallbackPlan = if (forceCloud) CloudPlanResponse("", "en", emptyList()) else localEngine.parseLocalPlan(command)
                HybridRoutingOutcome(
                    routeMode = RouteMode.LOCAL_FALLBACK,
                    plan = fallbackPlan.copy(
                        reply = if (nexErr is NexAgentError.AutomationFailed) nexErr.detail
                        else "${nexErr.title}: ${nexErr.solution}"
                    ),
                    error = nexErr
                )
            }
        )
    }

    /** One short cloud question (used for result verification). Null when it fails. */
    suspend fun askQuick(apiKey: String, modelId: String, system: String, userText: String): String? =
        cloudClient.generateReply(apiKey, modelId, system, emptyList(), userText).getOrNull()
}
