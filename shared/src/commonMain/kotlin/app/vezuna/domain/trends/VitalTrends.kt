package app.vezuna.domain.trends

import app.vezuna.domain.HealthMetricKind
import app.vezuna.domain.ProfileVitals
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

enum class VitalSeriesKind {
    STEPS,
    HEART_RATE_DAILY_AVERAGE,
    WEIGHT,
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
}

/** Device measurement trends. Display names are left to the UI (key off [VitalSeriesKind]); one record per day is assumed, the last wins. Steps and heart rate are daily summaries; weight and clinical device readings are dated individually. */
object VitalTrends {
    private val device = PointSource(PointSourceKind.DEVICE)

    fun series(
        kind: VitalSeriesKind,
        vitals: ProfileVitals,
        range: TrendRange,
        today: LocalDate,
        zone: TimeZone,
    ): HistorySeries {
        fun metricSeries(metricKind: HealthMetricKind, unit: String, decimals: Int? = null, granularity: Granularity = Granularity.READING): Triple<String, String, List<RawReading>> =
            Triple(
                kind.name,
                unit,
                vitals.metrics.filter { it.kind == metricKind }.map {
                    RawReading("${metricKind.name.lowercase()}-${it.recordId}", it.time.toLocalDateTime(zone).date, it.value, it.value, unit, decimals, null, device, granularity, it.time.toString())
                },
            )

        val (name, unit, raw) = when (kind) {
            VitalSeriesKind.STEPS -> Triple(kind.name, "count", vitals.steps.associateBy { it.date }.values.map {
                RawReading("steps-${it.date}", it.date, it.count.toDouble(), it.count.toDouble(), "count", 0, null, device, Granularity.DAILY_SUMMARY, "")
            })
            VitalSeriesKind.HEART_RATE_DAILY_AVERAGE -> Triple(kind.name, "bpm", vitals.heartRateDaily.associateBy { it.date }.values.map {
                RawReading("hr-${it.date}", it.date, it.avg, it.avg, "bpm", null, null, device, Granularity.DAILY_SUMMARY, "")
            })
            VitalSeriesKind.WEIGHT -> Triple(kind.name, "kg", vitals.weights.map {
                RawReading("weight-${it.recordId}", it.time.toLocalDateTime(zone).date, it.kg, it.kg, "kg", null, null, device, Granularity.READING, it.time.toString())
            })
            VitalSeriesKind.BLOOD_PRESSURE_SYSTOLIC -> metricSeries(HealthMetricKind.BLOOD_PRESSURE_SYSTOLIC, "mmHg", 0)
            VitalSeriesKind.BLOOD_PRESSURE_DIASTOLIC -> metricSeries(HealthMetricKind.BLOOD_PRESSURE_DIASTOLIC, "mmHg", 0)
            VitalSeriesKind.OXYGEN_SATURATION -> metricSeries(HealthMetricKind.OXYGEN_SATURATION, "%", 1)
            VitalSeriesKind.SLEEP_HOURS -> metricSeries(HealthMetricKind.SLEEP_HOURS, "h", 1, Granularity.DAILY_SUMMARY)
            VitalSeriesKind.RESTING_HEART_RATE -> metricSeries(HealthMetricKind.RESTING_HEART_RATE, "bpm", 0)
            VitalSeriesKind.BLOOD_GLUCOSE -> metricSeries(HealthMetricKind.BLOOD_GLUCOSE, "mg/dL", 0)
            VitalSeriesKind.BODY_TEMPERATURE -> metricSeries(HealthMetricKind.BODY_TEMPERATURE, "°C", 1)
            VitalSeriesKind.RESPIRATORY_RATE -> metricSeries(HealthMetricKind.RESPIRATORY_RATE, "rpm", 1)
            VitalSeriesKind.ACTIVE_CALORIES -> metricSeries(HealthMetricKind.ACTIVE_CALORIES, "kcal", 0, Granularity.DAILY_SUMMARY)
            VitalSeriesKind.DISTANCE_KM -> metricSeries(HealthMetricKind.DISTANCE_KM, "km", 2, Granularity.DAILY_SUMMARY)
            VitalSeriesKind.HEIGHT_CM -> metricSeries(HealthMetricKind.HEIGHT_CM, "cm", 1)
            VitalSeriesKind.BODY_FAT_PERCENT -> metricSeries(HealthMetricKind.BODY_FAT_PERCENT, "%", 1)
            VitalSeriesKind.HRV_RMSSD_MS -> metricSeries(HealthMetricKind.HRV_RMSSD_MS, "ms", 0)
            VitalSeriesKind.TOTAL_CALORIES -> metricSeries(HealthMetricKind.TOTAL_CALORIES, "kcal", 0, Granularity.DAILY_SUMMARY)
        }
        return TrendEngine.series(kind.name, name, unit, raw, range, today)
    }
}
