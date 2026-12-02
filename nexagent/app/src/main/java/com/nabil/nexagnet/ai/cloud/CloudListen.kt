package com.nabil.nexagnet.ai.cloud

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

sealed class CloudListenResult {
    data class Heard(val text: String) : CloudListenResult()
    data object NoSpeech : CloudListenResult()
    data class Failed(val reason: String) : CloudListenResult()
}

/**
 * High-accuracy listening: records the microphone itself (with voice-activity detection that adapts to
 * background noise), then lets Gemini transcribe it. Handles Bengali, English and mixed speech far better
 * than the phone's built-in recognizer, and avoids its start-up beep and network flakiness.
 */
class GeminiSpeechListener {

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(28, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val deadModels = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /**
     * Waits up to [waitForSpeechMs] for the user to start talking, records until they stop, then transcribes.
     * [hints] are words that are likely to appear (wake word, names) to improve spelling.
     */
    suspend fun listen(apiKey: String, waitForSpeechMs: Long, hints: List<String>): CloudListenResult =
        withContext(Dispatchers.IO) {
            val pcm = try {
                record(waitForSpeechMs)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withContext CloudListenResult.Failed(e.localizedMessage ?: "microphone error")
            } ?: return@withContext CloudListenResult.Failed("microphone unavailable")
            if (pcm.isEmpty()) return@withContext CloudListenResult.NoSpeech
            transcribe(apiKey.trim(), toWav(pcm), hints)
        }

    // ------------------------------------------------------------------ recording with VAD

    @SuppressLint("MissingPermission")
    private suspend fun record(waitForSpeechMs: Long): ByteArray? {
        val sampleRate = SAMPLE_RATE
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return null
        val frameSamples = sampleRate * FRAME_MS / 1000
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, frameSamples * 2 * 8)
            )
        } catch (e: IllegalArgumentException) {
            return null
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return null
        }

        val out = ByteArrayOutputStream()
        val preRoll = ArrayDeque<ByteArray>()
        val frame = ShortArray(frameSamples)
        var calibration = Double.MAX_VALUE
        var calibrated = 0
        var threshold = MIN_THRESHOLD
        var loudFrames = 0
        var started = false
        var silenceMs = 0L
        var speechMs = 0L
        val begin = SystemClock.elapsedRealtime()

        try {
            recorder.startRecording()
            while (currentCoroutineContext().isActive) {
                val n = recorder.read(frame, 0, frameSamples)
                if (n <= 0) {
                    delay(5L)
                    if (SystemClock.elapsedRealtime() - begin > waitForSpeechMs + MAX_UTTERANCE_MS) break
                    continue
                }
                var sum = 0.0
                for (i in 0 until n) {
                    val v = frame[i].toDouble()
                    sum += v * v
                }
                val rms = sqrt(sum / n)
                val bytes = ByteArray(n * 2)
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(frame, 0, n)
                val frameMs = n * 1000L / sampleRate

                // The quietest of the first frames is the room's noise floor (robust even if speech starts at once).
                if (calibrated < CALIBRATION_FRAMES) {
                    calibration = minOf(calibration, rms)
                    calibrated++
                    preRoll.addLast(bytes)
                    if (calibrated == CALIBRATION_FRAMES) {
                        threshold = (calibration * 3.0).coerceIn(MIN_THRESHOLD, MAX_THRESHOLD)
                    }
                    continue
                }

                if (!started) {
                    preRoll.addLast(bytes)
                    while (preRoll.size > PRE_ROLL_FRAMES) preRoll.removeFirst()
                    loudFrames = if (rms > threshold) loudFrames + 1 else 0
                    if (loudFrames >= START_FRAMES) {
                        started = true
                        preRoll.forEach { out.write(it) }
                        preRoll.clear()
                        speechMs = frameMs * START_FRAMES
                    } else if (SystemClock.elapsedRealtime() - begin > waitForSpeechMs) {
                        return ByteArray(0)
                    }
                } else {
                    out.write(bytes)
                    speechMs += frameMs
                    if (rms > threshold * 0.65) silenceMs = 0 else silenceMs += frameMs
                    if (silenceMs >= END_SILENCE_MS) break
                    if (speechMs >= MAX_UTTERANCE_MS) break
                }
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
        }
        return if (started) out.toByteArray() else ByteArray(0)
    }

    private fun toWav(pcm: ByteArray): ByteArray {
        val total = 36 + pcm.size
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(total).put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        header.putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2).putShort(2).putShort(16)
        header.put("data".toByteArray()).putInt(pcm.size)
        return header.array() + pcm
    }

    // ------------------------------------------------------------------ transcription

    private fun transcribe(apiKey: String, wav: ByteArray, hints: List<String>): CloudListenResult {
        val b64 = Base64.encodeToString(wav, Base64.NO_WRAP)
        val prompt = buildString {
            append("Transcribe this audio exactly as spoken. The speaker uses Bengali (বাংলা), English, or a mix. ")
            append("Write Bengali words in Bengali script and English words in English letters. ")
            append("Do not translate, summarize, answer or add anything. Output only the transcript. ")
            append("If there is no clear human speech, output exactly [NONE].")
            val h = hints.filter { it.isNotBlank() }
            if (h.isNotEmpty()) append(" Words that may appear: ${h.joinToString(", ")}.")
        }
        var lastReason = "no model available"
        for (model in MODELS) {
            if (deadModels.containsKey(model)) continue
            for (withThinking in listOf(true, false)) {
                val gen = JSONObject().put("temperature", 0).put("max_output_tokens", 400)
                if (withThinking && model.startsWith("gemini-3")) {
                    gen.put("thinking_config", JSONObject().put("thinking_level", "low"))
                } else if (withThinking) {
                    // nothing to tune on this model: skip straight to the plain request
                    continue
                }
                val body = JSONObject()
                    .put(
                        "contents",
                        JSONArray().put(
                            JSONObject().put("role", "user").put(
                                "parts",
                                JSONArray()
                                    .put(JSONObject().put("text", prompt))
                                    .put(
                                        JSONObject().put(
                                            "inline_data",
                                            JSONObject().put("mime_type", "audio/wav").put("data", b64)
                                        )
                                    )
                            )
                        )
                    )
                    .put("generation_config", gen)
                val request = Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                    .header("x-goog-api-key", apiKey)
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                try {
                    http.newCall(request).execute().use { resp ->
                        val raw = resp.body?.string().orEmpty()
                        when {
                            resp.isSuccessful -> {
                                val text = parseText(raw).trim().trim('"')
                                return if (text.isBlank() || text.contains("[NONE]", ignoreCase = true)) {
                                    CloudListenResult.NoSpeech
                                } else {
                                    CloudListenResult.Heard(text)
                                }
                            }
                            resp.code == 404 -> {
                                deadModels[model] = true
                                lastReason = "model $model unavailable"
                            }
                            resp.code == 400 && withThinking && raw.contains("think", ignoreCase = true) -> {
                                lastReason = "thinking setting rejected"
                                // loop continues with withThinking = false
                            }
                            resp.code == 401 || resp.code == 403 -> return CloudListenResult.Failed("api key rejected")
                            resp.code == 429 -> return CloudListenResult.Failed("quota")
                            else -> lastReason = "HTTP ${resp.code}"
                        }
                    }
                } catch (e: IOException) {
                    return CloudListenResult.Failed("network")
                } catch (e: Exception) {
                    lastReason = e.localizedMessage ?: "error"
                }
                if (lastReason != "thinking setting rejected") break
            }
        }
        return CloudListenResult.Failed(lastReason)
    }

    private fun parseText(raw: String): String = runCatching {
        val parts = JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts") ?: return@runCatching ""
        buildString {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (part.optBoolean("thought", false)) continue
                append(part.optString("text", ""))
            }
        }
    }.getOrDefault("")

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val FRAME_MS = 30
        private const val CALIBRATION_FRAMES = 8
        private const val PRE_ROLL_FRAMES = 10
        private const val START_FRAMES = 3
        private const val END_SILENCE_MS = 1_200L
        private const val MAX_UTTERANCE_MS = 20_000L
        private const val MIN_THRESHOLD = 600.0
        private const val MAX_THRESHOLD = 2_500.0
        private val MODELS = listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-flash-latest")
    }
}
