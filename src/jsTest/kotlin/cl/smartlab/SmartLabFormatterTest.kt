package cl.smartlab

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SmartLabFormatterTest {

    @Test
    fun avoidsDoubleThousandsMultiplicationAndEvaluatesRealRangeStatus() {
        val raw = """
            Fecha/Hora de Toma de Muestra: 13/12/2026 08:30
            F.Nac: 02/03/1980  RUT: 12.345.678-9  Protocolo: 991122  Fecha Impresión: 13/12/2026 12:00
            Leucocitos       3.7     x10^3/uL   *  4.0 - 11.0
            Plaquetas        186     x10^3/uL      150 - 450
        """.trimIndent()

        val structured = SmartLabFormatter.format(
            raw,
            FormatOptions(format = OutputFormat.STRUCTURED, includeUnits = true, onlyAltered = false)
        )
        assertContains(structured, "Leu 3.700/uL* [(B) Bajo]")
        assertContains(structured, "Plaq 186.000/uL")
        assertFalse(structured.contains("Alto"))
        assertFalse(structured.contains("186.000.000"))

        val compactOnlyAltered = SmartLabFormatter.format(
            raw,
            FormatOptions(format = OutputFormat.COMPACT, includeUnits = true, onlyAltered = true)
        )
        assertEquals("[13/12/2026 08:30] Leu 3.700/uL*", compactOnlyAltered)
    }

    @Test
    fun capturesPotassiumIgnoringAsteriskHistoricalDateAndIsolatesUrinaryElectrolytes() {
        val raw = """
            Recepción: 13/12/2026 09:10
            SODIO            142     mEq/L      135 - 145
            POTASIO          3.13    mEq/L  *   3.50 - 5.10    3.15 (21/11/2026)
            CLORO            105     mEq/L      98 - 107

            ORINA COMPLETA Y ELECTROLITOS EN ORINA
            Sodio            45      mEq/L
            Potasio          28.4    mEq/L
            Cloro            52      mEq/L
            Color            Amarillo
            Aspecto          Límpido
            Nitritos         No Reactivo
            Leucocitos       0-2 /campo
            Bacterias        Escasas
        """.trimIndent()

        val compact = SmartLabFormatter.format(
            raw,
            FormatOptions(format = OutputFormat.COMPACT, includeUnits = true, onlyAltered = false)
        )
        assertContains(compact, "[13/12/2026 09:10]")
        assertContains(compact, "ELP 142/3.13*/105")
        assertContains(compact, "NaU 45 mEq/L")
        assertContains(compact, "KU 28.4 mEq/L")
        assertContains(compact, "ClU 52 mEq/L")
        assertContains(compact, "OC: normal")

        val structured = SmartLabFormatter.format(
            raw,
            FormatOptions(format = OutputFormat.STRUCTURED, includeUnits = true, onlyAltered = false)
        )
        assertContains(structured, "K 3.13 mEq/L* [(B) Bajo]")
        assertContains(structured, "Leucocitos: 0-2 /campo")
        assertContains(structured, "Bacterias: Escasas")
        assertContains(structured, "Nitritos: No Reactivo")
    }

    @Test
    fun parsesMdrd4VfgAndPrioritizesLdhOverLactate() {
        val raw = """
            Toma de Muestra: 12/12/2026 11:00
            Vel. de Filtración Glomerular Estimada MDRD-4 > 60 mL/min/1.73m2
            LACTATO DESHIDROGENASA 310 U/L * 120 - 246
            Ácido Láctico          1.4 mmol/L 0.5 - 2.2
        """.trimIndent()

        val compact = SmartLabFormatter.format(
            raw,
            FormatOptions(format = OutputFormat.COMPACT, includeUnits = true, onlyAltered = false)
        )
        assertContains(compact, "VFG >60 mL/min/1.73m2")
        assertContains(compact, "LDH 310 U/L*")
        assertContains(compact, "Lactato 1.4 mmol/L")
    }

    @Test
    fun supportsIronKineticsBoneEndocrineAndMultilineRheumatologySerology() {
        val raw = """
            Fecha de Toma: 11/12/2026 07:45
            Fierro Sérico       38    µg/dL  *  50 - 170
            % Saturación        14    %      *  20 - 50
            TIBC                410   µg/dL     250 - 450
            Ferritina           12    ng/mL  *  15 - 300
            25-OH Vitamina D    18.5  ng/mL  *  30 - 100
            PTH Intacta         88.0  pg/mL  *  15 - 65
            ANA                 Positivo
            Patrón: Homogéneo 1/320
            HBsAg               No Reactivo
            Anti-HCV            No Reactivo
            VIH                 Negativo
            VDRL                No Reactivo
        """.trimIndent()

        val compact = SmartLabFormatter.format(
            raw,
            FormatOptions(format = OutputFormat.COMPACT, includeUnits = true, onlyAltered = false)
        )
        assertContains(compact, "Fe 38 ug/dL*")
        assertContains(compact, "%Sat 14%*")
        assertContains(compact, "Ferritina 12 ng/mL*")
        assertContains(compact, "25-OH Vit D 18.5 ng/mL*")
        assertContains(compact, "PTH 88 pg/mL*")
        assertContains(compact, "ANA Positivo (Patrón: Homogéneo 1/320)")
        assertContains(compact, "Serología: HBsAg/Anti-HCV/VIH/VDRL (-)")
    }

    @Test
    fun compactFormatDefaultsToCommaSeparatorAndSupportsPipeSeparator() {
        val raw = """
            Fecha/Hora de Toma de Muestra: 27/03/2026 08:43
            Hemoglobina   12.1  g/dL  *  13.0 - 17.0
            Hematocrito   36.8  %     *  40.0 - 50.0
            VCM           87    fL       80 - 100
            Creatinina    1.01  mg/dL    0.70 - 1.20
            ORINA COMPLETA
            Proteínas     +
        """.trimIndent()

        val defaultComma = SmartLabFormatter.format(raw)
        assertEquals(
            "[27/03/2026 08:43] Hb 12.1 g/dL*, Hto 36.8%*, VCM 87 fL, Crea 1.01 mg/dL, OC: Proteínas +",
            defaultComma
        )

        val pipe = SmartLabFormatter.format(
            raw,
            FormatOptions(compactSeparator = CompactSeparator.PIPE)
        )
        assertEquals(
            "[27/03/2026 08:43] Hb 12.1 g/dL* | Hto 36.8%* | VCM 87 fL | Crea 1.01 mg/dL | OC: Proteínas +",
            pipe
        )
    }
}
