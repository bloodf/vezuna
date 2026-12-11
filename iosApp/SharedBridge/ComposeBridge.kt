package app.vezuna.ios

import androidx.compose.ui.window.ComposeUIViewController
import app.vezuna.data.VaultBackedRepository
import app.vezuna.data.VaultSourceFileStore
import app.vezuna.health.NativeHealthBatch
import app.vezuna.data.restoreMembers
import app.vezuna.domain.AppointmentReminders
import app.vezuna.domain.DoseEvent
import app.vezuna.domain.DoseEvents
import app.vezuna.domain.DoseEventStatus
import app.vezuna.domain.Medication
import app.vezuna.domain.MedicationSupplies
import app.vezuna.domain.MissedDoses
import app.vezuna.domain.HeartRateBucket
import app.vezuna.domain.StepsDay
import app.vezuna.domain.VitalsBatch
import app.vezuna.domain.VitalsWindow
import app.vezuna.domain.WeightReading
import app.vezuna.llm.InstalledModelManager
import app.vezuna.llm.LocalHealthChat
import app.vezuna.llm.LocalLlm
import app.vezuna.llm.ModelCatalog
import app.vezuna.llm.ModelPlatform
import app.vezuna.llm.loadBundledModelCatalog
import app.vezuna.llm.ModelPack
import app.vezuna.llm.ModelPackSource
import app.vezuna.llm.llamatikLocalLlm
import app.vezuna.platform.currentInstant
import app.vezuna.security.BackupService
import app.vezuna.platform.randomId
import app.vezuna.platform.sha256
import app.vezuna.platform.toHex
import app.vezuna.security.AppLock
import app.vezuna.security.AppLockStore
import app.vezuna.security.DeviceAuthenticator
import app.vezuna.security.CipherEnvelope
import app.vezuna.security.SecureVault
import app.vezuna.security.VaultFailure
import app.vezuna.security.VaultState
import app.vezuna.security.VaultUnreadableException
import app.vezuna.security.createPlatformVault
import app.vezuna.ui.AppController
import app.vezuna.ui.AppLockHost
import app.vezuna.ui.BackupFileAccess
import app.vezuna.ui.BackupRecovery
import app.vezuna.ui.ExtractedCandidate
import app.vezuna.ui.PickedSource
import app.vezuna.ui.ReminderPlatformState
import app.vezuna.ui.VaultGate
import app.vezuna.ui.DesignFixture
import app.vezuna.ui.nav.NativeAction
import app.vezuna.ui.nav.NativeActions
import app.vezuna.ui.nav.routeFromName
import app.vezuna.data.InMemoryVezunaRepository
import app.vezuna.ui.VezunaApp
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.serializer
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSUserDefaults
import platform.Foundation.dataWithContentsOfFile
import platform.UIKit.UIViewController
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Opens the system camera, photo picker or document picker for [kind] (a [app.vezuna.ui.entry.SourceKind] name)
 * and extracts text on the device. Completion: the source (null when cancelled), or a failure
 * ([app.vezuna.ui.entry.ImportFailureReason] name) with the file name when known.
 */
interface NativeSourcePicker {
    /** [storeOnly]: hand over the file without extracting text (document vault). */
    fun pickSource(kind: String, storeOnly: Boolean, completion: (PickedSource?, String?, String?) -> Unit)

    /** The person stopped the import: stop extraction, delete temporary copies and never call the completion. */
    fun cancelPick()
}

data class NativeMessage(val key: String, val args: List<String> = emptyList())

fun nativeMessage(key: String, vararg args: Any?): NativeMessage =
    NativeMessage(key, args.map { it?.toString().orEmpty() })

interface NativeBackupFiles {
    /** Completion receives the chosen file's bytes, or null when cancelled or unreadable. */
    fun pickBackup(completion: (ByteArray?) -> Unit)

    /** Completion receives true when the file was saved or shared, false when cancelled. */
    fun saveBackup(fileName: String, bytes: ByteArray, completion: (Boolean) -> Unit)
}

// region L9 exports
/** System save and share sheets for the shared export preview; both receive the exact previewed bytes. */
interface NativeExportFiles {
    /** Completion receives "saved", "cancelled" or "failed" from the Files export picker. */
    fun saveExport(fileName: String, bytes: ByteArray, completion: (String) -> Unit)

    /** Completion receives false when the share sheet could not be presented. */
    fun shareExport(fileName: String, bytes: ByteArray, completion: (Boolean) -> Unit)
}

private fun installExportPlatformIos() {
    app.vezuna.ui.export.ExportPlatform.save = save@{ fileName, _, bytes ->
        val native = IosRuntime.exportFiles ?: error("Export files unavailable")
        val result = suspendCancellableCoroutine { continuation -> native.saveExport(fileName, bytes) { if (continuation.isActive) continuation.resume(it) } }
        when (result) {
            "saved" -> app.vezuna.ui.export.SaveOutcome.SAVED
            "cancelled" -> app.vezuna.ui.export.SaveOutcome.CANCELLED
            else -> error("Export save failed")
        }
    }
    app.vezuna.ui.export.ExportPlatform.share = { fileName, _, bytes ->
        val native = IosRuntime.exportFiles ?: error("Export files unavailable")
        val presented = suspendCancellableCoroutine { continuation -> native.shareExport(fileName, bytes) { if (continuation.isActive) continuation.resume(it) } }
        check(presented) { "Share sheet unavailable" }
    }
}
// endregion L9 exports

interface NativeModelPackLoader {
    /** Completion receives the absolute path of the pack file; the store streams it, so no full copy is made. */
    fun loadModelPack(pack: ModelPack, completion: (String?, NativeMessage?) -> Unit)

    /** Releases the resources behind the last delivered path once installation finished or failed. */
    fun releaseModelPack()
}

interface NativeLicenseProvider {
    fun isPremiumActive(): Boolean
}

/** Face ID / Touch ID with passcode fallback (LAPolicy.deviceOwnerAuthentication); completion runs on any thread. */
interface NativeDeviceAuthenticator {
    fun canAuthenticate(): Boolean
    fun authenticate(completion: (Boolean) -> Unit)
}

/** Read directly by the Swift privacy cover, so the key is part of the bridge contract. */
const val APP_LOCK_ENABLED_KEY = "app_lock_enabled"

private object IosAppLockStore : AppLockStore {
    override fun isEnabled(): Boolean = NSUserDefaults.standardUserDefaults.boolForKey(APP_LOCK_ENABLED_KEY)
    override fun setEnabled(enabled: Boolean) = NSUserDefaults.standardUserDefaults.setBool(enabled, APP_LOCK_ENABLED_KEY)
}

interface NativeRepositoryObserver {
    fun repositoryDidChange()
}

/** Opens a native SwiftUI sheet for a shared More row; [action] is a [NativeAction] name. */
interface NativeActionHandler {
    fun perform(action: String)
    fun performHealth(context: app.vezuna.data.VitalsSyncContext)
}

/** Native screens iOS offers from More (they used to sit in the toolbar menu). */
private val iosNativeActions get() = setOf(
    NativeAction.REMINDERS, NativeAction.LICENSE, NativeAction.PRIVACY, NativeAction.NOTICES,
) + if (IosRuntime.healthAvailable && IosRuntime.nativeActionHandler != null) setOf(NativeAction.HEALTH) else emptySet()

object IosRuntime {
    private val json = Json { encodeDefaults = true }
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var vault: SecureVault
    private lateinit var repository: VaultBackedRepository
    internal lateinit var controller: AppController
    private lateinit var llm: LocalLlm
    private var initialized = false

    var processHeadroom: NativeProcessHeadroom? = null
    var sourcePicker: NativeSourcePicker? = null
    var backupFiles: NativeBackupFiles? = null
    var exportFiles: NativeExportFiles? = null // L9
    var modelPackLoader: NativeModelPackLoader? = null
    var licenseProvider: NativeLicenseProvider? = null
    var repositoryObserver: NativeRepositoryObserver? = null
    var nativeActionHandler: NativeActionHandler? = null
    var healthAvailable: Boolean = false

    /** Must be installed before the first Compose view controller is made. */
    var deviceAuthenticator: NativeDeviceAuthenticator? = null

    /** Lets native chrome (toolbar, sheets) hide while the Compose lock screen is showing. */
    fun observeLock(callback: (Boolean) -> Unit) {
        scope.launch { appLock.state.map { it.locked }.distinctUntilChanged().collect { callback(it) } }
    }

    /** Monotonic clock that keeps counting while the device sleeps, so changing the date cannot defeat the timeout. */
    val appLock: AppLock by lazy {
        AppLock(
            IosAppLockStore,
            object : DeviceAuthenticator {
                override fun canAuthenticate() = deviceAuthenticator?.canAuthenticate()
                override suspend fun authenticate(): Boolean {
                    val native = deviceAuthenticator ?: return false
                    return suspendCancellableCoroutine { continuation ->
                        native.authenticate { ok -> if (continuation.isActive) continuation.resume(ok) }
                    }
                }
            },
        ) { monotonicMillis() }
    }
    var catalogError: NativeMessage? = null
        private set

    internal val vaultState = MutableStateFlow<VaultState>(VaultState.Loading)

    private const val HIDE_NAMES_KEY = "vezuna.hideMedicationNames"

    /** Lock-screen preference lives in UserDefaults (not the vault) so the notification coordinator can read it before the vault opens. */
    internal val reminderState = ReminderPlatformState(
        hideMedicationNames = NSUserDefaults.standardUserDefaults.boolForKey(HIDE_NAMES_KEY),
        persistHideMedicationNames = { NSUserDefaults.standardUserDefaults.setBool(it, HIDE_NAMES_KEY) },
        openNotificationSettings = { nativeActionHandler?.perform("NOTIFICATION_SETTINGS") },
    )

    internal val healthPlatform = app.vezuna.ui.HealthPlatformState()

    internal var modelDownloadCoordinator: app.vezuna.llm.ModelDownloadCoordinator? = null

    fun markHealthOnboardingCompleted() {
        healthPlatform.markOnboardingCompleted()
    }

    /** Called by the notification coordinator with the system authorization. */
    fun setNotificationAuthorization(allowed: Boolean, denied: Boolean) {
        reminderState.setNotificationAccess(
            when {
                allowed -> app.vezuna.ui.NotificationAccess.ALLOWED
                denied -> app.vezuna.ui.NotificationAccess.DENIED
                else -> app.vezuna.ui.NotificationAccess.NOT_REQUESTED
            },
        )
    }

    /** Called by the notification coordinator after planning; a negative value clears the "scheduled until" line. */
    fun setReminderCoverage(untilEpochSeconds: Long) {
        reminderState.setCoverageUntil(if (untilEpochSeconds < 0) null else kotlin.time.Instant.fromEpochSeconds(untilEpochSeconds))
    }

    /** Backup chosen on the recovery screen; stored into the fresh vault by the reset that follows. */
    internal var pendingRestore: List<app.vezuna.security.BackupMember>? = null

    fun isVaultRecoveryNeeded(): Boolean = vaultState.value is VaultState.Recovery

    fun configure(vaultPath: String, modelPath: String, completion: (NativeMessage?) -> Unit) {
        if (initialized) {
            completion(null)
            return
        }
        open(vaultPath, modelPath, reset = false, completion)
    }

    /** Recovery screen actions. [reset] quarantines the unreadable vault (never deletes it) before reopening. */
    fun recoverVault(vaultPath: String, modelPath: String, reset: Boolean, completion: (NativeMessage?) -> Unit) {
        if (initialized) {
            completion(null)
            return
        }
        open(vaultPath, modelPath, reset, completion)
    }

    private var opening = false
    private var stateObserverJob: Job? = null

    private fun open(vaultPath: String, modelPath: String, reset: Boolean, completion: (NativeMessage?) -> Unit) {
        // Double taps and overlapping configure/recover calls: the first call's completion reports the outcome.
        if (opening) return
        opening = true
        scope.launch {
            try {
                openNow(vaultPath, modelPath, reset, completion)
            } finally {
                opening = false
            }
        }
    }

    private suspend fun openNow(vaultPath: String, modelPath: String, reset: Boolean, completion: (NativeMessage?) -> Unit) {
        vaultState.value = VaultState.Loading
        // Taken first so a failed restore can never replay on a later reset.
        val restore = pendingRestore
        pendingRestore = null
        var restoreStarted = false
        try {
            vault = createPlatformVault(vaultPath)
            if (reset) {
                check(vault.quarantineAll()) { "Vault cannot preserve unreadable files" }
                vault.discardUnusableKey()
            }
            repository = VaultBackedRepository.open(vault, json)
            if (reset && restore != null) {
                restoreStarted = true
                repository.restoreMembers(restore, app.vezuna.ui.RestoreMode.REPLACE_EXISTING, VaultSourceFileStore(vault), ::randomId)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: VaultUnreadableException) {
            vaultState.value = VaultState.Recovery(error.failure, restoreStarted)
            completion(nativeMessage("storage_open_failed"))
            return
        } catch (error: Exception) {
            vaultState.value = VaultState.Recovery(VaultFailure.UNAVAILABLE, restoreStarted)
            completion(nativeMessage("storage_open_failed"))
            return
        }
        vaultState.value = VaultState.Ready
        try {
            repository.changeObserver = { repositoryObserver?.repositoryDidChange() }
            llm = llamatikLocalLlm()
            val catalog = loadCatalog()
            val files = IosModelFileStore(modelPath, premiumActive = { licenseProvider?.isPremiumActive() == true })
            val capacity = IosDeviceCapacity(processHeadroom)
            // No qualified native build identity or approved iOS budgets exist yet.
            val admission = app.vezuna.llm.BudgetedModelLoadAdmission(
                nativeBuild = "",
                budgets = emptyMap(),
                metric = app.vezuna.llm.LoadMemoryMetric.IOS_PROCESS_HEADROOM_BYTES,
                snapshotProvider = capacity::loadMemorySnapshot,
            )
            val cloudStore = app.vezuna.llm.CloudAiConfigStore(vault).also { it.load() }
            val cloudLlm = app.vezuna.llm.CloudHealthLlm({ cloudStore.state.value }, configStore = cloudStore)
            val manager = InstalledModelManager(catalog, files, llm, capacity, admission)
            controller = AppController(repository, manager, LocalHealthChat(repository, llm, cloudConfig = cloudStore, cloudLlm = cloudLlm), backup = BackupService(vault), sourceStore = VaultSourceFileStore(vault),
                warn = { message, error -> println("Vezuna: $message (${error::class.simpleName})") },
                cloudAi = cloudStore)
            modelDownloadCoordinator = app.vezuna.llm.ModelDownloadCoordinator(
                backgroundScope = scope,
                modelManager = manager,
                installModel = controller::installModel,
                onComplete = { controller.announce(app.vezuna.localization.message(app.vezuna.localization.L10nKey.MODEL_READY)) },
            )
            initialized = true
            controller.initialize()
            // Edits and deletes made in Compose reload the controller after the repository commit; notify native
            // reminder reconciliation once the controller's view of the active profile is consistent again.
            stateObserverJob?.cancel()
            stateObserverJob = scope.launch {
                controller.state.map { it.data }.distinctUntilChanged().drop(1).collect { repositoryObserver?.repositoryDidChange() }
            }
            completion(null)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            completion(nativeMessage("storage_open_failed"))
        }
    }

    fun lockPremiumFeatures() {
        if (!initialized) return
        scope.launch { controller.modelManager.unload() }
    }

    fun currentProfileId(): String? = if (initialized) controller.state.value.data?.profile?.profileId else null

    fun refresh() {
        if (!initialized) return
        scope.launch {
            controller.initialize()
            repositoryObserver?.repositoryDidChange()
        }
    }

    // --- Device vitals (HealthKit) ---
    /**
     * The first local day Swift must re-read and the first day of the weight history, as epoch seconds of local midnight.
     * Every sync replaces its window, so there is no anchor to keep in step with the stored data.
     */
    fun vitalsSyncWindow(expected: app.vezuna.data.VitalsSyncContext?, completion: (String, Long, String, Long, Long, NativeMessage?) -> Unit) {
        if (!initialized) {
            completion("", 0L, "", 0L, 0L, nativeMessage("bridge_storage_not_ready"))
            return
        }
        scope.launch {
            try {
                val current = repository.captureVitalsSync(expected?.zone ?: TimeZone.currentSystemDefault())
                check(expected == null || current.profileId == expected.profileId && current.generation == expected.generation) { "Device vitals sync is stale" }
                val context = expected ?: current
                val lastSync = context.lastSync
                val now = currentInstant()
                val zone = context.zone
                completion(
                    context.profileId,
                    context.generation,
                    zone.id,
                    VitalsWindow.replaceFrom(lastSync, now, zone).atStartOfDayIn(zone).epochSeconds,
                    VitalsWindow.weightsFrom(lastSync, now, zone).atStartOfDayIn(zone).epochSeconds,
                    null,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                completion("", 0L, "", 0L, 0L, nativeMessage("action_failed"))
            }
        }
    }

    /**
     * Stores one HealthKit sync in the linked profile's encrypted vitals. The completion fires only after the data
     * and the "synced up to" time are durable together, so a failed save is simply retried over the same window.
     */
    fun ingestHealthBatch(batchJson: String, completion: (NativeMessage?) -> Unit) {
        if (!initialized) {
            completion(nativeMessage("bridge_storage_not_ready"))
            return
        }
        scope.launch {
            try {
                val native = json.decodeFromString(NativeHealthBatch.serializer(), batchJson)
                repository.ingestDeviceVitals(native.context(), native.toBatch(), currentInstant())
                controller.refreshDashboard()
                completion(null)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                completion(nativeMessage("action_failed"))
            }
        }
    }

    fun listMedications(completion: (String?, NativeMessage?) -> Unit) = withProfile(completion) { data ->
        json.encodeToString(ListSerializer(Medication.serializer()), data.medications.filter { it.active })
    }

    /** Active medications of every profile, used to clear delivered reminders and skip MISSED for stopped or deleted ones. */
    fun listAllActiveMedications(completion: (String?, NativeMessage?) -> Unit) {
        if (!initialized) {
            completion(null, nativeMessage("bridge_storage_not_ready"))
            return
        }
        scope.launch {
            try {
                val profiles = repository.profiles.value
                val active = profiles.flatMap { profile ->
                    repository.peekProfile(profile.profileId).medications.filter { m -> m.active }.map { medication ->
                        val element = json.encodeToJsonElement(Medication.serializer(), medication).jsonObject
                        // The member name only disambiguates reminders when the household has more than one profile.
                        if (profiles.size > 1) JsonObject(element + ("profileName" to JsonPrimitive(profile.displayName))) else element
                    }
                }
                completion(JsonArray(active).toString(), null)
            } catch (error: Throwable) {
                completion(null, nativeMessage("action_failed"))
            }
        }
    }

    /**
     * Low-supply reminders of every profile as JSON. [previousJson] maps a notice key to the fire time the native side
     * stored for it, so the shared rule can tell a notice that already fired; `fireEpochSeconds` is null for those.
     */
    fun planLowSupplyNotices(previousJson: String, completion: (String?, NativeMessage?) -> Unit) {
        if (!initialized) {
            completion(null, nativeMessage("bridge_storage_not_ready"))
            return
        }
        scope.launch {
            try {
                val previous = json.parseToJsonElement(previousJson).jsonObject.mapValues { it.value.jsonPrimitive.long }
                val now = currentInstant()
                val profiles = repository.profiles.value
                val notices = profiles.flatMap { profile ->
                    MedicationSupplies.notices(repository.peekProfile(profile.profileId), now, TimeZone.currentSystemDefault()).map { profile to it }
                }
                completion(
                    JsonArray(
                        notices.map { (profile, notice) ->
                            JsonObject(
                                mapOf(
                                    "key" to JsonPrimitive(notice.key),
                                    "profileId" to JsonPrimitive(notice.profileId),
                                    "medicationId" to JsonPrimitive(notice.medicationId),
                                    "medicationName" to JsonPrimitive(notice.medicationName),
                                    "remaining" to JsonPrimitive(notice.remaining),
                                    "lowNow" to JsonPrimitive(notice.lowNow),
                                    "fireEpochSeconds" to (MedicationSupplies.fireTime(notice, previous[notice.key], now)?.let { JsonPrimitive(it) } ?: JsonNull),
                                    "profileName" to (if (profiles.size > 1) JsonPrimitive(profile.displayName) else JsonNull),
                                ),
                            )
                        },
                    ).toString(),
                    null,
                )
            } catch (error: Throwable) {
                completion(null, nativeMessage("action_failed"))
            }
        }
    }

    /**
     * Visit reminders of every profile as JSON: `notices` has one entry per appointment that opted in, has not started and is
     * not already [handledJson] (the keys the native side handed to the system before); a late one keeps its original
     * `fireEpochSeconds` and the native side fires it at once. `reminderIds` lists every appointment with a reminder on, so
     * a delivered notification of a deleted or switched-off visit can be removed.
     */
    fun planAppointmentReminders(handledJson: String, completion: (String?, NativeMessage?) -> Unit) {
        if (!initialized) {
            completion(null, nativeMessage("bridge_storage_not_ready"))
            return
        }
        scope.launch {
            try {
                val handled = json.parseToJsonElement(handledJson).jsonArray.map { it.jsonPrimitive.content }.toSet()
                val now = currentInstant()
                val profiles = repository.profiles.value
                val loaded = profiles.map { it to repository.peekProfile(it.profileId) }
                val notices = AppointmentReminders.noticesOf(loaded.map { it.second }, now, handled).mapNotNull { notice ->
                    profiles.firstOrNull { it.profileId == notice.profileId }?.let { it to notice }
                        ?: run { println("Visit reminder skipped: a visit does not belong to a known profile"); null }
                }
                completion(
                    JsonObject(
                        mapOf(
                            "notices" to JsonArray(
                                notices.map { (profile, notice) ->
                                    JsonObject(
                                        mapOf(
                                            "key" to JsonPrimitive(notice.key),
                                            "profileId" to JsonPrimitive(notice.profileId),
                                            "appointmentId" to JsonPrimitive(notice.appointmentId),
                                            "clinician" to JsonPrimitive(notice.clinician),
                                            "appointmentEpochSeconds" to JsonPrimitive(notice.appointmentAt.epochSeconds),
                                            "fireEpochSeconds" to JsonPrimitive(notice.fireAt.epochSeconds),
                                            "profileName" to (if (profiles.size > 1) JsonPrimitive(profile.displayName) else JsonNull),
                                        ),
                                    )
                                },
                            ),
                            "reminderIds" to JsonArray(loaded.flatMap { (_, data) -> AppointmentReminders.reminderIds(data) }.map { JsonPrimitive(it) }),
                            "currentKeys" to JsonArray(loaded.flatMap { (_, data) -> AppointmentReminders.currentKeys(data, now) }.map { JsonPrimitive(it) }),
                            "aheadIds" to JsonArray(loaded.flatMap { (_, data) -> AppointmentReminders.aheadIds(data, now) }.map { JsonPrimitive(it) }),
                            "nowEpochSeconds" to JsonPrimitive(now.epochSeconds),
                        ),
                    ).toString(),
                    null,
                )
            } catch (error: Throwable) {
                completion(null, nativeMessage("action_failed"))
            }
        }
    }

    /** Records MISSED for every overdue dose using the same shared rule as Android. */
    fun recordMissedDoses(completion: (NativeMessage?) -> Unit) {
        if (!initialized) {
            completion(nativeMessage("bridge_storage_not_ready"))
            return
        }
        scope.launch {
            try {
                val now = currentInstant()
                var wrote = false
                repository.profiles.value.forEach { profile ->
                    val data = repository.peekProfile(profile.profileId)
                    MissedDoses.stampLegacy(data, now).forEach { repository.updateSchedule(it) }
                    val missed = MissedDoses.pending(data, now, TimeZone.currentSystemDefault())
                    if (missed.isNotEmpty()) {
                        repository.addDoseEvents(profile.profileId, missed)
                        wrote = true
                    }
                }
                if (wrote) repositoryObserver?.repositoryDidChange()
                completion(null)
            } catch (error: Throwable) {
                completion(nativeMessage("dose_record_failed"))
            }
        }
    }

    /** Stores the same snooze event as the in-app snooze, so the dashboard and reconcile see one snoozed dose. Reports the second it landed on. */
    fun recordSnooze(
        profileId: String,
        medicationId: String,
        scheduleId: String,
        shownEpochSeconds: Long,
        snoozedEpochSeconds: Long,
        completion: (Long?, NativeMessage?) -> Unit,
    ) {
        if (!initialized) {
            completion(null, nativeMessage("bridge_storage_not_ready"))
            return
        }
        scope.launch {
            try {
                val data = repository.peekProfile(profileId)
                if (data.medications.none { it.medicationId == medicationId && it.schedules.any { s -> s.scheduleId == scheduleId } }) {
                    completion(null, nativeMessage("medication_schedule_missing"))
                    return@launch
                }
                val snoozedAt = DoseEvents.snoozeSlot(data.doseEvents, scheduleId, Instant.fromEpochSeconds(shownEpochSeconds), Instant.fromEpochSeconds(snoozedEpochSeconds))
                val eventId = DoseEvents.snoozeIdFor(scheduleId, snoozedAt)
                if (data.doseEvents.none { it.eventId == eventId }) {
                    repository.addDoseEvent(
                        DoseEvent(profileId, eventId, medicationId, scheduleId, snoozedAt, DoseEventStatus.SCHEDULED, currentInstant(), Instant.fromEpochSeconds(shownEpochSeconds)),
                    )
                    repositoryObserver?.repositoryDidChange()
                }
                completion(snoozedAt.epochSeconds, null)
            } catch (error: Throwable) {
                completion(null, nativeMessage("dose_record_failed"))
            }
        }
    }

    /** Future snoozes (from any path) as JSON for the native scheduler; a closed one must not fire any more. */
    fun listStoredSnoozes(completion: (String?, NativeMessage?) -> Unit) {
        if (!initialized) {
            completion(null, nativeMessage("bridge_storage_not_ready"))
            return
        }
        scope.launch {
            try {
                val now = currentInstant()
                val snoozes = repository.profiles.value.flatMap { profile ->
                    val events = repository.peekProfile(profile.profileId).doseEvents
                    val original = DoseEvents.originals(events)
                    events.filter { it.status == DoseEventStatus.SCHEDULED && it.replacesScheduledFor != null && it.scheduledFor > now }.map {
                        JsonObject(
                            mapOf(
                                "profileId" to JsonPrimitive(it.profileId),
                                "medicationId" to JsonPrimitive(it.medicationId),
                                "scheduleId" to JsonPrimitive(it.scheduleId),
                                "scheduledEpochSeconds" to JsonPrimitive(it.scheduledFor.epochSeconds),
                                "originalEpochSeconds" to JsonPrimitive(original(it.scheduleId, it.scheduledFor).epochSeconds),
                                "open" to JsonPrimitive(DoseEvents.isOpen(events, it)),
                            ),
                        )
                    }
                }
                completion(
                    JsonArray(snoozes).toString(),
                    null,
                )
            } catch (error: Throwable) {
                completion(null, nativeMessage("action_failed"))
            }
        }
    }

    fun recordDoseEvent(
        profileId: String,
        medicationId: String,
        scheduleId: String,
        scheduledEpochSeconds: Long,
        status: String,
        completion: (NativeMessage?) -> Unit,
    ) {
        if (!initialized) {
            completion(nativeMessage("bridge_storage_not_ready"))
            return
        }
        scope.launch {
            try {
                val scheduled = Instant.fromEpochSeconds(scheduledEpochSeconds)
                val doseStatus = DoseEventStatus.valueOf(status)
                val data = repository.peekProfile(profileId)
                require(data.profile.profileId == profileId)
                if (data.medications.none { medication ->
                    medication.medicationId == medicationId && medication.schedules.any { it.scheduleId == scheduleId }
                }) {
                    completion(nativeMessage("medication_schedule_missing"))
                    return@launch
                }
                // The repository enforces one terminal status per dose; a repeat or lower-priority write is a no-op.
                repository.addDoseEvent(
                    DoseEvent(profileId, DoseEvents.idFor(scheduleId, scheduled), medicationId, scheduleId, scheduled, doseStatus, currentInstant()),
                )
                repositoryObserver?.repositoryDidChange()
                completion(null)
            } catch (error: Throwable) {
                completion(nativeMessage("dose_record_failed"))
            }
        }
    }

    // region L3 import and entry
    /** The platform picker reports the chosen file once extraction starts (shown on Add a record). */
    fun importReading(fileName: String) {
        if (initialized) controller.importSession.reading(fileName)
    }

    /** Page [page] (1-based) of [pageCount] is being read. */
    fun importProgress(page: Int, pageCount: Int) {
        if (initialized) controller.importSession.progress(page, pageCount)
    }

    /**
     * Turns the pages Swift extracted into one source with review drafts, using the same shared parser as Android,
     * and publishes how each page was read. [pages] are the stored files (a PDF is one file with several texts).
     */
    fun extractedSource(
        fileName: String,
        mediaType: String,
        pages: List<ByteArray>,
        pageTexts: List<String>,
        embeddedText: List<Boolean>,
        ocrConfidence: Float?,
    ): PickedSource {
        val parsed = app.vezuna.importer.parseReportPages(pageTexts, ocrConfidence)
        val fullText = pageTexts.joinToString("\n\n").trim()
        if (initialized) {
            controller.importSession.publish(
                app.vezuna.ui.entry.ExtractionDetails(
                    fileName,
                    pageTexts.mapIndexed { index, text -> app.vezuna.ui.entry.ExtractedPage(index + 1, embeddedText.getOrElse(index) { false }, text) },
                    parsed.candidates.size,
                ),
            )
        }
        return PickedSource(fileName, mediaType, pages.first(), parsed.candidates, parsed.header.laboratoryName, parsed.header.orderedAt, pages.drop(1), extractedText = fullText)
    }
    /** A file for the document vault: no text, no candidates, no report details. */
    fun storedSource(fileName: String, mediaType: String, pages: List<ByteArray>): PickedSource =
        PickedSource(fileName, mediaType, pages.first(), emptyList(), additionalPages = pages.drop(1))
    // endregion L3 import and entry

    private fun <T> withProfile(completion: (T?, NativeMessage?) -> Unit, block: suspend (app.vezuna.domain.ProfileData) -> T) {
        if (!initialized) {
            completion(null, nativeMessage("bridge_storage_not_ready"))
            return
        }
        scope.launch {
            val profileId = currentProfileId()
            if (profileId == null) {
                completion(null, nativeMessage("select_profile_first"))
                return@launch
            }
            try {
                completion(block(repository.peekProfile(profileId)), null)
            } catch (error: Throwable) {
                completion(null, nativeMessage("action_failed"))
            }
        }
    }

    /** Same bundled catalog file as Android (shared compose resources); only iOS-deliverable offers are kept. */
    private suspend fun loadCatalog(): ModelCatalog {
        catalogError = null
        return try {
            loadBundledModelCatalog(ModelPlatform.IOS)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            catalogError = nativeMessage("model_catalog_invalid")
            ModelCatalog.unconfigured()
        }
    }
}

/** [route] is a debug deep link (launch argument `-VezunaRoute <Name>`); Swift passes it only in debug builds. */
fun makeComposeViewController(route: String?): UIViewController = ComposeUIViewController {
    installMorePlatformIos()
    installExportPlatformIos()
    val picker = IosRuntime.sourcePicker
    val loader = IosRuntime.modelPackLoader
    val backupPicker = IosRuntime.backupFiles
    val downloadCoordinator = IosRuntime.modelDownloadCoordinator
    val downloadingModelId = downloadCoordinator?.activeModelId?.collectAsState()?.value
    val packLoader: (suspend (ModelPack) -> ModelPackSource?)? = if (loader == null) null else {
        { pack ->
            if (IosRuntime.licenseProvider?.isPremiumActive() != true) {
                null
            } else {
                suspendCancellableCoroutine { continuation ->
                    loader.loadModelPack(pack) { path, _ ->
                        if (path == null) {
                            if (continuation.isActive) continuation.resume(null)
                        } else if (continuation.isActive) {
                            continuation.resume(ModelPackSource(path) { loader.releaseModelPack() })
                        } else {
                            loader.releaseModelPack()
                        }
                    }
                }
            }
        }
    }
    AppLockHost(IosRuntime.appLock) {
    VezunaApp(
        backupFiles = backupPicker?.let(::composeBackupFiles),
        controller = IosRuntime.controllerForCompose(),
        scope = IosRuntime.composeScope(),
        sourcePicker = if (picker == null) null else {
            {
                val session = IosRuntime.controllerForCompose().importSession
                val kind = session.requestedKind.name
                val storeOnly = session.storeOnly
                suspendCancellableCoroutine { continuation ->
                    continuation.invokeOnCancellation { picker.cancelPick() }
                    picker.pickSource(kind, storeOnly) { source, failure, fileName ->
                        if (!continuation.isActive) return@pickSource
                        if (failure == null) {
                            continuation.resume(source)
                        } else {
                            val reason = app.vezuna.ui.entry.ImportFailureReason.entries.firstOrNull { it.name == failure }
                                ?: app.vezuna.ui.entry.ImportFailureReason.UNREADABLE
                            continuation.resumeWithException(app.vezuna.ui.entry.ImportFailure(reason, fileName))
                        }
                    }
                }
            }
        },
        modelPackLoader = packLoader,
        animationsEnabled = !rememberReduceMotion(),
        reminders = IosRuntime.reminderState,
        healthPlatform = IosRuntime.healthPlatform,
        nativeActions = NativeActions(iosNativeActions, performHealth = { IosRuntime.nativeActionHandler?.performHealth(it) }) { IosRuntime.nativeActionHandler?.perform(it.name) },
        startRoute = route?.let(::routeFromName),
        downloadingModelId = downloadingModelId,
        startModelDownload = if (downloadCoordinator != null && packLoader != null) ({ pack -> downloadCoordinator.start(pack, packLoader) }) else null,
        cancelModelDownload = downloadCoordinator?.let { coord -> { coord.cancel() } },
    )
    }
}

/**
 * Debug only (`-VezunaFixture`): the synthetic DATA_AND_COPY household in an in-memory repository, for the
 * screenshot harness. Swift skips opening the vault in this mode, and model files are never touched.
 */
fun makeDesignFixtureViewController(route: String?): UIViewController {
    NSUserDefaults.standardUserDefaults.stringForKey("VezunaBackupPreview")?.let { kind ->
        return ComposeUIViewController { app.vezuna.ui.security.BackupLeaveOutPreview(kind) }
    }
    val repository = InMemoryVezunaRepository()
    val llm = llamatikLocalLlm()
    val controller = AppController(repository, InstalledModelManager(ModelCatalog.unconfigured(), DesignFixture.NoModelFiles, llm), LocalHealthChat(repository, llm))
    IosRuntime.scope.launch {
        val emergencyPreview = NSUserDefaults.standardUserDefaults.stringForKey("VezunaEmergencyPreview")
        if (emergencyPreview != null) app.vezuna.ui.EmergencyPreviewFixture.install(repository, emergencyPreview) else DesignFixture.installForPreview(repository)
        controller.initialize()
    }
    return ComposeUIViewController {
        installMorePlatformIos()
        installExportPlatformIos()
        VezunaApp(
            controller = controller,
            scope = IosRuntime.scope,
            animationsEnabled = !rememberReduceMotion(),
            nativeActions = NativeActions(iosNativeActions, performHealth = { IosRuntime.nativeActionHandler?.performHealth(it) }) { IosRuntime.nativeActionHandler?.perform(it.name) },
            startRoute = route?.let(::routeFromName),
        )
    }
}

private var morePlatformInstalled = false

/** Fills the shared More hooks: saved theme (also applied to native sheets), app version, Settings app and browser. */
private fun installMorePlatformIos() {
    if (morePlatformInstalled) return
    morePlatformInstalled = true
    val defaults = platform.Foundation.NSUserDefaults.standardUserDefaults
    fun applyToWindows(mode: app.vezuna.ui.more.ThemeMode) {
        val style = when (mode) {
            app.vezuna.ui.more.ThemeMode.SYSTEM -> platform.UIKit.UIUserInterfaceStyle.UIUserInterfaceStyleUnspecified
            app.vezuna.ui.more.ThemeMode.LIGHT -> platform.UIKit.UIUserInterfaceStyle.UIUserInterfaceStyleLight
            app.vezuna.ui.more.ThemeMode.DARK -> platform.UIKit.UIUserInterfaceStyle.UIUserInterfaceStyleDark
        }
        platform.UIKit.UIApplication.sharedApplication.connectedScenes.forEach { scene ->
            (scene as? platform.UIKit.UIWindowScene)?.windows?.forEach { (it as? platform.UIKit.UIWindow)?.overrideUserInterfaceStyle = style }
        }
    }
    val saved = defaults.stringForKey("vezuna-theme-mode")
        ?.let { name -> app.vezuna.ui.more.ThemeMode.entries.firstOrNull { it.name == name } }
        ?: app.vezuna.ui.more.ThemeMode.SYSTEM
    app.vezuna.ui.more.MorePlatform.restoreTheme(saved)
    app.vezuna.ui.more.MorePlatform.persistTheme = {
        defaults.setObject(it.name, forKey = "vezuna-theme-mode")
        applyToWindows(it)
    }
    applyToWindows(saved)
    platform.darwin.dispatch_async(platform.darwin.dispatch_get_main_queue()) { applyToWindows(saved) }
    val bundle = platform.Foundation.NSBundle.mainBundle
    app.vezuna.ui.more.MorePlatform.versionName = bundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String
    app.vezuna.ui.more.MorePlatform.buildNumber = bundle.objectForInfoDictionaryKey("CFBundleVersion") as? String
    fun open(url: String) {
        platform.Foundation.NSURL.URLWithString(url)?.let {
            platform.UIKit.UIApplication.sharedApplication.openURL(it, emptyMap<Any?, Any?>(), null)
        }
    }
    app.vezuna.ui.more.MorePlatform.openUrl = ::open
    app.vezuna.ui.more.MorePlatform.phoneIsIos = true
    app.vezuna.ui.more.MorePlatform.openEmergencyInfo = { onResult ->
        val url = platform.Foundation.NSURL.URLWithString("x-apple-health://")
        if (url == null) onResult(false) else platform.UIKit.UIApplication.sharedApplication.openURL(url, emptyMap<Any?, Any?>()) { ok -> onResult(ok) }
    }
    app.vezuna.ui.more.MorePlatform.openLanguageSettings = { open(platform.UIKit.UIApplicationOpenSettingsURLString) }
    app.vezuna.ui.more.MorePlatform.shareText = { text, _ ->
        platform.darwin.dispatch_async(platform.darwin.dispatch_get_main_queue()) {
            val scenes = platform.UIKit.UIApplication.sharedApplication.connectedScenes
            val root = scenes.firstNotNullOfOrNull { scene ->
                (scene as? platform.UIKit.UIWindowScene)?.windows?.firstNotNullOfOrNull { w ->
                    (w as? platform.UIKit.UIWindow)?.takeIf { it.isKeyWindow() }?.rootViewController
                }
            }
            val top = generateSequence(root) { it.presentedViewController }.lastOrNull()
            if (top != null) {
                val sheet = platform.UIKit.UIActivityViewController(activityItems = listOf(text), applicationActivities = null)
                top.presentViewController(sheet, animated = true, completion = null)
            }
        }
    }
}

/** Reduce Motion, followed live through its change notification. */
@androidx.compose.runtime.Composable
private fun rememberReduceMotion(): Boolean {
    var reduce by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(platform.UIKit.UIAccessibilityIsReduceMotionEnabled()) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        val center = platform.Foundation.NSNotificationCenter.defaultCenter
        val token = center.addObserverForName(platform.UIKit.UIAccessibilityReduceMotionStatusDidChangeNotification, null, platform.Foundation.NSOperationQueue.mainQueue) { _ ->
            reduce = platform.UIKit.UIAccessibilityIsReduceMotionEnabled()
        }
        onDispose { center.removeObserver(token) }
    }
    return reduce
}


/** CLOCK_MONOTONIC on Darwin keeps counting while the device sleeps and ignores wall-clock changes. */
@OptIn(ExperimentalForeignApi::class)
private fun monotonicMillis(): Long = memScoped {
    val now = alloc<platform.posix.timespec>()
    check(platform.posix.clock_gettime(platform.posix.CLOCK_MONOTONIC.toUInt(), now.ptr) == 0) { "monotonic clock unavailable" }
    now.tv_sec * 1000L + now.tv_nsec / 1_000_000L
}

private fun composeBackupFiles(native: NativeBackupFiles) = BackupFileAccess(
    pick = { suspendCancellableCoroutine { continuation -> native.pickBackup { bytes -> if (continuation.isActive) continuation.resume(bytes) } } },
    save = { fileName, bytes ->
        suspendCancellableCoroutine { continuation -> native.saveBackup(fileName, bytes) { saved -> if (continuation.isActive) continuation.resume(saved) } }
    },
    // Last-backup record (#69): UserDefaults, never the vault, so it holds no health data.
    loadHistory = { NSUserDefaults.standardUserDefaults.stringForKey(BACKUP_HISTORY_KEY) },
    saveHistory = { NSUserDefaults.standardUserDefaults.setObject(it, BACKUP_HISTORY_KEY) },
)

private const val BACKUP_HISTORY_KEY = "vezuna.lastBackup"

/** [onRestore] runs after the chosen backup is parked in [IosRuntime.pendingRestore]; the shell then resets the vault. */
fun makeVaultRecoveryViewController(onRetry: () -> Unit, onReset: () -> Unit, onRestore: () -> Unit): UIViewController = ComposeUIViewController {
    val state by IosRuntime.vaultState.collectAsState()
    val files = IosRuntime.backupFiles?.let(::composeBackupFiles)
    val recovery = files?.let {
        BackupRecovery(BackupService(), it) { members ->
            IosRuntime.pendingRestore = members
            onRestore()
        }
    }
    AppLockHost(IosRuntime.appLock) { VaultGate(state, onRetry, onReset, recovery) {} }
}

// These accessors keep Compose construction in this module while the runtime fields remain encapsulated.
private fun IosRuntime.controllerForCompose(): AppController = IosRuntime.controller
private fun IosRuntime.composeScope(): CoroutineScope = IosRuntime.scope
