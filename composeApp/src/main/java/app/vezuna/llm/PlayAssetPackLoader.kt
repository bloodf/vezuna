package app.vezuna.llm

import android.app.Activity
import android.content.Context
import app.vezuna.NativeKey
import app.vezuna.NativeMessageException
import app.vezuna.NativeText
import app.vezuna.failNative
import app.vezuna.nativeMessage
import app.vezuna.toNativeText
import app.vezuna.license.AppFeature
import app.vezuna.license.FeatureAccessPolicy
import app.vezuna.license.PremiumLicenseGate
import com.google.android.play.core.assetpacks.AssetPackLocation
import com.google.android.play.core.assetpacks.AssetPackManager
import com.google.android.play.core.assetpacks.AssetPackManagerFactory
import com.google.android.play.core.assetpacks.AssetPackState
import com.google.android.play.core.assetpacks.AssetPackStateUpdateListener
import com.google.android.play.core.assetpacks.model.AssetPackStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

sealed interface ModelPackLoadState {
    data object Idle : ModelPackLoadState
    data class CheckingAvailability(val modelId: String? = null) : ModelPackLoadState
    data class Downloading(val progressPercent: Int, val modelId: String? = null) : ModelPackLoadState
    data class WaitingForWifi(val modelId: String? = null) : ModelPackLoadState
    data class Ready(val modelId: String) : ModelPackLoadState
    data class Unavailable(val reason: NativeText) : ModelPackLoadState
    data class Failed(val message: NativeText) : ModelPackLoadState
}

class PlayAssetPackLoader internal constructor(
    managerProvider: () -> AssetPackManager,
    private val premiumGate: PremiumLicenseGate,
    private val inactivityTimeoutMs: Long = AssetPackStatusPolicy.INACTIVITY_TIMEOUT_MS,
    private val cacheDirectoryProvider: (() -> File)? = null,
) {
    constructor(context: Context, premiumGate: PremiumLicenseGate) :
        this(
            { AssetPackManagerFactory.getInstance(context.applicationContext) },
            premiumGate,
            AssetPackStatusPolicy.INACTIVITY_TIMEOUT_MS,
            { context.applicationContext.cacheDir },
        )

    private val manager: AssetPackManager by lazy(managerProvider)
    private val mutableState = MutableStateFlow<ModelPackLoadState>(ModelPackLoadState.Idle)
    val state: StateFlow<ModelPackLoadState> = mutableState.asStateFlow()
    @Volatile private var activityRef: WeakReference<Activity>? = null
    @Volatile private var session: AssetPackFetchSession? = null
    @Volatile private var activeModelId: String? = null

    /** Returns the pack file location (used in place, no release needed) of the pack file; the model store streams it into private storage. */
    suspend fun load(pack: ModelPack): ModelPackSource? {
        activeModelId = pack.modelId
        if (!FeatureAccessPolicy.isAllowed(AppFeature.PREMIUM_AI_MODEL, premiumGate.premiumAllowed())) {
            mutableState.value = ModelPackLoadState.Unavailable(nativeMessage(NativeKey.MODEL_PREMIUM_UNAVAILABLE))
            return null
        }
        // Prefer Play Asset Delivery when configured, otherwise stream from the pack's verified HTTPS URL.
        val packId = pack.deliveryIdFor(ModelPlatform.ANDROID)
        val downloadUrl = pack.downloadUrl
        if (packId == null && downloadUrl == null) {
            mutableState.value = ModelPackLoadState.Unavailable(nativeMessage(NativeKey.MODEL_PACK_UNAVAILABLE))
            return null
        }
        mutableState.value = ModelPackLoadState.CheckingAvailability(pack.modelId)
        return try {
            if (packId != null) {
                val location = if (downloadUrl == null) {
                    manager.getPackLocation(packId) ?: fetch(packId)
                } else {
                    try {
                        manager.getPackLocation(packId) ?: fetch(packId)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Throwable) {
                        null
                    }
                }
                if (location != null) {
                    val path = resolvePackFile(location, pack)
                    mutableState.value = ModelPackLoadState.Ready(pack.modelId)
                    return ModelPackSource(path)
                }
                if (downloadUrl == null) {
                    mutableState.value = ModelPackLoadState.Unavailable(nativeMessage(NativeKey.MODEL_PACK_UNAVAILABLE))
                    return null
                }
            }
            val source = downloadVerifiedHttps(downloadUrl!!, pack)
            mutableState.value = ModelPackLoadState.Ready(pack.modelId)
            source
        } catch (error: kotlinx.coroutines.CancellationException) {
            mutableState.value = ModelPackLoadState.Idle
            throw error
        } catch (error: Throwable) {
            mutableState.value = ModelPackLoadState.Failed(error.toNativeText(NativeKey.MODEL_DELIVERY_FAILED))
            null
        }
    }

    fun clearState() { mutableState.value = ModelPackLoadState.Idle }

    /** Activity used to show Play confirmation dialogs; held weakly so the loader can outlive recreation. */
    fun bindActivity(activity: Activity?) {
        activityRef = activity?.let(::WeakReference)
        if (activity != null) session?.let { current ->
            synchronized(current) {
                if (!current.done.isCompleted) {
                    runCatching { current.retryPendingConfirmation() }.onFailure { current.done.completeExceptionally(it) }
                }
            }
        }
    }

    private suspend fun fetch(packId: String): AssetPackLocation? = coroutineScope {
        val current = AssetPackFetchSession(packId, manager, this, { activityRef?.get() }, ::updateFrom)
        session = current
        fun handle(state: AssetPackState): Unit = synchronized(current) {
            if (state.name() == packId && !current.done.isCompleted) {
                runCatching { current.handle(state) }.onFailure { current.done.completeExceptionally(it) }
            }
        }
        val listener = AssetPackStateUpdateListener(::handle)
        var succeeded = false
        try {
            manager.registerListener(listener)
            // Keep the timeout and terminal listener active even if a Play task never completes.
            launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    manager.fetch(listOf(packId)).await().packStates()[packId]?.let(::handle)
                    manager.getPackStates(listOf(packId)).await().packStates()[packId]?.let(::handle)
                } catch (error: kotlinx.coroutines.CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    current.done.completeExceptionally(error)
                }
            }
            awaitWithInactivityTimeout(current)
            succeeded = true
        } finally {
            session = null
            synchronized(current) { current.done.cancel() }
            coroutineContext.job.cancelChildren()
            try {
                manager.unregisterListener(listener)
            } finally {
                // Stops a half-finished download even if listener cleanup throws.
                if (!succeeded) runCatching { manager.cancel(listOf(packId)) }
            }
        }
        manager.getPackLocation(packId)
    }

    private suspend fun awaitWithInactivityTimeout(current: AssetPackFetchSession) {
        while (true) {
            val before = current.progressMarker()
            val finished = withTimeoutOrNull(inactivityTimeoutMs) { current.done.await() }
            if (finished != null) return
            if (current.progressMarker() == before) failNative(NativeKey.MODEL_DELIVERY_FAILED)
        }
    }

    private fun updateFrom(state: AssetPackState?) {
        if (state == null) return
        val id = activeModelId
        mutableState.value = when (state.status()) {
            AssetPackStatus.WAITING_FOR_WIFI -> ModelPackLoadState.WaitingForWifi(id)
            AssetPackStatus.DOWNLOADING,
            AssetPackStatus.TRANSFERRING,
            AssetPackStatus.PENDING,
            -> {
                val total = state.totalBytesToDownload()
                val progress = if (total > 0) (state.bytesDownloaded() * 100 / total).toInt().coerceIn(0, 100) else 0
                ModelPackLoadState.Downloading(progress, id)
            }
            else -> ModelPackLoadState.CheckingAvailability(id)
        }
    }

    private suspend fun downloadVerifiedHttps(urlString: String, pack: ModelPack): ModelPackSource = withContext(Dispatchers.IO) {
        require(urlString.startsWith("https://")) { "Model download requires HTTPS" }
        val cacheDir = cacheDirectoryProvider?.invoke() ?: failNative(NativeKey.ASSET_PATH_UNAVAILABLE)
        val target = File(cacheDir, "dl-${pack.modelId}-${System.nanoTime()}.gguf.part")
        var currentUrl = urlString
        var redirects = 0
        var connection: HttpURLConnection? = null
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    setRequestProperty("User-Agent", "Vezuna/1.0")
                }
                connection = conn
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val next = conn.getHeaderField("Location") ?: failNative(NativeKey.MODEL_DELIVERY_FAILED)
                    conn.disconnect()
                    val resolved = URI(currentUrl).resolve(next)
                    require(
                        resolved.scheme.equals("https", ignoreCase = true) &&
                            resolved.userInfo == null &&
                            !resolved.host.isNullOrBlank() &&
                            ++redirects <= 5,
                    ) { "Unsafe or excessive redirect" }
                    currentUrl = resolved.toString()
                    continue
                }
                if (code !in 200..299) failNative(NativeKey.MODEL_DELIVERY_FAILED)
                val expected = pack.sizeBytes
                var downloaded = 0L
                var lastPct = -1
                mutableState.value = ModelPackLoadState.Downloading(0, pack.modelId)
                conn.inputStream.use { input ->
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(1024 * 256)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            if (n == 0) continue
                            downloaded += n
                            if (downloaded > expected) failNative(NativeKey.MODEL_DELIVERY_FAILED)
                            output.write(buffer, 0, n)
                            val pct = if (expected > 0) ((downloaded * 100) / expected).toInt().coerceIn(0, 100) else 0
                            if (pct != lastPct) {
                                lastPct = pct
                                mutableState.value = ModelPackLoadState.Downloading(pct, pack.modelId)
                            }
                        }
                    }
                }
                if (downloaded != expected) failNative(NativeKey.MODEL_DELIVERY_FAILED)
                break
            }
            ModelPackSource(target.absolutePath, release = { target.delete() })
        } catch (error: Throwable) {
            target.delete()
            throw error
        } finally {
            connection?.disconnect()
        }
    }

    private suspend fun resolvePackFile(location: AssetPackLocation, pack: ModelPack): String = withContext(Dispatchers.IO) {
        val assets = location.assetsPath() ?: failNative(NativeKey.ASSET_PATH_UNAVAILABLE)
        val root = File(assets).canonicalFile
        val file = File(root, pack.fileName).canonicalFile
        if (file.parentFile != root || !file.isFile) failNative(NativeKey.GGUF_MISSING)
        file.path
    }
}
