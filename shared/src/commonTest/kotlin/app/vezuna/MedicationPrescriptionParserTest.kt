package app.vezuna

import app.vezuna.importer.MedicationPrescriptionParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MedicationPrescriptionParserTest {
    @Test
    fun parsesCommercialDigitalPrescriptionWithTitrationAndPackCount() {
        val text = """
            CRM: 000000SP - Clínica Médica
            1. Bupropiona XL 300mg, Comprimido revestido de liberação prolongada (30un)
            Tomar 1/2 comprimido pela manhã, via oral, por 7 dias
            Após esse periodo de 7 dias, tomar 1 comprimido via oral pela manhã, por 60 dias
            Data e hora: 09/12/2026 - 14:39:10 (GMT-3)
            MEMED - Acesso à sua receita digital via QR Code
        """.trimIndent()

        val parsed = MedicationPrescriptionParser.parse(text)
        assertEquals(1, parsed.size)
        val med = parsed.single()
        assertEquals("Bupropiona XL", med.displayName)
        assertEquals("300mg", med.strength)
        assertEquals(listOf("08:00"), med.suggestedTimes)
        assertEquals(60, med.durationDays)
        assertEquals(30, med.supplyUnits)
        assertTrue(med.instructions.contains("Tomar 1/2 comprimido"))
    }

    @Test
    fun parsesMultiItemCompoundedPrescriptionWithMealAndExplicitTimes() {
        val text = """
            1. 1) Metilfolato 1200 mcg (base sublingual)
            Metilcobalamina 2200 mcg
            Ingerir 1 dose pela manhã em jejum por 60 dias
            2. 2) NAC .............. 400 mg
            CoQ10 .............. 100 mg
            Tomar 1 dose de cápsula junto com o almoço e outra dose no jantar, por 60 dias
            3. 3) L-Teanina ........ 200 mg
            Magnésio 500 mg
            TOMAR 1 DOSE A NOITE AS 20:30, POR 30 DIAS
        """.trimIndent()

        val parsed = MedicationPrescriptionParser.parse(text)
        assertEquals(3, parsed.size)

        assertEquals("Metilfolato", parsed[0].displayName)
        assertEquals("1200 mcg", parsed[0].strength)
        assertEquals(listOf("08:00"), parsed[0].suggestedTimes)
        assertEquals(60, parsed[0].durationDays)

        assertEquals("NAC", parsed[1].displayName)
        assertEquals("400 mg", parsed[1].strength)
        assertEquals(listOf("12:00", "19:30"), parsed[1].suggestedTimes)

        assertEquals("L-Teanina", parsed[2].displayName)
        assertEquals("200 mg", parsed[2].strength)
        assertEquals(listOf("20:30"), parsed[2].suggestedTimes)
        assertEquals(30, parsed[2].durationDays)
    }

    @Test
    fun parsesEnglishPrescriptionAndIntervalFrequencies() {
        val text = """
            1. Amoxicillin 500 mg (20 tablets)
            Take 1 tablet twice daily for 10 days
            2. Ibuprofen 400 mg
            Take 1 tablet every 8 hours for 5 days
        """.trimIndent()

        val parsed = MedicationPrescriptionParser.parse(text)
        assertEquals(2, parsed.size)
        assertEquals("Amoxicillin", parsed[0].displayName)
        assertEquals("500 mg", parsed[0].strength)
        assertEquals(listOf("08:00", "20:00"), parsed[0].suggestedTimes)
        assertEquals(20, parsed[0].supplyUnits)
        assertEquals(10, parsed[0].durationDays)

        assertEquals("Ibuprofen", parsed[1].displayName)
        assertEquals(listOf("06:00", "14:00", "22:00"), parsed[1].suggestedTimes)
        assertEquals(5, parsed[1].durationDays)
    }

    @Test
    fun dropsLetterheadAndDoesNotMistakeDoseCountOrPortugueseArticleAsTimeOrSupply() {
        val text = """
            Clínica Saúde Integrada
            Rua das Flores 100
            1. Metformina 500 mg (60un)
            Tomar as 2 cápsulas ao dia, de 12 em 12 horas, por 30 dias
            2. Vitamina D 7000 UI
            Tomar 1 cápsula uma vez por semana
        """.trimIndent()

        val parsed = MedicationPrescriptionParser.parse(text)
        assertEquals(2, parsed.size)
        assertEquals("Metformina", parsed[0].displayName)
        assertEquals(60, parsed[0].supplyUnits)
        assertEquals(listOf("08:00", "20:00"), parsed[0].suggestedTimes)
        assertEquals("Vitamina D", parsed[1].displayName)
        assertEquals(app.vezuna.domain.Recurrence.EVERY_N_DAYS, parsed[1].recurrence)
        assertEquals(7, parsed[1].intervalDays)
        assertTrue(parsed[1].needsScheduleReview)
    }

    @Test
    fun extractsPrescriberDateNotesAndDeduplicatesControlledCopies() {
        val text = """
            Dra. Carla Mendes
            CRM: 987654SP - Endocrinologia
            RECEITUÁRIO CONTROLE ESPECIAL
            1a. via farmácia
            1. Bupropiona XL 300mg, Comprimido revestido (30un)
            Tomar 1 comprimido pela manhã, por 30 dias
            Observação: Retornar em 30 dias com exames.
            IDENTIFICAÇÃO DO COMPRADOR
            Nome: Paciente Exemplo
            Data e hora: 09/12/2026 - 14:39:10 (GMT-3)
            Assinado digitalmente por Carla Mendes - CRM 987654 SP
            2a. via paciente
            1. Bupropiona XL 300mg, Comprimido revestido (30un)
            Tomar 1 comprimido pela manhã, por 30 dias
        """.trimIndent()

        val result = MedicationPrescriptionParser.parsePrescription(text)
        assertEquals("Dra. Carla Mendes", result.prescriber.name)
        assertEquals("CRM 987654SP", result.prescriber.credential)
        assertEquals("Endocrinologia", result.prescriber.specialty)
        assertEquals("2026-12-09T12:00:00Z", result.prescribedAt?.toString())
        assertTrue(result.notes.contains("Retornar em 30 dias"))
        assertEquals(1, result.medications.size)
        assertEquals("Bupropiona XL", result.medications.single().displayName)
        assertEquals(30, result.medications.single().supplyUnits)
    }

    @Test
    fun parsesCompoundedSubNumberingAndIvInfusionWithoutConfusingDurationForClockTime() {
        val text = """
            Dr. Lucas Ferreira
            CRM: 112233SP - Clínica Médica
            1. 1) Complexo B 50mg
            Tomar 1 cápsula pela manhã por 60 dias
            2 )Vitamina C 500mg
            Tomar 1 cápsula após o almoço por 60 dias
            2. 3) Sulfato de Magnésio 2g (5un de 5mL)
            Diluir em 250 mL de SF 0,9% e CORRER LENTO EM 1:00
            DATA: 15/11/2026 09:30:00
        """.trimIndent()

        val result = MedicationPrescriptionParser.parsePrescription(text)
        assertEquals("Dr. Lucas Ferreira", result.prescriber.name)
        assertEquals("2026-11-15T12:00:00Z", result.prescribedAt?.toString())
        assertEquals(3, result.medications.size)
        assertEquals("Complexo B", result.medications[0].displayName)
        assertEquals("Vitamina C", result.medications[1].displayName)
        assertEquals(listOf("12:00"), result.medications[1].suggestedTimes)
        val iv = result.medications[2]
        assertEquals("Sulfato de Magnésio", iv.displayName)
        assertEquals(5, iv.supplyUnits)
        // "CORRER LENTO EM 1:00" is a 1-hour infusion duration, never 01:00 AM.
        assertEquals(listOf("08:00"), iv.suggestedTimes)
    }

    @Test
    fun handlesExplicitStartTimeWithIntervalTreatmentDurationPercentStrengthCrmUfAndUnnumberedDrugs() {
        val text = """
            Dra. Sofia Alves
            CRM-SP 123456 - Dermatologia
            Cefalexina 500 mg
            Take 1 tablet every 8 hours starting at 08:00, tratamento de 10 dias
            Creme dermatológico 1%
            Aplicar 1 vez à noite
        """.trimIndent()

        val result = MedicationPrescriptionParser.parsePrescription(text)
        assertEquals("Dra. Sofia Alves", result.prescriber.name)
        assertEquals("CRM-SP 123456", result.prescriber.credential)
        assertEquals("Dermatologia", result.prescriber.specialty)
        assertEquals(2, result.medications.size)

        val first = result.medications[0]
        assertEquals("Cefalexina", first.displayName)
        assertEquals(listOf("00:00", "08:00", "16:00"), first.suggestedTimes)
        assertEquals(app.vezuna.domain.Recurrence.DAILY, first.recurrence)

        val second = result.medications[1]
        assertEquals("Creme dermatológico", second.displayName)
        assertEquals("1%", second.strength)
        assertEquals(listOf("21:00"), second.suggestedTimes)
    }

    @Test
    fun preservesDistinctRegimensForSameMedicationAndStrength() {
        val text = """
            1. Prednisona 20 mg
            Tomar 2 comprimidos pela manhã por 5 dias
            2. Prednisona 20 mg
            Tomar 1 comprimido pela manhã por 5 dias
        """.trimIndent()

        val parsed = MedicationPrescriptionParser.parse(text)
        assertEquals(2, parsed.size)
    }

    @Test
    fun filtersClinicAddressPhonePackagingLinesAndTrimsLeadingNoteComma() {
        val text = """
            Dra. Carla Mendes
            CRM: 987654SP - Clínica Médica
            1. Bupropiona XL 300mg, Comprimido revestido (30un)
            Tomar 1 comprimido pela manhã por 30 dias
            Rua Exemplo 100, Bairro Centro, Cidade- sp. telefone 12 900000000
            Fabricante XYZ 1 embalagem
            Sr Farmacêutico, não substituir o item prescrito.
        """.trimIndent()

        val result = MedicationPrescriptionParser.parsePrescription(text)
        assertEquals(1, result.medications.size)
        val med = result.medications.single()
        assertTrue(!med.instructions.contains("Rua Exemplo"))
        assertTrue(!med.instructions.contains("1 embalagem"))
        assertTrue(result.notes.startsWith("não substituir"))
    }

    @Test
    fun ignoresPureNoiseText() {
        val text = """
            CRM: 123456SP
            Paciente: Ana Silva
            Data e hora: 09/12/2026
            QR Code
        """.trimIndent()
        assertTrue(MedicationPrescriptionParser.parse(text).isEmpty())
    }
}
