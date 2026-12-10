package app.vezuna

import app.vezuna.llm.AiBackendMode
import app.vezuna.llm.AiTaskType
import app.vezuna.llm.CloudAiConfig
import app.vezuna.llm.CloudAiConfigStore
import app.vezuna.llm.CloudHealthLlm
import app.vezuna.llm.CloudHttpResponse
import app.vezuna.llm.CloudModelCatalogFetcher
import app.vezuna.llm.CloudModelInfo
import app.vezuna.llm.CloudModelTier
import app.vezuna.llm.CloudProvider
import app.vezuna.llm.HealthPrompt
import app.vezuna.llm.ModelCatalog
import app.vezuna.llm.ModelPlatform
import app.vezuna.llm.isAllowedCloudEndpoint
import app.vezuna.localization.L10nKey
import app.vezuna.localization.VitaMessageException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class CloudAiAndMultiModelTest {
    private val samplePrompt = HealthPrompt(
        system = "You are Vezuna.",
        userData = "HbA1c is 5.4%",
    )

    @Test
    fun cloudEndpointValidationEnforcesHttpsOrLoopbackOnly() {
        assertTrue(isAllowedCloudEndpoint("https://api.anthropic.com/v1/messages"))
        assertTrue(isAllowedCloudEndpoint("https://api.openai.com/v1/chat/completions"))
        assertTrue(isAllowedCloudEndpoint("https://openrouter.ai/api/v1/chat/completions"))
        assertTrue(isAllowedCloudEndpoint("http://localhost:11434/v1/chat/completions"))
        assertTrue(isAllowedCloudEndpoint("http://127.0.0.1:1234/v1/chat/completions"))
        assertTrue(isAllowedCloudEndpoint("http://[::1]:8080/v1/chat/completions"))

        assertFalse(isAllowedCloudEndpoint(""))
        assertFalse(isAllowedCloudEndpoint("   "))
        assertFalse(isAllowedCloudEndpoint("http://api.openai.com/v1/chat/completions"))
        assertFalse(isAllowedCloudEndpoint("http://192.0.2.10:8080/v1/chat/completions"))
        assertFalse(isAllowedCloudEndpoint("ftp://api.openai.com/v1/chat/completions"))
        assertFalse(isAllowedCloudEndpoint("https://api.openai.com/v1/chat\ncompletions"))
        assertFalse(isAllowedCloudEndpoint("https://"))
        // Security regression checks: userinfo, backslash, fragment, bad port, and subdomain spoofing bypasses.
        assertFalse(isAllowedCloudEndpoint("http://localhost:80@evil.com/v1/chat/completions"))
        assertFalse(isAllowedCloudEndpoint("http://[::1]@evil.com/v1/chat/completions"))
        assertFalse(isAllowedCloudEndpoint("https://user:pass@api.openai.com/v1/chat/completions"))
        assertFalse(isAllowedCloudEndpoint("http://localhost\\@evil.com/v1/chat/completions"))
        assertFalse(isAllowedCloudEndpoint("http://localhost#evil.com"))
        assertFalse(isAllowedCloudEndpoint("http://localhost:99999/v1/chat/completions"))
        assertFalse(isAllowedCloudEndpoint("http://127.0.0.1.evil.com/v1/chat/completions"))
    }

    @Test
    fun cloudAiRejectsCrlfHeaderInjectionInApiKey() = runTest {
        val injectedKey = "sk-ant-valid\r\nX-Injected: evil"
        val llm = CloudHealthLlm(
            configProvider = {
                CloudAiConfig(
                    mode = AiBackendMode.CLOUD,
                    provider = CloudProvider.ANTHROPIC,
                    anthropicApiKey = injectedKey,
                    consentAccepted = true,
                )
            },
            http = { _, _, _ -> error("must not call network") },
        )
        val chatErr = assertFailsWith<VitaMessageException> { llm.generateStream(samplePrompt).toList() }
        assertEquals(L10nKey.CLOUD_AI_AUTH_FAILED, chatErr.userText.key)
        assertFalse((chatErr.message ?: "").contains("X-Injected"))

        val fetchErr = assertFailsWith<VitaMessageException> {
            CloudModelCatalogFetcher.fetchModels(
                provider = CloudProvider.OPENAI,
                apiKey = injectedKey,
                httpGet = { _, _ -> error("must not call network") },
            )
        }
        assertEquals(L10nKey.CLOUD_AI_AUTH_FAILED, fetchErr.userText.key)
        assertFalse((fetchErr.message ?: "").contains("X-Injected"))
    }

    @Test
    fun cloudAiConfigStoreRoundTripsEncryptedAndClearsKeys() = runTest {
        val vault = GenerationalMemoryVault()
        val store = CloudAiConfigStore(vault)
        val secret = "sk-ant-api03-test-secret-key-987654"
        val saved = CloudAiConfig(
            mode = AiBackendMode.CLOUD,
            provider = CloudProvider.ANTHROPIC,
            anthropicApiKey = secret,
            anthropicModel = "claude-sonnet-4-6",
            openaiApiKey = "sk-openai-test-key-123456",
            customEndpointUrl = "http://localhost:11434/v1/chat/completions",
            customApiKey = "custom-token-abc",
            customModel = "llama3.2",
            consentAccepted = true,
        )
        store.save(saved)
        assertTrue(saved.isReadyForCloud)
        assertEquals("sk-ant••••7654", saved.maskedKey(secret))
        assertEquals("••••••••", saved.maskedKey("short"))
        assertEquals("", saved.maskedKey("  "))

        // Reload in a fresh store backed by the same encrypted vault.
        val reloaded = CloudAiConfigStore(vault).load()
        assertEquals(saved, reloaded)

        // Raw vault bytes must not contain the plaintext key.
        val rawVaultBytes = vault.read(CloudAiConfigStore.VAULT_KEY)!!
        assertFalse(rawVaultBytes.decodeToString().contains(secret))

        // Clearing keys wipes all credentials and reverts mode to LOCAL.
        store.clearKeys()
        val afterClear = CloudAiConfigStore(vault).load()
        assertEquals(AiBackendMode.LOCAL, afterClear.mode)
        assertEquals("", afterClear.anthropicApiKey)
        assertEquals("", afterClear.openaiApiKey)
        assertEquals("", afterClear.customApiKey)
        assertFalse(afterClear.isReadyForCloud)
    }

    @Test
    fun cloudHealthLlmEnforcesConsentEndpointAndCredentials() = runTest {
        val noConsent = CloudHealthLlm(
            configProvider = {
                CloudAiConfig(
                    mode = AiBackendMode.CLOUD,
                    provider = CloudProvider.ANTHROPIC,
                    anthropicApiKey = "sk-ant-test",
                    consentAccepted = false,
                )
            },
            http = { _, _, _ -> error("must not call network") },
        )
        assertEquals(
            L10nKey.CLOUD_AI_CONSENT_REQUIRED,
            assertFailsWith<VitaMessageException> { noConsent.generateStream(samplePrompt).toList() }.userText.key,
        )

        val badEndpoint = CloudHealthLlm(
            configProvider = {
                CloudAiConfig(
                    mode = AiBackendMode.CLOUD,
                    provider = CloudProvider.CUSTOM,
                    customEndpointUrl = "http://example.com/v1/chat/completions",
                    customModel = "local-model",
                    consentAccepted = true,
                )
            },
            http = { _, _, _ -> error("must not call network") },
        )
        assertEquals(
            L10nKey.CLOUD_AI_INVALID_ENDPOINT,
            assertFailsWith<VitaMessageException> { badEndpoint.generateStream(samplePrompt).toList() }.userText.key,
        )

        val missingKey = CloudHealthLlm(
            configProvider = {
                CloudAiConfig(
                    mode = AiBackendMode.CLOUD,
                    provider = CloudProvider.OPENAI,
                    openaiApiKey = "   ",
                    consentAccepted = true,
                )
            },
            http = { _, _, _ -> error("must not call network") },
        )
        assertEquals(
            L10nKey.CLOUD_AI_KEY_REQUIRED,
            assertFailsWith<VitaMessageException> { missingKey.generateStream(samplePrompt).toList() }.userText.key,
        )
    }

    @Test
    fun cloudHealthLlmFormatsAndParsesAnthropicAndOpenAiRequests() = runTest {
        var capturedUrl = ""
        var capturedHeaders = emptyMap<String, String>()
        var capturedBody = ""

        val anthropicLlm = CloudHealthLlm(
            configProvider = {
                CloudAiConfig(
                    mode = AiBackendMode.CLOUD,
                    provider = CloudProvider.ANTHROPIC,
                    anthropicApiKey = "sk-ant-test-key",
                    anthropicModel = "claude-sonnet-4-6",
                    consentAccepted = true,
                )
            },
            http = { url, headers, body ->
                capturedUrl = url
                capturedHeaders = headers
                capturedBody = body
                CloudHttpResponse(
                    statusCode = 200,
                    body = """{"content":[{"type":"text","text":"HbA1c 5.4% is within typical reference range."}]}""",
                )
            },
        )
        val anthropicReply = anthropicLlm.generateStream(samplePrompt).toList().joinToString("")
        assertEquals("HbA1c 5.4% is within typical reference range.", anthropicReply)
        assertEquals("https://api.anthropic.com/v1/messages", capturedUrl)
        assertEquals("sk-ant-test-key", capturedHeaders["x-api-key"])
        assertEquals("2023-06-01", capturedHeaders["anthropic-version"])
        val anthropicJson = Json.parseToJsonElement(capturedBody).jsonObject
        assertEquals("claude-sonnet-4-6", anthropicJson["model"]?.jsonPrimitive?.content)
        assertEquals("You are Vezuna.", anthropicJson["system"]?.jsonPrimitive?.content)

        val openaiLlm = CloudHealthLlm(
            configProvider = {
                CloudAiConfig(
                    mode = AiBackendMode.CLOUD,
                    provider = CloudProvider.OPENAI,
                    openaiApiKey = "sk-openai-test-key",
                    openaiModel = "gpt-4.1-mini",
                    consentAccepted = true,
                )
            },
            http = { url, headers, body ->
                capturedUrl = url
                capturedHeaders = headers
                capturedBody = body
                CloudHttpResponse(
                    statusCode = 200,
                    body = """{"choices":[{"message":{"role":"assistant","content":"Your HbA1c is 5.4%."}}]}""",
                )
            },
        )
        val openaiReply = openaiLlm.generateStream(samplePrompt).toList().joinToString("")
        assertEquals("Your HbA1c is 5.4%.", openaiReply)
        assertEquals("https://api.openai.com/v1/chat/completions", capturedUrl)
        assertEquals("Bearer sk-openai-test-key", capturedHeaders["Authorization"])
        val openaiJson = Json.parseToJsonElement(capturedBody).jsonObject
        assertEquals("gpt-4.1-mini", openaiJson["model"]?.jsonPrimitive?.content)
        assertEquals(2, openaiJson["messages"]?.jsonArray?.size)

        // Custom localhost endpoint without API key omits Authorization header.
        val customLlm = CloudHealthLlm(
            configProvider = {
                CloudAiConfig(
                    mode = AiBackendMode.CLOUD,
                    provider = CloudProvider.CUSTOM,
                    customEndpointUrl = "http://localhost:11434/v1/chat/completions",
                    customModel = "gemma4:e2b",
                    consentAccepted = true,
                )
            },
            http = { _, headers, _ ->
                capturedHeaders = headers
                CloudHttpResponse(200, """{"choices":[{"message":{"content":"Local server ok."}}]}""")
            },
        )
        assertEquals("Local server ok.", customLlm.generateStream(samplePrompt).toList().joinToString(""))
        assertFalse(capturedHeaders.containsKey("Authorization"))
    }

    @Test
    fun cloudHealthLlmMapsHttpErrorsWithoutLeakingApiKey() = runTest {
        val secret = "sk-ant-super-secret-value-999"
        for ((status, expectedKey) in listOf(
            401 to L10nKey.CLOUD_AI_AUTH_FAILED,
            403 to L10nKey.CLOUD_AI_AUTH_FAILED,
            429 to L10nKey.CLOUD_AI_RATE_LIMITED,
            500 to L10nKey.CLOUD_AI_REQUEST_FAILED,
        )) {
            val llm = CloudHealthLlm(
                configProvider = {
                    CloudAiConfig(
                        mode = AiBackendMode.CLOUD,
                        provider = CloudProvider.ANTHROPIC,
                        anthropicApiKey = secret,
                        consentAccepted = true,
                    )
                },
                http = { _, _, _ -> CloudHttpResponse(status, """{"error":"$secret"}""") },
            )
            val err = assertFailsWith<VitaMessageException> { llm.generateStream(samplePrompt).toList() }
            assertEquals(expectedKey, err.userText.key)
            assertFalse((err.message ?: "").contains(secret))
        }
    }

    @Test
    fun modelCatalogAcceptsHttpsDownloadPacksForBothPlatforms() {
        val raw = """
            [
              {
                "modelId": "gemma-4-e2b-it-q4_0",
                "displayName": "Gemma 4 E2B",
                "fileName": "gemma-4-E2B-it-Q4_0.gguf",
                "androidAssetPackId": null,
                "iosAssetPackId": null,
                "sizeBytes": 2841481184,
                "minimumRamBytes": 8000000000,
                "maximumContextLength": 4096,
                "sha256": "8e30dff3ac4c8434c49a7036fa15564bdbb6044e42bf04550bf1a096ad7e6a52",
                "downloadUrl": "https://huggingface.co/ggml-org/gemma-4-E2B-it-GGUF/resolve/2a8538c2e2d4/gemma-4-E2B-it-Q4_0.gguf",
                "licenseLabel": "Apache-2.0"
              }
            ]
        """.trimIndent()
        val catalog = ModelCatalog.fromJson(raw)
        assertEquals(1, catalog.forPlatform(ModelPlatform.ANDROID).packs.size)
        assertEquals(1, catalog.forPlatform(ModelPlatform.IOS).packs.size)
        assertEquals("Apache-2.0", catalog.packs.single().licenseLabel)
    }

    @Test
    fun cloudModelFetcherDerivesEndpointsForAllProviders() {
        assertEquals("https://api.anthropic.com/v1/models", CloudModelCatalogFetcher.modelsEndpointFor(CloudProvider.ANTHROPIC))
        assertEquals("https://api.openai.com/v1/models", CloudModelCatalogFetcher.modelsEndpointFor(CloudProvider.OPENAI))
        assertEquals(
            "https://openrouter.ai/api/v1/models",
            CloudModelCatalogFetcher.modelsEndpointFor(CloudProvider.CUSTOM, "https://openrouter.ai/api/v1/chat/completions"),
        )
        assertEquals(
            "http://localhost:11434/v1/models",
            CloudModelCatalogFetcher.modelsEndpointFor(CloudProvider.CUSTOM, "http://localhost:11434/v1/chat/completions/"),
        )
        assertEquals(
            "https://example.com/v1/models",
            CloudModelCatalogFetcher.modelsEndpointFor(CloudProvider.CUSTOM, "https://example.com/v1/models"),
        )
        assertEquals(
            "https://example.com/v1/models",
            CloudModelCatalogFetcher.modelsEndpointFor(CloudProvider.CUSTOM, "https://example.com/v1"),
        )
        assertEquals("", CloudModelCatalogFetcher.modelsEndpointFor(CloudProvider.CUSTOM, "   "))
    }

    @Test
    fun cloudModelFetcherParsesAnthropicAndFiltersOpenAiNonChatModels() = runTest {
        var capturedUrl = ""
        var capturedHeaders = emptyMap<String, String>()

        val anthropicModels = CloudModelCatalogFetcher.fetchModels(
            provider = CloudProvider.ANTHROPIC,
            apiKey = "sk-ant-fetch-test",
            httpGet = { url, headers ->
                capturedUrl = url
                capturedHeaders = headers
                CloudHttpResponse(
                    statusCode = 200,
                    body = """{"data":[
                        {"id":"claude-haiku-4-5","display_name":"Claude Haiku 4.5"},
                        {"id":"claude-sonnet-4-6","display_name":"Claude Sonnet 4.6"},
                        {"id":"claude-opus-4-6","display_name":"Claude Opus 4.6"},
                        {"id":"claude-sonnet-4-6","display_name":"Duplicate"}
                    ]}""",
                )
            },
        )
        assertEquals("https://api.anthropic.com/v1/models", capturedUrl)
        assertEquals("sk-ant-fetch-test", capturedHeaders["x-api-key"])
        assertEquals("2023-06-01", capturedHeaders["anthropic-version"])
        assertEquals(3, anthropicModels.size)
        assertEquals(CloudModelTier.BALANCED, anthropicModels.first { it.id == "claude-sonnet-4-6" }.tier)
        assertEquals(CloudModelTier.REASONING, anthropicModels.first { it.id == "claude-opus-4-6" }.tier)
        assertEquals(CloudModelTier.FAST, anthropicModels.first { it.id == "claude-haiku-4-5" }.tier)

        val openaiModels = CloudModelCatalogFetcher.fetchModels(
            provider = CloudProvider.OPENAI,
            apiKey = "sk-openai-fetch-test",
            httpGet = { url, headers ->
                capturedUrl = url
                capturedHeaders = headers
                CloudHttpResponse(
                    statusCode = 200,
                    body = """{"data":[
                        {"id":"gpt-4.1-mini"},
                        {"id":"gpt-4.1"},
                        {"id":"o4-mini"},
                        {"id":"o3"},
                        {"id":"whisper-1"},
                        {"id":"tts-1-hd"},
                        {"id":"dall-e-3"},
                        {"id":"text-embedding-3-large"}
                    ]}""",
                )
            },
        )
        assertEquals("https://api.openai.com/v1/models", capturedUrl)
        assertEquals("Bearer sk-openai-fetch-test", capturedHeaders["Authorization"])
        assertEquals(setOf("gpt-4.1-mini", "gpt-4.1", "o4-mini", "o3"), openaiModels.map { it.id }.toSet())
        assertEquals(CloudModelTier.REASONING, openaiModels.first { it.id == "o3" }.tier)
        assertEquals(CloudModelTier.FAST, openaiModels.first { it.id == "gpt-4.1-mini" }.tier)
    }

    @Test
    fun cloudModelFetcherMapsErrorsWithoutLeakingApiKey() = runTest {
        val secret = "sk-ant-fetch-secret-999"
        for ((status, expected) in listOf(
            401 to L10nKey.CLOUD_AI_AUTH_FAILED,
            403 to L10nKey.CLOUD_AI_AUTH_FAILED,
            429 to L10nKey.CLOUD_AI_RATE_LIMITED,
            500 to L10nKey.CLOUD_AI_FETCH_MODELS_FAILED,
        )) {
            val err = assertFailsWith<VitaMessageException> {
                CloudModelCatalogFetcher.fetchModels(
                    provider = CloudProvider.ANTHROPIC,
                    apiKey = secret,
                    httpGet = { _, _ -> CloudHttpResponse(status, """{"error":"$secret"}""") },
                )
            }
            assertEquals(expected, err.userText.key)
            assertFalse((err.message ?: "").contains(secret))
        }
    }

    @Test
    fun cloudAiConfigAutoAssignsAndRoutesPerTaskModelByProvider() = runTest {
        val fetched = listOf(
            CloudModelInfo("claude-sonnet-4-6", "Claude Sonnet 4.6", CloudModelTier.BALANCED),
            CloudModelInfo("claude-opus-4-6", "Claude Opus 4.6", CloudModelTier.REASONING),
            CloudModelInfo("claude-haiku-4-5", "Claude Haiku 4.5", CloudModelTier.FAST),
        )
        val base = CloudAiConfig(
            mode = AiBackendMode.CLOUD,
            provider = CloudProvider.ANTHROPIC,
            anthropicApiKey = "sk-ant-task-test",
            consentAccepted = true,
        )
        val assigned = base.withAutoAssignedTasks(fetched)
        assertEquals("claude-haiku-4-5", assigned.modelForTask(AiTaskType.QUICK_CHAT))
        assertEquals("claude-opus-4-6", assigned.modelForTask(AiTaskType.LAB_ANALYSIS))
        assertEquals("claude-sonnet-4-6", assigned.modelForTask(AiTaskType.DOCUMENT_SUMMARY))

        // Switching to OpenAI keeps OpenAI's defaults instead of leaking Anthropic model IDs.
        val asOpenAi = assigned.copy(provider = CloudProvider.OPENAI)
        assertEquals(CloudProvider.OPENAI.defaultModel, asOpenAi.modelForTask(AiTaskType.LAB_ANALYSIS))

        // CloudHealthLlm sends the model assigned to activeTask.
        var sentModel = ""
        val llm = CloudHealthLlm(
            configProvider = { assigned.copy(activeTask = AiTaskType.LAB_ANALYSIS) },
            http = { _, _, body ->
                sentModel = Json.parseToJsonElement(body).jsonObject["model"]?.jsonPrimitive?.content.orEmpty()
                CloudHttpResponse(200, """{"content":[{"type":"text","text":"Deep lab review."}]}""")
            },
        )
        assertEquals("Deep lab review.", llm.generateStream(samplePrompt).toList().joinToString(""))
        assertEquals("claude-opus-4-6", sentModel)
    }

    @Test
    fun geminiByokProviderSupportsOpenAiCompatibleChatAndModelFetch() = runTest {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/models",
            CloudModelCatalogFetcher.modelsEndpointFor(CloudProvider.GEMINI),
        )
        val cfg = CloudAiConfig(
            mode = AiBackendMode.CLOUD,
            provider = CloudProvider.GEMINI,
            geminiApiKey = "AIzaSyTestKey1234567890",
            consentAccepted = true,
        )
        assertTrue(cfg.isReadyForCloud)
        assertEquals("gemini-2.5-flash", cfg.activeModel)
        var capturedAuth = ""
        val llm = CloudHealthLlm(
            configProvider = { cfg },
            http = { url, headers, _ ->
                assertEquals(CloudProvider.GEMINI.defaultEndpointUrl, url)
                capturedAuth = headers["Authorization"].orEmpty()
                CloudHttpResponse(200, """{"choices":[{"message":{"content":"FACTS: Gemini ok."}}]}""")
            },
        )
        assertEquals("FACTS: Gemini ok.", llm.generateStream(samplePrompt).toList().joinToString(""))
        assertEquals("Bearer AIzaSyTestKey1234567890", capturedAuth)
        assertEquals("", cfg.clearedKeys().geminiApiKey)
    }
}
