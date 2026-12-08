package com.nabil.nexagnet.automation

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One replayable action: a skill id plus its arguments. */
data class MacroStep(val skill: String, val args: Map<String, Any?>)

/** A saved routine: recorded by watching the user, or written by the AI after solving a task. */
data class Macro(
    val name: String,
    val description: String,
    val createdAt: Long,
    val steps: List<MacroStep>
)

/**
 * Saves macros as JSON in the app's private storage. Everything is small, so a plain file is enough and
 * survives restarts. Thread-safe; [macros] drives the UI.
 */
object MacroStore {
    private val lock = Any()
    private val _macros = MutableStateFlow<List<Macro>>(emptyList())
    val macros: StateFlow<List<Macro>> = _macros.asStateFlow()
    @Volatile private var loaded = false

    private fun file(context: Context) = File(context.applicationContext.filesDir, "macros.json")

    fun init(context: Context) {
        synchronized(lock) {
            if (loaded) return
            _macros.value = readAll(context)
            loaded = true
        }
    }

    fun list(context: Context): List<Macro> {
        init(context)
        return _macros.value
    }

    fun find(context: Context, name: String): Macro? {
        val q = name.trim()
        val all = list(context)
        return all.firstOrNull { it.name.equals(q, ignoreCase = true) }
            ?: all.firstOrNull { it.name.contains(q, ignoreCase = true) || q.contains(it.name, ignoreCase = true) }
    }

    /** Saves (or replaces by name) and returns the stored macro. */
    fun save(context: Context, macro: Macro): Macro {
        init(context)
        synchronized(lock) {
            val updated = _macros.value.filterNot { it.name.equals(macro.name, ignoreCase = true) } + macro
            _macros.value = updated
            writeAll(context, updated)
        }
        return macro
    }

    fun delete(context: Context, name: String): Boolean {
        init(context)
        synchronized(lock) {
            val updated = _macros.value.filterNot { it.name.equals(name, ignoreCase = true) }
            val removed = updated.size != _macros.value.size
            if (removed) {
                _macros.value = updated
                writeAll(context, updated)
            }
            return removed
        }
    }

    fun rename(context: Context, old: String, new: String): Boolean {
        val target = find(context, old) ?: return false
        val clean = new.trim()
        if (clean.isEmpty()) return false
        synchronized(lock) {
            val updated = _macros.value.map { if (it.name == target.name) it.copy(name = clean) else it }
            _macros.value = updated
            writeAll(context, updated)
        }
        return true
    }

    fun nextDefaultName(context: Context): String {
        val taken = list(context).map { it.name.lowercase() }.toSet()
        var i = 1
        while ("routine $i" in taken) i++
        return "Routine $i"
    }

    /** Compact list for the AI so it knows which saved routines it can run. */
    fun summaryForPrompt(context: Context): String {
        val all = list(context)
        if (all.isEmpty()) return ""
        return all.joinToString("\n") { "- \"${it.name}\" (${it.steps.size} steps): ${it.description.take(120)}" }
    }

    fun describe(steps: List<MacroStep>): String {
        if (steps.isEmpty()) return "Empty"
        return steps.take(6).joinToString(" > ") {
            when (it.skill) {
                "open_app" -> "open ${it.args["app_name"]}"
                "click_by_text" -> "tap ${it.args["label"]}"
                "type_text" -> "type"
                "scroll_screen" -> "scroll ${it.args["direction"]}"
                else -> it.skill
            }
        } + if (steps.size > 6) " ..." else ""
    }

    // ------------------------------------------------------------------ JSON

    fun stepsToJson(steps: List<MacroStep>): JSONArray = JSONArray().also { arr ->
        steps.forEach { s ->
            val args = JSONObject()
            s.args.forEach { (k, v) -> args.put(k, v) }
            arr.put(JSONObject().put("skill", s.skill).put("args", args))
        }
    }

    fun stepsFromJson(arr: JSONArray): List<MacroStep> = buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val skill = o.optString("skill").ifBlank { o.optString("skill_id") }
            if (skill.isBlank()) continue
            val argsObj = o.optJSONObject("args") ?: JSONObject()
            val args = mutableMapOf<String, Any?>()
            argsObj.keys().forEach { k -> args[k] = argsObj.opt(k) }
            add(MacroStep(skill, args))
        }
    }

    private fun readAll(context: Context): List<Macro> = runCatching {
        val f = file(context)
        if (!f.exists()) return@runCatching emptyList()
        val arr = JSONArray(f.readText())
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                add(
                    Macro(
                        name = o.optString("name"),
                        description = o.optString("description"),
                        createdAt = o.optLong("createdAt"),
                        steps = stepsFromJson(o.optJSONArray("steps") ?: JSONArray())
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun writeAll(context: Context, list: List<Macro>) {
        val arr = JSONArray()
        list.forEach { m ->
            arr.put(
                JSONObject()
                    .put("name", m.name)
                    .put("description", m.description)
                    .put("createdAt", m.createdAt)
                    .put("steps", stepsToJson(m.steps))
            )
        }
        runCatching { file(context).writeText(arr.toString()) }
    }
}
