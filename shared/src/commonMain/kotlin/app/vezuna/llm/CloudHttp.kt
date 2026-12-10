package app.vezuna.llm

data class CloudHttpResponse(
    val statusCode: Int,
    val body: String,
)

/**
 * Validates that a BYOK cloud AI endpoint uses HTTPS, allowing plain HTTP only for
 * exact loopback addresses (localhost / 127.0.0.1 / [::1]) used by local self-hosted servers.
 * Rejects userinfo (`@`), backslashes, fragments, control characters, and malformed ports
 * to prevent URL-parser bypasses that could leak credentials over cleartext or to unintended hosts.
 */
fun isAllowedCloudEndpoint(url: String): Boolean {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return false
    if (trimmed.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }) return false
    if ('@' in trimmed || '\\' in trimmed || '#' in trimmed) return false

    val isHttps = trimmed.startsWith("https://", ignoreCase = true)
    val isHttp = trimmed.startsWith("http://", ignoreCase = true)
    if (!isHttps && !isHttp) return false

    val rest = trimmed.substring(if (isHttps) 8 else 7)
    val authority = rest.substringBefore('/').substringBefore('?')
    if (authority.isEmpty()) return false

    val (host, portPart) = if (authority.startsWith("[")) {
        val close = authority.indexOf(']')
        if (close <= 1) return false
        val after = authority.substring(close + 1)
        if (after.isNotEmpty() && !after.startsWith(":")) return false
        authority.substring(0, close + 1) to after.removePrefix(":").takeIf { after.startsWith(":") }
    } else {
        val colon = authority.indexOf(':')
        if (colon < 0) {
            authority to null
        } else {
            // Reject multiple colons outside brackets (unbracketed IPv6 or malformed authority).
            if (authority.indexOf(':', colon + 1) >= 0) return false
            authority.substring(0, colon) to authority.substring(colon + 1)
        }
    }

    if (portPart != null) {
        val port = portPart.toIntOrNull() ?: return false
        if (port !in 1..65535 || portPart.any { !it.isDigit() }) return false
    }

    if (host.isEmpty()) return false
    if (isHttp) {
        return host.equals("localhost", ignoreCase = true) || host == "127.0.0.1" || host == "[::1]"
    }
    return host.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '[' || it == ']' || it == ':' }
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

expect suspend fun postCloudForm(
    url: String,
    headers: Map<String, String> = emptyMap(),
    formBody: String,
    timeoutMs: Long = 30_000L,
): CloudHttpResponse
