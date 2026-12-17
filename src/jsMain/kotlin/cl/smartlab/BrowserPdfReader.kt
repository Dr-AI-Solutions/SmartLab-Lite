package cl.smartlab

import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.await
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Uint8Array
import org.w3c.dom.DragEvent
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLTextAreaElement
import org.w3c.dom.events.Event
import org.w3c.files.File
import org.w3c.files.FileList
import kotlin.js.Promise
import kotlin.math.abs

data class PdfExtractionResult(
    val fileName: String,
    val pageCount: Int,
    val totalPages: Int = pageCount,
    val text: String,
    val error: String? = null
)

internal data class PositionedTextItem(
    val text: String,
    val x: Double,
    val y: Double,
    val width: Double
)

/**
 * Lector de archivos PDF 100% en navegador mediante pdfjs-dist (v3.11.174).
 * Procesa todas las páginas (1..pdf.numPages) de forma estrictamente secuencial con await(),
 * ordenando los fragmentos por coordenadas (Y descendente, X ascendente) dentro de cada página.
 */
object BrowserPdfReader {

    private var workerConfigured = false

    private fun ensurePdfJs(): dynamic {
        val pdfjsLib = js("require('pdfjs-dist/legacy/build/pdf.js')")
        if (!workerConfigured) {
            val workerSrc = js("require('pdfjs-dist/legacy/build/pdf.worker.min.js')")
            pdfjsLib.GlobalWorkerOptions.workerSrc = workerSrc
            workerConfigured = true
        }
        return pdfjsLib
    }

    /**
     * Procesa todos los N archivos PDF de la selección de forma independiente sin detenerse en el primero.
     */
    suspend fun extractTextFromFiles(files: List<File>): List<PdfExtractionResult> {
        val pdfFiles = files.filter {
            it.name.endsWith(".pdf", ignoreCase = true) || it.type == "application/pdf"
        }
        val results = ArrayList<PdfExtractionResult>(pdfFiles.size)
        for (file in pdfFiles) {
            val res = try {
                extractTextFromFile(file)
            } catch (t: Throwable) {
                PdfExtractionResult(
                    fileName = file.name,
                    pageCount = 0,
                    totalPages = 0,
                    text = "",
                    error = t.message ?: "Error al leer PDF"
                )
            }
            results.add(res)
        }
        return results
    }

    suspend fun extractTextFromFile(file: File): PdfExtractionResult {
        val pdfjsLib = ensurePdfJs()
        val arrayBuffer = file.asDynamic().arrayBuffer()
            .unsafeCast<Promise<ArrayBuffer>>()
            .await()
        val uint8Data = Uint8Array(arrayBuffer)

        val loadingParams = js("({})")
        loadingParams.data = uint8Data
        loadingParams.useSystemFonts = true

        val loadingTask = pdfjsLib.getDocument(loadingParams)
        val pdfDoc = loadingTask.promise.unsafeCast<Promise<dynamic>>().await()

        try {
            val totalPages = ((pdfDoc.numPages as? Number)?.toInt()
                ?: pdfDoc.numPages.unsafeCast<Int>()).coerceAtLeast(0)

            val pageTexts = ArrayList<String>(totalPages)
            var pagesRead = 0

            for (pageNum in 1..totalPages) {
                val page = pdfDoc.getPage(pageNum).unsafeCast<Promise<dynamic>>().await()
                try {
                    val textContent = page.getTextContent().unsafeCast<Promise<dynamic>>().await()
                    val rawItems = textContent.items.unsafeCast<Array<dynamic>>()

                    val positioned = ArrayList<PositionedTextItem>(rawItems.size)
                    for (item in rawItems) {
                        val str = (item.str as? String) ?: continue
                        if (str.isBlank()) continue
                        val transform = item.transform ?: continue
                        val x = (transform[4] as? Number)?.toDouble() ?: continue
                        val y = (transform[5] as? Number)?.toDouble() ?: continue
                        val width = (item.width as? Number)?.toDouble() ?: 0.0
                        positioned.add(PositionedTextItem(text = str, x = x, y = y, width = width))
                    }

                    val pageText = reconstructTabularLines(positioned)
                    pagesRead++
                    if (pageNum > 1) {
                        pageTexts.add("--- PAGINA $pageNum ---\n$pageText")
                    } else {
                        pageTexts.add(pageText)
                    }
                } finally {
                    try {
                        page.cleanup()
                    } catch (_: Throwable) {
                    }
                }
            }

            val combinedText = pageTexts
                .filter { it.isNotBlank() }
                .joinToString("\n")

            return PdfExtractionResult(
                fileName = file.name,
                pageCount = pagesRead,
                totalPages = totalPages,
                text = combinedText
            )
        } finally {
            try {
                pdfDoc.destroy()
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Reconstruye filas ordenando primero por coordenada Y descendente (arriba hacia abajo)
     * con tolerancia de ~3.5px para desalineaciones leves de la misma fila, y luego por X ascendente.
     */
    internal fun reconstructTabularLines(items: List<PositionedTextItem>): String {
        if (items.isEmpty()) return ""

        val sortedByY = items.sortedWith(
            Comparator { a, b ->
                val yDiff = b.y.compareTo(a.y)
                if (yDiff != 0) yDiff else a.x.compareTo(b.x)
            }
        )

        val rows = ArrayList<MutableList<PositionedTextItem>>()
        val yTolerance = 3.5

        for (item in sortedByY) {
            val lastRow = rows.lastOrNull()
            if (lastRow != null && abs(lastRow[0].y - item.y) <= yTolerance) {
                lastRow.add(item)
            } else {
                rows.add(mutableListOf(item))
            }
        }

        val lines = ArrayList<String>(rows.size)
        var prevRowY = Double.NaN
        for (row in rows) {
            row.sortBy { it.x }
            if (!prevRowY.isNaN() && (prevRowY - row[0].y) > 26.0 && lines.isNotEmpty()) {
                lines.add("")
            }
            val lineBuilder = StringBuilder()
            var prevEndX = Double.NaN
            for (item in row) {
                val clean = item.text.trim()
                if (clean.isEmpty()) continue
                if (lineBuilder.isEmpty()) {
                    lineBuilder.append(clean)
                } else {
                    val gap = item.x - prevEndX
                    val currentStr = lineBuilder.toString()
                    val endsWithIsolatedSign = (currentStr == "+" || currentStr == "-" ||
                        currentStr.endsWith(" +") || currentStr.endsWith(" -")) &&
                        clean[0].isDigit()
                    when {
                        endsWithIsolatedSign && gap <= 6.0 -> lineBuilder.append(clean)
                        gap > 14.0 -> lineBuilder.append("  ").append(clean)
                        gap > 2.0 -> lineBuilder.append(' ').append(clean)
                        else -> lineBuilder.append(clean)
                    }
                }
                prevEndX = item.x + item.width
            }
            val line = lineBuilder.toString().trim()
            if (line.isNotEmpty()) {
                lines.add(line)
                prevRowY = row[0].y
            }
        }

        return lines.joinToString("\n")
    }

    fun openPdfFilePicker(onFilesSelected: (List<File>) -> Unit) {
        val input = document.createElement("input") as HTMLInputElement
        input.type = "file"
        input.multiple = true
        input.accept = ".pdf,application/pdf"
        input.style.display = "none"

        input.onchange = {
            // Copiar inmediatamente todos los File antes de limpiar/remover el input
            val selected = fileListToList(input.files)
            input.value = ""
            input.remove()
            if (selected.isNotEmpty()) {
                onFilesSelected(selected)
            }
        }

        document.body?.appendChild(input)
        input.click()
    }

    fun registerWindowDragAndDrop(
        onDragStateChange: (Boolean) -> Unit,
        onFilesDropped: (List<File>) -> Unit
    ): () -> Unit {
        var dragDepth = 0

        val onDragEnter: (Event) -> Unit = { event ->
            event.preventDefault()
            dragDepth++
            if (dragDepth == 1) {
                onDragStateChange(true)
            }
        }

        val onDragOver: (Event) -> Unit = { event ->
            event.preventDefault()
            (event as? DragEvent)?.dataTransfer?.dropEffect = "copy"
        }

        val onDragLeave: (Event) -> Unit = { event ->
            event.preventDefault()
            dragDepth = (dragDepth - 1).coerceAtLeast(0)
            if (dragDepth == 0) {
                onDragStateChange(false)
            }
        }

        val onDrop: (Event) -> Unit = { event ->
            event.preventDefault()
            dragDepth = 0
            onDragStateChange(false)
            val files = fileListToList((event as? DragEvent)?.dataTransfer?.files)
            if (files.isNotEmpty()) {
                onFilesDropped(files)
            }
        }

        window.addEventListener("dragenter", onDragEnter)
        window.addEventListener("dragover", onDragOver)
        window.addEventListener("dragleave", onDragLeave)
        window.addEventListener("drop", onDrop)

        return {
            window.removeEventListener("dragenter", onDragEnter)
            window.removeEventListener("dragover", onDragOver)
            window.removeEventListener("dragleave", onDragLeave)
            window.removeEventListener("drop", onDrop)
        }
    }

    fun copyToClipboard(text: String, onResult: (Boolean) -> Unit) {
        val clipboard = window.navigator.asDynamic().clipboard
        if (clipboard != null && clipboard.writeText != null) {
            val promise = clipboard.writeText(text).unsafeCast<Promise<Unit>>()
            promise.then(
                onFulfilled = { onResult(true) },
                onRejected = { onResult(fallbackCopyToClipboard(text)) }
            )
        } else {
            onResult(fallbackCopyToClipboard(text))
        }
    }

    private fun fallbackCopyToClipboard(text: String): Boolean {
        return try {
            val textarea = document.createElement("textarea") as HTMLTextAreaElement
            textarea.value = text
            textarea.style.position = "fixed"
            textarea.style.opacity = "0"
            document.body?.appendChild(textarea)
            textarea.select()
            val ok = document.execCommand("copy")
            textarea.remove()
            ok
        } catch (_: Throwable) {
            false
        }
    }

    private fun fileListToList(fileList: FileList?): List<File> {
        if (fileList == null) return emptyList()
        val result = ArrayList<File>(fileList.length)
        for (i in 0 until fileList.length) {
            fileList.item(i)?.let { result.add(it) }
        }
        return result
    }
}
