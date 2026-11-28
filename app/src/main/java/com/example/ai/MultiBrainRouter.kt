package com.example.ai

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.example.data.ApiKeyEntity
import com.example.data.BrainProviderEntity
import com.example.data.MayaRepository
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val TAG = "MultiBrainRouter"
private const val COOLDOWN_MS = 45_000L

/**
 * High-Speed Quota-Proof Two-Axis Auto-Rotation AI Router.
 * - True token streaming via Firebase AI Logic generateContentStream() + OpenAI SSE streaming
 * - Fast-Lane ordering (gemini-3.5-flash-lite first for real-time live vision & autonomous steps)
 * - Dedicated 1.5s fast-fail client for localhost proxies (FreeLLMAPI :31415 / Termux Ollama) so dead ports never stall
 * - Isolated per-(provider, model, key) cooldowns with automatic failover
 */
class MultiBrainRouter(private val repository: MayaRepository) {

    private val cloudHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val localHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(1500, TimeUnit.MILLISECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private val cooldownMap = ConcurrentHashMap<String, CooldownRecord>()
    private val discoveredModelsCache = ConcurrentHashMap<String, List<String>>()

    private val _activeCooldowns = MutableStateFlow<List<SlotCooldownInfo>>(emptyList())
    val activeCooldowns: StateFlow<List<SlotCooldownInfo>> = _activeCooldowns.asStateFlow()

    private val _lastActiveRoute = MutableStateFlow("Built-in Gemini AI · gemini-3.8-flash")
    val lastActiveRoute: StateFlow<String> = _lastActiveRoute.asStateFlow()

    private data class CooldownRecord(
        val providerId: String,
        val model: String,
        val keyLabel: String,
        val expiresAtMs: Long,
        val reason: String
    )

    private fun clientFor(url: String): OkHttpClient {
        val isLocal = url.contains("127.0.0.1") || url.contains("localhost") || url.contains("10.0.2.2")
        return if (isLocal) localHttpClient else cloudHttpClient
    }

    fun refreshCooldownSnapshot() {
        val now = System.currentTimeMillis()
        val live = mutableListOf<SlotCooldownInfo>()
        cooldownMap.entries.removeIf { it.value.expiresAtMs <= now }
        cooldownMap.forEach { (slotKey, rec) ->
            val remSec = ((rec.expiresAtMs - now) / 1000L).coerceAtLeast(1L)
            live.add(
                SlotCooldownInfo(
                    slotKey = slotKey,
                    providerId = rec.providerId,
                    model = rec.model,
                    keyLabel = rec.keyLabel,
                    remainingSeconds = remSec,
                    reason = rec.reason
                )
            )
        }
        _activeCooldowns.value = live.sortedByDescending { it.remainingSeconds }
    }

    fun clearAllCooldowns() {
        cooldownMap.clear()
        _activeCooldowns.value = emptyList()
    }

    /**
     * Streaming generation for responsive chat (<1s Time-To-First-Token).
     * Emits incremental partial text via [onToken] while rotating seamlessly across brains on error.
     */
    suspend fun generateStream(
        request: BrainRequest,
        onRouteAttempt: (String) -> Unit = {},
        onToken: (String) -> Unit
    ): BrainResponse = withContext(Dispatchers.IO) {
        val providers = repository.getProvidersOnce()
            .filter { it.isEnabled }
            .sortedBy { it.priorityOrder }

        if (providers.isEmpty()) {
            throw IllegalStateException("No AI brain providers are enabled. Turn ON at least one provider in the Brains tab.")
        }

        val errors = mutableListOf<String>()

        for (provider in providers) {
            val type = runCatching { ProviderType.valueOf(provider.providerType) }.getOrNull() ?: continue
            val keySlots = resolveKeySlots(provider, type)
            if (type.requiresApiKey && keySlots.isEmpty()) {
                errors.add("${provider.displayName}: No enabled API keys")
                continue
            }

            val models = orderModelsForRequest(resolveModelCandidates(provider, type), request.preferFastModel)
            if (models.isEmpty()) continue

            val keysToTry = if (keySlots.isEmpty()) {
                listOf(ApiKeyEntity(id = -1L, providerId = provider.id, label = "Zero-Key", apiKey = ""))
            } else if (provider.autoRotateKeys) {
                keySlots
            } else {
                listOf(keySlots.first())
            }

            val modelsToTry = if (provider.autoRotateModels) models else listOf(models.first())

            for (keySlot in keysToTry) {
                for (modelId in modelsToTry) {
                    val slotKey = "${provider.id}|$modelId|${keySlot.id}"
                    val existingCooldown = cooldownMap[slotKey]
                    if (existingCooldown != null && existingCooldown.expiresAtMs > System.currentTimeMillis()) {
                        continue
                    }

                    val routeLabel = "${provider.displayName} · $modelId"
                    onRouteAttempt(routeLabel)
                    val startMs = System.currentTimeMillis()
                    try {
                        val result = executeStreamingOnSlot(type, provider, keySlot, modelId, request, onToken)
                        val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                        if (keySlot.id > 0L) repository.recordKeySuccess(keySlot.id)
                        repository.updateProviderHealth(
                            providerId = provider.id,
                            latencyMs = latency,
                            healthy = true,
                            message = "Healthy · $modelId (${latency}ms)"
                        )
                        _lastActiveRoute.value = routeLabel
                        refreshCooldownSnapshot()
                        return@withContext result.copy(latencyMs = latency)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: TimeoutCancellationException) {
                        val msg = "Timed out"
                        Log.e(TAG, "Stream slot $slotKey timed out", e)
                        markSlotCooldown(slotKey, provider.id, modelId, keySlot.label, msg)
                        errors.add("${provider.displayName}/$modelId: $msg")
                    } catch (e: Exception) {
                        val msg = e.localizedMessage ?: e.javaClass.simpleName
                        Log.e(TAG, "Stream slot $slotKey failed: $msg", e)
                        if (keySlot.id > 0L) repository.recordKeyError(keySlot.id, msg.take(120))
                        markSlotCooldown(slotKey, provider.id, modelId, keySlot.label, msg.take(80))
                        errors.add("${provider.displayName}/$modelId: ${msg.take(110)}")
                    }
                }
            }
        }

        refreshCooldownSnapshot()
        throw IllegalStateException(
            "All active AI brain slots failed:\n• " + errors.take(4).joinToString("\n• ")
        )
    }

    /**
     * Fast structured/unary generation for Autonomous Control Steps & Live Vision JSON.
     */
    suspend fun generate(request: BrainRequest): BrainResponse = withContext(Dispatchers.IO) {
        val providers = repository.getProvidersOnce()
            .filter { it.isEnabled }
            .sortedBy { it.priorityOrder }

        if (providers.isEmpty()) {
            throw IllegalStateException("No AI brain providers are enabled. Turn ON at least one provider in the Brains tab.")
        }

        val errors = mutableListOf<String>()

        for (provider in providers) {
            val type = runCatching { ProviderType.valueOf(provider.providerType) }.getOrNull() ?: continue
            val keySlots = resolveKeySlots(provider, type)
            if (type.requiresApiKey && keySlots.isEmpty()) {
                errors.add("${provider.displayName}: No enabled API keys")
                continue
            }

            val models = orderModelsForRequest(resolveModelCandidates(provider, type), request.preferFastModel)
            if (models.isEmpty()) continue

            val keysToTry = if (keySlots.isEmpty()) {
                listOf(ApiKeyEntity(id = -1L, providerId = provider.id, label = "Zero-Key", apiKey = ""))
            } else if (provider.autoRotateKeys) {
                keySlots
            } else {
                listOf(keySlots.first())
            }

            val modelsToTry = if (provider.autoRotateModels) models else listOf(models.first())

            for (keySlot in keysToTry) {
                for (modelId in modelsToTry) {
                    val slotKey = "${provider.id}|$modelId|${keySlot.id}"
                    val existingCooldown = cooldownMap[slotKey]
                    if (existingCooldown != null && existingCooldown.expiresAtMs > System.currentTimeMillis()) {
                        continue
                    }

                    val startMs = System.currentTimeMillis()
                    try {
                        val result = executeOnSlot(type, provider, keySlot, modelId, request)
                        val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                        if (keySlot.id > 0L) repository.recordKeySuccess(keySlot.id)
                        repository.updateProviderHealth(
                            providerId = provider.id,
                            latencyMs = latency,
                            healthy = true,
                            message = "Healthy · $modelId (${latency}ms)"
                        )
                        _lastActiveRoute.value = "${provider.displayName} · $modelId"
                        refreshCooldownSnapshot()
                        return@withContext result.copy(latencyMs = latency)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: TimeoutCancellationException) {
                        val msg = "Timed out"
                        Log.e(TAG, "Slot $slotKey timed out", e)
                        markSlotCooldown(slotKey, provider.id, modelId, keySlot.label, msg)
                        errors.add("${provider.displayName}/$modelId: $msg")
                    } catch (e: Exception) {
                        val msg = e.localizedMessage ?: e.javaClass.simpleName
                        Log.e(TAG, "Slot $slotKey failed: $msg", e)
                        if (keySlot.id > 0L) repository.recordKeyError(keySlot.id, msg.take(120))
                        markSlotCooldown(slotKey, provider.id, modelId, keySlot.label, msg.take(80))
                        errors.add("${provider.displayName}/$modelId (${keySlot.label}): ${msg.take(110)}")
                    }
                }
            }
        }

        refreshCooldownSnapshot()
        throw IllegalStateException(
            "All active AI brain slots failed:\n• " + errors.take(4).joinToString("\n• ")
        )
    }

    suspend fun discoverModels(provider: BrainProviderEntity): List<String> = withContext(Dispatchers.IO) {
        val type = runCatching { ProviderType.valueOf(provider.providerType) }.getOrNull()
            ?: return@withContext emptyList()
        if (!type.supportsModelDiscovery) {
            return@withContext parseCsv(provider.modelsCsv)
        }
        val keys = repository.getKeysForProvider(provider.id).filter { it.isEnabled }
        val apiKey = keys.firstOrNull()?.apiKey.orEmpty()
        val base = provider.baseUrl.trimEnd('/')

        val probeUrls = when (type) {
            ProviderType.OLLAMA_CUSTOM -> listOf("$base/api/tags", "$base/v1/models")
            ProviderType.FREELLMAPI -> {
                val root = base.removeSuffix("/v1")
                listOf("$root/v1/models", "$root/models")
            }
            else -> listOf("$base/models")
        }

        val http = clientFor(base)
        for (url in probeUrls) {
            try {
                val reqBuilder = Request.Builder().url(url).get()
                if (apiKey.isNotBlank()) {
                    reqBuilder.addHeader("Authorization", "Bearer $apiKey")
                }
                http.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val body = resp.body?.string().orEmpty()
                    val parsed = extractModelIdsFromJson(body)
                    if (parsed.isNotEmpty()) {
                        discoveredModelsCache[provider.id] = parsed
                        repository.updateProviderHealth(
                            providerId = provider.id,
                            latencyMs = provider.lastLatencyMs,
                            healthy = true,
                            message = "Discovered ${parsed.size} live models",
                            discoveredModelsCsv = parsed.take(12).joinToString(",")
                        )
                        return@withContext parsed
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Model probe failed on $url: ${e.message}")
            }
        }
        parseCsv(provider.modelsCsv)
    }

    suspend fun testProvider(provider: BrainProviderEntity): ProviderTestResult = withContext(Dispatchers.IO) {
        val type = runCatching { ProviderType.valueOf(provider.providerType) }.getOrNull()
            ?: return@withContext ProviderTestResult(provider.id, false, 0L, "", emptyList(), "Unknown provider")

        val keys = repository.getKeysForProvider(provider.id).filter { it.isEnabled }
        if (type.requiresApiKey && keys.isEmpty()) {
            val msg = "Add at least 1 API key to test ${provider.displayName}"
            repository.updateProviderHealth(provider.id, 0L, false, msg)
            return@withContext ProviderTestResult(provider.id, false, 0L, "", emptyList(), msg)
        }

        val discovered = if (type.supportsModelDiscovery) discoverModels(provider) else emptyList()
        val models = (if (discovered.isNotEmpty()) discovered else parseCsv(provider.modelsCsv))
            .filterNot { it.equals("auto", ignoreCase = true) && discovered.isNotEmpty() }
            .ifEmpty { listOf("auto") }

        val testKey = keys.firstOrNull() ?: ApiKeyEntity(id = -1L, providerId = provider.id, label = "Built-in", apiKey = "")
        val testModel = models.first()
        val start = System.currentTimeMillis()
        try {
            val resp = executeOnSlot(
                type = type,
                provider = provider,
                keySlot = testKey,
                modelId = testModel,
                request = BrainRequest(
                    prompt = "Reply with only: ONLINE",
                    systemInstruction = "Health check. Respond briefly.",
                    preferFastModel = true,
                    maxTokens = 24
                )
            )
            val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            val summary = "Online · ${resp.modelUsed} · ${latency}ms"
            repository.updateProviderHealth(
                providerId = provider.id,
                latencyMs = latency,
                healthy = true,
                message = summary,
                discoveredModelsCsv = discovered.takeIf { it.isNotEmpty() }?.take(12)?.joinToString(",")
            )
            ProviderTestResult(
                providerId = provider.id,
                success = true,
                latencyMs = latency,
                activeModel = resp.modelUsed,
                discoveredModels = discovered,
                message = summary
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            val errMsg = (e.localizedMessage ?: "Connection failed").take(140)
            repository.updateProviderHealth(provider.id, latency, false, errMsg)
            ProviderTestResult(
                providerId = provider.id,
                success = false,
                latencyMs = latency,
                activeModel = testModel,
                discoveredModels = discovered,
                message = errMsg
            )
        }
    }

    private suspend fun executeStreamingOnSlot(
        type: ProviderType,
        provider: BrainProviderEntity,
        keySlot: ApiKeyEntity,
        modelId: String,
        request: BrainRequest,
        onToken: (String) -> Unit
    ): BrainResponse {
        return when (type) {
            ProviderType.FIREBASE_AI_LOGIC -> executeFirebaseAiLogicStreaming(provider, modelId, request, onToken)
            ProviderType.FREELLMAPI,
            ProviderType.GROQ,
            ProviderType.OPENROUTER,
            ProviderType.OLLAMA_CUSTOM -> executeOpenAiCompatibleStreaming(type, provider, keySlot, modelId, request, onToken)
            ProviderType.GEMINI_DIRECT -> {
                val resp = executeGeminiDirect(provider, keySlot, modelId, request)
                onToken(resp.text)
                resp
            }
        }
    }

    private suspend fun executeOnSlot(
        type: ProviderType,
        provider: BrainProviderEntity,
        keySlot: ApiKeyEntity,
        modelId: String,
        request: BrainRequest
    ): BrainResponse {
        return when (type) {
            ProviderType.FIREBASE_AI_LOGIC -> executeFirebaseAiLogic(provider, modelId, request)
            ProviderType.GEMINI_DIRECT -> executeGeminiDirect(provider, keySlot, modelId, request)
            ProviderType.FREELLMAPI,
            ProviderType.GROQ,
            ProviderType.OPENROUTER,
            ProviderType.OLLAMA_CUSTOM -> executeOpenAiCompatible(type, provider, keySlot, modelId, request)
        }
    }

    private suspend fun executeFirebaseAiLogicStreaming(
        provider: BrainProviderEntity,
        modelId: String,
        request: BrainRequest,
        onToken: (String) -> Unit
    ): BrainResponse {
        val safeModel = sanitizeGeminiModel(modelId)
        val config = generationConfig {
            temperature = request.temperature
            maxOutputTokens = request.maxTokens
        }
        val model = Firebase.ai.generativeModel(
            modelName = safeModel,
            generationConfig = config,
            systemInstruction = content { text(request.systemInstruction) }
        )

        val scaledBitmap = request.imageBitmap?.let { scaleBitmapForMobile(it, 480) }
        val inputContents = buildFirebaseContents(request, scaledBitmap)

        val accumulated = StringBuilder()
        try {
            withTimeout(45_000L) {
                model.generateContentStream(inputContents).collect { chunk ->
                    val piece = chunk.text.orEmpty()
                    if (piece.isNotEmpty()) {
                        accumulated.append(piece)
                        onToken(accumulated.toString())
                    }
                }
            }
        } finally {
            if (scaledBitmap != null && scaledBitmap !== request.imageBitmap && !scaledBitmap.isRecycled) {
                scaledBitmap.recycle()
            }
        }

        val finalText = accumulated.toString().trim()
        if (finalText.isBlank()) {
            throw IllegalStateException("Firebase AI returned an empty stream.")
        }
        return BrainResponse(
            text = finalText,
            providerType = ProviderType.FIREBASE_AI_LOGIC,
            providerName = provider.displayName,
            modelUsed = safeModel,
            keyLabel = "App Check",
            latencyMs = 0L
        )
    }

    private suspend fun executeFirebaseAiLogic(
        provider: BrainProviderEntity,
        modelId: String,
        request: BrainRequest
    ): BrainResponse {
        val safeModel = sanitizeGeminiModel(modelId)
        val config = generationConfig {
            temperature = request.temperature
            maxOutputTokens = request.maxTokens
            if (request.requireJson) {
                responseMimeType = "application/json"
            }
        }
        val model = Firebase.ai.generativeModel(
            modelName = safeModel,
            generationConfig = config,
            systemInstruction = content { text(request.systemInstruction) }
        )

        val scaledBitmap = request.imageBitmap?.let { scaleBitmapForMobile(it, 480) }
        val inputContents = buildFirebaseContents(request, scaledBitmap)

        val timeoutMs = if (request.preferFastModel) 32_000L else 45_000L
        val response = try {
            withTimeout(timeoutMs) {
                model.generateContent(inputContents)
            }
        } finally {
            if (scaledBitmap != null && scaledBitmap !== request.imageBitmap && !scaledBitmap.isRecycled) {
                scaledBitmap.recycle()
            }
        }

        val text = response.text?.trim()
        if (text.isNullOrBlank()) {
            throw IllegalStateException("Firebase AI returned an empty response.")
        }

        return BrainResponse(
            text = text,
            providerType = ProviderType.FIREBASE_AI_LOGIC,
            providerName = provider.displayName,
            modelUsed = safeModel,
            keyLabel = "App Check",
            latencyMs = 0L
        )
    }

    private fun sanitizeAlternatingHistory(raw: List<Pair<String, String>>): List<Pair<String, String>> {
        val cleaned = mutableListOf<Pair<String, String>>()
        for ((role, msg) in raw.takeLast(8)) {
            val trimmed = msg.trim()
            if (trimmed.isBlank()) continue
            val isUser = role.equals("USER", true)
            // Must start with USER, never with seeded MAYA greeting
            if (cleaned.isEmpty() && !isUser) continue
            val normRole = if (isUser) "user" else "model"
            if (cleaned.isNotEmpty() && cleaned.last().first == normRole) {
                // Merge consecutive same-role messages rather than breaking turn alternation
                val prev = cleaned.removeAt(cleaned.lastIndex)
                cleaned.add(normRole to (prev.second + "\n" + trimmed).take(600))
            } else {
                cleaned.add(normRole to trimmed.take(600))
            }
        }
        // Final turn before the new user prompt MUST be model (otherwise drop trailing user)
        if (cleaned.isNotEmpty() && cleaned.last().first == "user") {
            cleaned.removeAt(cleaned.lastIndex)
        }
        return cleaned
    }

    private fun buildFirebaseContents(
        request: BrainRequest,
        scaledBitmap: Bitmap?
    ): List<com.google.firebase.ai.type.Content> {
        val list = mutableListOf<com.google.firebase.ai.type.Content>()
        for ((role, msg) in sanitizeAlternatingHistory(request.conversationHistory)) {
            list.add(content(role) { text(msg) })
        }
        list.add(
            content("user") {
                if (scaledBitmap != null) {
                    image(scaledBitmap)
                }
                text(request.prompt)
            }
        )
        return list
    }

    private suspend fun executeGeminiDirect(
        provider: BrainProviderEntity,
        keySlot: ApiKeyEntity,
        modelId: String,
        request: BrainRequest
    ): BrainResponse {
        val safeModel = sanitizeGeminiModel(modelId)
        val base = provider.baseUrl.trimEnd('/')
        val url = "$base/models/$safeModel:generateContent?key=${keySlot.apiKey}"

        val contentsArray = JSONArray()
        for ((role, msg) in sanitizeAlternatingHistory(request.conversationHistory)) {
            contentsArray.put(
                JSONObject()
                    .put("role", role)
                    .put("parts", JSONArray().put(JSONObject().put("text", msg)))
            )
        }

        val parts = JSONArray()
        if (request.imageBitmap != null) {
            val b64 = bitmapToBase64Jpeg(request.imageBitmap)
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", b64)
                )
            )
        }
        parts.put(JSONObject().put("text", request.prompt))
        contentsArray.put(JSONObject().put("role", "user").put("parts", parts))

        val genConfig = JSONObject()
            .put("temperature", request.temperature.toDouble())
            .put("maxOutputTokens", request.maxTokens)
        if (request.requireJson) {
            genConfig.put("responseMimeType", "application/json")
        }

        val payload = JSONObject()
            .put(
                "system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", request.systemInstruction)))
            )
            .put("contents", contentsArray)
            .put("generationConfig", genConfig)

        val httpReq = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return withTimeout(35_000L) {
            clientFor(url).newCall(httpReq).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("HTTP ${resp.code}: ${extractErrorMessage(bodyStr)}")
                }
                val json = JSONObject(bodyStr)
                val text = json.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    ?.trim()
                if (text.isNullOrBlank()) {
                    throw IllegalStateException("Empty Gemini Direct response")
                }
                BrainResponse(
                    text = text,
                    providerType = ProviderType.GEMINI_DIRECT,
                    providerName = provider.displayName,
                    modelUsed = safeModel,
                    keyLabel = keySlot.label,
                    latencyMs = 0L
                )
            }
        }
    }

    private suspend fun executeOpenAiCompatible(
        type: ProviderType,
        provider: BrainProviderEntity,
        keySlot: ApiKeyEntity,
        modelId: String,
        request: BrainRequest
    ): BrainResponse {
        val base = provider.baseUrl.trimEnd('/')
        val chatUrl = when {
            base.endsWith("/chat/completions") -> base
            base.endsWith("/v1") -> "$base/chat/completions"
            else -> "$base/v1/chat/completions"
        }

        if (request.imageBitmap != null) {
            try {
                return postOpenAiPayload(
                    url = chatUrl,
                    type = type,
                    provider = provider,
                    keySlot = keySlot,
                    modelId = modelId,
                    request = request,
                    includeImage = true
                )
            } catch (e: VisionRejectedException) {
                Log.w(TAG, "Model $modelId rejected vision payload; falling back to structured UI-tree text")
                return postOpenAiPayload(
                    url = chatUrl,
                    type = type,
                    provider = provider,
                    keySlot = keySlot,
                    modelId = modelId,
                    request = request,
                    includeImage = false
                ).copy(usedVisionFallback = true)
            }
        }

        return postOpenAiPayload(
            url = chatUrl,
            type = type,
            provider = provider,
            keySlot = keySlot,
            modelId = modelId,
            request = request,
            includeImage = false
        )
    }

    private class VisionRejectedException(message: String) : Exception(message)

    private suspend fun executeOpenAiCompatibleStreaming(
        type: ProviderType,
        provider: BrainProviderEntity,
        keySlot: ApiKeyEntity,
        modelId: String,
        request: BrainRequest,
        onToken: (String) -> Unit
    ): BrainResponse {
        val base = provider.baseUrl.trimEnd('/')
        val chatUrl = when {
            base.endsWith("/chat/completions") -> base
            base.endsWith("/v1") -> "$base/chat/completions"
            else -> "$base/v1/chat/completions"
        }

        val includeImage = request.imageBitmap != null
        return try {
            postOpenAiStreamingPayload(chatUrl, type, provider, keySlot, modelId, request, includeImage, onToken)
        } catch (e: VisionRejectedException) {
            Log.w(TAG, "Streaming model $modelId rejected vision payload; falling back to text-only stream")
            postOpenAiStreamingPayload(chatUrl, type, provider, keySlot, modelId, request, false, onToken)
                .copy(usedVisionFallback = true)
        }
    }

    private suspend fun postOpenAiStreamingPayload(
        url: String,
        type: ProviderType,
        provider: BrainProviderEntity,
        keySlot: ApiKeyEntity,
        modelId: String,
        request: BrainRequest,
        includeImage: Boolean,
        onToken: (String) -> Unit
    ): BrainResponse {
        val payload = buildOpenAiPayload(type, modelId, request, includeImage, stream = true)
        val reqBuilder = buildOpenAiHttpRequest(url, type, keySlot, payload)
            .addHeader("Accept", "text/event-stream")

        return withTimeout(40_000L) {
            clientFor(url).newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val bodyStr = resp.body?.string().orEmpty()
                    val err = extractErrorMessage(bodyStr)
                    if (includeImage && (resp.code == 400 || resp.code == 422) &&
                        (err.contains("image", true) || err.contains("vision", true) || err.contains("content", true))
                    ) {
                        throw VisionRejectedException(err)
                    }
                    throw IllegalStateException("HTTP ${resp.code}: $err")
                }

                val contentType = resp.header("Content-Type").orEmpty()
                val body = resp.body ?: throw IllegalStateException("Empty stream body from ${provider.displayName}")

                // Handle proxies that ignore stream=true and return standard JSON
                if (!contentType.contains("event-stream", ignoreCase = true) && contentType.contains("json", ignoreCase = true)) {
                    val jsonStr = body.string()
                    val json = JSONObject(jsonStr)
                    val text = json.optJSONArray("choices")
                        ?.optJSONObject(0)
                        ?.optJSONObject("message")
                        ?.optString("content")
                        ?.trim()
                    if (text.isNullOrBlank()) throw IllegalStateException("Empty completion from ${provider.displayName}")
                    onToken(text)
                    return@use BrainResponse(
                        text = text,
                        providerType = type,
                        providerName = provider.displayName,
                        modelUsed = json.optString("model").ifBlank { modelId },
                        keyLabel = keySlot.label,
                        latencyMs = 0L
                    )
                }

                val source = body.source()
                val accumulated = StringBuilder()
                var actualModel = modelId
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty() || data == "[DONE]") break
                    runCatching {
                        val chunkJson = JSONObject(data)
                        val m = chunkJson.optString("model")
                        if (m.isNotBlank()) actualModel = m
                        val delta = chunkJson.optJSONArray("choices")
                            ?.optJSONObject(0)
                            ?.optJSONObject("delta")
                            ?.optString("content")
                            .orEmpty()
                        if (delta.isNotEmpty()) {
                            accumulated.append(delta)
                            onToken(accumulated.toString())
                        }
                    }
                }

                val finalText = accumulated.toString().trim()
                if (finalText.isBlank()) {
                    throw IllegalStateException("Empty SSE stream from ${provider.displayName}")
                }
                BrainResponse(
                    text = finalText,
                    providerType = type,
                    providerName = provider.displayName,
                    modelUsed = actualModel,
                    keyLabel = keySlot.label,
                    latencyMs = 0L
                )
            }
        }
    }

    private fun buildOpenAiPayload(
        type: ProviderType,
        modelId: String,
        request: BrainRequest,
        includeImage: Boolean,
        stream: Boolean
    ): JSONObject {
        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", request.systemInstruction))

        for ((role, msg) in request.conversationHistory.takeLast(6)) {
            if (msg.isBlank()) continue
            val mappedRole = if (role.equals("USER", true)) "user" else "assistant"
            messages.put(JSONObject().put("role", mappedRole).put("content", msg.take(600)))
        }

        if (includeImage && request.imageBitmap != null) {
            val b64 = bitmapToBase64Jpeg(request.imageBitmap)
            val contentArray = JSONArray()
                .put(JSONObject().put("type", "text").put("text", request.prompt))
                .put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                )
            messages.put(JSONObject().put("role", "user").put("content", contentArray))
        } else {
            messages.put(JSONObject().put("role", "user").put("content", request.prompt))
        }

        val payload = JSONObject()
            .put("model", modelId)
            .put("messages", messages)
            .put("temperature", request.temperature.toDouble())
            .put("max_tokens", request.maxTokens)

        if (stream) {
            payload.put("stream", true)
        }
        if (request.requireJson && !stream && type != ProviderType.OLLAMA_CUSTOM) {
            payload.put("response_format", JSONObject().put("type", "json_object"))
        }
        return payload
    }

    private fun buildOpenAiHttpRequest(
        url: String,
        type: ProviderType,
        keySlot: ApiKeyEntity,
        payload: JSONObject
    ): Request.Builder {
        val reqBuilder = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))

        if (keySlot.apiKey.isNotBlank()) {
            reqBuilder.addHeader("Authorization", "Bearer ${keySlot.apiKey}")
        }
        if (type == ProviderType.OPENROUTER) {
            reqBuilder.addHeader("HTTP-Referer", "https://maya.stark.mobile")
            reqBuilder.addHeader("X-Title", "MAYA Stark Mobile")
        }
        return reqBuilder
    }

    private suspend fun postOpenAiPayload(
        url: String,
        type: ProviderType,
        provider: BrainProviderEntity,
        keySlot: ApiKeyEntity,
        modelId: String,
        request: BrainRequest,
        includeImage: Boolean
    ): BrainResponse {
        val payload = buildOpenAiPayload(type, modelId, request, includeImage, stream = false)
        val reqBuilder = buildOpenAiHttpRequest(url, type, keySlot, payload)

        return withTimeout(35_000L) {
            clientFor(url).newCall(reqBuilder.build()).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = extractErrorMessage(bodyStr)
                    if (includeImage && (resp.code == 400 || resp.code == 422) &&
                        (err.contains("image", true) || err.contains("vision", true) || err.contains("content", true))
                    ) {
                        throw VisionRejectedException(err)
                    }
                    throw IllegalStateException("HTTP ${resp.code}: $err")
                }
                val json = JSONObject(bodyStr)
                val choices = json.optJSONArray("choices")
                val text = choices?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()
                if (text.isNullOrBlank()) {
                    throw IllegalStateException("Empty completion from ${provider.displayName}")
                }
                val actualModel = json.optString("model").ifBlank { modelId }
                BrainResponse(
                    text = text,
                    providerType = type,
                    providerName = provider.displayName,
                    modelUsed = actualModel,
                    keyLabel = keySlot.label,
                    latencyMs = 0L
                )
            }
        }
    }

    private fun sanitizeGeminiModel(modelId: String): String =
        when {
            modelId.startsWith("gemini-3") || modelId.startsWith("gemini-4") -> modelId
            else -> "gemini-3.8-flash"
        }

    private fun orderModelsForRequest(models: List<String>, preferFastModel: Boolean): List<String> {
        if (!preferFastModel || models.size <= 1) return models
        val fast = models.filter {
            it.contains("lite", true) || it.contains("8b", true) || it.contains("instant", true) || it.contains("3b", true)
        }
        val rest = models.filterNot { it in fast }
        return fast + rest
    }

    private suspend fun resolveModelCandidates(
        provider: BrainProviderEntity,
        type: ProviderType
    ): List<String> {
        val configured = parseCsv(provider.modelsCsv)
        if (type == ProviderType.FREELLMAPI && (configured.isEmpty() || configured == listOf("auto"))) {
            val cached = discoveredModelsCache[provider.id]
            if (!cached.isNullOrEmpty()) return cached
            val discovered = discoverModels(provider)
            if (discovered.isNotEmpty()) return discovered
        }
        return configured.ifEmpty { listOf("auto") }
    }

    private suspend fun resolveKeySlots(
        provider: BrainProviderEntity,
        type: ProviderType
    ): List<ApiKeyEntity> {
        if (!type.requiresApiKey) return emptyList()
        return repository.getKeysForProvider(provider.id).filter { it.isEnabled && it.apiKey.isNotBlank() }
    }

    private fun markSlotCooldown(
        slotKey: String,
        providerId: String,
        model: String,
        keyLabel: String,
        reason: String
    ) {
        cooldownMap[slotKey] = CooldownRecord(
            providerId = providerId,
            model = model,
            keyLabel = keyLabel,
            expiresAtMs = System.currentTimeMillis() + COOLDOWN_MS,
            reason = reason
        )
        refreshCooldownSnapshot()
    }

    private fun parseCsv(csv: String): List<String> =
        csv.split(",", "\n")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

    private fun extractModelIdsFromJson(body: String): List<String> {
        val result = mutableListOf<String>()
        runCatching {
            val root = JSONObject(body)
            val dataArr = root.optJSONArray("data") ?: root.optJSONArray("models")
            if (dataArr != null) {
                for (i in 0 until dataArr.length()) {
                    val item = dataArr.opt(i)
                    when (item) {
                        is JSONObject -> {
                            val id = item.optString("id").ifBlank { item.optString("name") }
                            if (id.isNotBlank()) result.add(id)
                        }
                        is String -> if (item.isNotBlank()) result.add(item)
                    }
                }
            }
        }
        return result.distinct()
    }

    private fun extractErrorMessage(body: String): String {
        if (body.isBlank()) return "Empty error response"
        return runCatching {
            val obj = JSONObject(body)
            obj.optJSONObject("error")?.optString("message")
                ?: obj.optString("message")
                ?: body.take(160)
        }.getOrDefault(body.take(160))
    }

    private fun scaleBitmapForMobile(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val longest = maxOf(w, h)
        if (longest <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / longest.toFloat()
        return Bitmap.createScaledBitmap(
            bitmap,
            (w * ratio).toInt().coerceAtLeast(1),
            (h * ratio).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun bitmapToBase64Jpeg(bitmap: Bitmap): String {
        val scaled = scaleBitmapForMobile(bitmap, 480)
        return try {
            val out = ByteArrayOutputStream(32 * 1024)
            scaled.compress(Bitmap.CompressFormat.JPEG, 70, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } finally {
            if (scaled !== bitmap && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
