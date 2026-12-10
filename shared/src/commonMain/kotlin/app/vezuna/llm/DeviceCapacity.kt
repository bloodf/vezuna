package app.vezuna.llm

import app.vezuna.localization.L10nKey
import app.vezuna.localization.failMessage
import kotlinx.coroutines.CancellationException

interface DeviceCapacity {
    fun totalRamBytes(): Long?
    fun freeStorageBytes(): Long?
}

object UnknownDeviceCapacity : DeviceCapacity {
    override fun totalRamBytes(): Long? = null
    override fun freeStorageBytes(): Long? = null
}

/** A transient policy for this exact artifact and requested settings, evaluated immediately before load. */
fun interface ModelLoadAdmission {
    fun requireFits(pack: ModelPack, settings: LlmGenerationSettings)
}

object UnavailableModelLoadAdmission : ModelLoadAdmission {
    override fun requireFits(pack: ModelPack, settings: LlmGenerationSettings): Nothing =
        failMessage(L10nKey.MODEL_LOAD_POLICY_UNAVAILABLE)
}

data class ModelLoadPolicyKey(
    val sha256: String,
    val sizeBytes: Long,
    val settings: LlmGenerationSettings,
    val nativeBuild: String,
    val metric: LoadMemoryMetric,
)

class BudgetedModelLoadAdmission(
    private val nativeBuild: String,
    // Positive minimum bytes of the key's metric, never a measured reading.
    budgets: Map<ModelLoadPolicyKey, Long>,
    private val metric: LoadMemoryMetric,
    private val snapshotProvider: () -> LoadMemoryReading?,
) : ModelLoadAdmission {
    private val approvedBudgets = budgets.toMap()

    override fun requireFits(pack: ModelPack, settings: LlmGenerationSettings) {
        if (nativeBuild.isBlank() || pack.sizeBytes <= 0 || pack.sha256.length != 64 ||
            pack.sha256.any { it !in "0123456789abcdefABCDEF" } ||
            settings.contextLength <= 0 || settings.maxTokens <= 0 ||
            !settings.temperature.isFinite() || settings.temperature < 0) failMessage(L10nKey.MODEL_LOAD_POLICY_UNAVAILABLE)
        val budget = approvedBudgets[ModelLoadPolicyKey(pack.sha256, pack.sizeBytes, settings, nativeBuild, metric)]
            ?.takeIf { it > 0 } ?: failMessage(L10nKey.MODEL_LOAD_POLICY_UNAVAILABLE)
        val snapshot = try { snapshotProvider() }
        catch (canceled: CancellationException) { throw canceled }
        catch (failure: app.vezuna.localization.VitaMessageException) { throw failure }
        catch (_: Exception) { failMessage(L10nKey.MODEL_CAPACITY_UNAVAILABLE) }
        if (snapshot == null) failMessage(L10nKey.MODEL_CAPACITY_UNAVAILABLE)
        if (snapshot.metric != metric) failMessage(L10nKey.MODEL_LOAD_POLICY_UNAVAILABLE)
        when (snapshot) {
            is LoadMemorySnapshot -> requireLoadMemory(pack, snapshot, budget)
            is ProcessHeadroomSnapshot -> requireProcessHeadroom(pack, snapshot, budget)
        }
    }
}

/** Each metric requires separate artifact/native/settings qualification. All quantities are bytes. */
enum class LoadMemoryMetric { ANDROID_SYSTEM_AVAILABLE_BYTES, IOS_PROCESS_HEADROOM_BYTES }

sealed interface LoadMemoryReading {
    val metric: LoadMemoryMetric
}

/** Android ActivityManager fields. Threshold validity is required independently of the budget. */
data class LoadMemorySnapshot(val totalBytes: Long, val availableBytes: Long, val lowMemory: Boolean, val thresholdBytes: Long) : LoadMemoryReading {
    override val metric = LoadMemoryMetric.ANDROID_SYSTEM_AVAILABLE_BYTES
}

/**
 * Remaining process dirty-memory allowance, not system availability or pressure.
 * Both fields accept 1..Long.MAX_VALUE bytes. Headroom is not bounded by physical RAM.
 */
data class ProcessHeadroomSnapshot(val totalRamBytes: Long, val headroomBytes: Long) : LoadMemoryReading {
    override val metric = LoadMemoryMetric.IOS_PROCESS_HEADROOM_BYTES
}

/** Positive qualified minimum headroom; no Android budget or pressure inference is valid here. */
private fun requireProcessHeadroom(pack: ModelPack, snapshot: ProcessHeadroomSnapshot, requiredHeadroomBytes: Long) {
    if (requiredHeadroomBytes <= 0) failMessage(L10nKey.MODEL_LOAD_POLICY_UNAVAILABLE)
    // Zero can mean an exceeded process limit or an unavailable reading. Both deny admission.
    if (snapshot.totalRamBytes <= 0 || snapshot.headroomBytes <= 0) failMessage(L10nKey.MODEL_CAPACITY_UNAVAILABLE)
    if (snapshot.totalRamBytes < pack.minimumRamBytes) {
        failMessage(L10nKey.MODEL_INSUFFICIENT_RAM, pack.minimumRamBytes / 1_000_000, snapshot.totalRamBytes / 1_000_000)
    }
    if (snapshot.headroomBytes < requiredHeadroomBytes) failMessage(L10nKey.MODEL_MEMORY_PRESSURE)
}

fun requireLoadMemory(pack: ModelPack, snapshot: LoadMemorySnapshot, requiredAvailableBytes: Long) {
    if (requiredAvailableBytes <= 0) failMessage(L10nKey.MODEL_LOAD_POLICY_UNAVAILABLE)
    if (snapshot.totalBytes <= 0 || snapshot.availableBytes < 0 || snapshot.availableBytes > snapshot.totalBytes ||
        snapshot.thresholdBytes <= 0 || snapshot.thresholdBytes > snapshot.totalBytes) failMessage(L10nKey.MODEL_CAPACITY_UNAVAILABLE)
    if (snapshot.totalBytes < pack.minimumRamBytes) {
        failMessage(L10nKey.MODEL_INSUFFICIENT_RAM, pack.minimumRamBytes / 1_000_000, snapshot.totalBytes / 1_000_000)
    }
    if (snapshot.lowMemory || snapshot.availableBytes < requiredAvailableBytes) failMessage(L10nKey.MODEL_MEMORY_PRESSURE)
}

object ModelFitPolicy {
    private const val BYTES_PER_MB = 1_000_000L

    fun requiredFreeBytes(pack: ModelPack): Long {
        val size = pack.sizeBytes
        val fifth = size / 5 + if (size % 5 == 0L) 0 else 1
        if (size > Long.MAX_VALUE - fifth) failMessage(L10nKey.MODEL_CAPACITY_UNAVAILABLE)
        return size + fifth
    }

    fun requiredFreeBytes(pack: ModelPack, delivered: Boolean): Long {
        val copy = requiredFreeBytes(pack)
        if (!delivered && pack.sizeBytes > Long.MAX_VALUE - copy) failMessage(L10nKey.MODEL_CAPACITY_UNAVAILABLE)
        return if (delivered) copy else pack.sizeBytes + copy
    }

    fun requireFits(pack: ModelPack, capacity: DeviceCapacity, delivered: Boolean = false) {
        val needed = requiredFreeBytes(pack, delivered)
        val ram: Long?
        val free: Long?
        try {
            ram = capacity.totalRamBytes()
            free = capacity.freeStorageBytes()
        } catch (canceled: CancellationException) { throw canceled }
        catch (_: Exception) { failMessage(L10nKey.MODEL_CAPACITY_UNAVAILABLE) }
        if (ram == null || ram <= 0 || free == null || free < 0) failMessage(L10nKey.MODEL_CAPACITY_UNAVAILABLE)
        if (ram < pack.minimumRamBytes) failMessage(L10nKey.MODEL_INSUFFICIENT_RAM, pack.minimumRamBytes / BYTES_PER_MB, ram / BYTES_PER_MB)
        if (free < needed) failMessage(L10nKey.MODEL_INSUFFICIENT_STORAGE, needed / BYTES_PER_MB, free / BYTES_PER_MB)
    }

    /** Returns device total RAM in rounded GB (e.g. 8, 12), or null when unavailable. */
    fun deviceRamGb(capacity: DeviceCapacity): Int? {
        val ram = try { capacity.totalRamBytes() } catch (c: CancellationException) { throw c } catch (_: Exception) { null }
        if (ram == null || ram <= 0L) return null
        return ((ram + 500_000_000L) / 1_000_000_000L).toInt().coerceAtLeast(1)
    }

    /**
     * Suggests the best on-device model for this device based on total RAM and available storage.
     * Picks the highest-capability model that fits comfortably; falls back to a balanced mid-tier pack
     * when hardware capacity cannot be read.
     */
    fun recommendedModelId(packs: List<ModelPack>, capacity: DeviceCapacity): String? {
        if (packs.isEmpty()) return null
        val ram = try { capacity.totalRamBytes() } catch (c: CancellationException) { throw c } catch (_: Exception) { null }
        val free = try { capacity.freeStorageBytes() } catch (c: CancellationException) { throw c } catch (_: Exception) { null }
        if (ram == null || ram <= 0L) {
            return packs.firstOrNull { it.modelId.contains("1.5b", ignoreCase = true) }?.modelId
                ?: packs.minByOrNull { it.minimumRamBytes }?.modelId
        }
        val fitting = packs.filter { pack ->
            val fitsRam = ram >= pack.minimumRamBytes
            val fitsStorage = if (free != null && free >= 0L) {
                val needed = runCatching { requiredFreeBytes(pack, delivered = false) }.getOrNull()
                needed == null || free >= needed
            } else true
            fitsRam && fitsStorage
        }
        val best = fitting.maxWithOrNull(compareBy<ModelPack> { it.minimumRamBytes }.thenBy { it.sizeBytes })
        return best?.modelId ?: packs.minByOrNull { it.minimumRamBytes }?.modelId
    }
}
