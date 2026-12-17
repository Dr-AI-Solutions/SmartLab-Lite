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

    @Test
    fun parsesVenousAndArterialBloodGasesWithPhWithoutUnitAndSignedEb() {
        val gsvRaw = """
            Toma de Muestra: 13/12/2026 10:15
            GASES VENOSOS
            pH               7.36                7.32 - 7.42
            pCO2             48.3    mmHg        41.0 - 51.0
            pO2              23.0    mmHg        20.0 - 49.0
            HCO3             26.5    mEq/L       22.0 - 27.0
            Exceso de Base   +0.9    mEq/L       -2.0 - +2.0
            Lactato          1.4     mmol/L      0.5 - 2.2
        """.trimIndent()

        val compactNoUnits = SmartLabFormatter.format(
            gsvRaw,
            FormatOptions(format = OutputFormat.COMPACT, includeUnits = false)
        )
        assertEquals(
            "[13/12/2026 10:15] GSV (pH 7.36, pCO2 48.3, pO2 23.0, HCO3 26.5, EB +0.9, Lactato 1.4)",
            compactNoUnits
        )

        val structured = SmartLabFormatter.format(
            gsvRaw,
            FormatOptions(format = OutputFormat.STRUCTURED, includeUnits = true)
        )
        assertContains(structured, "Gases en Sangre (GSV):")
        assertContains(structured, "pH 7.36 (Ref: 7.32 - 7.42)")
        assertContains(structured, "EB +0.9 mEq/L (Ref: -2.0 - +2.0)")

        val gsaRaw = """
            Toma de Muestra: 13/12/2026 11:00
            GASES EN SANGRE
            Muestra: Sangre Arterial
            pH               7.28  *  7.35 - 7.45
            pCO2             55.0  *  mmHg  35.0 - 45.0
            pO2              62.0  *  mmHg  80.0 - 100.0
            HCO3             24.0     mEq/L 22.0 - 26.0
            EB               -3.4  *  mEq/L -2.0 - +2.0
            SatO2            91.2  *  %     95.0 - 100.0
        """.trimIndent()

        val gsaCompact = SmartLabFormatter.format(
            gsaRaw,
            FormatOptions(format = OutputFormat.COMPACT, includeUnits = false)
        )
        assertContains(gsaCompact, "GSA (pH 7.28*, pCO2 55.0*, pO2 62.0*, HCO3 24.0, EB -3.4*, SatO2 91.2*)")
    }

    @Test
    fun parsesMultilineHemoculturesAndMicrobiologyCultures() {
        val negativeRaw = """
            Toma de Muestra: 08/12/2026 09:00
            HEMOCULTIVO x2
            Resultado: Negativo definitivo a los 5 días

            UROCULTIVO
            Resultado: Sin desarrollo bacteriano a las 48 hrs
        """.trimIndent()

        val negCompact = SmartLabFormatter.format(negativeRaw)
        assertEquals(
            "[08/12/2026 09:00] HMC x2: negativos (5 días), Urocultivo: sin desarrollo (48 hrs)",
            negCompact
        )

        val positiveRaw = """
            Toma de Muestra: 13/12/2026 12:20
            HEMOCULTIVO
            Fecha Resultado: 14/12/2026
            Microorganismo aislado: Escherichia coli
            Mecanismo de resistencia: Productora de BLEE

            CULTIVO DE SECRECION
            Aislamiento: Staphylococcus aureus MRSA
        """.trimIndent()

        val posCompact = SmartLabFormatter.format(positiveRaw)
        assertEquals(
            "[13/12/2026 12:20] HMC (+): E. coli BLEE, Cultivo secreción (+): S. aureus MRSA",
            posCompact
        )

        val posStructured = SmartLabFormatter.format(
            positiveRaw,
            FormatOptions(format = OutputFormat.STRUCTURED)
        )
        assertContains(posStructured, "Microbiología:")
        assertContains(posStructured, "Hemocultivos (14/12/2026):")
        assertContains(posStructured, "Escherichia coli")
        assertContains(posStructured, "[Positivo*]")
    }

    @Test
    fun parsesAllPagesSeparatedByPageMarkersWithoutLosingLaterPages() {
        val multiPageText = """
            Toma de Muestra: 16/12/2026 07:30
            HEMOGRAMA
            Hemoglobina   12.8   g/dL   12.0 - 16.0
            Leucocitos    8.50   x10^3/uL  4.0 - 11.0
            --- PAGINA 2 ---
            PERFIL BIOQUIMICO Y RENAL
            Creatinina    1.45 * mg/dL  0.50 - 1.10
            Sodio         138    mEq/L  135 - 145
            Potasio       4.2    mEq/L  3.5 - 5.1
            Cloro         102    mEq/L  98 - 107
            --- PAGINA 3 ---
            ORINA COMPLETA
            Nitritos      Positivo
            Leucocitos    15-20 /campo
        """.trimIndent()

        val result = SmartLabFormatter.format(multiPageText)
        assertEquals(
            "[16/12/2026 07:30] Hb 12.8 g/dL, Leu 8.500/uL, Crea 1.45 mg/dL*, ELP 138/4.2/102, OC: Nitritos Positivo, Leucocitos 15-20 /campo",
            result
        )
    }
}
