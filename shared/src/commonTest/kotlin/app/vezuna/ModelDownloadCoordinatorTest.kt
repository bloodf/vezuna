package app.vezuna

import app.vezuna.llm.DeviceCapacity
import app.vezuna.llm.InstalledModel
import app.vezuna.llm.InstalledModelManager
import app.vezuna.llm.LlmGenerationSettings
import app.vezuna.llm.LocalLlm
import app.vezuna.llm.ModelCatalog
import app.vezuna.llm.ModelDownloadCoordinator
import app.vezuna.llm.ModelFileStore
import app.vezuna.llm.ModelPack
import app.vezuna.llm.ModelPackSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ModelDownloadCoordinatorTest {
    private val samplePack = ModelPack(
        modelId = "gemma-test",
        displayName = "Gemma Test",
        fileName = "gemma-test.gguf",
        downloadUrl = "https://example.com/gemma-test.gguf",
        sizeBytes = 100_000_000L,
        minimumRamBytes = 1_000_000_000L,
        maximumContextLength = 4096,
        sha256 = "0".repeat(64),
    )

    @Test
    fun runsInBackgroundScopeDeduplicatesStartsAndReleasesSource() = runTest {
        val bgDispatcher = StandardTestDispatcher(testScheduler)
        val bgScope = CoroutineScope(SupervisorJob() + bgDispatcher)
        val uiScope = CoroutineScope(SupervisorJob() + bgDispatcher)
        val gate = CompletableDeferred<Unit>()
        var loaderCalls = 0
        var released = false
        var completedPack: ModelPack? = null
        val manager = InstalledModelManager(ModelCatalog(listOf(samplePack)), FakeStore, FakeLlm, FakeCapacity)
        val coordinator = ModelDownloadCoordinator(
            backgroundScope = bgScope,
            modelManager = manager,
            installModel = { _, _ -> },
            onComplete = { completedPack = it },
        )

        coordinator.start(samplePack) {
            loaderCalls++
            gate.await()
            ModelPackSource("/tmp/gemma-test.gguf", release = { released = true })
        }
        // Duplicate start while active must be ignored.
        coordinator.start(samplePack) {
            loaderCalls++
            ModelPackSource("/tmp/other.gguf")
        }
        assertEquals(samplePack.modelId, coordinator.activeModelId.value)

        // Simulating leaving the wizard (UI scope cancelled) must NOT cancel the background download.
        uiScope.cancel()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(1, loaderCalls)
        assertTrue(released)
        assertEquals(samplePack, completedPack)
        assertNull(coordinator.activeModelId.value)
        bgScope.cancel()
    }

    @Test
    fun cancelStopsInFlightDownloadAndClearsActiveModelId() = runTest {
        val bgDispatcher = StandardTestDispatcher(testScheduler)
        val bgScope = CoroutineScope(SupervisorJob() + bgDispatcher)
        val started = CompletableDeferred<Unit>()
        val never = CompletableDeferred<Unit>()
        var completed = false
        val manager = InstalledModelManager(ModelCatalog(listOf(samplePack)), FakeStore, FakeLlm, FakeCapacity)
        val coordinator = ModelDownloadCoordinator(
            backgroundScope = bgScope,
            modelManager = manager,
            installModel = { _, _ -> },
            onComplete = { completed = true },
        )

        coordinator.start(samplePack) {
            started.complete(Unit)
            never.await()
            ModelPackSource("/tmp/never.gguf")
        }
        advanceUntilIdle()
        assertTrue(started.isCompleted)
        assertEquals(samplePack.modelId, coordinator.activeModelId.value)

        coordinator.cancel()
        advanceUntilIdle()
        assertNull(coordinator.activeModelId.value)
        assertTrue(!completed)
        bgScope.cancel()
    }

    private object FakeCapacity : DeviceCapacity {
        override fun totalRamBytes(): Long = 8_000_000_000L
        override fun freeStorageBytes(): Long = 10_000_000_000L
    }

    private object FakeStore : ModelFileStore {
        override suspend fun installed(): List<InstalledModel> = emptyList()
        override suspend fun install(model: InstalledModel, sourcePath: String) = Unit
        override suspend fun delete(model: InstalledModel) = Unit
        override suspend fun saveSelection(modelId: String?) = Unit
        override suspend fun savedSelection(): String? = null
        override suspend fun verifyIntegrity(model: InstalledModel): Boolean = true
    }

    private object FakeLlm : LocalLlm {
        override suspend fun load(modelPath: String, settings: LlmGenerationSettings) = Unit
        override suspend fun generate(prompt: String): String = ""
        override suspend fun unload() = Unit
    }
}
