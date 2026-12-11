package app.vezuna.llm

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import app.vezuna.diagnostics.DiagnosticCategory
import app.vezuna.diagnostics.DiagnosticLog
import app.vezuna.localization.L10nKey
import app.vezuna.localization.failMessage
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Android loopback OAuth 2.0 + PKCE launcher for OpenAI "Sign in with ChatGPT".
 * Binds an ephemeral local socket strictly to 127.0.0.1, opens the system browser to OpenAI's
 * authorization endpoint, captures the single `/callback` redirect (ignoring speculative preconnect
 * sockets), redirects the foreground browser back to `vezuna://oauth/return` (avoiding Android
 * Background Activity Launch blocks), waits for the app to resume in foreground so background
 * network/DNS restrictions are lifted, exchanges the code for tokens, and stores the encrypted
 * tokens in [CloudAiConfigStore]. Never logs tokens, codes, verifiers, or personal data.
 */
object AndroidChatGptOAuthLauncher {
    private const val TAG = "ChatGptOAuth"
    private const val TIMEOUT_MS = 5 * 60 * 1000
    private const val FOREGROUND_WAIT_MS = 5_000L
    private const val MAX_REQUEST_LINE_CHARS = 8192
    private const val MAX_HEADER_LINES = 64
    private const val RETURN_DEEP_LINK = "vezuna://oauth/return"

    private val appResumed = MutableStateFlow(true)

    fun onAppResumed() {
        appResumed.value = true
    }

    fun onAppPaused() {
        appResumed.value = false
    }

    suspend fun signIn(context: Context, store: CloudAiConfigStore): CloudAiConfig {
        val current = store.state.value
        val server = withContext(Dispatchers.IO) {
            ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).apply {
                soTimeout = TIMEOUT_MS
            }
        }
        val redirectUri = "http://127.0.0.1:${server.localPort}/callback"
        val request = ChatGptOAuth.createAuthorizationRequest(
            redirectUri = redirectUri,
            existingClientId = current.chatGptClientId.takeIf { it.isNotBlank() },
            existingHostId = current.chatGptHostId.takeIf { it.isNotBlank() },
        )
        return try {
            withContext(Dispatchers.Main) {
                val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(request.authorizeUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(browserIntent)
            }
            val callbackPath = awaitLoopbackCallback(server)
            val callbackUrl = "http://127.0.0.1:${server.localPort}$callbackPath"
            // Wait for AndroidMainActivity to return to foreground so Android/OEM background DNS restrictions lift.
            withTimeoutOrNull(FOREGROUND_WAIT_MS) { appResumed.first { it } }
            delay(200L)
            when (val parsed = ChatGptOAuth.parseCallback(callbackUrl, request.state)) {
                is OAuthCallbackResult.Failure -> {
                    val safeCode = parsed.error.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(40).ifBlank { "unknown" }
                    DiagnosticLog.warn(DiagnosticCategory.OAUTH, "oauth_callback_failed", "error=$safeCode")
                    Log.w(TAG, "OAuth callback failed: error=$safeCode")
                    failMessage(L10nKey.CLOUD_AI_CHATGPT_SIGN_IN_FAILED)
                }
                is OAuthCallbackResult.Success -> {
                    val tokens = ChatGptOAuth.exchangeCode(
                        request = request,
                        code = parsed.code,
                        issuedClientId = parsed.issuedClientId,
                        postForm = ::postFormWithTransientRetry,
                        onDiagnostic = { diag ->
                            DiagnosticLog.warn(DiagnosticCategory.OAUTH, "oauth_exchange", diag)
                            Log.w(TAG, diag)
                        },
                    )
                    val baseUpdated = store.state.value.copy(
                        mode = AiBackendMode.CLOUD,
                        provider = CloudProvider.OPENAI,
                        openAiAuthMethod = OpenAiAuthMethod.CHATGPT_OAUTH,
                        consentAccepted = true,
                        chatGptClientId = tokens.clientId,
                        chatGptHostId = tokens.hostId,
                        chatGptAccessToken = tokens.accessToken,
                        chatGptRefreshToken = tokens.refreshToken,
                        chatGptAccessTokenExpiresAtEpochSeconds = tokens.expiresAtEpochSeconds,
                        chatGptAccountEmail = tokens.accountEmail,
                        chatGptAccountName = tokens.accountName,
                        chatGptGrantedScopes = tokens.grantedScopes,
                    )
                    val discovered = runCatching {
                        CloudModelCatalogFetcher.fetchModels(CloudProvider.OPENAI, tokens.accessToken)
                    }.getOrNull().orEmpty()
                    val preferred = CloudModelCatalogFetcher.pickPreferredChatGptModel(discovered)
                    val updated = if (preferred != null) {
                        baseUpdated.copy(openaiModel = preferred.id).withAutoAssignedTasks(discovered)
                    } else {
                        baseUpdated
                    }
                    store.save(updated)
                    updated
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } finally {
            runCatching { server.close() }
        }
    }

    private suspend fun postFormWithTransientRetry(
        url: String,
        headers: Map<String, String>,
        formBody: String,
    ): CloudHttpResponse {
        val backoffs = longArrayOf(300L, 600L, 1_000L)
        var lastError: Throwable? = null
        for (attempt in 0..backoffs.size) {
            try {
                return postCloudForm(url, headers, formBody)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (io: IOException) {
                lastError = io
                if (attempt < backoffs.size) {
                    Log.w(TAG, "Token exchange transient ${io::class.simpleName}; retrying in ${backoffs[attempt]}ms")
                    delay(backoffs[attempt])
                }
            }
        }
        throw lastError ?: IOException("Token exchange failed")
    }

    private suspend fun awaitLoopbackCallback(server: ServerSocket): String = withContext(Dispatchers.IO) {
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { runCatching { server.close() } }
            try {
                while (cont.isActive && !server.isClosed) {
                    val socket = server.accept()
                    try {
                        socket.use { client ->
                            client.soTimeout = 10_000
                            val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
                            val requestLine = reader.readLine()?.take(MAX_REQUEST_LINE_CHARS)
                            // Chrome frequently opens speculative preconnect sockets that close without sending data.
                            if (requestLine.isNullOrBlank()) return@use
                            var headerCount = 0
                            while (headerCount++ < MAX_HEADER_LINES) {
                                val header = reader.readLine()
                                if (header.isNullOrEmpty()) break
                            }
                            val path = requestLine.split(' ').getOrNull(1).orEmpty()
                            if (path.startsWith("/callback")) {
                                val html = """
                                    <!doctype html>
                                    <html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
                                    <meta http-equiv="refresh" content="0;url=$RETURN_DEEP_LINK">
                                    <title>Vezuna</title>
                                    <style>body{font-family:system-ui,-apple-system,sans-serif;background:#F6F7F2;color:#123B46;display:flex;min-height:100vh;align-items:center;justify-content:center;margin:0;padding:24px;text-align:center}main{max-width:360px;background:#fff;padding:28px;border-radius:20px;box-shadow:0 6px 24px rgba(18,59,70,.08)}h1{font-size:20px;margin:0 0 8px}p{font-size:15px;margin:0 0 20px;color:#526C74}a{display:inline-block;background:#000;color:#fff;text-decoration:none;font-weight:600;padding:12px 24px;border-radius:999px}</style>
                                    </head><body><main><h1>Returning to Vezuna</h1><p>Sign-in received. Tap below if Vezuna does not open automatically.</p><a href="$RETURN_DEEP_LINK">Return to Vezuna</a></main><script>try{window.location.replace("$RETURN_DEEP_LINK");}catch(e){}</script></body></html>
                                """.trimIndent()
                                val bodyBytes = html.encodeToByteArray()
                                val response = buildString {
                                    append("HTTP/1.1 200 OK\r\n")
                                    append("Content-Type: text/html; charset=utf-8\r\n")
                                    append("Cache-Control: no-store\r\n")
                                    append("Content-Length: ${bodyBytes.size}\r\n")
                                    append("Connection: close\r\n\r\n")
                                }
                                client.getOutputStream().apply {
                                    write(response.encodeToByteArray())
                                    write(bodyBytes)
                                    flush()
                                }
                                if (cont.isActive) cont.resume(path)
                                return@suspendCancellableCoroutine
                            } else {
                                val notFound = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                client.getOutputStream().apply {
                                    write(notFound.encodeToByteArray())
                                    flush()
                                }
                            }
                        }
                    } catch (_: IOException) {
                        // Ignore per-client broken pipes / speculative preconnect closes and keep accepting.
                    }
                }
            } catch (e: SocketException) {
                if (cont.isActive) cont.resumeWithException(e)
            } catch (t: Throwable) {
                if (cont.isActive) cont.resumeWithException(t)
            }
        }
    }
}
