package com.example.ai

import android.util.Base64
import android.util.Log
import com.example.model.LanguageOption
import com.example.model.ModelLatencyInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private const val TAG = "GeminiApiService"
private const val GEMINI_API_BASE = "https://generativelanguage.googleapis.com/v1beta"
private const val NO_SPEECH_TOKEN = "[NO_SPEECH]"
private const val DEFAULT_FAST_MODEL = "gemini-2.5-flash-lite"

private val EXCLUDED_MODEL_KEYWORDS = listOf(
    "tts",
    "image",
    "imagen",
    "veo",
    "embedding",
    "aqa",
    "live",
    "native-audio",
    "robotics",
    "computer-use",
    "bisect",
    "deep-research",
    "thinking"
)

// Ordered from fastest Time-To-First-Token to general Flash models
private val FAST_CANDIDATE_MODELS = listOf(
    "gemini-2.5-flash-lite",
    "gemini-2.0-flash-lite",
    "gemini-2.0-flash",
    "gemini-2.5-flash"
)

sealed interface ApiConnectionResult {
    data class Success(
        val activeModel: String,
        val availableModels: List<ModelLatencyInfo>,
        val latencyMs: Long
    ) : ApiConnectionResult

    data class Failure(
        val message: String
    ) : ApiConnectionResult
}

private class ApiHttpException(
    val statusCode: Int,
    val rawErrorMessage: String,
    override val message: String
) : Exception(message)

private data class ProbeOutcome(
    val modelInfo: ModelLatencyInfo? = null,
    val errorMessage: String? = null,
    val isAuthError: Boolean = false
)

class GeminiTranscriptionService {

    // Prefer IPv4 addresses before IPv6 so dual-stack mobile/VPN networks don't stall on dead IPv6 routes
    private val ipv4FirstDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = Dns.SYSTEM.lookup(hostname)
            val ipv4 = addresses.filterIsInstance<Inet4Address>()
            val ipv6 = addresses.filterIsInstance<Inet6Address>()
            return (ipv4 + ipv6).ifEmpty { addresses }
        }
    }

    private val client = OkHttpClient.Builder()
        .dns(ipv4FirstDns)
        .dispatcher(Dispatcher().apply {
            maxRequests = 12
            maxRequestsPerHost = 12
        })
        .connectionPool(ConnectionPool(6, 3, TimeUnit.MINUTES))
        .connectTimeout(6, TimeUnit.SECONDS)
        .writeTimeout(18, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // Dedicated fast client for API key verification & latency probing
    private val probeClient = client.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    companion object {
        fun sanitizeApiKey(rawKey: String): String =
            rawKey.filter { it in '!'..'~' }
    }

    suspend fun testApiKeyConnection(apiKey: String): ApiConnectionResult = withContext(Dispatchers.IO) {
        val cleanKey = sanitizeApiKey(apiKey)
        if (cleanKey.isEmpty()) {
            return@withContext ApiConnectionResult.Failure("لطفاً ابتدا کلید API جمنای را وارد کنید.")
        }

        val encodedKey = URLEncoder.encode(cleanKey, "UTF-8")
        var listErrorMessage: String? = null

        val discoveredModels = try {
            val modelsUrl = "$GEMINI_API_BASE/models?pageSize=100&key=$encodedKey"
            val listRequest = Request.Builder().url(modelsUrl).get().build()

            probeClient.newCall(listRequest).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val friendly = parseFriendlyError(response.code, bodyString)
                    val lower = bodyString.lowercase()
                    if (response.code == 401 || response.code == 403 || (response.code == 400 && "api key" in lower)) {
                        return@withContext ApiConnectionResult.Failure(friendly)
                    }
                    listErrorMessage = friendly
                    emptyList()
                } else {
                    extractGenerateContentModels(bodyString)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Model list fetch failed, falling back to direct candidate probes", e)
            listErrorMessage = when (e) {
                is SocketTimeoutException -> "زمان اتصال به سرور جمنای تمام شد. اینترنت یا VPN خود را بررسی کنید."
                is IOException -> "خطا در اتصال به شبکه: ${e.localizedMessage ?: "برقراری ارتباط ناموفق بود"}"
                else -> e.localizedMessage
            }
            emptyList()
        }

        val candidates = rankCandidateModels(discoveredModels).take(4)

        // Probe top 4 fast candidates concurrently; each probe handles its own errors so one slow model never aborts the test
        val probeResults = coroutineScope {
            candidates.map { candidate ->
                async(Dispatchers.IO) {
                    safeProbeSingleModel(encodedKey, candidate)
                }
            }.awaitAll()
        }

        val workingModels = probeResults
            .mapNotNull { it.modelInfo }
            .sortedWith(
                compareBy<ModelLatencyInfo> {
                    if ("pro" in it.modelId.lowercase()) 1 else 0
                }.thenBy { it.latencyMs }
            )

        if (workingModels.isNotEmpty()) {
            val fastest = workingModels.first()
            return@withContext ApiConnectionResult.Success(
                activeModel = fastest.modelId,
                availableModels = workingModels,
                latencyMs = fastest.latencyMs
            )
        }

        val authFailure = probeResults.firstOrNull { it.isAuthError }?.errorMessage
        val anyFailure = probeResults.firstNotNullOfOrNull { it.errorMessage }
        ApiConnectionResult.Failure(
            authFailure ?: anyFailure ?: listErrorMessage ?: "هیچ مدل فعالی برای این کلید پیدا نشد."
        )
    }

    private fun safeProbeSingleModel(
        encodedKey: String,
        modelName: String
    ): ProbeOutcome {
        return try {
            val pingUrl = "$GEMINI_API_BASE/models/$modelName:generateContent?key=$encodedKey"
            val payload = buildPingPayload(modelName, includeThinkingConfig = true)
            val startMs = System.currentTimeMillis()

            val firstAttempt = executePingCall(pingUrl, payload)
            if (firstAttempt == null) {
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                return ProbeOutcome(modelInfo = ModelLatencyInfo(modelName, elapsed))
            }

            val (code, errBody) = firstAttempt
            if (code == 400 && "thinking" in errBody.lowercase()) {
                val retryStart = System.currentTimeMillis()
                val retryOutcome = executePingCall(pingUrl, buildPingPayload(modelName, includeThinkingConfig = false))
                if (retryOutcome == null) {
                    val elapsed = (System.currentTimeMillis() - retryStart).coerceAtLeast(1L)
                    return ProbeOutcome(modelInfo = ModelLatencyInfo(modelName, elapsed))
                }
                val isAuth = retryOutcome.first == 401 || retryOutcome.first == 403 ||
                    (retryOutcome.first == 400 && "api key" in retryOutcome.second.lowercase())
                return ProbeOutcome(
                    errorMessage = parseFriendlyError(retryOutcome.first, retryOutcome.second),
                    isAuthError = isAuth
                )
            }

            Log.w(TAG, "Model candidate '$modelName' failed with HTTP $code: $errBody")
            val isAuth = code == 401 || code == 403 || (code == 400 && "api key" in errBody.lowercase())
            ProbeOutcome(
                errorMessage = parseFriendlyError(code, errBody),
                isAuthError = isAuth
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            Log.w(TAG, "Model candidate '$modelName' timed out during probe", e)
            ProbeOutcome(errorMessage = "زمان اتصال به سرور جمنای تمام شد. اینترنت یا VPN خود را بررسی کنید.")
        } catch (e: IOException) {
            Log.w(TAG, "Model candidate '$modelName' IO error during probe", e)
            ProbeOutcome(errorMessage = "خطا در اتصال به شبکه: ${e.localizedMessage ?: "برقراری ارتباط ناموفق بود"}")
        } catch (e: Exception) {
            Log.w(TAG, "Model candidate '$modelName' failed unexpectedly", e)
            ProbeOutcome(errorMessage = e.localizedMessage ?: "خطا در تست مدل")
        }
    }

    private fun executePingCall(url: String, payload: String): Pair<Int, String>? {
        val request = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(jsonMediaType))
            .build()
        return probeClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (response.isSuccessful) null else (response.code to body)
        }
    }

    private fun buildPingPayload(modelName: String, includeThinkingConfig: Boolean): String {
        val genConfig = JSONObject().apply {
            put("maxOutputTokens", 2)
            put("temperature", 0.0)
            if (includeThinkingConfig) {
                applyZeroThinkingConfig(this, modelName)
            }
        }
        return JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("text", "ok"))
                    })
                })
            })
            put("generationConfig", genConfig)
        }.toString()
    }

    suspend fun transcribeAudioChunkStream(
        apiKey: String,
        preferredModel: String,
        fallbackModels: List<String>,
        audioBytes: ByteArray,
        mimeType: String,
        sourceLanguage: LanguageOption,
        targetLanguage: LanguageOption,
        previousContextTail: String,
        dualLanguageOutput: Boolean,
        preferLiteForSlowNetwork: Boolean,
        onRetrying: (String) -> Unit,
        onPartialDelta: suspend (String) -> Unit
    ): String {
        val cleanKey = sanitizeApiKey(apiKey)
        if (cleanKey.isEmpty()) {
            throw IllegalStateException("کلید API جمنای وارد نشده است. لطفاً کلید خود را وارد و ذخیره کنید.")
        }

        val primary = preferredModel.trim().removePrefix("models/").ifBlank { DEFAULT_FAST_MODEL }
        val orderedModels = buildList {
            add(primary)
            fallbackModels.forEach { m ->
                val clean = m.trim().removePrefix("models/")
                if (clean.isNotBlank()) add(clean)
            }
            if (preferLiteForSlowNetwork) {
                add("gemini-2.5-flash-lite")
                add("gemini-2.0-flash-lite")
            }
            add("gemini-2.0-flash")
            add("gemini-2.5-flash")
        }.distinct()

        val promptText = buildPrompt(
            sourceLanguage = sourceLanguage,
            targetLanguage = targetLanguage,
            previousContextTail = previousContextTail,
            dualLanguageOutput = dualLanguageOutput
        )
        val base64Audio = Base64.encodeToString(audioBytes, Base64.NO_WRAP)

        var lastError: Exception? = null
        val maxAttempts = orderedModels.size.coerceIn(3, 5)

        for (attempt in 0 until maxAttempts) {
            currentCoroutineContext().ensureActive()
            val modelName = orderedModels[attempt.coerceAtMost(orderedModels.lastIndex)]
            val timeoutMs = if (attempt == 0) 12_000L else 18_000L

            try {
                val payload = buildAudioRequestJson(
                    base64Audio = base64Audio,
                    mimeType = mimeType,
                    promptText = promptText,
                    modelName = modelName,
                    includeThinkingConfig = true
                )
                val rawText = try {
                    withTimeout(timeoutMs) {
                        streamModelRequest(
                            apiKey = cleanKey,
                            modelName = modelName,
                            payloadJson = payload,
                            onPartialDelta = onPartialDelta
                        )
                    }
                } catch (e: ApiHttpException) {
                    if (e.statusCode == 400 && "thinking" in e.rawErrorMessage.lowercase()) {
                        val fallbackPayload = buildAudioRequestJson(
                            base64Audio = base64Audio,
                            mimeType = mimeType,
                            promptText = promptText,
                            modelName = modelName,
                            includeThinkingConfig = false
                        )
                        withTimeout(timeoutMs) {
                            streamModelRequest(
                                apiKey = cleanKey,
                                modelName = modelName,
                                payloadJson = fallbackPayload,
                                onPartialDelta = onPartialDelta
                            )
                        }
                    } else {
                        throw e
                    }
                }

                if (rawText.isBlank() || rawText.contains(NO_SPEECH_TOKEN)) {
                    return ""
                }
                return rawText
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiHttpException) {
                if (e.statusCode == 404) {
                    lastError = e
                    Log.w(TAG, "Model $modelName returned 404, trying fallback model")
                    continue
                }
                if (!isTransientHttpCode(e.statusCode)) {
                    throw IllegalStateException(e.message)
                }
                lastError = e
                Log.w(TAG, "Transient HTTP ${e.statusCode} on attempt ${attempt + 1}", e)
            } catch (e: IOException) {
                lastError = e
                Log.w(TAG, "Network IO error on attempt ${attempt + 1}", e)
            }

            if (attempt < maxAttempts - 1) {
                onRetrying("تلاش سریع مجدد (${attempt + 2}/$maxAttempts)...")
                delay(250L * (attempt + 1))
            }
        }

        throw lastError ?: IllegalStateException("ارتباط با سرور جمنای برقرار نشد.")
    }

    private suspend fun streamModelRequest(
        apiKey: String,
        modelName: String,
        payloadJson: String,
        onPartialDelta: suspend (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
        val url = "$GEMINI_API_BASE/models/$modelName:streamGenerateContent?alt=sse&key=$encodedKey"
        val request = Request.Builder()
            .url(url)
            .post(payloadJson.toRequestBody(jsonMediaType))
            .build()

        val call = client.newCall(request)
        call.execute().use { response ->
            if (!response.isSuccessful) {
                val errBody = response.body?.string().orEmpty()
                throw ApiHttpException(
                    statusCode = response.code,
                    rawErrorMessage = errBody,
                    message = parseFriendlyError(response.code, errBody)
                )
            }

            val source = response.body?.source()
                ?: throw IOException("پاسخ خالی از سرور جمنای دریافت شد.")

            val chunkBuffer = StringBuilder()
            while (!source.exhausted()) {
                currentCoroutineContext().ensureActive()
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue

                val jsonPart = line.removePrefix("data:").trim()
                if (jsonPart.isEmpty() || jsonPart == "[DONE]") continue

                val deltaText = extractTextFromSsePayload(jsonPart)
                if (deltaText.isNotEmpty()) {
                    chunkBuffer.append(deltaText)
                    val current = chunkBuffer.toString()
                    if (!current.contains(NO_SPEECH_TOKEN)) {
                        onPartialDelta(current)
                    }
                }
            }
            chunkBuffer.toString().trim()
        }
    }

    private fun buildAudioRequestJson(
        base64Audio: String,
        mimeType: String,
        promptText: String,
        modelName: String,
        includeThinkingConfig: Boolean
    ): String {
        val systemInstruction = JSONObject().apply {
            put("parts", JSONArray().apply {
                put(JSONObject().put(
                    "text",
                    "Live simultaneous interpreter. Output ONLY the spoken words translated/transcribed directly. " +
                        "No explanations, no markdown, no quotes. Output $NO_SPEECH_TOKEN if silent/music only."
                ))
            })
        }

        val userParts = JSONArray().apply {
            put(JSONObject().apply {
                put("inlineData", JSONObject().apply {
                    put("mimeType", mimeType)
                    put("data", base64Audio)
                })
            })
            put(JSONObject().put("text", promptText))
        }

        val contents = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "user")
                put("parts", userParts)
            })
        }

        val generationConfig = JSONObject().apply {
            put("temperature", 0.0)
            put("maxOutputTokens", 160)
            if (includeThinkingConfig) {
                applyZeroThinkingConfig(this, modelName)
            }
        }

        return JSONObject().apply {
            put("systemInstruction", systemInstruction)
            put("contents", contents)
            put("generationConfig", generationConfig)
        }.toString()
    }

    private fun applyZeroThinkingConfig(genConfig: JSONObject, modelName: String) {
        val lower = modelName.lowercase()
        when {
            "2.5" in lower && "pro" !in lower -> {
                genConfig.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
            }
            "gemini-3" in lower -> {
                genConfig.put("thinkingConfig", JSONObject().put("thinkingLevel", "MINIMAL"))
            }
        }
    }

    private fun extractTextFromSsePayload(jsonLine: String): String {
        return try {
            val root = JSONObject(jsonLine)
            val candidates = root.optJSONArray("candidates") ?: return ""
            val sb = StringBuilder()
            for (i in 0 until candidates.length()) {
                val candidate = candidates.optJSONObject(i) ?: continue
                val content = candidate.optJSONObject("content") ?: continue
                val parts = content.optJSONArray("parts") ?: continue
                for (j in 0 until parts.length()) {
                    val part = parts.optJSONObject(j) ?: continue
                    if (part.optBoolean("thought", false)) continue
                    val text = part.optString("text", "")
                    if (text.isNotEmpty()) {
                        sb.append(text)
                    }
                }
            }
            sb.toString()
        } catch (_: Exception) {
            ""
        }
    }

    private fun extractGenerateContentModels(modelsResponseJson: String): List<String> {
        return try {
            val root = JSONObject(modelsResponseJson)
            val models = root.optJSONArray("models") ?: return emptyList()
            val result = mutableListOf<String>()
            for (i in 0 until models.length()) {
                val obj = models.optJSONObject(i) ?: continue
                val methods = obj.optJSONArray("supportedGenerationMethods") ?: continue
                var supportsGenerate = false
                for (m in 0 until methods.length()) {
                    if (methods.optString(m) == "generateContent") {
                        supportsGenerate = true
                        break
                    }
                }
                if (supportsGenerate) {
                    val rawName = obj.optString("name", "")
                    val shortName = rawName.removePrefix("models/").trim()
                    val lower = shortName.lowercase()
                    if (lower.startsWith("gemini-") &&
                        EXCLUDED_MODEL_KEYWORDS.none { kw -> kw in lower }
                    ) {
                        result.add(shortName)
                    }
                }
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun rankCandidateModels(discovered: List<String>): List<String> {
        val ranked = LinkedHashSet<String>()
        val priorityPatterns = listOf(
            "gemini-2.5-flash-lite",
            "gemini-2.0-flash-lite",
            "gemini-2.0-flash",
            "gemini-2.5-flash",
            "gemini-3-flash",
            "gemini-3",
            "gemini-2.5",
            "gemini-2.0"
        )

        for (preferred in FAST_CANDIDATE_MODELS) {
            if (discovered.any { it.equals(preferred, ignoreCase = true) }) {
                ranked.add(discovered.first { it.equals(preferred, ignoreCase = true) })
            }
        }
        for (pattern in priorityPatterns) {
            discovered.filter { it.contains(pattern, ignoreCase = true) && "pro" !in it.lowercase() }
                .sortedBy { it.length }
                .forEach { ranked.add(it) }
        }
        discovered.filter { it.contains("flash", ignoreCase = true) }.forEach { ranked.add(it) }
        discovered.forEach { ranked.add(it) }

        FAST_CANDIDATE_MODELS.forEach { ranked.add(it) }
        return ranked.toList()
    }

    private fun isTransientHttpCode(code: Int): Boolean =
        code == 429 || code == 500 || code == 502 || code == 503 || code == 504

    private fun parseFriendlyError(statusCode: Int, rawBody: String): String {
        val apiMessage = runCatching {
            JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("")

        return when (statusCode) {
            400 -> if ("api key" in apiMessage.lowercase()) {
                "کلید API وارد شده نامعتبر است."
            } else {
                "درخواست نامعتبر (400): ${apiMessage.ifBlank { "لطفاً کلید را بررسی کنید." }}"
            }
            401, 403 -> "کلید API مجوز دسترسی ندارد یا غیرفعال شده است ($statusCode)."
            404 -> "مدل انتخابی در دسترس نیست (404): ${apiMessage.ifBlank { "لطفاً دوباره تست اتصال بزنید." }}"
            429 -> "سهمیه رایگان کلید API تکمیل شده یا تعداد درخواست‌ها زیاد است (429)."
            500, 502, 503, 504 -> "سرور جمنای موقتاً شلوغ است ($statusCode). لطفاً چند لحظه بعد دوباره امتحان کنید."
            else -> "خطای سرور ($statusCode): ${apiMessage.ifBlank { "ارتباط ناموفق بود." }}"
        }
    }

    private fun buildPrompt(
        sourceLanguage: LanguageOption,
        targetLanguage: LanguageOption,
        previousContextTail: String,
        dualLanguageOutput: Boolean
    ): String {
        val src = if (sourceLanguage.supportsAuto) "auto" else sourceLanguage.englishName
        val out = if (dualLanguageOutput) {
            "original + ${targetLanguage.englishName}"
        } else {
            "${targetLanguage.englishName} (${targetLanguage.persianName}) only"
        }
        val tail = if (previousContextTail.isNotBlank()) {
            " | Prev(no repeat): \"${previousContextTail.takeLast(70)}\""
        } else {
            ""
        }
        return "Src:$src | Out:$out$tail"
    }
}
