package com.example.ui.features.pdfstudio

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.pdfstudio.PdfAnnotationConfig
import com.example.core.pdfstudio.PdfDocumentRef
import com.example.core.pdfstudio.PdfExportResult
import com.example.core.pdfstudio.PdfPageItem
import com.example.core.pdfstudio.PdfStudioEngine
import com.example.core.pdfstudio.PdfStudioMode
import com.example.core.pdfstudio.SignaturePoint
import com.example.core.storage.formatByteSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class PdfStudioUiState(
    val mode: PdfStudioMode = PdfStudioMode.ORGANIZE_ROTATE,
    val activePdf: PdfDocumentRef? = null,
    val pages: List<PdfPageItem> = emptyList(),
    // Merge
    val mergeQueue: List<PdfDocumentRef> = emptyList(),
    // Split / Extract
    val pageRangeInput: String = "1",
    // Compress
    val compressQuality: Int = 62,
    val compressMaxEdge: Int = 1000,
    // Annotate & Sign
    val annotatePageNumber: Int = 1,
    val stampText: String = "APPROVED",
    val signatureStrokes: List<List<SignaturePoint>> = emptyList(),
    // Scan & Convert
    val textDocTitle: String = "Offline Document",
    val textDocBody: String = "",
    // Shared status
    val isBusy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val lastResult: PdfExportResult? = null,
)

class PdfStudioViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(PdfStudioUiState())
    val uiState: StateFlow<PdfStudioUiState> = _uiState.asStateFlow()

    fun selectMode(mode: PdfStudioMode) {
        _uiState.update { it.copy(mode = mode, errorMessage = null, statusMessage = null) }
    }

    fun loadPrimaryPdf(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, lastResult = null) }
            try {
                val (ref, pages) = PdfStudioEngine.inspectPdf(getApplication(), uri)
                _uiState.update {
                    it.copy(
                        activePdf = ref,
                        pages = pages,
                        pageRangeInput = if (ref.pageCount > 1) "1-${ref.pageCount}" else "1",
                        annotatePageNumber = 1,
                        isBusy = false,
                        statusMessage = "Loaded ${ref.displayName} (${ref.pageCount} pages · ${formatByteSize(ref.sizeBytes)}).",
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = e.message ?: "Failed to load PDF.") }
            }
        }
    }

    fun movePage(index: Int, delta: Int) {
        _uiState.update { state ->
            val list = state.pages.toMutableList()
            val target = index + delta
            if (index in list.indices && target in list.indices) {
                val item = list.removeAt(index)
                list.add(target, item)
            }
            state.copy(pages = list)
        }
    }

    fun rotatePage90(index: Int) {
        _uiState.update { state ->
            val list = state.pages.toMutableList()
            if (index in list.indices) {
                val item = list[index]
                list[index] = item.copy(rotationDegrees = (item.rotationDegrees + 90) % 360)
            }
            state.copy(pages = list)
        }
    }

    fun removePage(index: Int) {
        _uiState.update { state ->
            val list = state.pages.toMutableList()
            if (index in list.indices && list.size > 1) list.removeAt(index)
            state.copy(pages = list)
        }
    }

    fun exportOrganizedPdf() {
        val state = _uiState.value
        val pdf = state.activePdf ?: return
        runPdfExport(
            baseName = pdf.displayName.substringBeforeLast('.') + "_organized.pdf",
            originalBytes = pdf.sizeBytes,
        ) { outFile ->
            PdfStudioEngine.exportReorderedRotatedPdf(getApplication(), pdf.uri, state.pages, outFile)
        }
    }

    // --- Merge ---
    fun addPdfsToMerge(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val added = uris.mapNotNull { uri ->
                runCatching { PdfStudioEngine.inspectPdf(getApplication(), uri).first }.getOrNull()
            }
            _uiState.update {
                it.copy(
                    mergeQueue = it.mergeQueue + added,
                    isBusy = false,
                    statusMessage = "Added ${added.size} PDF(s) to merge queue.",
                )
            }
        }
    }

    fun removeMergePdf(index: Int) {
        _uiState.update { state ->
            val list = state.mergeQueue.toMutableList()
            if (index in list.indices) list.removeAt(index)
            state.copy(mergeQueue = list)
        }
    }

    fun executeMergePdfs() {
        val queue = _uiState.value.mergeQueue
        if (queue.size < 2) {
            _uiState.update { it.copy(errorMessage = "Add at least 2 PDFs to merge.") }
            return
        }
        runPdfExport(
            baseName = "clipper_merged_${queue.size}docs.pdf",
            originalBytes = queue.sumOf { it.sizeBytes },
        ) { outFile ->
            PdfStudioEngine.mergePdfs(getApplication(), queue.map { it.uri }, outFile)
        }
    }

    // --- Split ---
    fun updatePageRangeInput(value: String) = _uiState.update { it.copy(pageRangeInput = value) }

    fun executeSplitPdf() {
        val state = _uiState.value
        val pdf = state.activePdf ?: return
        val indices = PdfStudioEngine.parsePageRanges(state.pageRangeInput, pdf.pageCount)
        if (indices.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Invalid page range. Example: 1-3, 5") }
            return
        }
        runPdfExport(
            baseName = pdf.displayName.substringBeforeLast('.') + "_split.pdf",
            originalBytes = pdf.sizeBytes,
        ) { outFile ->
            PdfStudioEngine.splitPdf(getApplication(), pdf.uri, indices, outFile)
        }
    }

    // --- Compress ---
    fun setCompressQuality(q: Int) = _uiState.update { it.copy(compressQuality = q.coerceIn(30, 90)) }
    fun setCompressMaxEdge(px: Int) = _uiState.update { it.copy(compressMaxEdge = px.coerceIn(600, 1400)) }

    fun executeCompressPdf() {
        val state = _uiState.value
        val pdf = state.activePdf ?: return
        runPdfExport(
            baseName = pdf.displayName.substringBeforeLast('.') + "_compressed.pdf",
            originalBytes = pdf.sizeBytes,
        ) { outFile ->
            PdfStudioEngine.compressPdf(getApplication(), pdf.uri, state.compressMaxEdge, state.compressQuality, outFile)
        }
    }

    // --- Extract Images ---
    fun executeExtractImages() {
        val state = _uiState.value
        val pdf = state.activePdf ?: return
        val indices = PdfStudioEngine.parsePageRanges(state.pageRangeInput, pdf.pageCount)
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, lastResult = null) }
            try {
                val exported = PdfStudioEngine.extractPagesToGalleryImages(
                    context = getApplication(),
                    sourceUri = pdf.uri,
                    baseName = pdf.displayName.substringBeforeLast('.'),
                    zeroBasedIndices = indices,
                )
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = "Extracted $exported high-res PNG page image(s) to Gallery.",
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = e.message ?: "Image extraction failed.") }
            }
        }
    }

    // --- Annotate & Sign ---
    fun setAnnotatePageNumber(page: Int) = _uiState.update { it.copy(annotatePageNumber = page.coerceAtLeast(1)) }
    fun updateStampText(text: String) = _uiState.update { it.copy(stampText = text) }
    fun addSignatureStroke(stroke: List<SignaturePoint>) {
        if (stroke.size >= 2) {
            _uiState.update { it.copy(signatureStrokes = it.signatureStrokes + listOf(stroke)) }
        }
    }
    fun clearSignature() = _uiState.update { it.copy(signatureStrokes = emptyList()) }

    fun executeSignAndAnnotate() {
        val state = _uiState.value
        val pdf = state.activePdf ?: return
        val cfg = PdfAnnotationConfig(
            pageIndexZeroBased = (state.annotatePageNumber - 1).coerceIn(0, (pdf.pageCount - 1).coerceAtLeast(0)),
            stampText = state.stampText.trim(),
            signatureStrokes = state.signatureStrokes,
        )
        runPdfExport(
            baseName = pdf.displayName.substringBeforeLast('.') + "_signed.pdf",
            originalBytes = pdf.sizeBytes,
        ) { outFile ->
            PdfStudioEngine.burnAnnotationAndSignature(getApplication(), pdf.uri, cfg, outFile)
        }
    }

    // --- Scan & Convert ---
    fun updateTextDocTitle(v: String) = _uiState.update { it.copy(textDocTitle = v) }
    fun updateTextDocBody(v: String) = _uiState.update { it.copy(textDocBody = v) }

    fun convertImagesToPdf(uris: List<Uri>) {
        if (uris.isEmpty()) return
        runPdfExport(
            baseName = "clipper_scan_${uris.size}pages.pdf",
            originalBytes = 0L,
        ) { outFile ->
            PdfStudioEngine.convertImagesToPdf(getApplication(), uris, outFile)
        }
    }

    fun convertTextToPdf() {
        val state = _uiState.value
        if (state.textDocBody.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Enter document text to convert to PDF.") }
            return
        }
        val cleanTitle = state.textDocTitle.trim().ifEmpty { "clipper_document" }
        runPdfExport(
            baseName = cleanTitle.replace(Regex("[^a-zA-Z0-9_-]"), "_") + ".pdf",
            originalBytes = 0L,
        ) { outFile ->
            withContext(Dispatchers.IO) {
                PdfStudioEngine.convertTextToPdf(cleanTitle, state.textDocBody, outFile)
            }
        }
    }

    private fun runPdfExport(
        baseName: String,
        originalBytes: Long,
        work: suspend (File) -> Int,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null, lastResult = null, statusMessage = "Processing PDF offline...") }
            val ctx = getApplication<Application>()
            val tempFile = File(ctx.cacheDir, "pdf_out_${System.currentTimeMillis()}.pdf")
            try {
                val pages = work(tempFile)
                val outBytes = tempFile.length()
                val savedPath = PdfStudioEngine.savePdfToDocuments(ctx, tempFile, baseName)
                val reductionNote = if (originalBytes > 0L && outBytes < originalBytes) {
                    val pct = (((originalBytes - outBytes) * 100L) / originalBytes).toInt()
                    " • Saved $pct% (${formatByteSize(originalBytes)} → ${formatByteSize(outBytes)})"
                } else ""
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = "Saved $baseName ($pages pages)",
                        lastResult = PdfExportResult(
                            displayName = baseName,
                            savedLocation = savedPath,
                            pageCount = pages,
                            outputBytes = outBytes,
                            originalBytes = originalBytes,
                            detail = "$pages page(s) • ${formatByteSize(outBytes)}$reductionNote",
                        ),
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = e.message ?: "PDF operation failed.") }
            } finally {
                tempFile.delete()
            }
        }
    }
}
