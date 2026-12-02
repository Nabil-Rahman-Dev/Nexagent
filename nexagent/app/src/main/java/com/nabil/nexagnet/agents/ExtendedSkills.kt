package com.nabil.nexagnet.agents

import android.Manifest
import com.nabil.nexagnet.automation.AccessibilityBridge
import com.nabil.nexagnet.automation.NotificationReplier
import com.nabil.nexagnet.automation.PhoneActions
import com.nabil.nexagnet.domain.AgentRole
import com.nabil.nexagnet.domain.NexAgentError
import com.nabil.nexagnet.domain.SafetyLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

private fun asResult(pair: Pair<Boolean, String>): SkillResult =
    if (pair.first) SkillResult.Success(pair.second)
    else SkillResult.Failure(NexAgentError.AutomationFailed(pair.second), pair.second)

private fun num(v: Any?): Int? = (v as? Number)?.toInt() ?: (v as? String)?.toDoubleOrNull()?.toInt()

/**
 * Phone-wide capability set beyond the core skills: calls, SMS, contacts, alarms, timers, calendar, media keys,
 * system navigation, settings pages, maps/YouTube, web lookup, device status, memory recall, notification replies.
 */
internal fun SkillRegistry.registerExtendedSkills() {

    /** Resolve "Rahim" / "Ammu" / "+8801..." to (name, number); null when it cannot be resolved. */
    suspend fun resolveRecipient(ctx: SkillExecutionContext, raw: String): Pair<String, String>? {
        val query = raw.trim()
        if (PhoneActions.looksLikeNumber(query)) return query to query
        // Nicknames the user taught the brain ("ammu" -> "Fatema Begum")
        val nickname = ctx.memoryRepository.memories.first()
            .firstOrNull { it.category == "CONTACT_NICKNAME" && it.memoryKey.equals(query, true) }?.memoryValue
        val lookup = nickname ?: query
        if (PhoneActions.looksLikeNumber(lookup)) return query to lookup
        return withContext(Dispatchers.IO) { PhoneActions.findContact(ctx.appContext, lookup) }
    }

    register(
        AgentSkill(
            id = "make_call",
            name = "Make Phone Call",
            description = "Calls a contact name or phone number.",
            agentOwner = AgentRole.PHONE_AGENT,
            inputSchema = listOf(SkillParamSpec("contact", SkillParamType.STRING, true, "Contact name, nickname or number")),
            outputSchema = "{calling: boolean}",
            requiredPermissions = listOf("CALL_PHONE", "READ_CONTACTS"),
            safetyLevel = SafetyLevel.SENSITIVE
        ) { args, ctx ->
            if (!PhoneActions.has(ctx.appContext, Manifest.permission.READ_CONTACTS) ||
                !PhoneActions.has(ctx.appContext, Manifest.permission.CALL_PHONE)
            ) {
                PhoneActions.requestRuntimePermissions(ctx.appContext, Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE)
            }
            val who = args["contact"] as String
            val resolved = resolveRecipient(ctx, who)
                ?: return@AgentSkill SkillResult.Failure(
                    NexAgentError.AutomationFailed("Contact not found"),
                    "I could not find '$who' in your contacts (Contacts permission may be missing)."
                )
            val (ok, msg) = PhoneActions.call(ctx.appContext, resolved.second)
            if (ok) SkillResult.Success("${resolved.first}: $msg") else  asResult(ok to msg)
        }
    )

    register(
        AgentSkill(
            id = "send_sms",
            name = "Send SMS",
            description = "Sends a text message to a contact name or number.",
            agentOwner = AgentRole.APP_AGENT,
            inputSchema = listOf(
                SkillParamSpec("recipient", SkillParamType.STRING, true, "Contact name, nickname or number"),
                SkillParamSpec("message", SkillParamType.STRING, true, "Message text")
            ),
            outputSchema = "{sent: boolean}",
            requiredPermissions = listOf("SEND_SMS", "READ_CONTACTS"),
            safetyLevel = SafetyLevel.SENSITIVE
        ) { args, ctx ->
            if (!PhoneActions.has(ctx.appContext, Manifest.permission.READ_CONTACTS)) {
                PhoneActions.requestRuntimePermissions(ctx.appContext, Manifest.permission.READ_CONTACTS, Manifest.permission.SEND_SMS)
            }
            val who = args["recipient"] as String
            val resolved = resolveRecipient(ctx, who)
                ?: return@AgentSkill SkillResult.Failure(
                    NexAgentError.AutomationFailed("Contact not found"),
                    "I could not find '$who' in your contacts."
                )
            val (sent, msg) = PhoneActions.sendSms(ctx.appContext, resolved.second, args["message"] as String)
            if (sent) SkillResult.Success("${resolved.first}: $msg") else  asResult(sent to msg)
        }
    )

    register(
        AgentSkill(
            id = "lookup_contact",
            name = "Look Up Contact",
            description = "Finds a contact's name and number.",
            agentOwner = AgentRole.APP_AGENT,
            inputSchema = listOf(SkillParamSpec("name", SkillParamType.STRING, true, "Name to search")),
            outputSchema = "{name: string, number: string}",
            requiredPermissions = listOf("READ_CONTACTS"),
            safetyLevel = SafetyLevel.SAFE
        ) { args, ctx ->
            if (!PhoneActions.has(ctx.appContext, Manifest.permission.READ_CONTACTS)) {
                PhoneActions.requestRuntimePermissions(ctx.appContext, Manifest.permission.READ_CONTACTS)
                return@AgentSkill SkillResult.Failure(NexAgentError.AutomationFailed("Contacts permission"), "Contacts permission was requested; ask again after allowing it.")
            }
            val found = resolveRecipient(ctx, args["name"] as String)
            if (found == null) SkillResult.Failure(NexAgentError.AutomationFailed("Not found"), "No contact matched.")
            else SkillResult.Success("${found.first}: ${found.second}", mapOf("name" to found.first, "number" to found.second))
        }
    )

    register(
        AgentSkill(
            id = "reply_notification",
            name = "Reply to Chat Notification",
            description = "Sends an inline reply to the latest WhatsApp/Messenger/Telegram/SMS notification from a person.",
            agentOwner = AgentRole.APP_AGENT,
            inputSchema = listOf(
                SkillParamSpec("contact", SkillParamType.STRING, false, "Sender name (omit for the latest chat)"),
                SkillParamSpec("message", SkillParamType.STRING, true, "Reply text")
            ),
            outputSchema = "{sent: boolean}",
            requiredPermissions = listOf("NOTIFICATION_LISTENER"),
            safetyLevel = SafetyLevel.SENSITIVE
        ) { args, ctx ->
            val target = NotificationReplier.findTarget(args["contact"] as? String ?: "")
                ?: return@AgentSkill SkillResult.Failure(
                    NexAgentError.AutomationFailed("No chat notification"),
                    "There is no recent chat notification to reply to (Notification Access must be enabled)."
                )
            if (NotificationReplier.send(ctx.appContext, target, args["message"] as String)) {
                SkillResult.Success("Replied to ${target.sender} in ${target.appName}.")
            } else {
                SkillResult.Failure(NexAgentError.AutomationFailed("Reply failed"), "The notification expired before I could reply.")
            }
        }
    )

    register(
        AgentSkill(
            id = "set_alarm",
            name = "Set Alarm",
            description = "Sets an alarm at a 24-hour time.",
            agentOwner = AgentRole.PHONE_AGENT,
            inputSchema = listOf(
                SkillParamSpec("hour", SkillParamType.INT, true, "0-23"),
                SkillParamSpec("minute", SkillParamType.INT, true, "0-59"),
                SkillParamSpec("label", SkillParamType.STRING, false, "Alarm label")
            ),
            outputSchema = "{alarm_set: boolean}",
            requiredPermissions = emptyList(),
            safetyLevel = SafetyLevel.SAFE
        ) { args, ctx ->
             asResult(PhoneActions.setAlarm(ctx.appContext, num(args["hour"]) ?: 7, num(args["minute"]) ?: 0, (args["label"] as? String).orEmpty()))
        }
    )

    register(
        AgentSkill(
            id = "set_timer",
            name = "Set Timer",
            description = "Starts a countdown timer.",
            agentOwner = AgentRole.PHONE_AGENT,
            inputSchema = listOf(
                SkillParamSpec("seconds", SkillParamType.INT, true, "Duration in seconds"),
                SkillParamSpec("label", SkillParamType.STRING, false, "Timer label")
            ),
            outputSchema = "{timer_set: boolean}",
            requiredPermissions = emptyList(),
            safetyLevel = SafetyLevel.SAFE
        ) { args, ctx ->
             asResult(PhoneActions.setTimer(ctx.appContext, num(args["seconds"]) ?: 60, (args["label"] as? String).orEmpty()))
        }
    )

    register(
        AgentSkill(
            id = "add_calendar_event",
            name = "Add Calendar Event",
            description = "Opens the calendar with a prefilled event (user taps Save).",
            agentOwner = AgentRole.APP_AGENT,
            inputSchema = listOf(
                SkillParamSpec("title", SkillParamType.STRING, true, "Event title"),
                SkillParamSpec("start", SkillParamType.STRING, true, "Local start time as yyyy-MM-ddTHH:mm"),
                SkillParamSpec("duration_minutes", SkillParamType.INT, false, "Default 60")
            ),
            outputSchema = "{opened: boolean}",
            requiredPermissions = emptyList(),
            safetyLevel = SafetyLevel.SAFE
        ) { args, ctx ->
             asResult(PhoneActions.addCalendarEvent(ctx.appContext, args["title"] as String, args["start"] as String, num(args["duration_minutes"]) ?: 60))
        }
    )

    register(
        AgentSkill(
            id = "media_control",
            name = "Media Playback Control",
            description = "Play, pause, toggle, next, previous or stop whatever media is playing.",
            agentOwner = AgentRole.PHONE_AGENT,
            inputSchema = listOf(SkillParamSpec("action", SkillParamType.STRING, true, "play | pause | toggle | next | previous | stop")),
            outputSchema = "{sent: boolean}",
            requiredPermissions = emptyList(),
            safetyLevel = SafetyLevel.SAFE
        ) { args, ctx ->  asResult(PhoneActions.mediaControl(ctx.appContext, args["action"] as String)) }
    )

    register(
        AgentSkill(
            id = "set_ringer_mode",
            name = "Set Ringer Mode",
            description = "Sets the phone to normal, vibrate or silent.",
            agentOwner = AgentRole.PHONE_AGENT,
            inputSchema = listOf(SkillParamSpec("mode", SkillParamType.STRING, true, "normal | vibrate | silent")),
            outputSchema = "{mode_set: boolean}",
            requiredPermissions = emptyList(),
            safetyLevel = SafetyLevel.SAFE
        ) { args, ctx ->  asResult(PhoneActions.setRingerMode(ctx.appContext, args["mode"] as String)) }
    )

    register(
        AgentSkill(
            id = "system_action",
            name = "System Navigation Action",
            description = "Global actions: home, back, recents, notifications, quick_settings, lock_screen, power_menu, screenshot.",
            agentOwner = AgentRole.PHONE_AGENT,
            inputSchema = listOf(SkillParamSpec("action", SkillParamType.STRING, true, "home | back | recents | notifications | quick_settings | lock_screen | power_menu | screenshot")),
            outputSchema = "{performed: boolean}",
            requiredPermissions = listOf("ACCESSIBILITY"),
            safetyLevel = SafetyLevel.SAFE
        ) { args, _ ->
            if (!AccessibilityBridge.isConnected.value) {
                return@AgentSkill SkillResult.Failure(NexAgentError.AccessibilityDisabled, NexAgentError.AccessibilityDisabled.detail)
            }
            val action = (args["action"] as String).lowercase()
            val done = when (action) {
                "home" -> AccessibilityBridge.performGlobalHome()
                "back" -> AccessibilityBridge.performGlobalBack()
                "recents" -> AccessibilityBridge.performGlobalRecents()
                "notifications" -> AccessibilityBridge.performGlobalNotifications()
                "quick_settings" -> AccessibilityBridge.performGlobalQuickSettings()
                "lock_screen" -> AccessibilityBridge.performGlobalLockScreen()
                "power_menu" -> AccessibilityBridge.performGlobalPowerDialog()
                "screenshot" -> AccessibilityBridge.performSystemScreenshot()
                else -> return@AgentSkill SkillResult.Failure(NexAgentError.AutomationFailed("Unknown action"), "Unknown system action '$action'.")
            }
            if (done) SkillResult.Success("Performed $action.") else SkillResult.Failure(NexAgentError.AutomationFailed("$action failed"), "Android refused '$action'.")
        }
    )

    register(
        AgentSkill(
            id = "open_settings_page",
            name = "Open Settings Page",
            description = "Opens a settings page: wifi, bluetooth, display, sound, battery, apps, location, storage, airplane, nfc, hotspot, accessibility, date, language, security, internet_panel.",
            agentOwner = AgentRole.PHONE_AGENT,
            inputSchema = listOf(SkillParamSpec("page", SkillParamType.STRING, true, "Settings page name")),
            outputSchema = "{opened: boolean}",
            requiredPermissions = emptyList(),
            safetyLevel = SafetyLevel.SAFE
        ) { args, ctx ->  asResult(PhoneActions.openSettingsPage(ctx.appContext, args["page"] as String)) }
    )

    register(
        AgentSkill(
            id = "play_on_youtube",
            name = "Play on YouTube",
            description = "Searches YouTube for a video, song or channel.",
            agentOwner = AgentRole.APP_AGENT,
            inputSchema = listOf(SkillParamSpec("query", SkillParamType.STRING, true, "What to play")),
            outputSchema = "{opened: boolean}",
            requiredPermissions = emptyList(),
            safetyLevel = SafetyLevel.SAFE
        ) { args, ctx ->  asResult(PhoneActions.playOnYoutube(ctx.appContext, args["query"] as String)) }
    )

    register(
        AgentSkill(
            id = "navigate_to",
            name = "Navigate / Show on Map",
            description = "Starts Google Maps navigation or shows a place on the map.",
            agentOwner = AgentRole.APP_AGENT,
            inputSchema = listOf(SkillParamSpec("destination", SkillParamType.STRING, true, "Place or address")),
            outputSchema = "{opened: boolean}",
            requiredPermissions = emptyList(),
            safetyLevel = SafetyLevel.SAFE
        ) { args, ctx ->  asResult(PhoneActions.navigateTo(ctx.appContext, args["destination"] as String)) }
    )

    register(
        AgentSkill(
            id = "web_lookup",
            name = "Web Lookup (results as text)",
            description = "Searches the web and returns the top result titles and snippets so you can answer with them. Use this for current facts.",
            agentOwner = AgentRole.WEB_AGENT,
            inputSchema = listOf(SkillParamSpec("query", SkillParamType.STRING, true, "Search query")),
            outputSchema = "{results: string}",
            requiredPermissions = listOf("INTERNET"),
            safetyLevel = SafetyLevel.SAFE,
            timeoutMs = 15_000L
        ) { args, _ ->
            val (found, text) = withContext(Dispatchers.IO) { PhoneActions.webLookup(args["query"] as String) }
            if (found) SkillResult.Success("Found web results.", mapOf("results" to text))
            else SkillResult.Failure(NexAgentError.AutomationFailed(text), text)
        }
    )

    register(
        AgentSkill(
            id = "device_status",
            name = "Device Status",
            description = "Returns battery, charging, network, volume and the current time.",
            agentOwner = AgentRole.PHONE_AGENT,
            inputSchema = emptyList(),
            outputSchema = "{status: string}",
            requiredPermissions = emptyList(),
            safetyLevel = SafetyLevel.SAFE
        ) { _, ctx ->
            val status = PhoneActions.deviceStatus(ctx.appContext)
            SkillResult.Success(status, mapOf("status" to status))
        }
    )

    register(
        AgentSkill(
            id = "recall_memory",
            name = "Recall From Memory",
            description = "Searches long-term memory for facts the user taught before.",
            agentOwner = AgentRole.MEMORY_AGENT,
            inputSchema = listOf(SkillParamSpec("query", SkillParamType.STRING, true, "Keyword")),
            outputSchema = "{matches: string}",
            requiredPermissions = emptyList(),
            safetyLevel = SafetyLevel.SAFE
        ) { args, ctx ->
            val q = (args["query"] as String).lowercase()
            val hits = ctx.memoryRepository.memories.first()
                .filter { it.category != "CONTACT_THREAD" && (it.memoryKey.lowercase().contains(q) || it.memoryValue.lowercase().contains(q)) }
                .take(8)
            if (hits.isEmpty()) SkillResult.Success("Nothing in memory about '$q'.")
            else {
                val text = hits.joinToString("\n") { "${it.memoryKey}: ${it.memoryValue}" }
                SkillResult.Success("Found ${hits.size} memories.", mapOf("matches" to text))
            }
        }
    )

    register(
        AgentSkill(
            id = "wait",
            name = "Wait",
            description = "Pauses for a few seconds (e.g. let an app finish loading) before the next step.",
            agentOwner = AgentRole.TASK_AGENT,
            inputSchema = listOf(SkillParamSpec("seconds", SkillParamType.INT, true, "1-10")),
            outputSchema = "{waited: boolean}",
            requiredPermissions = emptyList(),
            safetyLevel = SafetyLevel.SAFE,
            timeoutMs = 12_000L
        ) { args, _ ->
            val s = (num(args["seconds"]) ?: 2).coerceIn(1, 10)
            delay(s * 1000L)
            SkillResult.Success("Waited $s seconds.")
        }
    )
}
