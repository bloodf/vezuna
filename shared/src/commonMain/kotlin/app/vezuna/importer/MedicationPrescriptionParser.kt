package app.vezuna.importer

import app.vezuna.domain.Recurrence
import kotlin.time.Instant

/** Prescriber details extracted on-device from a digital or printed prescription. */
data class PrescriberInfo(
    val name: String = "",
    val credential: String = "",
    val specialty: String = "",
) {
    val isEmpty: Boolean get() = name.isBlank() && credential.isBlank() && specialty.isBlank()

    fun formattedClinician(): String = listOfNotNull(
        name.takeIf { it.isNotBlank() },
        specialty.takeIf { it.isNotBlank() },
        credential.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
}

/** Complete structured result extracted from a prescription PDF or medication photo. */
data class ExtractedPrescription(
    val prescriber: PrescriberInfo = PrescriberInfo(),
    val prescribedAt: Instant? = null,
    val notes: String = "",
    val medications: List<ParsedMedicationDraft> = emptyList(),
    val usedAi: Boolean = false,
)

/** Draft medication fields extracted on-device from a prescription PDF or medication label photo. */
data class ParsedMedicationDraft(
    val displayName: String,
    val strength: String = "",
    val instructions: String = "",
    val suggestedTimes: List<String> = listOf("08:00"),
    val recurrence: Recurrence = Recurrence.DAILY,
    val intervalDays: Int = 1,
    val durationDays: Int? = null,
    val supplyUnits: Int? = null,
    /** True when the prescription says "as needed" / PRN or has non-standard recurrence requiring manual schedule check. */
    val needsScheduleReview: Boolean = false,
)

/**
 * Pure, deterministic on-device parser for prescriptions (Memed/Brazilian digital prescriptions,
 * controlled prescriptions, printed prescriptions, compounded formulas, IV infusions, and medication
 * packaging photos) in PT, EN, and ES.
 */
object MedicationPrescriptionParser {
    private val DOCTOR_HEADER = Regex("^\\s*(?:dr\\.?|dra\\.?)\\s+([A-Za-zÀ-ÿ][A-Za-zÀ-ÿ\\s.'-]{2,60})$", RegexOption.IGNORE_CASE)
    private val SIGNED_BY_DOCTOR = Regex(
        "assinado\\s+digitalmente\\s+por\\s+([A-Za-zÀ-ÿ][A-Za-zÀ-ÿ\\s.'-]{2,60}?)(?:\\s*[-–]\\s*(crm|cro|coren|crbm)\\s*[:\\-]?\\s*([0-9A-Za-z./\\s-]{3,20}))?$",
        RegexOption.IGNORE_CASE,
    )
    private val CREDENTIAL_LINE = Regex(
        "^\\s*(crm|cro|coren|crbm|npi)(?:[\\s:/-]+([A-Z]{2}))?\\s*[:\\-]?\\s*([0-9A-Za-z./-]{3,20}(?:\\s+[A-Z]{2})?)(?:\\s*[-–]\\s*(.+))?$",
        RegexOption.IGNORE_CASE,
    )
    private val PRESCRIBED_DATE_LINE = Regex(
        "(?:data\\s+e\\s+hora|data\\s*:|fecha\\s*:|date\\s*:)\\D{0,10}(\\d{2}[/\\-.]\\d{2}[/\\-.]\\d{4}|\\d{4}-\\d{2}-\\d{2})",
        RegexOption.IGNORE_CASE,
    )
    private val NOTE_LINE = Regex(
        "^\\s*(?:observa[cç][aã]o|obs\\.?|ao\\s+farmac[eê]utico|sr\\.?\\s+farmac[eê]utico)\\s*[:\\-]?\\s*(.*)$",
        RegexOption.IGNORE_CASE,
    )
    private val FOOTER_STOP = Regex(
        "^(?:identificacao\\s+do\\s+(?:comprador|fornecedor|emitente)|receituario\\s+controle\\s+especial|" +
            "1a\\.?\\s+via\\s+farmacia|2a\\.?\\s+via\\s+paciente|assinatura(?:\\s+do\\s+farmaceutico)?\\s*$|" +
            "memed\\b|token\\s*\\(|\\*para\\s+validar\\s+assinatura|cuide-se\\b|sr\\.?\\s+farmaceutico|ao\\s+farmaceutico|" +
            "observacao\\s*:|data\\s+e\\s+hora\\s*:|assinado\\s+digitalmente|grata\\s+a\\s+disposicao)",
    )
    private val NOISE_LINE = Regex(
        "^(?:crm\\s*[:\\-]|crf\\s*[:\\-]|cro\\s*[:\\-]|coren|memed\\b|acesso\\s+a\\s+sua\\s+receita|data\\s+e\\s+hora\\s*:|" +
            "data\\s*:|paciente\\s*:|nome\\s*:|cpf\\s*:|rg\\s*:|cnpj\\s*:|endereco\\s*:|telefone\\s*:|whatsapp\\s*:?|" +
            "cidade\\s+e\\s+uf\\s*:|assinado\\s+eletronicamente|assinado\\s+digitalmente|qr\\s*code|" +
            "receita\\s+(?:simples|especial|digital|medica)|receituario\\s+controle\\s+especial|" +
            "prescricao\\s+medica|uso\\s+(?:oral|interno|externo|topico|continuo)\\s*$|pag\\.?\\s*\\d|" +
            "pagina\\s*\\d|dr\\.?\\s+|dra\\.?\\s+|crm/[a-z]{2}|1\\s+embalagem\\s*$|1\\s+comprimido\\s*$|1\\s+capsula\\s*$|" +
            "token\\s*\\(|\\*para\\s+validar|cuide-se\\b|identificacao\\s+do\\s+|1a\\.?\\s+via|2a\\.?\\s+via|" +
            "assinatura|grata\\s+a\\s+disposicao|entrar\\s+em\\s+contato|marcas\\s+sugeridas|\\*\\s*procurar\\s+em|" +
            "rua\\s+[a-z]|av\\.?\\s+[a-z]|avenida\\s+[a-z]|cep\\s*[:\\-]?\\s*\\d|.*\\btelefone\\s+\\d|.*\\b1\\s+embalagem\\s*$)",
    )
    // Handles: "1. Drug", "1. 1) Drug", "2 )Drug", "3) Drug", "2. 3 )Drug", "5 ) Drug"
    private val NUMBERED_ITEM = Regex("^\\s*(?:\\d+\\s*\\.\\s*)?(?:\\d+\\s*\\)\\s*|\\d+\\s*\\.\\s+)(.+)$")
    private val INSTRUCTION_LINE = Regex(
        "^(?:tomar|ingerir|aplicar|usar|administrar|apos\\s+|depois\\s+|fazer\\s+uso|take\\s+|use\\s+|apply\\s+|" +
            "administer\\s+|beber\\s+|pingar\\s+|inhalar\\s+|inalar\\s+|dissolver\\s+|" +
            "colocar\\s+|passar\\s+|cada\\s+|a\\s+cada\\s+|\\d+\\s*semana\\s*:)",
    )
    private val STRENGTH_REGEX = Regex(
        "\\b(\\d+(?:[.,]\\d+)?\\s*(?:(?:mg/\\d*\\s*ml|mcg/\\d*\\s*ml|ui/\\d*\\s*ml|mg/g|g/ml|mg|mcg|ug|µg|g|ml|ui|iu|meq)\\b|%))",
        RegexOption.IGNORE_CASE,
    )
    private val PACK_PAREN_SUPPLY = Regex(
        "\\(\\s*(\\d{1,4})\\s*(?:un|und|unid|unidades|cp|comp|caps|cap|comprimidos?|capsulas?|cápsulas?|tablets?|capsules?)(?:\\s+de\\s+[^)]{1,20})?\\s*\\)",
        RegexOption.IGNORE_CASE,
    )
    private val HEADLINE_SUPPLY = Regex(
        "\\b(\\d{1,4})\\s*(?:comprimidos?|capsulas?|cápsulas?|tablets?|capsules?|caps|comp\\.?|unid(?:ades)?|frascos?|ampolas?|saches?|sachês?)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val DURATION_REGEX = Regex(
        "\\b(?:por|durante|for)\\s+(\\d{1,3})\\s*(?:dias|dia|days|day|días|día)\\b",
        RegexOption.IGNORE_CASE,
    )
    // Require ':' or 'h' so Portuguese article "as" ("tomar as 2 cápsulas") never matches as 02:00.
    private val EXPLICIT_TIME = Regex(
        "\\b(?:as|às|at|a\\s+las)\\s+([01]?\\d|2[0-3])(?:[:h]([0-5]\\d)|h)\\b|\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val INFUSION_DURATION_PREFIX = Regex("\\b(?:em|in|en|durante|por|diluir|ratio|proporcao)\\s*$")
    private val PRN_REGEX = Regex(
        "\\b(?:se\\s+necessario|quando\\s+necessario|em\\s+caso\\s+de|as\\s+needed|prn|si\\s+es\\s+necesario|en\\s+caso\\s+de)\\b",
    )
    private val WEEKLY_REGEX = Regex(
        "\\b(?:1x\\s*(?:por|a)\\s*semana|uma\\s+vez\\s+(?:por|na)\\s+semana|semanal(?:mente)?|once\\s+weekly|once\\s+a\\s+week|una\\s+vez\\s+(?:a\\s+la|por)\\s+semana)\\b",
    )
    private val EVERY_N_DAYS_REGEX = Regex(
        "\\b(?:a\\s+cada|cada|every)\\s+(\\d{1,2})\\s+(?:dias|days|días)\\b|\\bde\\s+(\\d{1,2})\\s+em\\s+\\d{1,2}\\s+(?:dias|days|días)\\b",
    )
    private val DOTTED_LEADER = Regex("\\.{3,}")
    private val FORM_SUFFIX = Regex(
        ",\\s*(?:comprimido|capsula|cápsula|solucao|solução|suspensao|suspensão|xarope|gotas|creme|pomada|gel|spray|tablet|capsule).*$",
        RegexOption.IGNORE_CASE,
    )

    fun parse(rawText: String): List<ParsedMedicationDraft> = parsePrescription(rawText).medications

    fun parsePrescription(rawText: String): ExtractedPrescription {
        val allLines = OcrTextParser.normalizeText(rawText)
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotBlank() }
        if (allLines.isEmpty()) return ExtractedPrescription()

        val prescriber = extractPrescriber(allLines)
        val prescribedAt = extractPrescribedDate(allLines)
        val notes = extractNotes(allLines)

        // Filter out controlled-prescription duplicate copies & footer boilerplate while keeping medication items.
        val medLines = filterMedicationLines(allLines)
        val blocks = splitIntoBlocks(medLines)
        val medications = blocks.mapNotNull { parseBlock(it) }
            .distinctBy { "${it.displayName.lowercase()}|${it.strength.lowercase()}|${it.instructions.lowercase().take(80)}" }

        return ExtractedPrescription(
            prescriber = prescriber,
            prescribedAt = prescribedAt,
            notes = notes,
            medications = medications,
            usedAi = false,
        )
    }

    private fun extractPrescriber(lines: List<String>): PrescriberInfo {
        var name = ""
        var credential = ""
        var specialty = ""

        for (line in lines.take(25)) {
            if (name.isBlank()) {
                DOCTOR_HEADER.matchEntire(line)?.let { m ->
                    val prefix = if (line.trimStart().startsWith("dra", ignoreCase = true)) "Dra." else "Dr."
                    name = "$prefix ${m.groupValues[1].trim()}"
                }
            }
            if (credential.isBlank()) {
                CREDENTIAL_LINE.matchEntire(line)?.let { m ->
                    val council = m.groupValues[1].uppercase()
                    val uf = m.groupValues[2].trim().uppercase()
                    val num = m.groupValues[3].trim()
                    credential = if (uf.isNotBlank()) "$council-$uf $num" else "$council $num"
                    val spec = m.groupValues[4].trim()
                    if (spec.isNotBlank() && spec.any(Char::isLetter)) {
                        specialty = spec.take(60)
                    }
                }
            }
        }
        // Fallback: digital signature footer ("Assinado digitalmente por ... - CRM ...")
        if (name.isBlank() || credential.isBlank()) {
            for (line in lines) {
                SIGNED_BY_DOCTOR.find(line)?.let { m ->
                    if (name.isBlank()) name = m.groupValues[1].trim()
                    if (credential.isBlank() && m.groupValues[2].isNotBlank() && m.groupValues[3].isNotBlank()) {
                        credential = "${m.groupValues[2].uppercase()} ${m.groupValues[3].trim()}"
                    }
                }
            }
        }
        return PrescriberInfo(name = name, credential = credential, specialty = specialty)
    }

    private fun extractPrescribedDate(lines: List<String>): Instant? = lines.firstNotNullOfOrNull { line ->
        PRESCRIBED_DATE_LINE.find(line)?.let { m ->
            ReportHeaderParser.parseFlexibleDate(m.groupValues[1])
        }
    }

    private fun extractNotes(lines: List<String>): String {
        val found = mutableListOf<String>()
        for (line in lines) {
            NOTE_LINE.matchEntire(line)?.let { m ->
                val body = m.groupValues[1].trimStart(',', ';', ':', '-', '–', ' ').trim()
                if (body.length >= 6) found += body
            }
        }
        return found.distinct().joinToString(" · ").take(300)
    }

    private fun filterMedicationLines(allLines: List<String>): List<String> {
        val out = mutableListOf<String>()
        var inFooterSection = false
        for (line in allLines) {
            val folded = foldedText(line)
            if (FOOTER_STOP.containsMatchIn(folded)) {
                inFooterSection = true
                continue
            }
            // A new numbered medication line on a later page resumes medication parsing.
            val isNumbered = NUMBERED_ITEM.matches(line) && !INSTRUCTION_LINE.containsMatchIn(folded)
            if (isNumbered) {
                inFooterSection = false
            }
            if (inFooterSection) continue
            if (!line.any(Char::isLetter)) continue
            if (NOISE_LINE.containsMatchIn(folded)) continue
            out += line
        }
        return out
    }

    private fun splitIntoBlocks(lines: List<String>): List<List<String>> {
        val hasNumbered = lines.any { NUMBERED_ITEM.matches(it) && !INSTRUCTION_LINE.containsMatchIn(foldedText(it)) }
        val blocks = mutableListOf<MutableList<String>>()
        var current = mutableListOf<String>()
        var seenFirstNumbered = false
        var currentHasInstruction = false
        for (line in lines) {
            val folded = foldedText(line)
            val isInstruction = INSTRUCTION_LINE.containsMatchIn(folded)
            val isNewNumbered = NUMBERED_ITEM.matches(line) && !isInstruction
            if (hasNumbered) {
                if (isNewNumbered) {
                    if (seenFirstNumbered && current.isNotEmpty()) {
                        blocks += current
                    }
                    seenFirstNumbered = true
                    current = mutableListOf(line)
                } else if (seenFirstNumbered) {
                    current += line
                }
            } else {
                val looksLikeNewUnnumberedDrug = !isInstruction && STRENGTH_REGEX.containsMatchIn(line)
                if (looksLikeNewUnnumberedDrug && current.isNotEmpty() && currentHasInstruction) {
                    blocks += current
                    current = mutableListOf(line)
                    currentHasInstruction = false
                } else {
                    current += line
                    if (isInstruction) currentHasInstruction = true
                }
            }
        }
        if (current.isNotEmpty()) blocks += current
        return blocks
    }

    private fun parseBlock(lines: List<String>): ParsedMedicationDraft? {
        val strippedFirst = NUMBERED_ITEM.matchEntire(lines.first())?.groupValues?.get(1)?.trim() ?: lines.first()
        val normalizedLines = listOf(strippedFirst) + lines.drop(1)

        val ingredientLines = mutableListOf<String>()
        val instructionLines = mutableListOf<String>()
        for (line in normalizedLines) {
            val folded = foldedText(line)
            if (INSTRUCTION_LINE.containsMatchIn(folded)) {
                instructionLines += line
            } else if (instructionLines.isEmpty()) {
                ingredientLines += line
            } else {
                instructionLines += line
            }
        }

        val headline = ingredientLines.firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val fullBlockText = normalizedLines.joinToString("\n")
        val ingredientText = ingredientLines.joinToString("\n")
        val posologyText = instructionLines
            .map { line ->
                line.replace(Regex("\\s*(?:\\b(?:rua|av\\.?|avenida)\\s+[A-Za-zÀ-ÿ].*|\\btelefone\\b.*)$", RegexOption.IGNORE_CASE), "").trim()
            }
            .filter { it.isNotBlank() }
            .joinToString(". ")

        val firstStrength = STRENGTH_REGEX.find(headline)?.groupValues?.get(1)?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        if (firstStrength.isBlank() && instructionLines.isEmpty()) return null

        val displayName = extractDisplayName(headline, firstStrength)
        if (displayName.length < 2) return null

        // Only attach extra ingredients for genuine compounded formulas (skip commercial packaging/manufacturer/generic-subtitle lines).
        val commercialNoise = Regex("\\b(?:embalagem|comprimido\\s+revestido|liberacao\\s+prolongada|gsk|glaxosmithkline|laboratorio)\\b")
        val compoundedExtras = ingredientLines.drop(1).filter { line ->
            val folded = foldedText(line)
            !commercialNoise.containsMatchIn(folded) &&
                STRENGTH_REGEX.containsMatchIn(line) &&
                !(firstStrength.isNotBlank() && ingredientLines.size == 2 && folded.contains(foldedText(firstStrength)) && folded.startsWith("cloridrato "))
        }
        val extraIngredients = if (compoundedExtras.isNotEmpty()) {
            (listOf(headline) + compoundedExtras)
                .map { it.replace(DOTTED_LEADER, " ").replace(Regex("\\s+"), " ").trim() }
                .joinToString("; ")
        } else {
            ""
        }
        val combinedInstructions = listOfNotNull(
            posologyText.takeIf { it.isNotBlank() },
            extraIngredients.takeIf { it.isNotBlank() },
        ).joinToString("\n").take(400)

        val scheduleSource = posologyText.ifBlank { fullBlockText }
        val foldedSchedule = foldedText(scheduleSource)
        val times = inferTimes(scheduleSource)
        val isPrn = PRN_REGEX.containsMatchIn(foldedSchedule)
        val (recurrence, intervalDays) = inferRecurrence(foldedSchedule)
        val duration = DURATION_REGEX.findAll(fullBlockText)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .filter { it in 1..365 }
            .maxOrNull()
        val supply = PACK_PAREN_SUPPLY.find(fullBlockText)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 2..1000 }
            ?: HEADLINE_SUPPLY.find(ingredientText)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 2..1000 }

        return ParsedMedicationDraft(
            displayName = displayName,
            strength = firstStrength,
            instructions = combinedInstructions,
            suggestedTimes = times,
            recurrence = recurrence,
            intervalDays = intervalDays,
            durationDays = duration,
            supplyUnits = supply,
            needsScheduleReview = isPrn || recurrence != Recurrence.DAILY,
        )
    }

    private fun inferRecurrence(folded: String): Pair<Recurrence, Int> {
        if (WEEKLY_REGEX.containsMatchIn(folded)) {
            return Recurrence.EVERY_N_DAYS to 7
        }
        val match = EVERY_N_DAYS_REGEX.find(folded)
        val everyN = match?.let { it.groupValues[1].ifBlank { it.groupValues[2] }.toIntOrNull() }
        if (everyN != null && everyN in 2..30) {
            return Recurrence.EVERY_N_DAYS to everyN
        }
        return Recurrence.DAILY to 1
    }

    private fun extractDisplayName(headline: String, strength: String): String {
        var name = headline
            .trimStart('.', ' ', '-', '–')
            .replace(DOTTED_LEADER, " ")
            .replace(FORM_SUFFIX, "")
            .trim()
        if (strength.isNotBlank()) {
            val idx = name.indexOf(strength, ignoreCase = true)
            if (idx > 1) {
                name = name.substring(0, idx).trim()
            }
        }
        name = name.trimEnd(',', ';', ':', '-', '–', '.', '(').replace(Regex("\\s+"), " ").trim()
        return name.take(80)
    }

    internal fun inferTimes(text: String): List<String> {
        val folded = foldedText(text)
        // 1. Explicit clock times (e.g., "as 20:30", "08:00", "as 20h30"), ignoring infusion durations ("em 1:00") and ratios ("diluir 1:10")
        val explicit = EXPLICIT_TIME.findAll(folded).mapNotNull { m ->
            val hourStr = m.groupValues[1].ifBlank { m.groupValues[3] }
            val minStr = m.groupValues[2].ifBlank { m.groupValues[4] }
            val hour = hourStr.toIntOrNull() ?: return@mapNotNull null
            val min = minStr.toIntOrNull() ?: 0
            val prefix = folded.substring(0, m.range.first).trimEnd()
            if (m.groupValues[1].isBlank() && INFUSION_DURATION_PREFIX.containsMatchIn(prefix)) {
                return@mapNotNull null
            }
            if (hour in 0..23 && min in 0..59) {
                "${hour.toString().padStart(2, '0')}:${min.toString().padStart(2, '0')}"
            } else null
        }.distinct().sorted().toList()

        // 2. Interval / frequency patterns (evenly spaced across 24h)
        val hourUnit = "(?:h|hs|hr|hrs|horas?|hours?)"
        val intervalStepHours = when {
            Regex("\\b(?:12\\s*/\\s*12\\s*$hourUnit|de\\s+12\\s+em\\s+12\\s*$hourUnit|a\\s+cada\\s+12\\s*$hourUnit|cada\\s+12\\s*$hourUnit|every\\s+12\\s*$hourUnit|2x\\s*ao\\s*dia|2\\s*vezes\\s*ao\\s*dia|duas\\s+vezes|twice\\s+daily|dos\\s+veces)\\b").containsMatchIn(folded) -> 12
            Regex("\\b(?:8\\s*/\\s*8\\s*$hourUnit|de\\s+8\\s+em\\s+8\\s*$hourUnit|a\\s+cada\\s+8\\s*$hourUnit|cada\\s+8\\s*$hourUnit|every\\s+8\\s*$hourUnit|3x\\s*ao\\s*dia|3\\s*vezes\\s*ao\\s*dia|tres\\s+vezes|three\\s+times\\s+daily|tres\\s+veces)\\b").containsMatchIn(folded) -> 8
            Regex("\\b(?:6\\s*/\\s*6\\s*$hourUnit|de\\s+6\\s+em\\s+6\\s*$hourUnit|a\\s+cada\\s+6\\s*$hourUnit|cada\\s+6\\s*$hourUnit|every\\s+6\\s*$hourUnit|4x\\s*ao\\s*dia|4\\s*vezes\\s*ao\\s*dia|quatro\\s+vezes|four\\s+times\\s+daily)\\b").containsMatchIn(folded) -> 6
            else -> null
        }

        if (intervalStepHours != null) {
            if (explicit.size == 1) {
                val (startHour, startMin) = explicit.single().split(":").map(String::toInt)
                val count = 24 / intervalStepHours
                return (0 until count).map { i ->
                    val h = (startHour + i * intervalStepHours) % 24
                    "${h.toString().padStart(2, '0')}:${startMin.toString().padStart(2, '0')}"
                }.sorted()
            }
            if (explicit.size > 1) return explicit
            return when (intervalStepHours) {
                12 -> listOf("08:00", "20:00")
                8 -> listOf("06:00", "14:00", "22:00")
                else -> listOf("00:00", "06:00", "12:00", "18:00")
            }
        }
        if (explicit.isNotEmpty()) return explicit

        // 3. Meal / time-of-day anchors (can combine multiple, e.g. "almoço e jantar")
        val anchors = mutableSetOf<String>()
        if (Regex("\\b(?:manha|jejum|cafe\\s+da\\s+manha|desayuno|morning|breakfast)\\b").containsMatchIn(folded)) anchors += "08:00"
        if (Regex("\\b(?:almoco|almuerzo|meio[-\\s]dia|lunch|noon)\\b").containsMatchIn(folded)) anchors += "12:00"
        if (Regex("\\b(?:tarde|afternoon)\\b").containsMatchIn(folded)) anchors += "16:00"
        if (Regex("\\b(?:jantar|cena|dinner)\\b").containsMatchIn(folded)) anchors += "19:30"
        if (Regex("\\b(?:noite|noche|dormir|deitar|bedtime|night)\\b").containsMatchIn(folded)) anchors += "21:00"

        return if (anchors.isNotEmpty()) anchors.sorted() else listOf("08:00")
    }
}
