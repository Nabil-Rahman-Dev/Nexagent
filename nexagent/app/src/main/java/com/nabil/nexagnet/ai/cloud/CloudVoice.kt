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
import java.nio.ByteBuffer
import java.nio.ByteOrder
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

    /** Last failure in plain words (shown by "Test voice" so problems are visible). */
    @Volatile var lastError: String = ""

    suspend fun synthesize(apiKey: String, text: String, voiceName: String = DEFAULT_VOICE): PcmAudio? =
        withContext(Dispatchers.IO) {
            val key = apiKey.trim()
            if (key.isEmpty() || text.isBlank()) return@withContext null
            for (model in TTS_MODELS) {
                if (deadModels.containsKey(model)) continue
                val legacyFirst = model.startsWith("gemini-2.5")
                var result = callModel(key, model, text, voiceName, legacyFirst)
                // The request format differs between TTS model generations: if one is rejected, try the other.
                if (result == CallResult.BAD_REQUEST) result = callModel(key, model, text, voiceName, !legacyFirst)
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
        data object BAD_REQUEST : CallResult()
        class Audio(val pcm: PcmAudio) : CallResult()
    }

    private fun callModel(apiKey: String, model: String, text: String, voice: String, isLegacy: Boolean): CallResult {
        val styled = if (isLegacy) "Say in a very soft, sweet, warm, tender and slightly romantic young female voice: $text" else text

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
                    val msg = runCatching { JSONObject(raw).optJSONObject("error")?.optString("message").orEmpty() }
                        .getOrDefault("").take(160)
                    lastError = "HTTP ${resp.code} from $model: $msg"
                    return when (resp.code) {
                        404 -> CallResult.UNAVAILABLE
                        400 -> CallResult.BAD_REQUEST
                        else -> CallResult.FAILED
                    }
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
            lastError = "Network error: ${e.localizedMessage ?: e.javaClass.simpleName}"
            CallResult.FAILED
        }
    }

    companion object {
        /** "Sulafat" = warm female voice. Other soft female options: Achernar, Vindemiatrix, Leda, Aoede. */
        const val DEFAULT_VOICE = "Sulafat"
        private const val STYLE = "a young woman, very sweet, soft, warm and tender, slightly romantic and affectionate, gentle smile in the voice, natural unhurried pace"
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
        voice: String = GeminiTtsClient.DEFAULT_VOICE,
        onStart: () -> Unit,
        onEnd: () -> Unit
    ): Boolean {
        stopped = false
        val chunks = splitSentences(text)
        if (chunks.isEmpty()) return true

        val jobs: List<Deferred<PcmAudio?>> = chunks.map { chunk ->
            scope.async(Dispatchers.IO) {
                val cacheKey = "$voice|$chunk"
                synchronized(cache) { cache[cacheKey] } ?: tts.synthesize(apiKey, chunk, voice)?.also {
                    if (chunk.length <= 40) synchronized(cache) { cache[cacheKey] = it }
                }
            }
        }

        var playedAny = false
        var audioTrack: AudioTrack? = null
        var totalFrames = 0L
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
                    // ONE track for the whole reply: no gaps, clicks or restarts between sentences.
                    audioTrack = openTrack(pcm.sampleRate)
                }
                val data = withFades(pcm.data, pcm.sampleRate, fadeIn = index == 0, fadeOut = index == jobs.lastIndex)
                audioTrack?.let { writeAll(it, data) }
                totalFrames += data.size / 2
            }
            audioTrack?.let { drain(it, totalFrames) }
        } finally {
            jobs.forEach { if (it.isActive) it.cancel() }
            audioTrack?.let {
                runCatching { it.stop() }
                runCatching { it.release() }
                if (track === it) track = null
            }
            if (playedAny) onEnd()
        }
        return playedAny || stopped
    }

    private fun openTrack(sampleRate: Int): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            // about one second of buffer so a slow network chunk never starves playback
            .setBufferSizeInBytes(maxOf(minBuf * 2, sampleRate * 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = t
        t.play()
        return t
    }

    private suspend fun writeAll(t: AudioTrack, data: ByteArray) = withContext(Dispatchers.IO) {
        var offset = 0
        val step = 4096
        while (offset < data.size && !stopped && currentCoroutineContext().isActive) {
            val written = t.write(data, offset, minOf(step, data.size - offset))
            if (written <= 0) break
            offset += written
        }
    }

    /** Lets the last samples finish playing (still interruptible). */
    private suspend fun drain(t: AudioTrack, totalFrames: Long) {
        var guard = 0
        while (!stopped && t.playbackHeadPosition.toLong() < totalFrames && guard < 600) {
            kotlinx.coroutines.delay(20L)
            guard++
        }
    }

    /** 10 ms fade-in / 25 ms fade-out remove the pops at the start and end of speech. */
    private fun withFades(data: ByteArray, sampleRate: Int, fadeIn: Boolean, fadeOut: Boolean): ByteArray {
        if (!fadeIn && !fadeOut) return data
        val out = data.copyOf()
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        val samples = out.size / 2
        val inLen = minOf(samples, sampleRate * 10 / 1000)
        val outLen = minOf(samples, sampleRate * 25 / 1000)
        if (fadeIn) {
            for (i in 0 until inLen) {
                val v = bb.getShort(i * 2).toInt()
                bb.putShort(i * 2, (v * (i.toFloat() / inLen)).toInt().toShort())
            }
        }
        if (fadeOut) {
            for (i in 0 until outLen) {
                val idx = samples - 1 - i
                val v = bb.getShort(idx * 2).toInt()
                bb.putShort(idx * 2, (v * (i.toFloat() / outLen)).toInt().toShort())
            }
        }
        return out
    }

    /** Downloads a short phrase ahead of time so it plays instantly later (e.g. "Yes?"). */
    suspend fun prefetch(apiKey: String, text: String, voice: String = GeminiTtsClient.DEFAULT_VOICE) {
        val chunk = splitSentences(text).firstOrNull() ?: return
        val cacheKey = "$voice|$chunk"
        if (synchronized(cache) { cache.containsKey(cacheKey) }) return
        tts.synthesize(apiKey, chunk, voice)?.let { pcm -> synchronized(cache) { cache[cacheKey] = pcm } }
    }

    fun stop() {
        stopped = true
        runCatching { track?.pause(); track?.flush(); track?.stop() }
    }

    private fun splitSentences(text: String): List<String> {
        val clean = text.replace(Regex("[*_`#]+"), "").replace(Regex("\\s+"), " ").trim().take(700)
        if (clean.isEmpty()) return emptyList()
        val parts = clean.split(Regex("(?<=[.!?\u0964])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size <= 1) return parts
        // Two pieces at most: a short first sentence so speech starts fast, then everything else as ONE piece,
        // which sounds continuous (fewer seams) and needs only one more request.
        var first = parts[0]
        var i = 1
        while (first.length < 28 && i < parts.size) {
            first += " " + parts[i]
            i++
        }
        val rest = parts.drop(i).joinToString(" ")
        return if (rest.isBlank()) listOf(first) else listOf(first, rest)
    }
}
