package app.vezuna

import app.vezuna.importer.readBoundedSource
import app.vezuna.llm.AndroidApprovedModelBudgets
import app.vezuna.llm.BudgetedModelLoadAdmission
import app.vezuna.llm.LlmGenerationSettings
import app.vezuna.llm.LoadMemoryMetric
import app.vezuna.llm.LoadMemorySnapshot
import app.vezuna.llm.ModelPack
import app.vezuna.llm.installVerifiedStream
import app.vezuna.llm.resolveModelFile
import app.vezuna.localization.L10nKey
import app.vezuna.localization.VitaMessageException
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AndroidCrazyEdgeScenariosTest {
    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    @Test
    fun installVerifiedStreamPreservesExistingModelOnOverflowTruncationBadHashAndCancel() {
        val dir = Files.createTempDirectory("vezuna-model-edge").toFile()
        try {
            val target = File(dir, "model.gguf")
            val existing = "known-good-model-bytes".encodeToByteArray()
            target.writeBytes(existing)

            val candidate = "new-model-payload".encodeToByteArray()
            val expectedHash = sha256(candidate)

            // Oversized (+1 byte)
            assertVitaFailure(L10nKey.MODEL_SIZE_MISMATCH) {
                installVerifiedStream(ByteArrayInputStream(candidate + byteArrayOf(1)), target, candidate.size.toLong(), expectedHash)
            }
            assertArrayEquals(existing, target.readBytes())
            assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })

            // Truncated (-1 byte)
            assertVitaFailure(L10nKey.MODEL_SIZE_MISMATCH) {
                installVerifiedStream(ByteArrayInputStream(candidate.copyOf(candidate.size - 1)), target, candidate.size.toLong(), expectedHash)
            }
            assertArrayEquals(existing, target.readBytes())

            // Wrong SHA-256 with exact length
            assertVitaFailure(L10nKey.MODEL_SHA_FAILED) {
                installVerifiedStream(ByteArrayInputStream(candidate), target, candidate.size.toLong(), "0".repeat(64))
            }
            assertArrayEquals(existing, target.readBytes())

            // Mid-stream cancellation cleans temp file and preserves existing target
            var reads = 0
            try {
                installVerifiedStream(ByteArrayInputStream(candidate), target, candidate.size.toLong(), expectedHash) {
                    if (++reads >= 1) throw CancellationException("cancelled mid-copy")
                }
                fail("Expected CancellationException")
            } catch (_: CancellationException) {
                // expected
            }
            assertArrayEquals(existing, target.readBytes())
            assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })

            // Valid stream atomically replaces target
            installVerifiedStream(ByteArrayInputStream(candidate), target, candidate.size.toLong(), expectedHash)
            assertArrayEquals(candidate, target.readBytes())
            assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun resolveModelFileRejectsTraversalAndNonGgufNames() {
        val dir = Files.createTempDirectory("vezuna-resolve-edge").toFile()
        try {
            for (bad in listOf("../escape.gguf", "sub/model.gguf", "sub\\model.gguf", "model.bin", "")) {
                try {
                    resolveModelFile(dir, bad)
                    fail("Expected rejection for $bad")
                } catch (_: IllegalArgumentException) {
                    // expected
                }
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun readBoundedSourceHandlesZeroLimitChunkedReadsAndCancellation() = runBlocking {
        // 0-byte stream with 0 limit -> empty array
        assertArrayEquals(ByteArray(0), readBoundedSource(ByteArrayInputStream(ByteArray(0)), 0))
        // 1-byte stream with 0 limit -> null (overflow)
        assertNull(readBoundedSource(ByteArrayInputStream(byteArrayOf(42)), 0))

        // 1-byte-at-a-time stream stops immediately at limit + 1
        var consumed = 0
        val dripping = object : InputStream() {
            override fun read(): Int { consumed++; return 7 }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                b[off] = 7
                consumed++
                return 1
            }
        }
        assertNull(readBoundedSource(dripping, 5))
        assertEquals(6, consumed)

        // Pre-cancelled coroutine throws CancellationException before reading
        var touched = false
        val guarded = object : InputStream() {
            override fun read(): Int { touched = true; return -1 }
            override fun read(b: ByteArray, off: Int, len: Int): Int { touched = true; return -1 }
        }
        try {
            kotlinx.coroutines.coroutineScope {
                cancel("pre-cancelled")
                readBoundedSource(guarded, 10)
            }
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            // expected
        }
        assertEquals(false, touched)
    }

    @Test
    fun budgetedLoadAdmissionRejectsCorruptOsMemorySnapshots() {
        val pack = ModelPack(
            modelId = "qwen2.5-1.5b-instruct-q4_k_m",
            displayName = "Qwen",
            fileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
            androidAssetPackId = "vezuna_ai",
            sizeBytes = AndroidApprovedModelBudgets.QWEN_2_5_1_5B_SIZE_BYTES,
            minimumRamBytes = 4_000_000_000L,
            maximumContextLength = 4096,
            sha256 = AndroidApprovedModelBudgets.QWEN_2_5_1_5B_SHA256,
        )
        val settings = LlmGenerationSettings(contextLength = 4096, maxTokens = 512, temperature = 0.2f)
        val corruptSnapshots = listOf(
            LoadMemorySnapshot(totalBytes = 0L, availableBytes = 0L, lowMemory = false, thresholdBytes = 100L),
            LoadMemorySnapshot(totalBytes = 6_000_000_000L, availableBytes = -1L, lowMemory = false, thresholdBytes = 100L),
            LoadMemorySnapshot(totalBytes = 6_000_000_000L, availableBytes = 7_000_000_000L, lowMemory = false, thresholdBytes = 100L),
            LoadMemorySnapshot(totalBytes = 6_000_000_000L, availableBytes = 3_000_000_000L, lowMemory = false, thresholdBytes = 0L),
        )
        for (snapshot in corruptSnapshots) {
            val policy = BudgetedModelLoadAdmission(
                nativeBuild = AndroidApprovedModelBudgets.NATIVE_BUILD,
                budgets = AndroidApprovedModelBudgets.budgets,
                metric = LoadMemoryMetric.ANDROID_SYSTEM_AVAILABLE_BYTES,
                snapshotProvider = { snapshot },
            )
            assertVitaFailure(L10nKey.MODEL_CAPACITY_UNAVAILABLE) { policy.requireFits(pack, settings) }
        }
    }

    private fun assertVitaFailure(expected: L10nKey, block: () -> Unit) {
        try {
            block()
            fail("Expected $expected")
        } catch (error: VitaMessageException) {
            assertEquals(expected, error.userText.key)
        }
    }
}
