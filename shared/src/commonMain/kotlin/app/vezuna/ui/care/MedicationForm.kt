package app.vezuna.ui.care

import app.vezuna.ui.components.clearOfNavigationBar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.vezuna.domain.Medication
import app.vezuna.domain.MedicationSupplies
import app.vezuna.importer.ExtractedPrescription
import app.vezuna.importer.ParsedMedicationDraft
import app.vezuna.importer.PrescriberInfo
import app.vezuna.localization.L10nKey
import app.vezuna.localization.UserText
import app.vezuna.localization.vitaText
import app.vezuna.platform.currentInstant
import app.vezuna.ui.ScheduleDraft
import app.vezuna.ui.ScheduleListEditor
import app.vezuna.ui.VezunaTokens
import app.vezuna.ui.components.LabeledField
import app.vezuna.ui.components.PrimaryButton
import app.vezuna.ui.components.SecondaryButton
import app.vezuna.ui.components.TertiaryButton
import app.vezuna.ui.PickedSource
import app.vezuna.ui.entry.ImportFailure
import app.vezuna.ui.entry.SourceKind
import app.vezuna.ui.nav.RouteContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.painterResource
import vezuna.shared.generated.resources.Res
import vezuna.shared.generated.resources.ic_camera
import vezuna.shared.generated.resources.ic_file_text
import vezuna.shared.generated.resources.ic_scan

/** Errors the form shows next to its fields; schedule errors come from [ScheduleDraft.errors] inside the editor. */
internal fun medicationFormValid(name: String, drafts: List<ScheduleDraft>): Boolean =
    name.isNotBlank() && drafts.isNotEmpty() && drafts.all { it.errors().isEmpty() }

/**
 * Add or edit a medication and its schedules (058-060, 146) as a focused form. Reuses the schedule editor with the
 * native time picker; the controller sets trackedSince when times or recurrence change. Entries survive errors.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MedicationFormBody(ctx: RouteContext, medication: Medication?) {
    val today = remember { currentInstant().toLocalDateTime(TimeZone.currentSystemDefault()).date }
    var name by rememberSaveable { mutableStateOf(medication?.displayName.orEmpty()) }
    var strength by rememberSaveable { mutableStateOf(medication?.strength.orEmpty()) }
    var instructions by rememberSaveable { mutableStateOf(medication?.instructions.orEmpty()) }
    val data = ctx.state.data
    val unitsShown by rememberSaveable { mutableStateOf<String?>(medication?.let { m -> data?.let { MedicationSupplies.remaining(m, it.doseEvents) } }?.toString()) }
    var supplyUnits by rememberSaveable { mutableStateOf(unitsShown.orEmpty()) }
    var lowThreshold by rememberSaveable { mutableStateOf(medication?.supply?.lowThreshold?.toString().orEmpty()) }
    var drafts by remember { mutableStateOf(medication?.schedules?.map(ScheduleDraft::from)?.ifEmpty { null } ?: listOf(ScheduleDraft(startDate = today))) }
    var showErrors by rememberSaveable { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var scanNoticeKey by remember { mutableStateOf<L10nKey?>(null) }
    var extractedPrescription by remember { mutableStateOf<ExtractedPrescription?>(null) }
    var pickedPrescriptionSource by remember { mutableStateOf<PickedSource?>(null) }
    var prescriptionOwnerProfileId by remember { mutableStateOf<String?>(null) }
    val nameFocus = remember { FocusRequester() }
    val editing = medication != null
    val nameError = if (showErrors && name.isBlank()) vitaText(L10nKey.MEDICATION_NAME_REQUIRED) else null
    val prescribedByTemplate = vitaText(L10nKey.CARE_PRESCRIPTION_PRESCRIBED_BY, "__CLINICIAN__")

    fun applyParsed(parsed: ParsedMedicationDraft, prescriber: PrescriberInfo = PrescriberInfo()) {
        name = parsed.displayName
        strength = parsed.strength
        val clinician = prescriber.formattedClinician()
        val prescribedByLine = if (clinician.isNotBlank()) prescribedByTemplate.replace("__CLINICIAN__", clinician) else ""
        instructions = mergePrescriberInstructions(parsed.instructions, prescriber, prescribedByLine)
        // MedicationRecurrence.occursOn is inclusive of endDate, so N days ends on startDate + (N - 1).
        val endDate = parsed.durationDays?.let { days -> today.plus((days - 1).coerceAtLeast(0), DateTimeUnit.DAY) }
        drafts = listOf(
            ScheduleDraft(
                recurrence = parsed.recurrence,
                intervalDays = parsed.intervalDays.toString(),
                startDate = today,
                endDate = endDate,
                times = parsed.suggestedTimes.ifEmpty { listOf("08:00") },
            ),
        )
        if (parsed.supplyUnits != null) {
            supplyUnits = parsed.supplyUnits.toString()
        }
        scanNoticeKey = L10nKey.CARE_SCAN_FILLED
    }

    fun scanFrom(kind: SourceKind) {
        val picker = ctx.sourcePicker ?: return
        if (scanning) return
        val startProfileId = ctx.state.data?.profile?.profileId
        scanning = true
        scanNoticeKey = null
        ctx.scope.launch {
            try {
                ctx.controller.importSession.requestForPrescription(kind)
                val picked = picker()
                if (picked != null) {
                    if (startProfileId != null && ctx.controller.state.value.data?.profile?.profileId != startProfileId) {
                        scanNoticeKey = L10nKey.ENTRY_PROFILE_CHANGED
                        return@launch
                    }
                    val result = ctx.controller.extractPrescription(picked.extractedText)
                    if (startProfileId != null && ctx.controller.state.value.data?.profile?.profileId != startProfileId) {
                        scanNoticeKey = L10nKey.ENTRY_PROFILE_CHANGED
                        return@launch
                    }
                    val hasRichMetadata = !result.prescriber.isEmpty || result.prescribedAt != null || result.notes.isNotBlank()
                    when {
                        result.medications.isEmpty() && !hasRichMetadata -> scanNoticeKey = L10nKey.CARE_SCAN_NOT_FOUND
                        editing && result.medications.size == 1 -> applyParsed(result.medications.first(), result.prescriber)
                        !editing && result.medications.size == 1 && !hasRichMetadata -> applyParsed(result.medications.first(), result.prescriber)
                        else -> {
                            prescriptionOwnerProfileId = startProfileId
                            pickedPrescriptionSource = picked
                            extractedPrescription = result
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ImportFailure) {
                scanNoticeKey = prescriptionFailureKey(failure.reason)
            } catch (_: Throwable) {
                scanNoticeKey = L10nKey.CARE_SCAN_NOT_FOUND
            } finally {
                ctx.controller.importSession.idle()
                scanning = false
            }
        }
    }

    fun save() {
        if (!medicationFormValid(name, drafts)) {
            showErrors = true
            if (name.isBlank()) nameFocus.requestFocus()
            return
        }
        ctx.runThenAnnounce(UserText.Key(L10nKey.CARE_MEDICATION_SAVED, listOf(name.trim()))) {
            if (medication == null) ctx.controller.addMedication(name, strength, instructions, drafts, supplyUnits, lowThreshold)
            else ctx.controller.updateMedication(medication.medicationId, name, strength, instructions, drafts, supplyUnits, lowThreshold, unitsShown)
            if (ctx.controller.state.value.error == null) ctx.back()
        }
    }

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).clearOfNavigationBar().padding(horizontal = VezunaTokens.GutterNarrow).padding(top = VezunaTokens.SpaceMd),
        verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceMd),
    ) {
        if (ctx.sourcePicker != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(VezunaTokens.CardRadius),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(VezunaTokens.SpaceMd),
                    verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm),
                    ) {
                        Icon(
                            painterResource(Res.drawable.ic_scan),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(vitaText(L10nKey.CARE_SCAN_MEDICATION_TITLE), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(vitaText(L10nKey.CARE_SCAN_MEDICATION_BODY), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceSm),
                        verticalArrangement = Arrangement.spacedBy(VezunaTokens.SpaceXs),
                    ) {
                        SecondaryButton(
                            vitaText(L10nKey.CARE_SCAN_PDF),
                            { scanFrom(SourceKind.FILE) },
                            enabled = !scanning && !ctx.state.loading,
                            icon = Res.drawable.ic_file_text,
                        )
                        SecondaryButton(
                            vitaText(L10nKey.CARE_SCAN_PHOTO),
                            { scanFrom(SourceKind.PHOTOS) },
                            enabled = !scanning && !ctx.state.loading,
                            icon = Res.drawable.ic_camera,
                        )
                        SecondaryButton(
                            vitaText(L10nKey.CARE_SCAN_CAMERA),
                            { scanFrom(SourceKind.CAMERA) },
                            enabled = !scanning && !ctx.state.loading,
                            icon = Res.drawable.ic_camera,
                        )
                    }
                    if (scanning) {
                        Text(
                            vitaText(L10nKey.CARE_SCAN_EXTRACTING),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        scanNoticeKey?.let { key ->
                            Text(
                                vitaText(key),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (key == L10nKey.CARE_SCAN_FILLED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        Text(vitaText(L10nKey.CARE_FORM_SUBTITLE), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LabeledField(vitaText(L10nKey.MEDICATION_NAME), name, { name = it }, Modifier.focusRequester(nameFocus), error = nameError)
        LabeledField(vitaText(L10nKey.STRENGTH_AS_PRESCRIBED), strength, { strength = it }, hint = vitaText(L10nKey.CARE_STRENGTH_HINT))
        LabeledField(vitaText(L10nKey.PRESCRIBER_INSTRUCTIONS), instructions, { instructions = it }, singleLine = false)
        ScheduleListEditor(drafts, today) { drafts = it }
        SupplyFields(supplyUnits, { supplyUnits = it }, lowThreshold, { lowThreshold = it })
        Text(vitaText(L10nKey.CARE_TIME_ZONE_NOTE), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (showErrors && !medicationFormValid(name, drafts)) {
            Text(
                vitaText(L10nKey.CARE_FORM_FIX),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        PrimaryButton(
            vitaText(if (editing) L10nKey.CARE_SAVE_CHANGES else L10nKey.SAVE_MEDICATION),
            ::save,
            Modifier.fillMaxWidth(),
            loading = ctx.state.loading,
        )
        TertiaryButton(vitaText(L10nKey.CANCEL), ctx::back, Modifier.fillMaxWidth())
        Spacer(Modifier.height(VezunaTokens.SpaceLg))
    }

    extractedPrescription?.let { prescription ->
        PrescriptionReviewSheet(
            ctx = ctx,
            prescription = prescription,
            pickedSource = pickedPrescriptionSource,
            ownerProfileId = prescriptionOwnerProfileId,
            editing = editing,
            onApplySingle = { parsed, prescriber ->
                applyParsed(parsed, prescriber)
                extractedPrescription = null
                pickedPrescriptionSource = null
                prescriptionOwnerProfileId = null
            },
            onDismiss = {
                extractedPrescription = null
                pickedPrescriptionSource = null
                prescriptionOwnerProfileId = null
            },
            onSavedAll = {
                extractedPrescription = null
                pickedPrescriptionSource = null
                prescriptionOwnerProfileId = null
                ctx.back()
            },
        )
    }
}
