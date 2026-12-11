package app.vezuna

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vezuna.license.FreeAccessLicenseGate
import app.vezuna.llm.InstalledModelManager
import app.vezuna.llm.LocalHealthChat
import app.vezuna.llm.ModelCatalog
import app.vezuna.llm.ModelPlatform
import app.vezuna.llm.AndroidDeviceCapacity
import app.vezuna.llm.AndroidModelLoadAdmission
import app.vezuna.llm.CloudAiConfigStore
import app.vezuna.llm.CloudHealthLlm
import app.vezuna.llm.ModelDownloadCoordinator
import app.vezuna.llm.ModelPackLoadState
import app.vezuna.llm.PlayAssetPackLoader
import app.vezuna.llm.llamatikLocalLlm
import app.vezuna.llm.loadBundledModelCatalog
import app.vezuna.localization.L10nKey
import app.vezuna.localization.message
import app.vezuna.data.VaultSourceFileStore
import app.vezuna.diagnostics.DiagnosticCategory
import app.vezuna.diagnostics.DiagnosticLog
import app.vezuna.security.BackupService
import app.vezuna.security.VaultState
import app.vezuna.ui.AppController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Owns Android state that must survive Activity recreation while the task remains alive. */
class AndroidSessionViewModel(
    private val app: VezunaApplication,
) : ViewModel() {
    private val llm = llamatikLocalLlm()
    private val cloudAiStore = CloudAiConfigStore(app.vault)
    private val cloudLlm = CloudHealthLlm(
        configProvider = { cloudAiStore.state.value },
        configStore = cloudAiStore,
        onDiagnostic = { msg ->
            DiagnosticLog.warn(DiagnosticCategory.CLOUD_AI, "cloud_diag", msg)
            Log.w("VezunaCloudAi", msg)
        },
    )
    private val licenseGate = FreeAccessLicenseGate
    private val modelManager = InstalledModelManager(ModelCatalog.unconfigured(), app.modelFiles, llm, AndroidDeviceCapacity(app), AndroidModelLoadAdmission(app))

    val modelLoader: PlayAssetPackLoader get() = app.modelLoader
    val controller = AppController(
        app.repository,
        modelManager,
        LocalHealthChat(app.repository, llm, cloudConfig = cloudAiStore, cloudLlm = cloudLlm),
        backup = BackupService(app.vault),
        sourceStore = VaultSourceFileStore(app.vault),
        warn = { message, error ->
            DiagnosticLog.recordException(DiagnosticCategory.APP, message, error)
            Log.w("AndroidSession", "$message (${error::class.java.name})")
        },
        cloudAi = cloudAiStore,
    )
    val modelDownloadCoordinator = ModelDownloadCoordinator(
        backgroundScope = app.applicationScope,
        modelManager = modelManager,
        installModel = controller::installModel,
        onComplete = { pack ->
            viewModelScope.launch(Dispatchers.Main.immediate) {
                app.modelDownloadNotifier.showComplete(pack.displayName, app.getString(R.string.app_name))
                controller.announce(message(L10nKey.MODEL_READY))
            }
        },
        onFailure = { _, _ ->
            app.modelDownloadNotifier.clear()
        },
    )

    init {
        viewModelScope.launch {
            combine(modelLoader.state, modelDownloadCoordinator.activeModelId) { loadState, activeId ->
                loadState to activeId
            }.collect { (loadState, activeId) ->
                when (loadState) {
                    is ModelPackLoadState.CheckingAvailability -> {
                        val name = loadState.modelId?.let { modelManager.catalog.byId(it)?.displayName } ?: app.getString(R.string.app_name)
                        app.modelDownloadNotifier.showProgress(name, null, "...")
                    }
                    is ModelPackLoadState.Downloading -> {
                        val name = loadState.modelId?.let { modelManager.catalog.byId(it)?.displayName } ?: app.getString(R.string.app_name)
                        app.modelDownloadNotifier.showProgress(name, loadState.progressPercent, "${loadState.progressPercent}%")
                    }
                    is ModelPackLoadState.WaitingForWifi -> {
                        val name = loadState.modelId?.let { modelManager.catalog.byId(it)?.displayName } ?: app.getString(R.string.app_name)
                        app.modelDownloadNotifier.showProgress(name, null, "Wi-Fi")
                    }
                    is ModelPackLoadState.Failed,
                    is ModelPackLoadState.Unavailable,
                    -> app.modelDownloadNotifier.clear()
                    ModelPackLoadState.Idle -> {
                        if (activeId == null) app.modelDownloadNotifier.clear()
                    }
                    is ModelPackLoadState.Ready -> Unit
                }
            }
        }
        // Only after the vault is readable: initialize() may create a default profile.
        // Re-runs on every return to Ready so a vault reset or restore reloads the retained controller.
        viewModelScope.launch {
            app.vaultState.filter { it is VaultState.Ready }.collect {
                // Same bundled catalog file as iOS, read off the main thread; only Android-deliverable offers are kept.
                withContext(Dispatchers.IO) {
                    cloudAiStore.load()
                    modelManager.configureCatalog { loadBundledModelCatalog(ModelPlatform.ANDROID) }
                }
                controller.initialize()
            }
        }
    }

    override fun onCleared() {
        app.applicationScope.launch { runCatching { modelManager.unload() } }
        super.onCleared()
    }
}
