package com.example.ai.local

import android.content.Context
import android.content.pm.PackageManager
import com.example.ai.cloud.CloudPlanResponse
import com.example.ai.cloud.PlannedSkillCall

enum class CommandComplexity {
    SIMPLE_LOCAL,
    COMPLEX_CLOUD
}

data class LocalAiCapabilityStatus(
    val localIntentEngineReady: Boolean = true,
    val aiCorePackageInstalled: Boolean = false,
    val geminiNanoNote: String = "AICore / Gemini Nano is only available on supported Pixel/flagship devices; Local Intent Engine handles bilingual offline commands on all Android 8+ devices."
)

/**
 * Bilingual Local AI Engine (English + Bengali / বাংলা + Romanized Bangla).
 * Handles simple device/app automation completely offline with zero API quota usage.
 */
class LocalIntentEngine {

    fun probeLocalAiStatus(context: Context): LocalAiCapabilityStatus {
        val aiCoreInstalled = runCatching {
            context.packageManager.getPackageInfo("com.google.android.aicore", PackageManager.GET_META_DATA)
            true
        }.getOrDefault(false)

        return LocalAiCapabilityStatus(
            localIntentEngineReady = true,
            aiCorePackageInstalled = aiCoreInstalled,
            geminiNanoNote = if (aiCoreInstalled) {
                "Google AICore system service detected on this device; bilingual Local Intent Engine is active."
            } else {
                "Google AICore (Gemini Nano) is not installed on this device. NexAgent's deterministic Local Intent Engine handles offline bilingual commands reliably."
            }
        )
    }

    fun detectLanguage(input: String): String {
        val hasBengaliScript = input.any { it in '\u0980'..'\u09FF' }
        return if (hasBengaliScript) "bn" else "en"
    }

    fun classifyComplexity(command: String): CommandComplexity {
        val clean = command.trim()
        val parsed = parseLocalPlan(clean)
        val lower = clean.lowercase()
        val hasAnalyticalIntent = listOf(
            "summarize", "explain", "write an essay", "compare", "translate", "plan a",
            "analyze", "why ", "how does", "ব্যাখ্যা", "সারাংশ", "অনুবাদ", "তুলনা", "রচনা"
        ).any { lower.contains(it) }

        val wordCount = clean.split(Regex("\\s+")).size
        // Long, conversational sentences belong to the cloud brain; the local parser only handles crisp commands.
        return if (parsed.steps.isNotEmpty() && !hasAnalyticalIntent && wordCount <= 9) {
            CommandComplexity.SIMPLE_LOCAL
        } else {
            CommandComplexity.COMPLEX_CLOUD
        }
    }

    fun parseLocalPlan(rawCommand: String): CloudPlanResponse {
        val lang = detectLanguage(rawCommand)
        // Split compound sequential commands cleanly on " and then ", " and ", " এবং ", " তারপর "
        val clauses = rawCommand.split(
            Regex("""\s+(?:and then|then|and|এবং|তারপর)\s+""", RegexOption.IGNORE_CASE)
        ).map { it.trim() }.filter { it.isNotEmpty() }

        val steps = mutableListOf<PlannedSkillCall>()
        for (clause in clauses) {
            parseSingleClause(clause)?.let { steps.addAll(it) }
        }

        val reply = if (steps.isNotEmpty()) {
            if (lang == "bn") {
                "লোকাল ইঞ্জিন ${steps.size}টি ধাপের পরিকল্পনা তৈরি করেছে।"
            } else {
                "Local Engine prepared a ${steps.size}-step execution plan."
            }
        } else {
            if (lang == "bn") {
                "কমান্ডটি জটিল বা অজানা। ক্লাউড জেমিনি বা নির্দিষ্ট ডিভাইস কমান্ড ব্যবহার করুন।"
            } else {
                "This request needs Cloud Gemini reasoning or a clearer device command."
            }
        }

        return CloudPlanResponse(
            reply = reply,
            language = lang,
            steps = steps
        )
    }

    private fun parseSingleClause(clause: String): List<PlannedSkillCall>? {
        val lower = clause.lowercase()

        // 1. Flashlight / Torch
        if (lower.contains("flashlight") || lower.contains("torch") ||
            lower.contains("ফ্ল্যাশলাইট") || lower.contains("টর্চ")
        ) {
            val turnOff = lower.contains("off") || lower.contains("disable") || lower.contains("বন্ধ")
            val turnOn = Regex("""\bon\b""").containsMatchIn(lower) || lower.contains("enable") || lower.contains("চালু") || lower.contains("জ্বালাও")
            val enabledArg: Boolean? = when {
                turnOff -> false
                turnOn -> true
                else -> null
            }
            val args = if (enabledArg != null) mapOf("enabled" to enabledArg) else emptyMap()
            return listOf(PlannedSkillCall("Control Flashlight", "toggle_flashlight", args))
        }

        // 2. Volume control
        if (lower.contains("volume") || lower.contains("sound") || lower.contains("ভলিউম") || lower.contains("সাউন্ড")) {
            val pctMatch = Regex("""\b(\d{1,3})\s*%?""").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
            return when {
                lower.contains("mute") || lower.contains("মিউট") ->
                    listOf(PlannedSkillCall("Mute Volume", "adjust_volume", mapOf("action" to "mute")))
                lower.contains("unmute") ->
                    listOf(PlannedSkillCall("Unmute Volume", "adjust_volume", mapOf("action" to "unmute")))
                pctMatch != null && (lower.contains("set") || lower.contains("to")) ->
                    listOf(PlannedSkillCall("Set Volume to $pctMatch%", "adjust_volume", mapOf("action" to "set", "level_percent" to pctMatch)))
                lower.contains("down") || lower.contains("decrease") || lower.contains("lower") || lower.contains("কমা") ->
                    listOf(PlannedSkillCall("Decrease Volume", "adjust_volume", mapOf("action" to "down")))
                else ->
                    listOf(PlannedSkillCall("Increase Volume", "adjust_volume", mapOf("action" to "up")))
            }
        }

        // 3. Brightness
        if (lower.contains("brightness") || lower.contains("উজ্জ্বলতা") || lower.contains("ব্রাইটনেস")) {
            val pct = Regex("""\b(\d{1,3})\b""").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: if (lower.contains("max") || lower.contains("full")) 100
                else if (lower.contains("low") || lower.contains("dim") || lower.contains("কমা")) 25
                else 80
            return listOf(PlannedSkillCall("Set Brightness to $pct%", "set_brightness", mapOf("percent" to pct)))
        }

        // 4. Screenshot
        if (lower.contains("screenshot") || lower.contains("স্ক্রিনশট")) {
            return listOf(PlannedSkillCall("Capture Screenshot", "take_screenshot", emptyMap()))
        }

        // 5. Notifications
        if (lower.contains("notification") || lower.contains("নোটিফিকেশন")) {
            return listOf(PlannedSkillCall("Read Recent Notifications", "read_notifications", emptyMap()))
        }

        // 6. Wi-Fi & Bluetooth settings
        if (lower.contains("wifi") || lower.contains("wi-fi") || lower.contains("ওয়াইফাই")) {
            return listOf(PlannedSkillCall("Open Wi-Fi Settings", "open_wifi_settings", emptyMap()))
        }
        if (lower.contains("bluetooth") || lower.contains("ব্লুটুথ")) {
            return listOf(PlannedSkillCall("Open Bluetooth Settings", "open_bluetooth_settings", emptyMap()))
        }

        // 7. Gallery / Photo search
        if (lower.contains("gallery") || lower.contains("photo") || lower.contains("ছবি") || lower.contains("গ্যালারি")) {
            return listOf(PlannedSkillCall("Search Gallery Photo", "pick_gallery_photo", emptyMap()))
        }

        // 8. PDF / Downloaded files
        if (lower.contains("pdf") || lower.contains("download") || lower.contains("পিডিএফ") || lower.contains("ডাউনলোড")) {
            val mime = if (lower.contains("pdf") || lower.contains("পিডিএফ")) "application/pdf" else "*/*"
            return listOf(PlannedSkillCall("Find Downloaded File", "find_downloaded_file", mapOf("mime_type" to mime)))
        }

        // 9. Message drafting (requires confirmation!)
        if (lower.contains("prepare a message") || lower.contains("draft a message") ||
            lower.contains("মেসেজ তৈরি") || lower.contains("মেসেজ লিখ")
        ) {
            val recipient = Regex("""(?:for|to)\s+([a-zA-Z0-9\s]+)$""", RegexOption.IGNORE_CASE)
                .find(clause)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            return listOf(
                PlannedSkillCall(
                    title = "Prepare Message Draft",
                    skillId = "prepare_message_draft",
                    args = mapOf(
                        "recipient" to recipient,
                        "message" to "Hi ${recipient.ifBlank { "there" }}, "
                    )
                )
            )
        }

        // 10. Search in browser or Chrome
        val searchMatch = Regex("""(?:search\s+(?:for\s+)?|সার্চ\s+করো\s+)(.+)$""", RegexOption.IGNORE_CASE).find(clause)
        if (searchMatch != null) {
            val query = searchMatch.groupValues[1].trim()
            if (query.isNotEmpty()) {
                return listOf(PlannedSkillCall("Search Web for '$query'", "web_search", mapOf("query" to query)))
            }
        }

        // 11. Screen inspection
        if (lower.contains("inspect screen") || lower.contains("what is on my screen") || lower.contains("স্ক্রিনে কি আছে")) {
            return listOf(PlannedSkillCall("Inspect Screen UI Tree", "inspect_screen_tree", emptyMap()))
        }

        // 12. Navigation & Scroll
        if (lower == "home" || lower.contains("go home") || lower.contains("হোম স্ক্রিন")) {
            return listOf(PlannedSkillCall("Go Home", "navigate_home", emptyMap()))
        }
        if (lower == "back" || lower.contains("go back") || lower.contains("পিছনে যাও")) {
            return listOf(PlannedSkillCall("Navigate Back", "navigate_back", emptyMap()))
        }
        if (lower.contains("scroll down") || lower.contains("নিচে স্ক্রল")) {
            return listOf(PlannedSkillCall("Scroll Down", "scroll_screen", mapOf("direction" to "down")))
        }
        if (lower.contains("scroll up") || lower.contains("উপরে স্ক্রল")) {
            return listOf(PlannedSkillCall("Scroll Up", "scroll_screen", mapOf("direction" to "up")))
        }

        // 13. Open installed app (EN: "open <app>", BN: "<app> খোলো" / "<app> ওপেন করো")
        val openEn = Regex("""^(?:hey\s+\w+\s+)?(?:open|launch|start)\s+(.+)$""", RegexOption.IGNORE_CASE).find(clause)
        if (openEn != null) {
            val app = openEn.groupValues[1].trim()
            return listOf(PlannedSkillCall("Open $app", "open_app", mapOf("app_name" to app)))
        }
        val openBn = Regex("""^(.+?)\s+(?:খোলো|চালু করো|ওপেন করো)$""").find(clause)
        if (openBn != null) {
            val app = openBn.groupValues[1].trim()
            return listOf(PlannedSkillCall("Open $app", "open_app", mapOf("app_name" to app)))
        }

        return null
    }
}
