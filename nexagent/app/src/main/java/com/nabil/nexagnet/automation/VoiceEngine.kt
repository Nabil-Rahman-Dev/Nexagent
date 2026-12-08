package com.nabil.nexagnet.automation

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.AudioAttributes
import android.os.Build
import android.os.Bundle
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.core.content.ContextCompat
import com.nabil.nexagnet.ai.cloud.CloudListenResult
import com.nabil.nexagnet.ai.cloud.CloudVoicePlayer
import com.nabil.nexagnet.ai.cloud.GeminiSpeechListener
import com.nabil.nexagnet.ai.cloud.GeminiTtsClient
import com.nabil.nexagnet.domain.ListeningMode
import com.nabil.nexagnet.domain.PreferredLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.sqrt

data class WakeWordTelemetry(
    val isListening: Boolean = false,
    val voiceActivityDetected: Boolean = false,
    val currentAudioLevel: Float = 0f,
    val lastDetectedPhrase: String? = null,
    val lastDetectionAt: Long? = null,
    val falseActivationsBlocked: Int = 0,
    val statusMessage: String = "Standby"
)

/**
 * Local Custom Wake Word & VAD Engine:
 * - Uses AudioRecord 16kHz PCM RMS energy Voice Activity Detection (local only).
 * - When speech energy exceeds sensitivity threshold, invokes on-device/system SpeechRecognizer
 *   with phonetic & fuzzy token matching against the user's configured English or Bengali phrase.
 * - Enforces false-activation cooldown & minimum phrase similarity.
 */
class CustomWakeWordEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var vadJob: Job? = null

    private val _telemetry = MutableStateFlow(WakeWordTelemetry())
    val telemetry: StateFlow<WakeWordTelemetry> = _telemetry.asStateFlow()

    private val _wakeWordTriggered = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val wakeWordTriggered: SharedFlow<String> = _wakeWordTriggered.asSharedFlow()

    private var lastTriggerMillis = 0L

    fun validatePhrase(phrase: String): Pair<Boolean, String> =
        WakeWordMatcher.validatePhrase(phrase)

    fun matchesWakePhrase(
        transcript: String,
        targetPhrase: String,
        sensitivity: Float
    ): Boolean = WakeWordMatcher.matchesWakePhrase(transcript, targetPhrase, sensitivity)

    @SuppressLint("MissingPermission")
    fun startEnergyVadMonitor(
        targetPhraseProvider: () -> String,
        sensitivityProvider: () -> Float,
        onSpeechBurstDetected: () -> Unit
    ) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            _telemetry.value = _telemetry.value.copy(
                isListening = false,
                statusMessage = "Microphone permission missing"
            )
            return
        }

        stop()
        vadJob = scope.launch {
            val sampleRate = 16_000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)

            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
            }.getOrNull()

            if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                _telemetry.value = _telemetry.value.copy(
                    isListening = false,
                    statusMessage = "Audio hardware unavailable"
                )
                return@launch
            }

            val buffer = ShortArray(minBuf / 2)
            runCatching { recorder.startRecording() }
            _telemetry.value = _telemetry.value.copy(
                isListening = true,
                statusMessage = "Listening locally for '${targetPhraseProvider()}'"
            )

            try {
                while (isActive) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val s = buffer[i].toDouble()
                            sumSq += s * s
                        }
                        val rms = sqrt(sumSq / read).toFloat()
                        val normalizedLevel = (rms / 6000f).coerceIn(0f, 1f)
                        val threshold = (0.35f - sensitivityProvider() * 0.25f).coerceIn(0.06f, 0.35f)
                        val vadActive = normalizedLevel >= threshold

                        _telemetry.value = _telemetry.value.copy(
                            currentAudioLevel = normalizedLevel,
                            voiceActivityDetected = vadActive
                        )

                        val now = System.currentTimeMillis()
                        if (vadActive && now - lastTriggerMillis > 4500L) {
                            lastTriggerMillis = now
                            onSpeechBurstDetected()
                        }
                    }
                    delay(60L)
                }
            } finally {
                runCatching {
                    recorder.stop()
                    recorder.release()
                }
                _telemetry.value = _telemetry.value.copy(
                    isListening = false,
                    voiceActivityDetected = false,
                    currentAudioLevel = 0f,
                    statusMessage = "Standby"
                )
            }
        }
    }

    fun reportPhraseVerification(transcript: String, targetPhrase: String, sensitivity: Float): Boolean {
        val matched = matchesWakePhrase(transcript, targetPhrase, sensitivity)
        if (matched) {
            _telemetry.value = _telemetry.value.copy(
                lastDetectedPhrase = transcript,
                lastDetectionAt = System.currentTimeMillis(),
                statusMessage = "Wake phrase matched!"
            )
            _wakeWordTriggered.tryEmit(transcript)
        } else {
            _telemetry.value = _telemetry.value.copy(
                falseActivationsBlocked = _telemetry.value.falseActivationsBlocked + 1,
                statusMessage = "Ignored non-matching speech"
            )
        }
        return matched
    }

    /** Used by the continuous recognizer loop to drive the same telemetry the UI already shows. */
    fun updateLoopTelemetry(listening: Boolean, level: Float? = null, status: String? = null) {
        _telemetry.value = _telemetry.value.copy(
            isListening = listening,
            currentAudioLevel = level ?: _telemetry.value.currentAudioLevel,
            voiceActivityDetected = (level ?: 0f) > 0.25f,
            statusMessage = status ?: _telemetry.value.statusMessage
        )
    }

    fun stop() {
        vadJob?.cancel()
        vadJob = null
        _telemetry.value = _telemetry.value.copy(
            isListening = false,
            voiceActivityDetected = false,
            currentAudioLevel = 0f,
            statusMessage = "Standby"
        )
    }

}

object WakeWordMatcher {

    fun validatePhrase(phrase: String): Pair<Boolean, String> {
        val clean = phrase.trim()
        return when {
            clean.length < 4 -> false to "Wake phrase must be at least 4 characters."
            clean.split(Regex("\\s+")).size > 5 -> false to "Keep wake phrase concise (1-5 words)."
            else -> true to "Valid custom wake phrase."
        }
    }

    fun matchesWakePhrase(
        transcript: String,
        targetPhrase: String,
        sensitivity: Float
    ): Boolean {
        val normTranscript = normalizePhrase(transcript)
        val normTarget = normalizePhrase(targetPhrase)
        if (normTranscript.isBlank() || normTarget.isBlank()) return false
        if (normTranscript.contains(normTarget)) return true

        val requiredSimilarity = (0.88f - (sensitivity.coerceIn(0.1f, 1.0f) * 0.30f))
        val targetTokens = normTarget.split(" ")
        val transcriptTokens = normTranscript.split(" ")

        if (transcriptTokens.size >= targetTokens.size) {
            for (i in 0..(transcriptTokens.size - targetTokens.size)) {
                val window = transcriptTokens.subList(i, i + targetTokens.size).joinToString(" ")
                val sim = normalizedSimilarity(window, normTarget)
                if (sim >= requiredSimilarity) return true
            }
        }
        return normalizedSimilarity(normTranscript, normTarget) >= requiredSimilarity
    }

    private fun normalizePhrase(raw: String): String {
        return raw.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun normalizedSimilarity(a: String, b: String): Float {
        if (a == b) return 1f
        val maxLen = maxOf(a.length, b.length)
        if (maxLen == 0) return 1f
        val dist = levenshtein(a, b)
        return 1f - (dist.toFloat() / maxLen.toFloat())
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = i - 1
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                dp[j] = if (a[i - 1] == b[j - 1]) {
                    prev
                } else {
                    1 + minOf(prev, dp[j], dp[j - 1])
                }
                prev = temp
            }
        }
        return dp[b.length]
    }
}

class VoiceAgentController(
    private val context: Context,
    val wakeWordEngine: CustomWakeWordEngine
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    @Volatile private var ttsReady = false
    private val speechScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var speakJob: Job? = null
    private var cloudVoice: CloudVoicePlayer? = null
    private var cloudListener: GeminiSpeechListener? = null
    private var ttsClient: GeminiTtsClient? = null

    /** Chosen Gemini voice (kept in sync with Settings). */
    @Volatile var voiceName: String = GeminiTtsClient.DEFAULT_VOICE
    @Volatile private var sttFailStreak = 0
    @Volatile private var sttBackoffUntil = 0L
    private var apiKeyProvider: (() -> String?)? = null
    @Volatile private var cloudFailStreak = 0
    @Volatile private var cloudBackoffUntil = 0L
    @Volatile private var lastVoiceLang = ""

    /** Words the recognizer should favour (wake phrase, names). Set by the service before listening. */
    @Volatile var biasingPhrases: List<String> = emptyList()
    @Volatile private var lastAlternatives: List<String> = emptyList()

    /** Enables the sweet Gemini female voice (needs the BYOK key). Falls back to the on-device voice. */
    fun attachCloudVoice(tts: GeminiTtsClient, apiKey: () -> String?) {
        ttsClient = tts
        cloudVoice = CloudVoicePlayer(tts)
        cloudListener = GeminiSpeechListener()
        apiKeyProvider = apiKey
    }

    /** Pre-downloads short spoken phrases so they play with no network delay. */
    fun prefetchPhrases(vararg phrases: String) {
        val player = cloudVoice ?: return
        val key = apiKeyProvider?.invoke() ?: return
        speechScope.launch { phrases.forEach { runCatching { player.prefetch(key, it, voiceName) } } }
    }

    private val speechWaiters = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    private val _isRecordingSpeech = MutableStateFlow(false)
    val isRecordingSpeech: StateFlow<Boolean> = _isRecordingSpeech.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _voiceError = MutableStateFlow<String?>(null)
    val voiceError: StateFlow<String?> = _voiceError.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _micLevel = MutableStateFlow(0f)
    val micLevel: StateFlow<Float> = _micLevel.asStateFlow()

    init {
        textToSpeech = TextToSpeech(context.applicationContext) { status ->
            ttsReady = (status == TextToSpeech.SUCCESS)
            if (ttsReady) {
                textToSpeech?.setPitch(1.12f)
                textToSpeech?.setSpeechRate(1.0f)
                textToSpeech?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                        utteranceId?.let { speechWaiters.remove(it)?.complete(Unit) }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isSpeaking.value = false
                        utteranceId?.let { speechWaiters.remove(it)?.complete(Unit) }
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        _isSpeaking.value = false
                        utteranceId?.let { speechWaiters.remove(it)?.complete(Unit) }
                    }
                })
            }
        }
    }

    fun isHeadphoneConnected(): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.any { device ->
            device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                device.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                device.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }
    }

    private fun localeTagFor(language: PreferredLanguage): String = when (language) {
        PreferredLanguage.BENGALI -> "bn-BD"
        PreferredLanguage.ENGLISH -> "en-US"
        PreferredLanguage.AUTO ->
            if (Locale.getDefault().language == "bn") "bn-BD" else "en-US"
    }

    fun startSingleSpeechRecognition(
        language: PreferredLanguage,
        listeningMode: ListeningMode,
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        startRecognition(language, listeningMode, preferOffline = false, success = onResult, fail = { msg, _ -> onError(msg) })
    }

    /**
     * Suspends until one utterance is recognised. Returns null on silence, error or timeout.
     * [preferOffline] is used by the always-on wake loop (quiet, no network, lower latency); if the
     * on-device language pack is missing it transparently retries online.
     */
    suspend fun listenOnce(
        language: PreferredLanguage,
        preferOffline: Boolean = false,
        timeoutMs: Long = 12_000L
    ): ListenOutcome {
        // Conversation turns: record + Gemini transcription (accurate for Bangla/English). The phone's own
        // recognizer stays as the fallback and is still used for the always-on wake word.
        if (!preferOffline) {
            val listener = cloudListener
            val key = apiKeyProvider?.invoke()
            if (listener != null && !key.isNullOrBlank() && System.currentTimeMillis() >= sttBackoffUntil) {
                kotlinx.coroutines.delay(200L) // let the speaker tail fade so we do not hear ourselves
                val result = withTimeoutOrNull(timeoutMs + 30_000L) { listener.listen(key, timeoutMs, biasingPhrases) }
                when (result) {
                    is CloudListenResult.Heard -> {
                        sttFailStreak = 0
                        return ListenOutcome(result.text, null, false, listOf(result.text))
                    }
                    CloudListenResult.NoSpeech -> {
                        sttFailStreak = 0
                        return ListenOutcome(null, "no speech", false)
                    }
                    else -> {
                        sttFailStreak++
                        if (sttFailStreak >= 2) sttBackoffUntil = System.currentTimeMillis() + 60_000L
                    }
                }
            }
        }
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<ListenOutcome> { cont ->
                var done = false
                fun finish(o: ListenOutcome) {
                    if (!done) {
                        done = true
                        if (cont.isActive) cont.resume(o)
                    }
                }
                startRecognition(
                    language = language,
                    listeningMode = ListeningMode.TAP_TO_TALK,
                    preferOffline = preferOffline,
                    success = { finish(ListenOutcome(it, null, false, lastAlternatives)) },
                    fail = { msg, code -> finish(ListenOutcome(null, msg, code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS || code == -1)) }
                )
                cont.invokeOnCancellation { cancelRecognition() }
            }
        } ?: run {
            cancelRecognition()
            ListenOutcome(null, "timeout", false)
        }
    }

    data class ListenOutcome(
        val text: String?,
        val error: String?,
        val fatal: Boolean,
        /** Every hypothesis the recognizer produced (best first) - used to catch the wake word reliably. */
        val alternatives: List<String> = emptyList()
    )

    @android.annotation.SuppressLint("NewApi")
    private fun startRecognition(
        language: PreferredLanguage,
        listeningMode: ListeningMode,
        preferOffline: Boolean,
        success: (String) -> Unit,
        fail: (String, Int) -> Unit
    ) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            fail("Microphone permission is required for voice commands.", -1)
            return
        }
        if (listeningMode == ListeningMode.HEADPHONE_ONLY && !isHeadphoneConnected()) {
            fail("Headphone Mode is active, but no wired or Bluetooth headset is connected.", -1)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            fail("Android Speech Recognition service is unavailable on this device.", -1)
            return
        }

        mainHandler.post {
            runCatching {
                speechRecognizer?.destroy()
                val useOnDevice = preferOffline && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
                val recognizer = if (useOnDevice) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(context)
                }
                speechRecognizer = recognizer
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        _isRecordingSpeech.value = true
                        _voiceError.value = null
                        _partialTranscript.value = ""
                    }

                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {
                        val level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                        _micLevel.value = level
                        wakeWordEngine.updateLoopTelemetry(listening = true, level = level)
                    }
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        _isRecordingSpeech.value = false
                    }

                    override fun onError(error: Int) {
                        _isRecordingSpeech.value = false
                        // On-device pack missing (12/13): retry once through the regular online recognizer.
                        if (useOnDevice && (error == 12 || error == 13)) {
                            startRecognition(language, listeningMode, preferOffline = false, success = success, fail = fail)
                            return
                        }
                        val msg = when (error) {
                            SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                "Speech recognition network unavailable (download offline pack in Android Settings)"
                            SpeechRecognizer.ERROR_NO_MATCH -> "No speech recognized"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission denied"
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out"
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Recognizer busy"
                            else -> "Speech recognizer error ($error)"
                        }
                        _voiceError.value = msg
                        fail(msg, error)
                    }

                    override fun onResults(results: Bundle?) {
                        _isRecordingSpeech.value = false
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        lastAlternatives = matches.orEmpty().filter { it.isNotBlank() }
                        val best = matches?.firstOrNull().orEmpty()
                        _partialTranscript.value = best
                        if (best.isNotBlank()) success(best) else fail("No speech recognized.", SpeechRecognizer.ERROR_NO_MATCH)
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            .orEmpty()
                        if (partial.isNotBlank()) _partialTranscript.value = partial
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                val localeTag = localeTagFor(language)
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                    // Shorter silence windows = the command is sent to the AI ~0.5s sooner.
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, if (preferOffline) 800L else 1800L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, if (preferOffline) 600L else 1500L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 400L)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
                    if (preferOffline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(
                        "android.speech.extra.ADDITIONAL_LANGUAGES",
                        arrayOf(if (localeTag.startsWith("bn")) "en-US" else "bn-BD")
                    )
                    val bias = biasingPhrases.filter { it.isNotBlank() }
                    if (bias.isNotEmpty()) {
                        // RecognizerIntent.EXTRA_BIASING_STRINGS (API 33+); older recognizers ignore it.
                        putStringArrayListExtra("android.speech.extra.BIASING_STRINGS", ArrayList(bias))
                    }
                }
                recognizer.startListening(intent)
            }.onFailure { err ->
                _isRecordingSpeech.value = false
                fail("Failed to start SpeechRecognizer: ${err.localizedMessage}", -2)
            }
        }
    }

    fun cancelRecognition() {
        mainHandler.post {
            runCatching { speechRecognizer?.cancel() }
            _isRecordingSpeech.value = false
        }
    }

    fun stopSpeechRecognition() {
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            _isRecordingSpeech.value = false
        }
    }

    private fun prepareTts(text: String, language: PreferredLanguage) {
        val hasBengaliChars = text.any { it in '\u0980'..'\u09FF' }
        val targetLocale = when {
            language == PreferredLanguage.BENGALI || hasBengaliChars -> Locale("bn", "BD")
            else -> Locale.US
        }
        val res = textToSpeech?.setLanguage(targetLocale)
        val finalLocale = if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            textToSpeech?.language = Locale.US
            Locale.US
        } else targetLocale
        pickFemaleVoice(finalLocale)
    }

    /** On-device fallback: choose the best-quality voice, preferring female ones. */
    private fun pickFemaleVoice(locale: Locale) {
        val tag = locale.language
        if (tag == lastVoiceLang) return
        val engine = textToSpeech ?: return
        val voices = runCatching { engine.voices }.getOrNull() ?: return
        val best = voices
            .filter { it.locale.language == tag }
            .filter { !(it.features ?: emptySet<String>()).contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .maxByOrNull { v ->
                var score = v.quality
                val n = v.name.lowercase()
                if (n.contains("female")) score += 1000
                else if (n.contains("male")) score -= 1000
                if (!v.isNetworkConnectionRequired) score += 20
                score
            } ?: return
        if (runCatching { engine.setVoice(best) }.getOrDefault(TextToSpeech.ERROR) == TextToSpeech.SUCCESS) {
            lastVoiceLang = tag
            // Android does not report a voice's gender. If the name does not say "female", raise the pitch so
            // the phone's own voice never sounds male.
            val named = best.name.lowercase().contains("female")
            engine.setPitch(if (named) 1.1f else 1.35f)
        }
    }

    /** Speaks a sample in the chosen voice. Returns null on success, otherwise the reason it failed. */
    suspend fun testVoice(sample: String): String? {
        val cv = cloudVoice ?: return "Voice engine is not ready."
        val key = apiKeyProvider?.invoke()
        if (key.isNullOrBlank()) return "Add your Gemini key first (Settings > Gemini key)."
        cloudFailStreak = 0
        cloudBackoffUntil = 0L
        stopPlaybackOnly()
        val ok = cv.speak(
            scope = speechScope, apiKey = key, text = sample, voice = voiceName,
            onStart = { _isSpeaking.value = true }, onEnd = { _isSpeaking.value = false }
        )
        _isSpeaking.value = false
        return if (ok) null else ttsClient?.lastError?.ifBlank { null } ?: "Gemini voice did not return audio."
    }

    /** Fire-and-forget: a new utterance interrupts the previous one. */
    fun speak(text: String, language: PreferredLanguage = PreferredLanguage.AUTO) {
        if (text.isBlank()) return
        speakJob?.cancel()
        stopPlaybackOnly()
        speakJob = speechScope.launch { speakInternal(text, language) }
    }

    /** Speaks and suspends until finished (or ~90s), so the mic is never open while the agent talks. */
    suspend fun speakAndWait(text: String, language: PreferredLanguage = PreferredLanguage.AUTO) {
        if (text.isBlank()) return
        withTimeoutOrNull(90_000L) { speakInternal(text, language) }
    }

    private suspend fun speakInternal(text: String, language: PreferredLanguage) {
        val cv = cloudVoice
        val key = apiKeyProvider?.invoke()
        if (cv != null && !key.isNullOrBlank() && System.currentTimeMillis() >= cloudBackoffUntil) {
            // No overall timeout here: a long reply may legitimately play for a while. Each network call
            // has its own timeout inside the TTS client, and a failed first sentence returns false.
            // One quick retry before giving up on the sweet cloud voice (a single network hiccup must not
            // switch the assistant to the phone's plain voice).
            var ok = false
            for (attempt in 0..1) {
                ok = cv.speak(
                    scope = speechScope,
                    apiKey = key,
                    text = text,
                    voice = voiceName,
                    onStart = { _isSpeaking.value = true },
                    onEnd = { _isSpeaking.value = false }
                )
                if (ok) break
                kotlinx.coroutines.delay(300L)
            }
            if (ok) {
                cloudFailStreak = 0
                return
            }
            _isSpeaking.value = false
            cloudFailStreak++
            // Two failures in a row (offline / quota): use the device voice for a minute instead of stalling.
            if (cloudFailStreak >= 2) cloudBackoffUntil = System.currentTimeMillis() + 20_000L
        }
        speakWithSystemTts(text, language)
    }

    private suspend fun speakWithSystemTts(text: String, language: PreferredLanguage) {
        if (!ttsReady) return
        prepareTts(text, language)
        val id = "nexagent_tts_${System.nanoTime()}"
        val waiter = CompletableDeferred<Unit>()
        speechWaiters[id] = waiter
        val rc = textToSpeech?.speak(text.take(600), TextToSpeech.QUEUE_FLUSH, null, id)
        if (rc != TextToSpeech.SUCCESS) {
            speechWaiters.remove(id)
            return
        }
        withTimeoutOrNull(25_000L) { waiter.await() }
        speechWaiters.remove(id)
    }

    private fun stopPlaybackOnly() {
        cloudVoice?.stop()
        textToSpeech?.stop()
    }

    fun stopSpeaking() {
        speakJob?.cancel()
        stopPlaybackOnly()
        _isSpeaking.value = false
    }

    fun shutdown() {
        speakJob?.cancel()
        cloudVoice?.stop()
        mainHandler.post {
            runCatching { speechRecognizer?.destroy() }
            speechRecognizer = null
        }
        wakeWordEngine.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
    }
}
