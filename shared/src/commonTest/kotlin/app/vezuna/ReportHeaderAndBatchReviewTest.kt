package app.vezuna

import app.vezuna.data.InMemoryVezunaRepository
import app.vezuna.domain.ConfirmationStatus
import app.vezuna.importer.ReportHeaderParser
import app.vezuna.importer.parseReportPages
import app.vezuna.llm.InstalledModel
import app.vezuna.llm.InstalledModelManager
import app.vezuna.llm.LlmGenerationSettings
import app.vezuna.llm.LocalHealthChat
import app.vezuna.llm.LocalLlm
import app.vezuna.llm.ModelCatalog
import app.vezuna.llm.ModelFileStore
import app.vezuna.ui.AppController
import app.vezuna.ui.ExtractedCandidate
import app.vezuna.ui.PickedSource
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class ReportHeaderAndBatchReviewTest {
    private val now = Instant.parse("2026-11-01T12:00:00Z")

    @Test
    fun extractsBrandFromFooterAndCollectionDateIgnoringBirthAndGenerationDates() {
        val text = """
            Hemograma com Contagem de Plaquetas
            DN: 15/06/1990 | 36 anos
            DATA COLETA/RECEBIMENTO: 25/11/2026 10:08
            Data da geração: 10/12/2026 • 15:11
            Laboratório registrado no CRM/SP sob o número 000000
            Valide seu laudo com o QR Code
            valida.dasa.com.br
        """.trimIndent()

        val header = ReportHeaderParser.parse(text)
        assertEquals("Dasa", header.laboratoryName)
        assertEquals(Instant.parse("2026-11-25T12:00:00Z"), header.collectedAt)
    }

    @Test
    fun prioritizesExplicitCollectionDateOverAttendanceDateAndIgnoresAmbiguousEnglishDates() {
        val ptText = """
            Data de atendimento: 01/11/2026
            Data de coleta: 03/11/2026
            Glicose 90 mg/dL 70 a 99 mg/dL
        """.trimIndent()
        assertEquals(Instant.parse("2026-11-03T12:00:00Z"), ReportHeaderParser.parse(ptText).collectedAt)

        val enSlash = "Collection Date: 05/10/2024\nGlucose 90 mg/dL"
        assertEquals(null, ReportHeaderParser.parse(enSlash).collectedAt)

        val enIso = "Collection Date: 2024-10-05\nGlucose 90 mg/dL"
        assertEquals(Instant.parse("2024-10-05T12:00:00Z"), ReportHeaderParser.parse(enIso).collectedAt)
    }

    @Test
    fun propagatesReportCollectionDateAcrossPages() {
        val page1 = """
            Data de Coleta/Recebimento: 15/04/2024, Hora Aproximada: 08:00 BRT
            Glicose 92 mg/dL 70 a 99 mg/dL
            valida.fleury.com.br
        """.trimIndent()
        val page2 = """
            Colesterol Total 182 mg/dL Inferior a 190 mg/dL
        """.trimIndent()

        val extracted = parseReportPages(listOf(page1, page2))
        assertEquals("Fleury", extracted.header.laboratoryName)
        assertEquals(Instant.parse("2024-04-15T12:00:00Z"), extracted.header.collectedAt)
        assertTrue(extracted.candidates.size >= 2)
        assertTrue(extracted.candidates.all { it.collectedAt == Instant.parse("2024-04-15T12:00:00Z") })
    }

    @Test
    fun batchConfirmSavesReadyCandidatesAndLeavesAmbiguousForManualReview() = runTest {
        val repository = InMemoryVezunaRepository()
        val controller = AppController(
            repository,
            InstalledModelManager(ModelCatalog.unconfigured(), EmptyModels, EmptyLlm),
            LocalHealthChat(repository, EmptyLlm),
            clock = { now },
            timeZone = { TimeZone.UTC },
        )
        controller.initialize()
        controller.skipOnboarding()

        val source = PickedSource(
            fileName = "lab.pdf",
            mediaType = "application/pdf",
            bytes = byteArrayOf(1, 2, 3),
            laboratoryName = "Dasa",
            candidates = listOf(
                ExtractedCandidate("GLU", "Glucose", "92", "mg/dL", collectedAt = null),
                ExtractedCandidate("CHOL", "Total Cholesterol", "185", "mg/dL", collectedAt = null),
                ExtractedCandidate("SG", "Specific Gravity", "1.020", "g/mL", collectedAt = null, rawToken = "1.020"),
            ),
        )
        controller.importSource(source)
        val dataBefore = controller.state.value.data
        assertNotNull(dataBefore)
        val docId = dataBefore.documents.single().documentId
        val chosenDate = Instant.parse("2026-10-20T12:00:00Z")
        val chosenMap = dataBefore.ocrCandidates.associate { it.candidateId to chosenDate }

        val outcome = controller.confirmReadyCandidates(docId, chosenMap)
        assertEquals(2, outcome.confirmed)
        assertEquals(0, outcome.skippedDuplicates)
        assertEquals(1, outcome.remaining)

        val dataAfter = controller.state.value.data!!
        assertEquals(2, dataAfter.observations.size)
        assertEquals(1, dataAfter.ocrCandidates.count { it.status == ConfirmationStatus.UNREVIEWED })
        assertEquals("1.020", dataAfter.ocrCandidates.first { it.status == ConfirmationStatus.UNREVIEWED }.rawToken)
    }

    private object EmptyModels : ModelFileStore {
        override suspend fun installed(): List<InstalledModel> = emptyList()
        override suspend fun install(model: InstalledModel, sourcePath: String) = Unit
        override suspend fun delete(model: InstalledModel) = Unit
        override suspend fun saveSelection(modelId: String?) = Unit
        override suspend fun savedSelection(): String? = null
        override suspend fun verifyIntegrity(model: InstalledModel): Boolean = true
    }

    private object EmptyLlm : LocalLlm {
        override suspend fun load(modelPath: String, settings: LlmGenerationSettings) = Unit
        override suspend fun generate(prompt: String): String = ""
        override suspend fun unload() = Unit
    }
}
