package com.nabil.nexagnet.automation

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nabil.nexagnet.MainActivity
import com.nabil.nexagnet.NexAgentApp
import com.nabil.nexagnet.R
import com.nabil.nexagnet.domain.AssistantMode
import com.nabil.nexagnet.domain.PreferredLanguage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

object VoiceServiceState {
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    fun setRunning(running: Boolean) {
        _isRunning.value = running
    }
}

/**
 * NexAgent background runtime (foreground service, microphone type).
 *
 * - Keeps the agent alive with the app UI closed and the screen off (foreground service + partial wake lock).
 * - Hosts the floating bubble (tap = talk, long-press = open app).
 * - Runs the hands-free loop: wake phrase -> command -> agent -> spoken reply -> optional follow-up turns.
 * - Asks for spoken yes/no confirmation of sensitive actions when the app UI is not on screen.
 * - Always shows a persistent notification with Talk and Stop actions (Android requirement and user control).
 */
class VoiceListeningService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Set when the user says "stop listening"; hands-free resumes after the wake word. */
    @Volatile private var handsFreePaused = false
    private val sessionMutex = Mutex()
    @Volatile private var sessionActive = false
    private var sessionJob: Job? = null
    private var wakeLoopJob: Job? = null
    private var confirmJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var bubble: FloatingBubbleController? = null
    private var started = false

    private val container get() = (application as NexAgentApp).container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopListeningAndSelf()
            return START_NOT_STICKY
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            VoiceServiceState.setRunning(false)
            stopSelf()
            return START_NOT_STICKY
        }

        ensureChannel()
        val notification = buildPersistentNotification("NexAgent is active")
        val fgsOk = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.isSuccess
        if (!fgsOk) {
            // Android 14+ refuses microphone services started from the background.
            VoiceServiceState.setRunning(false)
            stopSelf()
            return START_NOT_STICKY
        }
        VoiceServiceState.setRunning(true)

        if (!started) {
            started = true
            acquireWakeLock()
            startRuntime()
        }
        if (intent?.action == ACTION_TALK) {
            beginConversation(skipWakeWord = true)
        }
        return START_STICKY
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nexagent:agent").apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }
    }

    private fun startRuntime() {
        val c = container

        bubble = FloatingBubbleController(
            context = this,
            onTap = { serviceScope.launch { showBubbleMenu() } },
            onLongPress = {
                val open = Intent(this, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_STAY_OPEN, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                runCatching { startActivity(open) }
            }
        )

        // Bubble visibility follows the setting and the overlay permission.
        serviceScope.launch {
            c.preferencesRepository.settingsFlow.collect { prefs ->
                if (prefs.floatingBubbleEnabled && android.provider.Settings.canDrawOverlays(this@VoiceListeningService)) {
                    bubble?.show()
                } else {
                    bubble?.hide()
                }
            }
        }
        serviceScope.launch {
            AgentActivityBus.state.collect { st ->
                bubble?.setState(st)
                updateNotification(
                    when (st) {
                        AgentActivityState.IDLE -> "Standing by"
                        AgentActivityState.LISTENING -> "Listening..."
                        AgentActivityState.THINKING -> "Thinking..."
                        AgentActivityState.SPEAKING -> "Speaking..."
                    }
                )
            }
        }
        serviceScope.launch {
            AgentActivityBus.replies.collect { text -> bubble?.showText(text) }
        }
        confirmJob = serviceScope.launch {
            c.masterOrchestrator.pendingConfirmation.collect { pending ->
                if (pending != null && !AgentActivityBus.appInForeground.value) {
                    handleVoiceConfirmation(pending)
                }
            }
        }

        serviceScope.launch {
            val lang = container.preferencesRepository.settingsFlow.first().preferredLanguage
            container.voiceAgentController.prefetchPhrases(
                tr(lang, "Yes?", "জি, বলুন?"),
                tr(lang, "Okay.", "ঠিক আছে।"),
                "জি, বলুন?", "Yes?"
            )
        }
        wakeLoopJob = serviceScope.launch { runWakeLoop() }
    }

    // ---------------------------------------------------------------- wake word loop

    private suspend fun runWakeLoop() {
        val c = container
        var failures = 0
        while (currentCoroutineContext().isActive) {
            val prefs = c.preferencesRepository.settingsFlow.first()
            val handsFree = prefs.handsFree && !handsFreePaused
            if (c.emergencyStopController.emergencyHalted.value || (!handsFree && !prefs.wakeWordEnabled) ||
                sessionActive || AgentActivityBus.appInForeground.value
            ) {
                c.wakeWordEngine.updateLoopTelemetry(
                    listening = false,
                    status = if (prefs.wakeWordEnabled || handsFree) "Paused" else "Wake word disabled (bubble tap still works)"
                )
                delay(700L)
                continue
            }

            if (handsFree) {
                // Always listening: open a conversation straight away, no wake word.
                c.wakeWordEngine.updateLoopTelemetry(true, status = "Listening (hands-free)")
                beginConversation(skipWakeWord = true, spokenWithWake = null, quiet = true)
                while (sessionActive) delay(200L)
                delay(300L)
                continue
            }

            c.wakeWordEngine.updateLoopTelemetry(true, status = "Listening for '${prefs.wakeWordPhrase}'")
            c.voiceAgentController.biasingPhrases = listOf(prefs.wakeWordPhrase)
            val out = c.voiceAgentController.listenOnce(prefs.preferredLanguage, preferOffline = true, timeoutMs = 9_000L)
            if (out.fatal) {
                stopListeningAndSelf()
                return
            }
            // Check every hypothesis the recognizer produced, not just the first: far fewer missed wake words.
            val candidates = (listOf(out.text) + out.alternatives)
                .filterNotNull()
                .filter { it.isNotBlank() }
                .distinct()
            if (candidates.isEmpty()) {
                failures++
                delay(if (failures < 3) 100L else (failures * 400L).coerceAtMost(4_000L))
                continue
            }
            failures = 0

            val hit = candidates.firstOrNull {
                WakeWordMatcher.matchesWakePhrase(it, prefs.wakeWordPhrase, prefs.wakeWordSensitivity)
            }
            val transcript = hit ?: candidates.first()
            val matched = c.wakeWordEngine.reportPhraseVerification(
                transcript = transcript,
                targetPhrase = prefs.wakeWordPhrase,
                sensitivity = prefs.wakeWordSensitivity
            )
            if (matched) {
                handsFreePaused = false
                val trailing = transcript.replace(prefs.wakeWordPhrase, "", ignoreCase = true)
                    .trim(' ', ',', '.', '!', '?')
                beginConversation(skipWakeWord = false, spokenWithWake = trailing.takeIf { it.length > 2 })
                // wait for the session to finish before listening for the wake word again
                while (sessionActive) delay(200L)
            }
        }
    }

    // ---------------------------------------------------------------- conversation session

    /** Tap on the orb: talk / pause, Normal vs Task mode, record a routine, stop the current task. */
    private suspend fun showBubbleMenu() {
        val prefs = container.preferencesRepository.settingsFlow.first()
        val lang = prefs.preferredLanguage
        val items = buildList {
            if (sessionActive) {
                add(BubbleMenuItem(tr(lang, "Pause listening", "শোনা থামান")) {
                    handsFreePaused = true
                    cancelSession()
                })
            } else {
                add(BubbleMenuItem(tr(lang, "Talk to me", "কথা বলুন")) {
                    handsFreePaused = false
                    beginConversation(skipWakeWord = true)
                })
            }
            add(BubbleMenuItem(tr(lang, "Normal mode", "নরমাল মোড"), prefs.assistantMode == AssistantMode.NORMAL) {
                serviceScope.launch {
                    container.preferencesRepository.setAssistantMode(AssistantMode.NORMAL)
                    bubble?.showText(tr(lang, "Normal mode: quick answers", "নরমাল মোড: দ্রুত উত্তর"))
                }
            })
            add(BubbleMenuItem(tr(lang, "Task mode", "টাস্ক মোড"), prefs.assistantMode == AssistantMode.TASK) {
                serviceScope.launch {
                    container.preferencesRepository.setAssistantMode(AssistantMode.TASK)
                    bubble?.showText(tr(lang, "Task mode: big jobs, done properly", "টাস্ক মোড: বড় কাজ, ভালো করে"))
                }
            })
            if (MacroRecorder.isRecording) {
                add(BubbleMenuItem(tr(lang, "Stop recording", "রেকর্ড বন্ধ করুন")) {
                    val saved = MacroRecorder.stopAndSave(this@VoiceListeningService)
                    bubble?.showText(
                        if (saved != null) "Saved \"${saved.name}\" (${saved.steps.size} steps)" else "Nothing was recorded"
                    )
                })
            } else {
                add(BubbleMenuItem(tr(lang, "Record a routine", "রুটিন রেকর্ড করুন")) {
                    bubble?.showText(
                        if (MacroRecorder.start()) "Recording. Do the task, then tap me > Stop recording."
                        else "Turn on Accessibility first."
                    )
                })
            }
            add(BubbleMenuItem(tr(lang, "Stop current task", "বর্তমান কাজ থামান")) {
                container.masterOrchestrator.stopCurrentTasks()
                bubble?.showText(tr(lang, "Stopped", "থামালাম"))
            })
            add(BubbleMenuItem(tr(lang, "Open app", "অ্যাপ খুলুন")) {
                val open = Intent(this@VoiceListeningService, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_STAY_OPEN, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                runCatching { startActivity(open) }
            })
        }
        bubble?.showMenu(items)
    }

    private fun beginConversation(skipWakeWord: Boolean, spokenWithWake: String? = null, quiet: Boolean = false) {
        if (sessionActive) return
        sessionActive = true
        sessionJob = serviceScope.launch {
            sessionMutex.withLock {
                try {
                    runConversation(spokenWithWake, quiet)
                } finally {
                    sessionActive = false
                    AgentActivityBus.setState(AgentActivityState.IDLE)
                }
            }
        }
    }

    private fun cancelSession() {
        sessionJob?.cancel()
        container.voiceAgentController.cancelRecognition()
        container.voiceAgentController.stopSpeaking()
        sessionActive = false
        AgentActivityBus.setState(AgentActivityState.IDLE)
    }

    private suspend fun runConversation(initial: String?, quiet: Boolean) {
        val c = container
        val voice = c.voiceAgentController
        val prefs = c.preferencesRepository.settingsFlow.first()
        var text: String? = initial
        var turns = 0
        var silentRounds = 0
        val handsFree = prefs.handsFree && !handsFreePaused

        while (currentCoroutineContext().isActive && !c.emergencyStopController.emergencyHalted.value) {
            if (text.isNullOrBlank()) {
                if (turns == 0 && !quiet) {
                    AgentActivityBus.setState(AgentActivityState.SPEAKING)
                    voice.speakAndWait(tr(prefs.preferredLanguage, "Yes?", "জি, বলুন?"), prefs.preferredLanguage)
                }
                AgentActivityBus.setState(AgentActivityState.LISTENING)
                voice.biasingPhrases = listOf(prefs.wakeWordPhrase)
                val out = voice.listenOnce(prefs.preferredLanguage, preferOffline = false, timeoutMs = if (turns == 0) 11_000L else 10_000L)
                if (out.fatal) {
                    stopListeningAndSelf()
                    return
                }
                text = out.text
                if (handsFree && (text.isNullOrBlank() || text.trim().length < 3)) {
                    // Hands-free never hangs up on silence or stray noise; it just keeps listening.
                    text = null
                    if (out.error != null && out.error != "no speech") delay(1_500L)
                    continue
                }
                if (text.isNullOrBlank()) {
                    if (turns == 0 && out.error?.contains("network", true) == true) {
                        voice.speakAndWait(
                            tr(prefs.preferredLanguage, "I can't hear you because speech recognition has no network.", "স্পিচ রিকগনিশনের নেটওয়ার্ক নেই, তাই শুনতে পাচ্ছি না।"),
                            prefs.preferredLanguage
                        )
                    }
                    // In a running conversation allow one quiet round before hanging up.
                    if (turns > 0 && ++silentRounds < 2) continue
                    return
                }
                silentRounds = 0
            }

            if (isEndPhrase(text)) {
                AgentActivityBus.setState(AgentActivityState.SPEAKING)
                if (handsFree) {
                    handsFreePaused = true
                    voice.speakAndWait(
                        tr(prefs.preferredLanguage, "Okay, I stopped listening. Say \"${prefs.wakeWordPhrase}\" to wake me.",
                            "ঠিক আছে, শোনা বন্ধ করলাম। ডাকতে বলুন \"${prefs.wakeWordPhrase}\"।"),
                        prefs.preferredLanguage
                    )
                } else {
                    voice.speakAndWait(tr(prefs.preferredLanguage, "Okay.", "ঠিক আছে।"), prefs.preferredLanguage)
                }
                return
            }

            AgentActivityBus.setState(AgentActivityState.THINKING)
            val reply = awaitCommand(text)
            turns++

            if (reply.isNotBlank() && prefs.voiceFeedbackEnabled) {
                AgentActivityBus.setState(AgentActivityState.SPEAKING)
                voice.speakAndWait(reply, prefs.preferredLanguage)
            }
            if (!handsFree && (!prefs.followUpListening || turns >= MAX_FOLLOW_UP_TURNS)) return
            text = null
        }
    }

    private suspend fun awaitCommand(text: String): String {
        val done = CompletableDeferred<String>()
        container.masterOrchestrator.processCommand(
            rawCommand = text,
            isVoice = true,
            speakReply = false,
            onFinished = { done.complete(it) }
        )
        return done.await()
    }

    // ---------------------------------------------------------------- spoken confirmation

    private suspend fun handleVoiceConfirmation(pending: com.nabil.nexagnet.domain.PendingConfirmation) {
        val c = container
        val voice = c.voiceAgentController
        val prefs = c.preferencesRepository.settingsFlow.first()
        val lang = prefs.preferredLanguage
        val args = pending.argsPreview.entries.joinToString(", ") { "${it.key} ${it.value}" }.take(160)

        AgentActivityBus.setState(AgentActivityState.SPEAKING)
        voice.speakAndWait(
            tr(lang, "Please confirm: ${pending.actionTitle}. $args. Say yes or no.", "নিশ্চিত করুন: ${pending.actionTitle}। $args। হ্যাঁ বা না বলুন।"),
            lang
        )
        repeat(2) {
            if (c.masterOrchestrator.pendingConfirmation.value == null) return
            AgentActivityBus.setState(AgentActivityState.LISTENING)
            val out = voice.listenOnce(lang, preferOffline = false, timeoutMs = 8_000L)
            when (parseYesNo(out.text)) {
                true -> { c.masterOrchestrator.respondToPendingConfirmation(true); return }
                false -> { c.masterOrchestrator.respondToPendingConfirmation(false); return }
                null -> {
                    AgentActivityBus.setState(AgentActivityState.SPEAKING)
                    voice.speakAndWait(tr(lang, "Sorry, yes or no?", "দুঃখিত, হ্যাঁ না কি না?"), lang)
                }
            }
        }
        c.masterOrchestrator.respondToPendingConfirmation(false)
    }

    // ---------------------------------------------------------------- lifecycle

    private fun stopListeningAndSelf() {
        runCatching {
            container.voiceAgentController.cancelRecognition()
            container.voiceAgentController.stopSpeaking()
            container.voiceAgentController.wakeWordEngine.stop()
        }
        VoiceServiceState.setRunning(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        VoiceServiceState.setRunning(false)
        bubble?.hide()
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        serviceScope.cancel()
        AgentActivityBus.setState(AgentActivityState.IDLE)
        super.onDestroy()
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "NexAgent Background Agent",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Persistent indicator while NexAgent runs in the background and may use the microphone."
        }
        nm.createNotificationChannel(channel)
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.notify(NOTIFICATION_ID, buildPersistentNotification(text)) }
    }

    private fun buildPersistentNotification(contentText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            101,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_STAY_OPEN, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, VoiceListeningService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val talkIntent = PendingIntent.getService(
            this,
            103,
            Intent(this, VoiceListeningService::class.java).setAction(ACTION_TALK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("NexAgent is active")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "TALK", talkIntent)
            .addAction(0, "STOP", stopIntent)
            .build()
    }

    private fun tr(lang: PreferredLanguage, en: String, bn: String): String {
        val useBn = lang == PreferredLanguage.BENGALI ||
            (lang == PreferredLanguage.AUTO && java.util.Locale.getDefault().language == "bn")
        return if (useBn) bn else en
    }

    companion object {
        const val CHANNEL_ID = "nexagent_voice_listening"
        private const val NOTIFICATION_ID = 4101
        private const val MAX_FOLLOW_UP_TURNS = 40
        const val ACTION_STOP = "com.nabil.nexagnet.action.STOP_VOICE_SERVICE"
        const val ACTION_TALK = "com.nabil.nexagnet.action.TALK_NOW"

        fun start(context: Context, talkNow: Boolean = false) {
            val intent = Intent(context, VoiceListeningService::class.java)
            if (talkNow) intent.action = ACTION_TALK
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, VoiceListeningService::class.java))
        }

        private val yesWords = setOf(
            "yes", "yeah", "yep", "yup", "ok", "okay", "sure", "confirm", "confirmed", "proceed", "go",
            "haan", "han", "ha", "hya", "ji", "hoyi", "হ্যাঁ", "হাঁ", "হ্যা", "জি", "ঠিক", "অবশ্যই", "করো", "কর", "পাঠাও", "দাও", "হ্যাঁ।"
        )
        private val noWords = setOf(
            "no", "nope", "nah", "cancel", "stop", "don't", "dont", "never", "na", "nah",
            "না", "নাহ", "থাক", "বাদ", "বন্ধ", "নো", "থামো"
        )
        private val endWords = setOf(
            "stop", "thanks", "thank", "bye", "goodbye", "bas", "enough", "cancel",
            "ধন্যবাদ", "থাক", "বাস", "থামো", "বাই", "হয়েছে"
        )

        internal fun parseYesNo(text: String?): Boolean? {
            if (text.isNullOrBlank()) return null
            val tokens = text.lowercase().split(Regex("[\\s,.!?]+")).filter { it.isNotEmpty() }
            if (tokens.any { it in noWords }) return false
            if (tokens.any { it in yesWords }) return true
            return null
        }

        internal fun isEndPhrase(text: String): Boolean {
            val tokens = text.lowercase().split(Regex("[\\s,.!?]+")).filter { it.isNotEmpty() }
            return tokens.size <= 4 && tokens.any { it in endWords }
        }
    }
}

/**
 * Handles BOOT_COMPLETED and MY_PACKAGE_REPLACED cleanly.
 * On Android 14+, starting a microphone foreground service directly from BOOT_COMPLETED is restricted;
 * therefore this receiver posts a user-tappable recovery notification when Always Listening was enabled.
 */
class BootRecoveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            MaintenanceWorker.schedule(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                "nexagent_recovery",
                "NexAgent Service Recovery",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            nm.createNotificationChannel(channel)
            val openPending = PendingIntent.getActivity(
                context,
                301,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val notif = NotificationCompat.Builder(context, "nexagent_recovery")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("NexAgent Ready")
                .setContentText("Tap to resume NexAgent voice listening if enabled (Android 14+ foreground rule).")
                .setAutoCancel(true)
                .setContentIntent(openPending)
                .build()
            nm.notify(4109, notif)
        }
    }
}

class MaintenanceWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? NexAgentApp ?: return Result.success()
        app.container.memoryRepository.purgeExpiredMemories()
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "nexagent_memory_maintenance"

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<MaintenanceWorker>(12, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }
    }
}
