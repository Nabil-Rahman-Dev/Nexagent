package com.nabil.nexagnet.ai.cloud

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Raw 16-bit mono PCM returned by Gemini TTS. */
class PcmAudio(val data: ByteArray, val sampleRate: Int)

/**
 * Gemini text-to-speech over the same BYOK key. Produces a soft, sweet female voice that also speaks
 * Bengali naturally. Tries the fast Flash-Lite TTS first, then the other TTS models.
 */
class GeminiTtsClient {

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /** Models that returned 404 for this key; skipped afterwards. */
    private val deadModels = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    suspend fun synthesize(apiKey: String, text: String, voiceName: String = DEFAULT_VOICE): PcmAudio? =
        withContext(Dispatchers.IO) {
            val key = apiKey.trim()
            if (key.isEmpty() || text.isBlank()) return@withContext null
            for (model in TTS_MODELS) {
                if (deadModels.containsKey(model)) continue
                val result = callModel(key, model, text, voiceName)
                if (result == CallResult.UNAVAILABLE) {
                    deadModels[model] = true
                    continue
                }
                if (result is CallResult.Audio) return@withContext result.pcm
                // transient failure -> try the next model once
            }
            null
        }

    private sealed class CallResult {
        data object UNAVAILABLE : CallResult()
        data object FAILED : CallResult()
        class Audio(val pcm: PcmAudio) : CallResult()
    }

    private fun callModel(apiKey: String, model: String, text: String, voice: String): CallResult {
        val isLegacy = model.startsWith("gemini-2.5")
        val styled = if (isLegacy) "Say in a very soft, sweet, warm and gentle female voice: $text" else text

        val part = JSONObject().put("text", styled)
        if (!isLegacy) part.put("speechMetadata", JSONObject().put("style", STYLE))

        val voiceConfig = if (isLegacy) {
            JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice))
        } else {
            JSONObject().put("voice", voice)
        }
        val body = JSONObject()
            .put(
                "contents",
                JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(part)))
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put("speechConfig", JSONObject().put("voiceConfig", voiceConfig))
            )

        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        return try {
            http.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return if (resp.code == 404) CallResult.UNAVAILABLE else CallResult.FAILED
                }
                val inline = JSONObject(raw)
                    .optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)
                    ?.let { it.optJSONObject("inlineData") ?: it.optJSONObject("inline_data") }
                    ?: return CallResult.FAILED
                val b64 = inline.optString("data")
                if (b64.isBlank()) return CallResult.FAILED
                val mime = inline.optString("mimeType", inline.optString("mime_type", ""))
                val rate = Regex("rate=(\\d+)").find(mime)?.groupValues?.get(1)?.toIntOrNull() ?: 24_000
                CallResult.Audio(PcmAudio(Base64.decode(b64, Base64.DEFAULT), rate))
            }
        } catch (e: Exception) {
            CallResult.FAILED
        }
    }

    companion object {
        /** "Sulafat" = warm female voice. Other soft female options: Achernar, Vindemiatrix, Leda, Aoede. */
        const val DEFAULT_VOICE = "Sulafat"
        private const val STYLE = "very sweet, soft, warm and gentle young woman, friendly smile, natural pace"
        private val TTS_MODELS = listOf(
            "gemini-3.8-flash-lite-tts",
            "gemini-3.8-flash-tts",
            "gemini-2.5-flash-tts"
        )
    }
}

/**
 * Plays Gemini speech. Long replies are split into sentences that are fetched in parallel and played
 * in order, so the first words start quickly. Short phrases ("Yes?") are cached for instant replay.
 */
class CloudVoicePlayer(private val tts: GeminiTtsClient) {

    private val cache = object : LinkedHashMap<String, PcmAudio>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PcmAudio>?): Boolean = size > 24
    }

    @Volatile private var track: AudioTrack? = null
    @Volatile private var stopped = false

    /**
     * Speaks [text]. Returns false when no audio could be produced (caller should fall back to the
     * on-device voice). [onStart]/[onEnd] drive the "speaking" UI state.
     */
    suspend fun speak(
        scope: CoroutineScope,
        apiKey: String,
        text: String,
        onStart: () -> Unit,
        onEnd: () -> Unit
    ): Boolean {
        stopped = false
        val chunks = splitSentences(text)
        if (chunks.isEmpty()) return true

        val jobs: List<Deferred<PcmAudio?>> = chunks.map { chunk ->
            scope.async(Dispatchers.IO) {
                synchronized(cache) { cache[chunk] } ?: tts.synthesize(apiKey, chunk)?.also {
                    if (chunk.length <= 40) synchronized(cache) { cache[chunk] = it }
                }
            }
        }

        var playedAny = false
        try {
            for ((index, job) in jobs.withIndex()) {
                if (stopped) break
                val pcm = job.await()
                if (pcm == null) {
                    if (!playedAny && index == 0) {
                        jobs.forEach { it.cancel() }
                        return false
                    }
                    continue
                }
                if (!playedAny) {
                    playedAny = true
                    onStart()
                }
                play(pcm)
            }
        } finally {
            jobs.forEach { if (it.isActive) it.cancel() }
            if (playedAny) onEnd()
        }
        return playedAny || stopped
    }

    /** Synthesizes short, frequently used phrases ahead of time so they play instantly later. */
    suspend fun prefetch(apiKey: String, phrases: List<String>) {
        for (phrase in phrases) {
            val chunk = splitSentences(phrase).firstOrNull() ?: continue
            if (synchronized(cache) { cache.containsKey(chunk) }) continue
            val pcm = tts.synthesize(apiKey, chunk) ?: continue
            synchronized(cache) { cache[chunk] = pcm }
        }
    }

    private suspend fun play(pcm: PcmAudio) = withContext(Dispatchers.IO) {
        val minBuf = AudioTrack.getMinBufferSize(
            pcm.sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(pcm.sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf, pcm.data.size.coerceAtMost(256 * 1024)))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = audioTrack
        try {
            audioTrack.play()
            var offset = 0
            val step = 4096
            while (offset < pcm.data.size && !stopped && currentCoroutineContext().isActive) {
                val n = minOf(step, pcm.data.size - offset)
                val written = audioTrack.write(pcm.data, offset, n)
                if (written <= 0) break
                offset += written
            }
            // let the tail drain, but stay interruptible
            if (!stopped) {
                val totalFrames = pcm.data.size / 2
                var guard = 0
                while (!stopped && audioTrack.playbackHeadPosition < totalFrames && guard < 400) {
                    kotlinx.coroutines.delay(20L)
                    guard++
                }
            }
        } finally {
            runCatching { audioTrack.stop() }
            runCatching { audioTrack.release() }
            if (track === audioTrack) track = null
        }
    }

    fun stop() {
        stopped = true
        runCatching { track?.pause(); track?.flush(); track?.stop() }
    }

    private fun splitSentences(text: String): List<String> {
        val clean = text.replace(Regex("[*_`#]+"), "").replace(Regex("\\s+"), " ").trim().take(700)
        if (clean.isEmpty()) return emptyList()
        val parts = clean.split(Regex("(?<=[.!?।])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        // Merge tiny fragments so we do not make many tiny network calls (max 4 chunks).
        val merged = mutableListOf<String>()
        for (p in parts) {
            val last = merged.lastOrNull()
            if (last != null && (last.length < 30 || merged.size >= 4)) merged[merged.lastIndex] = "$last $p"
            else merged.add(p)
        }
        return merged
    }
}
