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
            "[27/03/2026 08:43] Hb 12.1 g/dL*, Hto 36.8%*, VCM 87 fL, Crea 1.01 mg/dL, OC: no inflamatoria (Proteínas +)",
            defaultComma
        )

        val pipe = SmartLabFormatter.format(
            raw,
            FormatOptions(compactSeparator = CompactSeparator.PIPE)
        )
        assertEquals(
            "[27/03/2026 08:43] Hb 12.1 g/dL* | Hto 36.8%* | VCM 87 fL | Crea 1.01 mg/dL | OC: no inflamatoria (Proteínas +)",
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
            "[16/12/2026 07:30] Hb 12.8 g/dL, Leu 8.500/uL, Crea 1.45 mg/dL*, ELP 138/4.2/102, OC: inflamatoria (Nitritos Positivo, Leucocitos 15-20 /campo)",
            result
        )
    }

    @Test
    fun parsesUcChristus6PageTabularReportWithoutHistoricalOrReferenceContamination() {
        val ucChristus6Pages = """
            Red de Salud UC CHRISTUS   SJQ-Bioquímica
            Paciente: DEMO UC   RUT: 12.345.678-9   F.Nac: 10/04/1965
            Fecha Toma de Muestra : 22/07/23 8:22
            Muestra : Suero
            Glucosa mg/dL 95 [ 70 - 99 ] [ 92 21/02/22 8:56 ]
            . mmol/L 5.27 [ 3.89 - 5.49 ]
            SGOT U/L 19 [ Hasta 50 ] [ 18 21/02/22 8:56 ]
            ukat/L 0.32 [ Hasta 0.83 ]
            SGPT U/L 23 [ Hasta 50 ] [ 27 21/02/22 8:56 ]
            Ind. SGOT/SGPT 0.8 [ 0.8 - 1.5 ]
            Fosf. Alcalinas U/L 86 [ 45 - 115 ]
            Bilirrubina Total mg/dL 0.82 [ Hasta 1.0 ]
            Bilirrubina Directa mg/dL 0.27 [ Hasta 0.3 ]
            --- PAGINA 2 ---
            PERFIL LIPIDICO
            Colesterol Total mg/dL 144 173 21/02/22 8:56
            mmol/L 3.72 4.47 21/02/22 8:56
            Triglicéridos mg/dL 120 333 21/02/22 8:56
            Colesterol HDL mg/dL 36 31 21/02/22 8:56
            ↓
            Colesterol LDL Calculado* mg/dL 84 75 21/02/22 8:56
            Colesterol VLDL Calculado* mg/dL 24 67 21/02/22 8:56
            Colesterol No-HDL mg/dL 108 142 21/02/22 8:56
            ...
            mmm
            aaa
            Valores de Referencia del Perfil Lipídico Adulto
            Colesterol Total < 200 Deseable  200 - 239 Limítrofe
            Triglicéridos < 150 Normal
            Colesterol HDL < 40 Bajo
            Colesterol LDL < 100 Optimo
            --- PAGINA 3 ---
            PERFIL BIOQUIMICO
            Creatinina mg/dL 0.92 [ 0.70 - 1.20 ]
            Nitrógeno Ureico mg/dL 8 [ 8 - 25 ]
            Urea g/L 0.18 [ 0.17 - 0.54 ]
            . mmol/L 3.00 [ 2.83 - 8.99 ]
            Acido Urico mg/dL 5.2 [ 3.6 - 8.5 ]
            Calcio mg/dL 9.1 [ 8.5 - 10.5 ]
            Fósforo mg/dL 3.0 [ 2.5 - 4.5 ]
            Proteinas Totales g/dL 6.8 [ 6.0 - 8.0 ]
            g/L 68 [ 60 - 80 ]
            Albúmina g/dL 4.8 [ 3.5 - 5.0 ]
            --- PAGINA 4 ---
            Muestra : Orina Aislada
            Microalbuminuria mg/dL 0.4 [ Hasta 2.0 ]
            Creatinina mg/dL 65.7
            Microalbuminuria / Creatinina mg/g Crea 6.1 [ Hasta 30.0 ]
            --- PAGINA 5 ---
            Muestra : Plasma Citratado
            COAGULACION
            Tiempo de % 86 [ 70 - 120 ]
            Protrombina
            INR 1.1 [ 1.1 21/02/22 8:56 ]
            --- PAGINA 6 ---
            Muestra : Suero
            Hormona Estimulante de la Tiroides (TSH) uUI/mL 0.582 [ 0.30 - 4.20 ]
            Tiroxina Libre (FT4) ng/dL 1.00 [ 0.93 - 1.70 ]
            Vitamina B12 pg/mL 367 [ 197 - 771 ]
        """.trimIndent()

        val compact = SmartLabFormatter.format(ucChristus6Pages)
        assertTrue(compact.startsWith("[22/07/2023 08:22]"))
        assertContains(compact, "Gli 95 mg/dL")
        assertContains(compact, "GOT 19 U/L")
        assertContains(compact, "GPT 23 U/L")
        assertContains(compact, "Ind. GOT/GPT 0.8")
        assertContains(compact, "FA 86 U/L")
        assertContains(compact, "BT 0.82 mg/dL")
        assertContains(compact, "BD 0.27 mg/dL")
        assertContains(compact, "ColT 144 mg/dL")
        assertContains(compact, "TG 120 mg/dL")
        assertContains(compact, "HDL 36 mg/dL*")
        assertContains(compact, "LDL 84 mg/dL")
        assertContains(compact, "VLDL 24 mg/dL")
        assertContains(compact, "No-HDL 108 mg/dL")
        assertContains(compact, "Crea 0.92 mg/dL")
        assertContains(compact, "BUN 8 mg/dL")
        assertContains(compact, "Urea 0.18 g/L")
        assertContains(compact, "Ác. Úrico 5.2 mg/dL")
        assertContains(compact, "Ca 9.1 mg/dL")
        assertContains(compact, "P 3.0 mg/dL")
        assertContains(compact, "PT 6.8 g/dL")
        assertContains(compact, "Alb 4.8 g/dL")
        assertContains(compact, "Microalb 0.4 mg/dL")
        assertContains(compact, "CreaU 65.7 mg/dL")
        assertContains(compact, "RAC 6.1 mg/g Crea")
        assertContains(compact, "TP 86%")
        assertContains(compact, "INR 1.1")
        assertContains(compact, "TSH 0.582 uUI/mL")
        assertContains(compact, "T4L 1.00 ng/dL")
        assertContains(compact, "Vit B12 367 pg/mL")

        // Verificar que NO se filtraron valores históricos del 21/02/22 ni tabla lipídica ni CreaU pisó a Crea
        assertFalse(compact.contains("173"))
        assertFalse(compact.contains("333"))
        assertFalse(compact.contains("200"))
        assertFalse(compact.contains("150"))
        assertFalse(compact.contains("OC: normal"))
    }

    @Test
    fun extractsCriticalUrgencyAnalytesAndUnlistedFallbackExams() {
        val raw = """
            Toma de Muestra: 18/12/2026 05:30
            Amonio                   68.0  umol/L  *  11.0 - 35.0
            Calcio Iónico Arterial   1.04  mmol/L  *  1.12 - 1.32
            Lactato                  3.40  mmol/L  *  0.50 - 2.20
            Troponina US             42.5  ng/L    *  < 14.0
            NT-proBNP                1850  pg/mL   *  < 125
            CK Total                 410   U/L     *  30 - 200
            Lipasa                   38    U/L        13 - 60
            Cistatina C              1.48  mg/L    *  0.55 - 1.15
            Prealbúmina mg/dL 22 [ 20 - 40 ]
            Nota: Muestra procesada en equipo de urgencia
            Método: Quimioluminiscencia
        """.trimIndent()

        val compact = SmartLabFormatter.format(raw)
        assertContains(compact, "[18/12/2026 05:30]")
        assertContains(compact, "Amonio 68 umol/L*")
        assertContains(compact, "CaI 1.04 mmol/L*")
        assertContains(compact, "Lactato 3.4 mmol/L*")
        assertContains(compact, "Trop US 42.5 ng/L*")
        assertContains(compact, "NT-proBNP 1850 pg/mL*")
        assertContains(compact, "CK 410 U/L*")
        assertContains(compact, "Lipasa 38 U/L")
        assertContains(compact, "Cistatina C 1.48 mg/L*")
        assertContains(compact, "Prealbúmina 22 mg/dL")
        assertFalse(compact.contains("Nota"))
        assertFalse(compact.contains("Quimioluminiscencia"))

        val structured = SmartLabFormatter.format(
            raw,
            FormatOptions(format = OutputFormat.STRUCTURED)
        )
        assertContains(structured, "Cardíaco / Urgencias:")
        assertContains(structured, "Otros Exámenes:")
        assertContains(structured, "Cistatina C 1.48 mg/L* [(A) Alto]")
        assertContains(structured, "Prealbúmina 22 mg/dL")
    }

    @Test
    fun portsPolarisRulesForIronSynthesisInflammatoryUrineSmearAndPipeLines() {
        val raw = """
            18/12/2026 08:23 | Amonio | 72 | umol/L | 11 - 35
            18/12/2026 08:23 | Fierro Sérico | 35 | ug/dL | 50 - 170
            18/12/2026 08:23 | % Saturación | 11 | % | 20 - 50
            18/12/2026 08:23 | Ferritina | 14 | ng/mL | 15 - 300
            CA-125              68.0   U/mL   *  < 35.0
            Anti-TPO            145.0  UI/mL  *  < 34.0
            T3 Libre            2.80   pg/mL     2.00 - 4.40
            ANA                 Positivo 1/320 (Homogéneo)
            FROTIS SANGUINEO
            Serie Roja: Anisocitosis moderada con presencia de esquistocitos
            ORINA COMPLETA
            Leucocitos: 15-20 /campo
            Nitritos: Positivo
            Bacterias: Abundantes
            Células Epiteliales: Abundantes
        """.trimIndent()

        val compact = SmartLabFormatter.format(raw)
        assertContains(compact, "[18/12/2026 08:23]")
        assertContains(compact, "Amonio 72 umol/L*")
        assertContains(compact, "Cinética Fe: Fe 35 ug/dL*, %Sat 11%*, Ferritina 14 ng/mL*")
        assertContains(compact, "CA-125 68 U/mL*")
        assertContains(compact, "Anti-TPO 145 UI/mL*")
        assertContains(compact, "T3L 2.8 pg/mL")
        assertContains(compact, "ANA 1/320 (Homogéneo)*")
        assertContains(compact, "Frotis: Serie Roja: Anisocitosis moderada con presencia de esquistocitos")
        assertContains(compact, "OC: inflamatoria (Nitritos Positivo, Leucocitos 15-20 /campo, Bacterias Abundantes) (posible contaminación)")

        val structured = SmartLabFormatter.format(
            raw,
            FormatOptions(format = OutputFormat.STRUCTURED)
        )
        assertContains(structured, "Marcadores Tumorales:")
        assertContains(structured, "Cinética de Fierro:")
    }

    @Test
    fun assignsTshWhiteAndRedCellsTtpkAndAlbGlobRatioToCorrectProfilesAndMergesMultilineTtpk() {
        val raw = """
            Fecha de Toma: 18/12/2026 09:00
            Leucocitos totales       7.8     x10^3/uL     4.0 - 11.0
            Recuento de eritrocitos  4.85    x10^6/uL     4.20 - 5.80
            Proteínas Totales        7.1     g/dL         6.0 - 8.3
            Albúmina                 4.3     g/dL         3.5 - 5.0
            Globulinas               2.8     g/dL         2.0 - 3.5
            Índice (alb/glob)        1.54                 1.10 - 2.20
            Tiempo de Protrombina    88      %            70 - 120
            INR                      1.05                 0.80 - 1.20
            Tiempo parcial de seg    29.4                 [ 22.0 - 38.0 ]
            tromboplastina
            Fibrinógeno              310     mg/dL        200 - 400
            Tirotropina              2.15    uUI/mL       0.40 - 4.50
        """.trimIndent()

        val structured = SmartLabFormatter.format(
            raw,
            FormatOptions(format = OutputFormat.STRUCTURED, includeUnits = true)
        )
        assertContains(structured, "Hemograma:")
        assertContains(structured, "Leu 7.800")
        assertContains(structured, "GR 4.85 x10^6/uL")
        assertContains(structured, "Perfil Bioquímico:")
        assertContains(structured, "PT 7.1 g/dL")
        assertContains(structured, "Alb 4.3 g/dL")
        assertContains(structured, "Globulinas 2.8 g/dL")
        assertContains(structured, "Índice (alb/glob) 1.54")
        assertContains(structured, "Coagulación:")
        assertContains(structured, "TP 88%")
        assertContains(structured, "INR 1.05")
        assertContains(structured, "TTPK 29.4 seg")
        assertContains(structured, "Fib 310 mg/dL")
        assertContains(structured, "Tiroides / Endocrinología:")
        assertContains(structured, "TSH 2.15 uUI/mL")
        assertFalse(structured.contains("Otros Exámenes", ignoreCase = true))

        val compact = SmartLabFormatter.format(raw)
        assertContains(compact, "GR 4.85 x10^6/uL, Leu 7.800")
        assertContains(compact, "PT 7.1 g/dL, Alb 4.3 g/dL, Globulinas 2.8 g/dL, Índice (alb/glob) 1.54")
        assertContains(compact, "TP 88%, INR 1.05, TTPK 29.4 seg, Fib 310 mg/dL")
        assertContains(compact, "TSH 2.15 uUI/mL")

        val aliasesRaw = """
            Fecha de Toma: 18/12/2026 09:30
            GB                       6.4     x10^3/uL     4.0 - 11.0
            Hematíes                 4.50    x10^6/uL     4.00 - 5.50
            Relación Albúmina/Globulina 1.45              1.10 - 2.20
            Tiempo parcial de
            tromboplastina           31.2    seg          22.0 - 38.0
            Hormona estimulante de la tiroides 1.90 uUI/mL 0.40 - 4.50
        """.trimIndent()

        val aliasesStructured = SmartLabFormatter.format(
            aliasesRaw,
            FormatOptions(format = OutputFormat.STRUCTURED, includeUnits = true)
        )
        assertContains(aliasesStructured, "Hemograma: Leu 6.400 x10^3/uL · GR 4.5 x10^6/uL")
        assertContains(aliasesStructured, "Perfil Bioquímico: Índice (alb/glob) 1.45")
        assertContains(aliasesStructured, "Coagulación: TTPK 31.2 seg")
        assertContains(aliasesStructured, "Tiroides / Endocrinología: TSH 1.9 uUI/mL")
        assertFalse(aliasesStructured.contains("Otros Exámenes", ignoreCase = true))
    }

    @Test
    fun normalizesHormonaTiroestimulanteTshWithEllipsisToTiroidesEndocrinologia() {
        val raw = """
            Fecha de Toma: 18/12/2026 10:15
            HORMONA TIROESTIMULANTE (TSH)... 0.55 uUI/mL
            Tiroxina Libre (FT4)...          1.15 ng/dL
            Anti-TPO                         18.0 UI/mL
        """.trimIndent()

        val structured = SmartLabFormatter.format(
            raw,
            FormatOptions(format = OutputFormat.STRUCTURED, includeUnits = true)
        )
        assertContains(structured, "Tiroides / Endocrinología: TSH 0.55 uUI/mL · T4L 1.15 ng/dL · Anti-TPO 18 UI/mL")
        assertFalse(structured.contains("Otros Exámenes", ignoreCase = true))

        val compact = SmartLabFormatter.format(raw)
        assertEquals("[18/12/2026 10:15] TSH 0.55 uUI/mL, T4L 1.15 ng/dL, Anti-TPO 18 UI/mL", compact)
    }

    @Test
    fun extractsActualTshValueBeforeUnitAndRangeInHospitalTabularReport() {
        val raw = """
            Procedencia  : UPCA P2 E1
            Resultado  Unidad  Intervalo de Referencia  Resultados anteriores
            HORMONA TIROESTIMULANTE (TSH)  0.09  uUI/ml  * 0.55 - 4.78
            TIROXINA LIBRE (T4L)  0.86  ng/dL  * 0.89 - 1.76
            Proteína C Reactiva  4.53  mg/dL  * 0.00 - 0.50
            Cistatina C  1.48  mg/L  * 0.55 - 1.15
        """.trimIndent()

        val structured = SmartLabFormatter.format(
            raw,
            FormatOptions(format = OutputFormat.STRUCTURED, includeUnits = true)
        )
        assertContains(structured, "Tiroides / Endocrinología: TSH 0.09 uUI/mL* [(B) Bajo] · T4L 0.86 ng/dL* [(B) Bajo]")
        assertContains(structured, "Marcadores Inflamatorios: PCR 4.53 mg/dL* [(A) Alto]")
        assertContains(structured, "Otros Exámenes: Cistatina C 1.48 mg/L* [(A) Alto]")
        assertFalse(structured.contains("TSH..."))
        assertFalse(structured.contains("0.55 uUI/mL"))

        val compact = SmartLabFormatter.format(raw)
        assertEquals(
            "TSH 0.09 uUI/mL*, T4L 0.86 ng/dL*, PCR 4.53 mg/dL*, Cistatina C 1.48 mg/L*",
            compact
        )
    }

    @Test
    fun filtersAdministrativeNoiseAndClassifiesAllCoagulationTestsUnderCoagulacion() {
        val raw = """
            Fecha de Toma: 18/12/2026 11:00
            Sucursal: Centro Médico Providencia
            Dirección: Av. Libertador 1234, Santiago
            Comuna: Providencia   Región: Metropolitana
            Fono: 223456789   E-mail: contacto@laboratorio.cl   www.laboratorio.cl
            TP                         84      %        70 - 120
            INR                        1.08             0.80 - 1.20
            TTPa                       31.5    seg      22.0 - 38.0
            Fibrinógeno                340     mg/dL    200 - 400
            Dímero D                   620     ng/mL  * < 500
            Tiempo de Trombina         17.2    seg      14.0 - 21.0
            Antitrombina III           95      %        80 - 120
            Proteína C                 92      %        70 - 140
            Proteína S                 85      %        60 - 140
            Factor VIII                110     %        50 - 150
            Factor IX                  98      %        50 - 150
            Factor de von Willebrand   105     %        50 - 160
            Anticoagulante Lúpico      Negativo
            Proteína C Reactiva        2.1     mg/L     < 5.0
            Validado por: TM Juan Pérez
            Director Técnico: Dr. Carlos Rojas
            Firma y Timbre: Reg. Superintendencia 44556
        """.trimIndent()

        val structured = SmartLabFormatter.format(
            raw,
            FormatOptions(format = OutputFormat.STRUCTURED, includeUnits = true)
        )
        assertContains(structured, "Coagulación:")
        assertContains(structured, "TP 84%")
        assertContains(structured, "INR 1.08")
        assertContains(structured, "TTPK 31.5 seg")
        assertContains(structured, "Fib 340 mg/dL")
        assertContains(structured, "Dímero D 620 ng/mL* [(A) Alto]")
        assertContains(structured, "TT 17.2 seg")
        assertContains(structured, "AT-III 95%")
        assertContains(structured, "Proteína C 92%")
        assertContains(structured, "Proteína S 85%")
        assertContains(structured, "Factor VIII 110%")
        assertContains(structured, "Factor IX 98%")
        assertContains(structured, "Factor vW 105%")
        assertContains(structured, "Ac. Lúpico Negativo")
        assertContains(structured, "Marcadores Inflamatorios: PCR 2.1 mg/L")
        assertFalse(structured.contains("Otros Exámenes", ignoreCase = true))
        assertFalse(structured.contains("Juan Pérez"))
        assertFalse(structured.contains("Libertador"))
        assertFalse(structured.contains("1234"))
        assertFalse(structured.contains("223456789"))
        assertFalse(structured.contains("Superintendencia"))

        val ttpkFullRaw = """
            Fecha de Toma: 18/12/2026 11:15
            Actividad de Protrombina       86    %     70 - 120
            Tiempo parcial de tromboplastina 28.9 seg  22.0 - 38.0
            Validado por: T.M. María Soto
            Calle Los Leones 450, Depto 201, Santiago
        """.trimIndent()

        val ttpkStructured = SmartLabFormatter.format(
            ttpkFullRaw,
            FormatOptions(format = OutputFormat.STRUCTURED, includeUnits = true)
        )
        assertEquals(
            "Fecha toma de muestra: 18/12/2026 11:15\nCoagulación: TP 86% · TTPK 28.9 seg",
            ttpkStructured
        )
        assertFalse(ttpkStructured.contains("Otros Exámenes", ignoreCase = true))
    }
}
