package com.nabil.nexagnet.agents

import com.nabil.nexagnet.automation.AccessibilityBridge
import com.nabil.nexagnet.automation.AgentActivityBus
import com.nabil.nexagnet.automation.Macro
import com.nabil.nexagnet.automation.MacroStore
import com.nabil.nexagnet.automation.UiWait
import com.nabil.nexagnet.domain.AgentRole
import com.nabil.nexagnet.domain.NexAgentError
import com.nabil.nexagnet.domain.SafetyLevel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray

private fun fail(msg: String): SkillResult = SkillResult.Failure(NexAgentError.AutomationFailed(msg), msg)

private fun toInt(v: Any?): Int? = (v as? Number)?.toInt() ?: (v as? String)?.trim()?.toDoubleOrNull()?.toInt()

/**
 * Routines: recorded by watching the user, or written by the AI itself after it solved something new.
 * This is how the agent gains skills: any sequence of existing actions can be saved under a name and
 * replayed later, once or in a loop.
 */
internal fun SkillRegistry.registerMacroSkills() {

    register(
        AgentSkill(
            id = "run_macro",
            name = "Run Saved Routine",
            description = "Replays a saved routine by name. times = repetitions; times=0 repeats until the user stops it.",
            agentOwner = AgentRole.PHONE_AGENT,
            inputSchema = listOf(
                SkillParamSpec("name", SkillParamType.STRING, true, "Routine name"),
                SkillParamSpec("times", SkillParamType.INT, false, "How many times (default 1, 0 = loop until stopped)")
            ),
            outputSchema = "{runs: number}",
            requiredPermissions = listOf("ACCESSIBILITY"),
            safetyLevel = SafetyLevel.SAFE,
            timeoutMs = 6 * 60 * 60 * 1000L
        ) { args, ctx ->
            val name = (args["name"] as? String).orEmpty()
            val macro = MacroStore.find(ctx.appContext, name)
                ?: return@AgentSkill fail(
                    "No saved routine called '$name'. Saved routines: " +
                        MacroStore.list(ctx.appContext).joinToString { it.name }.ifBlank { "none" }
                )
            if (!AccessibilityBridge.isConnected.value) {
                return@AgentSkill SkillResult.Failure(NexAgentError.AccessibilityDisabled, NexAgentError.AccessibilityDisabled.detail)
            }
            val times = toInt(args["times"]) ?: 1

            AccessibilityBridge.performGlobalHome()
            UiWait.settle(400L)
            var run = 0
            while (true) {
                run++
                for ((index, step) in macro.steps.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    var result = executeSkill(step.skill, step.args, ctx)
                    if (result is SkillResult.Failure) {
                        UiWait.settle(500L)
                        result = executeSkill(step.skill, step.args, ctx) // one retry
                    }
                    if (result is SkillResult.Failure) {
                        return@AgentSkill SkillResult.Failure(
                            result.error,
                            "Routine '${macro.name}' stopped at step ${index + 1} (${step.skill}): ${result.message}"
                        )
                    }
                    UiWait.settle(if (step.skill == "open_app") 900L else 250L)
                }
                AgentActivityBus.publishReply("Routine '${macro.name}': round $run" + if (times > 0) " of $times" else "")
                if (times != 0 && run >= times) break
                AccessibilityBridge.performGlobalHome() // every round starts from a clean screen
                UiWait.settle(300L)
            }
            SkillResult.Success("Ran '${macro.name}' $run time(s).")
        }
    )

    register(
        AgentSkill(
            id = "create_macro",
            name = "Save Routine",
            description = "Saves a sequence of existing skills as a named routine so it can be replayed or looped later. " +
                "steps is a JSON array like [{\"skill\":\"open_app\",\"args\":{\"app_name\":\"YouTube\"}},{\"skill\":\"click_by_text\",\"args\":{\"label\":\"Search\"}}]. " +
                "Use this after solving a task that the user may repeat, or when the user asks you to learn something.",
            agentOwner = AgentRole.PHONE_AGENT,
            inputSchema = listOf(
                SkillParamSpec("name", SkillParamType.STRING, true, "Short routine name"),
                SkillParamSpec("description", SkillParamType.STRING, false, "What it does"),
                SkillParamSpec("steps", SkillParamType.STRING, true, "JSON array of {skill, args}")
            ),
            outputSchema = "{saved: boolean}",
            requiredPermissions = emptyList(),
            safetyLevel = SafetyLevel.SAFE
        ) { args, ctx ->
            val name = (args["name"] as? String).orEmpty().trim()
            if (name.isEmpty()) return@AgentSkill fail("A routine needs a name.")
            val parsed = runCatching { MacroStore.stepsFromJson(JSONArray(args["steps"] as? String ?: "[]")) }
                .getOrElse { return@AgentSkill fail("steps must be a JSON array of {skill, args}.") }
            if (parsed.isEmpty()) return@AgentSkill fail("steps is empty.")
            val unknown = parsed.firstOrNull { getSkill(it.skill) == null || it.skill in setOf("run_macro", "create_macro") }
            if (unknown != null) return@AgentSkill fail("Step uses an unavailable skill '${unknown.skill}'.")
            val saved = MacroStore.save(
                ctx.appContext,
                Macro(
                    name = name,
                    description = (args["description"] as? String).orEmpty().ifBlank { MacroStore.describe(parsed) },
                    createdAt = System.currentTimeMillis(),
                    steps = parsed
                )
            )
            SkillResult.Success("Saved routine '${saved.name}' with ${saved.steps.size} steps.")
        }
    )

    register(
        AgentSkill(
            id = "list_macros",
            name = "List Routines",
            description = "Lists the saved routines.",
            agentOwner = AgentRole.PHONE_AGENT,
            inputSchema = emptyList(),
            outputSchema = "{routines: string}",
            requiredPermissions = emptyList(),
            safetyLevel = SafetyLevel.SAFE
        ) { _, ctx ->
            val all = MacroStore.list(ctx.appContext)
            SkillResult.Success(
                if (all.isEmpty()) "No saved routines yet."
                else all.joinToString("; ") { "${it.name} (${it.steps.size} steps)" }
            )
        }
    )

    register(
        AgentSkill(
            id = "delete_macro",
            name = "Delete Routine",
            description = "Deletes a saved routine by name.",
            agentOwner = AgentRole.PHONE_AGENT,
            inputSchema = listOf(SkillParamSpec("name", SkillParamType.STRING, true, "Routine name")),
            outputSchema = "{deleted: boolean}",
            requiredPermissions = emptyList(),
            safetyLevel = SafetyLevel.SAFE
        ) { args, ctx ->
            val target = MacroStore.find(ctx.appContext, (args["name"] as? String).orEmpty())
                ?: return@AgentSkill fail("No such routine.")
            MacroStore.delete(ctx.appContext, target.name)
            SkillResult.Success("Deleted routine '${target.name}'.")
        }
    )
}
