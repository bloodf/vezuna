package app.vezuna

import app.vezuna.importer.OcrTextParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Synthetic (redacted, non-personal) test cases covering real-world Brazilian lab report formats. */
class OcrParserBrazilianFormatsTest {
    @Test
    fun parsesBrazilianUnitsAndQualifiedRanges() {
        val text = """
            Dentro do intervalo de referência Abaixo do intervalo de referência
            RESULTADO INTERVALO DE REFERÊNCIA
            Hemoglobina 14,2 g/dL 13,5 a 17,5 g/dL
            HCM 29,4 pg 27,0 a 32,0 pg
            Ferro 95 µg/dL de 50 até 160 µg/dL
            IgE Específica para Leite de Vaca (F2) 0,35 kU/L Inferior a 0,10 kU/L
            IgE Específica para Clara de Ovo Inferior a 0,10 kU/L Inferior a 0,10 kU/L
            Ritmo de Filtração Glomerular 98 mL/min/1,73m² Superior a 60 mL/min/1,73m²
            Baixo: 0,35 a 0,70 kU/L
            Moderado: 0,71 a 3,50 kU/L
            Alto: Acima de 3,50 kU/L
            Deficiente: 1,0 - 3,0 ng/mL
            Indeterminado: 3,1 - 4,0 ng/mL
        """.trimIndent()

        val parsed = OcrTextParser.parseMeasurements(text)
        val byName = parsed.associateBy { it.displayName }

        assertEquals(6, parsed.size, "Unexpected parsed rows: ${parsed.map { it.displayName }}")
        assertEquals("14.2", byName["Hemoglobina"]?.value)
        assertEquals("g/dL", byName["Hemoglobina"]?.unit)
        assertEquals("29.4", byName["HCM"]?.value)
        assertEquals("pg", byName["HCM"]?.unit)
        assertEquals("95", byName["Ferro"]?.value)
        assertEquals(50.0, byName["Ferro"]?.referenceRange?.lower)
        assertEquals(160.0, byName["Ferro"]?.referenceRange?.upper)
        assertEquals("0.35", byName["IgE Específica para Leite de Vaca (F2)"]?.value)
        assertEquals("kU/L", byName["IgE Específica para Leite de Vaca (F2)"]?.unit)
        assertEquals("0.10", byName["IgE Específica para Clara de Ovo"]?.value)
        assertEquals("kU/L", byName["IgE Específica para Clara de Ovo"]?.unit)
        assertEquals("98", byName["Ritmo de Filtração Glomerular"]?.value)
        assertEquals("mL/min/1,73m²", byName["Ritmo de Filtração Glomerular"]?.unit)
    }

    @Test
    fun ignoresReferenceLegendRows() {
        val noise = listOf(
            "Baixo: 0,35 a 0,70 kU/L",
            "Moderado: 0,71 a 3,50 kU/L",
            "Deficiente : 1,0 - 3,0 ng/mL",
            "Indeterminado: 3,1 - 4,0 ng/mL",
            "Muito alto: > 190 mg/dL",
            "Dentro do intervalo de referência 10 mg/dL",
        )
        noise.forEach { line ->
            assertNull(OcrTextParser.parseMeasurementLine(line), "Should ignore reference legend line: $line")
        }
        assertTrue(OcrTextParser.parseMeasurements(noise.joinToString("\n")).isEmpty())
    }
}
