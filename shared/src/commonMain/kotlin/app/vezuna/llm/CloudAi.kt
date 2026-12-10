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
    val customEndpointUrl: String = "",
    val customApiKey: String = "",
    val customModel: String = "",
    val consentAccepted: Boolean = false,
    val activeTask: AiTaskType = AiTaskType.QUICK_CHAT,
    val taskModels: Map<String, String> = emptyMap(),
) {
    val activeApiKey: String
        get() = when (provider) {
            CloudProvider.ANTHROPIC -> anthropicApiKey.trim()
            CloudProvider.OPENAI -> openaiApiKey.trim()
            CloudProvider.CUSTOM -> customApiKey.trim()
        }

    val activeModel: String
        get() = when (provider) {
            CloudProvider.ANTHROPIC -> anthropicModel.trim().ifEmpty { CloudProvider.ANTHROPIC.defaultModel }
            CloudProvider.OPENAI -> openaiModel.trim().ifEmpty { CloudProvider.OPENAI.defaultModel }
            CloudProvider.CUSTOM -> customModel.trim()
        }

    val activeEndpointUrl: String
        get() = when (provider) {
            CloudProvider.ANTHROPIC -> CloudProvider.ANTHROPIC.defaultEndpointUrl
            CloudProvider.OPENAI -> CloudProvider.OPENAI.defaultEndpointUrl
            CloudProvider.CUSTOM -> customEndpointUrl.trim()
        }

    val hasRequiredCredentials: Boolean
        get() = when (provider) {
            CloudProvider.ANTHROPIC -> anthropicApiKey.isNotBlank()
            CloudProvider.OPENAI -> openaiApiKey.isNotBlank()
            CloudProvider.CUSTOM -> true // Local Ollama/LM Studio endpoints may not require an API key.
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
        customApiKey = "",
        mode = AiBackendMode.LOCAL,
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
) : LocalLlm {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun load(modelPath: String, settings: LlmGenerationSettings) = Unit
    override suspend fun unload() = Unit

    override suspend fun generate(prompt: String): String =
        failMessage(L10nKey.PROMPT_UNSUPPORTED)

    override fun generateStream(prompt: HealthPrompt): Flow<String> = flow {
        val config = configProvider()
        if (!config.consentAccepted) failMessage(L10nKey.CLOUD_AI_CONSENT_REQUIRED)
        val endpoint = config.activeEndpointUrl
        if (!isAllowedCloudEndpoint(endpoint)) failMessage(L10nKey.CLOUD_AI_INVALID_ENDPOINT)
        val model = config.modelForTask(config.activeTask)
        if (model.isBlank()) failMessage(L10nKey.CLOUD_AI_NOT_CONFIGURED)
        val apiKey = config.activeApiKey
        if (!config.hasRequiredCredentials) failMessage(L10nKey.CLOUD_AI_KEY_REQUIRED)
        if (!isSafeHeaderValue(apiKey)) failMessage(L10nKey.CLOUD_AI_AUTH_FAILED)

        val (headers, payload) = when (config.provider) {
            CloudProvider.ANTHROPIC -> mapOf(
                "x-api-key" to apiKey,
                "anthropic-version" to ANTHROPIC_VERSION,
            ) to buildAnthropicRequest(model, prompt)
            CloudProvider.OPENAI, CloudProvider.CUSTOM -> buildMap {
                if (apiKey.isNotEmpty()) put("Authorization", "Bearer $apiKey")
            } to buildOpenAiRequest(model, prompt)
        }

        val response = try {
            http(endpoint, headers, payload)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            failMessage(L10nKey.CLOUD_AI_REQUEST_FAILED)
        }

        if (response.statusCode !in 200..299) {
            when (response.statusCode) {
                401, 403 -> failMessage(L10nKey.CLOUD_AI_AUTH_FAILED)
                429 -> failMessage(L10nKey.CLOUD_AI_RATE_LIMITED)
                else -> failMessage(L10nKey.CLOUD_AI_REQUEST_FAILED)
            }
        }

        val answer = when (config.provider) {
            CloudProvider.ANTHROPIC -> parseAnthropicResponse(response.body)
            CloudProvider.OPENAI, CloudProvider.CUSTOM -> parseOpenAiResponse(response.body)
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
            CloudProvider.OPENAI, CloudProvider.CUSTOM -> buildMap {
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
            json.parseToJsonElement(body).jsonObject["data"]?.jsonArray
        }.getOrNull() ?: failMessage(L10nKey.CLOUD_AI_FETCH_MODELS_FAILED)

        val seen = LinkedHashSet<String>()
        val result = mutableListOf<CloudModelInfo>()
        for (item in data) {
            val obj = item as? JsonObject ?: continue
            val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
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

private fun isSafeHeaderValue(value: String): Boolean = value.none { it.code < 0x20 || it.code == 0x7F }
