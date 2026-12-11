package app.vezuna

import app.vezuna.ui.care.conciseReminderDetail
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CareReminderFormatterTest {
    @Test
    fun filtersPrescriptionClutterFromReminderCards() {
        val noisy = """
            Tomar 1/2 comprimido pela manhã, via oral, por 7 dias.
            Após esse periodo de 7 dias, tomar 1 comprimido via oral pela manhã, por 60 dias.
            Rua Exemplo 95, Bairro Centro, Cidade- sp. telefone 12 900000000
            Bupropiona XL 300mg, Comprimido revestido de liberação prolongada (30un)
            GSK - Glaxosmithkline 1 embalagem; Cloridrato de bupropiona 300mg
            Prescrito por Dra. Carla Mendes · Medicina integrativa · CRM 987654SP
        """.trimIndent()

        val summary = conciseReminderDetail("300mg", noisy, "Bupropiona XL")
        assertEquals("300mg · Tomar 1/2 comprimido pela manhã, via oral, por 7 dias", summary)
        assertFalse(summary.contains("Rua Exemplo"))
        assertFalse(summary.contains("telefone"))
        assertFalse(summary.contains("embalagem"))
        assertFalse(summary.contains("Prescrito por"))
        assertFalse(summary.contains("CRM"))
    }

    @Test
    fun returnsStrengthOnlyWhenInstructionsArePureBoilerplate() {
        val summary = conciseReminderDetail(
            "500 mg",
            "Prescrito por Dr. Lucas Ferreira · CRM 112233SP",
            "Metformina",
        )
        assertEquals("500 mg", summary)
    }

    @Test
    fun trimsLongInstructionAtWordBoundary() {
        val longLine = "Tomar 1 cápsula junto com o almoço e outra cápsula junto com o jantar sempre com bastante água durante todo o período indicado"
        val summary = conciseReminderDetail("500 mg", longLine, "Suplemento")
        assertTrue(summary.startsWith("500 mg · Tomar 1 cápsula"))
        assertTrue(summary.endsWith("…"))
        assertTrue(summary.length <= 110)
    }
}
