package app.vezuna.llm

import app.vezuna.localization.L10nKey
import app.vezuna.localization.message
import app.vezuna.localization.failMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

internal interface LlamatikStream {
    fun onDelta(text: String)
    fun onComplete()
    fun onError(message: String)
}

internal interface LlamatikBridge {
    fun params(settings: LlmGenerationSettings)
    fun init(path: String): Boolean
    fun generate(prompt: String): String
    fun render(messages: List<Pair<String, String>>): String? = null
    fun stream(prompt: String, callbacks: LlamatikStream)
    fun cancel()
    fun shutdown()
}

class LlamatikLocalLlm internal constructor(private val owner: LlamatikEngineOwner) : LocalLlm, ManagedLlmLifecycle {
    constructor() : this(productionEngineOwner())
    private val status = MutableStateFlow<EngineOwnerStatus>(EngineOwnerStatus.Unbound)
    // Public construction is retained; the optional protocol and its types stay module-internal.
    @Suppress("EXPOSED_PROPERTY_TYPE")
    override val ownerStatus = status.asStateFlow()
    internal fun publish(value: EngineOwnerStatus) { status.value = value }
    @Suppress("EXPOSED_PARAMETER_TYPE")
    override suspend fun applyLifecycle(request: LifecycleRequest) = owner.lifecycle(this, request)
    override suspend fun load(modelPath: String, settings: LlmGenerationSettings) = applyLifecycle(
        LifecycleRequest(LifecycleCommand.Replace(modelPath, settings), lease()),
    )
    override suspend fun unload() = applyLifecycle(LifecycleRequest(LifecycleCommand.Shutdown, lease()))
    internal fun lease() = (ownerStatus.value as? EngineOwnerStatus.Current)?.lease
    override suspend fun generate(prompt: String): String = owner.generate(this, lease(), prompt)
    override fun generateStream(prompt: String): Flow<String> = owner.stream(this, prompt)
    override fun generateStream(prompt: HealthPrompt): Flow<String> = owner.streamHealth(this, prompt)
}

/** Hooks only observe scheduling boundaries; tests inject positive barriers without replacing owner logic. */
internal class EngineSchedulingHooks(
    val waiting: () -> Unit = {},
    val acquired: () -> Unit = {},
    val queued: () -> Unit = {},
    val returned: () -> Unit = {},
)
internal class LlamatikEngineOwner(
    private val bridge: LlamatikBridge,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val hooks: EngineSchedulingHooks = EngineSchedulingHooks(),
) {
    private val admission = Mutex()
    private val control = EngineControl()
    private var holder: LlamatikLocalLlm? = null
    private var lease: EngineLease? = null
    private var readiness = EngineReadiness.NotLoaded
    private var healthSettings: LlmGenerationSettings? = null
    private var healthDigest: String? = null
    private var active: Attempt? = null
    private enum class Phase { Waiting, Calling, Terminal, Returned }
    private class Attempt(val generation: Boolean) {
        var phase = Phase.Waiting
        var canceled = false
        var cancelSent = false
        var cancelFailed = false
        var job: Job? = null
    }

    private fun cancel(attempt: Attempt) = control.withLock {
        attempt.canceled = true
        if (active === attempt && attempt.generation && attempt.phase == Phase.Calling && !attempt.cancelSent) {
            attempt.cancelSent = true
            try { bridge.cancel() } catch (_: Exception) { attempt.cancelFailed = true }
        }
    }

    private suspend fun <T> work(attempt: Attempt, body: () -> T): T = coroutineScope {
        hooks.waiting()
        val worker = async(dispatcher) {
            if (!admission.tryLock()) {
                hooks.queued()
                admission.lock()
            }
            try {
                attempt.job = currentCoroutineContext()[Job]
                hooks.acquired()
                currentCoroutineContext().ensureActive()
                try { body() }
                catch (failure: Throwable) {
                    // An entered native failure cannot replace the caller's already requested cancellation.
                    currentCoroutineContext().ensureActive()
                    throw failure
                }
            } finally {
                control.withLock {
                    attempt.phase = Phase.Returned
                    if (active === attempt) active = null
                }
                admission.unlock()
                hooks.returned()
            }
        }
        try { worker.await() } catch (canceled: CancellationException) {
            cancel(attempt)
            throw canceled
        }
    }

    private fun calling(attempt: Attempt) {
        attempt.job?.ensureActive()
        if (attempt.canceled) throw CancellationException("Model operation canceled")
        attempt.phase = Phase.Calling
        active = attempt
    }
    private fun publish(wrapper: LlamatikLocalLlm, value: EngineReadiness) {
        readiness = value
        wrapper.publish(EngineOwnerStatus.Current(checkNotNull(lease), value))
    }
    private fun requireReady(wrapper: LlamatikLocalLlm, expected: EngineLease?) {
        if (wrapper.ownerStatus.value == EngineOwnerStatus.Superseded || expected != null && (expected !== lease || holder !== wrapper)) failMessage(L10nKey.MODEL_SESSION_SUPERSEDED)
        if (expected == null || readiness != EngineReadiness.KnownLoaded) {
            failMessage(L10nKey.CHAT_NEEDS_MODEL)
        }
    }

    suspend fun lifecycle(wrapper: LlamatikLocalLlm, request: LifecycleRequest) {
        val attempt = Attempt(false)
        var receipt = LifecycleReceipt(request)
        try {
            work(attempt) {
                try {
                    val skip = control.withLock {
                        if (wrapper.ownerStatus.value == EngineOwnerStatus.Superseded ||
                            request.expectedLease != null && (holder !== wrapper || request.expectedLease !== lease)) {
                            receipt = receipt.copy(disposition = LifecycleDisposition.Superseded)
                            if (request.command == LifecycleCommand.Shutdown) return@withLock true
                            sessionSuperseded()
                        }
                        if (request.command == LifecycleCommand.Shutdown && wrapper.ownerStatus.value == EngineOwnerStatus.Unbound) return@withLock true
                        val replacement = request.command as? LifecycleCommand.Replace
                        if (replacement != null) {
                            val settings = replacement.settings
                            val healthCapable = replacement.verifiedDigest?.sha256 in APPROVED_HEALTH_DIGESTS
                            if (settings.contextLength <= 0 || settings.maxTokens <= 0 ||
                                (healthCapable && settings.contextLength.toLong() <= settings.maxTokens.toLong() + 16L)) {
                                throw ModelOperationFailure(message(L10nKey.MODEL_LOADING_FAILED))
                            }
                        }
                        false
                    }
                    if (skip) return@work
                    // Sample while holding admission, without holding the control monitor.
                    (request.command as? LifecycleCommand.Replace)?.admission?.invoke()
                    control.withLock {
                        if (wrapper.ownerStatus.value == EngineOwnerStatus.Superseded ||
                            request.expectedLease != null && (holder !== wrapper || request.expectedLease !== lease)) {
                            receipt = receipt.copy(disposition = LifecycleDisposition.Superseded)
                            sessionSuperseded()
                        }
                        // Cancellation and the first Calling/claim transition are one control interval.
                        calling(attempt)
                        if (request.command is LifecycleCommand.Replace) {
                            if (holder !== wrapper) holder?.publish(EngineOwnerStatus.Superseded)
                            holder = wrapper
                            lease = EngineLease()
                            healthSettings = null
                            healthDigest = null
                            wrapper.publish(EngineOwnerStatus.Current(checkNotNull(lease), EngineReadiness.NotLoaded))
                        }
                        receipt = receipt.copy(lease = lease)
                    }
                    fun shutdown() {
                        control.withLock { healthSettings = null; healthDigest = null }
                        receipt = receipt.copy(entered = true, lastStage = NativeStage.Shutdown, disposition = LifecycleDisposition.Uncertain)
                        control.withLock { publish(wrapper, EngineReadiness.Uncertain) }
                        bridge.shutdown()
                        receipt = receipt.copy(disposition = LifecycleDisposition.ShutdownAcknowledged)
                        control.withLock { publish(wrapper, EngineReadiness.NotLoaded) }
                    }
                    val needsShutdown = request.command == LifecycleCommand.Shutdown || readiness != EngineReadiness.NotLoaded
                    if (needsShutdown) shutdown()
                    if (request.command is LifecycleCommand.Replace) {
                        control.withLock {
                            // The first Calling committed at claim. Only a subsequent stage checks cancellation again.
                            if (needsShutdown) calling(attempt)
                            receipt = receipt.copy(entered = true, lastStage = NativeStage.Load, disposition = LifecycleDisposition.Uncertain)
                            publish(wrapper, EngineReadiness.Uncertain)
                        }
                        val command = request.command as LifecycleCommand.Replace
                        bridge.params(command.settings)
                        check(bridge.init(command.path)) { "Model initialization failed" }
                        receipt = receipt.copy(disposition = LifecycleDisposition.LoadAcknowledged)
                        control.withLock {
                            val digest = command.verifiedDigest?.sha256?.takeIf { it in APPROVED_HEALTH_DIGESTS }
                            healthDigest = digest
                            healthSettings = command.settings.takeIf { digest != null }
                            publish(wrapper, EngineReadiness.KnownLoaded)
                        }
                    }
                } catch (canceled: CancellationException) {
                    throw canceled
                } catch (expected: ModelOperationFailure) {
                    throw expected
                } catch (failure: Exception) {
                    throw ModelOperationFailure(message(L10nKey.MODEL_LOADING_FAILED), failure)
                } finally {
                    request.complete(receipt)
                }
            }
        } catch (canceled: CancellationException) {
            throw canceled
        }
    }

    suspend fun generate(wrapper: LlamatikLocalLlm, expected: EngineLease?, prompt: String): String {
        val attempt = Attempt(true)
        return work(attempt) {
            control.withLock { requireReady(wrapper, expected); calling(attempt) }
            bridge.generate(prompt)
        }
    }

    fun streamHealth(wrapper: LlamatikLocalLlm, prompt: HealthPrompt): Flow<String> = streamPrepared(wrapper) {
        val (settings, digest) = control.withLock { healthSettings to healthDigest }
        if (settings == null || digest == null) failMessage(L10nKey.PROMPT_UNSUPPORTED)
        if (!safeBmp(prompt.system) || prompt.system.any { it == '<' || it == '>' } || !safeBmp(prompt.userData) ||
            prompt.userData.any { it == '<' || it == '>' || it == '\n' || it == '\r' }) {
            failMessage(L10nKey.PROMPT_UNSUPPORTED)
        }
        val rendered = if (digest in CHATML_DIGESTS) {
            val chatml = bridge.render(listOf("system" to prompt.system, "user" to prompt.userData))
            val expected = "<|im_start|>system\n${prompt.system}<|im_end|>\n" +
                "<|im_start|>user\n${prompt.userData}<|im_end|>\n<|im_start|>assistant\n"
            if (chatml != expected || !safeBmp(chatml)) failMessage(L10nKey.PROMPT_UNSUPPORTED)
            chatml
        } else {
            val raw = bridge.render(listOf("system" to prompt.system, "user" to prompt.userData))
                ?: bridge.render(listOf("user" to "${prompt.system}\n\n${prompt.userData}"))
                ?: failMessage(L10nKey.PROMPT_UNSUPPORTED)
            if (raw.isBlank() || !safeBmp(raw) || !raw.contains(prompt.userData)) failMessage(L10nKey.PROMPT_UNSUPPORTED)
            raw
        }
        val capacity = settings.contextLength.toLong()
        val generation = settings.maxTokens.toLong()
        if (capacity <= 0 || generation <= 0 || capacity < generation + 16L ||
            rendered.encodeToByteArray().size.toLong() > capacity - generation - 16L) {
            failMessage(L10nKey.PROMPT_TOO_LARGE)
        }
        rendered
    }

    private fun safeBmp(value: String): Boolean = value.none { it == '\u0000' || it.isSurrogate() }

    fun stream(wrapper: LlamatikLocalLlm, prompt: String): Flow<String> = streamPrepared(wrapper) { prompt }

    private fun streamPrepared(wrapper: LlamatikLocalLlm, prepare: () -> String): Flow<String> = callbackFlow {
        val expected = wrapper.lease() // Captured at collection, before waiting.
        val attempt = Attempt(true)
        val callbacks = object : LlamatikStream {
            override fun onDelta(text: String) {
                val deliver = control.withLock { active === attempt && attempt.phase == Phase.Calling && !attempt.canceled }
                if (deliver && !trySend(text).isSuccess) cancel(attempt)
            }
            private fun terminal(error: Throwable? = null) {
                val close = control.withLock {
                    if (active === attempt && attempt.phase == Phase.Calling) {
                        attempt.phase = Phase.Terminal
                        true
                    } else false
                }
                if (close) channel.close(error)
            }
            override fun onComplete() = terminal()
            override fun onError(message: String) = terminal(IllegalStateException("Model generation failed"))
        }
        launch {
            try {
                work(attempt) {
                    control.withLock { requireReady(wrapper, expected) }
                    val prompt = prepare()
                    control.withLock { requireReady(wrapper, expected); calling(attempt) }
                    bridge.stream(prompt, callbacks)
                }
                channel.close()
            } catch (failure: Throwable) { channel.close(failure) }
        }
        awaitClose { cancel(attempt) }
    }.buffer(Channel.UNLIMITED)
}

private const val QWEN_0_5B_SHA256 = "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"
private const val QWEN_SHA256 = "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e"
private const val GEMMA_3_1B_SHA256 = "8ccc5cd1f1b3602548715ae25a66ed73fd5dc68a210412eea643eb20eb75a135"
private const val GEMMA_3_4B_SHA256 = "882e8d2db44dc554fb0ea5077cb7e4bc49e7342a1f0da57901c0802ea21a0863"
private const val GEMMA_4_E2B_SHA256 = "8e30dff3ac4c8434c49a7036fa15564bdbb6044e42bf04550bf1a096ad7e6a52"
private val CHATML_DIGESTS = setOf(QWEN_0_5B_SHA256, QWEN_SHA256)
private val APPROVED_HEALTH_DIGESTS = setOf(QWEN_0_5B_SHA256, QWEN_SHA256, GEMMA_3_1B_SHA256, GEMMA_3_4B_SHA256, GEMMA_4_E2B_SHA256)
internal expect class EngineControl() {
    fun <T> withLock(action: () -> T): T
}

internal expect fun productionEngineOwner(): LlamatikEngineOwner
