package com.nabil.nexagnet.ai.cloud

import com.nabil.nexagnet.domain.GeminiModelOption
import com.nabil.nexagnet.domain.NexAgentError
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
data class GeminiThinkingConfig(
    /** Gemini 3.x: "low" keeps answers fast (default "medium"/"high" is what made replies slow). */
    @Json(name = "thinking_level") val thinkingLevel: String? = null,
    /** Gemini 2.5 Flash: 0 switches thinking off. */
    @Json(name = "thinking_budget") val thinkingBudget: Int? = null
)

@JsonClass(generateAdapter = true)
data class GeminiGenerationConfig(
    val temperature: Double = 0.2,
    @Json(name = "response_mime_type") val responseMimeType: String? = null,
    @Json(name = "max_output_tokens") val maxOutputTokens: Int? = null,
    @Json(name = "thinking_config") val thinkingConfig: GeminiThinkingConfig? = null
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
    val candidates: List<GeminiCandidate>? = null,
    val usageMetadata: GeminiUsageMetadata? = null
)

@JsonClass(generateAdapter = true)
data class GeminiUsageMetadata(
    val promptTokenCount: Int? = null,
    val candidatesTokenCount: Int? = null,
    val totalTokenCount: Int? = null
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
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .connectionPool(okhttp3.ConnectionPool(4, 5, TimeUnit.MINUTES))
        .protocols(listOf(okhttp3.Protocol.HTTP_2, okhttp3.Protocol.HTTP_1_1))
        .build()

    /** Models the API said do not exist for this key: skipped for a while so we never waste a round trip. */
    private val deadModels = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Opens the TLS connection ahead of the first real request so the first answer is not slow. */
    suspend fun warmUp() = withContext(Dispatchers.IO) {
        runCatching {
            httpClient.newCall(
                okhttp3.Request.Builder().url("https://generativelanguage.googleapis.com/").head().build()
            ).execute().close()
        }
    }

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
                classifyIo(err)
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
            appendLine()
            appendLine("AGENT MODE - you operate apps like a careful human:")
            appendLine("- Every command is a task. If it needs actions INSIDE an app (search, play, browse, send, settings, forms), never stop after open_app: set \"continue\": true so you get the new screen back, then keep acting until the goal is reached.")
            appendLine("- Each round you get the CURRENT SCREEN as an indexed list of visible items: kind (button/input/list/text), label and coordinates. Prefer click_element with the item's [index] (exact and works for unlabeled icons or duplicate labels); click_by_text with the exact visible label also works; tap_screen with coordinates is the last resort; type_text (submit=true presses search/enter), scroll_screen to reveal more items, navigate_back to undo.")
            appendLine("- Plan 1-3 steps per round; when the screen will change after a step, plan fewer steps and look again. If a step fails, read the screen and try a different way; never repeat an identical failing step more than once.")
            appendLine("- The app may still be loading right after open_app; if the screen looks empty or unexpected, use the wait skill for 1-2 seconds and continue.")
            appendLine("- Sending, paying, deleting and posting ask the user for confirmation automatically: still attempt them when the user asked for them. Never type passwords, OTPs or card details.")
            appendLine("- When the goal is complete set \"continue\": false and give a short spoken confirmation in \"reply\". If you cannot finish, say exactly what blocked you.")
            appendLine()
            appendLine("VOICE CONVERSATION - the user talks to you and hears your reply spoken aloud:")
            appendLine("- When the user is just talking, asking or chatting, answer directly and warmly in \"reply\" like a close, smart friend: 1-3 short spoken sentences, no markdown, no lists, no emojis, same language and script as the user (Bengali stays Bengali).")
            appendLine("- After doing a task, confirm in one natural sentence what you did (for example: \"Done, I opened YouTube and searched lofi music.\"). Never answer with only \"Done\".")
            appendLine("- If the request is unclear, ask ONE short clarifying question instead of guessing. You may end with a brief follow-up question when it feels natural.")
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
            generationConfig = GeminiGenerationConfig(
                temperature = 0.3,
                responseMimeType = "application/json",
                maxOutputTokens = 2048
            )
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
            generationConfig = GeminiGenerationConfig(temperature = 0.7, maxOutputTokens = 1024)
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

    private fun thinkingFor(modelId: String): GeminiThinkingConfig? {
        val m = Regex("""gemini-(\d+)""").find(modelId)?.groupValues?.get(1)?.toIntOrNull()
        return when {
            m != null && m >= 3 -> GeminiThinkingConfig(thinkingLevel = if (modelId.contains("lite")) "minimal" else "low")
            m == 2 && modelId.contains("flash") -> GeminiThinkingConfig(thinkingBudget = 0)
            else -> null
        }
    }

    /** A timeout is a slow connection, not "no internet"; only DNS/connect failures mean offline. */
    private fun classifyIo(io: IOException): NexAgentError = when (io) {
        is java.net.SocketTimeoutException, is java.io.InterruptedIOException ->
            NexAgentError.AutomationFailed("Gemini took too long to answer. Your connection is slow - please try again.")
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.NoRouteToHostException ->
            NexAgentError.NoInternet
        else -> NexAgentError.AutomationFailed(io.localizedMessage ?: "Network error while contacting Gemini.")
    }

    /**
     * Calls Gemini with bounded retries. If the chosen model is unavailable (404 for new keys) or
     * keeps rate limiting (429), automatically walks the free-tier fallback chain. Dead models are
     * remembered, thinking is kept short for speed, and the model that answered is returned.
     */
    private suspend fun callWithFallback(
        apiKey: String,
        preferredModel: String,
        request: GeminiGenerateRequest
    ): Result<Pair<String, String>> {
        val now = System.currentTimeMillis()
        val fullChain = (listOf(preferredModel) + GeminiModelOption.FALLBACK_CHAIN).distinct()
        val alive = fullChain.filter { (deadModels[it] ?: 0L) + DEAD_MODEL_TTL_MS < now }
        val chain = alive.ifEmpty { fullChain }
        var lastNexError: NexAgentError? = null
        var lastThrowable: Throwable? = null

        for (model in chain) {
            var modelUnavailable = false
            var useThinking = true
            var attempt = 0
            while (attempt <= 1) {
                val cfg = request.generationConfig
                val req = if (cfg != null) {
                    request.copy(generationConfig = cfg.copy(thinkingConfig = if (useThinking) thinkingFor(model) else null))
                } else request
                try {
                    val startedAt = System.nanoTime()
                    val resp = api.generateContent(modelId = model, apiKey = apiKey.trim(), body = req)
                    if (resp.isSuccessful) {
                        val usage = resp.body()?.usageMetadata
                        com.nabil.nexagnet.ai.brain.BrainMetrics.record(
                            com.nabil.nexagnet.ai.brain.BrainCallStat(
                                model = model,
                                latencyMs = (System.nanoTime() - startedAt) / 1_000_000,
                                promptTokens = usage?.promptTokenCount,
                                outputTokens = usage?.candidatesTokenCount,
                                at = System.currentTimeMillis()
                            )
                        )
                        val text = resp.body()?.candidates?.firstOrNull()?.content?.parts
                            ?.filter { it.thought != true }
                            ?.mapNotNull { it.text }
                            ?.joinToString("")
                            .orEmpty()
                        if (text.isBlank()) {
                            lastNexError = NexAgentError.AutomationFailed("Gemini returned an empty response.")
                            break
                        }
                        deadModels.remove(model)
                        return Result.success(text to model)
                    }
                    val code = resp.code()
                    val errText = runCatching { resp.errorBody()?.string().orEmpty() }.getOrDefault("")
                    // Model rejected the thinking settings -> retry the same model once without them.
                    if (code == 400 && useThinking && thinkingFor(model) != null &&
                        errText.contains("think", ignoreCase = true)
                    ) {
                        useThinking = false
                        continue
                    }
                    val mapped = mapHttpError(code, errText, model)
                    lastNexError = mapped
                    when {
                        mapped is NexAgentError.InvalidApiKey -> return Result.failure(GeminiException(mapped))
                        mapped is NexAgentError.UnsupportedModel -> {
                            modelUnavailable = true
                            deadModels[model] = System.currentTimeMillis()
                        }
                        code == 429 && attempt == 0 -> { delay(900L); attempt++; continue }
                        (code == 503 || code == 500) && attempt == 0 -> { delay(500L); attempt++; continue }
                    }
                    break
                } catch (io: IOException) {
                    lastThrowable = io
                    val classified = classifyIo(io)
                    lastNexError = classified
                    if (attempt == 0) { delay(400L); attempt++; continue }
                    return Result.failure(GeminiException(classified))
                } catch (c: kotlinx.coroutines.CancellationException) {
                    throw c
                } catch (t: Throwable) {
                    lastThrowable = t
                    break
                }
            }
            val tryNextModel = modelUnavailable || lastNexError is NexAgentError.QuotaExceeded ||
                (lastNexError as? NexAgentError.AutomationFailed)?.detail?.contains("HTTP 5") == true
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

    private fun mapHttpError(code: Int, errorBody: ResponseBody?, modelId: String): NexAgentError =
        mapHttpError(code, runCatching { errorBody?.string().orEmpty() }.getOrDefault(""), modelId)

    private fun mapHttpError(code: Int, rawBody: String, modelId: String): NexAgentError {
        val bodyText = rawBody.lowercase()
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

private const val MAX_HISTORY_TURNS = 8
private const val DEAD_MODEL_TTL_MS = 30 * 60 * 1000L

class GeminiException(val nexError: NexAgentError) : Exception(nexError.title)
