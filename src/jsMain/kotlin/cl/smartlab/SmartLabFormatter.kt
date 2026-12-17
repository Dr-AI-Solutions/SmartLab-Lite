package cl.smartlab

import kotlin.math.abs
import kotlin.math.roundToLong

enum class OutputFormat(val label: String) {
    COMPACT("Compacto (Evolución)"),
    STRUCTURED("Estructurado por Perfiles")
}

enum class CompactSeparator(val label: String, val delimiter: String) {
    COMMA("Coma (,)", ", "),
    PIPE("Barra (|)", " | ")
}

data class FormatOptions(
    val format: OutputFormat = OutputFormat.COMPACT,
    val includeUnits: Boolean = true,
    val onlyAltered: Boolean = false,
    val compactSeparator: CompactSeparator = CompactSeparator.COMMA
)

data class LabBatchInput(
    val sourceName: String,
    val rawText: String,
    val overrideDate: String? = null,
    val overrideTime: String? = null
)

enum class ValueStatus(val tag: String, val compactMarker: String) {
    NORMAL("Normal", ""),
    HIGH("(A) Alto", "*"),
    LOW("(B) Bajo", "*"),
    ABNORMAL("Alterado", "*")
}

enum class LabProfile(val title: String) {
    HEMOGRAMA("Hemograma"),
    FROTIS("Frotis Sanguíneo"),
    GASES("Gases en Sangre"),
    RENAL("Función Renal"),
    ELP("Electrolitos (ELP)"),
    BIOQUIMICO("Perfil Bioquímico"),
    HEPATICO("Perfil Hepático"),
    LIPIDICO("Perfil Lipídico"),
    COAGULACION("Coagulación"),
    FIERRO("Cinética de Fierro"),
    ENDOCRINO_OSEO("Endocrino / Metabolismo Óseo"),
    INFLAMATORIOS("Marcadores Inflamatorios"),
    REUMATO_SEROLOGIA("Reumatología y Serologías"),
    ORINA("Orina Completa y Electrolitos Urinarios"),
    MICROBIOLOGIA("Microbiología")
}

data class AnalyteDefinition(
    val key: String,
    val shortName: String,
    val profile: LabProfile,
    val defaultUnit: String,
    val minNormal: Double? = null,
    val maxNormal: Double? = null,
    val isCountThousands: Boolean = false,
    val decimals: Int = 1,
    val isQualitativeCapable: Boolean = false,
    val isSerology: Boolean = false,
    val preserveFixedDecimals: Boolean = false,
    val preservePlusSign: Boolean = false,
    val aliases: List<String>
)

data class ParsedReferenceRange(
    val min: Double?,
    val max: Double?,
    val rawText: String? = null
)

data class ParsedAnalyte(
    val definition: AnalyteDefinition,
    val rawScaleValue: Double?,
    val hasThousandUnit: Boolean,
    val formattedValue: String,
    val comparator: String,
    val unit: String,
    val status: ValueStatus,
    val referenceText: String? = null
) {
    val isAbnormal: Boolean get() = status != ValueStatus.NORMAL
}

data class UrineFinding(
    val label: String,
    val value: String,
    val referenceText: String? = null,
    val status: ValueStatus
) {
    val isAbnormal: Boolean get() = status != ValueStatus.NORMAL
}

data class FrotisFinding(
    val label: String,
    val value: String,
    val isAbnormal: Boolean
)

enum class CultureKind(
    val compactName: String,
    val structuredName: String
) {
    HEMOCULTIVO("HMC", "Hemocultivos"),
    UROCULTIVO("Urocultivo", "Urocultivo"),
    CULTIVO_CORRIENTE("Cultivo corriente", "Cultivo corriente"),
    CULTIVO_SECRECION("Cultivo secreción", "Cultivo de secreción"),
    COPROCULTIVO("Coprocultivo", "Coprocultivo"),
    CULTIVO_HONGOS("Cultivo hongos", "Cultivo de hongos"),
    CULTIVO_OTRO("Cultivo", "Cultivo")
}

data class CultureFinding(
    val kind: CultureKind,
    val sampleCount: Int?,
    val isPositive: Boolean,
    val durationLabel: String?,
    val mentionsSinDesarrollo: Boolean,
    val organismCompact: String?,
    val organismFull: String?,
    val resistanceKey: String?,
    val rawSummary: String,
    val reportDate: String? = null
)

private class CultureAccumulator(
    val kind: CultureKind,
    var sampleCount: Int?,
    var reportDate: String? = null,
    val lines: MutableList<String> = mutableListOf()
)

data class ParsedExamReport(
    val examDate: String?,
    val examTime: String?,
    val gasSampleType: String?,
    val analytes: LinkedHashMap<String, ParsedAnalyte>,
    val urineFindings: MutableList<UrineFinding>,
    val frotisFindings: MutableList<FrotisFinding>,
    val cultures: MutableList<CultureFinding>,
    val hasUrineExam: Boolean,
    val hasFrotisExam: Boolean
) {
    val examDateTime: String?
        get() = when {
            !examDate.isNullOrBlank() && !examTime.isNullOrBlank() -> "$examDate $examTime"
            !examDate.isNullOrBlank() -> examDate
            else -> null
        }
}

private enum class ParseSection {
    GENERAL,
    HEMOGRAMA,
    FROTIS,
    GASES,
    BIOQUIMICO,
    RENAL,
    ELP,
    HEPATICO,
    LIPIDICO,
    COAGULACION,
    FIERRO,
    ENDOCRINO_OSEO,
    REUMATO_SEROLOGIA,
    ORINA,
    MICROBIOLOGIA
}

/**
 * Motor determinista de normalización y formateo clínico calibrado para informes
 * hospitalarios (estilo Modulab / hospitales chilenos), incluyendo Gases en Sangre
 * (GSV/GSA) y Microbiología / Hemocultivos.
 */
object SmartLabFormatter {

    // Orden estricto: LDH antes que Lactato, VFG antes que genéricos, analitos compuestos antes que cortos
    private val definitions: List<AnalyteDefinition> = listOf(
        // Hemograma
        AnalyteDefinition("HB", "Hb", LabProfile.HEMOGRAMA, "g/dL", 12.0, 17.5, false, 1, false, false, false, false,
            listOf("hemoglobina", "hb", "hgb")),
        AnalyteDefinition("HTO", "Hto", LabProfile.HEMOGRAMA, "%", 36.0, 52.0, false, 1, false, false, false, false,
            listOf("hematocrito", "hto", "hct")),
        AnalyteDefinition("GR", "GR", LabProfile.HEMOGRAMA, "x10^6/uL", 4.0, 6.0, false, 2, false, false, false, false,
            listOf("recuento de eritrocitos", "eritrocitos", "globulos rojos", "rbc")),
        AnalyteDefinition("VCM", "VCM", LabProfile.HEMOGRAMA, "fL", 80.0, 100.0, false, 1, false, false, false, false,
            listOf("volumen corpuscular medio", "vcm", "mcv")),
        AnalyteDefinition("HCM", "HCM", LabProfile.HEMOGRAMA, "pg", 27.0, 34.0, false, 1, false, false, false, false,
            listOf("hemoglobina corpuscular media", "hcm", "mch")),
        AnalyteDefinition("CHCM", "CHCM", LabProfile.HEMOGRAMA, "g/dL", 32.0, 36.0, false, 1, false, false, false, false,
            listOf("concentracion hb corpuscular media", "chcm", "mchc")),
        AnalyteDefinition("RDW", "RDW", LabProfile.HEMOGRAMA, "%", 11.5, 15.0, false, 1, false, false, false, false,
            listOf("ancho de distribucion eritrocitaria", "ancho distribucion eritrocitaria", "rdw", "ade")),
        AnalyteDefinition("LEU", "Leu", LabProfile.HEMOGRAMA, "/uL", 4.0, 11.0, true, 0, false, false, false, false,
            listOf("recuento de leucocitos", "leucocitos", "globulos blancos", "wbc", "leu")),
        AnalyteDefinition("RAN", "RAN", LabProfile.HEMOGRAMA, "/uL", 1.5, 7.5, true, 0, false, false, false, false,
            listOf("recuento absoluto de neutrofilos", "neutrofilos absolutos", "ran", "anc")),
        AnalyteDefinition("NEUT", "Neut", LabProfile.HEMOGRAMA, "%", 40.0, 75.0, false, 1, false, false, false, false,
            listOf("neutrofilos", "segmentados", "polimorfonucleares", "pmn")),
        AnalyteDefinition("BAC", "Bac", LabProfile.HEMOGRAMA, "%", 0.0, 5.0, false, 1, false, false, false, false,
            listOf("baciliformes", "cayados")),
        AnalyteDefinition("RAL", "RAL", LabProfile.HEMOGRAMA, "/uL", 1.0, 4.0, true, 0, false, false, false, false,
            listOf("recuento absoluto de linfocitos", "linfocitos absolutos", "ral", "alc")),
        AnalyteDefinition("LINF", "Linf", LabProfile.HEMOGRAMA, "%", 20.0, 45.0, false, 1, false, false, false, false,
            listOf("linfocitos", "linf")),
        AnalyteDefinition("MONO", "Mono", LabProfile.HEMOGRAMA, "%", 2.0, 10.0, false, 1, false, false, false, false,
            listOf("monocitos", "mono")),
        AnalyteDefinition("EOS", "Eos", LabProfile.HEMOGRAMA, "%", 0.0, 5.0, false, 1, false, false, false, false,
            listOf("eosinofilos", "eos")),
        AnalyteDefinition("BAS", "Bas", LabProfile.HEMOGRAMA, "%", 0.0, 2.0, false, 1, false, false, false, false,
            listOf("basofilos", "bas")),
        AnalyteDefinition("PLAQ", "Plaq", LabProfile.HEMOGRAMA, "/uL", 150.0, 450.0, true, 0, false, false, false, false,
            listOf("recuento de plaquetas", "plaquetas", "plaq", "plt", "trombocitos")),

        // Gases en Sangre (pH, pCO2, pO2, HCO3, EB, SatO2, Lactato)
        AnalyteDefinition("GAS_PH", "pH", LabProfile.GASES, "", 7.35, 7.45, false, 2, false, false, true, false,
            listOf("ph sanguineo", "ph arterial", "ph venoso", "ph actual", "ph")),
        AnalyteDefinition("GAS_PCO2", "pCO2", LabProfile.GASES, "mmHg", 35.0, 45.0, false, 1, false, false, true, false,
            listOf("presion parcial de co2", "presion co2", "pco2", "p co2")),
        AnalyteDefinition("GAS_PO2", "pO2", LabProfile.GASES, "mmHg", 80.0, 100.0, false, 1, false, false, true, false,
            listOf("presion parcial de o2", "presion o2", "po2", "p o2")),
        AnalyteDefinition("GAS_HCO3", "HCO3", LabProfile.GASES, "mEq/L", 22.0, 26.0, false, 1, false, false, true, false,
            listOf("bicarbonato estandar", "bicarbonato actual", "bicarbonato real", "bicarbonato", "hco3 estandar", "hco3 actual", "hco3-", "hco3", "chco3")),
        AnalyteDefinition("GAS_EB", "EB", LabProfile.GASES, "mEq/L", -2.0, 2.0, false, 1, false, false, true, true,
            listOf("exceso de base estandar", "exceso de base actual", "exceso de base", "base excess", "be(ecf)", "be(b)", "eb", "be")),
        AnalyteDefinition("GAS_SATO2", "SatO2", LabProfile.GASES, "%", 95.0, 100.0, false, 1, false, false, false, false,
            listOf("saturacion de oxigeno", "saturacion de o2", "saturacion o2", "sato2", "sat o2", "so2")),

        // Función Renal (VFG / MDRD-4 / CKD-EPI)
        AnalyteDefinition("CREA", "Crea", LabProfile.RENAL, "mg/dL", 0.5, 1.3, false, 2, false, false, false, false,
            listOf("creatinina serica", "creatinina", "creatininemia", "crea")),
        AnalyteDefinition("VFG", "VFG", LabProfile.RENAL, "mL/min/1.73m2", 60.0, null, false, 0, false, false, false, false,
            listOf(
                "vel. de filtracion glomerular estimada",
                "vel de filtracion glomerular estimada",
                "velocidad de filtracion glomerular estimada",
                "velocidad de filtracion glomerular",
                "vel. filtracion glomerular",
                "filtracion glomerular estimada",
                "filtracion glomerular",
                "egfr", "vfg", "etfg", "tfg"
            )),
        AnalyteDefinition("BUN", "BUN", LabProfile.RENAL, "mg/dL", 7.0, 22.0, false, 1, false, false, false, false,
            listOf("nitrogeno ureico", "bun")),
        AnalyteDefinition("UREA", "Urea", LabProfile.RENAL, "mg/dL", 15.0, 45.0, false, 2, false, false, false, false,
            listOf("urea", "uremia")),

        // Orina Aislada / Química Urinaria / Electrolitos Urinarios (nunca sobrescriben plasma)
        AnalyteDefinition("RAC", "RAC", LabProfile.ORINA, "mg/g Crea", null, 30.0, false, 1, false, false, false, false,
            listOf("microalbuminuria / creatinina", "microalbuminuria/creatinina", "relacion microalbuminuria/creatinina", "relacion albumina/creatinina", "indice albumina/creatinina", "rac")),
        AnalyteDefinition("MICROALB", "Microalb", LabProfile.ORINA, "mg/dL", null, 2.0, false, 1, false, false, false, false,
            listOf("microalbuminuria", "albumina en orina", "albuminuria")),
        AnalyteDefinition("CREAU", "CreaU", LabProfile.ORINA, "mg/dL", null, null, false, 1, false, false, false, false,
            listOf("creatinina en orina", "creatinina urinaria", "creatininuria", "creau")),
        AnalyteDefinition("NAU", "NaU", LabProfile.ORINA, "mEq/L", null, null, false, 1, false, false, false, false,
            listOf("sodio en orina", "sodio urinario", "na en orina", "na urinario", "nau")),
        AnalyteDefinition("KU", "KU", LabProfile.ORINA, "mEq/L", null, null, false, 1, false, false, false, false,
            listOf("potasio en orina", "potasio urinario", "k en orina", "k urinario", "ku")),
        AnalyteDefinition("CLU", "ClU", LabProfile.ORINA, "mEq/L", null, null, false, 1, false, false, false, false,
            listOf("cloro en orina", "cloro urinario", "cloruro en orina", "cl en orina", "cl urinario", "clu")),

        // ELP plasmáticos
        AnalyteDefinition("NA", "Na", LabProfile.ELP, "mEq/L", 135.0, 145.0, false, 0, false, false, false, false,
            listOf("sodio serico", "sodio plasmatico", "sodio", "natremia", "na+", "na")),
        AnalyteDefinition("K", "K", LabProfile.ELP, "mEq/L", 3.5, 5.1, false, 2, false, false, false, false,
            listOf("potasio serico", "potasio plasmatico", "potasio", "kalemia", "k+", "k")),
        AnalyteDefinition("CL", "Cl", LabProfile.ELP, "mEq/L", 98.0, 107.0, false, 0, false, false, false, false,
            listOf("cloro serico", "cloro plasmatico", "cloro", "cloruro", "cloremia", "cl-", "cl")),

        // Perfil Bioquímico (LDH estrictamente antes que Lactato)
        AnalyteDefinition("LDH", "LDH", LabProfile.BIOQUIMICO, "U/L", 120.0, 246.0, false, 0, false, false, false, false,
            listOf("lactato deshidrogenasa", "deshidrogenasa lactica", "ldh")),
        AnalyteDefinition("LACTATO", "Lactato", LabProfile.BIOQUIMICO, "mmol/L", 0.5, 2.2, false, 2, false, false, false, false,
            listOf("acido lactico", "lactato serico", "lactato plasmatico", "lactato")),
        AnalyteDefinition("GLI", "Gli", LabProfile.BIOQUIMICO, "mg/dL", 70.0, 100.0, false, 0, false, false, false, false,
            listOf("glicemia", "glucosa", "glucemia")),
        AnalyteDefinition("AC_URICO", "Ác. Úrico", LabProfile.BIOQUIMICO, "mg/dL", 2.5, 7.2, false, 1, false, false, false, false,
            listOf("acido urico", "uricemia", "ac urico")),
        AnalyteDefinition("CA", "Ca", LabProfile.BIOQUIMICO, "mg/dL", 8.5, 10.5, false, 1, false, false, false, false,
            listOf("calcio total", "calcio serico", "calcio", "calcemia")),
        AnalyteDefinition("P", "P", LabProfile.BIOQUIMICO, "mg/dL", 2.5, 4.5, false, 1, false, false, true, false,
            listOf("fosforo serico", "fosforo", "fosfatemia", "fosfato")),
        AnalyteDefinition("MG", "Mg", LabProfile.BIOQUIMICO, "mg/dL", 1.7, 2.4, false, 1, false, false, false, false,
            listOf("magnesio serico", "magnesio", "magnesemia")),
        AnalyteDefinition("PROT", "PT", LabProfile.BIOQUIMICO, "g/dL", 6.0, 8.3, false, 1, false, false, false, false,
            listOf("proteinas totales", "proteina total")),
        AnalyteDefinition("ALB", "Alb", LabProfile.BIOQUIMICO, "g/dL", 3.5, 5.0, false, 1, false, false, false, false,
            listOf("albumina serica", "albumina", "albuminemia")),

        // Perfil Hepático completo
        AnalyteDefinition("BT", "BT", LabProfile.HEPATICO, "mg/dL", 0.2, 1.2, false, 2, false, false, false, false,
            listOf("bilirrubina total", "bt")),
        AnalyteDefinition("BD", "BD", LabProfile.HEPATICO, "mg/dL", 0.0, 0.3, false, 2, false, false, false, false,
            listOf("bilirrubina directa", "bilirrubina conjugada", "bd")),
        AnalyteDefinition("BI", "BI", LabProfile.HEPATICO, "mg/dL", 0.1, 0.9, false, 2, false, false, false, false,
            listOf("bilirrubina indirecta", "bi")),
        AnalyteDefinition("GOT", "GOT", LabProfile.HEPATICO, "U/L", 5.0, 40.0, false, 0, false, false, false, false,
            listOf("transaminasa oxaloacetica", "aspartato aminotransferasa", "got/ast", "ast/got", "sgot", "got", "ast", "asat")),
        AnalyteDefinition("GPT", "GPT", LabProfile.HEPATICO, "U/L", 5.0, 41.0, false, 0, false, false, false, false,
            listOf("transaminasa piruvica", "alanina aminotransferasa", "gpt/alt", "alt/gpt", "sgpt", "gpt", "alt", "alat")),
        AnalyteDefinition("IND_GOT_GPT", "Ind. GOT/GPT", LabProfile.HEPATICO, "", 0.8, 1.5, false, 1, false, false, false, false,
            listOf("ind. sgot/sgpt", "ind sgot/sgpt", "indice sgot/sgpt", "ind. got/gpt", "indice got/gpt", "sgot/sgpt", "got/gpt", "ast/alt")),
        AnalyteDefinition("GGT", "GGT", LabProfile.HEPATICO, "U/L", 5.0, 60.0, false, 0, false, false, false, false,
            listOf("gamma glutamil transferasa", "gamma glutamiltranspeptidasa", "gammaglutamil", "ggt")),
        AnalyteDefinition("FA", "FA", LabProfile.HEPATICO, "U/L", 35.0, 130.0, false, 0, false, false, false, false,
            listOf("fosfatasas alcalinas", "fosfatasa alcalina", "fosf. alcalinas", "fosf alcalinas", "alp", "fa")),

        // Perfil Lipídico
        AnalyteDefinition("COLT", "ColT", LabProfile.LIPIDICO, "mg/dL", null, 200.0, false, 0, false, false, false, false,
            listOf("colesterol total", "col total", "colt")),
        AnalyteDefinition("HDL", "HDL", LabProfile.LIPIDICO, "mg/dL", 40.0, null, false, 0, false, false, false, false,
            listOf("colesterol hdl", "hdl colesterol", "c-hdl", "hdl")),
        AnalyteDefinition("LDL", "LDL", LabProfile.LIPIDICO, "mg/dL", null, 130.0, false, 0, false, false, false, false,
            listOf("colesterol ldl calculado", "colesterol ldl", "ldl calculado", "ldl colesterol", "c-ldl", "ldl")),
        AnalyteDefinition("VLDL", "VLDL", LabProfile.LIPIDICO, "mg/dL", null, 30.0, false, 0, false, false, false, false,
            listOf("colesterol vldl calculado", "colesterol vldl", "vldl calculado", "vldl colesterol", "vldl")),
        AnalyteDefinition("NO_HDL", "No-HDL", LabProfile.LIPIDICO, "mg/dL", null, 160.0, false, 0, false, false, false, false,
            listOf("colesterol no-hdl", "colesterol no hdl", "col no-hdl", "no-hdl")),
        AnalyteDefinition("TG", "TG", LabProfile.LIPIDICO, "mg/dL", null, 150.0, false, 0, false, false, false, false,
            listOf("trigliceridos", "tg")),

        // Coagulación
        AnalyteDefinition("TP", "TP", LabProfile.COAGULACION, "%", 70.0, 120.0, false, 0, false, false, false, false,
            listOf("tiempo de protrombina", "protrombina", "tp")),
        AnalyteDefinition("INR", "INR", LabProfile.COAGULACION, "", 0.8, 1.2, false, 2, false, false, false, false,
            listOf("razon normalizada internacional", "inr")),
        AnalyteDefinition("TTPA", "TTPA", LabProfile.COAGULACION, "seg", 22.0, 38.0, false, 1, false, false, false, false,
            listOf("tiempo de tromboplastina parcial activado", "tromboplastina parcial", "ttpa", "ttpk", "aptt")),
        AnalyteDefinition("FIB", "Fib", LabProfile.COAGULACION, "mg/dL", 200.0, 400.0, false, 0, false, false, false, false,
            listOf("fibrinogeno")),
        AnalyteDefinition("DD", "Dímero D", LabProfile.COAGULACION, "ng/mL", null, 500.0, false, 0, false, false, false, false,
            listOf("dimero d", "d-dimero", "dimero-d")),

        // Cinética de Fierro
        AnalyteDefinition("FE", "Fe", LabProfile.FIERRO, "ug/dL", 50.0, 170.0, false, 0, false, false, false, false,
            listOf("fierro serico", "hierro serico", "ferremia", "sideremia", "fierro", "hierro", "fe serico")),
        AnalyteDefinition("SAT", "%Sat", LabProfile.FIERRO, "%", 20.0, 50.0, false, 1, false, false, false, false,
            listOf("porcentaje saturacion transferrina", "saturacion de transferrina", "indice de saturacion", "% saturacion", "%sat", "sat transferrina")),
        AnalyteDefinition("TIBC", "TIBC", LabProfile.FIERRO, "ug/dL", 250.0, 450.0, false, 0, false, false, false, false,
            listOf("capacidad total de fijacion de hierro", "capacidad total de fijacion", "tibc")),
        AnalyteDefinition("UIBC", "UIBC", LabProfile.FIERRO, "ug/dL", 110.0, 370.0, false, 0, false, false, false, false,
            listOf("capacidad latente de fijacion", "capacidad no saturada", "uibc")),
        AnalyteDefinition("FERRITINA", "Ferritina", LabProfile.FIERRO, "ng/mL", 15.0, 300.0, false, 1, false, false, false, false,
            listOf("ferritina serica", "ferritina")),

        // Metabolismo Óseo / Endocrino
        AnalyteDefinition("VIT_D", "25-OH Vit D", LabProfile.ENDOCRINO_OSEO, "ng/mL", 30.0, 100.0, false, 1, false, false, false, false,
            listOf("25-oh vitamina d", "25 oh vitamina d", "25-hidroxivitamina d", "vitamina d total", "vitamina d", "25-oh vit d")),
        AnalyteDefinition("PTH", "PTH", LabProfile.ENDOCRINO_OSEO, "pg/mL", 15.0, 65.0, false, 1, false, false, false, false,
            listOf("pth intacta", "paratohormona intacta", "paratohormona", "hormona paratiroidea", "pth")),
        AnalyteDefinition("TSH", "TSH", LabProfile.ENDOCRINO_OSEO, "uUI/mL", 0.4, 4.5, false, 3, false, false, false, false,
            listOf("hormona estimulante de la tiroides", "hormona estimulante de tiroides", "tirotrofina", "tsh")),
        AnalyteDefinition("T4L", "T4L", LabProfile.ENDOCRINO_OSEO, "ng/dL", 0.8, 1.8, false, 2, false, false, true, false,
            listOf("tiroxina libre", "t4 libre", "t4l", "ft4")),
        AnalyteDefinition("T4", "T4", LabProfile.ENDOCRINO_OSEO, "ug/dL", 4.5, 12.0, false, 1, false, false, false, false,
            listOf("tiroxina total", "t4 total", "t4")),
        AnalyteDefinition("T3", "T3", LabProfile.ENDOCRINO_OSEO, "ng/dL", 80.0, 200.0, false, 0, false, false, false, false,
            listOf("triyodotironina", "t3 total", "t3")),
        AnalyteDefinition("HBA1C", "HbA1c", LabProfile.ENDOCRINO_OSEO, "%", 4.0, 5.7, false, 1, false, false, false, false,
            listOf("hemoglobina glicosilada", "hba1c", "a1c")),
        AnalyteDefinition("VIT_B12", "Vit B12", LabProfile.ENDOCRINO_OSEO, "pg/mL", 197.0, 771.0, false, 0, false, false, false, false,
            listOf("vitamina b12", "vit. b12", "vit b12", "cianocobalamina", "b12")),

        // Inflamatorios
        AnalyteDefinition("PCR", "PCR", LabProfile.INFLAMATORIOS, "mg/L", null, 5.0, false, 1, false, false, false, false,
            listOf("proteina c reactiva", "pcr ultrasensible", "pcr")),
        AnalyteDefinition("VHS", "VHS", LabProfile.INFLAMATORIOS, "mm/h", 0.0, 20.0, false, 0, false, false, false, false,
            listOf("velocidad de sedimentacion", "velocidad de eritrosedimentacion", "vhs", "vsg")),
        AnalyteDefinition("PCT", "PCT", LabProfile.INFLAMATORIOS, "ng/mL", null, 0.5, false, 2, false, false, false, false,
            listOf("procalcitonina", "pct")),

        // Reumatología y Serologías (con soporte multi-línea y cualitativo)
        AnalyteDefinition("ANA", "ANA", LabProfile.REUMATO_SEROLOGIA, "", null, null, false, 0, true, false, false, false,
            listOf("anticuerpos antinucleares", "antinucleares", "ana")),
        AnalyteDefinition("ANTI_DNA", "Anti-DNA", LabProfile.REUMATO_SEROLOGIA, "UI/mL", null, 20.0, false, 1, true, false, false, false,
            listOf("anticuerpos anti-dna", "anti dna doble hebra", "anti-dsdna", "anti-dna", "anti dna")),
        AnalyteDefinition("ENA", "ENA", LabProfile.REUMATO_SEROLOGIA, "", null, null, false, 0, true, false, false, false,
            listOf("perfil ena", "anticuerpos ena", "anti-ena", "ena")),
        AnalyteDefinition("FR", "FR", LabProfile.REUMATO_SEROLOGIA, "UI/mL", null, 14.0, false, 1, true, false, false, false,
            listOf("factor reumatoideo", "factor reumatoide", "fr")),
        AnalyteDefinition("ANTI_CCP", "Anti-CCP", LabProfile.REUMATO_SEROLOGIA, "U/mL", null, 20.0, false, 1, true, false, false, false,
            listOf("anti-ccp", "anti ccp", "peptido citrulinado ciclico", "anticuerpos anti-peptido citrulinado")),
        AnalyteDefinition("ANCA", "ANCA", LabProfile.REUMATO_SEROLOGIA, "", null, null, false, 0, true, false, false, false,
            listOf("anticuerpos anca", "c-anca", "p-anca", "anca")),
        AnalyteDefinition("C3", "C3", LabProfile.REUMATO_SEROLOGIA, "mg/dL", 90.0, 180.0, false, 0, false, false, false, false,
            listOf("complemento c3", "c3")),
        AnalyteDefinition("C4", "C4", LabProfile.REUMATO_SEROLOGIA, "mg/dL", 10.0, 40.0, false, 0, false, false, false, false,
            listOf("complemento c4", "c4")),
        AnalyteDefinition("HBSAG", "HBsAg", LabProfile.REUMATO_SEROLOGIA, "", null, null, false, 0, true, true, false, false,
            listOf("antigeno de superficie hepatitis b", "hepatitis b antigeno de superficie", "hbsag", "aghbs")),
        AnalyteDefinition("ANTI_HCV", "Anti-HCV", LabProfile.REUMATO_SEROLOGIA, "", null, null, false, 0, true, true, false, false,
            listOf("anticuerpos hepatitis c", "virus hepatitis c", "anti-hcv", "anti hcv", "hcv")),
        AnalyteDefinition("VIH", "VIH", LabProfile.REUMATO_SEROLOGIA, "", null, null, false, 0, true, true, false, false,
            listOf("vih 1-2", "vih 1 y 2", "elisa vih", "test vih", "anticuerpos vih", "vih")),
        AnalyteDefinition("VDRL", "VDRL", LabProfile.REUMATO_SEROLOGIA, "", null, null, false, 0, true, true, false, false,
            listOf("vdrl", "rpr"))
    )

    private val aliasToDefinition: List<Pair<String, AnalyteDefinition>> = definitions
        .flatMap { def -> def.aliases.map { alias -> alias to def } }
        .sortedWith(
            Comparator { a, b ->
                val lenCmp = b.first.length.compareTo(a.first.length)
                if (lenCmp != 0) lenCmp else definitions.indexOf(a.second).compareTo(definitions.indexOf(b.second))
            }
        )

    private val gasAnalyteKeys = setOf("GAS_PH", "GAS_PCO2", "GAS_PO2", "GAS_HCO3", "GAS_EB", "GAS_SATO2", "GAS_LACTATO")

    private val organismCatalog: List<Triple<String, String, String>> = listOf(
        Triple("escherichia coli", "E. coli", "Escherichia coli"),
        Triple("e. coli", "E. coli", "Escherichia coli"),
        Triple("klebsiella pneumoniae", "K. pneumoniae", "Klebsiella pneumoniae"),
        Triple("k. pneumoniae", "K. pneumoniae", "Klebsiella pneumoniae"),
        Triple("klebsiella oxytoca", "K. oxytoca", "Klebsiella oxytoca"),
        Triple("staphylococcus aureus", "S. aureus", "Staphylococcus aureus"),
        Triple("s. aureus", "S. aureus", "Staphylococcus aureus"),
        Triple("staphylococcus epidermidis", "S. epidermidis", "Staphylococcus epidermidis"),
        Triple("staphylococcus coagulasa negativo", "S. coagulasa (-)", "Staphylococcus coagulasa negativo"),
        Triple("streptococcus pneumoniae", "S. pneumoniae", "Streptococcus pneumoniae"),
        Triple("streptococcus pyogenes", "S. pyogenes", "Streptococcus pyogenes"),
        Triple("streptococcus agalactiae", "S. agalactiae", "Streptococcus agalactiae"),
        Triple("enterococcus faecalis", "E. faecalis", "Enterococcus faecalis"),
        Triple("enterococcus faecium", "E. faecium", "Enterococcus faecium"),
        Triple("pseudomonas aeruginosa", "P. aeruginosa", "Pseudomonas aeruginosa"),
        Triple("p. aeruginosa", "P. aeruginosa", "Pseudomonas aeruginosa"),
        Triple("acinetobacter baumannii", "A. baumannii", "Acinetobacter baumannii"),
        Triple("enterobacter cloacae", "E. cloacae", "Enterobacter cloacae"),
        Triple("proteus mirabilis", "P. mirabilis", "Proteus mirabilis"),
        Triple("serratia marcescens", "S. marcescens", "Serratia marcescens"),
        Triple("candida albicans", "C. albicans", "Candida albicans"),
        Triple("candida glabrata", "C. glabrata", "Candida glabrata"),
        Triple("candida tropicalis", "C. tropicalis", "Candida tropicalis"),
        Triple("candida parapsilosis", "C. parapsilosis", "Candida parapsilosis"),
        Triple("candida", "Candida spp.", "Candida spp."),
        Triple("clostridioides difficile", "C. difficile", "Clostridioides difficile"),
        Triple("clostridium difficile", "C. difficile", "Clostridioides difficile"),
        Triple("salmonella", "Salmonella spp.", "Salmonella spp."),
        Triple("shigella", "Shigella spp.", "Shigella spp."),
        Triple("campylobacter", "Campylobacter spp.", "Campylobacter spp.")
    )

    private val resistanceMatchers: List<Pair<Regex, String>> = listOf(
        Regex("""\b(blee|beta[-\s]*lactamasa\s+de\s+espectro\s+extendido)\b""", RegexOption.IGNORE_CASE) to "BLEE",
        Regex("""\b(kpc)\b""", RegexOption.IGNORE_CASE) to "KPC",
        Regex("""\b(ndm|vim|oxa[-\s]*48|carbapenemasa)\b""", RegexOption.IGNORE_CASE) to "Carbapenemasa",
        Regex("""\b(mrsa|samr|meticilino\s*resistente)\b""", RegexOption.IGNORE_CASE) to "MRSA",
        Regex("""\b(mssa|sams|meticilino\s*sensible)\b""", RegexOption.IGNORE_CASE) to "MSSA",
        Regex("""\b(vre|erv|vancomicina\s*resistente)\b""", RegexOption.IGNORE_CASE) to "VRE",
        Regex("""\b(multisensible|pansensible)\b""", RegexOption.IGNORE_CASE) to "Multisensible",
        Regex("""\b(mdr|multirresistente)\b""", RegexOption.IGNORE_CASE) to "MDR",
        Regex("""\b(xdr)\b""", RegexOption.IGNORE_CASE) to "XDR"
    )

    // Lista negra estricta de metadatos demográficos y administrativos
    private val demographicBlacklistRegex = Regex(
        """\b(f\.?\s*nac|fnac|fecha\s*nac\w*|fecha\s*de\s*nacimiento|nacimiento|edad|sexo|genero|rut|r\.u\.t|run|pasaporte|cedula|orden|solicitud|peticion|protocolo|folio|pagina|telefono|fono|cama|sala|servicio|medico|solicitante|dr\.|dra\.|procedencia|fecha\s*(?:de\s*)?impresion|impreso|paciente|nombre\s*[:\-]|prevision|isapre|fonasa|validado\s*por|director\s*tecnico|bioquimico|tecnologo)\b""",
        RegexOption.IGNORE_CASE
    )

    private val pureSampleMetadataRegex = Regex(
        """^(?:tipo\s+de\s+)?muestra\s*[:\-]|^\s*n[°º]?\s*muestra\b""",
        RegexOption.IGNORE_CASE
    )

    private val referenceHeaderRegex = Regex(
        """^(valor(es)?\s+de\s+referencia|v\.?\s*r\.?|rango\s+referencial|intervalo\s+biologico|examen\s+resultado|analisis\s+resultado|prueba\s+resultado)\b""",
        RegexOption.IGNORE_CASE
    )

    private val dateTimeRegex = Regex(
        """(\d{1,2}[/-]\d{1,2}[/-]\d{2,4}|\d{4}[/-]\d{1,2}[/-]\d{1,2})(?:\s*(?:a\s+las\s+|[-,]\s*|\s+)(\d{1,2}:\d{2})(?::\d{2})?)?"""
    )

    private val primaryDateHintRegex = Regex(
        """\b(toma\s*(?:de)?\s*muestra|fecha\s*/?\s*hora\s*(?:de)?\s*toma|fecha\s*(?:de)?\s*toma|f\.?\s*toma|fecha\s*(?:de)?\s*extraccion)\b""",
        RegexOption.IGNORE_CASE
    )

    private val secondaryDateHintRegex = Regex(
        """\b(recepcion|fecha\s*(?:de)?\s*recepcion|fecha\s*ingreso|fecha\s*examen|fecha\s*resultado|fecha\s*(?:de)?\s*informe)\b""",
        RegexOption.IGNORE_CASE
    )

    private val forbiddenDateHintRegex = Regex(
        """\b(f\.?\s*nac|fnac|fecha\s*nac\w*|fecha\s*de\s*nacimiento|nacimiento|impresion|impreso)\b""",
        RegexOption.IGNORE_CASE
    )

    fun extractBatchMetadata(rawText: String): Pair<String, String> {
        val report = parseReport(rawText)
        return (report.examDate ?: "") to (report.examTime ?: "")
    }

    fun format(rawText: String, options: FormatOptions = FormatOptions()): String {
        if (rawText.isBlank()) return ""
        return formatBatches(listOf(LabBatchInput("Texto", rawText)), options)
    }

    fun formatDocuments(
        documents: List<Pair<String, String>>,
        options: FormatOptions = FormatOptions()
    ): String {
        return formatBatches(
            batches = documents.map { LabBatchInput(it.first, it.second) },
            options = options
        )
    }

    fun formatBatches(
        batches: List<LabBatchInput>,
        options: FormatOptions = FormatOptions()
    ): String {
        val nonEmpty = batches.filter { it.rawText.isNotBlank() }
        if (nonEmpty.isEmpty()) return ""

        val parsedReports = nonEmpty.map { batch ->
            val parsed = parseReport(batch.rawText)
            val finalDate = batch.overrideDate?.takeIf { it.isNotBlank() } ?: parsed.examDate
            val finalTime = batch.overrideTime?.takeIf { it.isNotBlank() } ?: parsed.examTime
            parsed.copy(examDate = finalDate, examTime = finalTime)
        }

        val mergedReports = mergeReportsByDateTime(parsedReports)
        val formattedBlocks = mergedReports.mapNotNull { report ->
            formatReport(report, options).takeIf { it.isNotBlank() }
        }
        return formattedBlocks.joinToString("\n\n")
    }

    internal fun parseReport(rawText: String): ParsedExamReport {
        val lines = rawText.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        var primaryDate: Pair<String, String?>? = null
        var secondaryDate: Pair<String, String?>? = null
        var currentSection = ParseSection.GENERAL
        var gasSampleType: String? = null

        val analytes = LinkedHashMap<String, ParsedAnalyte>()
        val urineFindings = mutableListOf<UrineFinding>()
        val frotisFindings = mutableListOf<FrotisFinding>()
        val cultures = mutableListOf<CultureFinding>()
        var hasUrineExam = false
        var hasFrotisExam = false

        var pendingAnalyteDef: AnalyteDefinition? = null
        var pendingAnalyteRawName: String? = null
        var lastSerologyKey: String? = null
        var lastParsedAnalyteKey: String? = null
        var skipRestOfPageReferenceBlock = false
        var activeCulture: CultureAccumulator? = null

        fun flushActiveCulture() {
            activeCulture?.let { acc ->
                finalizeCulture(acc)?.let { cultures.add(it) }
            }
            activeCulture = null
        }

        var lineIdx = 0
        while (lineIdx < lines.size) {
            var trimmed = lines[lineIdx].trim()
            lineIdx++
            if (trimmed.isEmpty()) {
                pendingAnalyteDef = null
                pendingAnalyteRawName = null
                continue
            }

            var norm = normalizeText(trimmed)

            // 0. Saltos de página "--- PAGINA N ---"
            if (Regex("""^-{2,}\s*pagina\s+\d+\s*-{2,}$""").matches(norm)) {
                skipRestOfPageReferenceBlock = false
                pendingAnalyteDef = null
                pendingAnalyteRawName = null
                lastSerologyKey = null
                lastParsedAnalyteKey = null
                continue
            }

            // Bloque inferior de referencia de Perfil Lipídico Adulto (UC CHRISTUS): ignorar resto de esa página
            if (norm.contains("valores de referencia del perfil lipidico") ||
                norm.contains("valores de referencia perfil lipidico")
            ) {
                skipRestOfPageReferenceBlock = true
                pendingAnalyteDef = null
                pendingAnalyteRawName = null
                lastParsedAnalyteKey = null
                continue
            }
            if (skipRestOfPageReferenceBlock) {
                val newSec = detectSectionChange(norm)
                if (newSec == null && !pureSampleMetadataRegex.containsMatchIn(norm)) {
                    continue
                }
                skipRestOfPageReferenceBlock = false
            }

            // Ignorar líneas basura (., .., ..., -, --, mmm, aaa)
            if (Regex("""^(\.+|-+|mmm|aaa|\*+)$""").matches(norm)) {
                continue
            }

            // Detectar flechas aisladas ↓ / ↑ en la línea inmediatamente siguiente (ej. HDL 36 seguido de ↓)
            if (lastParsedAnalyteKey != null && (trimmed == "↓" || trimmed == "↑" || norm == "↓" || norm == "↑")) {
                val prev = analytes[lastParsedAnalyteKey]
                if (prev != null) {
                    val newStatus = if (trimmed == "↓" || norm == "↓") ValueStatus.LOW else ValueStatus.HIGH
                    analytes[lastParsedAnalyteKey] = prev.copy(status = newStatus)
                }
                continue
            }

            // Ignorar filas secundarias en unidades SI (ej. ". mmol/L 5.27 ..." o "ukat/L 0.32 ...")
            if (trimmed.startsWith(".") || (pendingAnalyteDef == null && isSecondarySiUnitLine(norm))) {
                continue
            }

            // Combinar etiquetas partidas en 2 líneas de tabla PDF (ej. "Tiempo de % 86 [ 70 - 120 ]" + "Protrombina",
            // o "Microalbuminuria /" + "Creatinina mg/g Crea 6.1")
            var lookIdx = lineIdx
            while (lookIdx < lines.size && (lines[lookIdx].isBlank() || Regex("""^(\.+|-+)$""").matches(lines[lookIdx].trim()))) {
                lookIdx++
            }
            if (lookIdx < lines.size) {
                val nextTrimmed = lines[lookIdx].trim()
                val nextNorm = normalizeText(nextTrimmed)
                if (norm.startsWith("tiempo de ") && !norm.contains("protrombina") &&
                    (norm.contains("%") || norm.any { it.isDigit() }) &&
                    nextNorm.startsWith("protrombina")
                ) {
                    val restAfterTiempoDe = trimmed.substring(trimmed.indexOf("de", ignoreCase = true) + 2).trim()
                    trimmed = "Tiempo de Protrombina $restAfterTiempoDe"
                    norm = normalizeText(trimmed)
                    lineIdx = lookIdx + 1
                } else if (trimmed.endsWith("/") && nextNorm.startsWith("creatinina")) {
                    trimmed = "$trimmed $nextTrimmed"
                    norm = normalizeText(trimmed)
                    lineIdx = lookIdx + 1
                }
            }

            // 1. Extraer Fecha/Hora de Toma de Muestra o Recepción antes de descartar metadatos
            if (!forbiddenDateHintRegex.containsMatchIn(norm)) {
                if (primaryDate == null && primaryDateHintRegex.containsMatchIn(norm)) {
                    primaryDate = extractDateAndTime(trimmed, primaryDateHintRegex)
                } else if (secondaryDate == null && secondaryDateHintRegex.containsMatchIn(norm)) {
                    secondaryDate = extractDateAndTime(trimmed, secondaryDateHintRegex)
                }
            }

            // Detectar tipo de muestra en línea "Muestra : ..." (Orina Aislada vs Suero/Plasma/Sangre)
            if (pureSampleMetadataRegex.containsMatchIn(norm)) {
                when {
                    norm.contains("orina") -> {
                        flushActiveCulture()
                        currentSection = ParseSection.ORINA
                    }
                    currentSection == ParseSection.GASES && norm.contains("arterial") -> gasSampleType = "GSA"
                    currentSection == ParseSection.GASES && norm.contains("venos") -> gasSampleType = "GSV"
                    norm.contains("suero") || norm.contains("plasma") || norm.contains("sangre") -> {
                        if (currentSection == ParseSection.ORINA) {
                            currentSection = ParseSection.GENERAL
                        }
                    }
                }
                pendingAnalyteDef = null
                pendingAnalyteRawName = null
                lastSerologyKey = null
                lastParsedAnalyteKey = null
                continue
            }

            // 2. Detectar inicio de bloque de Hemocultivo / Cultivo microbiológico
            val cultureHeader = detectCultureHeader(trimmed, norm)
            if (cultureHeader != null) {
                flushActiveCulture()
                currentSection = ParseSection.MICROBIOLOGIA
                pendingAnalyteDef = null
                pendingAnalyteRawName = null
                lastSerologyKey = null
                lastParsedAnalyteKey = null
                activeCulture = cultureHeader
                continue
            }

            // 3. Descartar encabezados administrativos / lista negra estricta
            if (demographicBlacklistRegex.containsMatchIn(norm) ||
                referenceHeaderRegex.containsMatchIn(norm)
            ) {
                // Capturar fecha de informe si estamos dentro de un cultivo
                if (activeCulture != null && secondaryDateHintRegex.containsMatchIn(norm) && !forbiddenDateHintRegex.containsMatchIn(norm)) {
                    extractDateAndTime(trimmed, secondaryDateHintRegex)?.first?.let { d ->
                        if (activeCulture?.reportDate == null) activeCulture?.reportDate = d
                    }
                }
                pendingAnalyteDef = null
                pendingAnalyteRawName = null
                lastSerologyKey = null
                lastParsedAnalyteKey = null
                continue
            }

            // 4. Detectar cambios de sección clínica (cierra bloque de cultivo activo si cambia a otra sección)
            val sectionChange = detectSectionChange(norm)
            if (sectionChange != null) {
                if (sectionChange.first != ParseSection.MICROBIOLOGIA) {
                    flushActiveCulture()
                }
                currentSection = sectionChange.first
                sectionChange.second?.let { gasSampleType = it }
                if (currentSection == ParseSection.ORINA &&
                    (norm.contains("orina completa") || norm.contains("examen de orina") || norm.contains("sedimento"))
                ) {
                    hasUrineExam = true
                }
                if (currentSection == ParseSection.FROTIS) hasFrotisExam = true
                pendingAnalyteDef = null
                pendingAnalyteRawName = null
                lastSerologyKey = null
                lastParsedAnalyteKey = null
                if (isPureSectionHeader(norm)) continue
            }

            // 5. Si estamos dentro de un bloque de cultivo activo, decidir si la línea pertenece al cultivo o a otro analito
            if (activeCulture != null) {
                val looksLikeNonMicroAnalyte = looksLikeStandardNonMicroAnalyte(trimmed, norm)
                if (!looksLikeNonMicroAnalyte) {
                    if (activeCulture?.reportDate == null && secondaryDateHintRegex.containsMatchIn(norm)) {
                        extractDateAndTime(trimmed, secondaryDateHintRegex)?.first?.let { d ->
                            activeCulture?.reportDate = d
                        }
                    }
                    activeCulture?.lines?.add(trimmed)
                    continue
                } else {
                    flushActiveCulture()
                    currentSection = ParseSection.GENERAL
                }
            }

            // 6. Manejo de líneas de Frotis Sanguíneo
            if (currentSection == ParseSection.FROTIS) {
                val frotisItem = parseFrotisLine(trimmed, norm)
                if (frotisItem != null) {
                    hasFrotisExam = true
                    frotisFindings.add(frotisItem)
                    lastParsedAnalyteKey = null
                    continue
                }
            }

            // 7. Manejo de líneas de Orina Completa y Electrolitos Urinarios
            if (currentSection == ParseSection.ORINA) {
                val urinaryElec = parseUrinaryElectrolyteInOrinaSection(trimmed, norm, gasSampleType)
                if (urinaryElec != null) {
                    analytes[urinaryElec.definition.key] = urinaryElec
                    lastParsedAnalyteKey = urinaryElec.definition.key
                    continue
                }
                val urineItem = parseUrineLine(trimmed, norm)
                if (urineItem != null) {
                    hasUrineExam = true
                    urineFindings.add(urineItem)
                    lastParsedAnalyteKey = null
                    continue
                }
            }

            // 8. Continuación multi-línea de Reumatología / Serología
            if (lastSerologyKey != null && isSerologyContinuationLine(norm)) {
                val prev = analytes[lastSerologyKey]
                if (prev != null) {
                    analytes[lastSerologyKey] = appendSerologyDetail(prev, trimmed, norm)
                    continue
                }
            }

            // 9. Resolver línea pendiente (nombre en línea anterior, resultado en esta línea)
            if (pendingAnalyteDef != null) {
                val combined = "${pendingAnalyteRawName ?: pendingAnalyteDef.shortName} $trimmed"
                val parsedPending = parseAnalyteLine(combined, currentSection, gasSampleType)
                if (parsedPending != null) {
                    analytes[parsedPending.definition.key] = parsedPending
                    lastParsedAnalyteKey = parsedPending.definition.key
                    lastSerologyKey = if (parsedPending.definition.profile == LabProfile.REUMATO_SEROLOGIA) {
                        parsedPending.definition.key
                    } else null
                    pendingAnalyteDef = null
                    pendingAnalyteRawName = null
                    continue
                }
            }

            // 10. Parseo normal de línea de analito
            val parsed = parseAnalyteLine(trimmed, currentSection, gasSampleType)
            if (parsed != null) {
                analytes[parsed.definition.key] = parsed
                lastParsedAnalyteKey = parsed.definition.key
                lastSerologyKey = if (parsed.definition.profile == LabProfile.REUMATO_SEROLOGIA) {
                    parsed.definition.key
                } else null
                pendingAnalyteDef = null
                pendingAnalyteRawName = null
            } else {
                val matchedOnlyName = matchAnalyteHeaderOnly(norm)
                if (matchedOnlyName != null) {
                    pendingAnalyteDef = matchedOnlyName
                    pendingAnalyteRawName = trimmed
                } else {
                    pendingAnalyteDef = null
                    pendingAnalyteRawName = null
                    lastSerologyKey = null
                }
            }
        }

        flushActiveCulture()

        // Si había gasometría sin especificar arterial/venoso, asumir GSV por defecto
        val hasAnyGas = analytes.keys.any { it in gasAnalyteKeys }
        val resolvedGasType = if (hasAnyGas) (gasSampleType ?: "GSV") else null

        // Si hay gasometría y se capturó Lactato en Bioquímico, promoverlo al bloque de Gases
        if (hasAnyGas && analytes.containsKey("LACTATO") && !analytes.containsKey("GAS_LACTATO")) {
            val lac = analytes.remove("LACTATO")!!
            analytes["GAS_LACTATO"] = lac.copy(
                definition = lac.definition.copy(key = "GAS_LACTATO", profile = LabProfile.GASES)
            )
        }

        val resolvedCultures = consolidateIdenticalHemocultures(cultures)
        val resolvedDate = primaryDate ?: secondaryDate
        return ParsedExamReport(
            examDate = resolvedDate?.first,
            examTime = resolvedDate?.second,
            gasSampleType = resolvedGasType,
            analytes = analytes,
            urineFindings = urineFindings,
            frotisFindings = frotisFindings,
            cultures = resolvedCultures,
            hasUrineExam = hasUrineExam,
            hasFrotisExam = hasFrotisExam
        )
    }

    private fun mergeReportsByDateTime(reports: List<ParsedExamReport>): List<ParsedExamReport> {
        val grouped = LinkedHashMap<String, ParsedExamReport>()
        for (report in reports) {
            val key = report.examDateTime ?: "__sin_fecha__"
            val existing = grouped[key]
            if (existing == null) {
                grouped[key] = ParsedExamReport(
                    examDate = report.examDate,
                    examTime = report.examTime,
                    gasSampleType = report.gasSampleType,
                    analytes = LinkedHashMap(report.analytes),
                    urineFindings = report.urineFindings.toMutableList(),
                    frotisFindings = report.frotisFindings.toMutableList(),
                    cultures = report.cultures.toMutableList(),
                    hasUrineExam = report.hasUrineExam,
                    hasFrotisExam = report.hasFrotisExam
                )
            } else {
                existing.analytes.putAll(report.analytes)
                existing.urineFindings.addAll(report.urineFindings)
                existing.frotisFindings.addAll(report.frotisFindings)
                existing.cultures.addAll(report.cultures)
                grouped[key] = existing.copy(
                    gasSampleType = existing.gasSampleType ?: report.gasSampleType,
                    hasUrineExam = existing.hasUrineExam || report.hasUrineExam,
                    hasFrotisExam = existing.hasFrotisExam || report.hasFrotisExam
                )
            }
        }
        return grouped.values.toList()
    }

    private fun formatReport(report: ParsedExamReport, options: FormatOptions): String {
        return when (options.format) {
            OutputFormat.COMPACT -> formatCompact(report, options)
            OutputFormat.STRUCTURED -> formatStructured(report, options)
        }
    }

    private fun formatCompact(report: ParsedExamReport, options: FormatOptions): String {
        val parts = mutableListOf<String>()
        val a = report.analytes

        val orderedKeys = listOf(
            "HB", "HTO", "GR", "VCM", "HCM", "CHCM", "RDW",
            "LEU", "RAN", "NEUT", "BAC", "RAL", "LINF", "MONO", "EOS", "BAS", "PLAQ",
            "CREA", "VFG", "BUN", "UREA",
            "NA", "K", "CL",
            "GLI", "AC_URICO", "CA", "P", "MG", "PROT", "ALB", "LDH", "LACTATO",
            "BT", "BD", "BI", "GOT", "GPT", "IND_GOT_GPT", "GGT", "FA",
            "COLT", "HDL", "LDL", "VLDL", "NO_HDL", "TG",
            "TP", "INR", "TTPA", "FIB", "DD",
            "FE", "SAT", "TIBC", "UIBC", "FERRITINA",
            "VIT_D", "PTH", "TSH", "T4L", "T4", "T3", "HBA1C", "VIT_B12",
            "PCR", "VHS", "PCT",
            "ANA", "ANTI_DNA", "ENA", "FR", "ANTI_CCP", "ANCA", "C3", "C4"
        )

        var elpHandled = false
        val elpGroup = buildCompactElp(a["NA"], a["K"], a["CL"], options.onlyAltered)

        for (key in orderedKeys) {
            if (key == "NA" || key == "K" || key == "CL") {
                if (!elpHandled) {
                    if (elpGroup != null) {
                        parts.add(elpGroup)
                        elpHandled = true
                    } else if (a["NA"] == null || a["K"] == null || a["CL"] == null) {
                        val item = a[key]
                        if (item != null && (!options.onlyAltered || item.isAbnormal)) {
                            parts.add(formatCompactAnalyte(item, options.includeUnits))
                        }
                    }
                }
                continue
            }
            val item = a[key] ?: continue
            if (options.onlyAltered && !item.isAbnormal) continue
            parts.add(formatCompactAnalyte(item, options.includeUnits))
        }

        // Bloque compacto de Gases en Sangre: GSV/GSA (pH 7.36, pCO2 48.3, ...)
        formatGasesCompact(report, options)?.let { parts.add(it) }

        // Química y electrolitos urinarios si existen
        listOf("MICROALB", "CREAU", "RAC", "NAU", "KU", "CLU").forEach { uKey ->
            val item = a[uKey]
            if (item != null && (!options.onlyAltered || item.isAbnormal)) {
                parts.add(formatCompactAnalyte(item, options.includeUnits))
            }
        }

        // Frotis condensado
        formatFrotisCompact(report, options.onlyAltered)?.let { parts.add(it) }

        // Serologías condensadas
        formatSerologiesCompact(a, options.onlyAltered)?.let { parts.add(it) }

        // Orina Completa condensada
        formatUrineCompact(report, options.onlyAltered)?.let { parts.add(it) }

        // Hemocultivos y Cultivos Microbiológicos condensados
        formatMicrobiologyCompact(report.cultures, options.onlyAltered).forEach { parts.add(it) }

        if (parts.isEmpty()) {
            val hasAnyContent = report.analytes.isNotEmpty() || report.hasUrineExam ||
                report.hasFrotisExam || report.cultures.isNotEmpty()
            return if (options.onlyAltered && hasAnyContent) {
                val prefix = report.examDateTime?.let { "[$it] " } ?: ""
                "${prefix}Sin hallazgos alterados"
            } else {
                ""
            }
        }

        val body = parts.joinToString(options.compactSeparator.delimiter)
        return if (report.examDateTime != null) {
            "[${report.examDateTime}] $body"
        } else {
            body
        }
    }

    private fun formatStructured(report: ParsedExamReport, options: FormatOptions): String {
        val sections = mutableListOf<String>()

        if (report.examDateTime != null) {
            sections.add("Fecha toma de muestra: ${report.examDateTime}")
        }

        for (profile in LabProfile.entries) {
            when (profile) {
                LabProfile.FROTIS -> {
                    val frotisText = formatFrotisStructured(report, options.onlyAltered)
                    if (frotisText != null) sections.add("${profile.title}:\n$frotisText")
                }
                LabProfile.GASES -> {
                    val gasItems = listOf("GAS_PH", "GAS_PCO2", "GAS_PO2", "GAS_HCO3", "GAS_EB", "GAS_SATO2", "GAS_LACTATO")
                        .mapNotNull { report.analytes[it] }
                        .filter { !options.onlyAltered || it.isAbnormal }
                    if (gasItems.isNotEmpty()) {
                        val tag = report.gasSampleType ?: "GSV"
                        val lines = gasItems.joinToString("\n") { item ->
                            val base = formatStructuredAnalyte(item, options.includeUnits)
                            val ref = item.referenceText?.let { " (Ref: $it)" } ?: ""
                            "  - $base$ref"
                        }
                        sections.add("${profile.title} ($tag):\n$lines")
                    }
                }
                LabProfile.MICROBIOLOGIA -> {
                    val cultureItems = report.cultures.filter { !options.onlyAltered || it.isPositive }
                    if (cultureItems.isNotEmpty()) {
                        val lines = cultureItems.joinToString("\n") { c ->
                            val countSuffix = c.sampleCount?.let { " x$it" } ?: ""
                            val dateSuffix = c.reportDate?.let { " ($it)" } ?: ""
                            val statusTag = if (c.isPositive) " [Positivo*]" else ""
                            "  - ${c.kind.structuredName}$countSuffix$dateSuffix: ${c.rawSummary}$statusTag"
                        }
                        sections.add("${profile.title}:\n$lines")
                    }
                }
                LabProfile.ORINA -> {
                    val urinaryChemistry = listOfNotNull(
                        report.analytes["MICROALB"],
                        report.analytes["CREAU"],
                        report.analytes["RAC"],
                        report.analytes["NAU"],
                        report.analytes["KU"],
                        report.analytes["CLU"]
                    ).filter { !options.onlyAltered || it.isAbnormal }

                    val urineText = formatUrineStructured(report, options.onlyAltered)
                    if (urineText != null || urinaryChemistry.isNotEmpty()) {
                        val sb = StringBuilder("${profile.title}:")
                        if (urinaryChemistry.isNotEmpty()) {
                            sb.append("\n  Orina aislada / química urinaria: ")
                            sb.append(urinaryChemistry.joinToString(" · ") { formatStructuredAnalyte(it, options.includeUnits) })
                        }
                        if (urineText != null) {
                            sb.append("\n").append(urineText)
                        }
                        sections.add(sb.toString())
                    }
                }
                LabProfile.ELP -> {
                    val na = report.analytes["NA"]
                    val k = report.analytes["K"]
                    val cl = report.analytes["CL"]
                    val elpCompact = buildCompactElp(na, k, cl, options.onlyAltered)
                    val items = listOfNotNull(na, k, cl).filter { !options.onlyAltered || it.isAbnormal }
                    if (items.isNotEmpty()) {
                        val detail = items.joinToString(" · ") { formatStructuredAnalyte(it, options.includeUnits) }
                        val headerLine = if (elpCompact != null) "$elpCompact ($detail)" else detail
                        sections.add("${profile.title}: $headerLine")
                    }
                }
                else -> {
                    val items = report.analytes.values
                        .filter { it.definition.profile == profile }
                        .filter { !options.onlyAltered || it.isAbnormal }
                    if (items.isNotEmpty()) {
                        val line = items.joinToString(" · ") { formatStructuredAnalyte(it, options.includeUnits) }
                        sections.add("${profile.title}: $line")
                    }
                }
            }
        }

        val hasAnyContent = report.analytes.isNotEmpty() || report.hasUrineExam ||
            report.hasFrotisExam || report.cultures.isNotEmpty()
        if (sections.size <= (if (report.examDateTime != null) 1 else 0)) {
            return if (options.onlyAltered && hasAnyContent) {
                val header = report.examDateTime?.let { "Fecha toma de muestra: $it\n" } ?: ""
                "${header}Sin hallazgos alterados"
            } else {
                ""
            }
        }

        return sections.joinToString("\n")
    }

    private fun formatGasesCompact(report: ParsedExamReport, options: FormatOptions): String? {
        val gasOrder = listOf("GAS_PH", "GAS_PCO2", "GAS_PO2", "GAS_HCO3", "GAS_EB", "GAS_SATO2", "GAS_LACTATO")
        val items = gasOrder.mapNotNull { report.analytes[it] }
            .filter { !options.onlyAltered || it.isAbnormal }
        if (items.isEmpty()) return null
        val prefix = report.gasSampleType ?: "GSV"
        val inner = items.joinToString(", ") { formatCompactAnalyte(it, options.includeUnits) }
        return "$prefix ($inner)"
    }

    private fun formatMicrobiologyCompact(
        cultures: List<CultureFinding>,
        onlyAltered: Boolean
    ): List<String> {
        val out = mutableListOf<String>()
        for (c in cultures) {
            if (onlyAltered && !c.isPositive) continue
            val countSuffix = c.sampleCount?.let { " x$it" } ?: ""
            if (c.isPositive) {
                val org = c.organismCompact ?: c.rawSummary.take(45)
                val detail = listOfNotNull(org, c.resistanceKey).joinToString(" ")
                out.add("${c.kind.compactName}$countSuffix (+): $detail")
            } else {
                val negWord = when {
                    c.mentionsSinDesarrollo -> "sin desarrollo"
                    c.kind == CultureKind.HEMOCULTIVO && (c.sampleCount ?: 0) > 1 -> "negativos"
                    c.kind == CultureKind.HEMOCULTIVO && c.rawSummary.lowercase().contains("negativos") -> "negativos"
                    else -> "negativo"
                }
                val durSuffix = c.durationLabel?.let { " ($it)" } ?: ""
                out.add("${c.kind.compactName}$countSuffix: $negWord$durSuffix")
            }
        }
        return out
    }

    private fun buildCompactElp(
        na: ParsedAnalyte?,
        k: ParsedAnalyte?,
        cl: ParsedAnalyte?,
        onlyAltered: Boolean
    ): String? {
        if (na == null || k == null || cl == null) return null
        if (onlyAltered && !na.isAbnormal && !k.isAbnormal && !cl.isAbnormal) return null
        val naStr = if (na.isAbnormal) "${na.formattedValue}*" else na.formattedValue
        val kStr = if (k.isAbnormal) "${k.formattedValue}*" else k.formattedValue
        val clStr = if (cl.isAbnormal) "${cl.formattedValue}*" else cl.formattedValue
        return "ELP $naStr/$kStr/$clStr"
    }

    private fun formatCompactAnalyte(item: ParsedAnalyte, includeUnits: Boolean): String {
        val valuePart = "${item.comparator}${item.formattedValue}"
        val unitSuffix = if (includeUnits && item.unit.isNotEmpty()) {
            if (item.unit.startsWith("/") || item.unit == "%") item.unit else " ${item.unit}"
        } else {
            ""
        }
        val marker = if (item.status.compactMarker.isNotEmpty() && !item.definition.isQualitativeCapable) {
            item.status.compactMarker
        } else {
            ""
        }
        return "${item.definition.shortName} $valuePart$unitSuffix$marker"
    }

    private fun formatStructuredAnalyte(item: ParsedAnalyte, includeUnits: Boolean): String {
        val valuePart = "${item.comparator}${item.formattedValue}"
        val unitSuffix = if (includeUnits && item.unit.isNotEmpty()) {
            if (item.unit.startsWith("/") || item.unit == "%") item.unit else " ${item.unit}"
        } else {
            ""
        }
        val marker = if (item.isAbnormal && !item.definition.isQualitativeCapable) "*" else ""
        val statusSuffix = if (item.isAbnormal) " [${item.status.tag}]" else ""
        return "${item.definition.shortName} $valuePart$unitSuffix$marker$statusSuffix"
    }

    private fun formatSerologiesCompact(
        analytes: Map<String, ParsedAnalyte>,
        onlyAltered: Boolean
    ): String? {
        val serologies = listOfNotNull(
            analytes["HBSAG"],
            analytes["ANTI_HCV"],
            analytes["VIH"],
            analytes["VDRL"]
        )
        if (serologies.isEmpty()) return null

        val positive = serologies.filter { it.isAbnormal }
        val negative = serologies.filter { !it.isAbnormal }

        val tokens = mutableListOf<String>()
        positive.forEach { tokens.add("${it.definition.shortName} (+)") }
        if (!onlyAltered && negative.isNotEmpty()) {
            tokens.add(negative.joinToString("/") { it.definition.shortName } + " (-)")
        }
        if (tokens.isEmpty()) return null
        return "Serología: ${tokens.joinToString(", ")}"
    }

    private fun formatFrotisCompact(report: ParsedExamReport, onlyAltered: Boolean): String? {
        if (!report.hasFrotisExam && report.frotisFindings.isEmpty()) return null
        val abnormal = report.frotisFindings.filter { it.isAbnormal }
        return if (abnormal.isEmpty()) {
            if (onlyAltered) null else "Frotis: normal"
        } else {
            "Frotis: " + abnormal.joinToString(", ") { "${it.label}: ${it.value}" }
        }
    }

    private fun formatFrotisStructured(report: ParsedExamReport, onlyAltered: Boolean): String? {
        if (!report.hasFrotisExam && report.frotisFindings.isEmpty()) return null
        val list = if (onlyAltered) report.frotisFindings.filter { it.isAbnormal } else report.frotisFindings
        if (list.isEmpty()) return if (onlyAltered) null else "  Sin alteraciones morfológicas"
        return list.joinToString("\n") { "  - ${it.label}: ${it.value}" }
    }

    private fun formatUrineCompact(report: ParsedExamReport, onlyAltered: Boolean): String? {
        if (!report.hasUrineExam && report.urineFindings.isEmpty()) return null
        val abnormal = report.urineFindings.filter { it.isAbnormal }
        return if (abnormal.isEmpty()) {
            if (onlyAltered) null else "OC: normal"
        } else {
            "OC: " + abnormal.joinToString(", ") { "${it.label} ${it.value}" }
        }
    }

    private fun formatUrineStructured(report: ParsedExamReport, onlyAltered: Boolean): String? {
        if (!report.hasUrineExam && report.urineFindings.isEmpty()) return null
        val items = if (onlyAltered) report.urineFindings.filter { it.isAbnormal } else report.urineFindings
        if (items.isEmpty()) return if (onlyAltered) null else "  OC: normal"
        return items.joinToString("\n") { item ->
            val statusStr = if (item.isAbnormal) " [${item.status.tag}]" else ""
            "  - ${item.label}: ${item.value}$statusStr"
        }
    }

    private fun detectCultureHeader(rawLine: String, norm: String): CultureAccumulator? {
        val kind = when {
            Regex("""\b(hemocultivos?|hmc)\b""").containsMatchIn(norm) -> CultureKind.HEMOCULTIVO
            Regex("""\burocultivo\b""").containsMatchIn(norm) -> CultureKind.UROCULTIVO
            Regex("""\bcultivo\s+corriente\b""").containsMatchIn(norm) -> CultureKind.CULTIVO_CORRIENTE
            Regex("""\bcultivo\s+(?:de\s+)?secrecion\b""").containsMatchIn(norm) -> CultureKind.CULTIVO_SECRECION
            Regex("""\bcoprocultivo\b""").containsMatchIn(norm) -> CultureKind.COPROCULTIVO
            Regex("""\bcultivo\s+(?:de\s+)?hongos\b|\bcultivo\s+micologico\b""").containsMatchIn(norm) -> CultureKind.CULTIVO_HONGOS
            Regex("""^cultivo\b""").containsMatchIn(norm) -> CultureKind.CULTIVO_OTRO
            else -> null
        } ?: return null

        val countMatch = Regex("""(?:x\s*(\d+)|(\d+)\s*(?:frascos?|muestras?|botellas?|sets?))""").find(norm)
        val count = countMatch?.let {
            (it.groupValues[1].ifEmpty { it.groupValues[2] }).toIntOrNull()
        }

        val acc = CultureAccumulator(kind = kind, sampleCount = count)

        // Si en la misma línea viene ": Negativo..." o resultado inline después de la cabecera
        val inlineRemainder = extractCultureInlineRemainder(rawLine)
        if (inlineRemainder.isNotBlank()) {
            acc.lines.add(inlineRemainder)
        }
        return acc
    }

    private fun extractCultureInlineRemainder(rawLine: String): String {
        val colonIdx = rawLine.indexOf(':')
        if (colonIdx >= 0 && colonIdx + 1 < rawLine.length) {
            return rawLine.substring(colonIdx + 1).trim()
        }
        val cleaned = rawLine
            .replace(
                Regex("""^(?:hemocultivos?(?:\s+aerobio|\s+anaerobio|\s+automatizado)?|hmc|urocultivo|cultivo\s+corriente|cultivo\s+(?:de\s+)?secrecion|coprocultivo|cultivo\s+(?:de\s+)?hongos|cultivo\s+micologico|cultivo)(?:\s*x\s*\d+|\s*\d+\s*(?:frascos?|muestras?))?""", RegexOption.IGNORE_CASE),
                ""
            )
            .trim()
            .removePrefix("-")
            .trim()
        return cleaned
    }

    private fun looksLikeStandardNonMicroAnalyte(rawLine: String, norm: String): Boolean {
        if (norm.contains("microorganismo") || norm.contains("germen") || norm.contains("desarrollo") ||
            norm.contains("negativo") || norm.contains("positivo") || norm.contains("aisl") ||
            norm.contains("antibiograma") || norm.contains("sensible") || norm.contains("resistente") ||
            norm.contains("blee") || norm.contains("kpc") || norm.contains("mrsa") || norm.contains("ufc")
        ) {
            return false
        }
        val hasNumericToken = Regex("""\d+(?:[.,]\d+)?""").containsMatchIn(rawLine)
        if (!hasNumericToken) return false
        for ((alias, _) in aliasToDefinition) {
            if (findAliasAtStart(norm, alias) >= 0) return true
        }
        return false
    }

    private fun finalizeCulture(acc: CultureAccumulator): CultureFinding? {
        val joinedRaw = acc.lines
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
            .ifEmpty { return null }

        val norm = normalizeText(joinedRaw)

        // Detectar número de frascos si apareció en líneas internas (ej. "2 frascos sin desarrollo")
        val internalCount = acc.sampleCount ?: Regex("""\b(\d+)\s*(?:frascos?|muestras?|botellas?|sets?)\b""")
            .find(norm)?.groupValues?.get(1)?.toIntOrNull()

        // Detectar duración de incubación (ej. "5 dias", "48 hrs", "72 horas")
        val durationMatch = Regex("""(\d+)\s*(dias?|h(?:rs?|oras?))""").find(norm)
        val durationLabel = durationMatch?.let { m ->
            val num = m.groupValues[1]
            val unitRaw = m.groupValues[2]
            val unitFormatted = if (unitRaw.startsWith("d")) {
                if (num == "1") "día" else "días"
            } else {
                "hrs"
            }
            "$num $unitFormatted"
        }

        // Buscar microorganismo conocido
        var orgCompact: String? = null
        var orgFull: String? = null
        for ((pattern, compact, full) in organismCatalog) {
            if (Regex("""\b${Regex.escape(pattern)}\b""").containsMatchIn(norm)) {
                orgCompact = compact
                orgFull = full
                break
            }
        }

        // Fallback genérico para microorganismo tras "Microorganismo aislado:" / "Desarrollo de:"
        if (orgCompact == null) {
            val genericOrg = Regex(
                """(?:microorganismo(?:\s+aislado)?|germen(?:\s+aislado)?|aislamiento|desarrollo\s+de)\s*[:\-]\s*([^·;\n]+)""",
                RegexOption.IGNORE_CASE
            ).find(joinedRaw)?.groupValues?.get(1)?.trim()
            if (!genericOrg.isNullOrBlank() &&
                !normalizeText(genericOrg).contains("sin desarrollo") &&
                !normalizeText(genericOrg).contains("negativo") &&
                !normalizeText(genericOrg).contains("no se aisl")
            ) {
                orgCompact = genericOrg.take(40)
                orgFull = genericOrg
            }
        }

        val resistanceKey = resistanceMatchers.firstOrNull { (regex, _) -> regex.containsMatchIn(norm) }?.second

        val explicitlyNegative = norm.contains("sin desarrollo") ||
            norm.contains("no hubo desarrollo") ||
            norm.contains("no se observa desarrollo") ||
            norm.contains("no se aislan") ||
            norm.contains("no se aislo") ||
            norm.contains("negativo") ||
            norm.contains("flora habitual") ||
            norm.contains("flora saprofita")

        val isPositive = !explicitlyNegative && (
            orgCompact != null ||
                norm.contains("positivo") ||
                norm.contains("desarrollo de") ||
                norm.contains("ufc/ml")
            )

        val mentionsSinDesarrollo = norm.contains("sin desarrollo") && !norm.contains("negativo")

        return CultureFinding(
            kind = acc.kind,
            sampleCount = internalCount,
            isPositive = isPositive,
            durationLabel = durationLabel,
            mentionsSinDesarrollo = mentionsSinDesarrollo,
            organismCompact = orgCompact,
            organismFull = orgFull,
            resistanceKey = resistanceKey,
            rawSummary = joinedRaw,
            reportDate = acc.reportDate
        )
    }

    private fun consolidateIdenticalHemocultures(cultures: List<CultureFinding>): MutableList<CultureFinding> {
        val hmcs = cultures.filter { it.kind == CultureKind.HEMOCULTIVO }
        if (hmcs.size >= 2 && hmcs.all { !it.isPositive && it.sampleCount == null }) {
            val first = hmcs.first()
            val mergedHmc = first.copy(sampleCount = hmcs.size)
            val result = mutableListOf<CultureFinding>()
            var inserted = false
            for (c in cultures) {
                if (c.kind == CultureKind.HEMOCULTIVO) {
                    if (!inserted) {
                        result.add(mergedHmc)
                        inserted = true
                    }
                } else {
                    result.add(c)
                }
            }
            return result
        }
        return cultures.toMutableList()
    }

    private fun extractDateAndTime(line: String, hintRegex: Regex): Pair<String, String?>? {
        val norm = normalizeText(line)
        val hintMatch = hintRegex.find(norm) ?: return null
        val region = line.substring(hintMatch.range.first.coerceAtMost(line.length))
        val m = dateTimeRegex.find(region) ?: return null
        val date = normalizeDate(m.groupValues[1]) ?: return null
        val time = m.groupValues[2].takeIf { it.isNotBlank() }?.let { rawTime ->
            val colon = rawTime.indexOf(':')
            if (colon > 0) "${rawTime.substring(0, colon).padStart(2, '0')}:${rawTime.substring(colon + 1)}" else rawTime
        }
        return date to time
    }

    private fun isSecondarySiUnitLine(norm: String): Boolean {
        return Regex(
            """^(?:mmol/l|ukat/l|µkat/l|umol/l|µmol/l|pmol/l|g/l|mg/dl|u/l|g/dl|ug/l|ui/l|uui/ml|ng/dl|pg/ml|%)\b""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(norm)
    }

    private fun normalizeDate(rawDate: String): String? {
        val parts = rawDate.split('/', '-')
        if (parts.size != 3) return null
        return if (parts[0].length == 4) {
            "${parts[2].padStart(2, '0')}/${parts[1].padStart(2, '0')}/${parts[0]}"
        } else {
            val yyyy = if (parts[2].length == 2) "20${parts[2]}" else parts[2]
            "${parts[0].padStart(2, '0')}/${parts[1].padStart(2, '0')}/$yyyy"
        }
    }

    private fun detectSectionChange(norm: String): Pair<ParseSection, String?>? {
        return when {
            norm.contains("gases arteriales") ||
                norm.contains("gases en sangre arterial") ||
                norm.contains("gasometria arterial") ||
                norm.contains("estado acido base arterial") ||
                norm.contains("acido base arterial") ||
                Regex("""\bgsa\b""").containsMatchIn(norm) -> ParseSection.GASES to "GSA"
            norm.contains("gases venosos") ||
                norm.contains("gases en sangre venosa") ||
                norm.contains("gasometria venosa") ||
                norm.contains("estado acido base venoso") ||
                norm.contains("acido base venoso") ||
                Regex("""\bgsv\b""").containsMatchIn(norm) -> ParseSection.GASES to "GSV"
            norm.contains("gases en sangre") ||
                norm.contains("gasometria") ||
                norm.contains("estado acido base") ||
                norm.contains("equilibrio acido base") -> ParseSection.GASES to "GSV"
            norm.contains("microbiologia") || norm.contains("bacteriologia") -> ParseSection.MICROBIOLOGIA to null
            norm.contains("orina completa") ||
                norm.contains("examen de orina") ||
                norm.contains("sedimento urinario") ||
                norm.contains("sedimento de orina") ||
                norm.contains("electrolitos en orina") ||
                norm.contains("electrolitos urinarios") ||
                norm.contains("orina 24 h") ||
                norm.contains("orina de 24") ||
                norm.contains("orina aislada") -> ParseSection.ORINA to null
            norm.contains("frotis sanguineo") || norm.contains("frotis periferico") || norm == "frotis" -> ParseSection.FROTIS to null
            norm.contains("hemograma") || norm.contains("serie roja") || norm.contains("serie blanca") -> ParseSection.HEMOGRAMA to null
            norm.contains("perfil hepatico") || norm.contains("pruebas hepaticas") -> ParseSection.HEPATICO to null
            norm.contains("perfil lipidico") -> ParseSection.LIPIDICO to null
            norm.contains("perfil bioquimico") -> ParseSection.BIOQUIMICO to null
            norm.contains("funcion renal") || norm.contains("perfil renal") -> ParseSection.RENAL to null
            norm.contains("electrolitos plasmaticos") || norm == "elp" -> ParseSection.ELP to null
            norm.contains("coagulacion") || norm.contains("hemostasia") -> ParseSection.COAGULACION to null
            norm.contains("cinetica de fierro") || norm.contains("cinetica de hierro") || norm.contains("perfil de fierro") -> ParseSection.FIERRO to null
            norm.contains("perfil tiroideo") || norm.contains("metabolismo oseo") || norm.contains("endocrino") -> ParseSection.ENDOCRINO_OSEO to null
            norm.contains("reumatolog") || norm.contains("autoinmun") || norm.contains("serolog") -> ParseSection.REUMATO_SEROLOGIA to null
            else -> null
        }
    }

    private fun isPureSectionHeader(norm: String): Boolean {
        return !norm.any { it.isDigit() } && norm.length <= 55
    }

    private fun matchAnalyteHeaderOnly(norm: String): AnalyteDefinition? {
        for ((alias, def) in aliasToDefinition) {
            val idx = findAliasAtStart(norm, alias)
            if (idx >= 0) {
                val rest = norm.substring(idx + alias.length)
                    .replace(Regex("""^\([^)]{1,30}\)"""), "")
                    .trim()
                    .removePrefix(":")
                    .trim()
                if (rest.isEmpty()) return def
            }
        }
        return null
    }

    private fun parseAnalyteLine(
        rawLine: String,
        section: ParseSection,
        gasSampleType: String?
    ): ParsedAnalyte? {
        val lineWithoutHistory = stripTrailingHistoricalResult(rawLine)
        val normLine = normalizeText(lineWithoutHistory)

        var matchedDef: AnalyteDefinition? = null
        var matchEndIndex = -1

        for ((alias, def) in aliasToDefinition) {
            val idx = findAliasAtStart(normLine, alias)
            if (idx >= 0) {
                if (def.key == "LACTATO" && normLine.contains("deshidrogenasa")) continue
                matchedDef = def
                matchEndIndex = idx + alias.length
                break
            }
        }

        if (matchedDef == null) return null

        // Aislar analitos en sección Orina, y promover Lactato a Gases si estamos en sección Gases
        var effectiveDef = when {
            section == ParseSection.ORINA && matchedDef.key == "NA" -> definitions.first { it.key == "NAU" }
            section == ParseSection.ORINA && matchedDef.key == "K" -> definitions.first { it.key == "KU" }
            section == ParseSection.ORINA && matchedDef.key == "CL" -> definitions.first { it.key == "CLU" }
            section == ParseSection.ORINA && matchedDef.key == "CREA" -> definitions.first { it.key == "CREAU" }
            section == ParseSection.GASES && matchedDef.key == "LACTATO" ->
                matchedDef.copy(key = "GAS_LACTATO", profile = LabProfile.GASES)
            else -> matchedDef
        }

        var remainder = lineWithoutHistory.substring(matchEndIndex.coerceAtMost(lineWithoutHistory.length)).trim()
        remainder = stripFormulaAndMethodSuffixes(remainder)
        if (remainder.isEmpty()) return null

        val remainderNorm = normalizeText(remainder)
        val startsWithQualitative = Regex(
            """^(negativo|no\s*reactivo|reactivo|positivo|indeterminado|debilmente\s*positivo|ausente|presente|normal|1\s*/\s*\d+)\b""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(remainderNorm)

        if (effectiveDef.isQualitativeCapable && (startsWithQualitative || !remainder.any { it.isDigit() })) {
            return parseQualitativeAnalyte(effectiveDef, remainder)
        }

        // Extraer unidad si precede al resultado (formato tabular UC CHRISTUS: "Glucosa mg/dL 95 [ 70 - 99 ]")
        val preUnitRegex = Regex(
            """^(mg/g\s*crea|mg/g|mEq/L|mmol/L|mg/dL|g/dL|g/L|µUI/mL|uUI/mL|mUI/L|ng/mL|ng/dL|pg/mL|µg/dL|ug/dL|U/L|UI/L|UI/mL|mmHg|mL/min(?:/1\.73m[²2])?|mm/h|seg|segundos|fL|pg|/µL|/uL|/mm3|x10\^3/uL|x10\^6/uL|%)(?=\s|$)""",
            RegexOption.IGNORE_CASE
        )
        val preUnitMatch = preUnitRegex.find(remainder)
        val preUnit = preUnitMatch?.groupValues?.get(1)?.trim()
        val afterPreUnit = if (preUnitMatch != null) {
            remainder.substring(preUnitMatch.range.last + 1).trim()
        } else {
            remainder
        }

        val flagDirection = detectFlagDirection(afterPreUnit)
        val cleanForValue = afterPreUnit
            .replace(Regex("""^(\*|\[[HL]\]|\([HL]\)|[↑↓])\s*"""), "")
            .trim()

        // Capturar comparador y número (incluyendo signo + o - opcionalmente separado por espacio para EB)
        val valueMatch = Regex(
            """^([<>]=?|[≤≥])?\s*([+-]\s*)?(\d{1,3}(?:\.\d{3})+(?:,\d+)?|\d+(?:[.,]\d+)?)"""
        ).find(cleanForValue) ?: return null

        val comparator = valueMatch.groupValues[1]
            .replace("≤", "<=")
            .replace("≥", ">=")
        val explicitSign = valueMatch.groupValues[2].trim()
        val rawNumberBody = valueMatch.groupValues[3]
        val signedRawToken = if (explicitSign == "-") "-$rawNumberBody" else rawNumberBody

        // Guard para "pH" fuera de la sección GASES: evitar confundir pH urinario (<6.5 o >8.0 sin contexto)
        if (effectiveDef.key == "GAS_PH" && section != ParseSection.GASES) {
            val vCheck = rawNumberBody.replace(",", ".").toDoubleOrNull()
            if (vCheck == null || vCheck < 6.5 || vCheck > 7.9) return null
        }

        val afterNumber = cleanForValue.substring(valueMatch.range.last + 1).trim()
        val afterNumberNorm = normalizeText(afterNumber)
        val preUnitNorm = preUnit?.let { normalizeText(it) } ?: ""

        val hasThousandUnit = Regex(
            """^(?:\*|x|×)?\s*(?:10\^3|10³|10\*3|k/u?l|k/mm3|mil/u?l|mil/mm3)\b""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(afterNumberNorm) || preUnitNorm.contains("10^3")

        val hasPercentUnit = afterNumber.startsWith("%") || preUnitNorm == "%"
        val hasAbsoluteCountUnit = hasThousandUnit ||
            Regex("""^(/ul|/µl|/mm3|cel/ul|cel/mm3)\b""", RegexOption.IGNORE_CASE).containsMatchIn(afterNumberNorm) ||
            preUnitNorm in setOf("/ul", "/mm3")

        if (effectiveDef.key == "NEUT" && !hasPercentUnit && hasAbsoluteCountUnit) {
            effectiveDef = definitions.first { it.key == "RAN" }
        } else if (effectiveDef.key == "LINF" && !hasPercentUnit && hasAbsoluteCountUnit) {
            effectiveDef = definitions.first { it.key == "RAL" }
        }

        val rawScaleValue = parseLocalizedNumber(signedRawToken, effectiveDef.isCountThousands && hasThousandUnit)
            ?: return null

        val isTpSeconds = effectiveDef.key == "TP" &&
            (Regex("""^(s|seg|segundos)\b""", RegexOption.IGNORE_CASE).containsMatchIn(afterNumberNorm) ||
                preUnitNorm in setOf("s", "seg", "segundos"))
        val isMmolUnit = Regex("""^mmol/l\b""", RegexOption.IGNORE_CASE).containsMatchIn(afterNumberNorm) ||
            preUnitNorm == "mmol/l"
        val isUreaGl = effectiveDef.key == "UREA" &&
            (Regex("""^g/l\b""", RegexOption.IGNORE_CASE).containsMatchIn(afterNumberNorm) || preUnitNorm == "g/l")
        val isLactateMgDl = (effectiveDef.key == "LACTATO" || effectiveDef.key == "GAS_LACTATO") &&
            (Regex("""^mg/dl\b""", RegexOption.IGNORE_CASE).containsMatchIn(afterNumberNorm) || preUnitNorm == "mg/dl")

        val unit = when {
            isTpSeconds -> "seg"
            effectiveDef.key == "TP" && hasPercentUnit -> "%"
            isUreaGl -> "g/L"
            (effectiveDef.key == "GAS_HCO3" || effectiveDef.key == "GAS_EB") && isMmolUnit -> "mmol/L"
            isLactateMgDl -> "mg/dL"
            preUnit != null && preUnitNorm == "mg/g crea" -> "mg/g Crea"
            preUnit != null && effectiveDef.defaultUnit.isNotEmpty() -> normalizeUnitDisplay(preUnit)
            else -> effectiveDef.defaultUnit
        }

        val rowRef = extractReferenceRange(afterNumber)
        val effectiveDefaultRange = when {
            isUreaGl -> 0.15 to 0.45
            else -> resolveGasDefaultRange(effectiveDef, gasSampleType, isLactateMgDl)
        }
        val status = evaluateNumericStatus(
            def = effectiveDef,
            value = rawScaleValue,
            comparator = comparator,
            hasThousandUnit = hasThousandUnit,
            isTpSeconds = isTpSeconds,
            defaultRangeOverride = effectiveDefaultRange,
            rowRef = rowRef,
            flagDirection = flagDirection
        )

        val formattedValue = if (effectiveDef.isCountThousands) {
            formatCountThousandsOnce(effectiveDef.key, rawScaleValue, hasThousandUnit, rawNumberBody)
        } else {
            val core = formatDecimal(
                value = rawScaleValue,
                defaultDecimals = effectiveDef.decimals,
                rawToken = rawNumberBody,
                preserveFixedDecimals = effectiveDef.preserveFixedDecimals
            )
            if (effectiveDef.preservePlusSign && rawScaleValue > 0.0 && !core.startsWith("+")) {
                "+$core"
            } else if (effectiveDef.preservePlusSign && explicitSign == "+" && !core.startsWith("+") && !core.startsWith("-")) {
                "+$core"
            } else {
                core
            }
        }

        val referenceText = rowRef?.rawText ?: effectiveDefaultRange?.let { (min, max) ->
            when {
                min != null && max != null -> "${formatRangeBound(min, effectiveDef.decimals)} - ${formatRangeBound(max, effectiveDef.decimals)}"
                max != null -> "< ${formatRangeBound(max, effectiveDef.decimals)}"
                min != null -> "> ${formatRangeBound(min, effectiveDef.decimals)}"
                else -> null
            }
        }

        return ParsedAnalyte(
            definition = effectiveDef,
            rawScaleValue = rawScaleValue,
            hasThousandUnit = hasThousandUnit,
            formattedValue = formattedValue,
            comparator = comparator,
            unit = unit,
            status = status,
            referenceText = referenceText
        )
    }

    private fun resolveGasDefaultRange(
        def: AnalyteDefinition,
        gasSampleType: String?,
        isLactateMgDl: Boolean
    ): Pair<Double?, Double?>? {
        return when (def.key) {
            "GAS_PCO2" -> if (gasSampleType == "GSA") 35.0 to 45.0 else 41.0 to 51.0
            "GAS_PO2" -> if (gasSampleType == "GSA") 80.0 to 100.0 else 20.0 to 49.0
            "GAS_SATO2" -> if (gasSampleType == "GSA") 95.0 to 100.0 else 60.0 to 80.0
            "LACTATO", "GAS_LACTATO" -> if (isLactateMgDl) 4.5 to 19.8 else 0.5 to 2.2
            else -> if (def.profile == LabProfile.GASES) def.minNormal to def.maxNormal else null
        }
    }

    private fun formatRangeBound(value: Double, decimals: Int): String {
        val rounded = value.roundToLong()
        if (abs(value - rounded.toDouble()) < 1e-6 && decimals == 0) return rounded.toString()
        val factor = if (decimals >= 2) 100.0 else 10.0
        val decs = if (decimals >= 2) 2 else 1
        val scaled = (value * factor).roundToLong()
        val sign = if (scaled < 0) "-" else ""
        val absScaled = abs(scaled)
        val intPart = absScaled / factor.toLong()
        val fracPart = (absScaled % factor.toLong()).toString().padStart(decs, '0')
        return "$sign$intPart.$fracPart"
    }

    private fun parseQualitativeAnalyte(def: AnalyteDefinition, remainder: String): ParsedAnalyte? {
        val cleaned = remainder
            .replace(Regex("""\s{2,}(negativo|no\s*reactivo|ausente)\s*$""", RegexOption.IGNORE_CASE), "")
            .trim()
        if (cleaned.isEmpty()) return null
        val normVal = normalizeText(cleaned)
        val isPositive = normVal.contains("positiv") ||
            (normVal.contains("reactiv") && !normVal.contains("no reactiv")) ||
            Regex("""1\s*/\s*\d+""").containsMatchIn(normVal) ||
            normVal.contains("patron") ||
            normVal.contains("presente")
        val status = if (isPositive) ValueStatus.ABNORMAL else ValueStatus.NORMAL
        val conciseValue = when {
            normVal.startsWith("no reactivo") -> "No Reactivo"
            normVal.startsWith("negativo") -> "Negativo"
            else -> cleaned.take(60)
        }
        return ParsedAnalyte(
            definition = def,
            rawScaleValue = null,
            hasThousandUnit = false,
            formattedValue = conciseValue,
            comparator = "",
            unit = "",
            status = status
        )
    }

    private fun isSerologyContinuationLine(norm: String): Boolean {
        return norm.startsWith("patron") ||
            norm.startsWith("titulo") ||
            norm.startsWith("dilucion") ||
            norm.startsWith("observacion") ||
            Regex("""^(homogeneo|moteado|nucleolar|centromer|citoplasmatico|periferico)\b""").containsMatchIn(norm) ||
            Regex("""^1\s*/\s*\d+""").containsMatchIn(norm)
    }

    private fun appendSerologyDetail(prev: ParsedAnalyte, rawLine: String, norm: String): ParsedAnalyte {
        val detail = rawLine.trim().take(45)
        val updatedVal = "${prev.formattedValue} ($detail)"
        val isAbn = prev.isAbnormal ||
            norm.contains("positiv") ||
            Regex("""1\s*/\s*\d+""").containsMatchIn(norm) ||
            norm.contains("patron")
        return prev.copy(
            formattedValue = updatedVal,
            status = if (isAbn) ValueStatus.ABNORMAL else prev.status
        )
    }

    private fun stripTrailingHistoricalResult(line: String): String {
        var result = line.trim()
        // Ej: "[ 18 21/02/22 8:56 ]" o "3.15 (21/11/2026)"
        result = result.replace(
            Regex("""\s*[\[(]\s*(?:[<>]=?\s*)?[+-]?\d+(?:[.,]\d+)?\s+\d{1,2}[/-]\d{1,2}[/-]\d{2,4}(?:\s+\d{1,2}:\d{2}(?::\d{2})?)?\s*[\])]\s*$"""),
            ""
        )
        result = result.replace(
            Regex("""\s+(?:[<>]=?\s*)?[+-]?\d+(?:[.,]\d+)?\s*[\[(]\s*\d{1,2}[/-]\d{1,2}[/-]\d{2,4}(?:\s+\d{1,2}:\d{2}(?::\d{2})?)?\s*[\])]\s*$"""),
            ""
        )
        result = result.replace(
            Regex("""\s*[\[(]\s*\d{1,2}[/-]\d{1,2}[/-]\d{2,4}(?:\s+\d{1,2}:\d{2}(?::\d{2})?)?\s*[\])]\s*$"""),
            ""
        )
        result = result.replace(
            Regex("""\s+(?:[<>]=?\s*)?[+-]?\d+(?:[.,]\d+)?\s+\d{1,2}[/-]\d{1,2}[/-]\d{2,4}(?:\s+\d{1,2}:\d{2}(?::\d{2})?)?\s*$"""),
            ""
        )
        return result.trim()
    }

    private fun stripFormulaAndMethodSuffixes(remainder: String): String {
        var r = remainder
        var prev: String
        do {
            prev = r
            r = r.replace(Regex("""^\([^)]{1,36}\)\s*"""), "")
                .replace(Regex("""^(?:calculado\*?|mdrd[-\s]*4|mdrd|ckd[-\s]*epi(?:\s*2021|\s*2009)?|schwartz)\b\*?""", RegexOption.IGNORE_CASE), "")
                .trim()
                .removePrefix(":")
                .removePrefix("-")
                .trim()
        } while (r != prev)
        return r
    }

    private fun normalizeUnitDisplay(rawUnit: String): String {
        return when (normalizeText(rawUnit)) {
            "mg/dl" -> "mg/dL"
            "g/dl" -> "g/dL"
            "g/l" -> "g/L"
            "u/l" -> "U/L"
            "ui/l" -> "UI/L"
            "ui/ml" -> "UI/mL"
            "uui/ml", "µui/ml" -> "uUI/mL"
            "ng/dl" -> "ng/dL"
            "ng/ml" -> "ng/mL"
            "pg/ml" -> "pg/mL"
            "ug/dl", "µg/dl" -> "ug/dL"
            "meq/l" -> "mEq/L"
            "mmol/l" -> "mmol/L"
            "mmhg" -> "mmHg"
            "mg/g crea" -> "mg/g Crea"
            "/ul", "/µl" -> "/uL"
            else -> rawUnit.replace('µ', 'u')
        }
    }

    private fun detectFlagDirection(remainder: String): ValueStatus? {
        // Ignorar bloques con fechas históricas al buscar marcadores * / H / L
        val withoutBrackets = remainder.replace(Regex("""\[[^\]]*\d{1,2}[/-]\d{1,2}[/-]\d{2,4}[^\]]*\]"""), " ")
        return when {
            Regex("""(\[[Hh]\]|\([Hh]\)|\b[Hh]\b|\bALTO\b|↑)""").containsMatchIn(withoutBrackets) -> ValueStatus.HIGH
            Regex("""(\[[Ll]\]|\([Ll]\)|\b[Ll]\b|\bBAJO\b|↓)""").containsMatchIn(withoutBrackets) -> ValueStatus.LOW
            Regex("""(?:^|\s)\*(?:\s|$)""").containsMatchIn(withoutBrackets) -> ValueStatus.ABNORMAL
            else -> null
        }
    }

    private fun extractReferenceRange(afterNumber: String): ParsedReferenceRange? {
        // 1. Si hay bloques entre corchetes [ ... ] (estilo UC CHRISTUS), usar el primero que NO contenga fecha
        val bracketMatches = Regex("""\[([^\]]+)\]""").findAll(afterNumber).toList()
        if (bracketMatches.isNotEmpty()) {
            val dateInsideRegex = Regex("""\d{1,2}[/-]\d{1,2}[/-]\d{2,4}""")
            val refCandidate = bracketMatches
                .map { it.groupValues[1].trim() }
                .firstOrNull { !dateInsideRegex.containsMatchIn(it) }
                ?: return null
            return parseRangeFragment(refCandidate)
        }

        // 2. Sin corchetes: limpiar unidad, fechas y valores históricos antes de buscar rangos
        val withoutDates = afterNumber
            .replace(Regex("""\b\d{1,2}[/-]\d{1,2}[/-]\d{2,4}(?:\s+\d{1,2}:\d{2}(?::\d{2})?)?\b"""), " ")
            .replace(Regex("""^(?:\*|x|×)?\s*(?:10\^3|10³|10\*3|10\^6|10⁶)?\s*(?:mg/g\s*crea|mg/g|mEq/L|mmol/L|mg/dL|g/dL|g/L|µUI/mL|uUI/mL|mUI/L|ng/mL|ng/dL|pg/mL|µg/dL|ug/dL|U/L|UI/L|UI/mL|mmHg|mL/min(?:/1\.73m[²2])?|mm/h|seg|segundos|fL|pg|/µL|/uL|/mm3|%)?""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""[\*\[\]()HLhl↑↓]"""), " ")
            .trim()

        return parseRangeFragment(withoutDates)
    }

    private fun parseRangeFragment(fragment: String): ParsedReferenceRange? {
        val cleaned = fragment.trim()
        if (cleaned.isEmpty()) return null

        val betweenMatch = Regex("""([+-]?\d+(?:[.,]\d+)?)\s*(?:[-–]|a)\s*([+-]?\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE).find(cleaned)
        if (betweenMatch != null) {
            val minStr = betweenMatch.groupValues[1]
            val maxStr = betweenMatch.groupValues[2]
            val min = parseLocalizedNumber(minStr, false)
            val max = parseLocalizedNumber(maxStr, false)
            if (min != null && max != null && max >= min) {
                return ParsedReferenceRange(min, max, "$minStr - $maxStr")
            }
        }

        val upperMatch = Regex("""(?:<=?|≤|hasta|menor\s+a)\s*([+-]?\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE).find(cleaned)
        if (upperMatch != null) {
            val maxStr = upperMatch.groupValues[1]
            val max = parseLocalizedNumber(maxStr, false)
            if (max != null) return ParsedReferenceRange(null, max, "< $maxStr")
        }

        val lowerMatch = Regex("""(?:>=?|≥|mayor\s+a)\s*([+-]?\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE).find(cleaned)
        if (lowerMatch != null) {
            val minStr = lowerMatch.groupValues[1]
            val min = parseLocalizedNumber(minStr, false)
            if (min != null) return ParsedReferenceRange(min, null, "> $minStr")
        }

        return null
    }

    private fun evaluateNumericStatus(
        def: AnalyteDefinition,
        value: Double,
        comparator: String,
        hasThousandUnit: Boolean,
        isTpSeconds: Boolean,
        defaultRangeOverride: Pair<Double?, Double?>?,
        rowRef: ParsedReferenceRange?,
        flagDirection: ValueStatus?
    ): ValueStatus {
        if (rowRef != null) {
            if (rowRef.min != null && value < rowRef.min && !comparator.startsWith(">")) {
                return ValueStatus.LOW
            }
            if (rowRef.max != null && value > rowRef.max && !comparator.startsWith("<")) {
                return ValueStatus.HIGH
            }
            return when (flagDirection) {
                ValueStatus.HIGH -> ValueStatus.HIGH
                ValueStatus.LOW -> ValueStatus.LOW
                else -> ValueStatus.NORMAL
            }
        }

        val (min, max) = when {
            defaultRangeOverride != null -> defaultRangeOverride
            isTpSeconds -> 10.0 to 14.5
            def.isCountThousands -> {
                val inThousandsScale = hasThousandUnit ||
                    (def.key == "PLAQ" && value < 1000.0) ||
                    (def.key != "PLAQ" && value < 100.0)
                if (inThousandsScale) {
                    def.minNormal to def.maxNormal
                } else {
                    def.minNormal?.let { it * 1000.0 } to def.maxNormal?.let { it * 1000.0 }
                }
            }
            else -> def.minNormal to def.maxNormal
        }

        if (min != null && value < min && !comparator.startsWith(">")) return ValueStatus.LOW
        if (max != null && value > max && !comparator.startsWith("<")) return ValueStatus.HIGH
        return flagDirection ?: ValueStatus.NORMAL
    }

    private fun formatCountThousandsOnce(
        key: String,
        rawScaleValue: Double,
        hasThousandUnit: Boolean,
        rawToken: String
    ): String {
        val alreadyThousandsInt = Regex("""^\d{1,3}(\.\d{3})+$""").matches(rawToken) && !hasThousandUnit
        val needsScaleUp = !alreadyThousandsInt && (
            hasThousandUnit ||
                (key == "PLAQ" && rawScaleValue < 1000.0) ||
                (key != "PLAQ" && rawScaleValue < 100.0)
            )
        val expanded = if (needsScaleUp) (rawScaleValue * 1000.0).roundToLong() else rawScaleValue.roundToLong()
        return formatThousandsInt(expanded)
    }

    private fun parseUrinaryElectrolyteInOrinaSection(
        rawLine: String,
        norm: String,
        gasSampleType: String?
    ): ParsedAnalyte? {
        val isUrinaryElectrolyte = norm.contains("sodio") ||
            norm.contains("potasio") ||
            norm.contains("cloro") ||
            norm.contains("cloruro") ||
            Regex("""\b(na|k|cl)(?:\+|u)?\b""").containsMatchIn(norm)
        if (!isUrinaryElectrolyte) return null
        return parseAnalyteLine(rawLine, ParseSection.ORINA, gasSampleType)
    }

    private fun parseFrotisLine(rawLine: String, norm: String): FrotisFinding? {
        if (norm in setOf("frotis", "frotis sanguineo", "frotis periferico", "observaciones morfologicas")) {
            return null
        }
        val clean = rawLine.trim()
        val label = when {
            norm.startsWith("serie roja") || norm.startsWith("eritrocitos") || norm.startsWith("globulos rojos") -> "Serie Roja"
            norm.startsWith("serie blanca") || norm.startsWith("leucocitos") || norm.startsWith("globulos blancos") -> "Serie Blanca"
            norm.startsWith("serie plaquetaria") || norm.startsWith("plaquetas") -> "Plaquetas"
            norm.startsWith("observaciones") || norm.startsWith("morfologia") -> "Observaciones"
            else -> "Frotis"
        }
        val valuePart = clean.substringAfter(":", clean).trim()
        val normalWords = listOf(
            "normal", "normocitica normocromica", "sin alteraciones",
            "caracteristicas normales", "adecuada", "normales", "sin observaciones"
        )
        val isAbn = normalWords.none { normalizeText(valuePart).contains(it) }
        return FrotisFinding(label = label, value = valuePart, isAbnormal = isAbn)
    }

    private fun parseUrineLine(rawLine: String, norm: String): UrineFinding? {
        val clean = stripTrailingHistoricalResult(rawLine).trim()
        if (norm in setOf(
                "orina completa", "examen fisico quimico", "fisico quimico",
                "sedimento urinario", "sedimento de orina", "sedimento"
            )
        ) {
            return null
        }

        val urineMatchers: List<Pair<String, List<String>>> = listOf(
            "Nitritos" to listOf("nitritos"),
            "Esterasa" to listOf("esterasa leucocitaria", "esterasa"),
            "Proteínas" to listOf("proteinas", "proteinuria"),
            "Glucosa" to listOf("glucosa", "glucosuria"),
            "Cetonas" to listOf("cuerpos cetonicos", "cetonas", "acetona"),
            "Bilirrubina" to listOf("bilirrubina"),
            "Urobilinógeno" to listOf("urobilinogeno"),
            "Sangre/Hb" to listOf("hemoglobina", "sangre", "eritrocitos quimico"),
            "Leucocitos" to listOf("leucocitos", "piocitos"),
            "Hematíes" to listOf("hematies", "eritrocitos", "globulos rojos"),
            "Cél. Epiteliales" to listOf("celulas epiteliales", "cel epiteliales"),
            "Bacterias" to listOf("bacterias"),
            "Cilindros" to listOf("cilindros"),
            "Cristales" to listOf("cristales"),
            "Mucus" to listOf("mucus", "filamentos mucosos"),
            "Levaduras" to listOf("levaduras", "hongos"),
            "Densidad" to listOf("densidad"),
            "pH" to listOf("ph"),
            "Aspecto" to listOf("aspecto", "turbidez"),
            "Color" to listOf("color")
        )

        for ((label, aliases) in urineMatchers) {
            for (alias in aliases) {
                val idx = findAliasAtStart(norm, alias)
                if (idx >= 0) {
                    var valuePart = clean.substring((idx + alias.length).coerceAtMost(clean.length))
                        .trim()
                        .removePrefix(":")
                        .removePrefix("-")
                        .trim()
                    if (valuePart.isEmpty()) return null

                    valuePart = stripTrailingUrineReference(valuePart)
                    val status = evaluateUrineStatus(label, normalizeText(valuePart))
                    return UrineFinding(label = label, value = valuePart, status = status)
                }
            }
        }
        return null
    }

    private fun stripTrailingUrineReference(value: String): String {
        val twoSpaceIdx = value.indexOf("  ")
        if (twoSpaceIdx > 0) {
            return value.substring(0, twoSpaceIdx).trim()
        }
        return value
    }

    private fun evaluateUrineStatus(label: String, normVal: String): ValueStatus {
        if (normVal.isBlank()) return ValueStatus.NORMAL
        val normalTokens = listOf(
            "negativo", "no reactivo", "no contiene", "no se observan",
            "ausente", "ausentes", "normal", "(-)", "neg", "limpido",
            "transparente", "claro", "amarillo", "ambar", "escasas",
            "escasos", "raras", "no"
        )
        return when (label) {
            "Color", "Densidad", "pH", "Cél. Epiteliales", "Mucus" -> ValueStatus.NORMAL
            "Aspecto" -> {
                if (normVal.contains("turbio") || normVal.contains("opalescente")) ValueStatus.ABNORMAL
                else ValueStatus.NORMAL
            }
            "Leucocitos", "Hematíes" -> {
                if (normalTokens.any { normVal == it || normVal.startsWith("$it ") }) return ValueStatus.NORMAL
                val rangeMatch = Regex("""^(\d+)\s*[-a]\s*(\d+)""").find(normVal)
                if (rangeMatch != null) {
                    val upper = rangeMatch.groupValues[2].toIntOrNull() ?: 0
                    val limit = if (label == "Leucocitos") 5 else 3
                    return if (upper > limit) ValueStatus.HIGH else ValueStatus.NORMAL
                }
                val singleNum = Regex("""^([<>]=?)?\s*(\d+)""").find(normVal)
                if (singleNum != null) {
                    val comp = singleNum.groupValues[1]
                    val num = singleNum.groupValues[2].toIntOrNull() ?: 0
                    if (comp.startsWith("<")) return ValueStatus.NORMAL
                    val limit = if (label == "Leucocitos") 5 else 3
                    return if (num > limit) ValueStatus.HIGH else ValueStatus.NORMAL
                }
                if (normVal.contains("+") || normVal.contains("abundante") || normVal.contains("moderada") || normVal.contains("campo cubierto")) {
                    ValueStatus.HIGH
                } else {
                    ValueStatus.NORMAL
                }
            }
            "Cilindros" -> {
                if (normalTokens.any { normVal.contains(it) }) return ValueStatus.NORMAL
                if (normVal.contains("hialino") && normVal.contains("escas")) return ValueStatus.NORMAL
                ValueStatus.ABNORMAL
            }
            else -> {
                if (normalTokens.any { normVal == it || normVal.startsWith("$it ") }) return ValueStatus.NORMAL
                if (normVal.contains("positiv") ||
                    (normVal.contains("reactiv") && !normVal.contains("no reactiv")) ||
                    normVal.contains("+") ||
                    normVal.contains("trazas") ||
                    normVal.contains("abundante") ||
                    normVal.contains("moderad") ||
                    normVal.contains("regular") ||
                    normVal.contains("presente")
                ) {
                    ValueStatus.ABNORMAL
                } else {
                    ValueStatus.NORMAL
                }
            }
        }
    }

    private fun findAliasAtStart(normLine: String, alias: String): Int {
        val cleanStart = normLine.indexOfFirst { it.isLetterOrDigit() }
        if (cleanStart < 0) return -1
        if (!normLine.startsWith(alias, startIndex = cleanStart)) return -1
        val afterIdx = cleanStart + alias.length
        if (afterIdx == normLine.length) return cleanStart
        val nextChar = normLine[afterIdx]
        return if (!nextChar.isLetterOrDigit()) cleanStart else -1
    }

    private fun parseLocalizedNumber(token: String, hasThousandMultiplier: Boolean): Double? {
        val clean = token.trim().removePrefix("+")
        val chileanThousandsRegex = Regex("""^-?\d{1,3}(\.\d{3})+(,\d+)?$""")
        return if (chileanThousandsRegex.matches(clean)) {
            val asDouble = clean.replace(",", ".").toDoubleOrNull()
            if (hasThousandMultiplier && asDouble != null && abs(asDouble) < 100.0) {
                asDouble
            } else {
                clean.replace(".", "").replace(",", ".").toDoubleOrNull()
            }
        } else {
            clean.replace(",", ".").toDoubleOrNull()
        }
    }

    private fun formatThousandsInt(value: Long): String {
        val str = abs(value).toString()
        val sb = StringBuilder()
        var count = 0
        for (i in str.length - 1 downTo 0) {
            sb.append(str[i])
            count++
            if (count % 3 == 0 && i != 0) sb.append('.')
        }
        if (value < 0) sb.append('-')
        return sb.reverse().toString()
    }

    private fun formatDecimal(
        value: Double,
        defaultDecimals: Int,
        rawToken: String,
        preserveFixedDecimals: Boolean
    ): String {
        val cleanToken = rawToken.removePrefix("+").removePrefix("-")
        val tokenDecimals = cleanToken.substringAfter('.', "")
            .takeIf { it.isNotEmpty() && !cleanToken.contains(',') }?.length
            ?: cleanToken.substringAfter(',', "").takeIf { it.isNotEmpty() }?.length

        if (!preserveFixedDecimals) {
            val roundedInt = value.roundToLong()
            if (abs(value - roundedInt.toDouble()) < 1e-6) {
                return roundedInt.toString()
            }
        }

        val decimals = (tokenDecimals ?: defaultDecimals).coerceIn(1, 3)
        val factor = when (decimals) {
            1 -> 10.0
            2 -> 100.0
            else -> 1000.0
        }
        val scaled = (value * factor).roundToLong()
        val sign = if (scaled < 0) "-" else ""
        val absScaled = abs(scaled)
        val intPart = absScaled / factor.toLong()
        val fracPart = (absScaled % factor.toLong()).toString().padStart(decimals, '0')
        val finalFrac = if (preserveFixedDecimals) fracPart else fracPart.trimEnd('0')
        return if (finalFrac.isEmpty()) "$sign$intPart" else "$sign$intPart.$finalFrac"
    }

    private fun normalizeText(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text.lowercase()) {
            sb.append(
                when (ch) {
                    'á', 'à', 'ä', 'â' -> 'a'
                    'é', 'è', 'ë', 'ê' -> 'e'
                    'í', 'ì', 'ï', 'î' -> 'i'
                    'ó', 'ò', 'ö', 'ô' -> 'o'
                    'ú', 'ù', 'ü', 'û' -> 'u'
                    'ñ' -> 'n'
                    else -> ch
                }
            )
        }
        return sb.toString().replace(Regex("""\s+"""), " ").trim()
    }
}
