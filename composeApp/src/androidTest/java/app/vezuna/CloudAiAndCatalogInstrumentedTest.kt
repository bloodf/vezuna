package app.vezuna

import android.app.ActivityManager
import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.vezuna.llm.AiBackendMode
import app.vezuna.llm.AndroidApprovedModelBudgets
import app.vezuna.llm.AndroidDeviceCapacity
import app.vezuna.llm.AndroidModelFileStore
import app.vezuna.llm.AndroidModelLoadAdmission
import app.vezuna.llm.CloudAiConfig
import app.vezuna.llm.CloudAiConfigStore
import app.vezuna.llm.CloudHealthLlm
import app.vezuna.llm.CloudModelCatalogFetcher
import app.vezuna.llm.CloudModelTier
import app.vezuna.llm.CloudProvider
import app.vezuna.llm.HealthPrompt
import app.vezuna.llm.InstalledModelManager
import app.vezuna.llm.LlamatikLocalLlm
import app.vezuna.llm.LlmGenerationSettings
import app.vezuna.llm.ModelPlatform
import app.vezuna.llm.loadBundledModelCatalog
import app.vezuna.security.AndroidSecureVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class CloudAiAndCatalogInstrumentedTest {
    @Test
    fun bundledCatalogAndHardwareLoadAdmission() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val catalog = loadBundledModelCatalog(ModelPlatform.ANDROID)
        val expectedIds = setOf(
            "qwen2.5-0.5b-instruct-q4_k_m",
            "gemma-3-1b-it-q4_k_m",
            "qwen2.5-1.5b-instruct-q4_k_m",
            "gemma-3-4b-it-q4_k_m",
            "gemma-4-e2b-it-q4_0",
        )
        assertEquals(expectedIds, catalog.packs.map { it.modelId }.toSet())

        val admission = AndroidModelLoadAdmission(context)
        val settings = LlmGenerationSettings(contextLength = 4096, maxTokens = 512, temperature = 0.2f)
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo().also(am::getMemoryInfo)

        // All 5 bundled packs must have an approved Android budget entry.
        assertEquals(5, AndroidApprovedModelBudgets.budgets.size)

        // Core lightweight/balanced packs must be admitted on device; log flagship pack admission too.
        val coreIds = setOf("qwen2.5-0.5b-instruct-q4_k_m", "gemma-3-1b-it-q4_k_m", "qwen2.5-1.5b-instruct-q4_k_m")
        for (pack in catalog.packs) {
            val result = runCatching { admission.requireFits(pack, settings) }
            if (pack.modelId in coreIds) {
                assertTrue("Expected ${pack.modelId} to be admitted (availMB=${memInfo.availMem / 1_000_000}): ${result.exceptionOrNull()}", result.isSuccess)
            }
            println("MODEL_ADMISSION id=${pack.modelId} admitted=${result.isSuccess} availMB=${memInfo.availMem / 1_000_000} totalMB=${memInfo.totalMem / 1_000_000}")
        }
    }

    @Test
    fun cloudAiConfigEncryptsInRealAndroidKeystoreVault() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, "cloud-ai-vault-test-${UUID.randomUUID()}").apply { mkdirs() }
        val alias = "vezuna-cloud-ai-test-${UUID.randomUUID()}"
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        try {
            val vault = AndroidSecureVault(dir, keyStore, alias)
            val store = CloudAiConfigStore(vault)
            val anthropicSecret = "sk-ant-device-test-secret-012345"
            val openaiSecret = "sk-openai-device-test-secret-678901"
            val config = CloudAiConfig(
                mode = AiBackendMode.CLOUD,
                provider = CloudProvider.ANTHROPIC,
                anthropicApiKey = anthropicSecret,
                anthropicModel = "claude-sonnet-4-6",
                openaiApiKey = openaiSecret,
                openaiModel = "gpt-4.1-mini",
                customEndpointUrl = "https://example.com/v1/chat/completions",
                customApiKey = "custom-secret-token",
                customModel = "gemma4:e2b",
                consentAccepted = true,
            )
            store.save(config)
            assertTrue(config.isReadyForCloud)

            // Verify no file on disk contains any plaintext secret.
            val allDiskBytes = dir.walkTopDown().filter { it.isFile }.map { it.readText(Charsets.ISO_8859_1) }.joinToString("")
            assertTrue("Vault wrote no encrypted files", allDiskBytes.isNotEmpty())
            assertFalse("Anthropic key leaked in plaintext", allDiskBytes.contains(anthropicSecret))
            assertFalse("OpenAI key leaked in plaintext", allDiskBytes.contains(openaiSecret))

            // Reload in a fresh store instance backed by the same Keystore key + directory.
            val reloaded = CloudAiConfigStore(AndroidSecureVault(dir, keyStore, alias)).load()
            assertEquals(config, reloaded)

            // Clearing keys wipes all credentials and reverts mode to LOCAL.
            store.clearKeys()
            val afterClear = CloudAiConfigStore(AndroidSecureVault(dir, keyStore, alias)).load()
            assertEquals(AiBackendMode.LOCAL, afterClear.mode)
            assertEquals("", afterClear.anthropicApiKey)
            assertEquals("", afterClear.openaiApiKey)
            assertEquals("", afterClear.customApiKey)
            assertFalse(afterClear.isReadyForCloud)
            println("CLOUD_AI_KEYSTORE_VAULT_PASSED")
        } finally {
            runCatching { keyStore.deleteEntry(alias) }
            dir.deleteRecursively()
        }
    }

    @Test
    fun cloudHealthLlmCallsRealAndroidHttpStack() = runBlocking {
        val capturedAuth = AtomicReference<String?>(null)
        val capturedBody = AtomicReference<String?>(null)
        val serverReady = CountDownLatch(1)
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val serverThread = Thread {
            serverReady.countDown()
            runCatching {
                server.accept().use { socket ->
                    socket.soTimeout = 10_000
                    val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                    var contentLength = 0
                    var line = reader.readLine()
                    while (!line.isNullOrEmpty()) {
                        if (line.startsWith("Authorization:", ignoreCase = true)) {
                            capturedAuth.set(line.substringAfter(":").trim())
                        }
                        if (line.startsWith("Content-Length:", ignoreCase = true)) {
                            contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                        }
                        line = reader.readLine()
                    }
                    if (contentLength > 0) {
                        val buf = CharArray(contentLength)
                        var offset = 0
                        while (offset < contentLength) {
                            val read = reader.read(buf, offset, contentLength - offset)
                            if (read < 0) break
                            offset += read
                        }
                        capturedBody.set(String(buf, 0, offset))
                    }
                    val responseBody = """{"choices":[{"message":{"role":"assistant","content":"Cloud AI ready on device."}}]}"""
                    val responseBytes = responseBody.toByteArray(Charsets.UTF_8)
                    val out = socket.getOutputStream()
                    out.write(
                        (
                            "HTTP/1.1 200 OK\r\n" +
                                "Content-Type: application/json\r\n" +
                                "Content-Length: ${responseBytes.size}\r\n" +
                                "Connection: close\r\n\r\n"
                            ).toByteArray(Charsets.UTF_8),
                    )
                    out.write(responseBytes)
                    out.flush()
                }
            }
        }
        serverThread.start()
        assertTrue("Loopback test server failed to start", serverReady.await(5, TimeUnit.SECONDS))

        try {
            val token = "device-http-test-token-42"
            val config = CloudAiConfig(
                mode = AiBackendMode.CLOUD,
                provider = CloudProvider.CUSTOM,
                customEndpointUrl = "http://127.0.0.1:$port/v1/chat/completions",
                customApiKey = token,
                customModel = "gpt-4.1-mini",
                consentAccepted = true,
            )
            // Uses the real default postCloudJson (CloudHttp.android.kt over HttpURLConnection).
            val llm = CloudHealthLlm(configProvider = { config })
            val prompt = HealthPrompt(
                system = "You are Vezuna.",
                userData = "HbA1c is 5.4%",
            )
            val reply = withTimeout(15_000) {
                withContext(Dispatchers.IO) { llm.generateStream(prompt).toList().joinToString("") }
            }
            assertEquals("Cloud AI ready on device.", reply)
            assertEquals("Bearer $token", capturedAuth.get())
            val body = capturedBody.get()
            assertNotNull(body)
            assertTrue(body!!.contains("gpt-4.1-mini"))
            assertTrue(body.contains("HbA1c is 5.4%"))
            println("CLOUD_AI_ANDROID_HTTP_PASSED")
        } finally {
            runCatching { server.close() }
            serverThread.join(2_000)
        }
    }

    @Test
    fun healthPromptStreamsEndToEndThroughApprovedLlamatikModel() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val assets = instrumentation.context.assets
        assumeTrue("smoke.gguf not staged; run tools/release/stage_smoke_model.py", assets.list("")?.contains("smoke.gguf") == true)
        val targetContext = instrumentation.targetContext
        val tempRoot = File(targetContext.cacheDir, "llm-e2e-${UUID.randomUUID()}").apply { mkdirs() }
        val stagedSource = File(tempRoot, "smoke-source.gguf")
        stagedSource.outputStream().use { output -> assets.open("smoke.gguf").use { it.copyTo(output) } }

        val isolatedContext = object : ContextWrapper(targetContext) {
            override fun getNoBackupFilesDir(): File = File(tempRoot, "no_backup").apply { mkdirs() }
        }
        val catalog = loadBundledModelCatalog(ModelPlatform.ANDROID)
        val pack = catalog.byId("qwen2.5-0.5b-instruct-q4_k_m")
        assertNotNull("Bundled catalog missing qwen2.5-0.5b-instruct-q4_k_m", pack)

        val llm = LlamatikLocalLlm()
        val manager = InstalledModelManager(
            initialCatalog = catalog,
            files = AndroidModelFileStore(isolatedContext),
            llm = llm,
            capacity = AndroidDeviceCapacity(targetContext),
            loadAdmission = AndroidModelLoadAdmission(targetContext),
        )
        try {
            withTimeout(120_000) {
                manager.install(pack!!, stagedSource.absolutePath, installedAtEpochSeconds = 1_770_000_000L)
                manager.select(pack.modelId)
            }
            val prompt = HealthPrompt(
                system = "You are Vezuna, a concise personal health assistant. Do not diagnose.",
                userData = "Lab record: HbA1c 5.4% (reference 4.0 to 5.6%). Question: Summarize this result in one short sentence.",
            )
            val chunks = withTimeout(60_000) { llm.generateStream(prompt).toList() }
            val fullAnswer = chunks.joinToString("").trim()
            assertTrue("Approved HealthPrompt returned blank answer", fullAnswer.isNotBlank())
            println("HEALTH_PROMPT_LLAMATIK_PASSED chunks=${chunks.size} chars=${fullAnswer.length}")
        } finally {
            runCatching { manager.unload() }
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun cloudModelFetcherListsModelsOverRealAndroidHttpStack() = runBlocking {
        val capturedRequestLine = AtomicReference<String?>(null)
        val capturedAuth = AtomicReference<String?>(null)
        val serverReady = CountDownLatch(1)
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val serverThread = Thread {
            serverReady.countDown()
            runCatching {
                server.accept().use { socket ->
                    socket.soTimeout = 10_000
                    val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                    capturedRequestLine.set(reader.readLine())
                    var line = reader.readLine()
                    while (!line.isNullOrEmpty()) {
                        if (line.startsWith("Authorization:", ignoreCase = true)) {
                            capturedAuth.set(line.substringAfter(":").trim())
                        }
                        line = reader.readLine()
                    }
                    val responseBody = """{"data":[{"id":"gemma-4-e2b"},{"id":"claude-haiku-4-5"},{"id":"o3-pro"}]}"""
                    val responseBytes = responseBody.toByteArray(Charsets.UTF_8)
                    val out = socket.getOutputStream()
                    out.write(
                        (
                            "HTTP/1.1 200 OK\r\n" +
                                "Content-Type: application/json\r\n" +
                                "Content-Length: ${responseBytes.size}\r\n" +
                                "Connection: close\r\n\r\n"
                            ).toByteArray(Charsets.UTF_8),
                    )
                    out.write(responseBytes)
                    out.flush()
                }
            }
        }
        serverThread.start()
        assertTrue("Loopback models server failed to start", serverReady.await(5, TimeUnit.SECONDS))

        try {
            val token = "device-models-token-77"
            val models = withTimeout(15_000) {
                withContext(Dispatchers.IO) {
                    CloudModelCatalogFetcher.fetchModels(
                        provider = CloudProvider.CUSTOM,
                        apiKey = token,
                        customEndpointUrl = "http://127.0.0.1:$port/v1/chat/completions",
                    )
                }
            }
            assertEquals("GET /v1/models HTTP/1.1", capturedRequestLine.get())
            assertEquals("Bearer $token", capturedAuth.get())
            assertEquals(3, models.size)
            assertEquals(CloudModelTier.FAST, models.first { it.id == "claude-haiku-4-5" }.tier)
            assertEquals(CloudModelTier.REASONING, models.first { it.id == "o3-pro" }.tier)
            println("CLOUD_AI_FETCH_MODELS_ANDROID_PASSED count=${models.size}")
        } finally {
            runCatching { server.close() }
            serverThread.join(2_000)
        }
    }
}
