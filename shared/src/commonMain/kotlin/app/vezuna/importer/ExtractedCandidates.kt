package app.vezuna.importer

import app.vezuna.domain.NumberAmbiguity
import app.vezuna.ui.ExtractedCandidate

/** Combined report-level header and deduplicated candidates across all pages of one document. */
data class ParsedReportExtraction(
    val header: ReportHeader,
    val candidates: List<ExtractedCandidate>,
)

/** Parses OCR/embedded text into review candidates; the one entry point for Android and iOS. */
fun parseExtractedCandidates(text: String, ocrConfidence: Float? = null): List<ExtractedCandidate> =
    OcrTextParser.parseMeasurements(text).map { parsed ->
        ExtractedCandidate(
            testCode = OcrTextParser.canonicalTestCode(parsed.displayName),
            displayName = parsed.displayName,
            rawValue = parsed.value,
            rawUnit = parsed.unit,
            referenceRange = parsed.referenceRange,
            collectedAt = parsed.collectedAt,
            // An ambiguous token ("1.020") is never more trustworthy than the low-confidence marker.
            confidence = if (parsed.rawToken != null) minOf(ocrConfidence ?: NumberAmbiguity.LOW_CONFIDENCE, NumberAmbiguity.LOW_CONFIDENCE) else ocrConfidence,
            valueKind = parsed.valueKind,
            rawToken = parsed.rawToken,
        )
    }

/**
 * Multi-page extraction shared by Android and iOS: parses report-level lab name, order date and
 * collection date across all pages, and propagates each page's (or the report's) collection date to
 * every candidate that did not carry an inline date on its own line.
 */
fun parseReportPages(pageTexts: List<String>, ocrConfidence: Float? = null): ParsedReportExtraction {
    val fullText = pageTexts.joinToString("\n\n").trim()
    val header = ReportHeaderParser.parse(fullText)
    // Track the most recent section/page collection date sequentially so continuation pages inherit
    // their own specimen's date rather than always falling back to page 1's date.
    var runningDate: kotlin.time.Instant? = header.collectedAt
    val candidates = pageTexts.flatMap { pageText ->
        val pageExplicitDate = ReportHeaderParser.parse(pageText).collectedAt
        if (pageExplicitDate != null) runningDate = pageExplicitDate
        val effectiveDate = pageExplicitDate ?: runningDate
        parseExtractedCandidates(pageText, ocrConfidence).map { candidate ->
            if (candidate.collectedAt == null && effectiveDate != null) candidate.copy(collectedAt = effectiveDate) else candidate
        }
    }.distinctBy { listOf(it.testCode, it.displayName, it.rawValue, it.rawUnit, it.referenceRange, it.collectedAt) }
    return ParsedReportExtraction(header, candidates)
}

/** The shared entry point for the laboratory name and order date of a report (Android and iOS). */
fun parseReportHeader(text: String): ReportHeader = ReportHeaderParser.parse(text)
