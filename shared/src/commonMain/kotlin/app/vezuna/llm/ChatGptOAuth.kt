package app.vezuna.llm

import app.vezuna.localization.L10nKey
import app.vezuna.localization.failMessage
import app.vezuna.platform.currentInstant
import app.vezuna.platform.randomId
import app.vezuna.platform.sha256
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** State held in memory while the user completes Sign in with ChatGPT in the system browser. */
data class PendingOAuthRequest(
    val authorizeUrl: String,
    val redirectUri: String,
    val state: String,
    val nonce: String,
    val codeVerifier: String,
    val hostId: String,
    val initialClientId: String?,
)

sealed interface OAuthCallbackResult {
    data class Success(val code: String, val issuedClientId: String?) : OAuthCallbackResult
    data class Failure(val error: String, val description: String? = null) : OAuthCallbackResult
}

data class ChatGptTokenResult(
    val clientId: String,
    val hostId: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSeconds: Long,
    val grantedScopes: String,
    val accountEmail: String,
    val accountName: String,
)

/**
 * OpenAI "Sign in with ChatGPT" (OAuth 2.0 + OIDC + PKCE + Dynamic Client Registration).
 * Allows ChatGPT Plus/Pro users to authenticate directly with OpenAI and use their plan allowance
 * against `https://api.openai.com/v1` without creating or pasting a manual API key.
 * Tokens are persisted exclusively in Vezuna's local encrypted [app.vezuna.security.SecureVault].
 */
object ChatGptOAuth {
    const val AUTHORIZE_ENDPOINT = "https://auth.openai.com/api/accounts/authorize"
    const val TOKEN_ENDPOINT = "https://auth.openai.com/api/accounts/oauth/token"
    const val REVOKE_ENDPOINT = "https://auth.openai.com/api/accounts/oauth/revoke"
    const val DYNAMIC_CLIENT_ID = "dynamic_agent_client"
    const val API_RESOURCE = "https://api.openai.com/v1"
    const val REQUIRED_DIRECT_SCOPE = "chatgpt.tokens.use.direct"
    const val SCOPES = "openid profile email offline_access resource.invoke $REQUIRED_DIRECT_SCOPE"
    const val AGENT_NAME_HINT = "Vezuna"

    private val json = Json { ignoreUnknownKeys = true }

    fun createAuthorizationRequest(
        redirectUri: String,
        existingClientId: String? = null,
        existingHostId: String? = null,
        randomToken: () -> String = ::generateRandomToken,
        sha256Digest: (ByteArray) -> ByteArray = ::sha256,
    ): PendingOAuthRequest {
        val cleanedClientId = existingClientId?.trim()?.takeIf { it.isNotEmpty() && it != DYNAMIC_CLIENT_ID }
        val hostId = existingHostId?.trim()?.takeIf { it.isNotEmpty() } ?: "urn:uuid:${randomId()}"
        val verifier = randomToken()
        val challenge = base64UrlEncode(sha256Digest(verifier.encodeToByteArray()))
        val state = randomToken().take(48)
        val nonce = randomToken().take(48)
        val params = buildList {
            add("response_type" to "code")
            add("client_id" to (cleanedClientId ?: DYNAMIC_CLIENT_ID))
            add("redirect_uri" to redirectUri)
            add("scope" to SCOPES)
            add("resource" to API_RESOURCE)
            add("state" to state)
            add("nonce" to nonce)
            add("code_challenge" to challenge)
            add("code_challenge_method" to "S256")
            add("ext_agent_host_id" to hostId)
            if (cleanedClientId == null) {
                add("agent_name_hint" to AGENT_NAME_HINT)
            }
        }
        val query = encodeFormParams(params)
        return PendingOAuthRequest(
            authorizeUrl = "$AUTHORIZE_ENDPOINT?$query",
            redirectUri = redirectUri,
            state = state,
            nonce = nonce,
            codeVerifier = verifier,
            hostId = hostId,
            initialClientId = cleanedClientId,
        )
    }

    fun parseCallback(callbackUrl: String, expectedState: String): OAuthCallbackResult {
        val query = callbackUrl.substringAfter('?', "").substringBefore('#')
        if (query.isBlank()) return OAuthCallbackResult.Failure("missing_query")
        val params = decodeQueryParams(query)
        val error = params["error"]?.takeIf { it.isNotBlank() }
        if (error != null) {
            return OAuthCallbackResult.Failure(error, params["error_description"])
        }
        val returnedState = params["state"].orEmpty()
        if (expectedState.isBlank() || returnedState != expectedState) {
            return OAuthCallbackResult.Failure("state_mismatch")
        }
        val code = params["code"]?.trim().orEmpty()
        if (code.isBlank()) {
            return OAuthCallbackResult.Failure("missing_code")
        }
        val issuedClientId = params["client_id"]?.trim()?.takeIf { it.isNotEmpty() && it != DYNAMIC_CLIENT_ID }
        return OAuthCallbackResult.Success(code = code, issuedClientId = issuedClientId)
    }

    suspend fun exchangeCode(
        request: PendingOAuthRequest,
        code: String,
        issuedClientId: String?,
        postForm: suspend (String, Map<String, String>, String) -> CloudHttpResponse = { u, h, b -> postCloudForm(u, h, b) },
        nowEpochSeconds: Long = currentInstant().epochSeconds,
        onDiagnostic: (String) -> Unit = {},
    ): ChatGptTokenResult {
        val effectiveClientId = issuedClientId?.trim()?.takeIf { it.isNotEmpty() && it != DYNAMIC_CLIENT_ID }
            ?: request.initialClientId
            ?: DYNAMIC_CLIENT_ID
        val form = encodeFormParams(
            listOf(
                "grant_type" to "authorization_code",
                "client_id" to effectiveClientId,
                "code" to code.trim(),
                "code_verifier" to request.codeVerifier,
                "redirect_uri" to request.redirectUri,
                "resource" to API_RESOURCE,
            ),
        )
        val response = try {
            postForm(TOKEN_ENDPOINT, emptyMap(), form)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Throwable) {
            onDiagnostic("token_exchange_network_error=${err::class.simpleName}")
            failMessage(L10nKey.CLOUD_AI_CHATGPT_SIGN_IN_FAILED)
        }
        if (response.statusCode !in 200..299) {
            val errCode = runCatching { json.parseToJsonElement(response.body).jsonObject["error"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            onDiagnostic("token_exchange_http=${response.statusCode} error=${errCode ?: "unknown"}")
            failMessage(L10nKey.CLOUD_AI_CHATGPT_SIGN_IN_FAILED)
        }
        val root = runCatching { json.parseToJsonElement(response.body).jsonObject }.getOrNull()
            ?: failMessage(L10nKey.CLOUD_AI_CHATGPT_SIGN_IN_FAILED)
        val accessToken = root["access_token"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (accessToken.isBlank()) failMessage(L10nKey.CLOUD_AI_CHATGPT_SIGN_IN_FAILED)
        val refreshToken = root["refresh_token"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val expiresIn = root["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
        val grantedScopes = root["scope"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (grantedScopes.isNotEmpty() && REQUIRED_DIRECT_SCOPE !in grantedScopes.split(' ')) {
            failMessage(L10nKey.CLOUD_AI_CHATGPT_SCOPE_DENIED)
        }
        val responseClientId = root["client_id"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && it != DYNAMIC_CLIENT_ID }
        val finalClientId = responseClientId ?: effectiveClientId
        val idToken = root["id_token"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val (email, name) = extractDisplayIdentity(idToken)
        return ChatGptTokenResult(
            clientId = finalClientId,
            hostId = request.hostId,
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtEpochSeconds = nowEpochSeconds + expiresIn.coerceAtLeast(60L),
            grantedScopes = grantedScopes,
            accountEmail = email,
            accountName = name,
        )
    }

    suspend fun refreshToken(
        config: CloudAiConfig,
        postForm: suspend (String, Map<String, String>, String) -> CloudHttpResponse = { u, h, b -> postCloudForm(u, h, b) },
        nowEpochSeconds: Long = currentInstant().epochSeconds,
        onDiagnostic: (String) -> Unit = {},
    ): CloudAiConfig {
        val refresh = config.chatGptRefreshToken.trim()
        val clientId = config.chatGptClientId.trim()
        if (refresh.isBlank() || clientId.isBlank()) {
            onDiagnostic("refresh_missing_fields")
            failMessage(L10nKey.CLOUD_AI_CHATGPT_SESSION_EXPIRED)
        }
        val form = encodeFormParams(
            listOf(
                "grant_type" to "refresh_token",
                "client_id" to clientId,
                "refresh_token" to refresh,
                "resource" to API_RESOURCE,
            ),
        )
        val response = try {
            postForm(TOKEN_ENDPOINT, emptyMap(), form)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Throwable) {
            onDiagnostic("refresh_network_error=${err::class.simpleName}")
            failMessage(L10nKey.CLOUD_AI_REQUEST_FAILED)
        }
        if (response.statusCode == 400 || response.statusCode == 401 || response.statusCode == 403) {
            val errCode = runCatching { json.parseToJsonElement(response.body).jsonObject["error"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            onDiagnostic("refresh_http=${response.statusCode} error=${errCode ?: "unknown"}")
            failMessage(L10nKey.CLOUD_AI_CHATGPT_SESSION_EXPIRED)
        }
        if (response.statusCode !in 200..299) {
            onDiagnostic("refresh_http=${response.statusCode}")
            failMessage(L10nKey.CLOUD_AI_REQUEST_FAILED)
        }
        val root = runCatching { json.parseToJsonElement(response.body).jsonObject }.getOrNull()
            ?: failMessage(L10nKey.CLOUD_AI_CHATGPT_SESSION_EXPIRED)
        val newAccess = root["access_token"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (newAccess.isBlank()) failMessage(L10nKey.CLOUD_AI_CHATGPT_SESSION_EXPIRED)
        val newRefresh = root["refresh_token"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: refresh
        val expiresIn = root["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
        val grantedScopes = root["scope"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: config.chatGptGrantedScopes
        val idToken = root["id_token"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val (email, name) = if (idToken.isNotBlank()) extractDisplayIdentity(idToken) else (config.chatGptAccountEmail to config.chatGptAccountName)
        return config.copy(
            chatGptAccessToken = newAccess,
            chatGptRefreshToken = newRefresh,
            chatGptAccessTokenExpiresAtEpochSeconds = nowEpochSeconds + expiresIn.coerceAtLeast(60L),
            chatGptGrantedScopes = grantedScopes,
            chatGptAccountEmail = email.ifBlank { config.chatGptAccountEmail },
            chatGptAccountName = name.ifBlank { config.chatGptAccountName },
        )
    }

    /** Best-effort server revocation on sign-out; ignores network errors so local sign-out always succeeds. */
    suspend fun revokeToken(
        config: CloudAiConfig,
        postForm: suspend (String, Map<String, String>, String) -> CloudHttpResponse = { u, h, b -> postCloudForm(u, h, b) },
    ) {
        val token = config.chatGptRefreshToken.trim().ifEmpty { config.chatGptAccessToken.trim() }
        val clientId = config.chatGptClientId.trim()
        if (token.isBlank() || clientId.isBlank()) return
        val form = encodeFormParams(
            listOf(
                "token" to token,
                "client_id" to clientId,
            ),
        )
        runCatching { postForm(REVOKE_ENDPOINT, emptyMap(), form) }
    }

    /** Extracts display-only email/name from an OIDC JWT payload (never used for authorization decisions). */
    internal fun extractDisplayIdentity(idToken: String): Pair<String, String> {
        val parts = idToken.split('.')
        if (parts.size < 2) return "" to ""
        val decoded = runCatching { base64UrlDecode(parts[1]).decodeToString() }.getOrNull() ?: return "" to ""
        val payload = runCatching { json.parseToJsonElement(decoded).jsonObject }.getOrNull() ?: return "" to ""
        val email = payload["email"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val name = payload["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        return email to name
    }

    internal fun encodeFormParams(params: List<Pair<String, String>>): String =
        params.joinToString("&") { (k, v) -> "${percentEncode(k)}=${percentEncode(v)}" }

    internal fun decodeQueryParams(query: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val key = if (eq >= 0) percentDecode(pair.substring(0, eq)) else percentDecode(pair)
            val value = if (eq >= 0) percentDecode(pair.substring(eq + 1)) else ""
            if (key.isNotEmpty()) map[key] = value
        }
        return map
    }

    private fun generateRandomToken(): String =
        (randomId() + randomId() + randomId()).replace("-", "")

    internal fun base64UrlEncode(bytes: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val out = StringBuilder((bytes.size * 4 + 2) / 3)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i++].toInt() and 0xFF
            val hasB1 = i < bytes.size
            val b1 = if (hasB1) bytes[i++].toInt() and 0xFF else 0
            val hasB2 = i < bytes.size
            val b2 = if (hasB2) bytes[i++].toInt() and 0xFF else 0
            out.append(alphabet[(b0 ushr 2) and 0x3F])
            out.append(alphabet[((b0 shl 4) or (b1 ushr 4)) and 0x3F])
            if (hasB1) out.append(alphabet[((b1 shl 2) or (b2 ushr 6)) and 0x3F])
            if (hasB2) out.append(alphabet[b2 and 0x3F])
        }
        return out.toString()
    }

    internal fun base64UrlDecode(input: String): ByteArray {
        val clean = input.trim().trimEnd('=')
        val out = ByteArray((clean.length * 3) / 4)
        var outIndex = 0
        var buffer = 0
        var bits = 0
        for (ch in clean) {
            val v = when (ch) {
                in 'A'..'Z' -> ch.code - 'A'.code
                in 'a'..'z' -> ch.code - 'a'.code + 26
                in '0'..'9' -> ch.code - '0'.code + 52
                '-', '+' -> 62
                '_', '/' -> 63
                else -> throw IllegalArgumentException("Invalid base64url character")
            }
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[outIndex++] = ((buffer ushr bits) and 0xFF).toByte()
            }
        }
        return out.copyOf(outIndex)
    }

    private fun percentEncode(value: String): String {
        val bytes = value.encodeToByteArray()
        val hex = "0123456789ABCDEF"
        return buildString(bytes.size) {
            for (b in bytes) {
                val c = b.toInt() and 0xFF
                val unreserved = (c in 'A'.code..'Z'.code) ||
                    (c in 'a'.code..'z'.code) ||
                    (c in '0'.code..'9'.code) ||
                    c == '-'.code || c == '.'.code || c == '_'.code || c == '~'.code
                if (unreserved) {
                    append(c.toChar())
                } else {
                    append('%')
                    append(hex[c ushr 4])
                    append(hex[c and 0x0F])
                }
            }
        }
    }

    private fun percentDecode(value: String): String {
        val out = ByteArray(value.length)
        var outIndex = 0
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            when {
                ch == '+' -> {
                    out[outIndex++] = ' '.code.toByte()
                    i++
                }
                ch == '%' && i + 2 < value.length -> {
                    val hi = value[i + 1].digitToIntOrNull(16)
                    val lo = value[i + 2].digitToIntOrNull(16)
                    if (hi != null && lo != null) {
                        out[outIndex++] = ((hi shl 4) or lo).toByte()
                        i += 3
                    } else {
                        out[outIndex++] = ch.code.toByte()
                        i++
                    }
                }
                else -> {
                    out[outIndex++] = ch.code.toByte()
                    i++
                }
            }
        }
        return out.copyOf(outIndex).decodeToString()
    }
}
