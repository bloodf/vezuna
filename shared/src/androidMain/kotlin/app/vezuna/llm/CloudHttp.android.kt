package app.vezuna.llm

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

actual suspend fun postCloudJson(
    url: String,
    headers: Map<String, String>,
    body: String,
    timeoutMs: Long,
): CloudHttpResponse = withContext(Dispatchers.IO) {
    require(isAllowedCloudEndpoint(url)) { "Cloud API endpoint must use HTTPS (or localhost)." }
    val connection = (URL(url.trim()).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        instanceFollowRedirects = false
        connectTimeout = minOf(timeoutMs, 30_000L).toInt()
        readTimeout = timeoutMs.toInt()
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
        setRequestProperty("Accept", "application/json")
        headers.forEach { (k, v) -> setRequestProperty(k, v) }
    }
    try {
        currentCoroutineContext().ensureActive()
        val payload = body.encodeToByteArray()
        connection.setFixedLengthStreamingMode(payload.size)
        connection.outputStream.use { it.write(payload) }
        currentCoroutineContext().ensureActive()
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else (connection.errorStream ?: connection.inputStream)
        val out = ByteArrayOutputStream()
        if (stream != null) {
            stream.use { input ->
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n == 0) continue
                    total += n
                    if (total > MAX_CLOUD_RESPONSE_BYTES) throw IOException("Cloud API response exceeded 2 MiB limit")
                    out.write(buf, 0, n)
                }
            }
        }
        CloudHttpResponse(status, out.toByteArray().decodeToString())
    } finally {
        connection.disconnect()
    }
}
