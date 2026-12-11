package app.vezuna.ui.care

import app.vezuna.importer.foldedText

private val REMINDER_NOISE_SEGMENT = Regex(
    "(?:^|\\b)(?:prescrito\\s+por|prescribed\\s+by|recetado\\s+por|dr\\.?\\s+|dra\\.?\\s+|crm\\s*[:\\-/]?\\s*\\d|" +
        "rua\\s+[a-z]|av\\.?\\s+[a-z]|avenida\\s+[a-z]|bairro\\s+|telefone\\b|whatsapp\\b|cep\\b|" +
        "1\\s+embalagem|gsk\\s*-|glaxosmithkline|comprimido\\s+revestido|liberacao\\s+prolongada|" +
        "cloridrato\\s+de\\b|\\(\\d+\\s*un\\))",
)

private val TRAILING_ADDRESS_FRAGMENT = Regex(
    "\\s*(?:\\b(?:rua|av\\.?|avenida)\\s+[A-Za-zÀ-ÿ].*|\\btelefone\\b.*|\\bprescrito\\s+por\\b.*|\\bprescribed\\s+by\\b.*|\\brecetado\\s+por\\b.*)$",
    RegexOption.IGNORE_CASE,
)

private const val MAX_REMINDER_POSOLOGY_CHARS = 92

/**
 * Formats medication strength and instructions for reminder cards (Today's Next Dose, Care's Today
 * list, Medication list, and Dose action sheet). Filters out prescriber attribution, clinic
 * addresses/phones, commercial packaging/manufacturer lines, and repeated medication names so the
 * user sees only the concise dose summary at a glance. Full details remain in Medication Detail.
 */
internal fun conciseReminderDetail(
    strength: String?,
    instructions: String?,
    medicationName: String? = null,
): String {
    val cleanStrength = strength?.trim()?.takeIf { it.isNotBlank() }
    val foldedName = medicationName?.trim()?.takeIf { it.length >= 3 }?.let(::foldedText)
    val cleanPosology = instructions
        ?.lineSequence()
        ?.flatMap { line -> line.split(Regex("(?<=[.;])\\s+")).asSequence() }
        ?.map { segment ->
            segment.replace(TRAILING_ADDRESS_FRAGMENT, "")
                .replace(Regex("\\s+"), " ")
                .trim()
                .trimEnd('.', ';', ',', '-')
        }
        ?.filter { segment ->
            if (segment.isBlank()) return@filter false
            val folded = foldedText(segment)
            if (REMINDER_NOISE_SEGMENT.containsMatchIn(folded)) return@filter false
            if (foldedName != null && (folded == foldedName || folded.startsWith("$foldedName "))) return@filter false
            if (cleanStrength != null && folded == foldedText(cleanStrength)) return@filter false
            true
        }
        ?.firstOrNull()
        ?.let { trimAtWordBoundary(it, MAX_REMINDER_POSOLOGY_CHARS) }

    return listOfNotNull(cleanStrength, cleanPosology).joinToString(" · ")
}

private fun trimAtWordBoundary(text: String, maxChars: Int): String {
    if (text.length <= maxChars) return text
    val cut = text.substring(0, maxChars)
    val lastSpace = cut.lastIndexOf(' ')
    val base = if (lastSpace > maxChars / 2) cut.substring(0, lastSpace) else cut
    return "${base.trimEnd(',', ';', ':', '-')}…"
}
