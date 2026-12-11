package app.vezuna

import app.vezuna.domain.Recurrence
import app.vezuna.importer.AiPrescriptionExtractor
import app.vezuna.importer.MedicationPrescriptionParser
import app.vezuna.llm.HealthPrompt
import app.vezuna.llm.LlmGenerationSettings
import app.vezuna.llm.LocalLlm
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AiPrescriptionExtractorTest {
    private class FakeLlm(private val reply: () -> Flow<String>) : LocalLlm {
        var lastPrompt: HealthPrompt? = null
        override suspend fun load(modelPath: String, settings: LlmGenerationSettings) = Unit
        override suspend fun generate(prompt: String): String = ""
        override suspend fun unload() = Unit
        override fun generateStream(prompt: HealthPrompt): Flow<String> {
            lastPrompt = prompt
            return reply()
        }
    }

    @Test
    fun redactsPatientPiiBeforeCallingLlm() = runTest {
        val raw = """
            Dr. Lucas Ferreira
            CRM: 112233SP - Clínica Médica
            Paciente: Exemplo Teste
            Nome: Maria Exemplo
            Data de nascimento: 01/02/1980
            CNS: 700000000000001
            Cartão SUS: 800000000000002
            CPF: 123.456.789-00
            Telefone: (11) 91234-5678
            Email: patient@example.com
            Token (Farmácia): ABC12345
            1. Metformina 500mg
            Tomar 1 comprimido ao dia
        """.trimIndent()

        val llm = FakeLlm {
            flowOf(
                """
                {
                  "doctorName": "Dr. Lucas Ferreira",
                  "doctorCredential": "CRM 112233SP",
                  "doctorSpecialty": "Clínica Médica",
                  "prescribedDate": "2026-12-09",
                  "notes": "Tomar após refeição",
                  "medications": [
                    {
                      "displayName": "Metformina",
                      "strength": "500 mg",
                      "instructions": "Tomar 1 comprimido ao dia",
                      "times": ["08:00"],
                      "recurrence": "DAILY",
                      "intervalDays": 1,
                      "durationDays": 30,
                      "supplyUnits": 30,
                      "needsScheduleReview": false
                    }
                  ]
                }
                """.trimIndent(),
            )
        }

        val extracted = AiPrescriptionExtractor.extract(raw, llm)
        val system = llm.lastPrompt?.system.orEmpty()
        val sent = llm.lastPrompt?.userData.orEmpty()
        // Prompt must satisfy LlamatikEngine.streamHealth invariants (no <, >, newlines, or surrogates).
        assertFalse(system.any { it == '<' || it == '>' })
        assertFalse(sent.any { it == '<' || it == '>' || it == '\n' || it == '\r' || it.isSurrogate() })
        assertFalse(sent.contains("Exemplo Teste"))
        assertFalse(sent.contains("Maria Exemplo"))
        assertFalse(sent.contains("01/02/1980"))
        assertFalse(sent.contains("700000000000001"))
        assertFalse(sent.contains("800000000000002"))
        assertFalse(sent.contains("123.456.789-00"))
        assertFalse(sent.contains("91234-5678"))
        assertFalse(sent.contains("patient@example.com"))
        assertFalse(sent.contains("ABC12345"))

        assertTrue(extracted.usedAi)
        assertEquals("Dr. Lucas Ferreira", extracted.prescriber.name)
        assertEquals("2026-12-09T12:00:00Z", extracted.prescribedAt?.toString())
        assertEquals(1, extracted.medications.size)
        assertEquals("Metformina", extracted.medications.single().displayName)
    }

    @Test
    fun parsesMarkdownFencedJsonSanitizesBoundsAndMergesDeterministicFallback() = runTest {
        val raw = """
            Dra. Carla Mendes
            CRM: 987654SP - Endocrinologia
            Data e hora: 09/12/2026 - 10:00:00
            1. Vitamina D 7000 UI
            Tomar 1 cápsula por semana
        """.trimIndent()

        val llm = FakeLlm {
            flowOf(
                """
                ```json
                {
                  "doctorName": "",
                  "prescribedDate": "",
                  "medications": [
                    {
                      "displayName": "Vitamina D",
                      "strength": "7000 UI",
                      "instructions": "Tomar 1 cápsula por semana",
                      "times": ["99:99", "08:00"],
                      "recurrence": "EVERY_N_DAYS",
                      "intervalDays": 7,
                      "durationDays": 9999,
                      "supplyUnits": 1,
                      "needsScheduleReview": true
                    }
                  ]
                }
                ```
                """.trimIndent(),
            )
        }

        val extracted = AiPrescriptionExtractor.extract(raw, llm)
        assertTrue(extracted.usedAi)
        // Missing doctor/date in AI JSON are backfilled from deterministic parser.
        assertEquals("Dra. Carla Mendes", extracted.prescriber.name)
        assertEquals("2026-12-09T12:00:00Z", extracted.prescribedAt?.toString())
        val med = extracted.medications.single()
        assertEquals(listOf("08:00"), med.suggestedTimes)
        assertEquals(Recurrence.EVERY_N_DAYS, med.recurrence)
        assertEquals(7, med.intervalDays)
        assertNull(med.durationDays)
        assertNull(med.supplyUnits)
        assertTrue(med.needsScheduleReview)
    }

    @Test
    fun fallsBackToDeterministicParserOnMalformedJsonOrError() = runTest {
        val raw = """
            Dr. Lucas Ferreira
            1. Amoxicillin 500 mg (20 tablets)
            Take 1 tablet twice daily for 10 days
        """.trimIndent()
        val fallback = MedicationPrescriptionParser.parsePrescription(raw)

        val brokenJson = FakeLlm { flowOf("Sorry, I cannot parse this.") }
        val res1 = AiPrescriptionExtractor.extract(raw, brokenJson, fallback)
        assertFalse(res1.usedAi)
        assertEquals(1, res1.medications.size)
        assertEquals("Amoxicillin", res1.medications.single().displayName)

        val throwing = FakeLlm { flow { error("network down") } }
        val res2 = AiPrescriptionExtractor.extract(raw, throwing, fallback)
        assertFalse(res2.usedAi)
        assertEquals(1, res2.medications.size)
        assertEquals("Dr. Lucas Ferreira", res2.prescriber.name)
    }

    @Test
    fun fallsBackToDeterministicParserOnAiTimeoutWithoutCancellingCaller() = runTest {
        val raw = """
            Dr. Lucas Ferreira
            1. Amoxicillin 500 mg (20 tablets)
            Take 1 tablet twice daily for 10 days
        """.trimIndent()
        val slow = FakeLlm {
            flow {
                delay(30_000L)
                emit("{}")
            }
        }
        val result = AiPrescriptionExtractor.extract(raw, slow)
        assertFalse(result.usedAi)
        assertEquals(1, result.medications.size)
        assertEquals("Amoxicillin", result.medications.single().displayName)
    }

    @Test
    fun decodesNullJsonFieldsMapsIntervalOneToDailyAndPreservesOmittedDeterministicMeds() = runTest {
        val raw = """
            Dr. Lucas Ferreira
            1. Metformina 500 mg
            Tomar 1 comprimido ao dia
            2. Losartana 50 mg
            Tomar 1 comprimido pela manhã
        """.trimIndent()
        val llm = FakeLlm {
            flowOf(
                """
                {
                  "doctorName": null,
                  "doctorCredential": null,
                  "prescribedDate": "2026-12-09",
                  "medications": [
                    {
                      "displayName": "Metformina",
                      "strength": null,
                      "instructions": "Tomar 1 comprimido ao dia",
                      "times": ["08:00"],
                      "recurrence": "EVERY_N_DAYS",
                      "intervalDays": 1
                    }
                  ]
                }
                """.trimIndent(),
            )
        }
        val result = AiPrescriptionExtractor.extract(raw, llm)
        assertTrue(result.usedAi)
        assertEquals(2, result.medications.size)
        assertEquals("Metformina", result.medications[0].displayName)
        assertEquals(Recurrence.DAILY, result.medications[0].recurrence)
        assertEquals(1, result.medications[0].intervalDays)
        // Omitted deterministic medication is preserved in merged result.
        assertEquals("Losartana", result.medications[1].displayName)
    }

    @Test
    fun setsUsedAiFalseWhenAiJsonContributesNoFields() = runTest {
        val raw = """
            Dr. Lucas Ferreira
            1. Metformina 500 mg
            Tomar 1 comprimido ao dia
        """.trimIndent()
        val emptyAi = FakeLlm { flowOf("""{"doctorName":"","medications":[]}""") }
        val result = AiPrescriptionExtractor.extract(raw, emptyAi)
        assertFalse(result.usedAi)
        assertEquals(1, result.medications.size)
    }
}
