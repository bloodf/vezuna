package app.vezuna.llm

import app.vezuna.diagnostics.DiagnosticCategory
import app.vezuna.diagnostics.DiagnosticLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Owns local model download + install on a process/session-lived [backgroundScope] so navigating
 * away from the onboarding wizard or AI Settings never cancels an in-flight download.
 */
class ModelDownloadCoordinator(
    private val backgroundScope: CoroutineScope,
    private val modelManager: InstalledModelManager,
    private val installModel: suspend (ModelPack, String) -> Unit,
    private val onComplete: (ModelPack) -> Unit = {},
    private val onFailure: (ModelPack, Throwable?) -> Unit = { _, _ -> },
) {
    private val mutableActiveModelId = MutableStateFlow<String?>(null)
    val activeModelId: StateFlow<String?> = mutableActiveModelId.asStateFlow()

    private var activeJob: Job? = null
    private var generation: Long = 0L

    fun start(pack: ModelPack, loader: suspend (ModelPack) -> ModelPackSource?) {
        val current = activeJob
        if (current != null && current.isActive) {
            return
        }
        val myGeneration = ++generation
        mutableActiveModelId.value = pack.modelId
        activeJob = backgroundScope.launch {
            try {
                if (!modelManager.checkFit(pack)) {
                    onFailure(pack, null)
                    return@launch
                }
                val source = loader(pack)
                if (source == null) {
                    onFailure(pack, null)
                    return@launch
                }
                try {
                    installModel(pack, source.path)
                } finally {
                    source.release()
                }
                onComplete(pack)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                DiagnosticLog.recordException(DiagnosticCategory.LOCAL_MODEL, "bg_model_download_failed", error)
                onFailure(pack, error)
            } finally {
                // Only clear state if no newer start/cancel superseded this job's generation.
                if (generation == myGeneration) {
                    mutableActiveModelId.value = null
                }
            }
        }
    }

    fun cancel() {
        generation++
        val job = activeJob
        activeJob = null
        mutableActiveModelId.value = null
        job?.cancel()
    }
}
