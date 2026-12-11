package app.vezuna

import app.vezuna.domain.HealthMetricKind
import app.vezuna.domain.HealthMetricReading
import app.vezuna.domain.Profile
import app.vezuna.domain.ProfileData
import app.vezuna.domain.ProfileVitals
import app.vezuna.domain.trends.TrendRange
import app.vezuna.domain.trends.VitalSeriesKind
import app.vezuna.domain.trends.VitalTrends
import app.vezuna.health.NativeHealthBatch
import app.vezuna.health.NativeMetric
import app.vezuna.localization.ContentLanguage
import app.vezuna.ui.assistant.ScreenContextResolver
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class HealthMetricsExpansionTest {
    private val now = Instant.parse("2026-11-01T12:00:00Z")
    private val today = LocalDate(2026, 11, 1)

    @Test
    fun allExpandedHealthMetricKindsValidateAndMapToTrendsAndAiContext() {
        val sampleValues = mapOf(
            HealthMetricKind.BLOOD_PRESSURE_SYSTOLIC to 120.0,
            HealthMetricKind.BLOOD_PRESSURE_DIASTOLIC to 80.0,
            HealthMetricKind.OXYGEN_SATURATION to 98.0,
            HealthMetricKind.SLEEP_HOURS to 7.5,
            HealthMetricKind.RESTING_HEART_RATE to 58.0,
            HealthMetricKind.BLOOD_GLUCOSE to 92.0,
            HealthMetricKind.BODY_TEMPERATURE to 36.6,
            HealthMetricKind.RESPIRATORY_RATE to 14.0,
            HealthMetricKind.ACTIVE_CALORIES to 450.0,
            HealthMetricKind.DISTANCE_KM to 5.2,
            HealthMetricKind.HEIGHT_CM to 176.0,
            HealthMetricKind.BODY_FAT_PERCENT to 18.5,
            HealthMetricKind.HRV_RMSSD_MS to 62.0,
            HealthMetricKind.TOTAL_CALORIES to 2100.0,
            HealthMetricKind.EXERCISE_MINUTES to 45.0,
            HealthMetricKind.VO2_MAX to 46.5,
            HealthMetricKind.FLOORS_CLIMBED to 12.0,
            HealthMetricKind.ELEVATION_GAINED_M to 85.0,
            HealthMetricKind.HYDRATION_LITERS to 2.4,
            HealthMetricKind.DIETARY_CALORIES to 1950.0,
            HealthMetricKind.BASAL_METABOLIC_RATE to 1680.0,
            HealthMetricKind.LEAN_BODY_MASS_KG to 61.2,
            HealthMetricKind.BONE_MASS_KG to 3.4,
            HealthMetricKind.BODY_WATER_MASS_KG to 44.5,
            HealthMetricKind.BASAL_BODY_TEMPERATURE to 36.4,
            HealthMetricKind.SKIN_TEMPERATURE_DELTA to -0.3,
            HealthMetricKind.MINDFULNESS_MINUTES to 15.0,
            HealthMetricKind.SPEED_KMH to 6.4,
            HealthMetricKind.POWER_WATTS to 215.0,
            HealthMetricKind.WHEELCHAIR_PUSHES to 1200.0,
            HealthMetricKind.MENSTRUATION_FLOW to 2.0,
        )
        assertEquals(HealthMetricKind.entries.size, sampleValues.size)

        val readings = sampleValues.map { (kind, value) ->
            val reading = HealthMetricReading.ofOrNull("rec-${kind.name}", kind, now, value)
            assertNotNull(reading, "Expected valid reading for $kind")
            reading
        }

        // Reject out-of-range values
        assertNull(HealthMetricReading.ofOrNull("bad-vo2", HealthMetricKind.VO2_MAX, now, 250.0))
        assertNull(HealthMetricReading.ofOrNull("bad-skin", HealthMetricKind.SKIN_TEMPERATURE_DELTA, now, 25.0))
        assertNull(HealthMetricReading.ofOrNull("bad-hydr", HealthMetricKind.HYDRATION_LITERS, now, -1.0))

        // NativeHealthBatch decodes all 31 HealthMetricKind entries cleanly
        val batch = NativeHealthBatch(
            profileId = "p1",
            generation = 1L,
            zoneId = "UTC",
            replaceFromEpochSeconds = now.epochSeconds,
            metrics = sampleValues.map { (kind, value) ->
                NativeMetric("native-${kind.name}", kind.name, now.epochSeconds, value)
            },
        ).toBatch()
        assertEquals(HealthMetricKind.entries.size, batch.metrics.size)
        assertEquals(0, batch.skipped)

        // Every VitalSeriesKind backed by HealthMetricKind produces a non-empty series and AI context item
        val vitals = ProfileVitals(metrics = readings)
        val data = ProfileData(Profile("p1", "Ana", createdAt = now), vitals = vitals)
        for (kind in VitalSeriesKind.entries) {
            val series = VitalTrends.series(kind, vitals, TrendRange.All, today, TimeZone.UTC)
            if (kind !in setOf(VitalSeriesKind.STEPS, VitalSeriesKind.HEART_RATE_DAILY_AVERAGE, VitalSeriesKind.WEIGHT)) {
                assertEquals(1, series.allPoints.size, "Missing trend point for $kind")
            }
        }
        val aiCtx = ScreenContextResolver.forHealthAssistant(data, language = ContentLanguage.PT, today = today)
        assertTrue(aiCtx.items.count { it.category == "vital" } == HealthMetricKind.entries.size)
    }
}
