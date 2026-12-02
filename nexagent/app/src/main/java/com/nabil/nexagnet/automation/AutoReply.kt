package com.nabil.nexagnet.automation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.nabil.nexagnet.NexAgentApp
import com.nabil.nexagnet.R
import com.nabil.nexagnet.ai.brain.BrainEngine
import com.nabil.nexagnet.ai.cloud.ChatTurn
import com.nabil.nexagnet.ai.cloud.GeminiCloudClient
import com.nabil.nexagnet.data.MemoryRepository
import com.nabil.nexagnet.data.UserPreferencesRepository
import com.nabil.nexagnet.domain.AutoReplyMode
import com.nabil.nexagnet.domain.PreferredLanguage
import com.nabil.nexagnet.security.ApiKeyVault
import com.nabil.nexagnet.security.EmergencyStopController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** A chat notification that offers an inline reply (WhatsApp, Messenger, Telegram, SMS apps ...). */
data class ReplyTarget(
    val notificationKey: String,
    val packageName: String,
    val appName: String,
    val sender: String,
    val lastMessage: String,
    val action: Notification.Action,
    val remoteInputs: Array<RemoteInput>,
    val postTime: Long
)

object NotificationReplier {
    /** Latest reply-capable notification per conversation. */
    val targets = ConcurrentHashMap<String, ReplyTarget>()

    fun findTarget(query: String): ReplyTarget? {
        val q = query.trim().lowercase()
        val all = targets.values.sortedByDescending { it.postTime }
        if (q.isBlank()) return all.firstOrNull()
        return all.firstOrNull { it.sender.lowercase().contains(q) || it.appName.lowercase().contains(q) }
    }

    fun send(context: Context, target: ReplyTarget, text: String): Boolean {
        return runCatching {
            val fill = Intent()
            val results = Bundle()
            target.remoteInputs.forEach { results.putCharSequence(it.resultKey, text) }
            RemoteInput.addResultsToIntent(target.remoteInputs, fill, results)
            target.action.actionIntent.send(context, 0, fill)
            true
        }.getOrDefault(false)
    }
}

data class IncomingChat(
    val key: String,
    val postTime: Long,
    val sender: String,
    val text: String,
    val target: ReplyTarget
)

/**
 * Reads incoming chat notifications and answers them through the notification's own inline-reply action.
 * No root, no screen automation. Guard rails: direct chats only, OTP/credential messages are never answered,
 * per-contact cooldown and hourly cap (prevents bot-to-bot loops), echo detection, optional AI disclosure.
 */
class AutoReplyEngine(
    private val context: Context,
    private val prefsRepo: UserPreferencesRepository,
    private val vault: ApiKeyVault,
    private val gemini: GeminiCloudClient,
    private val memory: MemoryRepository,
    private val brain: BrainEngine,
    private val emergency: EmergencyStopController
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val seen = object : LinkedHashMap<String, Boolean>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?) = size > 200
    }
    private val sentTimes = ConcurrentHashMap<String, MutableList<Long>>()
    private val recentlySent = ConcurrentHashMap<String, Long>()
    private val pendingDrafts = ConcurrentHashMap<Int, Pair<ReplyTarget, String>>()

    private val chatPackages = setOf(
        "com.whatsapp", "com.whatsapp.w4b", "com.facebook.orca", "org.telegram.messenger",
        "com.google.android.apps.messaging", "com.android.mms", "com.samsung.android.messaging",
        "com.instagram.android", "org.thoughtcrime.securesms", "com.viber.voip", "com.imo.android.imoim"
    )

    /** Called by the NotificationListenerService for every posted notification. */
    fun onNotification(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        if (sbn.packageName == context.packageName) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        if (onMissedCall(sbn, n)) return
        val isChat = n.category == Notification.CATEGORY_MESSAGE || sbn.packageName in chatPackages
        if (!isChat) return

        val replyAction = n.actions?.firstOrNull { act ->
            act.remoteInputs?.any { it.allowFreeFormInput } == true
        } ?: return
        val inputs = replyAction.remoteInputs ?: return

        val parsed = extractLatestMessage(n) ?: return
        if (parsed.isSelf || parsed.isGroup) return
        if (parsed.text.isBlank()) return

        val appLabel = runCatching {
            context.packageManager.getApplicationLabel(
                context.packageManager.getApplicationInfo(sbn.packageName, 0)
            ).toString()
        }.getOrDefault(sbn.packageName)

        val target = ReplyTarget(
            notificationKey = sbn.key,
            packageName = sbn.packageName,
            appName = appLabel,
            sender = parsed.sender,
            lastMessage = parsed.text,
            action = replyAction,
            remoteInputs = inputs,
            postTime = sbn.postTime
        )
        NotificationReplier.targets["${sbn.packageName}:${parsed.sender.lowercase()}"] = target

        val dedupeKey = "${sbn.key}|${parsed.text.hashCode()}"
        synchronized(seen) {
            if (seen.containsKey(dedupeKey)) return
            seen[dedupeKey] = true
        }

        scope.launch { handle(IncomingChat(sbn.key, sbn.postTime, parsed.sender, parsed.text, target)) }
    }

    // ---------------------------------------------------------------- missed calls

    private val dialerPackages = setOf(
        "com.google.android.dialer", "com.android.dialer", "com.samsung.android.dialer",
        "com.android.server.telecom", "com.android.phone", "com.miui.voip", "com.oneplus.dialer"
    )
    private val missedCallReplied = ConcurrentHashMap<String, Long>()

    /** Returns true when the notification was a missed call (handled or deliberately skipped). */
    private fun onMissedCall(sbn: StatusBarNotification, n: Notification): Boolean {
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val joined = "$title $text".lowercase()
        val missedWords = listOf("missed", "মিসড", "মিস কল", "মিস্ড")
        val isMissed = n.category == "missed_call" ||
            (sbn.packageName in dialerPackages && missedWords.any { joined.contains(it) })
        if (!isMissed) return false

        val caller = listOf(title, text).firstOrNull { part ->
            part.isNotBlank() && missedWords.none { part.lowercase().contains(it) }
        }.orEmpty()
        val key = sbn.key
        synchronized(seen) {
            if (seen.containsKey("missed|$key|${sbn.postTime}")) return true
            seen["missed|$key|${sbn.postTime}"] = true
        }
        scope.launch { handleMissedCall(caller) }
        return true
    }

    private suspend fun handleMissedCall(caller: String) {
        val prefs = prefsRepo.settingsFlow.first()
        if (prefs.autoReplyMode != AutoReplyMode.AUTO || emergency.emergencyHalted.value || prefs.localOnlyMode) return
        if (caller.isBlank()) return

        // Only people saved in Contacts get a text; unknown numbers could be spam or scams.
        val contact = if (PhoneActions.looksLikeNumber(caller)) null else PhoneActions.findContact(context, caller)
        if (contact == null) {
            audit("SKIPPED", "Missed call from '$caller' not answered (not a saved contact or no Contacts permission).")
            return
        }
        val (name, number) = contact
        val now = System.currentTimeMillis()
        val last = missedCallReplied[number] ?: 0L
        if (now - last < 30 * 60_000L) return
        if (!PhoneActions.has(context, android.Manifest.permission.SEND_SMS)) {
            audit("SKIPPED", "Missed call from '$name': SMS permission is not granted.")
            return
        }

        val owner = prefs.ownerName.ifBlank { "the owner" }
        val bengali = prefs.preferredLanguage == PreferredLanguage.BENGALI
        var smsText = if (bengali) {
            "আমি এখন ফোন ধরতে পারিনি। একটু পরেই আপনাকে কল করছি।"
        } else {
            "Sorry I missed your call. I will call you back shortly."
        }
        val apiKey = vault.readApiKey()
        if (apiKey != null) {
            val system = "Write a one-sentence SMS (max 20 words) on behalf of $owner to $name, who just called and was missed. " +
                "Say sorry for missing the call and that $owner will call back soon. " +
                (if (bengali) "Write in Bengali script. " else "Write in the same language $owner usually uses. ") +
                "Output only the SMS text."
            gemini.generateReply(apiKey, prefs.selectedModelId, system, emptyList(), "Missed call from $name")
                .getOrNull()?.trim()?.trim('"')?.takeIf { it.isNotBlank() && it.length < 200 }
                ?.let { smsText = it }
        }
        if (prefs.autoReplyDisclose) smsText += "\n— ${prefs.assistantName} (AI assistant)"

        val (ok, _) = PhoneActions.sendSms(context, number, smsText)
        if (ok) {
            missedCallReplied[number] = now
            audit("AUTO_REPLY", "Texted '$name' after a missed call.")
            AgentActivityBus.publishReply("Texted $name after a missed call")
            announce(
                prefs,
                if (bengali) "$name কল করেছিল, মিস হয়েছে। আমি এসএমএস পাঠিয়ে দিয়েছি।"
                else "$name called and you missed it. I sent a text saying you will call back."
            )
        } else {
            audit("FAILED", "Could not text '$name' after a missed call.")
        }
    }

    /** Speaks a short notice if the voice assistant is running and idle. */
    private fun announce(prefs: com.nabil.nexagnet.data.NexAgentSettings, text: String) {
        if (!prefs.voiceFeedbackEnabled || !VoiceServiceState.isRunning.value) return
        if (AgentActivityBus.state.value != AgentActivityState.IDLE) return
        runCatching {
            (context.applicationContext as? NexAgentApp)?.container?.voiceAgentController?.speak(text, prefs.preferredLanguage)
        }
    }

    private data class ParsedMessage(val sender: String, val text: String, val isSelf: Boolean, val isGroup: Boolean)

    private fun extractLatestMessage(n: Notification): ParsedMessage? {
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        val extras = n.extras
        val isGroupExtra = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
        if (style != null && style.messages.isNotEmpty()) {
            val last = style.messages.last()
            val senderName = last.person?.name?.toString().orEmpty()
            val userName = style.user.name?.toString().orEmpty()
            val self = last.person == null ||
                (senderName.isNotEmpty() && senderName == userName) ||
                senderName.equals("You", ignoreCase = true) || senderName == "আপনি"
            val fallbackTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            return ParsedMessage(
                sender = senderName.ifBlank { fallbackTitle },
                text = last.text?.toString().orEmpty(),
                isSelf = self,
                isGroup = style.isGroupConversation || isGroupExtra
            )
        }
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank()) return null
        return ParsedMessage(title, text, isSelf = title.equals("You", true), isGroup = isGroupExtra)
    }

    private suspend fun handle(msg: IncomingChat) {
        val prefs = prefsRepo.settingsFlow.first()
        if (prefs.autoReplyMode == AutoReplyMode.OFF || emergency.emergencyHalted.value) return
        if (prefs.localOnlyMode) {
            audit("SKIPPED", "Local-Only mode is on, so '${msg.sender}' was not answered.")
            return
        }

        if (looksSensitive(msg.text)) {
            audit("SKIPPED", "Sensitive-looking message from '${msg.sender}' was not answered.")
            return
        }
        val echoKey = msg.text.trim()
        if (recentlySent.containsKey(echoKey)) return

        val threadKey = "${msg.target.packageName}:${msg.sender.lowercase()}"
        val now = System.currentTimeMillis()
        val times = sentTimes.getOrPut(threadKey) { mutableListOf() }
        synchronized(times) {
            times.removeAll { now - it > 3_600_000L }
            if (times.isNotEmpty() && now - times.last() < COOLDOWN_MS) return
            if (times.size >= MAX_REPLIES_PER_HOUR) return
        }

        val apiKey = vault.readApiKey() ?: run {
            audit("SKIPPED", "No Gemini key saved, so '${msg.sender}' was not answered.")
            return
        }
        val owner = prefs.ownerName.ifBlank { "the owner" }
        val thread = memory.readContactThread(threadKey)
        val history = thread.mapNotNull { line ->
            when {
                line.startsWith("them: ") -> ChatTurn("user", line.removePrefix("them: "))
                line.startsWith("me: ") -> ChatTurn("model", line.removePrefix("me: "))
                else -> null
            }
        }

        val system = buildString {
            appendLine("You are writing a chat reply on behalf of $owner to ${msg.sender} via ${msg.target.appName}.")
            appendLine("Write exactly what $owner would plausibly send: short (1-2 sentences), natural and friendly, in the same language and script as the incoming message (Bengali stays Bengali, romanized Bengali stays romanized).")
            appendLine("Never reveal private data (passwords, OTPs, bank/card details, home address, live location, schedules of others).")
            appendLine("Never agree to send money, share files, meet at a specific time, or make promises. If a decision or money is involved, say $owner will get back soon.")
            appendLine("If the message is an emergency, a legal/financial/medical matter, an apology/argument, or you cannot answer without the owner personally, output exactly [SKIP].")
            appendLine("Output only the reply text, no quotes, no explanations.")
            if (prefs.brainPersona.isNotBlank()) appendLine("Owner's style notes: ${prefs.brainPersona}")
            val facts = brain.buildMemorySummary(12)
            if (facts.isNotBlank()) {
                appendLine("Things you know about $owner (use only if relevant):")
                appendLine(facts)
            }
        }

        val result = gemini.generateReply(apiKey, prefs.selectedModelId, system, history, msg.text)
        val raw = result.getOrNull()?.trim().orEmpty()
        if (result.isFailure || raw.isBlank() || raw.contains("[SKIP]", ignoreCase = true)) {
            audit("SKIPPED", "No reply sent to '${msg.sender}' (${if (result.isFailure) "AI error" else "AI chose to skip"}).")
            return
        }
        val reply = raw.trim('"', ' ').take(400).let {
            if (prefs.autoReplyDisclose) "$it\n— ${prefs.assistantName} (AI assistant)" else it
        }

        when (prefs.autoReplyMode) {
            AutoReplyMode.AUTO -> sendNow(msg.target, msg.text, reply, threadKey, times)
            AutoReplyMode.ASK -> postDraftNotification(msg.target, msg.text, reply)
            AutoReplyMode.OFF -> Unit
        }
    }

    private suspend fun sendNow(
        target: ReplyTarget,
        incoming: String,
        reply: String,
        threadKey: String,
        times: MutableList<Long>
    ) {
        val ok = NotificationReplier.send(context, target, reply)
        if (ok) {
            synchronized(times) { times.add(System.currentTimeMillis()) }
            recentlySent[reply.trim()] = System.currentTimeMillis()
            recentlySent.entries.removeAll { System.currentTimeMillis() - it.value > 120_000L }
            memory.appendContactThread(threadKey, "them: $incoming")
            memory.appendContactThread(threadKey, "me: ${reply.substringBefore("\n— ")}")
            audit("AUTO_REPLY", "Replied to '${target.sender}' in ${target.appName}.")
            AgentActivityBus.publishReply("Replied to ${target.sender}: ${reply.substringBefore("\n— ").take(120)}")
            val prefs = prefsRepo.settingsFlow.first()
            val bn = prefs.preferredLanguage == PreferredLanguage.BENGALI || incoming.any { it in '\u0980'..'\u09FF' }
            announce(
                prefs,
                if (bn) "${target.sender} মেসেজ করেছে: ${incoming.take(80)}। আমি উত্তর দিয়েছি: ${reply.substringBefore("\n— ").take(120)}"
                else "${target.sender} messaged: ${incoming.take(80)}. I replied: ${reply.substringBefore("\n— ").take(120)}"
            )
        } else {
            audit("FAILED", "Could not send reply to '${target.sender}' (notification expired).")
        }
    }

    private fun postDraftNotification(target: ReplyTarget, incoming: String, reply: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(DRAFT_CHANNEL, "NexAgent Reply Drafts", NotificationManager.IMPORTANCE_HIGH)
        )
        val id = (System.nanoTime() and 0x7FFFFFF).toInt()
        pendingDrafts[id] = target to reply
        fun action(code: String, req: Int) = PendingIntent.getBroadcast(
            context, id + req,
            Intent(context, AutoReplyActionReceiver::class.java).setAction(code).putExtra(EXTRA_DRAFT_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(context, DRAFT_CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Reply to ${target.sender}?")
            .setContentText(reply.substringBefore("\n— "))
            .setStyle(NotificationCompat.BigTextStyle().bigText("They: $incoming\n\nDraft: $reply"))
            .setAutoCancel(true)
            .addAction(0, "SEND", action(ACTION_SEND_DRAFT, 1))
            .addAction(0, "DISCARD", action(ACTION_DISCARD_DRAFT, 2))
            .build()
        nm.notify(id, notif)
    }

    internal suspend fun sendDraft(id: Int) {
        val (target, reply) = pendingDrafts.remove(id) ?: return
        val threadKey = "${target.packageName}:${target.sender.lowercase()}"
        val times = sentTimes.getOrPut(threadKey) { mutableListOf() }
        sendNow(target, target.lastMessage, reply, threadKey, times)
    }

    internal fun discardDraft(id: Int) {
        pendingDrafts.remove(id)
    }

    private fun looksSensitive(text: String): Boolean {
        val lower = text.lowercase()
        val keywords = listOf(
            "otp", "verification code", "one-time", "password", "passcode", "cvv", "pin ",
            "ওটিপি", "কোড", "পাসওয়ার্ড", "পিন", "bkash", "nagad", "বিকাশ", "নগদ", "transaction", "debited", "credited"
        )
        if (keywords.any { lower.contains(it) }) return true
        return Regex("""\b\d{5,8}\b""").containsMatchIn(lower) && lower.contains("code")
    }

    private suspend fun audit(decision: String, detail: String) {
        memory.logSecurityEvent("AUTO_REPLY", "App Agent", "auto_reply", decision, detail)
    }

    companion object {
        private const val COOLDOWN_MS = 15_000L
        private const val MAX_REPLIES_PER_HOUR = 6
        private const val DRAFT_CHANNEL = "nexagent_reply_drafts"
        const val ACTION_SEND_DRAFT = "com.nabil.nexagnet.action.SEND_REPLY_DRAFT"
        const val ACTION_DISCARD_DRAFT = "com.nabil.nexagnet.action.DISCARD_REPLY_DRAFT"
        const val EXTRA_DRAFT_ID = "draft_id"
    }
}

class AutoReplyActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val id = intent?.getIntExtra(AutoReplyEngine.EXTRA_DRAFT_ID, -1) ?: return
        val engine = (context.applicationContext as? NexAgentApp)?.container?.autoReplyEngine ?: return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(id)
        when (intent.action) {
            AutoReplyEngine.ACTION_SEND_DRAFT -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try { engine.sendDraft(id) } finally { pending.finish() }
                }
            }
            AutoReplyEngine.ACTION_DISCARD_DRAFT -> engine.discardDraft(id)
        }
    }
}
