package app.vezuna.llm

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSData
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskDelegateProtocol
import platform.Foundation.create
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.darwin.NSObject
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@OptIn(ExperimentalForeignApi::class)
actual suspend fun postCloudJson(
    url: String,
    headers: Map<String, String>,
    body: String,
    timeoutMs: Long,
): CloudHttpResponse = executeIosCloudHttp("POST", url, headers, body, "application/json; charset=utf-8", timeoutMs)

@OptIn(ExperimentalForeignApi::class)
actual suspend fun getCloudJson(
    url: String,
    headers: Map<String, String>,
    timeoutMs: Long,
): CloudHttpResponse = executeIosCloudHttp("GET", url, headers, null, null, timeoutMs)

@OptIn(ExperimentalForeignApi::class)
actual suspend fun postCloudForm(
    url: String,
    headers: Map<String, String>,
    formBody: String,
    timeoutMs: Long,
): CloudHttpResponse = executeIosCloudHttp("POST", url, headers, formBody, "application/x-www-form-urlencoded; charset=utf-8", timeoutMs)

@OptIn(ExperimentalForeignApi::class)
private suspend fun executeIosCloudHttp(
    method: String,
    url: String,
    headers: Map<String, String>,
    body: String?,
    contentType: String?,
    timeoutMs: Long,
): CloudHttpResponse {
    require(isAllowedCloudEndpoint(url)) { "Cloud API endpoint must use HTTPS (or localhost)." }
    val nsUrl = NSURL.URLWithString(url.trim()) ?: throw IllegalArgumentException("Invalid Cloud API URL")
    val request = NSMutableURLRequest.requestWithURL(nsUrl).apply {
        setHTTPMethod(method)
        setTimeoutInterval(timeoutMs.toDouble() / 1000.0)
        setValue("application/json", forHTTPHeaderField = "Accept")
        if (body != null && contentType != null) {
            setValue(contentType, forHTTPHeaderField = "Content-Type")
        }
        headers.forEach { (k, v) -> setValue(v, forHTTPHeaderField = k) }
        if (body != null) {
            val bytes = body.encodeToByteArray()
            setHTTPBody(bytes.toNSData())
        }
    }
    val session = NSURLSession.sessionWithConfiguration(
        configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration(),
        delegate = NoRedirectDelegate,
        delegateQueue = null,
    )
    return suspendCancellableCoroutine { cont ->
        val task = session.dataTaskWithRequest(request) { data, response, error ->
            if (error != null) {
                if (cont.isActive) cont.resumeWithException(IllegalStateException(error.localizedDescription))
                return@dataTaskWithRequest
            }
            val http = response as? NSHTTPURLResponse
            val code = http?.statusCode?.toInt() ?: 0
            val length = data?.length?.toInt() ?: 0
            if (length > MAX_CLOUD_RESPONSE_BYTES) {
                if (cont.isActive) cont.resumeWithException(IllegalStateException("Cloud API response exceeded 2 MiB limit"))
                return@dataTaskWithRequest
            }
            val text = if (data != null && length > 0) data.toByteArray().decodeToString() else ""
            if (cont.isActive) cont.resume(CloudHttpResponse(code, text))
        }
        cont.invokeOnCancellation { task.cancel() }
        task.resume()
    }
}

private object NoRedirectDelegate : NSObject(), NSURLSessionTaskDelegateProtocol {
    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        willPerformHTTPRedirection: NSHTTPURLResponse,
        newRequest: NSURLRequest,
        completionHandler: (NSURLRequest?) -> Unit,
    ) {
        // Never follow redirects so Authorization / x-api-key headers cannot be forwarded to another host.
        completionHandler(null)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun ByteArray.toNSData(): NSData = if (isEmpty()) NSData() else usePinned { pinned ->
    NSData.create(bytes = pinned.addressOf(0), length = size.toULong())
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    if (size == 0) return ByteArray(0)
    return ByteArray(size).apply {
        usePinned { pinned -> memcpy(pinned.addressOf(0), bytes, length) }
    }
}
