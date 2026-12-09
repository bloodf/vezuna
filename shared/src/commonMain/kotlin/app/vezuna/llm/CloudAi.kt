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

    val isReadyForCloud: Boolean
        get() = mode == AiBackendMode.CLOUD &&
            consentAccepted &&
            hasRequiredCredentials &&
            activeModel.isNotBlank() &&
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
        val model = config.activeModel
        if (model.isBlank()) failMessage(L10nKey.CLOUD_AI_NOT_CONFIGURED)
        val apiKey = config.activeApiKey
        if (!config.hasRequiredCredentials) failMessage(L10nKey.CLOUD_AI_KEY_REQUIRED)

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
