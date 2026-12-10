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
import app.vezuna.llm.PlayAssetPackLoader
import app.vezuna.llm.llamatikLocalLlm
import app.vezuna.llm.loadBundledModelCatalog
import app.vezuna.data.VaultSourceFileStore
import app.vezuna.security.BackupService
import app.vezuna.security.VaultState
import app.vezuna.ui.AppController
import kotlinx.coroutines.Dispatchers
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
        onDiagnostic = { msg -> Log.w("VezunaCloudAi", msg) },
    )
    private val licenseGate = FreeAccessLicenseGate
    private val modelManager = InstalledModelManager(ModelCatalog.unconfigured(), app.modelFiles, llm, AndroidDeviceCapacity(app), AndroidModelLoadAdmission(app))

    val modelLoader = PlayAssetPackLoader(app, licenseGate)
    val controller = AppController(
        app.repository,
        modelManager,
        LocalHealthChat(app.repository, llm, cloudConfig = cloudAiStore, cloudLlm = cloudLlm),
        backup = BackupService(app.vault),
        sourceStore = VaultSourceFileStore(app.vault),
        warn = { message, error -> Log.w("AndroidSession", "$message (${error::class.java.name})") },
        cloudAi = cloudAiStore,
    )

    init {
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
