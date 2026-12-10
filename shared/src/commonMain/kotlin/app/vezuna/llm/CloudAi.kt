package app.vezuna.llm

import app.vezuna.localization.L10nKey
import app.vezuna.localization.failMessage
import app.vezuna.security.CipherEnvelopeCodec
import app.vezuna.security.SecureVault
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

@Serializable
enum class AiBackendMode { LOCAL, CLOUD }

@Serializable
enum class OpenAiAuthMethod { API_KEY, CHATGPT_OAUTH }

@Serializable
enum class AiTaskType { QUICK_CHAT, LAB_ANALYSIS, DOCUMENT_SUMMARY }

enum class CloudModelTier { FAST, BALANCED, REASONING }

data class CloudModelInfo(
    val id: String,
    val displayName: String,
    val tier: CloudModelTier,
)

@Serializable
enum class CloudProvider(
    val displayName: String,
    val defaultEndpointUrl: String,
    val defaultModel: String,
    val presetModels: List<String>,
) {
    ANTHROPIC(
        displayName = "Anthropic",
        defaultEndpointUrl = "https://api.anthropic.com/v1/messages",
        defaultModel = "claude-sonnet-4-6",
        presetModels = listOf("claude-sonnet-4-6", "claude-haiku-4-5", "claude-opus-4-6"),
    ),
    OPENAI(
        displayName = "OpenAI",
        defaultEndpointUrl = "https://api.openai.com/v1/chat/completions",
        defaultModel = "gpt-4.1-mini",
        presetModels = listOf("gpt-4.1-mini", "gpt-4.1", "gpt-4o-mini", "o4-mini"),
    ),
    GEMINI(
        displayName = "Google Gemini",
        defaultEndpointUrl = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
        defaultModel = "gemini-2.5-flash",
        presetModels = listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.5-flash-lite"),
    ),
    CUSTOM(
        displayName = "Custom API",
        defaultEndpointUrl = "",
        defaultModel = "",
        presetModels = emptyList(),
    ),
}

/**
 * User-supplied BYOK cloud AI settings, stored encrypted inside [SecureVault] and never
 * included in backups, exports, or logs.
 */
@Serializable
data class CloudAiConfig(
    val mode: AiBackendMode = AiBackendMode.LOCAL,
    val provider: CloudProvider = CloudProvider.ANTHROPIC,
    val anthropicApiKey: String = "",
    val anthropicModel: String = CloudProvider.ANTHROPIC.defaultModel,
    val openaiApiKey: String = "",
    val openaiModel: String = CloudProvider.OPENAI.defaultModel,
    val geminiApiKey: String = "",
    val geminiModel: String = CloudProvider.GEMINI.defaultModel,
    val customEndpointUrl: String = "",
    val customApiKey: String = "",
    val customModel: String = "",
    val consentAccepted: Boolean = false,
    val activeTask: AiTaskType = AiTaskType.QUICK_CHAT,
    val taskModels: Map<String, String> = emptyMap(),
    val openAiAuthMethod: OpenAiAuthMethod = OpenAiAuthMethod.API_KEY,
    val chatGptClientId: String = "",
    val chatGptHostId: String = "",
    val chatGptAccessToken: String = "",
    val chatGptRefreshToken: String = "",
    val chatGptAccessTokenExpiresAtEpochSeconds: Long = 0L,
    val chatGptAccountEmail: String = "",
    val chatGptAccountName: String = "",
    val chatGptGrantedScopes: String = "",
) {
    val isChatGptSignedIn: Boolean
        get() = chatGptAccessToken.isNotBlank() || chatGptRefreshToken.isNotBlank()

    val isUsingChatGptOAuth: Boolean
        get() = provider == CloudProvider.OPENAI && openAiAuthMethod == OpenAiAuthMethod.CHATGPT_OAUTH

    val activeApiKey: String
        get() = when {
            isUsingChatGptOAuth -> chatGptAccessToken.trim()
            provider == CloudProvider.ANTHROPIC -> anthropicApiKey.trim()
            provider == CloudProvider.OPENAI -> openaiApiKey.trim()
            provider == CloudProvider.GEMINI -> geminiApiKey.trim()
            else -> customApiKey.trim()
        }

    val activeModel: String
        get() = when (provider) {
            CloudProvider.ANTHROPIC -> anthropicModel.trim().ifEmpty { CloudProvider.ANTHROPIC.defaultModel }
            CloudProvider.OPENAI -> openaiModel.trim().ifEmpty { CloudProvider.OPENAI.defaultModel }
            CloudProvider.GEMINI -> geminiModel.trim().ifEmpty { CloudProvider.GEMINI.defaultModel }
            CloudProvider.CUSTOM -> customModel.trim()
        }

    val activeEndpointUrl: String
        get() = when (provider) {
            CloudProvider.ANTHROPIC -> CloudProvider.ANTHROPIC.defaultEndpointUrl
            CloudProvider.OPENAI -> if (isUsingChatGptOAuth) OPENAI_RESPONSES_ENDPOINT else CloudProvider.OPENAI.defaultEndpointUrl
            CloudProvider.GEMINI -> CloudProvider.GEMINI.defaultEndpointUrl
            CloudProvider.CUSTOM -> customEndpointUrl.trim()
        }

    val hasRequiredCredentials: Boolean
        get() = when {
            isUsingChatGptOAuth -> isChatGptSignedIn
            provider == CloudProvider.ANTHROPIC -> anthropicApiKey.isNotBlank()
            provider == CloudProvider.OPENAI -> openaiApiKey.isNotBlank()
            provider == CloudProvider.GEMINI -> geminiApiKey.isNotBlank()
            else -> true // Local Ollama/LM Studio endpoints may not require an API key.
        }

    fun taskKey(task: AiTaskType, forProvider: CloudProvider = provider): String = "${forProvider.name}:${task.name}"

    fun modelForTask(task: AiTaskType = activeTask): String =
        taskModels[taskKey(task)]?.trim()?.ifEmpty { null } ?: activeModel

    fun withTaskModel(task: AiTaskType, modelId: String): CloudAiConfig {
        val cleaned = modelId.trim()
        val updatedMap = taskModels.toMutableMap().apply {
            if (cleaned.isEmpty()) remove(taskKey(task)) else put(taskKey(task), cleaned)
        }
        return copy(taskModels = updatedMap)
    }

    fun withPrimaryModel(modelId: String): CloudAiConfig {
        val cleaned = modelId.trim()
        if (cleaned.isEmpty()) return this
        val withPrimary = when (provider) {
            CloudProvider.ANTHROPIC -> copy(anthropicModel = cleaned)
            CloudProvider.OPENAI -> copy(openaiModel = cleaned)
            CloudProvider.GEMINI -> copy(geminiModel = cleaned)
            CloudProvider.CUSTOM -> copy(customModel = cleaned)
        }
        return withPrimary.withTaskModel(activeTask, cleaned)
    }

    fun withAutoAssignedTasks(models: List<CloudModelInfo>): CloudAiConfig {
        if (models.isEmpty()) return this
        val fast = models.firstOrNull { it.tier == CloudModelTier.FAST } ?: models.first()
        val deep = models.firstOrNull { it.tier == CloudModelTier.REASONING }
            ?: models.firstOrNull { it.tier == CloudModelTier.BALANCED }
            ?: models.first()
        val balanced = models.firstOrNull { it.tier == CloudModelTier.BALANCED }
            ?: models.firstOrNull { it.tier == CloudModelTier.REASONING }
            ?: models.first()
        val updated = withTaskModel(AiTaskType.QUICK_CHAT, fast.id)
            .withTaskModel(AiTaskType.LAB_ANALYSIS, deep.id)
            .withTaskModel(AiTaskType.DOCUMENT_SUMMARY, balanced.id)
        return when (provider) {
            CloudProvider.ANTHROPIC -> if (anthropicModel.isBlank()) updated.copy(anthropicModel = balanced.id) else updated
            CloudProvider.OPENAI -> if (openaiModel.isBlank()) updated.copy(openaiModel = balanced.id) else updated
            CloudProvider.GEMINI -> if (geminiModel.isBlank()) updated.copy(geminiModel = balanced.id) else updated
            CloudProvider.CUSTOM -> if (customModel.isBlank()) updated.copy(customModel = balanced.id) else updated
        }
    }

    val isReadyForCloud: Boolean
        get() = mode == AiBackendMode.CLOUD &&
            consentAccepted &&
            hasRequiredCredentials &&
            modelForTask(activeTask).isNotBlank() &&
            isAllowedCloudEndpoint(activeEndpointUrl)

    fun maskedKey(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.length <= 8) return "••••••••"
        return trimmed.take(6) + "••••" + trimmed.takeLast(4)
    }

    fun clearedKeys(): CloudAiConfig = copy(
        anthropicApiKey = "",
        openaiApiKey = "",
        geminiApiKey = "",
        customApiKey = "",
        chatGptAccessToken = "",
        chatGptRefreshToken = "",
        chatGptAccessTokenExpiresAtEpochSeconds = 0L,
        chatGptAccountEmail = "",
        chatGptAccountName = "",
        chatGptGrantedScopes = "",
        mode = AiBackendMode.LOCAL,
    )

    /** Signs out of ChatGPT while keeping [chatGptHostId] and [chatGptClientId] for reuse on future sign-in. */
    fun signedOutChatGpt(): CloudAiConfig = copy(
        chatGptAccessToken = "",
        chatGptRefreshToken = "",
        chatGptAccessTokenExpiresAtEpochSeconds = 0L,
        chatGptAccountEmail = "",
        chatGptAccountName = "",
        chatGptGrantedScopes = "",
        mode = if (isUsingChatGptOAuth) AiBackendMode.LOCAL else mode,
    )
}

/** Persists [CloudAiConfig] encrypted inside Vezuna's [SecureVault] (Keystore / Keychain). */
class CloudAiConfigStore(private val vault: SecureVault) {
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutableState = MutableStateFlow(CloudAiConfig())
    val state: StateFlow<CloudAiConfig> = mutableState.asStateFlow()

    suspend fun load(): CloudAiConfig = mutex.withLock {
        val raw = runCatching { vault.read(VAULT_KEY) }.getOrNull() ?: return@withLock mutableState.value
        val decoded = runCatching {
            val envelope = CipherEnvelopeCodec.decode(raw)
            val plain = vault.decrypt(envelope)
            json.decodeFromString(CloudAiConfig.serializer(), plain.decodeToString())
        }.getOrElse { CloudAiConfig() }
        mutableState.value = decoded
        decoded
    }

    suspend fun save(config: CloudAiConfig) = mutex.withLock {
        val encoded = json.encodeToString(CloudAiConfig.serializer(), config).encodeToByteArray()
        val envelope = vault.encrypt(encoded, AAD)
        vault.write(VAULT_KEY, CipherEnvelopeCodec.encode(envelope))
        mutableState.value = config
    }

    suspend fun clearKeys() {
        save(mutableState.value.clearedKeys())
    }

    companion object {
        internal const val VAULT_KEY = "vezuna-cloud-ai-config-v1"
        private val AAD = "Vezuna cloud ai config v1".encodeToByteArray()
    }
}

/**
 * BYOK cloud LLM implementation supporting Anthropic Messages API and OpenAI-compatible
 * Chat Completions APIs. Never logs or echoes API keys in errors.
 */
class CloudHealthLlm(
    private val configProvider: () -> CloudAiConfig,
    private val http: suspend (String, Map<String, String>, String) -> CloudHttpResponse = { u, h, b -> postCloudJson(u, h, b) },
    private val configStore: CloudAiConfigStore? = null,
    private val refreshOAuth: (suspend (CloudAiConfig) -> CloudAiConfig)? = null,
    private val nowEpochSeconds: () -> Long = { app.vezuna.platform.currentInstant().epochSeconds },
    private val onDiagnostic: (String) -> Unit = {},
    private val fetchModels: suspend (CloudAiConfig) -> List<CloudModelInfo> = { cfg ->
        CloudModelCatalogFetcher.fetchModels(cfg.provider, cfg.activeApiKey, cfg.customEndpointUrl)
    },
) : LocalLlm {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun load(modelPath: String, settings: LlmGenerationSettings) = Unit
    override suspend fun unload() = Unit

    override suspend fun generate(prompt: String): String =
        failMessage(L10nKey.PROMPT_UNSUPPORTED)

    override fun generateStream(prompt: HealthPrompt): Flow<String> = flow {
        var config = configProvider()
        if (!config.consentAccepted) failMessage(L10nKey.CLOUD_AI_CONSENT_REQUIRED)
        val endpoint = config.activeEndpointUrl
        if (!isAllowedCloudEndpoint(endpoint)) failMessage(L10nKey.CLOUD_AI_INVALID_ENDPOINT)
        var activeModel = config.modelForTask(config.activeTask)
        if (activeModel.isBlank()) failMessage(L10nKey.CLOUD_AI_NOT_CONFIGURED)
        if (!config.hasRequiredCredentials) failMessage(L10nKey.CLOUD_AI_KEY_REQUIRED)

        val doRefresh: suspend (CloudAiConfig) -> CloudAiConfig = refreshOAuth ?: { cfg ->
            ChatGptOAuth.refreshToken(cfg, onDiagnostic = onDiagnostic)
        }
        var refreshedThisAttempt = false
        if (config.isUsingChatGptOAuth && config.chatGptRefreshToken.isNotBlank()) {
            val needsRefresh = config.chatGptAccessToken.isBlank() ||
                (config.chatGptAccessTokenExpiresAtEpochSeconds > 0L && nowEpochSeconds() >= config.chatGptAccessTokenExpiresAtEpochSeconds - 60L)
            if (needsRefresh) {
                config = doRefresh(config)
                configStore?.save(config)
                refreshedThisAttempt = true
            }
        }

        suspend fun executeRequest(current: CloudAiConfig, modelId: String): CloudHttpResponse {
            val apiKey = current.activeApiKey
            if (!isSafeHeaderValue(apiKey)) failMessage(L10nKey.CLOUD_AI_AUTH_FAILED)
            val (headers, payload) = when {
                current.isUsingChatGptOAuth -> mapOf(
                    "Authorization" to "Bearer $apiKey",
                    "Accept" to "text/event-stream, application/json",
                ) to buildOpenAiResponsesRequest(modelId, prompt)
                current.provider == CloudProvider.ANTHROPIC -> mapOf(
                    "x-api-key" to apiKey,
                    "anthropic-version" to ANTHROPIC_VERSION,
                ) to buildAnthropicRequest(modelId, prompt)
                else -> buildMap {
                    if (apiKey.isNotEmpty()) put("Authorization", "Bearer $apiKey")
                } to buildOpenAiRequest(modelId, prompt)
            }
            return try {
                http(endpoint, headers, payload)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (err: Throwable) {
                onDiagnostic("cloud_network_error=${err::class.simpleName} provider=${current.provider.name} oauth=${current.isUsingChatGptOAuth}")
                failMessage(L10nKey.CLOUD_AI_REQUEST_FAILED)
            }
        }

        var response = executeRequest(config, activeModel)
        if (response.statusCode == 401 && config.isUsingChatGptOAuth && !refreshedThisAttempt && config.chatGptRefreshToken.isNotBlank()) {
            config = doRefresh(config)
            configStore?.save(config)
            response = executeRequest(config, activeModel)
        }

        if (response.statusCode in listOf(400, 404) && config.isUsingChatGptOAuth) {
            val (errCode, _, _) = extractSanitizedErrorMeta(response.body)
            if (errCode == "model_not_found" || errCode == "subscription_sharing_unsupported_capability") {
                val discovered = runCatching { fetchModels(config) }.getOrNull().orEmpty()
                val chosen = CloudModelCatalogFetcher.pickPreferredChatGptModel(discovered, excludeModel = activeModel)
                onDiagnostic("oauth_model_fallback failed=$activeModel discovered=${discovered.size} chosen=${chosen?.id ?: "none"}")
                if (chosen != null) {
                    activeModel = chosen.id
                    config = config.copy(openaiModel = chosen.id).withAutoAssignedTasks(discovered)
                    configStore?.save(config)
                    response = executeRequest(config, activeModel)
                }
            }
        }

        if (response.statusCode !in 200..299) {
            val (errCode, errType, errParam) = extractSanitizedErrorMeta(response.body)
            onDiagnostic("cloud_http=${response.statusCode} provider=${config.provider.name} oauth=${config.isUsingChatGptOAuth} model=$activeModel code=$errCode type=$errType param=$errParam")
            when (response.statusCode) {
                401, 403 -> failMessage(if (config.isUsingChatGptOAuth) L10nKey.CLOUD_AI_CHATGPT_SESSION_EXPIRED else L10nKey.CLOUD_AI_AUTH_FAILED)
                429 -> failMessage(L10nKey.CLOUD_AI_RATE_LIMITED)
                else -> failMessage(L10nKey.CLOUD_AI_REQUEST_FAILED)
            }
        }

        val answer = when {
            config.isUsingChatGptOAuth -> parseOpenAiResponsesResponse(response.body)
            config.provider == CloudProvider.ANTHROPIC -> parseAnthropicResponse(response.body)
            else -> parseOpenAiResponse(response.body)
        }
        if (answer.isNullOrBlank()) failMessage(L10nKey.EMPTY_MODEL_ANSWER)
        emit(answer.trim())
    }

    internal fun buildAnthropicRequest(model: String, prompt: HealthPrompt, maxTokens: Int = 1024): String =
        buildJsonObject {
            put("model", model)
            put("max_tokens", maxTokens)
            put("system", prompt.system)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", prompt.userData)
                })
            })
        }.toString()

    internal fun buildOpenAiRequest(model: String, prompt: HealthPrompt, maxTokens: Int = 1024): String =
        buildJsonObject {
            put("model", model)
            put("max_tokens", maxTokens)
            put("temperature", 0.2)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", prompt.system)
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", prompt.userData)
                })
            })
        }.toString()

    internal fun buildOpenAiResponsesRequest(model: String, prompt: HealthPrompt): String =
        buildJsonObject {
            put("model", model)
            put("instructions", prompt.system)
            put("input", buildJsonArray {
                add(buildJsonObject {
                    put("type", "message")
                    put("role", "user")
                    put("content", buildJsonArray {
                        add(buildJsonObject {
                            put("type", "input_text")
                            put("text", prompt.userData)
                        })
                    })
                })
            })
            put("stream", true)
            put("store", false)
        }.toString()

    internal fun parseOpenAiResponsesResponse(body: String): String? {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return null
        if (!trimmed.startsWith("{")) {
            val deltas = StringBuilder()
            var completedResponse: JsonObject? = null
            for (rawLine in trimmed.split('\n')) {
                val line = rawLine.trimEnd('\r').trim()
                if (!line.startsWith("data:")) continue
                val payload = line.removePrefix("data:").trim()
                if (payload.isEmpty() || payload == "[DONE]") continue
                val event = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: continue
                when (event["type"]?.jsonPrimitive?.contentOrNull) {
                    "response.output_text.delta" -> {
                        event["delta"]?.jsonPrimitive?.contentOrNull?.let(deltas::append)
                    }
                    "response.completed" -> {
                        completedResponse = event["response"]?.jsonObject
                    }
                }
            }
            val streamed = deltas.toString().trim()
            if (streamed.isNotEmpty()) return streamed
            if (completedResponse != null) return extractTextFromResponsesObject(completedResponse)
            return null
        }
        val root = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return null
        return extractTextFromResponsesObject(root)
    }

    private fun extractTextFromResponsesObject(root: JsonObject): String? {
        root["output_text"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val output = root["output"]?.jsonArray ?: return null
        val collected = StringBuilder()
        for (item in output) {
            val obj = item as? JsonObject ?: continue
            val content = obj["content"]?.jsonArray ?: continue
            for (part in content) {
                val partObj = part as? JsonObject ?: continue
                val partType = partObj["type"]?.jsonPrimitive?.contentOrNull
                if (partType == "output_text" || partType == "text") {
                    partObj["text"]?.jsonPrimitive?.contentOrNull?.let(collected::append)
                }
            }
        }
        return collected.toString().trim().ifEmpty { null }
    }

    private fun extractSanitizedErrorMeta(body: String): Triple<String, String, String> = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        val err = root["error"] as? JsonObject
        val code = err?.get("code")?.jsonPrimitive?.contentOrNull
            ?: root["error"]?.jsonPrimitive?.contentOrNull
            ?: "unknown"
        val type = err?.get("type")?.jsonPrimitive?.contentOrNull ?: "unknown"
        val param = err?.get("param")?.jsonPrimitive?.contentOrNull ?: "none"
        Triple(code, type, param)
    }.getOrElse { Triple("unknown", "unknown", "none") }

    internal fun parseAnthropicResponse(body: String): String? = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        val content = root["content"]?.jsonArray ?: return null
        content.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            if (obj["type"]?.jsonPrimitive?.contentOrNull == "text") obj["text"]?.jsonPrimitive?.contentOrNull else null
        }.joinToString("").ifBlank { null }
    }.getOrNull()

    internal fun parseOpenAiResponse(body: String): String? = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        val choices = root["choices"]?.jsonArray ?: return null
        val first = choices.firstOrNull()?.jsonObject ?: return null
        first["message"]?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull?.ifBlank { null }
    }.getOrNull()

    private companion object {
        const val ANTHROPIC_VERSION = "2023-06-01"
    }
}

/** Fetches available chat models directly from Anthropic, OpenAI, or OpenAI-compatible APIs. */
object CloudModelCatalogFetcher {
    private val json = Json { ignoreUnknownKeys = true }
    private const val ANTHROPIC_VERSION = "2023-06-01"
    private val NON_CHAT_MARKERS = listOf(
        "whisper", "tts", "dall-e", "embedding", "moderation", "realtime",
        "audio", "transcribe", "sora", "babbage", "davinci", "computer-use", "image",
    )

    fun modelsEndpointFor(provider: CloudProvider, customEndpointUrl: String = ""): String = when (provider) {
        CloudProvider.ANTHROPIC -> "https://api.anthropic.com/v1/models"
        CloudProvider.OPENAI -> "https://api.openai.com/v1/models"
        CloudProvider.GEMINI -> "https://generativelanguage.googleapis.com/v1beta/openai/models"
        CloudProvider.CUSTOM -> {
            val trimmed = customEndpointUrl.trim().trimEnd('/')
            if (trimmed.isEmpty()) {
                ""
            } else if (trimmed.endsWith("/models", ignoreCase = true)) {
                trimmed
            } else {
                val base = listOf("/chat/completions", "/completions", "/responses", "/messages")
                    .firstOrNull { trimmed.endsWith(it, ignoreCase = true) }
                    ?.let { suffix -> trimmed.dropLast(suffix.length) }
                    ?: trimmed
                "$base/models"
            }
        }
    }

    fun classifyTier(modelId: String): CloudModelTier {
        val lower = modelId.lowercase()
        val fastTokens = listOf("haiku", "mini", "nano", "flash", "lite", "small", "instant", "fast", "0.5b", "1b", "2b", "3b")
        val deepTokens = listOf("opus", "reason", "thinking", "pro", "o1", "o3", "o4", "-r1")
        return when {
            fastTokens.any { lower.contains(it) } -> CloudModelTier.FAST
            deepTokens.any { lower.contains(it) } -> CloudModelTier.REASONING
            else -> CloudModelTier.BALANCED
        }
    }

    fun presetModelsFor(provider: CloudProvider): List<CloudModelInfo> =
        provider.presetModels.map { id -> CloudModelInfo(id = id, displayName = id, tier = classifyTier(id)) }

    fun pickPreferredChatGptModel(models: List<CloudModelInfo>, excludeModel: String? = null): CloudModelInfo? {
        if (models.isEmpty()) return null
        val candidates = if (excludeModel != null) {
            models.filterNot { it.id.equals(excludeModel, ignoreCase = true) }.ifEmpty { models }
        } else {
            models
        }
        val preferredPrefixes = listOf(
            "gpt-5-mini",
            "gpt-5.4-mini",
            "gpt-5.2-mini",
            "gpt-5",
            "gpt-5.4",
            "gpt-4o-mini",
            "gpt-4o",
        )
        for (prefix in preferredPrefixes) {
            candidates.firstOrNull { it.id.equals(prefix, ignoreCase = true) }?.let { return it }
            candidates.firstOrNull { it.id.startsWith(prefix, ignoreCase = true) }?.let { return it }
        }
        return candidates.firstOrNull { it.tier == CloudModelTier.BALANCED }
            ?: candidates.firstOrNull { it.tier == CloudModelTier.FAST }
            ?: candidates.firstOrNull()
    }

    suspend fun fetchModelsForConfig(
        config: CloudAiConfig,
        configStore: CloudAiConfigStore? = null,
        httpGet: suspend (String, Map<String, String>) -> CloudHttpResponse = { u, h -> getCloudJson(u, h) },
        refreshOAuth: suspend (CloudAiConfig) -> CloudAiConfig = { ChatGptOAuth.refreshToken(it) },
        nowEpochSeconds: () -> Long = { app.vezuna.platform.currentInstant().epochSeconds },
    ): Pair<CloudAiConfig, List<CloudModelInfo>> {
        var active = config
        var refreshed = false
        if (active.isUsingChatGptOAuth && active.chatGptRefreshToken.isNotBlank()) {
            val needsRefresh = active.chatGptAccessToken.isBlank() ||
                (active.chatGptAccessTokenExpiresAtEpochSeconds > 0L && nowEpochSeconds() >= active.chatGptAccessTokenExpiresAtEpochSeconds - 60L)
            if (needsRefresh) {
                active = refreshOAuth(active)
                configStore?.save(active)
                refreshed = true
            }
        }
        return try {
            val models = fetchModels(active.provider, active.activeApiKey, active.customEndpointUrl, httpGet)
            active to models
        } catch (err: app.vezuna.localization.VitaMessageException) {
            if (err.userText.key == L10nKey.CLOUD_AI_AUTH_FAILED &&
                active.isUsingChatGptOAuth &&
                !refreshed &&
                active.chatGptRefreshToken.isNotBlank()
            ) {
                active = refreshOAuth(active)
                configStore?.save(active)
                val models = fetchModels(active.provider, active.activeApiKey, active.customEndpointUrl, httpGet)
                active to models
            } else {
                throw err
            }
        }
    }

    suspend fun fetchModels(
        provider: CloudProvider,
        apiKey: String,
        customEndpointUrl: String = "",
        httpGet: suspend (String, Map<String, String>) -> CloudHttpResponse = { u, h -> getCloudJson(u, h) },
    ): List<CloudModelInfo> {
        val endpoint = modelsEndpointFor(provider, customEndpointUrl)
        if (!isAllowedCloudEndpoint(endpoint)) failMessage(L10nKey.CLOUD_AI_INVALID_ENDPOINT)
        val trimmedKey = apiKey.trim()
        if (provider != CloudProvider.CUSTOM && trimmedKey.isEmpty()) failMessage(L10nKey.CLOUD_AI_KEY_REQUIRED)
        if (!isSafeHeaderValue(trimmedKey)) failMessage(L10nKey.CLOUD_AI_AUTH_FAILED)

        val headers = when (provider) {
            CloudProvider.ANTHROPIC -> mapOf(
                "x-api-key" to trimmedKey,
                "anthropic-version" to ANTHROPIC_VERSION,
            )
            CloudProvider.OPENAI, CloudProvider.GEMINI, CloudProvider.CUSTOM -> buildMap {
                if (trimmedKey.isNotEmpty()) put("Authorization", "Bearer $trimmedKey")
            }
        }

        val response = try {
            httpGet(endpoint, headers)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            failMessage(L10nKey.CLOUD_AI_FETCH_MODELS_FAILED)
        }

        if (response.statusCode !in 200..299) {
            when (response.statusCode) {
                401, 403 -> failMessage(L10nKey.CLOUD_AI_AUTH_FAILED)
                429 -> failMessage(L10nKey.CLOUD_AI_RATE_LIMITED)
                else -> failMessage(L10nKey.CLOUD_AI_FETCH_MODELS_FAILED)
            }
        }

        return parseModelsResponse(provider, response.body)
    }

    internal fun parseModelsResponse(provider: CloudProvider, body: String): List<CloudModelInfo> {
        val data = runCatching {
            val root = json.parseToJsonElement(body).jsonObject
            root["data"]?.jsonArray ?: root["models"]?.jsonArray
        }.getOrNull() ?: failMessage(L10nKey.CLOUD_AI_FETCH_MODELS_FAILED)

        val seen = LinkedHashSet<String>()
        val result = mutableListOf<CloudModelInfo>()
        for (item in data) {
            val obj = item as? JsonObject ?: continue
            val visibility = obj["visibility"]?.jsonPrimitive?.contentOrNull?.trim()
            if (visibility != null && visibility != "list") continue
            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                ?: obj["slug"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (id.isEmpty() || !seen.add(id)) continue
            if (provider == CloudProvider.OPENAI) {
                val lower = id.lowercase()
                if (NON_CHAT_MARKERS.any { lower.contains(it) }) continue
            }
            val display = obj["display_name"]?.jsonPrimitive?.contentOrNull?.trim()?.ifEmpty { id } ?: id
            result += CloudModelInfo(id = id, displayName = display, tier = classifyTier(id))
        }
        return result.sortedWith(compareBy<CloudModelInfo>({ tierSortOrder(it.tier) }, { it.displayName.lowercase() }))
    }

    private fun tierSortOrder(tier: CloudModelTier): Int = when (tier) {
        CloudModelTier.BALANCED -> 0
        CloudModelTier.REASONING -> 1
        CloudModelTier.FAST -> 2
    }
}

internal const val OPENAI_RESPONSES_ENDPOINT = "https://api.openai.com/v1/responses"

private fun isSafeHeaderValue(value: String): Boolean = value.none { it.code < 0x20 || it.code == 0x7F }
