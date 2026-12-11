package app.vezuna.diagnostics

import app.vezuna.localization.VitaMessageException
import app.vezuna.platform.currentInstant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.Instant

enum class DiagnosticCategory {
    APP,
    CLOUD_AI,
    OAUTH,
    LOCAL_MODEL,
    HEALTH_SYNC,
    OCR,
    BACKUP,
}

enum class DiagnosticLevel {
    INFO,
    WARN,
    ERROR,
}

data class DiagnosticEntry(
    val timestampIso: String,
    val level: DiagnosticLevel,
    val category: DiagnosticCategory,
    val code: String,
    val detail: String = "",
)

/**
 * Zero-telemetry, on-device ring buffer of sanitized diagnostic events.
 * Strictly strips tokens, API keys, emails, IP addresses, local paths, and never records
 * arbitrary [Throwable.message] strings or health record contents.
 */
object DiagnosticLog {
    const val MAX_ENTRIES = 200
    private const val MAX_DETAIL_CHARS = 160

    private val bearerRegex = Regex("""(?i)Bearer\s+[A-Za-z0-9._~+/=-]+""")
    private val keyValueSecretRegex = Regex("""(?i)\b(?:api[_-]?key|access[_-]?token|refresh[_-]?token|id[_-]?token|client[_-]?secret|secret|password|token)\s*[=:]\s*\S+""")
    private val secretTokenRegex = Regex("""\b(?:sk-[A-Za-z0-9_-]{8,}|AIza[A-Za-z0-9_-]{12,}|oaiapp_[A-Za-z0-9_-]{4,}|eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}(?:\.[A-Za-z0-9_-]*)?)\b""")
    private val emailRegex = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val ipv4Regex = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")
    private val localPathRegex = Regex("""(?:/Users|/home|/data/user|/var/mobile)/[^\s,;]+""")
    private val whitespaceRegex = Regex("""\s+""")

    private val mutableEntries = MutableStateFlow<List<DiagnosticEntry>>(emptyList())
    val entries: StateFlow<List<DiagnosticEntry>> = mutableEntries.asStateFlow()

    fun record(
        level: DiagnosticLevel,
        category: DiagnosticCategory,
        code: String,
        detail: String = "",
        timestamp: Instant = currentInstant(),
    ) {
        val cleanCode = sanitize(code).ifBlank { "event" }
        val cleanDetail = sanitize(detail)
        val entry = DiagnosticEntry(
            timestampIso = timestamp.toString(),
            level = level,
            category = category,
            code = cleanCode,
            detail = cleanDetail,
        )
        mutableEntries.update { current ->
            if (current.size >= MAX_ENTRIES) {
                current.drop(current.size - MAX_ENTRIES + 1) + entry
            } else {
                current + entry
            }
        }
    }

    fun info(category: DiagnosticCategory, code: String, detail: String = "", timestamp: Instant = currentInstant()) =
        record(DiagnosticLevel.INFO, category, code, detail, timestamp)

    fun warn(category: DiagnosticCategory, code: String, detail: String = "", timestamp: Instant = currentInstant()) =
        record(DiagnosticLevel.WARN, category, code, detail, timestamp)

    fun error(category: DiagnosticCategory, code: String, detail: String = "", timestamp: Instant = currentInstant()) =
        record(DiagnosticLevel.ERROR, category, code, detail, timestamp)

    /** Records only the exception class name (and L10nKey when [VitaMessageException]), never raw message text. */
    fun recordException(
        category: DiagnosticCategory,
        code: String,
        error: Throwable,
        timestamp: Instant = currentInstant(),
    ) {
        val typeName = error::class.simpleName ?: "Throwable"
        val detail = if (error is VitaMessageException) {
            "type=$typeName key=${error.userText.key.name}"
        } else {
            "type=$typeName"
        }
        record(DiagnosticLevel.ERROR, category, code, detail, timestamp)
    }

    internal fun sanitize(raw: String): String {
        if (raw.isBlank()) return ""
        val noControl = buildString(raw.length) {
            for (ch in raw) {
                append(if (ch.code < 0x20 || ch.code == 0x7F) ' ' else ch)
            }
        }
        var cleaned = noControl.trim().replace(whitespaceRegex, " ")
        cleaned = bearerRegex.replace(cleaned, "Bearer <redacted>")
        cleaned = keyValueSecretRegex.replace(cleaned, "<redacted>")
        cleaned = secretTokenRegex.replace(cleaned, "<redacted>")
        cleaned = emailRegex.replace(cleaned, "<redacted>")
        cleaned = localPathRegex.replace(cleaned, "<redacted>")
        cleaned = ipv4Regex.replace(cleaned, "<redacted>")
        return if (cleaned.length > MAX_DETAIL_CHARS) cleaned.take(MAX_DETAIL_CHARS) else cleaned
    }

    fun formatReport(
        appVersion: String?,
        buildNumber: String?,
        platform: String,
        generatedAt: Instant = currentInstant(),
    ): String {
        val snapshot = mutableEntries.value
        val versionLine = when {
            !appVersion.isNullOrBlank() && !buildNumber.isNullOrBlank() -> "$appVersion ($buildNumber)"
            !appVersion.isNullOrBlank() -> appVersion
            else -> "unknown"
        }
        return buildString {
            appendLine("Vezuna Diagnostic Report (Sanitized — No Health Records or Secrets)")
            appendLine("Platform: ${sanitize(platform).ifBlank { "unknown" }}")
            appendLine("Version: ${sanitize(versionLine)}")
            appendLine("Generated: $generatedAt")
            appendLine("Entries: ${snapshot.size}")
            appendLine("---")
            if (snapshot.isEmpty()) {
                appendLine("(no diagnostic events recorded in this session)")
            } else {
                snapshot.forEach { entry ->
                    append('[')
                    append(entry.timestampIso)
                    append("] ")
                    append(entry.level.name)
                    append(' ')
                    append(entry.category.name)
                    append(' ')
                    append(entry.code)
                    if (entry.detail.isNotEmpty()) {
                        append(' ')
                        append(entry.detail)
                    }
                    appendLine()
                }
            }
        }.trimEnd()
    }

    fun clear() {
        mutableEntries.value = emptyList()
    }
}
