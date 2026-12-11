package app.vezuna.importer

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlin.time.Instant

/** Report-level facts read from the page text: drafts for the reviewer to confirm or edit. */
data class ReportHeader(
    val laboratoryName: String? = null,
    val orderedAt: Instant? = null,
    val collectedAt: Instant? = null,
)

object ReportHeaderParser {
    private const val MAX_NAME_LENGTH = 80
    private const val HEADER_LINES = 15
    private val NAME_START = Regex("^(?:laboratorio|laboratory)\\b")
    private val LABEL_PREFIX = Regex("^\\s*(?:laborat[oó]rio|laboratory|unidade)\\s*[:\\-–]\\s*", RegexOption.IGNORE_CASE)
    private val BOILERPLATE_LAB = Regex(
        "\\b(?:registrado\\s+no\\s+crm|responsavel\\s+(?:tecnic|do\\s+laboratorio)|exames?\\s+laboratoriais|" +
            "sob\\s+o\\s+numero|crm/[a-z]{2})\\b",
    )
    private val GENERIC_ORG = Regex(
        "^(?:hospital|clinica|instituto|centro\\s+medico|unidade\\s*[:\\-])\\b|" +
            "\\b(?:medicina\\s+diagnostica|diagnosticos\\s+medicos|analises\\s+clinicas)\\b",
    )
    // Require explicit domain or laboratory brand phrase so clinical text like "vacina Sabin" never mislabels the lab.
    private val KNOWN_BRANDS: List<Pair<Regex, String>> = listOf(
        Regex("\\bdasa\\.com\\.br\\b|\\bdiagnosticos\\s+da\\s+america\\b") to "Dasa",
        Regex("\\bfleury\\.com\\.br\\b|\\bfleury\\s+medicina\\b|\\bgrupo\\s+fleury\\b") to "Fleury",
        Regex("\\bsabin\\.com\\.br\\b|\\bsabin\\s+diagnostico\\b|\\blaboratorio\\s+sabin\\b") to "Sabin",
        Regex("\\bdelboni(?:\\s+auriemo|\\.com\\.br)\\b") to "Delboni Auriemo",
        Regex("\\blavoisier\\.com\\.br\\b|\\blavoisier\\s+medicina\\b") to "Lavoisier",
        Regex("\\bsergio\\s*franco\\.com\\.br\\b|\\blaboratorio\\s+sergio\\s*franco\\b") to "Sérgio Franco",
        Regex("\\bhermes\\s*pardini\\b|\\bpardini\\.com\\.br\\b") to "Hermes Pardini",
        Regex("\\bsalomao\\s*zoppi\\b") to "Salomão Zoppi",
        Regex("\\beinstein\\.br\\b|\\bhospital\\s+(?:israelita\\s+)?albert\\s+einstein\\b") to "Hospital Israelita Albert Einstein",
        Regex("\\bhospital\\s+sirio[-\\s]?libanes\\b|\\bsiriolibanes\\.org\\.br\\b") to "Hospital Sírio-Libanês",
        Regex("\\balta\\s+diagnosticos\\b|\\baltadiagnosticos\\.com\\.br\\b") to "Alta Diagnósticos",
        Regex("\\bcdb\\.com\\.br\\b") to "CDB",
        Regex("\\blabi\\s+exames\\b|\\blabiexames\\.com\\.br\\b") to "Labi",
        Regex("\\brichet\\.com\\.br\\b|\\blaboratorio\\s+richet\\b") to "Richet",
        Regex("\\bbronstein\\.com\\.br\\b|\\blaboratorio\\s+bronstein\\b") to "Bronstein",
        Regex("\\bquestdiagnostics\\.com\\b|\\bquest\\s+diagnostics\\b") to "Quest Diagnostics",
        Regex("\\blabcorp\\.com\\b|\\blabcorp\\b") to "LabCorp",
    )

    private val DMY_TOKEN = "(\\d{2}[/\\-.]\\d{2}[/\\-.]\\d{4})"
    private val ISO_TOKEN = "(\\d{4}-\\d{2}-\\d{2})"
    private val FLEX_TOKEN = "(?:$DMY_TOKEN|$ISO_TOKEN)"
    private val ORDER_DATE = Regex(
        "(?:data\\s+(?:do\\s+|da\\s+|de\\s+)?(?:pedido|solicitacao|requisicao)|solicitado\\s+em|pedido\\s+em|" +
            "fecha\\s+(?:del\\s+|de\\s+)?(?:pedido|solicitud))\\D{0,20}$FLEX_TOKEN",
    )
    // Priority 1: Explicit specimen collection date (PT/ES DD/MM/YYYY or ISO YYYY-MM-DD).
    private val EXPLICIT_COLLECTION_DATE_PT_ES = Regex(
        "(?:data\\s+(?:de\\s+|da\\s+)?coleta(?:/recebimento)?|data\\s+coleta(?:/recebimento)?|" +
            "coleta/recebimento|coletado\\s+em|fecha\\s+de\\s+(?:toma|recoleccion|extraccion))\\D{0,20}$FLEX_TOKEN",
    )
    // Priority 1b: English collection date — ISO YYYY-MM-DD only to avoid MM/DD vs DD/MM ambiguity.
    private val EXPLICIT_COLLECTION_DATE_EN_ISO = Regex(
        "(?:collection\\s+date|date\\s+collected|specimen\\s+collected|collected\\s+on|collected\\s*[:\\-])\\D{0,20}$ISO_TOKEN",
    )
    // Priority 2: Fallback exam/attendance date (only if no explicit collection date exists in the report).
    private val FALLBACK_EXAM_DATE_PT_ES = Regex(
        "(?:data\\s+(?:de\\s+|do\\s+)?(?:atendimento|exame|recebimento))\\D{0,20}$FLEX_TOKEN",
    )
    private val IGNORE_DATE_LINE = Regex(
        "\\b(?:dn\\s*:|nascimento|data\\s+de\\s+nasc|birth|dob|geracao|emissao|impresso|assinado)\\b",
    )

    fun parse(text: String): ReportHeader {
        val lines = OcrTextParser.normalizeText(text).split('\n').map { it.trim() }.filter { it.isNotBlank() }
        return ReportHeader(
            laboratoryName = laboratoryName(lines),
            orderedAt = orderedAt(lines),
            collectedAt = collectedAt(lines),
        )
    }

    private fun laboratoryName(lines: List<String>): String? {
        // 1. Explicit "Laboratório <Name>" / "Laboratory: <Name>" near top (skipping boilerplate CRM footers)
        lines.take(HEADER_LINES).firstNotNullOfOrNull { line ->
            val folded = foldedText(line)
            if (line.length > MAX_NAME_LENGTH || !NAME_START.containsMatchIn(folded) || BOILERPLATE_LAB.containsMatchIn(folded)) {
                return@firstNotNullOfOrNull null
            }
            line.replace(LABEL_PREFIX, "").trim().takeIf { it.length >= 3 && it.any(Char::isLetter) }
        }?.let { return it }

        // 2. Generic hospital/clinic/diagnostics organization line near the top
        lines.take(HEADER_LINES).firstNotNullOfOrNull { line ->
            val folded = foldedText(line)
            if (line.length > MAX_NAME_LENGTH || !GENERIC_ORG.containsMatchIn(folded) || BOILERPLATE_LAB.containsMatchIn(folded)) {
                return@firstNotNullOfOrNull null
            }
            line.replace(LABEL_PREFIX, "").trim().takeIf { it.length >= 3 && it.any(Char::isLetter) }
        }?.let { return it }

        // 3. Known lab / hospital validation domain or brand phrase anywhere in the document
        val joined = foldedText(lines.joinToString("\n"))
        return KNOWN_BRANDS.firstOrNull { (regex, _) -> regex.containsMatchIn(joined) }?.second
    }

    private fun orderedAt(lines: List<String>): Instant? = lines.firstNotNullOfOrNull { line ->
        ORDER_DATE.find(foldedText(line))?.let { match ->
            val token = match.groupValues[1].ifBlank { match.groupValues[2] }
            parseFlexibleDate(token)
        }
    }

    private fun collectedAt(lines: List<String>): Instant? {
        // Pass 1: Explicit collection date always wins over admission/attendance dates.
        lines.firstNotNullOfOrNull { line ->
            val folded = foldedText(line)
            if (IGNORE_DATE_LINE.containsMatchIn(folded) && !folded.contains("coleta") && !folded.contains("collected")) {
                return@firstNotNullOfOrNull null
            }
            EXPLICIT_COLLECTION_DATE_PT_ES.find(folded)?.let { m ->
                parseFlexibleDate(m.groupValues[1].ifBlank { m.groupValues[2] })
            } ?: EXPLICIT_COLLECTION_DATE_EN_ISO.find(folded)?.let { m ->
                parseFlexibleDate(m.groupValues[1])
            }
        }?.let { return it }

        // Pass 2: Fallback to attendance/exam/receipt date only when no explicit collection date exists.
        return lines.firstNotNullOfOrNull { line ->
            val folded = foldedText(line)
            if (IGNORE_DATE_LINE.containsMatchIn(folded)) return@firstNotNullOfOrNull null
            FALLBACK_EXAM_DATE_PT_ES.find(folded)?.let { m ->
                parseFlexibleDate(m.groupValues[1].ifBlank { m.groupValues[2] })
            }
        }
    }

    internal fun parseFlexibleDate(raw: String): Instant? {
        val trimmed = raw.trim()
        if (trimmed.length == 10 && trimmed[4] == '-' && trimmed[7] == '-') {
            return runCatching {
                val parts = trimmed.split('-').map(String::toInt)
                val date = LocalDate(parts[0], parts[1], parts[2])
                if (date.year in 1900..2200) date.atStartOfDayIn(TimeZone.UTC).plus(12, DateTimeUnit.HOUR) else null
            }.getOrNull()
        }
        val normalized = trimmed.replace('-', '/').replace('.', '/')
        return OcrTextParser.parseDate(normalized)
    }
}
