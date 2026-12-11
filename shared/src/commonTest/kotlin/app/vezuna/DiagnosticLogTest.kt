package app.vezuna

import app.vezuna.diagnostics.DiagnosticCategory
import app.vezuna.diagnostics.DiagnosticLevel
import app.vezuna.diagnostics.DiagnosticLog
import app.vezuna.localization.L10nKey
import app.vezuna.localization.VitaMessageException
import app.vezuna.localization.message
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

class DiagnosticLogTest {
    private val t0 = Instant.parse("2026-12-10T18:00:00Z")

    @BeforeTest
    fun resetBefore() {
        DiagnosticLog.clear()
    }

    @AfterTest
    fun resetAfter() {
        DiagnosticLog.clear()
    }

    @Test
    fun ringBufferCapsAtMaxEntriesDroppingOldest() {
        repeat(DiagnosticLog.MAX_ENTRIES + 25) { i ->
            DiagnosticLog.info(DiagnosticCategory.APP, "ev_$i", timestamp = t0)
        }
        val list = DiagnosticLog.entries.value
        assertEquals(DiagnosticLog.MAX_ENTRIES, list.size)
        assertEquals("ev_25", list.first().code)
        assertEquals("ev_${DiagnosticLog.MAX_ENTRIES + 24}", list.last().code)
    }

    @Test
    fun sanitizeRedactsTokensApiKeysJwtsEmailsPathsIpsAndControlChars() {
        val raw = "Bearer secret_abc123\napi_key=example-secret-123456789 sk-proj-1234567890abcdef AIzaSyDummyKey1234567890 " +
            "oaiapp_client99 eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.sig " +
            "patient@example.org 192.0.2.10 /data/user/0/app.vezuna/files/vault.db"
        val cleaned = DiagnosticLog.sanitize(raw)
        assertFalse("secret_abc123" in cleaned)
        assertFalse("example-secret-123456789" in cleaned)
        assertFalse("sk-proj-" in cleaned)
        assertFalse("AIzaSy" in cleaned)
        assertFalse("oaiapp_" in cleaned)
        assertFalse("eyJhbGci" in cleaned)
        assertFalse("patient@example.org" in cleaned)
        assertFalse("192.0.2.10" in cleaned)
        assertFalse("/data/user/" in cleaned)
        assertFalse('\n' in cleaned)
        assertTrue(cleaned.length <= 160)
        assertTrue("<redacted>" in cleaned)
    }

    @Test
    fun recordExceptionNeverLeaksThrowableMessageContent() {
        val sensitive = IllegalStateException("Patient Ana Silva Hemoglobin 13.2 g/dL")
        DiagnosticLog.recordException(DiagnosticCategory.OCR, "ocr_failed", sensitive, timestamp = t0)

        val vitaErr = VitaMessageException(message(L10nKey.CLOUD_AI_RATE_LIMITED))
        DiagnosticLog.recordException(DiagnosticCategory.CLOUD_AI, "ask_failed", vitaErr, timestamp = t0)

        val report = DiagnosticLog.formatReport("1.0", "1", "Android", generatedAt = t0)
        assertTrue("IllegalStateException" in report)
        assertTrue("CLOUD_AI_RATE_LIMITED" in report)
        assertFalse("Ana Silva" in report)
        assertFalse("Hemoglobin" in report)
        assertFalse("13.2" in report)
        assertTrue("Version: 1.0 (1)" in report)
        assertTrue("Platform: Android" in report)
        assertTrue("Entries: 2" in report)

        DiagnosticLog.clear()
        assertTrue(DiagnosticLog.entries.value.isEmpty())
    }
}
