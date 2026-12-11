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
            VitalSeriesKind.EXERCISE_MINUTES -> metricSeries(HealthMetricKind.EXERCISE_MINUTES, "min", 0, Granularity.DAILY_SUMMARY)
            VitalSeriesKind.VO2_MAX -> metricSeries(HealthMetricKind.VO2_MAX, "mL/kg/min", 1)
            VitalSeriesKind.FLOORS_CLIMBED -> metricSeries(HealthMetricKind.FLOORS_CLIMBED, "floors", 0, Granularity.DAILY_SUMMARY)
            VitalSeriesKind.ELEVATION_GAINED_M -> metricSeries(HealthMetricKind.ELEVATION_GAINED_M, "m", 0, Granularity.DAILY_SUMMARY)
            VitalSeriesKind.HYDRATION_LITERS -> metricSeries(HealthMetricKind.HYDRATION_LITERS, "L", 2, Granularity.DAILY_SUMMARY)
            VitalSeriesKind.DIETARY_CALORIES -> metricSeries(HealthMetricKind.DIETARY_CALORIES, "kcal", 0, Granularity.DAILY_SUMMARY)
            VitalSeriesKind.BASAL_METABOLIC_RATE -> metricSeries(HealthMetricKind.BASAL_METABOLIC_RATE, "kcal/d", 0)
            VitalSeriesKind.LEAN_BODY_MASS_KG -> metricSeries(HealthMetricKind.LEAN_BODY_MASS_KG, "kg", 1)
            VitalSeriesKind.BONE_MASS_KG -> metricSeries(HealthMetricKind.BONE_MASS_KG, "kg", 2)
            VitalSeriesKind.BODY_WATER_MASS_KG -> metricSeries(HealthMetricKind.BODY_WATER_MASS_KG, "kg", 1)
            VitalSeriesKind.BASAL_BODY_TEMPERATURE -> metricSeries(HealthMetricKind.BASAL_BODY_TEMPERATURE, "°C", 2)
            VitalSeriesKind.SKIN_TEMPERATURE_DELTA -> metricSeries(HealthMetricKind.SKIN_TEMPERATURE_DELTA, "°C", 2)
            VitalSeriesKind.MINDFULNESS_MINUTES -> metricSeries(HealthMetricKind.MINDFULNESS_MINUTES, "min", 0, Granularity.DAILY_SUMMARY)
            VitalSeriesKind.SPEED_KMH -> metricSeries(HealthMetricKind.SPEED_KMH, "km/h", 1)
            VitalSeriesKind.POWER_WATTS -> metricSeries(HealthMetricKind.POWER_WATTS, "W", 0)
            VitalSeriesKind.WHEELCHAIR_PUSHES -> metricSeries(HealthMetricKind.WHEELCHAIR_PUSHES, "pushes", 0, Granularity.DAILY_SUMMARY)
            VitalSeriesKind.MENSTRUATION_FLOW -> metricSeries(HealthMetricKind.MENSTRUATION_FLOW, "level", 0)
        }
        return TrendEngine.series(kind.name, name, unit, raw, range, today)
    }
}
