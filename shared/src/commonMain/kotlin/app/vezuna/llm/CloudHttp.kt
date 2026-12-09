package app.vezuna.llm

data class CloudHttpResponse(
    val statusCode: Int,
    val body: String,
)

/**
 * Validates that a BYOK cloud AI endpoint uses HTTPS, allowing plain HTTP only for
 * loopback addresses (localhost / 127.0.0.1 / [::1]) used by local self-hosted servers.
 */
fun isAllowedCloudEndpoint(url: String): Boolean {
    val trimmed = url.trim()
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it.code < 0x20 }) return false
    if (trimmed.startsWith("https://", ignoreCase = true)) {
        val host = trimmed.substring(8).substringBefore('/').substringBefore(':').substringBefore('?')
        return host.isNotBlank()
    }
    if (trimmed.startsWith("http://", ignoreCase = true)) {
        val rest = trimmed.substring(7)
        val host = if (rest.startsWith("[")) rest.substringBefore("]") + "]" else rest.substringBefore('/').substringBefore(':').substringBefore('?')
        return host.equals("localhost", ignoreCase = true) || host == "127.0.0.1" || host == "[::1]"
    }
    return false
}

internal const val MAX_CLOUD_RESPONSE_BYTES = 2 * 1024 * 1024

expect suspend fun postCloudJson(
    url: String,
    headers: Map<String, String>,
    body: String,
    timeoutMs: Long = 90_000L,
): CloudHttpResponse

expect suspend fun getCloudJson(
    url: String,
    headers: Map<String, String>,
    timeoutMs: Long = 30_000L,
): CloudHttpResponse
