package app.vezuna

import app.vezuna.llm.AiBackendMode
import app.vezuna.llm.ChatGptOAuth
import app.vezuna.llm.CloudAiConfig
import app.vezuna.llm.CloudAiConfigStore
import app.vezuna.llm.CloudHealthLlm
import app.vezuna.llm.CloudHttpResponse
import app.vezuna.llm.CloudModelCatalogFetcher
import app.vezuna.llm.CloudModelInfo
import app.vezuna.llm.CloudModelTier
import app.vezuna.llm.CloudProvider
import app.vezuna.llm.HealthPrompt
import app.vezuna.llm.OAuthCallbackResult
import app.vezuna.llm.OpenAiAuthMethod
import app.vezuna.localization.L10nKey
import app.vezuna.localization.VitaMessageException
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ChatGptOAuthTest {
    @Test
    fun firstTimeAuthRequestUsesDynamicAgentClientAndPkceS256() {
        val req = ChatGptOAuth.createAuthorizationRequest(
            redirectUri = "http://127.0.0.1:43123/callback",
            existingClientId = null,
            existingHostId = null,
            randomToken = { "a".repeat(64) },
        )
        assertTrue(req.authorizeUrl.startsWith("${ChatGptOAuth.AUTHORIZE_ENDPOINT}?"))
        val params = ChatGptOAuth.decodeQueryParams(req.authorizeUrl.substringAfter('?'))
        assertEquals("code", params["response_type"])
        assertEquals(ChatGptOAuth.DYNAMIC_CLIENT_ID, params["client_id"])
        assertEquals("http://127.0.0.1:43123/callback", params["redirect_uri"])
        assertEquals(ChatGptOAuth.SCOPES, params["scope"])
        assertEquals(ChatGptOAuth.API_RESOURCE, params["resource"])
        assertEquals("S256", params["code_challenge_method"])
        assertEquals(ChatGptOAuth.AGENT_NAME_HINT, params["agent_name_hint"])
        assertTrue(params["ext_agent_host_id"].orEmpty().startsWith("urn:uuid:"))
        assertTrue(params["code_challenge"].orEmpty().length >= 43)
    }

    @Test
    fun returningAuthRequestReusesSavedClientIdAndOmitsNameHint() {
        val req = ChatGptOAuth.createAuthorizationRequest(
            redirectUri = "http://127.0.0.1:43123/callback",
            existingClientId = "oaiapp_saved123",
            existingHostId = "urn:uuid:host-1",
            randomToken = { "b".repeat(64) },
        )
        val params = ChatGptOAuth.decodeQueryParams(req.authorizeUrl.substringAfter('?'))
        assertEquals("oaiapp_saved123", params["client_id"])
        assertEquals("urn:uuid:host-1", params["ext_agent_host_id"])
        assertFalse(params.containsKey("agent_name_hint"))
    }

    @Test
    fun parseCallbackValidatesStateAndExtractsIssuedClientId() {
        val ok = ChatGptOAuth.parseCallback(
            "http://127.0.0.1:43123/callback?code=authcode123&state=expected-state&client_id=oaiapp_new999",
            expectedState = "expected-state",
        )
        val success = assertIs<OAuthCallbackResult.Success>(ok)
        assertEquals("authcode123", success.code)
        assertEquals("oaiapp_new999", success.issuedClientId)

        val mismatch = ChatGptOAuth.parseCallback(
            "http://127.0.0.1:43123/callback?code=authcode123&state=wrong-state",
            expectedState = "expected-state",
        )
        val fail = assertIs<OAuthCallbackResult.Failure>(mismatch)
        assertEquals("state_mismatch", fail.error)

        val err = ChatGptOAuth.parseCallback(
            "http://127.0.0.1:43123/callback?error=access_denied&error_description=User+cancelled",
            expectedState = "expected-state",
        )
        val errFail = assertIs<OAuthCallbackResult.Failure>(err)
        assertEquals("access_denied", errFail.error)
        assertEquals("User cancelled", errFail.description)
    }

    @Test
    fun exchangeCodeParsesTokensIdentityAndEnforcesDirectScope() = runTest {
        val req = ChatGptOAuth.createAuthorizationRequest("http://127.0.0.1:43123/callback")
        val payloadB64 = ChatGptOAuth.base64UrlEncode("""{"email":"ana@example.com","name":"Ana Silva"}""".encodeToByteArray())
        val fakeIdToken = "eyJhbGciOiJSUzI1NiJ9.$payloadB64.sig"
        var capturedForm = ""
        val tokens = ChatGptOAuth.exchangeCode(
            request = req,
            code = "code-xyz",
            issuedClientId = "oaiapp_issued",
            postForm = { url, _, body ->
                assertEquals(ChatGptOAuth.TOKEN_ENDPOINT, url)
                capturedForm = body
                CloudHttpResponse(
                    200,
                    """{"access_token":"atk-1","refresh_token":"rtk-1","expires_in":3600,"scope":"openid profile email offline_access resource.invoke chatgpt.tokens.use.direct","id_token":"$fakeIdToken"}""",
                )
            },
            nowEpochSeconds = 1_000L,
        )
        val form = ChatGptOAuth.decodeQueryParams(capturedForm)
        assertEquals("authorization_code", form["grant_type"])
        assertEquals("oaiapp_issued", form["client_id"])
        assertEquals("code-xyz", form["code"])
        assertEquals(req.codeVerifier, form["code_verifier"])
        assertEquals(ChatGptOAuth.API_RESOURCE, form["resource"])

        assertEquals("oaiapp_issued", tokens.clientId)
        assertEquals("atk-1", tokens.accessToken)
        assertEquals("rtk-1", tokens.refreshToken)
        assertEquals(4_600L, tokens.expiresAtEpochSeconds)
        assertEquals("ana@example.com", tokens.accountEmail)
        assertEquals("Ana Silva", tokens.accountName)

        val denied = assertFailsWith<VitaMessageException> {
            ChatGptOAuth.exchangeCode(
                request = req,
                code = "code-xyz",
                issuedClientId = "oaiapp_issued",
                postForm = { _, _, _ ->
                    CloudHttpResponse(200, """{"access_token":"atk-1","scope":"openid profile email"}""")
                },
            )
        }
        assertEquals(L10nKey.CLOUD_AI_CHATGPT_SCOPE_DENIED, denied.userText.key)
    }

    @Test
    fun refreshTokenRotatesCredentialsAndReportsExpiredSession() = runTest {
        val initial = CloudAiConfig(
            mode = AiBackendMode.CLOUD,
            provider = CloudProvider.OPENAI,
            openAiAuthMethod = OpenAiAuthMethod.CHATGPT_OAUTH,
            chatGptClientId = "oaiapp_1",
            chatGptAccessToken = "old-access",
            chatGptRefreshToken = "old-refresh",
            chatGptAccessTokenExpiresAtEpochSeconds = 100L,
        )
        val refreshed = ChatGptOAuth.refreshToken(
            config = initial,
            postForm = { _, _, _ ->
                CloudHttpResponse(200, """{"access_token":"new-access","refresh_token":"new-refresh","expires_in":3600}""")
            },
            nowEpochSeconds = 2_000L,
        )
        assertEquals("new-access", refreshed.chatGptAccessToken)
        assertEquals("new-refresh", refreshed.chatGptRefreshToken)
        assertEquals(5_600L, refreshed.chatGptAccessTokenExpiresAtEpochSeconds)

        val expired = assertFailsWith<VitaMessageException> {
            ChatGptOAuth.refreshToken(
                config = initial,
                postForm = { _, _, _ -> CloudHttpResponse(401, """{"error":"invalid_grant"}""") },
            )
        }
        assertEquals(L10nKey.CLOUD_AI_CHATGPT_SESSION_EXPIRED, expired.userText.key)
    }

    @Test
    fun cloudHealthLlmAutoRefreshesExpiredTokenAndRetriesOn401() = runTest {
        val vault = GenerationalMemoryVault()
        val store = CloudAiConfigStore(vault)
        val initial = CloudAiConfig(
            mode = AiBackendMode.CLOUD,
            provider = CloudProvider.OPENAI,
            openAiAuthMethod = OpenAiAuthMethod.CHATGPT_OAUTH,
            consentAccepted = true,
            chatGptClientId = "oaiapp_1",
            chatGptAccessToken = "stale-token",
            chatGptRefreshToken = "rtk-1",
            chatGptAccessTokenExpiresAtEpochSeconds = 1_000L,
        )
        store.save(initial)
        var refreshCalls = 0
        var lastAuthHeader = ""
        var lastUrl = ""
        var lastAccept = ""
        var lastBody = ""
        val llm = CloudHealthLlm(
            configProvider = { store.state.value },
            configStore = store,
            http = { url, headers, body ->
                lastUrl = url
                lastAuthHeader = headers["Authorization"].orEmpty()
                lastAccept = headers["Accept"].orEmpty()
                lastBody = body
                CloudHttpResponse(
                    200,
                    "data: {\"type\":\"response.output_text.delta\",\"delta\":\"FACTS: \"}\n\n" +
                        "data: {\"type\":\"response.output_text.delta\",\"delta\":\"ok.\"}\n\n" +
                        "data: [DONE]\n",
                )
            },
            refreshOAuth = { cfg ->
                refreshCalls++
                cfg.copy(chatGptAccessToken = "fresh-token", chatGptAccessTokenExpiresAtEpochSeconds = 9_999L)
            },
            nowEpochSeconds = { 1_000L },
        )
        val chunks = llm.generateStream(HealthPrompt("sys", "user")).toList()
        assertEquals(listOf("FACTS: ok."), chunks)
        assertEquals(1, refreshCalls)
        assertEquals("https://api.openai.com/v1/responses", lastUrl)
        assertEquals("Bearer fresh-token", lastAuthHeader)
        assertEquals("text/event-stream, application/json", lastAccept)
        assertTrue("\"instructions\":\"sys\"" in lastBody)
        assertTrue("\"stream\":true" in lastBody)
        assertTrue("\"store\":false" in lastBody)
        assertEquals("fresh-token", store.state.value.chatGptAccessToken)

        // Now verify automatic single retry on 401 even when expiry hasn't passed yet.
        var httpCalls = 0
        val retryLlm = CloudHealthLlm(
            configProvider = { store.state.value },
            configStore = store,
            http = { _, headers, _ ->
                httpCalls++
                lastAuthHeader = headers["Authorization"].orEmpty()
                if (httpCalls == 1) CloudHttpResponse(401, """{"error":"expired"}""")
                else CloudHttpResponse(200, """{"output_text":"Retried ok."}""")
            },
            refreshOAuth = { cfg ->
                refreshCalls++
                cfg.copy(chatGptAccessToken = "retried-token", chatGptAccessTokenExpiresAtEpochSeconds = 19_999L)
            },
            nowEpochSeconds = { 2_000L },
        )
        assertEquals(listOf("Retried ok."), retryLlm.generateStream(HealthPrompt("sys", "user")).toList())
        assertEquals(2, httpCalls)
        assertEquals(2, refreshCalls)
        assertEquals("Bearer retried-token", lastAuthHeader)
    }

    @Test
    fun responsesApiEndpointAndParserSupportSseCompletedAndNestedOutputJson() {
        val oauthConfig = CloudAiConfig(
            provider = CloudProvider.OPENAI,
            openAiAuthMethod = OpenAiAuthMethod.CHATGPT_OAUTH,
        )
        val apiKeyConfig = CloudAiConfig(
            provider = CloudProvider.OPENAI,
            openAiAuthMethod = OpenAiAuthMethod.API_KEY,
        )
        assertEquals("https://api.openai.com/v1/responses", oauthConfig.activeEndpointUrl)
        assertEquals("https://api.openai.com/v1/chat/completions", apiKeyConfig.activeEndpointUrl)

        val llm = CloudHealthLlm(configProvider = { oauthConfig })
        val fromCompleted = llm.parseOpenAiResponsesResponse(
            "data: {\"type\":\"response.completed\",\"response\":{\"output\":[{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"Completed text.\"}]}]}}\n\ndata: [DONE]\n",
        )
        assertEquals("Completed text.", fromCompleted)

        val fromNestedJson = llm.parseOpenAiResponsesResponse(
            """{"output":[{"type":"message","content":[{"type":"output_text","text":"Part A "},{"type":"output_text","text":"Part B"}]}]}""",
        )
        assertEquals("Part A Part B", fromNestedJson)
    }

    @Test
    fun cloudHealthLlmAutoDiscoversEligibleModelOnModelNotFoundAndPersistsIt() = runTest {
        val vault = GenerationalMemoryVault()
        val store = CloudAiConfigStore(vault)
        store.save(
            CloudAiConfig(
                mode = AiBackendMode.CLOUD,
                provider = CloudProvider.OPENAI,
                openAiAuthMethod = OpenAiAuthMethod.CHATGPT_OAUTH,
                openaiModel = "gpt-4.1-mini",
                consentAccepted = true,
                chatGptClientId = "oaiapp_1",
                chatGptAccessToken = "valid-token",
                chatGptRefreshToken = "rtk-1",
                chatGptAccessTokenExpiresAtEpochSeconds = 99_999L,
            ),
        )
        var calls = 0
        var retryBody = ""
        val llm = CloudHealthLlm(
            configProvider = { store.state.value },
            configStore = store,
            http = { _, _, body ->
                calls++
                if (calls == 1) {
                    CloudHttpResponse(400, """{"error":{"code":"model_not_found","type":"invalid_request_error"}}""")
                } else {
                    retryBody = body
                    CloudHttpResponse(
                        200,
                        "data: {\"type\":\"response.output_text.delta\",\"delta\":\"FACTS: Sleep looks steady.\"}\n\ndata: [DONE]\n",
                    )
                }
            },
            fetchModels = {
                listOf(
                    CloudModelInfo("gpt-5-mini", "gpt-5-mini", CloudModelTier.FAST),
                    CloudModelInfo("gpt-5", "gpt-5", CloudModelTier.BALANCED),
                )
            },
            nowEpochSeconds = { 1_000L },
        )
        val chunks = llm.generateStream(HealthPrompt("sys", "user")).toList()
        assertEquals(listOf("FACTS: Sleep looks steady."), chunks)
        assertEquals(2, calls)
        assertTrue("\"model\":\"gpt-5-mini\"" in retryBody)
        assertEquals("gpt-5-mini", store.state.value.openaiModel)
    }

    @Test
    fun fetchModelsForConfigRefreshesOAuthTokenAndParsesChatGptSlugsAndPrimaryModelUpdate() = runTest {
        val vault = GenerationalMemoryVault()
        val store = CloudAiConfigStore(vault)
        val expired = CloudAiConfig(
            mode = AiBackendMode.CLOUD,
            provider = CloudProvider.OPENAI,
            openAiAuthMethod = OpenAiAuthMethod.CHATGPT_OAUTH,
            consentAccepted = true,
            chatGptClientId = "oaiapp_1",
            chatGptAccessToken = "stale",
            chatGptRefreshToken = "rtk-1",
            chatGptAccessTokenExpiresAtEpochSeconds = 1_000L,
        )
        store.save(expired)
        var refreshCount = 0
        var authUsed = ""
        val (updatedConfig, models) = CloudModelCatalogFetcher.fetchModelsForConfig(
            config = expired,
            configStore = store,
            httpGet = { _, headers ->
                authUsed = headers["Authorization"].orEmpty()
                CloudHttpResponse(
                    200,
                    """{"models":[{"slug":"gpt-5-mini","visibility":"list"},{"slug":"internal-hidden","visibility":"hide"},{"slug":"gpt-5.4","visibility":"list"}]}""",
                )
            },
            refreshOAuth = { cfg ->
                refreshCount++
                cfg.copy(chatGptAccessToken = "fresh-atk", chatGptAccessTokenExpiresAtEpochSeconds = 9_999L)
            },
            nowEpochSeconds = { 1_000L },
        )
        assertEquals(1, refreshCount)
        assertEquals("Bearer fresh-atk", authUsed)
        assertEquals("fresh-atk", updatedConfig.chatGptAccessToken)
        assertEquals(listOf("gpt-5.4", "gpt-5-mini"), models.map { it.id })

        val chosen = updatedConfig.withPrimaryModel("gpt-5.4")
        assertEquals("gpt-5.4", chosen.openaiModel)
        assertEquals("gpt-5.4", chosen.modelForTask(chosen.activeTask))
    }

    @Test
    fun signedOutChatGptClearsTokensButPreservesClientAndHostId() = runTest {
        val vault = GenerationalMemoryVault()
        val store = CloudAiConfigStore(vault)
        val config = CloudAiConfig(
            mode = AiBackendMode.CLOUD,
            provider = CloudProvider.OPENAI,
            openAiAuthMethod = OpenAiAuthMethod.CHATGPT_OAUTH,
            consentAccepted = true,
            chatGptClientId = "oaiapp_keep",
            chatGptHostId = "urn:uuid:keep-host",
            chatGptAccessToken = "secret-atk",
            chatGptRefreshToken = "secret-rtk",
            chatGptAccountEmail = "ana@example.com",
        )
        store.save(config)
        val reloaded = CloudAiConfigStore(vault).load()
        assertEquals("secret-atk", reloaded.chatGptAccessToken)
        assertTrue(reloaded.isChatGptSignedIn)

        val signedOut = reloaded.signedOutChatGpt()
        assertFalse(signedOut.isChatGptSignedIn)
        assertEquals("", signedOut.chatGptAccessToken)
        assertEquals("", signedOut.chatGptRefreshToken)
        assertEquals("", signedOut.chatGptAccountEmail)
        assertEquals("oaiapp_keep", signedOut.chatGptClientId)
        assertEquals("urn:uuid:keep-host", signedOut.chatGptHostId)
        assertEquals(AiBackendMode.LOCAL, signedOut.mode)
    }
}
