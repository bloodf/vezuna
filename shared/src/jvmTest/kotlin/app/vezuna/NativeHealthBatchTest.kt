package app.vezuna

import app.vezuna.data.VaultBackedRepository
import app.vezuna.domain.Profile
import app.vezuna.domain.ProfileVitals
import app.vezuna.domain.StepsDay
import app.vezuna.health.NativeHealthBatch
import java.util.TimeZone as JavaTimeZone
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Instant

class NativeHealthBatchTest {
    @Test
    fun capturedUtcPayloadKeepsSampleDayAfterSystemMovesToLosAngeles() = runTest {
        val original = JavaTimeZone.getDefault()
        try {
            JavaTimeZone.setDefault(JavaTimeZone.getTimeZone("UTC"))
            val vault = GenerationalMemoryVault()
            val repository = VaultBackedRepository(vault).also { it.load() }
            repository.createProfile(Profile("a", "A", createdAt = Instant.fromEpochSeconds(1)))
            repository.replaceVitals("a", ProfileVitals(steps = listOf(StepsDay(LocalDate(2026, 10, 31), 42))))
            val context = repository.captureVitalsSync()
            val midnight = Instant.parse("2026-11-01T00:00:00Z").epochSeconds
            val payload = """{"profileId":"a","generation":${context.generation},"zoneId":"${context.zone.id}","replaceFromEpochSeconds":$midnight,"steps":[{"dayStartEpochSeconds":$midnight,"count":100.0}]}"""
            JavaTimeZone.setDefault(JavaTimeZone.getTimeZone("America/Los_Angeles"))
            val native = Json.decodeFromString(NativeHealthBatch.serializer(), payload)
            assertEquals(LocalDate(2026, 11, 1), native.toBatch().replaceFrom)
            repository.ingestDeviceVitals(native.context(), native.toBatch(), Instant.parse("2026-11-01T12:00:00Z"))
            val stored = repository.peekProfile("a").vitals
            assertEquals(listOf(StepsDay(LocalDate(2026, 10, 31), 42), StepsDay(LocalDate(2026, 11, 1), 100)), stored.steps)
            assertEquals(stored, VaultBackedRepository(vault).also { it.load() }.peekProfile("a").vitals)
        } finally {
            JavaTimeZone.setDefault(original)
        }
    }

    @Test
    fun missingIdentityGenerationOrZoneCannotDecodeAndInvalidZoneCannotMap() {
        val fields = listOf("\"profileId\":\"a\"", "\"generation\":1", "\"zoneId\":\"UTC\"", "\"replaceFromEpochSeconds\":0")
        for (missing in 0..2) {
            val payload = fields.filterIndexed { index, _ -> index != missing }.joinToString(",", "{", "}")
            assertFailsWith<SerializationException> { Json.decodeFromString(NativeHealthBatch.serializer(), payload) }
        }
        val invalid = NativeHealthBatch("a", 1, "not/a/zone", 0)
        assertFailsWith<IllegalArgumentException> { invalid.context() }
        assertFailsWith<IllegalArgumentException> { invalid.toBatch() }
    }

    @Test
    fun ingestsAndTrendsAllAdditionalHealthMetricsWithBoundsValidation() = runTest {
        val vault = GenerationalMemoryVault()
        val repository = VaultBackedRepository(vault).also { it.load() }
        repository.createProfile(Profile("a", "A", createdAt = Instant.fromEpochSeconds(1)))
        val context = repository.captureVitalsSync()
        val ts = Instant.parse("2026-11-01T10:00:00Z").epochSeconds
        val payload = """{"profileId":"a","generation":${context.generation},"zoneId":"UTC","replaceFromEpochSeconds":$ts,"metrics":[
            {"recordId":"bp1","kind":"BLOOD_PRESSURE_SYSTOLIC","epochSeconds":$ts,"value":118.0},
            {"recordId":"bp2","kind":"BLOOD_PRESSURE_DIASTOLIC","epochSeconds":$ts,"value":76.0},
            {"recordId":"spo2-1","kind":"OXYGEN_SATURATION","epochSeconds":$ts,"value":98.5},
            {"recordId":"sleep-1","kind":"SLEEP_HOURS","epochSeconds":$ts,"value":7.5},
            {"recordId":"bad-spo2","kind":"OXYGEN_SATURATION","epochSeconds":$ts,"value":140.0},
            {"recordId":"unknown-1","kind":"NOT_A_METRIC","epochSeconds":$ts,"value":10.0}
        ]}"""
        val native = Json.decodeFromString(NativeHealthBatch.serializer(), payload)
        val batch = native.toBatch()
        assertEquals(4, batch.metrics.size)
        assertEquals(2, batch.skipped)
        val storedCount = repository.ingestDeviceVitals(native.context(), batch, Instant.parse("2026-11-01T12:00:00Z"))
        assertEquals(4, storedCount)
        val vitals = repository.peekProfile("a").vitals
        val sleepSeries = app.vezuna.domain.trends.VitalTrends.series(
            app.vezuna.domain.trends.VitalSeriesKind.SLEEP_HOURS,
            vitals,
            app.vezuna.domain.trends.TrendRange.All,
            LocalDate(2026, 11, 1),
            kotlinx.datetime.TimeZone.UTC,
        )
        assertEquals(1, sleepSeries.points.size)
        assertEquals(7.5, sleepSeries.points.first().value)
    }
}
