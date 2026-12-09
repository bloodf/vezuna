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
    const val QWEN_2_5_0_5B_SHA256 = "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"
    const val QWEN_2_5_0_5B_SIZE_BYTES = 491_400_032L
    const val QWEN_2_5_1_5B_SHA256 = "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e"
    const val QWEN_2_5_1_5B_SIZE_BYTES = 1_117_320_736L
    const val GEMMA_3_1B_SHA256 = "8ccc5cd1f1b3602548715ae25a66ed73fd5dc68a210412eea643eb20eb75a135"
    const val GEMMA_3_1B_SIZE_BYTES = 806_058_240L
    const val GEMMA_3_4B_SHA256 = "882e8d2db44dc554fb0ea5077cb7e4bc49e7342a1f0da57901c0802ea21a0863"
    const val GEMMA_3_4B_SIZE_BYTES = 2_489_757_856L
    const val GEMMA_4_E2B_SHA256 = "8e30dff3ac4c8434c49a7036fa15564bdbb6044e42bf04550bf1a096ad7e6a52"
    const val GEMMA_4_E2B_SIZE_BYTES = 2_841_481_184L
    // Conservative available-RAM floor for 1.12 GB Q4_K_M mmap weights + 4K KV cache + Compose runtime.
    // Physical-device validation remains part of the per-RC checklist (#108).
    const val QWEN_2_5_1_5B_AVAILABLE_RAM_BYTES = 1_600_000_000L

    private val defaultSettings = LlmGenerationSettings(contextLength = 4096, maxTokens = 512, temperature = 0.2f)

    private fun key(sha256: String, sizeBytes: Long) = ModelLoadPolicyKey(
        sha256 = sha256,
        sizeBytes = sizeBytes,
        settings = defaultSettings,
        nativeBuild = NATIVE_BUILD,
        metric = LoadMemoryMetric.ANDROID_SYSTEM_AVAILABLE_BYTES,
    )

    val budgets: Map<ModelLoadPolicyKey, Long> = mapOf(
        key(QWEN_2_5_0_5B_SHA256, QWEN_2_5_0_5B_SIZE_BYTES) to 900_000_000L,
        key(GEMMA_3_1B_SHA256, GEMMA_3_1B_SIZE_BYTES) to 1_200_000_000L,
        key(QWEN_2_5_1_5B_SHA256, QWEN_2_5_1_5B_SIZE_BYTES) to QWEN_2_5_1_5B_AVAILABLE_RAM_BYTES,
        key(GEMMA_3_4B_SHA256, GEMMA_3_4B_SIZE_BYTES) to 3_000_000_000L,
        key(GEMMA_4_E2B_SHA256, GEMMA_4_E2B_SIZE_BYTES) to 3_400_000_000L,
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
