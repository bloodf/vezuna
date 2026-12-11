package app.vezuna.ui.care

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import app.vezuna.importer.ExtractedPrescription
import app.vezuna.importer.ParsedMedicationDraft
import app.vezuna.importer.PrescriberInfo
import app.vezuna.localization.L10nKey
import app.vezuna.localization.formatUiDate
import app.vezuna.localization.vitaText
import app.vezuna.platform.currentInstant
import app.vezuna.ui.Category
import app.vezuna.ui.PickedSource
import app.vezuna.ui.ScheduleDraft
import app.vezuna.ui.VezunaTokens
import app.vezuna.ui.components.GroupedRows
import app.vezuna.ui.components.ListRow
import app.vezuna.ui.components.PrimaryButton
import app.vezuna.ui.components.StatusKind
import app.vezuna.ui.components.StatusTag
import app.vezuna.ui.components.VezunaSheet
import app.vezuna.ui.entry.ImportFailureReason
import app.vezuna.ui.entry.SourceKind
import app.vezuna.ui.nav.RouteContext
import app.vezuna.ui.records.AppointmentDraft
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import vezuna.shared.generated.resources.Res
import vezuna.shared.generated.resources.ic_calendar
import vezuna.shared.generated.resources.ic_camera
import vezuna.shared.generated.resources.ic_capsule
import vezuna.shared.generated.resources.ic_file_pdf
import vezuna.shared.generated.resources.ic_file_text

internal fun mergePrescriberInstructions(
    instructions: String,
    prescriber: PrescriberInfo,
    prescribedByLine: String,
): String {
    val clinician = prescriber.formattedClinician()
    if (clinician.isBlank()) return instructions.trim()
    val clean = instructions.trim()
    if (clean.isBlank()) return prescribedByLine
    if (prescriber.name.isNotBlank() && clean.contains(prescriber.name, ignoreCase = true)) return clean
    return "$clean\n$prescribedByLine"
}

internal fun prescriptionFailureKey(reason: ImportFailureReason): L10nKey = when (reason) {
    ImportFailureReason.TOO_LARGE -> L10nKey.ENTRY_TOO_LARGE_BODY
    ImportFailureReason.CAMERA_UNAVAILABLE -> L10nKey.ENTRY_CAMERA_UNAVAILABLE_BODY
    ImportFailureReason.CAMERA_DENIED -> L10nKey.ENTRY_CAMERA_DENIED_BODY
    ImportFailureReason.UNREADABLE, ImportFailureReason.TOO_MANY_PAGES -> L10nKey.DOCUMENTS_UNREADABLE
}

/** Compact source picker sheet used from CareHome to import a prescription PDF or photo. */
@Composable
internal fun PrescriptionSourceSheet(
    onPick: (SourceKind) -> Unit,
    onDismiss: () -> Unit,
) {
    VezunaSheet(vitaText(L10nKey.CARE_IMPORT_PRESCRIPTION_TITLE), onDismiss = onDismiss) {
        Text(
            vitaText(L10nKey.CARE_IMPORT_PRESCRIPTION_BODY),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        GroupedRows {
            ListRow(
                title = vitaText(L10nKey.CARE_SCAN_PDF),
                leadingIcon = Res.drawable.ic_file_text,
                category = Category.CARE,
                onClick = { onPick(SourceKind.FILE) },
            )
            ListRow(
                title = vitaText(L10nKey.CARE_SCAN_PHOTO),
                leadingIcon = Res.drawable.ic_camera,
                category = Category.CARE,
                onClick = { onPick(SourceKind.PHOTOS) },
            )
            ListRow(
                title = vitaText(L10nKey.CARE_SCAN_CAMERA),
                leadingIcon = Res.drawable.ic_camera,
                category = Category.CARE,
                onClick = { onPick(SourceKind.CAMERA) },
            )
        }
    }
}

private data class IndexedMedicationDraft(val index: Int, val draft: ParsedMedicationDraft)

/**
 * Unified review sheet for extracted prescriptions: displays AI/offline badge, doctor info,
 * prescription date, pharmacist/doctor notes, checkboxes to log the doctor visit and store the
 * original encrypted PDF/photo in Vault, and every extracted medication.
 *
 * Items flagged with [ParsedMedicationDraft.needsScheduleReview] (PRN or non-daily recurrence)
 * start unchecked in bulk-save mode so they are never silently activated as daily schedules
 * without explicit user confirmation.
 */
@Composable
internal fun PrescriptionReviewSheet(
    ctx: RouteContext,
    prescription: ExtractedPrescription,
    pickedSource: PickedSource?,
    ownerProfileId: String?,
    editing: Boolean = false,
    onApplySingle: ((ParsedMedicationDraft, PrescriberInfo) -> Unit)? = null,
    onDismiss: () -> Unit,
    onSavedAll: () -> Unit,
) {
    val activeProfileId = ctx.state.data?.profile?.profileId
    LaunchedEffect(activeProfileId, ownerProfileId) {
        if (ownerProfileId != null && activeProfileId != ownerProfileId) {
            onDismiss()
        }
    }

    val today = remember { currentInstant().toLocalDateTime(TimeZone.currentSystemDefault()).date }
    var remainingMedications by remember(prescription) {
        mutableStateOf(prescription.medications.mapIndexed { i, d -> IndexedMedicationDraft(i, d) })
    }
    var selectedIndices by remember(prescription) {
        mutableStateOf(
            prescription.medications
                .mapIndexedNotNull { i, d -> if (!d.needsScheduleReview) i else null }
                .toSet(),
        )
    }
    val clinician = remember(prescription) { prescription.prescriber.formattedClinician() }
    val canSaveVisit = clinician.isNotBlank() && prescription.prescribedAt != null
    var saveVisit by remember(prescription) { mutableStateOf(canSaveVisit) }
    var saveDocument by remember(prescription, pickedSource) { mutableStateOf(pickedSource != null) }
    var visitSaved by remember(prescription) { mutableStateOf(false) }
    var documentSaved by remember(prescription, pickedSource) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    val prescriptionTag = vitaText(L10nKey.CARE_PRESCRIPTION_TAG)
    val prescribedByLine = if (clinician.isNotBlank()) {
        vitaText(L10nKey.CARE_PRESCRIPTION_PRESCRIBED_BY, clinician)
    } else {
        ""
    }
    val checkScheduleLabel = vitaText(L10nKey.CARE_PRESCRIPTION_CHECK_SCHEDULE)

    val title = if (remainingMedications.isNotEmpty()) {
        vitaText(L10nKey.CARE_SCAN_PICK_TITLE, remainingMedications.size)
    } else {
        vitaText(L10nKey.CARE_PRESCRIPTION_REVIEW_TITLE)
    }

    val selectedToSave = remainingMedications.filter { it.index in selectedIndices }
    val hasPendingWork = selectedToSave.isNotEmpty() || (saveVisit && !visitSaved && canSaveVisit) || (saveDocument && !documentSaved && pickedSource != null)

    VezunaSheet(title, onDismiss = { if (!saving) onDismiss() }) {
        StatusTag(
            text = vitaText(if (prescription.usedAi) L10nKey.CARE_PRESCRIPTION_AI_BADGE else L10nKey.CARE_PRESCRIPTION_OFFLINE_BADGE),
            kind = if (prescription.usedAi) StatusKind.CONFIRMED else StatusKind.INFO,
        )

        if (!prescription.prescriber.isEmpty || prescription.prescribedAt != null || prescription.notes.isNotBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(VezunaTokens.CardRadius),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(VezunaTokens.SpaceMd),
                    verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
                ) {
                    if (clinician.isNotBlank()) {
                        Text(
                            vitaText(L10nKey.CARE_PRESCRIPTION_DOCTOR),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            clinician,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    prescription.prescribedAt?.let { instant ->
                        Text(
                            "${vitaText(L10nKey.CARE_PRESCRIPTION_DATE)}: ${formatUiDate(instant)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (prescription.notes.isNotBlank()) {
                        Text(
                            "${vitaText(L10nKey.CARE_PRESCRIPTION_NOTES)}: ${prescription.notes}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (!editing && (canSaveVisit || pickedSource != null)) {
            GroupedRows {
                if (canSaveVisit) {
                    ListRow(
                        title = vitaText(L10nKey.CARE_PRESCRIPTION_SAVE_VISIT),
                        supporting = clinician,
                        leadingIcon = Res.drawable.ic_calendar,
                        category = Category.RECORDS,
                        showChevron = false,
                        trailing = { Checkbox(checked = saveVisit, onCheckedChange = null) },
                        modifier = Modifier.toggleable(value = saveVisit, enabled = !saving && !visitSaved, role = Role.Checkbox) {
                            saveVisit = it
                        },
                    )
                }
                if (pickedSource != null) {
                    ListRow(
                        title = vitaText(L10nKey.CARE_PRESCRIPTION_SAVE_DOCUMENT),
                        supporting = pickedSource.fileName,
                        leadingIcon = Res.drawable.ic_file_pdf,
                        category = Category.RECORDS,
                        showChevron = false,
                        trailing = { Checkbox(checked = saveDocument, onCheckedChange = null) },
                        modifier = Modifier.toggleable(value = saveDocument, enabled = !saving && !documentSaved, role = Role.Checkbox) {
                            saveDocument = it
                        },
                    )
                }
            }
        }

        if (!editing && hasPendingWork) {
            val saveLabel = if (selectedToSave.isNotEmpty()) {
                vitaText(L10nKey.CARE_PRESCRIPTION_SAVE_ALL, selectedToSave.size)
            } else {
                vitaText(L10nKey.CARE_PRESCRIPTION_SAVE_DETAILS)
            }
            PrimaryButton(
                saveLabel,
                {
                    if (saving) return@PrimaryButton
                    saving = true
                    val batch = selectedToSave
                    ctx.scope.launch {
                        try {
                            fun sameProfile(): Boolean =
                                ownerProfileId == null || ctx.controller.state.value.data?.profile?.profileId == ownerProfileId

                            var anyFailed = false
                            for (item in batch) {
                                if (!sameProfile()) return@launch
                                val parsed = item.draft
                                // MedicationRecurrence.occursOn is inclusive of endDate, so N days ends on startDate + (N - 1).
                                val endDate = parsed.durationDays?.let { days ->
                                    today.plus((days - 1).coerceAtLeast(0), DateTimeUnit.DAY)
                                }
                                val sched = listOf(
                                    ScheduleDraft(
                                        recurrence = parsed.recurrence,
                                        intervalDays = parsed.intervalDays.toString(),
                                        startDate = today,
                                        endDate = endDate,
                                        times = parsed.suggestedTimes.ifEmpty { listOf("08:00") },
                                    ),
                                )
                                val mergedInstructions = mergePrescriberInstructions(
                                    parsed.instructions,
                                    prescription.prescriber,
                                    prescribedByLine,
                                )
                                ctx.controller.addMedication(
                                    parsed.displayName,
                                    parsed.strength,
                                    mergedInstructions,
                                    sched,
                                    parsed.supplyUnits?.toString().orEmpty(),
                                    "",
                                )
                                if (ctx.controller.state.value.error == null) {
                                    // Update immediately per item so a later failure or cancellation never duplicates on retry.
                                    remainingMedications = remainingMedications.filterNot { it.index == item.index }
                                    selectedIndices = selectedIndices - item.index
                                } else {
                                    anyFailed = true
                                }
                            }

                            if (saveVisit && !visitSaved && canSaveVisit) {
                                if (!sameProfile()) return@launch
                                val medList = prescription.medications.joinToString(", ") { it.displayName }
                                val visitNotes = listOfNotNull(
                                    prescription.notes.takeIf { it.isNotBlank() },
                                    medList.takeIf { it.isNotBlank() },
                                ).joinToString("\n")
                                ctx.controller.saveAppointment(
                                    null,
                                    AppointmentDraft(
                                        date = prescription.prescribedAt,
                                        time = "09:00",
                                        clinician = clinician,
                                        notes = visitNotes,
                                    ),
                                )
                                if (ctx.controller.state.value.error == null) {
                                    visitSaved = true
                                } else {
                                    anyFailed = true
                                }
                            }

                            if (saveDocument && !documentSaved && pickedSource != null) {
                                if (!sameProfile()) return@launch
                                ctx.controller.savePrescriptionDocument(
                                    pickedSource,
                                    listOf(prescriptionTag),
                                    expectedProfileId = ownerProfileId,
                                )
                                if (ctx.controller.state.value.error == null) {
                                    documentSaved = true
                                } else {
                                    anyFailed = true
                                }
                            }

                            if (!anyFailed && remainingMedications.isEmpty()) {
                                onSavedAll()
                            } else if (!anyFailed && selectedIndices.isEmpty() && (!saveVisit || visitSaved) && (!saveDocument || documentSaved)) {
                                // Only unchecked needsScheduleReview items remain; keep sheet open so user can inspect or dismiss.
                            }
                        } finally {
                            saving = false
                        }
                    }
                },
                Modifier.fillMaxWidth(),
                loading = saving,
                enabled = !saving,
            )
        }

        if (remainingMedications.isNotEmpty()) {
            GroupedRows {
                remainingMedications.forEach { item ->
                    val parsed = item.draft
                    val checked = item.index in selectedIndices
                    val supporting = listOfNotNull(
                        parsed.strength.takeIf { it.isNotBlank() },
                        parsed.suggestedTimes.joinToString(", ").takeIf { it.isNotBlank() },
                        parsed.instructions.lineSequence().firstOrNull()?.take(80),
                    ).joinToString(" · ")
                    if (!editing && onApplySingle == null) {
                        ListRow(
                            title = parsed.displayName,
                            supporting = supporting,
                            leadingIcon = Res.drawable.ic_capsule,
                            category = Category.CARE,
                            showChevron = false,
                            trailing = {
                                if (parsed.needsScheduleReview) {
                                    StatusTag(checkScheduleLabel, StatusKind.NEEDS_REVIEW)
                                }
                                Checkbox(checked = checked, onCheckedChange = null)
                            },
                            stackTrailing = parsed.needsScheduleReview,
                            modifier = Modifier.toggleable(value = checked, enabled = !saving, role = Role.Checkbox) { isSelected ->
                                selectedIndices = if (isSelected) selectedIndices + item.index else selectedIndices - item.index
                            },
                        )
                    } else {
                        ListRow(
                            title = parsed.displayName,
                            supporting = supporting,
                            leadingIcon = Res.drawable.ic_capsule,
                            category = Category.CARE,
                            trailing = {
                                if (parsed.needsScheduleReview) {
                                    StatusTag(checkScheduleLabel, StatusKind.NEEDS_REVIEW)
                                }
                                if (!editing) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { isSelected ->
                                            if (!saving) {
                                                selectedIndices = if (isSelected) selectedIndices + item.index else selectedIndices - item.index
                                            }
                                        },
                                    )
                                }
                            },
                            stackTrailing = parsed.needsScheduleReview,
                            onClick = onApplySingle?.let { apply ->
                                { apply(parsed, prescription.prescriber) }
                            },
                        )
                    }
                }
            }
        }
    }
}
