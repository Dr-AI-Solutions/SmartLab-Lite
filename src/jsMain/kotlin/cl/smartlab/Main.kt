package cl.smartlab

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.CanvasBasedWindow
import kotlinx.browser.window
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.skiko.wasm.onWasmReady
import org.w3c.files.File

data class LabBatch(
    val id: Long,
    val sourceName: String,
    val pageCount: Int,
    val totalPages: Int = pageCount,
    val rawText: String,
    val examDate: String,
    val examTime: String,
    val selected: Boolean = true,
    val isPdf: Boolean = true
)

private val SmartLabColorScheme = lightColorScheme(
    primary = Color(0xFF0F5C6E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6EEF3),
    onPrimaryContainer = Color(0xFF093642),
    secondary = Color(0xFF2563EB),
    onSecondary = Color.White,
    background = Color(0xFFF6F8FA),
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1)
)

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    onWasmReady {
        CanvasBasedWindow(canvasElementId = "ComposeTarget", title = "SmartLab Lite") {
            MaterialTheme(colorScheme = SmartLabColorScheme) {
                SmartLabLiteApp()
            }
        }
    }
}

@Composable
fun SmartLabLiteApp() {
    val scope = rememberCoroutineScope()

    var nextBatchId by remember { mutableStateOf(1L) }
    var batches by remember { mutableStateOf<List<LabBatch>>(emptyList()) }
    var editingBatchId by remember { mutableStateOf<Long?>(null) }
    var inspectingBatchId by remember { mutableStateOf<Long?>(null) }
    var pastedText by remember { mutableStateOf("") }

    var isDraggingOver by remember { mutableStateOf(false) }
    var isReadingPdfs by remember { mutableStateOf(false) }
    var pdfError by remember { mutableStateOf<String?>(null) }

    var selectedFormat by remember { mutableStateOf(OutputFormat.COMPACT) }
    var compactSeparator by remember { mutableStateOf(CompactSeparator.COMMA) }
    var includeUnits by remember { mutableStateOf(true) }
    var onlyAltered by remember { mutableStateOf(false) }

    var editableOutput by remember { mutableStateOf("") }
    var manuallyEdited by remember { mutableStateOf(false) }
    var copiedFeedback by remember { mutableStateOf(false) }

    val generatedOutput = remember(batches, pastedText, selectedFormat, compactSeparator, includeUnits, onlyAltered) {
        val activeInputs = buildList {
            batches.filter { it.selected && it.rawText.isNotBlank() }.forEach { batch ->
                add(
                    LabBatchInput(
                        sourceName = batch.sourceName,
                        rawText = batch.rawText,
                        overrideDate = batch.examDate.trim().takeIf { it.isNotEmpty() },
                        overrideTime = batch.examTime.trim().takeIf { it.isNotEmpty() }
                    )
                )
            }
            if (pastedText.isNotBlank()) {
                add(LabBatchInput(sourceName = "Texto pegado", rawText = pastedText))
            }
        }
        if (activeInputs.isEmpty()) {
            ""
        } else {
            SmartLabFormatter.formatBatches(
                batches = activeInputs,
                options = FormatOptions(
                    format = selectedFormat,
                    includeUnits = includeUnits,
                    onlyAltered = onlyAltered,
                    compactSeparator = compactSeparator
                )
            )
        }
    }

    LaunchedEffect(generatedOutput) {
        editableOutput = generatedOutput
        manuallyEdited = false
    }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(2200)
            copiedFeedback = false
        }
    }

    fun handleIncomingFiles(files: List<File>) {
        val pdfs = files.filter {
            it.name.endsWith(".pdf", ignoreCase = true) || it.type == "application/pdf"
        }
        if (pdfs.isEmpty()) {
            pdfError = "Solo se admiten archivos PDF (.pdf)."
            return
        }
        pdfError = null
        isReadingPdfs = true
        scope.launch {
            try {
                val extracted = BrowserPdfReader.extractTextFromFiles(pdfs)
                val errors = mutableListOf<String>()
                var currentId = nextBatchId
                val newBatches = mutableListOf<LabBatch>()

                for (item in extracted) {
                    if (item.error != null) {
                        errors.add("${item.fileName}: ${item.error}")
                    } else {
                        val (date, time) = SmartLabFormatter.extractBatchMetadata(item.text)
                        newBatches.add(
                            LabBatch(
                                id = currentId++,
                                sourceName = item.fileName,
                                pageCount = item.pageCount,
                                totalPages = item.totalPages,
                                rawText = item.text,
                                examDate = date,
                                examTime = time,
                                selected = true,
                                isPdf = true
                            )
                        )
                    }
                }
                nextBatchId = currentId
                if (newBatches.isNotEmpty()) {
                    batches = batches + newBatches
                }
                if (errors.isNotEmpty()) {
                    pdfError = errors.joinToString(" · ")
                }
            } catch (t: Throwable) {
                pdfError = "Error al leer PDFs: ${t.message ?: "archivo inválido"}"
            } finally {
                isReadingPdfs = false
            }
        }
    }

    fun clearAllInputs() {
        batches = emptyList()
        editingBatchId = null
        inspectingBatchId = null
        pastedText = ""
        pdfError = null
        editableOutput = ""
        manuallyEdited = false
        copiedFeedback = false
    }

    fun addPastedTextAsBatch() {
        val trimmed = pastedText.trim()
        if (trimmed.isEmpty()) return
        val (date, time) = SmartLabFormatter.extractBatchMetadata(trimmed)
        val newBatch = LabBatch(
            id = nextBatchId++,
            sourceName = "Lote manual #${batches.size + 1}",
            pageCount = 1,
            totalPages = 1,
            rawText = trimmed,
            examDate = date,
            examTime = time,
            selected = true,
            isPdf = false
        )
        batches = batches + newBatch
        pastedText = ""
    }

    DisposableEffect(Unit) {
        val unregister = BrowserPdfReader.registerWindowDragAndDrop(
            onDragStateChange = { dragging -> isDraggingOver = dragging },
            onFilesDropped = { files -> handleIncomingFiles(files) }
        )
        onDispose { unregister() }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            HeaderSection()

            Spacer(modifier = Modifier.height(14.dp))

            BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                val isWide = maxWidth >= 860.dp
                if (isWide) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        InputPanel(
                            modifier = Modifier.weight(0.50f).fillMaxHeight(),
                            batches = batches,
                            editingBatchId = editingBatchId,
                            inspectingBatchId = inspectingBatchId,
                            pastedText = pastedText,
                            isDraggingOver = isDraggingOver,
                            isReadingPdfs = isReadingPdfs,
                            pdfError = pdfError,
                            onSelectPdfs = {
                                BrowserPdfReader.openPdfFilePicker { files -> handleIncomingFiles(files) }
                            },
                            onToggleBatch = { id, checked ->
                                batches = batches.map { if (it.id == id) it.copy(selected = checked) else it }
                            },
                            onToggleEditBatch = { id ->
                                editingBatchId = if (editingBatchId == id) null else id
                            },
                            onToggleInspectBatch = { id ->
                                inspectingBatchId = if (inspectingBatchId == id) null else id
                            },
                            onUpdateBatch = { updated ->
                                batches = batches.map { if (it.id == updated.id) updated else it }
                            },
                            onDeleteBatch = { id ->
                                batches = batches.filterNot { it.id == id }
                                if (editingBatchId == id) editingBatchId = null
                                if (inspectingBatchId == id) inspectingBatchId = null
                                if (batches.isEmpty() && pastedText.isBlank()) {
                                    editableOutput = ""
                                    manuallyEdited = false
                                }
                            },
                            onClearAll = { clearAllInputs() },
                            onPastedTextChange = {
                                pastedText = it
                                if (it.isBlank() && batches.none { b -> b.selected }) {
                                    editableOutput = ""
                                    manuallyEdited = false
                                }
                            },
                            onAddPastedAsBatch = { addPastedTextAsBatch() }
                        )

                        OutputPanel(
                            modifier = Modifier.weight(0.50f).fillMaxHeight(),
                            selectedFormat = selectedFormat,
                            compactSeparator = compactSeparator,
                            includeUnits = includeUnits,
                            onlyAltered = onlyAltered,
                            editableOutput = editableOutput,
                            manuallyEdited = manuallyEdited,
                            copiedFeedback = copiedFeedback,
                            onFormatChange = { selectedFormat = it },
                            onSeparatorChange = { compactSeparator = it },
                            onIncludeUnitsChange = { includeUnits = it },
                            onOnlyAlteredChange = { onlyAltered = it },
                            onOutputChange = {
                                editableOutput = it
                                manuallyEdited = (it != generatedOutput)
                            },
                            onResetOutput = {
                                editableOutput = generatedOutput
                                manuallyEdited = false
                            },
                            onCopy = {
                                if (editableOutput.isNotBlank()) {
                                    BrowserPdfReader.copyToClipboard(editableOutput) { ok ->
                                        if (ok) copiedFeedback = true
                                    }
                                }
                            }
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        InputPanel(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 420.dp, max = 640.dp),
                            batches = batches,
                            editingBatchId = editingBatchId,
                            inspectingBatchId = inspectingBatchId,
                            pastedText = pastedText,
                            isDraggingOver = isDraggingOver,
                            isReadingPdfs = isReadingPdfs,
                            pdfError = pdfError,
                            onSelectPdfs = {
                                BrowserPdfReader.openPdfFilePicker { files -> handleIncomingFiles(files) }
                            },
                            onToggleBatch = { id, checked ->
                                batches = batches.map { if (it.id == id) it.copy(selected = checked) else it }
                            },
                            onToggleEditBatch = { id ->
                                editingBatchId = if (editingBatchId == id) null else id
                            },
                            onToggleInspectBatch = { id ->
                                inspectingBatchId = if (inspectingBatchId == id) null else id
                            },
                            onUpdateBatch = { updated ->
                                batches = batches.map { if (it.id == updated.id) updated else it }
                            },
                            onDeleteBatch = { id ->
                                batches = batches.filterNot { it.id == id }
                                if (editingBatchId == id) editingBatchId = null
                                if (inspectingBatchId == id) inspectingBatchId = null
                                if (batches.isEmpty() && pastedText.isBlank()) {
                                    editableOutput = ""
                                    manuallyEdited = false
                                }
                            },
                            onClearAll = { clearAllInputs() },
                            onPastedTextChange = {
                                pastedText = it
                                if (it.isBlank() && batches.none { b -> b.selected }) {
                                    editableOutput = ""
                                    manuallyEdited = false
                                }
                            },
                            onAddPastedAsBatch = { addPastedTextAsBatch() }
                        )

                        OutputPanel(
                            modifier = Modifier.fillMaxWidth().height(480.dp),
                            selectedFormat = selectedFormat,
                            compactSeparator = compactSeparator,
                            includeUnits = includeUnits,
                            onlyAltered = onlyAltered,
                            editableOutput = editableOutput,
                            manuallyEdited = manuallyEdited,
                            copiedFeedback = copiedFeedback,
                            onFormatChange = { selectedFormat = it },
                            onSeparatorChange = { compactSeparator = it },
                            onIncludeUnitsChange = { includeUnits = it },
                            onOnlyAlteredChange = { onlyAltered = it },
                            onOutputChange = {
                                editableOutput = it
                                manuallyEdited = (it != generatedOutput)
                            },
                            onResetOutput = {
                                editableOutput = generatedOutput
                                manuallyEdited = false
                            },
                            onCopy = {
                                if (editableOutput.isNotBlank()) {
                                    BrowserPdfReader.copyToClipboard(editableOutput) { ok ->
                                        if (ok) copiedFeedback = true
                                    }
                                }
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            FooterSection()
        }
    }
}

@Composable
private fun HeaderSection() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "SmartLab Lite",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "100% Client-Side",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.SemiBold
                        )
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Formateador clínico local de exámenes · Procesamiento 100% en tu navegador, ningún dato sale de tu equipo",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}

@Composable
private fun InputPanel(
    modifier: Modifier,
    batches: List<LabBatch>,
    editingBatchId: Long?,
    inspectingBatchId: Long?,
    pastedText: String,
    isDraggingOver: Boolean,
    isReadingPdfs: Boolean,
    pdfError: String?,
    onSelectPdfs: () -> Unit,
    onToggleBatch: (Long, Boolean) -> Unit,
    onToggleEditBatch: (Long) -> Unit,
    onToggleInspectBatch: (Long) -> Unit,
    onUpdateBatch: (LabBatch) -> Unit,
    onDeleteBatch: (Long) -> Unit,
    onClearAll: () -> Unit,
    onPastedTextChange: (String) -> Unit,
    onAddPastedAsBatch: () -> Unit
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "1. Entrada de Exámenes (${batches.size} lotes)",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                if (batches.isNotEmpty() || pastedText.isNotEmpty() || pdfError != null) {
                    TextButton(
                        onClick = onClearAll,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("Limpiar todo", fontSize = 12.sp)
                    }
                }
            }

            // Zona de Drag & Drop / selección múltiple de PDFs
            val dropBorderColor = if (isDraggingOver) MaterialTheme.colorScheme.primary else Color(0xFF94A3B8)
            val dropBg = if (isDraggingOver) Color(0xFFEAF6F9) else Color(0xFFF8FAFC)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(dropBg)
                    .border(
                        width = if (isDraggingOver) 2.dp else 1.dp,
                        color = dropBorderColor,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable { onSelectPdfs() }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = if (isDraggingOver) {
                            "Suelta los archivos PDF aquí"
                        } else {
                            "Arrastra uno o múltiples PDFs aquí, o haz clic para seleccionar"
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Procesa todos los archivos como lotes independientes en tu navegador",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        textAlign = TextAlign.Center
                    )
                    OutlinedButton(
                        onClick = onSelectPdfs,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 5.dp)
                    ) {
                        Text("Seleccionar PDFs", fontSize = 13.sp)
                    }
                }
            }

            if (isReadingPdfs) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (pdfError != null) {
                Text(
                    text = pdfError,
                    style = MaterialTheme.typography.bodySmall.copy(color = Color(0xFFB91C1C))
                )
            }

            // Lista de lotes independientes con Checkbox y edición individual
            if (batches.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    batches.forEach { batch ->
                        BatchCard(
                            batch = batch,
                            isEditing = editingBatchId == batch.id,
                            isInspectingRaw = inspectingBatchId == batch.id,
                            onToggle = { checked -> onToggleBatch(batch.id, checked) },
                            onToggleEdit = { onToggleEditBatch(batch.id) },
                            onToggleInspectRaw = { onToggleInspectBatch(batch.id) },
                            onUpdate = onUpdateBatch,
                            onDelete = { onDeleteBatch(batch.id) }
                        )
                    }
                }
            }

            // Cuadro de pegado rápido de texto
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Cuadro de pegado rápido",
                    style = MaterialTheme.typography.labelLarge.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium
                    )
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (pastedText.isNotBlank()) {
                        TextButton(
                            onClick = onAddPastedAsBatch,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("+ Guardar como lote", fontSize = 12.sp)
                        }
                        TextButton(
                            onClick = { onPastedTextChange("") },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Limpiar texto", fontSize = 12.sp)
                        }
                    }
                }
            }

            OutlinedTextField(
                value = pastedText,
                onValueChange = onPastedTextChange,
                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 260.dp),
                placeholder = {
                    Text(
                        "Pega aquí el texto de exámenes para formatear al instante (o súbelos como PDF arriba)...",
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 18.sp
                ),
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color(0xFFCBD5E1)
                )
            )
        }
    }
}

@Composable
private fun BatchCard(
    batch: LabBatch,
    isEditing: Boolean,
    isInspectingRaw: Boolean,
    onToggle: (Boolean) -> Unit,
    onToggleEdit: () -> Unit,
    onToggleInspectRaw: () -> Unit,
    onUpdate: (LabBatch) -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (batch.selected) Color(0xFFF8FAFC) else Color(0xFFF1F5F9),
        border = BorderStroke(
            width = 1.dp,
            color = if (isEditing || isInspectingRaw) MaterialTheme.colorScheme.primary else Color(0xFFE2E8F0)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = batch.selected,
                    onCheckedChange = onToggle
                )
                Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(
                        text = batch.sourceName,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val dateLabel = listOf(batch.examDate, batch.examTime)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                        .ifEmpty { "Sin fecha detectada" }
                    val pagesLabel = when {
                        !batch.isPdf -> "Lote manual"
                        batch.pageCount == batch.totalPages ->
                            "${batch.pageCount} ${if (batch.pageCount == 1) "página leída" else "páginas leídas"}"
                        else -> "${batch.pageCount}/${batch.totalPages} páginas leídas"
                    }
                    Text(
                        text = "$dateLabel · $pagesLabel",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
                TextButton(
                    onClick = onToggleEdit,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(if (isEditing) "Listo" else "Editar", fontSize = 12.sp)
                }
                TextButton(
                    onClick = onDelete,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text("×", fontSize = 16.sp, color = Color(0xFFB91C1C))
                }
            }

            // Enlace discreto para auditar el texto crudo extraído de todas las páginas
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp),
                horizontalArrangement = Arrangement.Start
            ) {
                TextButton(
                    onClick = onToggleInspectRaw,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(26.dp)
                ) {
                    Text(
                        text = if (isInspectingRaw) {
                            "Ocultar texto leído del PDF"
                        } else {
                            "Ver texto leído del PDF"
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (isInspectingRaw) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Texto crudo extraído (${batch.pageCount} ${if (batch.pageCount == 1) "página" else "páginas"} · ${batch.rawText.length} caracteres):",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                OutlinedTextField(
                    value = batch.rawText.ifBlank { "(Sin texto extraído)" },
                    onValueChange = {},
                    readOnly = true,
                    modifier = Modifier.fillMaxWidth().height(170.dp),
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFFCBD5E1),
                        unfocusedBorderColor = Color(0xFFE2E8F0)
                    )
                )
            }

            if (isEditing) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = batch.examDate,
                        onValueChange = { onUpdate(batch.copy(examDate = it)) },
                        label = { Text("Fecha (dd/MM/aaaa)", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        textStyle = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = batch.examTime,
                        onValueChange = { onUpdate(batch.copy(examTime = it)) },
                        label = { Text("Hora (HH:mm)", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(0.7f),
                        textStyle = MaterialTheme.typography.bodySmall
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = batch.rawText,
                    onValueChange = { onUpdate(batch.copy(rawText = it)) },
                    label = { Text("Contenido / valores del lote", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth().height(150.dp),
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 16.sp
                    )
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun OutputPanel(
    modifier: Modifier,
    selectedFormat: OutputFormat,
    compactSeparator: CompactSeparator,
    includeUnits: Boolean,
    onlyAltered: Boolean,
    editableOutput: String,
    manuallyEdited: Boolean,
    copiedFeedback: Boolean,
    onFormatChange: (OutputFormat) -> Unit,
    onSeparatorChange: (CompactSeparator) -> Unit,
    onIncludeUnitsChange: (Boolean) -> Unit,
    onOnlyAlteredChange: (Boolean) -> Unit,
    onOutputChange: (String) -> Unit,
    onResetOutput: () -> Unit,
    onCopy: () -> Unit
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0))
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "2. Resultado Formateado",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                if (manuallyEdited) {
                    TextButton(
                        onClick = onResetOutput,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text("Restablecer formato", fontSize = 12.sp)
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutputFormat.entries.forEach { format ->
                    FilterChip(
                        selected = selectedFormat == format,
                        onClick = { onFormatChange(format) },
                        label = {
                            Text(
                                text = format.label,
                                fontWeight = if (selectedFormat == format) FontWeight.SemiBold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
            }

            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { onIncludeUnitsChange(!includeUnits) }
                ) {
                    Switch(
                        checked = includeUnits,
                        onCheckedChange = onIncludeUnitsChange
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Incluir unidades", style = MaterialTheme.typography.bodySmall)
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { onOnlyAlteredChange(!onlyAltered) }
                ) {
                    Switch(
                        checked = onlyAltered,
                        onCheckedChange = onOnlyAlteredChange
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Solo alterados", style = MaterialTheme.typography.bodySmall)
                }

                if (selectedFormat == OutputFormat.COMPACT) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Separador:",
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium
                            )
                        )
                        CompactSeparator.entries.forEach { sep ->
                            FilterChip(
                                selected = compactSeparator == sep,
                                onClick = { onSeparatorChange(sep) },
                                label = {
                                    Text(
                                        text = sep.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (compactSeparator == sep) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = editableOutput,
                onValueChange = onOutputChange,
                modifier = Modifier.fillMaxWidth().weight(1f),
                placeholder = {
                    Text(
                        "Carga uno o más PDFs o pega texto en el panel izquierdo para ver el resultado...",
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 20.sp
                ),
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color(0xFFCBD5E1)
                )
            )

            Button(
                onClick = onCopy,
                enabled = editableOutput.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (copiedFeedback) Color(0xFF15803D) else MaterialTheme.colorScheme.primary
                )
            ) {
                Text(
                    text = if (copiedFeedback) "Copiado al Portapapeles (OK)" else "Copiar al Portapapeles",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FooterSection() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HorizontalDivider(color = Color(0xFFE2E8F0))
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "Desarrollado por Australis HealthTech",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            Text(
                text = "·",
                style = MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.outline
                )
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Correo:",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
                Text(
                    text = "australis.healthtech@gmail.com",
                    modifier = Modifier.clickable {
                        window.open(
                            "mailto:australis.healthtech@gmail.com?subject=Contacto%20desde%20SmartLab%20Lite",
                            "_blank"
                        )
                    },
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                        textDecoration = TextDecoration.Underline
                    )
                )
            }
            Text(
                text = "·",
                style = MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.outline
                )
            )
            Text(
                text = "LinkedIn",
                modifier = Modifier.clickable {
                    window.open("https://www.linkedin.com/company/australisht/", "_blank")
                },
                style = MaterialTheme.typography.labelSmall.copy(
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                    textDecoration = TextDecoration.Underline
                )
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "SmartLab Lite · Procesamiento 100% local en tu navegador · Licencia PolyForm Noncommercial 1.0.0",
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelSmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
    }
}
