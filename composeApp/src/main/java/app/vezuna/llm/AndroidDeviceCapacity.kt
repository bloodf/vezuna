package app.vezuna.llm

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs
import app.vezuna.localization.L10nKey
import app.vezuna.localization.failMessage

class AndroidDeviceCapacity(context: Context) : DeviceCapacity {
    private val appContext = context.applicationContext

    override fun totalRamBytes(): Long? {
        val manager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
        return ActivityManager.MemoryInfo().also(manager::getMemoryInfo).totalMem
    }

    override fun freeStorageBytes(): Long? = try {
        StatFs(appContext.noBackupFilesDir.path).availableBytes
    } catch (error: IllegalArgumentException) {
        null
    }
}

object AndroidApprovedModelBudgets {
    const val NATIVE_BUILD = "android-llamatik-2.6.0"
    const val QWEN_2_5_1_5B_SHA256 = "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e"
    const val QWEN_2_5_1_5B_SIZE_BYTES = 1_117_320_736L
    // Conservative available-RAM floor for 1.12 GB Q4_K_M mmap weights + 4K KV cache + Compose runtime.
    // Physical-device validation remains part of the per-RC checklist (#108).
    const val QWEN_2_5_1_5B_AVAILABLE_RAM_BYTES = 1_600_000_000L

    val budgets: Map<ModelLoadPolicyKey, Long> = mapOf(
        ModelLoadPolicyKey(
            sha256 = QWEN_2_5_1_5B_SHA256,
            sizeBytes = QWEN_2_5_1_5B_SIZE_BYTES,
            settings = LlmGenerationSettings(contextLength = 4096, maxTokens = 512, temperature = 0.2f),
            nativeBuild = NATIVE_BUILD,
            metric = LoadMemoryMetric.ANDROID_SYSTEM_AVAILABLE_BYTES,
        ) to QWEN_2_5_1_5B_AVAILABLE_RAM_BYTES,
    )
}

class AndroidModelLoadAdmission(
    context: Context,
    nativeBuild: String = AndroidApprovedModelBudgets.NATIVE_BUILD,
    budgets: Map<ModelLoadPolicyKey, Long> = AndroidApprovedModelBudgets.budgets,
) : ModelLoadAdmission {
    private val appContext = context.applicationContext
    private val admission = BudgetedModelLoadAdmission(nativeBuild, budgets, LoadMemoryMetric.ANDROID_SYSTEM_AVAILABLE_BYTES) {
        val manager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: failMessage(L10nKey.MODEL_CAPACITY_UNAVAILABLE)
        val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        LoadMemorySnapshot(info.totalMem, info.availMem, info.lowMemory, info.threshold)
    }

    override fun requireFits(pack: ModelPack, settings: LlmGenerationSettings) = admission.requireFits(pack, settings)
}
