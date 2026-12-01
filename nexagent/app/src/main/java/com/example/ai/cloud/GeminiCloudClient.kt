package com.example.ai.cloud

import com.example.domain.GeminiModelOption
import com.example.domain.NexAgentError
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import java.io.IOException
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class GeminiPart(
    val text: String? = null,
    @Json(name = "inline_data") val inlineData: GeminiInlineData? = null,
    val thought: Boolean? = null
)

@JsonClass(generateAdapter = true)
data class GeminiInlineData(
    @Json(name = "mime_type") val mimeType: String,
    val data: String
)

@JsonClass(generateAdapter = true)
data class GeminiContent(
    val role: String? = "user",
    val parts: List<GeminiPart>
)

@JsonClass(generateAdapter = true)
data class GeminiGenerationConfig(
    val temperature: Double = 0.2,
    @Json(name = "response_mime_type") val responseMimeType: String? = null
)

@JsonClass(generateAdapter = true)
data class GeminiGenerateRequest(
    val contents: List<GeminiContent>,
    @Json(name = "system_instruction") val systemInstruction: GeminiContent? = null,
    @Json(name = "generation_config") val generationConfig: GeminiGenerationConfig? = null
)

@JsonClass(generateAdapter = true)
data class GeminiCandidate(
    val content: GeminiContent? = null,
    @Json(name = "finishReason") val finishReason: String? = null
)

@JsonClass(generateAdapter = true)
data class GeminiGenerateResponse(
    val candidates: List<GeminiCandidate>? = null
)

interface GeminiRestApi {
    @POST("v1beta/models/{model}:generateContent")
    suspend fun generateContent(
        @Path("model") modelId: String,
        @Header("x-goog-api-key") apiKey: String,
        @Body body: GeminiGenerateRequest
    ): Response<GeminiGenerateResponse>
}

data class ConnectionTestResult(
    val success: Boolean,
    val modelId: String,
    val latencyMs: Long,
    val statusMessage: String,
    val error: NexAgentError? = null
)

data class PlannedSkillCall(
    val title: String,
    val skillId: String,
    val args: Map<String, Any?>
)

/** One prior turn of conversation. role = "user" or "model". */
data class ChatTurn(val role: String, val text: String)

data class LearnedFact(val key: String, val value: String)

data class CloudPlanResponse(
    val reply: String,
    val language: String,
    val steps: List<PlannedSkillCall>,
    /** True when the model wants to see the results of [steps] before deciding what to do next. */
    val continueLoop: Boolean = false,
    /** Facts about the user the model decided to remember for next time. */
    val learned: List<LearnedFact> = emptyList(),
    val modelUsed: String = ""
)

/**
 * BYOK Google Gemini Cloud Client.
 * - Uses official HTTPS REST API with user's key passed only in x-goog-api-key header.
 * - No logging of API keys, request headers, or sensitive payloads.
 * - Explicit timeouts, bounded retries (max 2), and user-friendly error mapping.
 */
class GeminiCloudClient {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    // Intentionally NO HttpLoggingInterceptor header/body logging so user API key is never logged.
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val api: GeminiRestApi = Retrofit.Builder()
        .baseUrl("https://generativelanguage.googleapis.com/")
        .client(httpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(GeminiRestApi::class.java)

    suspend fun testConnection(
        apiKey: String,
        modelId: String = GeminiModelOption.DEFAULT.modelId
    ): ConnectionTestResult = withContext(Dispatchers.IO) {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return@withContext ConnectionTestResult(
                success = false,
                modelId = modelId,
                latencyMs = 0L,
                statusMessage = "Please enter a valid Gemini API key.",
                error = NexAgentError.InvalidApiKey
            )
        }

        val start = System.currentTimeMillis()
        val req = GeminiGenerateRequest(
            contents = listOf(GeminiContent(role = "user", parts = listOf(GeminiPart(text = "Reply with OK.")))),
            generationConfig = GeminiGenerationConfig(temperature = 0.0)
        )

        runCatching {
            val response = api.generateContent(modelId = modelId, apiKey = trimmedKey, body = req)
            val latency = System.currentTimeMillis() - start
            if (response.isSuccessful) {
                val replyText = response.body()?.candidates?.firstOrNull()?.content?.parts?.firstOrNull()?.text.orEmpty()
                ConnectionTestResult(
                    success = true,
                    modelId = modelId,
                    latencyMs = latency,
                    statusMessage = "Connected to $modelId (${latency}ms). Response: ${replyText.take(40).ifBlank { "OK" }}"
                )
            } else {
                val mapped = mapHttpError(response.code(), response.errorBody(), modelId)
                ConnectionTestResult(
                    success = false,
                    modelId = modelId,
                    latencyMs = latency,
                    statusMessage = mapped.detail,
                    error = mapped
                )
            }
        }.getOrElse { err ->
            val latency = System.currentTimeMillis() - start
            val mapped = if (err is IOException) {
                NexAgentError.NoInternet
            } else {
                NexAgentError.AutomationFailed(err.localizedMessage ?: "Connection failed")
            }
            ConnectionTestResult(
                success = false,
                modelId = modelId,
                latencyMs = latency,
                statusMessage = mapped.detail,
                error = mapped
            )
        }
    }

    suspend fun generateExecutionPlan(
        apiKey: String,
        modelId: String,
        userCommand: String,
        skillCatalog: String,
        memorySummary: String,
        screenContext: String?,
        screenshotBase64: String?,
        history: List<ChatTurn> = emptyList(),
        brainPrompt: String = ""
    ): Result<CloudPlanResponse> = withContext(Dispatchers.IO) {
        val systemPrompt = buildString {
            if (brainPrompt.isNotBlank()) {
                appendLine(brainPrompt)
                appendLine()
            }
            appendLine("You are the Master Controller of a non-root Android AI personal operator running on the user's own phone.")
            appendLine("The user may write in English, Bengali (বাংলা) or romanized Bengali (Banglish). Reply in the user's language and script.")
            appendLine("You plan tool calls (skills); Android executes and verifies them. Never claim an action succeeded before you see its result.")
            appendLine("Never suggest shell commands, code, or entering passwords/OTPs.")
            appendLine("If the user only wants an answer, conversation, advice or a translation, put it in \"reply\" and return no steps.")
            appendLine("Keep \"reply\" short and natural because it is spoken aloud (1-3 sentences unless asked for more).")
            appendLine("When a later step depends on what a previous step reveals (for example reading the screen before tapping), set \"continue\": true and you will receive the observations, then plan again. Otherwise set \"continue\": false.")
            appendLine("If you learn a durable fact or preference about the user (name, relatives, habits, likes), add it to \"remember\".")
            appendLine()
            appendLine("Available Skills:")
            appendLine(skillCatalog)
            appendLine()
            appendLine("Known facts about the user:")
            appendLine(memorySummary.ifBlank { "None yet" })
            appendLine()
            appendLine("Active Screen Context:")
            appendLine(screenContext ?: "Not captured")
            appendLine()
            appendLine("Respond ONLY with valid JSON matching this schema:")
            appendLine(
                """{"reply":"text","language":"en or bn","continue":false,""" +
                    """"steps":[{"title":"Human readable","skillId":"exact skill id","args":{"param":"value"}}],""" +
                    """"remember":[{"key":"short_key","value":"fact"}]}"""
            )
        }

        val contents = mutableListOf<GeminiContent>()
        history.takeLast(MAX_HISTORY_TURNS).forEach { turn ->
            if (turn.text.isNotBlank()) {
                contents.add(
                    GeminiContent(
                        role = if (turn.role == "model") "model" else "user",
                        parts = listOf(GeminiPart(text = turn.text.take(1500)))
                    )
                )
            }
        }
        val lastParts = mutableListOf(GeminiPart(text = userCommand))
        if (!screenshotBase64.isNullOrBlank()) {
            lastParts.add(GeminiPart(inlineData = GeminiInlineData(mimeType = "image/jpeg", data = screenshotBase64)))
        }
        contents.add(GeminiContent(role = "user", parts = lastParts))
        // Gemini requires the first turn to be from the user and roles to alternate loosely; merge duplicates.
        val normalized = normalizeTurns(contents)

        val request = GeminiGenerateRequest(
            contents = normalized,
            systemInstruction = GeminiContent(role = null, parts = listOf(GeminiPart(text = systemPrompt))),
            generationConfig = GeminiGenerationConfig(temperature = 0.3, responseMimeType = "application/json")
        )

        callWithFallback(apiKey, modelId, request).mapCatching { (raw, used) ->
            parseCloudPlanJson(raw).copy(modelUsed = used)
        }
    }

    /** Plain-text generation (used for message auto-replies). */
    suspend fun generateReply(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        history: List<ChatTurn>,
        userText: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val contents = mutableListOf<GeminiContent>()
        history.takeLast(MAX_HISTORY_TURNS).forEach { turn ->
            if (turn.text.isNotBlank()) {
                contents.add(
                    GeminiContent(
                        role = if (turn.role == "model") "model" else "user",
                        parts = listOf(GeminiPart(text = turn.text.take(1200)))
                    )
                )
            }
        }
        contents.add(GeminiContent(role = "user", parts = listOf(GeminiPart(text = userText))))
        val request = GeminiGenerateRequest(
            contents = normalizeTurns(contents),
            systemInstruction = GeminiContent(role = null, parts = listOf(GeminiPart(text = systemPrompt))),
            generationConfig = GeminiGenerationConfig(temperature = 0.7)
        )
        callWithFallback(apiKey, modelId, request).map { (raw, _) -> raw.trim() }
    }

    private fun normalizeTurns(contents: List<GeminiContent>): List<GeminiContent> {
        val out = mutableListOf<GeminiContent>()
        for (c in contents) {
            val last = out.lastOrNull()
            if (last != null && last.role == c.role) {
                out[out.lastIndex] = last.copy(parts = last.parts + c.parts)
            } else {
                out.add(c)
            }
        }
        while (out.isNotEmpty() && out.first().role == "model") out.removeAt(0)
        return out
    }

    /**
     * Calls Gemini with bounded retries. If the chosen model is unavailable (404/403 for new keys) or
     * keeps rate limiting (429), automatically walks the free-tier fallback chain.
     * Returns the response text and the model that produced it.
     */
    private suspend fun callWithFallback(
        apiKey: String,
        preferredModel: String,
        request: GeminiGenerateRequest
    ): Result<Pair<String, String>> {
        val chain = (listOf(preferredModel) + GeminiModelOption.FALLBACK_CHAIN).distinct()
        var lastNexError: NexAgentError? = null
        var lastThrowable: Throwable? = null

        for (model in chain) {
            var modelUnavailable = false
            for (attempt in 0..1) {
                try {
                    val resp = api.generateContent(modelId = model, apiKey = apiKey.trim(), body = request)
                    if (resp.isSuccessful) {
                        val text = resp.body()?.candidates?.firstOrNull()?.content?.parts
                            ?.filter { it.thought != true }
                            ?.mapNotNull { it.text }
                            ?.joinToString("")
                            .orEmpty()
                        if (text.isBlank()) {
                            lastNexError = NexAgentError.AutomationFailed("Gemini returned an empty response.")
                            break
                        }
                        return Result.success(text to model)
                    }
                    val code = resp.code()
                    val mapped = mapHttpError(code, resp.errorBody(), model)
                    lastNexError = mapped
                    when {
                        mapped is NexAgentError.InvalidApiKey -> return Result.failure(GeminiException(mapped))
                        mapped is NexAgentError.UnsupportedModel -> { modelUnavailable = true }
                        code == 429 && attempt == 0 -> { delay(1200L); continue }
                        code == 503 && attempt == 0 -> { delay(800L); continue }
                    }
                    break
                } catch (io: IOException) {
                    lastThrowable = io
                    if (attempt == 0) { delay(600L); continue }
                    return Result.failure(GeminiException(NexAgentError.NoInternet))
                } catch (c: kotlinx.coroutines.CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    lastThrowable = t
                    break
                }
            }
            val tryNextModel = modelUnavailable || lastNexError is NexAgentError.QuotaExceeded
            if (!tryNextModel) break
        }
        return Result.failure(
            GeminiException(
                lastNexError ?: NexAgentError.AutomationFailed(lastThrowable?.localizedMessage ?: "Gemini request failed")
            )
        )
    }

    internal fun parseCloudPlanJson(raw: String): CloudPlanResponse {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
        val adapter = moshi.adapter<Map<String, Any?>>(mapType)
        val parsed = runCatching { adapter.fromJson(cleaned) }.getOrNull()
            ?: return CloudPlanResponse(
                reply = raw.ifBlank { "No response text returned." },
                language = "en",
                steps = emptyList()
            )

        val continueLoop = parsed["continue"] as? Boolean ?: false
        val learned = (parsed["remember"] as? List<*>).orEmpty().mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val k = (m["key"] as? String)?.trim().orEmpty()
            val v = (m["value"] as? String)?.trim().orEmpty()
            if (k.isNotEmpty() && v.isNotEmpty()) LearnedFact(k.take(60), v.take(300)) else null
        }.take(5)
        val reply = (parsed["reply"] as? String).orEmpty()
        val language = (parsed["language"] as? String).orEmpty().ifBlank { "en" }
        val rawSteps = parsed["steps"] as? List<*> ?: emptyList<Any?>()
        val parsedSteps = mutableListOf<PlannedSkillCall>()

        for (item in rawSteps) {
            val stepMap = item as? Map<*, *> ?: continue
            val skillId = (stepMap["skillId"] as? String)?.trim().orEmpty()
            if (skillId.isEmpty()) continue
            val title = (stepMap["title"] as? String).orEmpty().ifBlank { skillId }
            val rawArgs = stepMap["args"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
            val argsMap = mutableMapOf<String, Any?>()
            rawArgs.forEach { (k, v) ->
                if (k is String && v != null) {
                    argsMap[k] = v
                }
            }
            parsedSteps.add(PlannedSkillCall(title = title, skillId = skillId, args = argsMap))
        }
        return CloudPlanResponse(
            reply = reply,
            language = language,
            steps = parsedSteps,
            continueLoop = continueLoop && parsedSteps.isNotEmpty(),
            learned = learned
        )
    }

    private fun mapHttpError(code: Int, errorBody: ResponseBody?, modelId: String): NexAgentError {
        val bodyText = runCatching { errorBody?.string().orEmpty() }.getOrDefault("").lowercase()
        return when {
            code == 400 && (bodyText.contains("api_key_invalid") || bodyText.contains("api key not valid")) ->
                NexAgentError.InvalidApiKey
            code == 404 || (bodyText.contains("model") && (bodyText.contains("not found") || bodyText.contains("no longer available") || bodyText.contains("not available"))) ->
                NexAgentError.UnsupportedModel(modelId)
            code == 401 || code == 403 ->
                NexAgentError.InvalidApiKey
            code == 429 || bodyText.contains("quota") || bodyText.contains("resource_exhausted") ->
                NexAgentError.QuotaExceeded
            else ->
                NexAgentError.AutomationFailed("Gemini API returned HTTP $code.")
        }
    }
}

private const val MAX_HISTORY_TURNS = 14

class GeminiException(val nexError: NexAgentError) : Exception(nexError.title)
