package app.vezuna.ui.assistant

import app.vezuna.domain.AllergyRecord
import app.vezuna.domain.ConditionRecord
import app.vezuna.domain.ConfirmationStatus
import app.vezuna.domain.DashboardSnapshot
import app.vezuna.domain.HealthRecordKind
import app.vezuna.domain.LabObservation
import app.vezuna.domain.Medication
import app.vezuna.domain.ProfileData
import app.vezuna.domain.VaccinationRecord
import app.vezuna.domain.trends.TrendRange
import app.vezuna.domain.trends.VitalSeriesKind
import app.vezuna.domain.trends.VitalTrends
import app.vezuna.export.DoctorExportContent
import app.vezuna.export.DoctorReportFormat
import app.vezuna.llm.AiContextItem
import app.vezuna.llm.AiScreenContext
import app.vezuna.localization.ContentLanguage
import app.vezuna.platform.currentInstant
import app.vezuna.ui.AppScreen
import app.vezuna.ui.reportDisplayName
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * Pure, deterministic resolver that builds an [AiScreenContext] describing the confirmed records
 * currently visible to the user on any [AppScreen]. Never includes unreviewed OCR drafts or other
 * profiles' data.
 */
object ScreenContextResolver {
    fun resolve(
        screen: AppScreen,
        data: ProfileData?,
        dashboard: DashboardSnapshot? = null,
        language: ContentLanguage = ContentLanguage.device(),
        today: LocalDate = currentInstant().toLocalDateTime(TimeZone.currentSystemDefault()).date,
    ): AiScreenContext {
        if (data == null) {
            return AiScreenContext(screenName = screenLabel(screen, language))
        }
        return when (screen) {
            AppScreen.Dashboard -> forToday(data, dashboard, language, today)
            AppScreen.Labs -> forRecordsOverview(data, language)
            is AppScreen.ReportDetail -> forReport(data, screen.reportId, language)
            is AppScreen.ResultDetail -> forObservation(data, screen.observationId, language)
            AppScreen.Medications -> forMedicationsOverview(data, dashboard, language)
            is AppScreen.MedicationDetail -> forMedication(data, screen.medicationId, language)
            is AppScreen.DoseHistory -> {
                val medId = screen.medicationId
                if (medId != null) forMedication(data, medId, language) else forMedicationsOverview(data, dashboard, language)
            }
            AppScreen.Trends -> forTrendsOverview(data, language, today)
            is AppScreen.TrendDetail -> forTrend(data, screen.testCode, language)
            AppScreen.Vitals -> forVitalsOverview(data, language, today)
            is AppScreen.VitalsDetail -> {
                val kind = VitalSeriesKind.entries.firstOrNull { it.name == screen.metric }
                if (kind != null) forVital(data, kind, language, today) else forVitalsOverview(data, language, today)
            }
            is AppScreen.HealthRecords -> forHealthRecords(data, screen.kind, language)
            AppScreen.Appointments -> forAppointments(data, language)
            AppScreen.AiChat -> forHealthAssistant(data, dashboard, language, today)
            else -> forGeneralOverview(screen, data, language)
        }
    }

    fun forHealthAssistant(
        data: ProfileData,
        dashboard: DashboardSnapshot? = null,
        language: ContentLanguage = ContentLanguage.device(),
        today: LocalDate = currentInstant().toLocalDateTime(TimeZone.currentSystemDefault()).date,
    ): AiScreenContext {
        val profileId = data.profile.profileId
        val recentObs = confirmedForProfile(data).sortedByDescending { it.collectedAt }.take(20)
        val items = mutableListOf<AiContextItem>()
        data.medications.filter { it.profileId == profileId && it.active }.take(10).forEach { items += medicationItem(it) }
        dashboard?.adherence?.fraction?.let { fraction ->
            val pct = (fraction * 100).toInt()
            items += AiContextItem("adherence", "30-day adherence", "$pct% (${dashboard.adherence.taken}/${dashboard.adherence.completed})")
        }
        items += latestVitalsSummary(data, language, today, limit = 34)
        items += allergyAndConditionItems(data, limit = 6)
        data.appointments.filter { it.profileId == profileId }.sortedByDescending { it.at }.take(3).forEach { appt ->
            items += AiContextItem(
                "appointment",
                appt.clinician,
                listOfNotNull(appt.at.toString().take(16), appt.notes?.takeIf { it.isNotBlank() }).joinToString(" · "),
            )
        }
        val prompts = when (language) {
            ContentLanguage.PT -> listOf(
                "Analise meus exames confirmados, destaque o que está fora da faixa de referência e me oriente sobre o que conversar com meu médico.",
                "Resuma meus medicamentos ativos, horários e cuidados gerais importantes no dia a dia.",
                "Analise meus dados recentes de sono, peso, batimentos e sinais vitais do aparelho e sugira hábitos práticos ou pontos para acompanhar.",
                "Com base nos meus exames, medicamentos e sinais vitais recentes, monte uma lista clara de perguntas para minha próxima consulta médica.",
            )
            ContentLanguage.ES -> listOf(
                "Revisa mis análisis confirmados, destaca lo que esté fuera de referencia y dime qué comentar con mi médico.",
                "Resume mis medicamentos activos, horarios y cuidados generales importantes.",
                "Analiza mis datos recientes de sueño, peso, pulso y signos vitales del dispositivo y sugiere hábitos prácticos o puntos para seguir.",
                "Según mis análisis, medicamentos y signos vitales recientes, prepara una lista clara de preguntas para mi próxima consulta médica.",
            )
            ContentLanguage.EN -> listOf(
                "Review my confirmed lab results, highlight anything outside the reference range, and tell me what to discuss with my doctor.",
                "Summarize my active medications, schedules, and general care tips to keep in mind.",
                "Analyze my recent sleep, weight, heart rate, and device vitals, and suggest practical habits or points to track.",
                "Using my recent exams, medications, and vitals, build a clear list of questions for my next doctor appointment.",
            )
        }
        return AiScreenContext(
            screenName = screenLabel(AppScreen.AiChat, language),
            observationIds = recentObs.map { it.observationId }.toSet(),
            items = items,
            suggestedPrompts = prompts,
        )
    }

    fun forReport(
        data: ProfileData,
        reportId: String,
        language: ContentLanguage = ContentLanguage.device(),
    ): AiScreenContext {
        val profileId = data.profile.profileId
        val report = data.reports.firstOrNull { it.profileId == profileId && it.reportId == reportId }
            ?: return forRecordsOverview(data, language)
        val manualFallback = when (language) {
            ContentLanguage.PT -> "Exame manual"
            ContentLanguage.ES -> "Informe manual"
            ContentLanguage.EN -> "Manual report"
        }
        val name = reportDisplayName(report, data, manualFallback)
        val confirmed = confirmedForProfile(data).filter { it.reportId == reportId }.sortedBy { it.collectedAt }
        val items = mutableListOf<AiContextItem>()
        val dateText = (report.orderedAt ?: confirmed.maxOfOrNull { it.collectedAt } ?: report.importedAt).toString().take(10)
        val reportMeta = listOfNotNull(
            report.laboratoryName?.takeIf { it.isNotBlank() },
            dateText,
            "${confirmed.size} confirmed",
        ).joinToString(" · ")
        items += AiContextItem("report", name, reportMeta)
        items += allergyAndConditionItems(data, limit = 4)
        val prompts = when (language) {
            ContentLanguage.PT -> listOf(
                "Explique os exames deste laudo ($name)",
                "Quais valores estão fora da faixa de referência?",
                "Quais perguntas posso levar ao médico sobre este exame?",
            )
            ContentLanguage.ES -> listOf(
                "Explica los análisis de este informe ($name)",
                "¿Qué valores están fuera del rango de referencia?",
                "¿Qué preguntas puedo hacerle al médico sobre este informe?",
            )
            ContentLanguage.EN -> listOf(
                "Explain the tests in this report ($name)",
                "Which values are outside the reference range?",
                "What questions should I ask my doctor about this report?",
            )
        }
        return AiScreenContext(
            screenName = name,
            observationIds = confirmed.map { it.observationId }.toSet(),
            items = items,
            suggestedPrompts = prompts,
        )
    }

    fun forObservation(
        data: ProfileData,
        observationId: String,
        language: ContentLanguage = ContentLanguage.device(),
    ): AiScreenContext {
        val profileId = data.profile.profileId
        val target = data.observations.firstOrNull {
            it.profileId == profileId &&
                it.observationId == observationId &&
                it.confirmation == ConfirmationStatus.CONFIRMED
        } ?: return forRecordsOverview(data, language)
        val series = confirmedForProfile(data)
            .filter { it.testCode.equals(target.testCode, ignoreCase = true) }
            .sortedBy { it.collectedAt }
        val valueSummary = if (target.isQualitative) {
            checkNotNull(target.qualitativeValue)
        } else {
            "${DoctorReportFormat.recorded(target.originalValue, target.valueDecimals)} ${target.originalUnit}".trim()
        }
        val range = DoctorExportContent.rangeText(target.referenceRange)
        val detail = listOfNotNull(
            valueSummary,
            range.takeIf { it.isNotBlank() }?.let { "ref: $it" },
            target.collectedAt.toString().take(10),
            "${series.size} readings",
        ).joinToString(" · ")
        val items = listOf(AiContextItem("lab_result", target.displayName, detail)) + allergyAndConditionItems(data, limit = 3)
        val prompts = when (language) {
            ContentLanguage.PT -> listOf(
                "O que o exame ${target.displayName} mede?",
                "Ajude-me a entender a evolução de ${target.displayName}",
                "Que perguntas levar ao médico sobre ${target.displayName}?",
            )
            ContentLanguage.ES -> listOf(
                "¿Qué mide el análisis ${target.displayName}?",
                "Ayúdame a entender la evolución de ${target.displayName}",
                "¿Qué preguntas hacer al médico sobre ${target.displayName}?",
            )
            ContentLanguage.EN -> listOf(
                "What does ${target.displayName} measure?",
                "Help me understand my ${target.displayName} history",
                "What questions should I ask my doctor about ${target.displayName}?",
            )
        }
        return AiScreenContext(
            screenName = target.displayName,
            observationIds = series.map { it.observationId }.toSet(),
            items = items,
            suggestedPrompts = prompts,
        )
    }

    fun forMedication(
        data: ProfileData,
        medicationId: String,
        language: ContentLanguage = ContentLanguage.device(),
    ): AiScreenContext {
        val profileId = data.profile.profileId
        val med = data.medications.firstOrNull { it.profileId == profileId && it.medicationId == medicationId }
            ?: return forMedicationsOverview(data, null, language)
        val items = mutableListOf<AiContextItem>()
        items += medicationItem(med)
        val recentDoses = data.doseEvents
            .filter { it.profileId == profileId && it.medicationId == medicationId }
            .sortedByDescending { it.scheduledFor }
            .take(5)
        if (recentDoses.isNotEmpty()) {
            val summary = recentDoses.joinToString("; ") { "${it.scheduledFor.toString().take(16)} ${it.status.name.lowercase()}" }
            items += AiContextItem("dose_history", med.displayName, summary)
        }
        items += allergyAndConditionItems(data, limit = 6)
        val name = med.displayName
        val prompts = when (language) {
            ContentLanguage.PT -> listOf(
                "Para que costuma ser usado $name?",
                "Cuidados gerais ao tomar $name",
                "Quais perguntas fazer ao médico sobre $name?",
            )
            ContentLanguage.ES -> listOf(
                "¿Para qué suele usarse $name?",
                "Aspectos generales al tomar $name",
                "¿Qué preguntas hacer al médico sobre $name?",
            )
            ContentLanguage.EN -> listOf(
                "What is $name generally used for?",
                "General things to know when taking $name",
                "What questions should I ask my doctor about $name?",
            )
        }
        return AiScreenContext(
            screenName = listOfNotNull(med.displayName, med.strength?.takeIf { it.isNotBlank() }).joinToString(" "),
            observationIds = emptySet(),
            items = items,
            suggestedPrompts = prompts,
        )
    }

    fun forTrend(
        data: ProfileData,
        testCode: String,
        language: ContentLanguage = ContentLanguage.device(),
    ): AiScreenContext {
        val series = confirmedForProfile(data)
            .filter { it.testCode.equals(testCode, ignoreCase = true) }
            .sortedBy { it.collectedAt }
        val displayName = series.lastOrNull()?.displayName ?: testCode
        val items = mutableListOf<AiContextItem>()
        if (series.isNotEmpty()) {
            val first = series.first().collectedAt.toString().take(10)
            val last = series.last().collectedAt.toString().take(10)
            items += AiContextItem("trend", displayName, "${series.size} confirmed results ($first to $last)")
        }
        val prompts = when (language) {
            ContentLanguage.PT -> listOf(
                "Resuma a tendência de $displayName",
                "O que pode influenciar variações em $displayName?",
                "Que perguntas levar ao médico sobre $displayName?",
            )
            ContentLanguage.ES -> listOf(
                "Resume la tendencia de $displayName",
                "¿Qué factores pueden influir en $displayName?",
                "¿Qué preguntas hacer al médico sobre $displayName?",
            )
            ContentLanguage.EN -> listOf(
                "Summarize my $displayName trend",
                "What factors generally affect $displayName?",
                "What questions should I ask my doctor about $displayName?",
            )
        }
        return AiScreenContext(
            screenName = displayName,
            observationIds = series.map { it.observationId }.toSet(),
            items = items,
            suggestedPrompts = prompts,
        )
    }

    fun forVital(
        data: ProfileData,
        kind: VitalSeriesKind,
        language: ContentLanguage = ContentLanguage.device(),
        today: LocalDate = currentInstant().toLocalDateTime(TimeZone.currentSystemDefault()).date,
    ): AiScreenContext {
        val title = vitalLabel(kind, language)
        val series = VitalTrends.series(kind, data.vitals, TrendRange.All, today, TimeZone.currentSystemDefault())
        val recent = series.allPoints.takeLast(10)
        val items = recent.map { point ->
            AiContextItem("vital", title, "${point.date}: ${DoctorReportFormat.value(point.value)} ${series.unit}".trim())
        }
        val prompts = when (language) {
            ContentLanguage.PT -> listOf(
                "Resuma minhas medições recentes de $title",
                "O que costuma afetar $title no dia a dia?",
                "Que perguntas levar ao médico sobre $title?",
            )
            ContentLanguage.ES -> listOf(
                "Resume mis lecturas recientes de $title",
                "¿Qué suele influir en $title?",
                "¿Qué preguntas hacer al médico sobre $title?",
            )
            ContentLanguage.EN -> listOf(
                "Summarize my recent $title readings",
                "What generally influences $title?",
                "What questions should I ask my doctor about $title?",
            )
        }
        return AiScreenContext(
            screenName = title,
            observationIds = emptySet(),
            items = items,
            suggestedPrompts = prompts,
        )
    }

    private fun forToday(
        data: ProfileData,
        dashboard: DashboardSnapshot?,
        language: ContentLanguage,
        today: LocalDate,
    ): AiScreenContext {
        val recentObs = confirmedForProfile(data).sortedByDescending { it.collectedAt }.take(12)
        val items = mutableListOf<AiContextItem>()
        dashboard?.nextDose?.let { dose ->
            val detail = listOfNotNull(dose.strength, dose.instructions, dose.scheduledFor.toString().take(16)).joinToString(" · ")
            items += AiContextItem("next_dose", dose.medicationName, detail)
        }
        data.medications.filter { it.profileId == data.profile.profileId && it.active }.take(8).forEach { items += medicationItem(it) }
        items += latestVitalsSummary(data, language, today, limit = 6)
        items += allergyAndConditionItems(data, limit = 4)
        val prompts = when (language) {
            ContentLanguage.PT -> listOf(
                "Resuma meus registros e medicamentos atuais",
                "Quais exames mais recentes merecem atenção com meu médico?",
                "Prepare uma lista de perguntas para minha próxima consulta",
            )
            ContentLanguage.ES -> listOf(
                "Resume mis registros y medicamentos actuales",
                "¿Qué análisis recientes debería comentar con mi médico?",
                "Prepara preguntas para mi próxima consulta",
            )
            ContentLanguage.EN -> listOf(
                "Summarize my recent records and medications",
                "Which recent results should I discuss with my doctor?",
                "Help me prepare questions for my next doctor visit",
            )
        }
        return AiScreenContext(
            screenName = screenLabel(AppScreen.Dashboard, language),
            observationIds = recentObs.map { it.observationId }.toSet(),
            items = items,
            suggestedPrompts = prompts,
        )
    }

    private fun forRecordsOverview(data: ProfileData, language: ContentLanguage): AiScreenContext {
        val recentObs = confirmedForProfile(data).sortedByDescending { it.collectedAt }.take(25)
        val items = mutableListOf<AiContextItem>()
        items += allergyAndConditionItems(data, limit = 6)
        data.vaccinations.filter { it.profileId == data.profile.profileId }.take(4).forEach { items += vaccinationItem(it) }
        val prompts = when (language) {
            ContentLanguage.PT -> listOf(
                "Resuma meus resultados de exames confirmados",
                "Quais exames estão fora da faixa de referência?",
                "Quais perguntas devo levar ao médico?",
            )
            ContentLanguage.ES -> listOf(
                "Resume mis resultados confirmados",
                "¿Qué valores están fuera de referencia?",
                "¿Qué preguntas debo llevar al médico?",
            )
            ContentLanguage.EN -> listOf(
                "Summarize my confirmed lab results",
                "Which lab values are outside their reference ranges?",
                "What questions should I ask my doctor about these records?",
            )
        }
        return AiScreenContext(
            screenName = screenLabel(AppScreen.Labs, language),
            observationIds = recentObs.map { it.observationId }.toSet(),
            items = items,
            suggestedPrompts = prompts,
        )
    }

    private fun forMedicationsOverview(
        data: ProfileData,
        dashboard: DashboardSnapshot?,
        language: ContentLanguage,
    ): AiScreenContext {
        val profileId = data.profile.profileId
        val items = mutableListOf<AiContextItem>()
        data.medications.filter { it.profileId == profileId }.take(12).forEach { items += medicationItem(it) }
        dashboard?.adherence?.fraction?.let { fraction ->
            val pct = (fraction * 100).toInt()
            items += AiContextItem("adherence", "30-day adherence", "$pct% (${dashboard.adherence.taken}/${dashboard.adherence.completed})")
        }
        items += allergyAndConditionItems(data, limit = 6)
        val recentObs = confirmedForProfile(data).sortedByDescending { it.collectedAt }.take(10)
        val prompts = when (language) {
            ContentLanguage.PT -> listOf(
                "Resuma meus medicamentos atuais e horários",
                "Cuidados gerais sobre meus medicamentos ativos",
                "Perguntas para o médico sobre meus medicamentos",
            )
            ContentLanguage.ES -> listOf(
                "Resume mis medicamentos actuales y horarios",
                "Aspectos generales sobre mis medicamentos activos",
                "Preguntas para el médico sobre mis medicamentos",
            )
            ContentLanguage.EN -> listOf(
                "Summarize my current medications and schedules",
                "General things to know about my active medications",
                "Questions to ask my doctor about my medications",
            )
        }
        return AiScreenContext(
            screenName = screenLabel(AppScreen.Medications, language),
            observationIds = recentObs.map { it.observationId }.toSet(),
            items = items,
            suggestedPrompts = prompts,
        )
    }

    private fun forTrendsOverview(data: ProfileData, language: ContentLanguage, today: LocalDate): AiScreenContext {
        val recentObs = confirmedForProfile(data).sortedByDescending { it.collectedAt }.take(20)
        val items = latestVitalsSummary(data, language, today, limit = 10)
        val prompts = when (language) {
            ContentLanguage.PT -> listOf(
                "Resuma as principais tendências dos meus exames e sinais vitais",
                "Quais medições tiveram maior mudança recentemente?",
                "Que perguntas levar ao médico sobre estas tendências?",
            )
            ContentLanguage.ES -> listOf(
                "Resume las principales tendencias de mis análisis y signos vitales",
                "¿Qué mediciones cambiaron más recientemente?",
                "¿Qué preguntas hacer al médico sobre estas tendencias?",
            )
            ContentLanguage.EN -> listOf(
                "Summarize my lab and vital trends",
                "Which measurements changed the most recently?",
                "What questions should I ask my doctor about these trends?",
            )
        }
        return AiScreenContext(
            screenName = screenLabel(AppScreen.Trends, language),
            observationIds = recentObs.map { it.observationId }.toSet(),
            items = items,
            suggestedPrompts = prompts,
        )
    }

    private fun forVitalsOverview(data: ProfileData, language: ContentLanguage, today: LocalDate): AiScreenContext {
        val items = latestVitalsSummary(data, language, today, limit = 34)
        val prompts = when (language) {
            ContentLanguage.PT -> listOf(
                "Resuma meus sinais vitais importados do aparelho",
                "O que observar nos meus dados de sono, batimentos e passos?",
                "Que perguntas levar ao médico sobre estes sinais vitais?",
            )
            ContentLanguage.ES -> listOf(
                "Resume mis signos vitales importados del dispositivo",
                "¿Qué observar en mis datos de sueño, pulso y pasos?",
                "¿Qué preguntas hacer al médico sobre estos signos vitales?",
            )
            ContentLanguage.EN -> listOf(
                "Summarize my imported device vitals",
                "What general patterns stand out in my vitals?",
                "What questions should I ask my doctor about these vitals?",
            )
        }
        return AiScreenContext(
            screenName = screenLabel(AppScreen.Vitals, language),
            observationIds = emptySet(),
            items = items,
            suggestedPrompts = prompts,
        )
    }

    private fun forHealthRecords(data: ProfileData, kind: HealthRecordKind, language: ContentLanguage): AiScreenContext {
        val profileId = data.profile.profileId
        val items = when (kind) {
            HealthRecordKind.ALLERGY -> data.allergies.filter { it.profileId == profileId }.map(::allergyItem)
            HealthRecordKind.CONDITION -> data.conditions.filter { it.profileId == profileId }.map(::conditionItem)
            HealthRecordKind.VACCINATION -> data.vaccinations.filter { it.profileId == profileId }.map(::vaccinationItem)
        }
        val title = screenLabel(AppScreen.HealthRecords(kind), language)
        val prompts = when (language) {
            ContentLanguage.PT -> listOf("Resuma meus registros de $title", "Que perguntas levar ao médico sobre $title?")
            ContentLanguage.ES -> listOf("Resume mis registros de $title", "¿Qué preguntas llevar al médico sobre $title?")
            ContentLanguage.EN -> listOf("Summarize my $title records", "What questions should I ask my doctor about $title?")
        }
        return AiScreenContext(screenName = title, items = items, suggestedPrompts = prompts)
    }

    private fun forAppointments(data: ProfileData, language: ContentLanguage): AiScreenContext {
        val profileId = data.profile.profileId
        val items = data.appointments.filter { it.profileId == profileId }.sortedByDescending { it.at }.take(10).map { appt ->
            AiContextItem("appointment", appt.clinician, listOfNotNull(appt.at.toString().take(16), appt.notes?.takeIf { it.isNotBlank() }).joinToString(" · "))
        }
        val prompts = when (language) {
            ContentLanguage.PT -> listOf("Ajude-me a preparar perguntas para minha próxima consulta")
            ContentLanguage.ES -> listOf("Ayúdame a preparar preguntas para mi próxima consulta")
            ContentLanguage.EN -> listOf("Help me prepare questions for my upcoming appointment")
        }
        return AiScreenContext(
            screenName = screenLabel(AppScreen.Appointments, language),
            observationIds = confirmedForProfile(data).sortedByDescending { it.collectedAt }.take(10).map { it.observationId }.toSet(),
            items = items,
            suggestedPrompts = prompts,
        )
    }

    private fun forGeneralOverview(screen: AppScreen, data: ProfileData, language: ContentLanguage): AiScreenContext {
        val recentObs = confirmedForProfile(data).sortedByDescending { it.collectedAt }.take(12)
        val items = data.medications.filter { it.profileId == data.profile.profileId && it.active }.take(6).map(::medicationItem) +
            allergyAndConditionItems(data, limit = 4)
        return AiScreenContext(
            screenName = screenLabel(screen, language),
            observationIds = recentObs.map { it.observationId }.toSet(),
            items = items,
            suggestedPrompts = when (language) {
                ContentLanguage.PT -> listOf("Resuma meu histórico recente", "Quais perguntas levar ao médico?")
                ContentLanguage.ES -> listOf("Resume mi historial reciente", "¿Qué preguntas hacer al médico?")
                ContentLanguage.EN -> listOf("Summarize my recent health records", "What questions should I ask my doctor?")
            },
        )
    }

    private fun confirmedForProfile(data: ProfileData): List<LabObservation> =
        data.observations.filter { it.profileId == data.profile.profileId && it.confirmation == ConfirmationStatus.CONFIRMED }

    private fun medicationItem(med: Medication): AiContextItem {
        val schedules = med.schedules.joinToString(", ") { it.timesLocal.joinToString("/") }.takeIf { it.isNotBlank() }
        val status = if (med.active) "active" else "paused"
        val detail = listOfNotNull(
            med.strength?.takeIf { it.isNotBlank() },
            med.instructions?.takeIf { it.isNotBlank() },
            schedules?.let { "times: $it" },
            status,
        ).joinToString(" · ")
        return AiContextItem("medication", med.displayName, detail)
    }

    private fun allergyItem(record: AllergyRecord): AiContextItem = AiContextItem(
        "allergy",
        record.substance,
        listOfNotNull(record.severity?.name?.lowercase(), record.reaction?.takeIf { it.isNotBlank() }, record.notes?.takeIf { it.isNotBlank() }).joinToString(" · "),
    )

    private fun conditionItem(record: ConditionRecord): AiContextItem = AiContextItem(
        "condition",
        record.name,
        listOfNotNull(record.status?.name?.lowercase(), record.onset?.iso, record.notes?.takeIf { it.isNotBlank() }).joinToString(" · "),
    )

    private fun vaccinationItem(record: VaccinationRecord): AiContextItem = AiContextItem(
        "vaccination",
        record.vaccine,
        listOfNotNull(record.doseNumber?.takeIf { it.isNotBlank() }, record.date?.toString()?.take(10)).joinToString(" · "),
    )

    private fun allergyAndConditionItems(data: ProfileData, limit: Int): List<AiContextItem> {
        val profileId = data.profile.profileId
        val allergies = data.allergies.filter { it.profileId == profileId }.map(::allergyItem)
        val conditions = data.conditions.filter { it.profileId == profileId }.map(::conditionItem)
        return (allergies + conditions).take(limit)
    }

    private fun latestVitalsSummary(
        data: ProfileData,
        language: ContentLanguage,
        today: LocalDate,
        limit: Int,
    ): List<AiContextItem> {
        if (data.vitals.isEmpty) return emptyList()
        val zone = TimeZone.currentSystemDefault()
        return VitalSeriesKind.entries.mapNotNull { kind ->
            val series = VitalTrends.series(kind, data.vitals, TrendRange.All, today, zone)
            val latest = series.comparison.latest ?: return@mapNotNull null
            AiContextItem(
                "vital",
                vitalLabel(kind, language),
                "${DoctorReportFormat.value(latest.value)} ${series.unit} (${latest.date}, ${series.allPoints.size} readings)".trim(),
            )
        }.take(limit)
    }

    private fun screenLabel(screen: AppScreen, language: ContentLanguage): String = when (screen) {
        AppScreen.Dashboard -> when (language) { ContentLanguage.PT -> "Hoje"; ContentLanguage.ES -> "Hoy"; ContentLanguage.EN -> "Today" }
        AppScreen.Labs, is AppScreen.ReportDetail, is AppScreen.ResultDetail -> when (language) { ContentLanguage.PT -> "Registros"; ContentLanguage.ES -> "Registros"; ContentLanguage.EN -> "Records" }
        AppScreen.Medications, is AppScreen.MedicationDetail, is AppScreen.DoseHistory -> when (language) { ContentLanguage.PT -> "Cuidados"; ContentLanguage.ES -> "Cuidado"; ContentLanguage.EN -> "Care" }
        AppScreen.Trends, is AppScreen.TrendDetail -> when (language) { ContentLanguage.PT -> "Tendências"; ContentLanguage.ES -> "Tendencias"; ContentLanguage.EN -> "Trends" }
        AppScreen.Vitals, is AppScreen.VitalsDetail -> when (language) { ContentLanguage.PT -> "Sinais vitais"; ContentLanguage.ES -> "Signos vitales"; ContentLanguage.EN -> "Vitals" }
        is AppScreen.HealthRecords -> when (screen.kind) {
            HealthRecordKind.ALLERGY -> when (language) { ContentLanguage.PT -> "Alergias"; ContentLanguage.ES -> "Alergias"; ContentLanguage.EN -> "Allergies" }
            HealthRecordKind.CONDITION -> when (language) { ContentLanguage.PT -> "Condições"; ContentLanguage.ES -> "Condiciones"; ContentLanguage.EN -> "Conditions" }
            HealthRecordKind.VACCINATION -> when (language) { ContentLanguage.PT -> "Vacinas"; ContentLanguage.ES -> "Vacunas"; ContentLanguage.EN -> "Vaccinations" }
        }
        AppScreen.Appointments -> when (language) { ContentLanguage.PT -> "Consultas"; ContentLanguage.ES -> "Consultas"; ContentLanguage.EN -> "Appointments" }
        AppScreen.AiChat -> when (language) { ContentLanguage.PT -> "Assistente de Saúde"; ContentLanguage.ES -> "Asistente de Salud"; ContentLanguage.EN -> "Health Assistant" }
        AppScreen.More -> when (language) { ContentLanguage.PT -> "Visão geral"; ContentLanguage.ES -> "Resumen"; ContentLanguage.EN -> "Overview" }
        else -> "Vezuna"
    }

    private fun vitalLabel(kind: VitalSeriesKind, language: ContentLanguage): String = when (kind) {
        VitalSeriesKind.STEPS -> when (language) { ContentLanguage.PT -> "Passos"; ContentLanguage.ES -> "Pasos"; ContentLanguage.EN -> "Steps" }
        VitalSeriesKind.HEART_RATE_DAILY_AVERAGE -> when (language) { ContentLanguage.PT -> "Frequência cardíaca"; ContentLanguage.ES -> "Frecuencia cardíaca"; ContentLanguage.EN -> "Heart rate" }
        VitalSeriesKind.WEIGHT -> when (language) { ContentLanguage.PT -> "Peso"; ContentLanguage.ES -> "Peso"; ContentLanguage.EN -> "Weight" }
        VitalSeriesKind.BLOOD_PRESSURE_SYSTOLIC -> when (language) { ContentLanguage.PT -> "Pressão sistólica"; ContentLanguage.ES -> "Presión sistólica"; ContentLanguage.EN -> "Systolic blood pressure" }
        VitalSeriesKind.BLOOD_PRESSURE_DIASTOLIC -> when (language) { ContentLanguage.PT -> "Pressão diastólica"; ContentLanguage.ES -> "Presión diastólica"; ContentLanguage.EN -> "Diastolic blood pressure" }
        VitalSeriesKind.OXYGEN_SATURATION -> when (language) { ContentLanguage.PT -> "Oxigênio no sangue (SpO2)"; ContentLanguage.ES -> "Oxígeno en sangre (SpO2)"; ContentLanguage.EN -> "Blood oxygen (SpO2)" }
        VitalSeriesKind.SLEEP_HOURS -> when (language) { ContentLanguage.PT -> "Sono"; ContentLanguage.ES -> "Sueño"; ContentLanguage.EN -> "Sleep" }
        VitalSeriesKind.RESTING_HEART_RATE -> when (language) { ContentLanguage.PT -> "FC em repouso"; ContentLanguage.ES -> "FC en reposo"; ContentLanguage.EN -> "Resting heart rate" }
        VitalSeriesKind.BLOOD_GLUCOSE -> when (language) { ContentLanguage.PT -> "Glicemia"; ContentLanguage.ES -> "Glucosa"; ContentLanguage.EN -> "Blood glucose" }
        VitalSeriesKind.BODY_TEMPERATURE -> when (language) { ContentLanguage.PT -> "Temperatura corporal"; ContentLanguage.ES -> "Temperatura corporal"; ContentLanguage.EN -> "Body temperature" }
        VitalSeriesKind.RESPIRATORY_RATE -> when (language) { ContentLanguage.PT -> "Frequência respiratória"; ContentLanguage.ES -> "Frecuencia respiratoria"; ContentLanguage.EN -> "Respiratory rate" }
        VitalSeriesKind.ACTIVE_CALORIES -> when (language) { ContentLanguage.PT -> "Calorias ativas"; ContentLanguage.ES -> "Calorías activas"; ContentLanguage.EN -> "Active calories" }
        VitalSeriesKind.DISTANCE_KM -> when (language) { ContentLanguage.PT -> "Distância"; ContentLanguage.ES -> "Distancia"; ContentLanguage.EN -> "Distance" }
        VitalSeriesKind.HEIGHT_CM -> when (language) { ContentLanguage.PT -> "Altura"; ContentLanguage.ES -> "Estatura"; ContentLanguage.EN -> "Height" }
        VitalSeriesKind.BODY_FAT_PERCENT -> when (language) { ContentLanguage.PT -> "Gordura corporal"; ContentLanguage.ES -> "Grasa corporal"; ContentLanguage.EN -> "Body fat" }
        VitalSeriesKind.HRV_RMSSD_MS -> when (language) { ContentLanguage.PT -> "Variabilidade da FC (HRV)"; ContentLanguage.ES -> "Variabilidad FC (HRV)"; ContentLanguage.EN -> "Heart rate variability (HRV)" }
        VitalSeriesKind.TOTAL_CALORIES -> when (language) { ContentLanguage.PT -> "Calorias totais"; ContentLanguage.ES -> "Calorías totales"; ContentLanguage.EN -> "Total calories" }
        VitalSeriesKind.EXERCISE_MINUTES -> when (language) { ContentLanguage.PT -> "Exercício"; ContentLanguage.ES -> "Ejercicio"; ContentLanguage.EN -> "Exercise" }
        VitalSeriesKind.VO2_MAX -> when (language) { ContentLanguage.PT -> "VO2 máx"; ContentLanguage.ES -> "VO2 máx"; ContentLanguage.EN -> "VO2 max" }
        VitalSeriesKind.FLOORS_CLIMBED -> when (language) { ContentLanguage.PT -> "Andares subidos"; ContentLanguage.ES -> "Pisos subidos"; ContentLanguage.EN -> "Floors climbed" }
        VitalSeriesKind.ELEVATION_GAINED_M -> when (language) { ContentLanguage.PT -> "Ganho de elevação"; ContentLanguage.ES -> "Desnivel positivo"; ContentLanguage.EN -> "Elevation gained" }
        VitalSeriesKind.HYDRATION_LITERS -> when (language) { ContentLanguage.PT -> "Hidratação"; ContentLanguage.ES -> "Hidratación"; ContentLanguage.EN -> "Hydration" }
        VitalSeriesKind.DIETARY_CALORIES -> when (language) { ContentLanguage.PT -> "Calorias ingeridas"; ContentLanguage.ES -> "Calorías ingeridas"; ContentLanguage.EN -> "Dietary calories" }
        VitalSeriesKind.BASAL_METABOLIC_RATE -> when (language) { ContentLanguage.PT -> "Taxa metabólica basal"; ContentLanguage.ES -> "Tasa metabólica basal"; ContentLanguage.EN -> "Basal metabolic rate" }
        VitalSeriesKind.LEAN_BODY_MASS_KG -> when (language) { ContentLanguage.PT -> "Massa magra"; ContentLanguage.ES -> "Masa magra"; ContentLanguage.EN -> "Lean body mass" }
        VitalSeriesKind.BONE_MASS_KG -> when (language) { ContentLanguage.PT -> "Massa óssea"; ContentLanguage.ES -> "Masa ósea"; ContentLanguage.EN -> "Bone mass" }
        VitalSeriesKind.BODY_WATER_MASS_KG -> when (language) { ContentLanguage.PT -> "Água corporal"; ContentLanguage.ES -> "Agua corporal"; ContentLanguage.EN -> "Body water" }
        VitalSeriesKind.BASAL_BODY_TEMPERATURE -> when (language) { ContentLanguage.PT -> "Temperatura basal"; ContentLanguage.ES -> "Temperatura basal"; ContentLanguage.EN -> "Basal body temperature" }
        VitalSeriesKind.SKIN_TEMPERATURE_DELTA -> when (language) { ContentLanguage.PT -> "Temperatura da pele"; ContentLanguage.ES -> "Temperatura de la piel"; ContentLanguage.EN -> "Skin temperature" }
        VitalSeriesKind.MINDFULNESS_MINUTES -> when (language) { ContentLanguage.PT -> "Atenção plena"; ContentLanguage.ES -> "Atención plena"; ContentLanguage.EN -> "Mindfulness" }
        VitalSeriesKind.SPEED_KMH -> when (language) { ContentLanguage.PT -> "Velocidade"; ContentLanguage.ES -> "Velocidad"; ContentLanguage.EN -> "Speed" }
        VitalSeriesKind.POWER_WATTS -> when (language) { ContentLanguage.PT -> "Potência"; ContentLanguage.ES -> "Potencia"; ContentLanguage.EN -> "Power" }
        VitalSeriesKind.WHEELCHAIR_PUSHES -> when (language) { ContentLanguage.PT -> "Impulsos de cadeira"; ContentLanguage.ES -> "Impulsos de silla"; ContentLanguage.EN -> "Wheelchair pushes" }
        VitalSeriesKind.MENSTRUATION_FLOW -> when (language) { ContentLanguage.PT -> "Fluxo menstrual"; ContentLanguage.ES -> "Flujo menstrual"; ContentLanguage.EN -> "Menstrual flow" }
    }
}
