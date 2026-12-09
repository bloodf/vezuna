package app.vezuna

import app.vezuna.llm.AndroidApprovedModelBudgets
import app.vezuna.llm.BudgetedModelLoadAdmission
import app.vezuna.llm.LlmGenerationSettings
import app.vezuna.llm.LoadMemoryMetric
import app.vezuna.llm.LoadMemorySnapshot
import app.vezuna.llm.ModelPack
import app.vezuna.localization.L10nKey
import app.vezuna.localization.VitaMessageException
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class AndroidModelLoadAdmissionUnitTest {
    private val pack = ModelPack(
        modelId = "qwen2.5-1.5b-instruct-q4_k_m",
        displayName = "Qwen 2.5 1.5B Instruct (Q4_K_M)",
        fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        androidAssetPackId = "vezuna_ai",
        iosAssetPackId = null,
        sizeBytes = AndroidApprovedModelBudgets.QWEN_2_5_1_5B_SIZE_BYTES,
        minimumRamBytes = 4_000_000_000L,
        maximumContextLength = 4096,
        sha256 = AndroidApprovedModelBudgets.QWEN_2_5_1_5B_SHA256,
    )
    private val settings = LlmGenerationSettings(contextLength = 4096, maxTokens = 512, temperature = 0.2f)

    private fun admission(snapshot: LoadMemorySnapshot) = BudgetedModelLoadAdmission(
        nativeBuild = AndroidApprovedModelBudgets.NATIVE_BUILD,
        budgets = AndroidApprovedModelBudgets.budgets,
        metric = LoadMemoryMetric.ANDROID_SYSTEM_AVAILABLE_BYTES,
        snapshotProvider = { snapshot },
    )

    @Test
    fun admitsApprovedQwenPackWhenMemoryHeadroomSufficient() {
        val policy = admission(
            LoadMemorySnapshot(
                totalBytes = 6_000_000_000L,
                availableBytes = AndroidApprovedModelBudgets.QWEN_2_5_1_5B_AVAILABLE_RAM_BYTES,
                lowMemory = false,
                thresholdBytes = 250_000_000L,
            ),
        )
        policy.requireFits(pack, settings)
    }

    @Test
    fun deniesLowTotalRam() {
        val policy = admission(
            LoadMemorySnapshot(
                totalBytes = 3_000_000_000L,
                availableBytes = 2_000_000_000L,
                lowMemory = false,
                thresholdBytes = 250_000_000L,
            ),
        )
        assertDenial(L10nKey.MODEL_INSUFFICIENT_RAM) { policy.requireFits(pack, settings) }
    }

    @Test
    fun deniesLowAvailableRamOrLowMemoryFlag() {
        val belowBudget = admission(
            LoadMemorySnapshot(
                totalBytes = 6_000_000_000L,
                availableBytes = AndroidApprovedModelBudgets.QWEN_2_5_1_5B_AVAILABLE_RAM_BYTES - 1L,
                lowMemory = false,
                thresholdBytes = 250_000_000L,
            ),
        )
        assertDenial(L10nKey.MODEL_MEMORY_PRESSURE) { belowBudget.requireFits(pack, settings) }

        val lowMemory = admission(
            LoadMemorySnapshot(
                totalBytes = 6_000_000_000L,
                availableBytes = 3_000_000_000L,
                lowMemory = true,
                thresholdBytes = 250_000_000L,
            ),
        )
        assertDenial(L10nKey.MODEL_MEMORY_PRESSURE) { lowMemory.requireFits(pack, settings) }
    }

    @Test
    fun deniesUnapprovedDigest() {
        val policy = admission(
            LoadMemorySnapshot(
                totalBytes = 6_000_000_000L,
                availableBytes = 3_000_000_000L,
                lowMemory = false,
                thresholdBytes = 250_000_000L,
            ),
        )
        assertDenial(L10nKey.MODEL_LOAD_POLICY_UNAVAILABLE) {
            policy.requireFits(pack.copy(sha256 = "0".repeat(64)), settings)
        }
    }

    private fun assertDenial(expected: L10nKey, block: () -> Unit) {
        try {
            block()
            fail("Expected $expected")
        } catch (error: VitaMessageException) {
            assertEquals(expected, error.userText.key)
        }
    }
}
