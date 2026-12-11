package app.vezuna.domain

import kotlinx.datetime.DateTimeUnit
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.days

@Serializable
enum class VitalMetric { HEART_RATE_BPM, STEPS, WEIGHT_KG }

/** Additional device health metrics imported read-only from Google Health Connect and Apple HealthKit. */
@Serializable
enum class HealthMetricKind {
    BLOOD_PRESSURE_SYSTOLIC,
    BLOOD_PRESSURE_DIASTOLIC,
    OXYGEN_SATURATION,
    SLEEP_HOURS,
    RESTING_HEART_RATE,
    BLOOD_GLUCOSE,
    BODY_TEMPERATURE,
    RESPIRATORY_RATE,
    ACTIVE_CALORIES,
    DISTANCE_KM,
    HEIGHT_CM,
    BODY_FAT_PERCENT,
    HRV_RMSSD_MS,
    TOTAL_CALORIES,
    EXERCISE_MINUTES,
    VO2_MAX,
    FLOORS_CLIMBED,
    ELEVATION_GAINED_M,
    HYDRATION_LITERS,
    DIETARY_CALORIES,
    BASAL_METABOLIC_RATE,
    LEAN_BODY_MASS_KG,
    BONE_MASS_KG,
    BODY_WATER_MASS_KG,
    BASAL_BODY_TEMPERATURE,
    SKIN_TEMPERATURE_DELTA,
    MINDFULNESS_MINUTES,
    SPEED_KMH,
    POWER_WATTS,
    WHEELCHAIR_PUSHES,
    MENSTRUATION_FLOW,
}

@Serializable
data class HealthMetricReading(
    val recordId: String,
    val kind: HealthMetricKind,
    val time: Instant,
    val value: Double,
) {
    companion object {
        fun ofOrNull(recordId: String, kind: HealthMetricKind, time: Instant, value: Double): HealthMetricReading? {
            if (recordId.isBlank() || !value.isFinite()) return null
            val valid = when (kind) {
                HealthMetricKind.BLOOD_PRESSURE_SYSTOLIC -> value in 40.0..300.0
                HealthMetricKind.BLOOD_PRESSURE_DIASTOLIC -> value in 20.0..200.0
                HealthMetricKind.OXYGEN_SATURATION -> value in 50.0..100.0
                HealthMetricKind.SLEEP_HOURS -> value in 0.05..24.0
                HealthMetricKind.RESTING_HEART_RATE -> value in 25.0..220.0
                HealthMetricKind.BLOOD_GLUCOSE -> value in 20.0..1000.0
                HealthMetricKind.BODY_TEMPERATURE -> value in 30.0..45.0
                HealthMetricKind.RESPIRATORY_RATE -> value in 4.0..80.0
                HealthMetricKind.ACTIVE_CALORIES -> value in 0.0..25_000.0
                HealthMetricKind.DISTANCE_KM -> value in 0.0..500.0
                HealthMetricKind.HEIGHT_CM -> value in 30.0..275.0
                HealthMetricKind.BODY_FAT_PERCENT -> value in 1.0..75.0
                HealthMetricKind.HRV_RMSSD_MS -> value in 1.0..500.0
                HealthMetricKind.TOTAL_CALORIES -> value in 0.0..25_000.0
                HealthMetricKind.EXERCISE_MINUTES -> value in 0.0..1440.0
                HealthMetricKind.VO2_MAX -> value in 5.0..100.0
                HealthMetricKind.FLOORS_CLIMBED -> value in 0.0..5000.0
                HealthMetricKind.ELEVATION_GAINED_M -> value in 0.0..30_000.0
                HealthMetricKind.HYDRATION_LITERS -> value in 0.0..30.0
                HealthMetricKind.DIETARY_CALORIES -> value in 0.0..25_000.0
                HealthMetricKind.BASAL_METABOLIC_RATE -> value in 300.0..10_000.0
                HealthMetricKind.LEAN_BODY_MASS_KG -> value in 5.0..300.0
                HealthMetricKind.BONE_MASS_KG -> value in 0.5..25.0
                HealthMetricKind.BODY_WATER_MASS_KG -> value in 5.0..200.0
                HealthMetricKind.BASAL_BODY_TEMPERATURE -> value in 30.0..45.0
                HealthMetricKind.SKIN_TEMPERATURE_DELTA -> value in -10.0..10.0
                HealthMetricKind.MINDFULNESS_MINUTES -> value in 0.1..1440.0
                HealthMetricKind.SPEED_KMH -> value in 0.0..120.0
                HealthMetricKind.POWER_WATTS -> value in 0.0..3000.0
                HealthMetricKind.WHEELCHAIR_PUSHES -> value in 0.0..500_000.0
                HealthMetricKind.MENSTRUATION_FLOW -> value in 0.0..4.0
            }
            return if (valid) HealthMetricReading(recordId, kind, time, value) else null
        }
    }
}

/** Steps for one local day, as aggregated (and de-duplicated across sources) by the platform. */
@Serializable
data class StepsDay(val date: LocalDate, val count: Long) {
    companion object {
        fun ofOrNull(date: LocalDate, count: Long): StepsDay? = if (count in 0..MAX_STEPS) StepsDay(date, count) else null
        private const val MAX_STEPS = 1_000_000L
    }
}

/** Heart-rate statistics for one hour starting at [start]. */
@Serializable
data class HeartRateBucket(val start: Instant, val min: Double, val avg: Double, val max: Double) {
    companion object {
        fun ofOrNull(start: Instant, min: Double, avg: Double, max: Double): HeartRateBucket? =
            if (validRate(min, avg, max)) HeartRateBucket(start, min, avg, max) else null
    }
}

/**
 * Heart-rate statistics for a whole local day. Hourly buckets older than [DeviceVitals.RAW_DAYS] roll up into this;
 * [count] is the number of hourly buckets covered, and [avg] is their unweighted mean on every platform.
 */
@Serializable
data class HeartRateDay(val date: LocalDate, val min: Double, val avg: Double, val max: Double, val count: Int)

@Serializable
data class WeightReading(val recordId: String, val time: Instant, val kg: Double) {
    companion object {
        fun ofOrNull(recordId: String, time: Instant, kg: Double): WeightReading? =
            if (recordId.isNotBlank() && kg.isFinite() && kg in 1.0..700.0) WeightReading(recordId, time, kg) else null
    }
}

private fun validRate(min: Double, avg: Double, max: Double) =
    min.isFinite() && avg.isFinite() && max.isFinite() && min >= 20 && max <= 300 && min <= avg && avg <= max

/** Raw sample of the first (never released) vitals format; only decoded so it can be migrated. */
@Serializable
data class VitalSample(val recordId: String, val metric: VitalMetric, val value: Double, val start: Instant, val end: Instant)

@Serializable
data class VitalDailySummary(val metric: VitalMetric, val date: LocalDate, val value: Double, val count: Int)

@Serializable
data class ProfileVitals(
    val steps: List<StepsDay> = emptyList(),
    val heartRateHourly: List<HeartRateBucket> = emptyList(),
    val heartRateDaily: List<HeartRateDay> = emptyList(),
    val weights: List<WeightReading> = emptyList(),
    val lastSync: Instant? = null,
    val samples: List<VitalSample> = emptyList(),
    val dailySummaries: List<VitalDailySummary> = emptyList(),
    val metrics: List<HealthMetricReading> = emptyList(),
) {
    val isEmpty: Boolean get() = steps.isEmpty() && heartRateHourly.isEmpty() && heartRateDaily.isEmpty() && weights.isEmpty() && samples.isEmpty() &&
        dailySummaries.isEmpty() && metrics.isEmpty()

    /**
     * Moves the raw first-format samples into the current representation. Raw steps and heart rate are dropped:
     * they could contain overlapping sources and the next sync re-reads the recent window from the platform.
     */
    fun migrated(): ProfileVitals = if (samples.isEmpty() && dailySummaries.isEmpty()) this else copy(
        weights = (weights + samples.filter { it.metric == VitalMetric.WEIGHT_KG }.mapNotNull { WeightReading.ofOrNull(it.recordId, it.start, it.value) })
            .distinctBy { it.recordId },
        samples = emptyList(),
        dailySummaries = emptyList(),
    )
}

/**
 * Everything read from the platform for one sync. Steps, heart rate and weights dated on or after [replaceFrom]
 * REPLACE what is stored for that window (so deletions reconcile); older weights are only added by record id.
 * [skipped] counts platform values rejected at the mapping boundary.
 */
data class VitalsBatch(
    val replaceFrom: LocalDate,
    val steps: List<StepsDay> = emptyList(),
    val heartRate: List<HeartRateBucket> = emptyList(),
    val weights: List<WeightReading> = emptyList(),
    val deletedWeightIds: List<String> = emptyList(),
    val skipped: Int = 0,
    /** False for data that was not read from the platform (migrations), so the next sync still reads the full first window. */
    val markSynced: Boolean = true,
    val metrics: List<HealthMetricReading> = emptyList(),
) {
    companion object {
        /** A [replaceFrom] that replaces nothing: the batch is only merged into what is stored. */
        val MERGE_ONLY = LocalDate(9999, 12, 31)
    }
}

/** A successfully completed aggregate read. This operation cannot carry weights or weight continuation. */
data class AggregateWindow(
    val replaceFrom: LocalDate,
    val steps: List<StepsDay>,
    val heartRate: List<HeartRateBucket>,
    val now: Instant,
    val zone: TimeZone,
    val metrics: List<HealthMetricReading> = emptyList(),
)

/** Device health data belongs to one linked profile (default: the first created); others never receive it. */
object HealthLink {
    fun resolve(linkedId: String?, profiles: List<Profile>): String? =
        profiles.firstOrNull { it.profileId == linkedId }?.profileId
            ?: profiles.minWithOrNull(compareBy({ it.createdAt }, { it.profileId }))?.profileId
}

/** Which days a sync re-reads. Late data and deletions inside the trailing window heal on the next sync. */
object VitalsWindow {
    const val TRAILING_DAYS = 7
    const val FIRST_DAYS = 30

    // Health Connect without READ_HEALTH_DATA_HISTORY only serves data from 30 days before the first grant,
    // so a one-year weight read returns what is available and nothing older.
    const val FIRST_WEIGHT_DAYS = 365

    fun replaceFrom(lastSync: Instant?, now: Instant, zone: TimeZone): LocalDate {
        val today = now.toLocalDateTime(zone).date
        val floor = today.minus(FIRST_DAYS, DateTimeUnit.DAY)
        if (lastSync == null) return floor
        return maxOf(lastSync.toLocalDateTime(zone).date.minus(TRAILING_DAYS, DateTimeUnit.DAY), floor)
    }

    fun weightsFrom(lastSync: Instant?, now: Instant, zone: TimeZone): LocalDate =
        if (lastSync == null) now.toLocalDateTime(zone).date.minus(FIRST_WEIGHT_DAYS, DateTimeUnit.DAY) else replaceFrom(lastSync, now, zone)
}

object DeviceVitals {
    const val RAW_DAYS = 31
    const val RETENTION_DAYS = 365

    /** Preserves weights, legacy samples and legacy summaries exactly; never migrates whole vitals. */
    fun ingestAggregates(stored: ProfileVitals, window: AggregateWindow): ProfileVitals {
        val through = window.now.toLocalDateTime(window.zone).date
        require(window.steps.all { it.date >= window.replaceFrom && it.date <= through && StepsDay.ofOrNull(it.date, it.count) != null }) { "Steps outside completed window" }
        require(window.heartRate.all { it.start <= window.now && it.start.toLocalDateTime(window.zone).date >= window.replaceFrom && HeartRateBucket.ofOrNull(it.start, it.min, it.avg, it.max) != null }) { "Heart rate outside completed window" }
        val cutoff = window.now - RAW_DAYS.days
        val steps = (stored.steps.filter { it.date < window.replaceFrom } + window.steps)
            .associateBy { it.date }.values.toList()
        // Stored stale hours still roll up if a rebuild replaces a window older than the raw cutoff.
        // Re-read stale hours are ignored, so a repeated window cannot roll them up twice.
        val hourly = (stored.heartRateHourly.filter {
            it.start < cutoff || it.start.toLocalDateTime(window.zone).date < window.replaceFrom
        } + window.heartRate.filter { it.start >= cutoff }).associateBy { it.start }.values.toList()
        val incomingKinds = window.metrics.map { it.kind }.toSet()
        val mergedMetrics = (stored.metrics.filter {
            it.kind !in incomingKinds || it.time.toLocalDateTime(window.zone).date < window.replaceFrom
        } + window.metrics).associateBy { it.kind to it.recordId }.values.toList()
        return retainAggregates(stored.copy(steps = steps, heartRateHourly = hourly, metrics = mergedMetrics, lastSync = window.now), window.now, window.zone)
    }

    fun ingest(stored: ProfileVitals, batch: VitalsBatch, now: Instant, zone: TimeZone): ProfileVitals {
        val current = stored.migrated()
        val from = batch.replaceFrom
        val hourCutoff = now - RAW_DAYS.days
        val steps = (current.steps.filter { it.date < from } + batch.steps).associateBy { it.date }.values
        // Hourly buckets older than the raw window would be rolled up again on every re-read, so they are not accepted.
        val hourly = (current.heartRateHourly.filter { it.start.toLocalDateTime(zone).date < from } + batch.heartRate.filter { it.start >= hourCutoff })
            .associateBy { it.start }.values
        val replacedIds = (batch.weights.map { it.recordId } + batch.deletedWeightIds).toSet()
        val weights = (current.weights.filter { it.recordId !in replacedIds && it.time.toLocalDateTime(zone).date < from } + batch.weights)
            .associateBy { it.recordId }.values
        val incomingKinds = batch.metrics.map { it.kind }.toSet()
        val metrics = (current.metrics.filter { it.kind !in incomingKinds || it.time.toLocalDateTime(zone).date < from } + batch.metrics)
            .associateBy { it.kind to it.recordId }.values
        return retain(current.copy(steps = steps.toList(), heartRateHourly = hourly.toList(), weights = weights.toList(), metrics = metrics.toList(), lastSync = if (batch.markSynced) now else current.lastSync), now, zone)
    }

    /** How many entries of [batch] are actually present in [result] (rejected or expired ones do not count). */
    fun storedCount(result: ProfileVitals, batch: VitalsBatch): Int {
        val steps = result.steps.map { it.date }.toSet()
        val hours = result.heartRateHourly.map { it.start }.toSet()
        val weights = result.weights.map { it.recordId }.toSet()
        val metrics = result.metrics.map { it.kind to it.recordId }.toSet()
        return batch.steps.count { it.date in steps } + batch.heartRate.count { it.start in hours } + batch.weights.count { it.recordId in weights } + batch.metrics.count { (it.kind to it.recordId) in metrics }
    }

    private fun retain(vitals: ProfileVitals, now: Instant, zone: TimeZone): ProfileVitals {
        val keepFrom = now.toLocalDateTime(zone).date.minus(RETENTION_DAYS, DateTimeUnit.DAY)
        return retainAggregates(vitals, now, zone).copy(
            weights = vitals.weights.filter { it.time.toLocalDateTime(zone).date >= keepFrom }.sortedBy { it.time },
        )
    }

    private fun retainAggregates(vitals: ProfileVitals, now: Instant, zone: TimeZone): ProfileVitals {
        val rawCutoff = now - RAW_DAYS.days
        val keepFrom = now.toLocalDateTime(zone).date.minus(RETENTION_DAYS, DateTimeUnit.DAY)
        val (stale, fresh) = vitals.heartRateHourly.partition { it.start < rawCutoff }
        val rolled = stale.groupBy { it.start.toLocalDateTime(zone).date }.map { (date, items) -> combine(date, items.map { it.toDay(date) }) }
        val daily = (vitals.heartRateDaily + rolled).groupBy { it.date }.map { (date, items) -> combine(date, items) }
        return vitals.copy(
            steps = vitals.steps.filter { it.date >= keepFrom }.sortedBy { it.date },
            heartRateHourly = fresh.sortedBy { it.start },
            heartRateDaily = daily.filter { it.date >= keepFrom }.sortedBy { it.date },
            metrics = vitals.metrics.filter { it.time.toLocalDateTime(zone).date >= keepFrom }.sortedBy { it.time },
        )
    }

    private fun HeartRateBucket.toDay(date: LocalDate) = HeartRateDay(date, min, avg, max, 1)

    private fun combine(date: LocalDate, items: List<HeartRateDay>): HeartRateDay {
        val count = items.sumOf { it.count }
        return HeartRateDay(date, items.minOf { it.min }, items.sumOf { it.avg * it.count } / count, items.maxOf { it.max }, count)
    }

    /** Chart points (epoch seconds, value): daily steps, daily average heart rate, every weight reading. */
    fun series(vitals: ProfileVitals, metric: VitalMetric, zone: TimeZone): List<Pair<Long, Double>> = when (metric) {
        VitalMetric.STEPS -> vitals.steps.sortedBy { it.date }.map { it.date.atStartOfDayIn(zone).epochSeconds to it.count.toDouble() }
        VitalMetric.WEIGHT_KG -> vitals.weights.sortedBy { it.time }.map { it.time.epochSeconds to it.kg }
        VitalMetric.HEART_RATE_BPM -> {
            val hourly = vitals.heartRateHourly.groupBy { it.start.toLocalDateTime(zone).date }.map { (date, items) -> combine(date, items.map { it.toDay(date) }) }
            (vitals.heartRateDaily + hourly).groupBy { it.date }.map { (date, items) -> combine(date, items) }
                .sortedBy { it.date }.map { it.date.atStartOfDayIn(zone).epochSeconds to it.avg }
        }
    }
}
