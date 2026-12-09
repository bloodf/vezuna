package app.vezuna

import app.vezuna.llm.ModelCatalog
import app.vezuna.llm.ModelPlatform
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The one catalog file both apps package must always parse; real entries need real verified digests and sources. */
class BundledModelCatalogFileTest {
    @Test
    fun shippedCatalogFileParses() {
        val file = File("src/commonMain/composeResources/files/model-packs.json")
        assertTrue(file.isFile, "catalog source missing: ${file.absolutePath}")
        val catalog = ModelCatalog.fromJson(file.readText())
        val expectedIds = setOf(
            "qwen2.5-0.5b-instruct-q4_k_m",
            "gemma-3-1b-it-q4_k_m",
            "qwen2.5-1.5b-instruct-q4_k_m",
            "gemma-3-4b-it-q4_k_m",
            "gemma-4-e2b-it-q4_0",
        )
        assertEquals(expectedIds, catalog.packs.map { it.modelId }.toSet())
        assertEquals(expectedIds.size, catalog.forPlatform(ModelPlatform.ANDROID).packs.size)
        assertEquals(expectedIds.size, catalog.forPlatform(ModelPlatform.IOS).packs.size)
        catalog.packs.forEach { pack ->
            assertEquals(64, pack.sha256.length, "invalid sha256 for ${pack.modelId}")
            assertTrue(pack.downloadUrl?.startsWith("https://") == true, "missing https downloadUrl for ${pack.modelId}")
            assertTrue(!pack.licenseLabel.isNullOrBlank(), "missing licenseLabel for ${pack.modelId}")
        }
    }
}
