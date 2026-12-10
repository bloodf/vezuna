package app.vezuna.health

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.HeightRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.AggregateGroupByDurationRequest
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.ChangesTokenRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import app.vezuna.domain.HealthMetricKind
import app.vezuna.domain.HealthMetricReading
import app.vezuna.domain.HeartRateBucket
import app.vezuna.domain.StepsDay
import app.vezuna.domain.VitalsBatch
import app.vezuna.domain.WeightReading
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Period
import java.time.ZoneId
import kotlin.reflect.KClass

private val ReadHeartRatePermission = HealthPermission.getReadPermission(HeartRateRecord::class)
private val ReadStepsPermission = HealthPermission.getReadPermission(StepsRecord::class)
private val ReadWeightPermission = HealthPermission.getReadPermission(WeightRecord::class)
private val ReadBloodPressurePermission = HealthPermission.getReadPermission(BloodPressureRecord::class)
private val ReadOxygenSaturationPermission = HealthPermission.getReadPermission(OxygenSaturationRecord::class)
private val ReadSleepPermission = HealthPermission.getReadPermission(SleepSessionRecord::class)
private val ReadRestingHeartRatePermission = HealthPermission.getReadPermission(RestingHeartRateRecord::class)
private val ReadBloodGlucosePermission = HealthPermission.getReadPermission(BloodGlucoseRecord::class)
private val ReadBodyTemperaturePermission = HealthPermission.getReadPermission(BodyTemperatureRecord::class)
private val ReadRespiratoryRatePermission = HealthPermission.getReadPermission(RespiratoryRateRecord::class)
private val ReadActiveCaloriesPermission = HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class)
private val ReadTotalCaloriesPermission = HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class)
private val ReadDistancePermission = HealthPermission.getReadPermission(DistanceRecord::class)
private val ReadHeightPermission = HealthPermission.getReadPermission(HeightRecord::class)
private val ReadBodyFatPermission = HealthPermission.getReadPermission(BodyFatRecord::class)
private val ReadHrvPermission = HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class)

val VezunaHealthPermissions: Set<String> = setOf(
    ReadHeartRatePermission,
    ReadStepsPermission,
    ReadWeightPermission,
    ReadBloodPressurePermission,
    ReadOxygenSaturationPermission,
    ReadSleepPermission,
    ReadRestingHeartRatePermission,
    ReadBloodGlucosePermission,
    ReadBodyTemperaturePermission,
    ReadRespiratoryRatePermission,
    ReadActiveCaloriesPermission,
    ReadTotalCaloriesPermission,
    ReadDistancePermission,
    ReadHeightPermission,
    ReadBodyFatPermission,
    ReadHrvPermission,
)

/**
 * Reads aggregates for steps/heart rate/calories/distance and paginated clinical & smartwatch records
 * (sleep stages, weight, blood pressure, SpO2, resting HR, HRV, glucose, body temperature, respiratory
 * rate, height, body fat) from Health Connect. Partial permission grants are supported: every metric is
 * read only when its read permission was granted.
 */
class AndroidHealthConnectImporter(private val context: Context) : WeightChangesSource {
    // In-memory evidence only. Restored containers and cold starts cannot establish provider-store continuity.
    private val weightSession = WeightSourceSession()
    private val client: HealthConnectClient get() = HealthConnectClient.getOrCreate(context)

    fun sdkStatus(): Int = HealthConnectClient.getSdkStatus(context)

    suspend fun hasPermissions(): Boolean =
        sdkStatus() == HealthConnectClient.SDK_AVAILABLE &&
            client.permissionController.getGrantedPermissions().any { it in VezunaHealthPermissions }

    suspend fun requestedPermissions(): Set<String> {
        if (sdkStatus() != HealthConnectClient.SDK_AVAILABLE) return VezunaHealthPermissions
        val historyAvailable = runCatching {
            client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        }.getOrDefault(false)
        return if (historyAvailable) VezunaHealthPermissions + HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY else VezunaHealthPermissions
    }

    suspend fun missingPermissions(): Set<String> = requestedPermissions() - grantedPermissions()

    private suspend fun grantedPermissions(): Set<String> =
        if (sdkStatus() == HealthConnectClient.SDK_AVAILABLE) client.permissionController.getGrantedPermissions() else emptySet()

    override suspend fun read(request: VitalsReadRequest): VitalsBatch {
        check(sdkStatus() == HealthConnectClient.SDK_AVAILABLE) { "Health Connect is not available on this device" }
        val granted = grantedPermissions()
        check(granted.any { it in VezunaHealthPermissions }) { "Read-only Health Connect permissions have not been granted" }
        val zone = ZoneId.of(request.zone.id)
        val now = request.now?.let { Instant.ofEpochMilli(it.toEpochMilliseconds()) } ?: Instant.now()
        val windowStart = request.replaceFrom.toJava().atStartOfDay(zone).toInstant()
        // For sparse clinical & smartwatch metrics (sleep, SpO2, BP, HRV, etc.), read back further so
        // newly granted permissions pick up historical watch data even when lastSync is recent.
        val hasHistory = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in granted
        val lookbackDays = if (hasHistory) 365L else 90L
        val metricsStart = minOf(windowStart, now.minus(Duration.ofDays(lookbackDays)))
        val steps = if (ReadStepsPermission in granted) runCatching { readSteps(request, zone, now) }.getOrElse { Mapped(emptyList(), 0) } else Mapped(emptyList(), 0)
        val heart = if (ReadHeartRatePermission in granted) runCatching { readHeartRate(windowStart, now) }.getOrElse { Mapped(emptyList(), 0) } else Mapped(emptyList(), 0)
        val extra = readAdditionalMetrics(granted, request, zone, metricsStart, now)
        return VitalsBatch(
            replaceFrom = request.replaceFrom,
            steps = steps.items,
            heartRate = heart.items,
            metrics = extra.items,
            skipped = steps.skipped + heart.skipped + extra.skipped,
        )
    }

    private class Mapped<T>(val items: List<T>, val skipped: Int)

    private suspend fun <T : Record> readAllRecords(
        recordType: KClass<T>,
        range: TimeRangeFilter,
        maxPages: Int = 20,
    ): List<T> {
        val out = mutableListOf<T>()
        var pageToken: String? = null
        var pages = 0
        while (pages < maxPages) {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = recordType,
                    timeRangeFilter = range,
                    pageToken = pageToken,
                    pageSize = 500,
                ),
            )
            out += response.records
            val next = response.pageToken
            if (next.isNullOrBlank() || next == pageToken) break
            pageToken = next
            pages++
        }
        return out
    }

    private suspend fun readAdditionalMetrics(
        granted: Set<String>,
        request: VitalsReadRequest,
        zone: ZoneId,
        start: Instant,
        end: Instant,
    ): Mapped<HealthMetricReading> {
        val items = mutableListOf<HealthMetricReading>()
        var skipped = 0
        val range = TimeRangeFilter.between(start, end)
        val localStart = LocalDateTime.ofInstant(start, zone).toLocalDate().atStartOfDay()
        val localEnd = LocalDateTime.ofInstant(end, zone)

        fun add(recordId: String, kind: HealthMetricKind, at: Instant, value: Double) {
            val mapped = HealthMetricReading.ofOrNull(recordId, kind, at.toKotlin(), value)
            if (mapped != null) items += mapped else skipped++
        }

        if (ReadBloodPressurePermission in granted) {
            runCatching {
                readAllRecords(BloodPressureRecord::class, range).forEach { rec ->
                    add("${rec.metadata.id}-sys", HealthMetricKind.BLOOD_PRESSURE_SYSTOLIC, rec.time, rec.systolic.inMillimetersOfMercury)
                    add("${rec.metadata.id}-dia", HealthMetricKind.BLOOD_PRESSURE_DIASTOLIC, rec.time, rec.diastolic.inMillimetersOfMercury)
                }
            }
        }
        if (ReadOxygenSaturationPermission in granted) {
            runCatching {
                readAllRecords(OxygenSaturationRecord::class, range).forEach { rec ->
                    add(rec.metadata.id, HealthMetricKind.OXYGEN_SATURATION, rec.time, rec.percentage.value)
                }
            }
        }
        if (ReadSleepPermission in granted) {
            runCatching {
                readAllRecords(SleepSessionRecord::class, range).forEach { rec ->
                    val asleepSeconds = if (rec.stages.isNotEmpty()) {
                        rec.stages
                            .filter { it.stage != SleepSessionRecord.STAGE_TYPE_AWAKE && it.stage != SleepSessionRecord.STAGE_TYPE_OUT_OF_BED }
                            .sumOf { Duration.between(it.startTime, it.endTime).seconds.coerceAtLeast(0L) }
                    } else 0L
                    val totalSeconds = if (asleepSeconds > 0L) asleepSeconds else Duration.between(rec.startTime, rec.endTime).seconds
                    val hours = totalSeconds / 3600.0
                    add(rec.metadata.id, HealthMetricKind.SLEEP_HOURS, rec.endTime, hours)
                }
            }
        }
        if (ReadRestingHeartRatePermission in granted) {
            runCatching {
                readAllRecords(RestingHeartRateRecord::class, range).forEach { rec ->
                    add(rec.metadata.id, HealthMetricKind.RESTING_HEART_RATE, rec.time, rec.beatsPerMinute.toDouble())
                }
            }
        }
        if (ReadHrvPermission in granted) {
            runCatching {
                readAllRecords(HeartRateVariabilityRmssdRecord::class, range).forEach { rec ->
                    add(rec.metadata.id, HealthMetricKind.HRV_RMSSD_MS, rec.time, rec.heartRateVariabilityMillis)
                }
            }
        }
        if (ReadBloodGlucosePermission in granted) {
            runCatching {
                readAllRecords(BloodGlucoseRecord::class, range).forEach { rec ->
                    add(rec.metadata.id, HealthMetricKind.BLOOD_GLUCOSE, rec.time, rec.level.inMilligramsPerDeciliter)
                }
            }
        }
        if (ReadBodyTemperaturePermission in granted) {
            runCatching {
                readAllRecords(BodyTemperatureRecord::class, range).forEach { rec ->
                    add(rec.metadata.id, HealthMetricKind.BODY_TEMPERATURE, rec.time, rec.temperature.inCelsius)
                }
            }
        }
        if (ReadRespiratoryRatePermission in granted) {
            runCatching {
                readAllRecords(RespiratoryRateRecord::class, range).forEach { rec ->
                    add(rec.metadata.id, HealthMetricKind.RESPIRATORY_RATE, rec.time, rec.rate)
                }
            }
        }
        if (ReadActiveCaloriesPermission in granted) {
            runCatching {
                client.aggregateGroupByPeriod(
                    AggregateGroupByPeriodRequest(setOf(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL), TimeRangeFilter.between(localStart, localEnd), Period.ofDays(1)),
                ).forEach { group ->
                    val kcal = group.result[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories ?: return@forEach
                    val dayInstant = group.startTime.atZone(zone).toInstant()
                    add("kcal-${group.startTime.toLocalDate()}", HealthMetricKind.ACTIVE_CALORIES, dayInstant, kcal)
                }
            }
        }
        if (ReadTotalCaloriesPermission in granted) {
            runCatching {
                client.aggregateGroupByPeriod(
                    AggregateGroupByPeriodRequest(setOf(TotalCaloriesBurnedRecord.ENERGY_TOTAL), TimeRangeFilter.between(localStart, localEnd), Period.ofDays(1)),
                ).forEach { group ->
                    val kcal = group.result[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories ?: return@forEach
                    val dayInstant = group.startTime.atZone(zone).toInstant()
                    add("totalkcal-${group.startTime.toLocalDate()}", HealthMetricKind.TOTAL_CALORIES, dayInstant, kcal)
                }
            }
        }
        if (ReadDistancePermission in granted) {
            runCatching {
                client.aggregateGroupByPeriod(
                    AggregateGroupByPeriodRequest(setOf(DistanceRecord.DISTANCE_TOTAL), TimeRangeFilter.between(localStart, localEnd), Period.ofDays(1)),
                ).forEach { group ->
                    val km = group.result[DistanceRecord.DISTANCE_TOTAL]?.inKilometers ?: return@forEach
                    val dayInstant = group.startTime.atZone(zone).toInstant()
                    add("dist-${group.startTime.toLocalDate()}", HealthMetricKind.DISTANCE_KM, dayInstant, km)
                }
            }
        }
        if (ReadHeightPermission in granted) {
            runCatching {
                readAllRecords(HeightRecord::class, range).forEach { rec ->
                    add(rec.metadata.id, HealthMetricKind.HEIGHT_CM, rec.time, rec.height.inMeters * 100.0)
                }
            }
        }
        if (ReadBodyFatPermission in granted) {
            runCatching {
                readAllRecords(BodyFatRecord::class, range).forEach { rec ->
                    add(rec.metadata.id, HealthMetricKind.BODY_FAT_PERCENT, rec.time, rec.percentage.value)
                }
            }
        }
        return Mapped(items, skipped)
    }

    private suspend fun readSteps(request: VitalsReadRequest, zone: ZoneId, now: Instant): Mapped<StepsDay> {
        val start = request.replaceFrom.toJava().atStartOfDay()
        val end = LocalDateTime.ofInstant(now, zone)
        val groups = client.aggregateGroupByPeriod(
            AggregateGroupByPeriodRequest(setOf(StepsRecord.COUNT_TOTAL), TimeRangeFilter.between(start, end), Period.ofDays(1)),
        )
        val mapped = groups.mapNotNull { group ->
            val total = group.result[StepsRecord.COUNT_TOTAL] ?: return@mapNotNull null
            StepsDay.ofOrNull(group.startTime.toLocalDate().toKotlin(), total)
        }
        val present = groups.count { it.result[StepsRecord.COUNT_TOTAL] != null }
        return Mapped(mapped, present - mapped.size)
    }

    private suspend fun readHeartRate(start: Instant, end: Instant): Mapped<HeartRateBucket> {
        val metrics = setOf(HeartRateRecord.BPM_MIN, HeartRateRecord.BPM_AVG, HeartRateRecord.BPM_MAX)
        val groups = client.aggregateGroupByDuration(
            AggregateGroupByDurationRequest(metrics, TimeRangeFilter.between(start, end), Duration.ofHours(1)),
        ).filter { it.result[HeartRateRecord.BPM_AVG] != null } // hours without readings
        val mapped = groups.mapNotNull { group ->
            HeartRateBucket.ofOrNull(
                group.startTime.toKotlin(),
                group.result[HeartRateRecord.BPM_MIN]?.toDouble() ?: return@mapNotNull null,
                group.result[HeartRateRecord.BPM_AVG]?.toDouble() ?: return@mapNotNull null,
                group.result[HeartRateRecord.BPM_MAX]?.toDouble() ?: return@mapNotNull null,
            )
        }
        return Mapped(mapped, groups.size - mapped.size)
    }

    override suspend fun weightAccess(): WeightAccess {
        val granted = grantedPermissions()
        if (granted.none { it in VezunaHealthPermissions }) throw SecurityException("Health Connect read access unavailable")
        val historyAvailable = client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        return WeightAccess(history = historyAvailable && HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in granted)
    }

    override fun bindWeightTarget(profileId: String) = weightSession.bindTarget(profileId)
    override fun weightSource(token: String): WeightSource = weightSession.baselineAcquired(token)
    override fun weightClaim(source: WeightSource): SourceClaim = weightSession.claim(source)

    override suspend fun weightToken(): String {
        if (ReadWeightPermission !in grantedPermissions()) return "no-weight-permission"
        return client.getChangesToken(ChangesTokenRequest(setOf(WeightRecord::class)))
    }

    override suspend fun weightSnapshot(from: kotlin.time.Instant, until: kotlin.time.Instant, pageToken: String?, pageSize: Int): WeightSnapshotPage {
        if (ReadWeightPermission !in grantedPermissions()) return WeightSnapshotPage(emptyList(), null)
        val response = client.readRecords(
            ReadRecordsRequest(
                WeightRecord::class,
                TimeRangeFilter.between(Instant.ofEpochMilli(from.toEpochMilliseconds()), Instant.ofEpochMilli(until.toEpochMilliseconds())),
                pageToken = pageToken,
                pageSize = pageSize,
            ),
        )
        return WeightSnapshotPage(response.records.map { WeightMutation.Upsert(WeightReading(it.metadata.id, it.time.toKotlin(), it.weight.inKilograms)) }, response.pageToken)
    }

    override suspend fun weightChanges(token: String): WeightChangesPage {
        if (ReadWeightPermission !in grantedPermissions() || token == "no-weight-permission") {
            return WeightChangesPage(emptyList(), "no-weight-permission", hasMore = false, expired = false)
        }
        val response = client.getChanges(token)
        // Expired response payloads are intentionally not even decoded into clinical mutations.
        val mutations = if (response.changesTokenExpired) emptyList() else response.changes.map { change ->
            when (change) {
                is DeletionChange -> WeightMutation.Delete(change.recordId)
                is UpsertionChange -> {
                    val record = change.record as? WeightRecord ?: error("Non-weight record on weight-only token")
                    WeightMutation.Upsert(WeightReading(record.metadata.id, record.time.toKotlin(), record.weight.inKilograms))
                }
                else -> error("Unknown Health Connect change")
            }
        }
        return WeightChangesPage(mutations, response.nextChangesToken, response.hasMore, response.changesTokenExpired)
    }

    private fun Instant.toKotlin() = kotlin.time.Instant.fromEpochMilliseconds(toEpochMilli())
    private fun LocalDate.toKotlin() = kotlinx.datetime.LocalDate(year, monthValue, dayOfMonth)
    private fun kotlinx.datetime.LocalDate.toJava(): LocalDate = LocalDate.of(year, monthNumber, dayOfMonth)
}

class HealthConnectPermissionFlow internal constructor(
    register: ((Set<String>) -> Unit) -> (Set<String>) -> Unit,
    onComplete: (Boolean) -> Unit,
) {
    constructor(activity: ComponentActivity, onComplete: (Boolean) -> Unit) : this(
        register = { callback ->
            val launcher = activity.registerForActivityResult(
                androidx.health.connect.client.PermissionController.createRequestPermissionResultContract(),
                callback,
            )
            val launch: (Set<String>) -> Unit = { permissions -> launcher.launch(permissions) }
            launch
        },
        onComplete = onComplete,
    )

    private val launch = register { granted -> onComplete(granted.any { it in VezunaHealthPermissions }) }

    fun request(permissions: Set<String> = VezunaHealthPermissions) = launch(permissions)
}
