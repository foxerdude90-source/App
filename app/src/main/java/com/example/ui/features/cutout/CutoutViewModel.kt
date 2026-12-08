package com.example.ui.features.cutout

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.cutout.BackgroundRemovalEngine
import com.example.core.cutout.CutoutAspectRatio
import com.example.core.cutout.CutoutBackdropCategory
import com.example.core.cutout.CutoutBackgroundStyle
import com.example.core.cutout.CutoutCanvasComposer
import com.example.core.cutout.CutoutExportConfig
import com.example.core.cutout.CutoutExportFormat
import com.example.core.cutout.CutoutFitMode
import com.example.core.cutout.CutoutResolutionPreset
import com.example.core.cutout.DetectedSubjectItem
import com.example.core.cutout.LassoMode
import com.example.core.cutout.NormalizedPoint
import com.example.core.cutout.SubjectSegmentationEngine
import com.example.core.media.ImageCompressorEngine
import com.example.core.media.MediaStoreSaver
import com.example.core.media.SaveCategory
import com.example.core.media.SavedMediaResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

enum class CutoutTool(val label: String) {
    LASSO("Lasso"),
    MAGIC_WAND("Magic Wand"),
    ERASE_BRUSH("Erase"),
    RESTORE_BRUSH("Restore"),
}

data class CutoutUiState(
    val sourceBitmap: Bitmap? = null,
    val previewBitmap: Bitmap? = null,
    val activeTool: CutoutTool = CutoutTool.LASSO,
    val lassoMode: LassoMode = LassoMode.KEEP_INSIDE,
    val backgroundStyle: CutoutBackgroundStyle = CutoutBackgroundStyle.TRANSPARENT,
    val backdropCategory: CutoutBackdropCategory = CutoutBackdropCategory.ALL,
    val exportConfig: CutoutExportConfig = CutoutExportConfig(),
    val customWidthInput: String = "1080",
    val customHeightInput: String = "1080",
    val customHexInput: String = "#6366F1",
    val hasCustomBackdropPhoto: Boolean = false,
    val wandTolerance: Float = 28f,
    val objectSensitivity: Float = 26f,
    val brushSizeFraction: Float = 0.055f,
    val featherRadius: Int = 2,
    val decontaminateEdges: Boolean = true,
    val autoCropExport: Boolean = false,
    val detectedSubjects: List<DetectedSubjectItem> = emptyList(),
    val selectedSubjectId: Int? = null, // null = all subjects combined
    val activeEngineLabel: String? = null,
    val foregroundPercent: Float? = null,
    val showOriginalComparison: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isProcessing: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val savedResult: SavedMediaResult? = null,
) {
    val predictedOutputDimensions: Pair<Int, Int>
        get() {
            val w = sourceBitmap?.width ?: exportConfig.customWidthPx
            val h = sourceBitmap?.height ?: exportConfig.customHeightPx
            return CutoutCanvasComposer.computeOutputDimensions(w, h, exportConfig)
        }
}

class CutoutViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(CutoutUiState())
    val uiState: StateFlow<CutoutUiState> = _uiState.asStateFlow()

    private var sourcePixels: IntArray? = null
    private var currentMask: ByteArray? = null
    private var combinedDetectedMask: ByteArray? = null
    private var customBackdropBitmap: Bitmap? = null
    private val undoStack = ArrayDeque<ByteArray>()
    private val redoStack = ArrayDeque<ByteArray>()
    private var loadJob: Job? = null
    private var segmentJob: Job? = null
    private var recomposeJob: Job? = null

    companion object {
        private const val MAX_WORK_EDGE_PX = 1080
        private const val MAX_HISTORY = 14
    }

    fun loadImage(uri: Uri) {
        loadJob?.cancel()
        segmentJob?.cancel()
        recomposeJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isProcessing = true,
                    errorMessage = null,
                    savedResult = null,
                    detectedSubjects = emptyList(),
                    selectedSubjectId = null,
                    activeEngineLabel = null,
                    foregroundPercent = null,
                )
            }
            try {
                val bmp = withContext(Dispatchers.Default) {
                    ImageCompressorEngine.decodeSampledBitmap(getApplication(), uri, MAX_WORK_EDGE_PX)
                }
                val pixels = IntArray(bmp.width * bmp.height)
                bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                val fullMask = BackgroundRemovalEngine.createFullOpaqueMask(bmp.width, bmp.height)

                sourcePixels = pixels
                currentMask = fullMask
                combinedDetectedMask = null
                undoStack.clear()
                redoStack.clear()

                val curState = _uiState.value
                val nextConfig = curState.exportConfig.copy(
                    customWidthPx = bmp.width,
                    customHeightPx = bmp.height,
                )
                val preview = withContext(Dispatchers.Default) {
                    CutoutCanvasComposer.renderFramedCutout(
                        source = bmp,
                        cleanForegroundSource = bmp,
                        alphaMask = fullMask,
                        backgroundStyle = curState.backgroundStyle,
                        config = nextConfig,
                        customBackdropBitmap = customBackdropBitmap,
                        autoCropSubject = curState.autoCropExport,
                        maxPreviewEdge = MAX_WORK_EDGE_PX,
                    )
                }
                _uiState.update {
                    it.copy(
                        sourceBitmap = bmp,
                        previewBitmap = preview,
                        exportConfig = nextConfig,
                        customWidthInput = bmp.width.toString(),
                        customHeightInput = bmp.height.toString(),
                        canUndo = false,
                        canRedo = false,
                        isProcessing = false,
                        statusMessage = "Loaded ${bmp.width}×${bmp.height}px. Tap AI Subject Remover to isolate any foreground object.",
                    )
                }
            } catch (ce: CancellationException) {
                if (loadJob === kotlin.coroutines.coroutineContext[Job]) {
                    _uiState.update { it.copy(isProcessing = false) }
                }
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isProcessing = false, errorMessage = e.message ?: "Failed to decode image.")
                }
            }
        }
    }

    fun loadCustomBackdropPhoto(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, errorMessage = null) }
            try {
                val bgBmp = withContext(Dispatchers.Default) {
                    ImageCompressorEngine.decodeSampledBitmap(getApplication(), uri, 1440)
                }
                val old = customBackdropBitmap
                customBackdropBitmap = bgBmp
                if (old != null && old !== bgBmp && !old.isRecycled) old.recycle()
                _uiState.update {
                    it.copy(
                        backgroundStyle = CutoutBackgroundStyle.CUSTOM_PHOTO,
                        hasCustomBackdropPhoto = true,
                        isProcessing = false,
                        statusMessage = "Applied custom gallery photo backdrop (${bgBmp.width}×${bgBmp.height}px).",
                    )
                }
                recomposePreview()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isProcessing = false, errorMessage = e.message ?: "Could not load backdrop photo.")
                }
            }
        }
    }

    fun selectTool(tool: CutoutTool) {
        _uiState.update { it.copy(activeTool = tool) }
    }

    fun selectLassoMode(mode: LassoMode) {
        _uiState.update { it.copy(lassoMode = mode) }
    }

    fun setWandTolerance(tolerance: Float) {
        _uiState.update { it.copy(wandTolerance = tolerance) }
    }

    fun setObjectSensitivity(sensitivity: Float) {
        _uiState.update { it.copy(objectSensitivity = sensitivity) }
    }

    fun setBrushSize(fraction: Float) {
        _uiState.update { it.copy(brushSizeFraction = fraction.coerceIn(0.015f, 0.16f)) }
    }

    fun setFeatherRadius(radius: Int) {
        _uiState.update { it.copy(featherRadius = radius.coerceIn(0, 6)) }
    }

    fun toggleDecontaminateEdges() {
        _uiState.update { it.copy(decontaminateEdges = !it.decontaminateEdges) }
        recomposePreview()
    }

    fun toggleAutoCropExport() {
        _uiState.update { it.copy(autoCropExport = !it.autoCropExport) }
        recomposePreview()
    }

    fun toggleOriginalComparison() {
        _uiState.update { it.copy(showOriginalComparison = !it.showOriginalComparison) }
    }

    fun selectBackdropCategory(category: CutoutBackdropCategory) {
        _uiState.update { it.copy(backdropCategory = category) }
    }

    fun selectBackground(style: CutoutBackgroundStyle) {
        _uiState.update { it.copy(backgroundStyle = style) }
        recomposePreview()
    }

    fun updateCustomHexColor(hex: String) {
        val parsed = CutoutCanvasComposer.parseHexColor(hex)
        _uiState.update { state ->
            state.copy(
                customHexInput = hex,
                backgroundStyle = if (parsed != null) CutoutBackgroundStyle.CUSTOM_COLOR else state.backgroundStyle,
                exportConfig = if (parsed != null) {
                    state.exportConfig.copy(customColorArgb = parsed)
                } else {
                    state.exportConfig
                },
            )
        }
        if (parsed != null) recomposePreview()
    }

    fun setCustomColorSwatch(argb: Int) {
        _uiState.update { state ->
            state.copy(
                backgroundStyle = CutoutBackgroundStyle.CUSTOM_COLOR,
                customHexInput = CutoutCanvasComposer.formatHexColor(argb),
                exportConfig = state.exportConfig.copy(customColorArgb = argb),
            )
        }
        recomposePreview()
    }

    fun setBlurRadius(radius: Int) {
        _uiState.update { state ->
            state.copy(exportConfig = state.exportConfig.copy(blurRadius = radius.coerceIn(4, 30)))
        }
        if (_uiState.value.backgroundStyle == CutoutBackgroundStyle.BLURRED_ORIGINAL) {
            recomposePreview()
        }
    }

    fun selectAspectRatio(ratio: CutoutAspectRatio) {
        _uiState.update { state ->
            val nextRes = if (ratio == CutoutAspectRatio.CUSTOM_WH) {
                CutoutResolutionPreset.CUSTOM_PX
            } else if (state.exportConfig.resolutionPreset == CutoutResolutionPreset.CUSTOM_PX) {
                CutoutResolutionPreset.HD_1080
            } else {
                state.exportConfig.resolutionPreset
            }
            val nextConfig = state.exportConfig.copy(aspectRatio = ratio, resolutionPreset = nextRes)
            val srcW = state.sourceBitmap?.width ?: nextConfig.customWidthPx
            val srcH = state.sourceBitmap?.height ?: nextConfig.customHeightPx
            val (w, h) = CutoutCanvasComposer.computeOutputDimensions(srcW, srcH, nextConfig)
            state.copy(
                exportConfig = nextConfig.copy(customWidthPx = w, customHeightPx = h),
                customWidthInput = w.toString(),
                customHeightInput = h.toString(),
            )
        }
        recomposePreview()
    }

    fun selectResolutionPreset(preset: CutoutResolutionPreset) {
        _uiState.update { state ->
            val nextRatio = if (preset == CutoutResolutionPreset.CUSTOM_PX) {
                CutoutAspectRatio.CUSTOM_WH
            } else if (state.exportConfig.aspectRatio == CutoutAspectRatio.CUSTOM_WH) {
                CutoutAspectRatio.ORIGINAL
            } else {
                state.exportConfig.aspectRatio
            }
            val nextConfig = state.exportConfig.copy(resolutionPreset = preset, aspectRatio = nextRatio)
            val srcW = state.sourceBitmap?.width ?: nextConfig.customWidthPx
            val srcH = state.sourceBitmap?.height ?: nextConfig.customHeightPx
            val (w, h) = CutoutCanvasComposer.computeOutputDimensions(srcW, srcH, nextConfig)
            state.copy(
                exportConfig = nextConfig.copy(customWidthPx = w, customHeightPx = h),
                customWidthInput = w.toString(),
                customHeightInput = h.toString(),
            )
        }
        recomposePreview()
    }

    fun updateCustomWidth(raw: String) {
        val digits = raw.filter { it.isDigit() }.take(4)
        val parsed = digits.toIntOrNull()
        _uiState.update { state ->
            state.copy(
                customWidthInput = digits,
                exportConfig = if (parsed != null && parsed >= CutoutCanvasComposer.MIN_DIM_PX) {
                    state.exportConfig.copy(
                        aspectRatio = CutoutAspectRatio.CUSTOM_WH,
                        resolutionPreset = CutoutResolutionPreset.CUSTOM_PX,
                        customWidthPx = parsed.coerceIn(CutoutCanvasComposer.MIN_DIM_PX, CutoutCanvasComposer.MAX_DIM_PX),
                    )
                } else {
                    state.exportConfig
                },
            )
        }
        if (parsed != null && parsed >= CutoutCanvasComposer.MIN_DIM_PX) recomposePreview()
    }

    fun updateCustomHeight(raw: String) {
        val digits = raw.filter { it.isDigit() }.take(4)
        val parsed = digits.toIntOrNull()
        _uiState.update { state ->
            state.copy(
                customHeightInput = digits,
                exportConfig = if (parsed != null && parsed >= CutoutCanvasComposer.MIN_DIM_PX) {
                    state.exportConfig.copy(
                        aspectRatio = CutoutAspectRatio.CUSTOM_WH,
                        resolutionPreset = CutoutResolutionPreset.CUSTOM_PX,
                        customHeightPx = parsed.coerceIn(CutoutCanvasComposer.MIN_DIM_PX, CutoutCanvasComposer.MAX_DIM_PX),
                    )
                } else {
                    state.exportConfig
                },
            )
        }
        if (parsed != null && parsed >= CutoutCanvasComposer.MIN_DIM_PX) recomposePreview()
    }

    fun swapCustomDimensions() {
        _uiState.update { state ->
            val oldW = state.exportConfig.customWidthPx
            val oldH = state.exportConfig.customHeightPx
            state.copy(
                customWidthInput = oldH.toString(),
                customHeightInput = oldW.toString(),
                exportConfig = state.exportConfig.copy(
                    aspectRatio = CutoutAspectRatio.CUSTOM_WH,
                    resolutionPreset = CutoutResolutionPreset.CUSTOM_PX,
                    customWidthPx = oldH,
                    customHeightPx = oldW,
                ),
            )
        }
        recomposePreview()
    }

    fun selectFitMode(mode: CutoutFitMode) {
        _uiState.update { state ->
            state.copy(exportConfig = state.exportConfig.copy(fitMode = mode))
        }
        recomposePreview()
    }

    fun setPaddingFraction(fraction: Float) {
        _uiState.update { state ->
            state.copy(exportConfig = state.exportConfig.copy(paddingFraction = fraction.coerceIn(0f, 0.25f)))
        }
        recomposePreview()
    }

    fun selectExportFormat(format: CutoutExportFormat) {
        _uiState.update { state ->
            state.copy(exportConfig = state.exportConfig.copy(exportFormat = format))
        }
    }

    fun setExportQuality(quality: Int) {
        _uiState.update { state ->
            state.copy(exportConfig = state.exportConfig.copy(quality = quality.coerceIn(50, 100)))
        }
    }

    /**
     * Primary AI Subject Remover: uses Google ML Kit Subject Segmentation for ANY object/person/pet
     * with automatic anti-wipeout protection and offline Portrait + Edge-Barrier Saliency fallback.
     */
    fun runAiSubjectDetect() {
        val src = _uiState.value.sourceBitmap ?: return
        val sens = _uiState.value.objectSensitivity
        segmentJob?.cancel()
        segmentJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isProcessing = true,
                    statusMessage = "Detecting foreground subjects with ML Kit Subject AI...",
                    errorMessage = null,
                )
            }
            try {
                val res = SubjectSegmentationEngine.detectAnySubject(src, fallbackSensitivity = sens)
                combinedDetectedMask = res.combinedMask
                _uiState.update {
                    it.copy(
                        detectedSubjects = res.subjects,
                        selectedSubjectId = null,
                        activeEngineLabel = res.engineUsed,
                        foregroundPercent = res.foregroundPercent,
                    )
                }
                val pctStr = String.format(Locale.US, "%.1f%%", res.foregroundPercent)
                commitMask(
                    res.combinedMask,
                    "${res.engineUsed}: isolated ${res.subjects.size.coerceAtLeast(1)} subject(s) ($pctStr kept).",
                )
            } catch (ce: CancellationException) {
                if (segmentJob === kotlin.coroutines.coroutineContext[Job]) {
                    _uiState.update { it.copy(isProcessing = false) }
                }
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isProcessing = false, errorMessage = e.message ?: "Subject segmentation failed.")
                }
            }
        }
    }

    fun selectDetectedSubject(subjectId: Int?) {
        val maskToUse = if (subjectId == null) {
            combinedDetectedMask
        } else {
            _uiState.value.detectedSubjects.firstOrNull { it.id == subjectId }?.mask
        } ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(selectedSubjectId = subjectId, isProcessing = true) }
            val label = if (subjectId == null) "All detected subjects selected." else "Isolated Subject #$subjectId."
            commitMask(maskToUse.copyOf(), label)
        }
    }

    fun runAiPortraitDetect() {
        val src = _uiState.value.sourceBitmap ?: return
        segmentJob?.cancel()
        segmentJob = viewModelScope.launch {
            _uiState.update {
                it.copy(isProcessing = true, statusMessage = "Running bundled offline ML Portrait AI...", errorMessage = null)
            }
            try {
                val mask = BackgroundRemovalEngine.detectPortraitMask(src)
                val ratio = SubjectSegmentationEngine.computeForegroundRatio(mask)
                if (ratio < 0.015f) {
                    _uiState.update {
                        it.copy(
                            isProcessing = false,
                            errorMessage = "No human portrait found in this image. Use AI Subject instead to detect general objects.",
                        )
                    }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        activeEngineLabel = "ML Kit Portrait AI",
                        foregroundPercent = ratio * 100f,
                    )
                }
                commitMask(mask, "Offline Portrait AI mask applied (${String.format(Locale.US, "%.1f%%", ratio * 100f)} kept).")
            } catch (ce: CancellationException) {
                if (segmentJob === kotlin.coroutines.coroutineContext[Job]) {
                    _uiState.update { it.copy(isProcessing = false) }
                }
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isProcessing = false, errorMessage = e.message ?: "Portrait segmentation failed.")
                }
            }
        }
    }

    fun runSmartObjectDetect() {
        val src = _uiState.value.sourceBitmap ?: return
        val pixels = sourcePixels ?: return
        val sens = _uiState.value.objectSensitivity
        segmentJob?.cancel()
        segmentJob = viewModelScope.launch {
            _uiState.update {
                it.copy(isProcessing = true, statusMessage = "Running Edge-Barrier CIELAB object segmentation...", errorMessage = null)
            }
            try {
                val mask = withContext(Dispatchers.Default) {
                    SubjectSegmentationEngine.computeEdgeBarrierSalientMask(pixels, src.width, src.height, sens)
                }
                val pct = SubjectSegmentationEngine.computeForegroundRatio(mask) * 100f
                _uiState.update {
                    it.copy(
                        activeEngineLabel = "Edge-Barrier Saliency",
                        foregroundPercent = pct,
                    )
                }
                commitMask(mask, "Edge-Barrier cutout applied (ΔE = ${sens.toInt()}, ${String.format(Locale.US, "%.1f%%", pct)} kept).")
            } catch (ce: CancellationException) {
                if (segmentJob === kotlin.coroutines.coroutineContext[Job]) {
                    _uiState.update { it.copy(isProcessing = false) }
                }
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isProcessing = false, errorMessage = e.message ?: "Object detection failed.")
                }
            }
        }
    }

    fun adjustMaskEdge(deltaPx: Int) {
        val src = _uiState.value.sourceBitmap ?: return
        val mask = currentMask ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true) }
            val next = withContext(Dispatchers.Default) {
                SubjectSegmentationEngine.morphologicalAdjustMask(mask, src.width, src.height, deltaPx)
            }
            val label = if (deltaPx > 0) "Expanded mask edges by +${deltaPx}px." else "Shrank mask edges by ${deltaPx}px."
            commitMask(next, label)
        }
    }

    fun invertCurrentMask() {
        val mask = currentMask ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true) }
            val inverted = withContext(Dispatchers.Default) {
                SubjectSegmentationEngine.invertMask(mask)
            }
            commitMask(inverted, "Inverted foreground & background mask.")
        }
    }

    fun applyLasso(polygon: List<NormalizedPoint>) {
        val src = _uiState.value.sourceBitmap ?: return
        val mask = currentMask ?: return
        if (polygon.size < 3) return
        val mode = _uiState.value.lassoMode
        val feather = _uiState.value.featherRadius

        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, errorMessage = null) }
            val nextMask = withContext(Dispatchers.Default) {
                BackgroundRemovalEngine.applyLassoSelection(
                    currentMask = mask,
                    width = src.width,
                    height = src.height,
                    polygon = polygon,
                    mode = mode,
                    featherRadius = feather,
                )
            }
            val label = if (mode == LassoMode.KEEP_INSIDE) "Lasso kept inside region." else "Lasso removed selected region."
            commitMask(nextMask, label)
        }
    }

    fun applyMagicWandTap(point: NormalizedPoint) {
        val src = _uiState.value.sourceBitmap ?: return
        val pixels = sourcePixels ?: return
        val mask = currentMask ?: return
        val tolerance = _uiState.value.wandTolerance

        viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, errorMessage = null) }
            val nextMask = withContext(Dispatchers.Default) {
                BackgroundRemovalEngine.applyMagicWandFloodFill(
                    pixels = pixels,
                    currentMask = mask,
                    width = src.width,
                    height = src.height,
                    seedNormX = point.x,
                    seedNormY = point.y,
                    tolerance = tolerance,
                )
            }
            commitMask(nextMask, "Magic Wand removed matching color region.")
        }
    }

    fun applyBrushStroke(points: List<NormalizedPoint>) {
        val src = _uiState.value.sourceBitmap ?: return
        val mask = currentMask ?: return
        if (points.isEmpty()) return
        val isErase = _uiState.value.activeTool == CutoutTool.ERASE_BRUSH
        val radius = _uiState.value.brushSizeFraction

        viewModelScope.launch {
            val nextMask = withContext(Dispatchers.Default) {
                BackgroundRemovalEngine.applyBrushStroke(
                    currentMask = mask,
                    width = src.width,
                    height = src.height,
                    points = points,
                    radiusFraction = radius,
                    erase = isErase,
                )
            }
            commitMask(nextMask, if (isErase) "Brush erased area." else "Brush restored area.")
        }
    }

    fun resetMask() {
        val src = _uiState.value.sourceBitmap ?: return
        val full = BackgroundRemovalEngine.createFullOpaqueMask(src.width, src.height)
        viewModelScope.launch {
            _uiState.update { it.copy(selectedSubjectId = null, foregroundPercent = 100f) }
            commitMask(full, "Mask restored to original image.")
        }
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        currentMask?.let { redoStack.addLast(it.copyOf()) }
        currentMask = prev
        recomposePreview("Undid last mask edit.")
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        currentMask?.let { undoStack.addLast(it.copyOf()) }
        currentMask = next
        recomposePreview("Redid mask edit.")
    }

    fun exportPng() = exportCutout()

    fun exportCutout() {
        val src = _uiState.value.sourceBitmap ?: return
        val mask = currentMask ?: return
        val snapshot = _uiState.value
        val config = snapshot.exportConfig
        val fmt = config.exportFormat
        val context = getApplication<Application>()

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isProcessing = true,
                    errorMessage = null,
                    savedResult = null,
                    statusMessage = "Rendering full-resolution ${fmt.label}...",
                )
            }
            try {
                val saved = withContext(Dispatchers.IO) {
                    val cleanSource = if (snapshot.decontaminateEdges) {
                        SubjectSegmentationEngine.decontaminateEdgeColors(src, mask)
                    } else {
                        src
                    }
                    val rendered = CutoutCanvasComposer.renderFramedCutout(
                        source = src,
                        cleanForegroundSource = cleanSource,
                        alphaMask = mask,
                        backgroundStyle = snapshot.backgroundStyle,
                        config = config,
                        customBackdropBitmap = customBackdropBitmap,
                        autoCropSubject = snapshot.autoCropExport,
                        maxPreviewEdge = null,
                        flattenTransparencyToWhite = !fmt.supportsAlpha,
                    )
                    if (cleanSource !== src && !cleanSource.isRecycled) cleanSource.recycle()
                    val temp = CutoutCanvasComposer.encodeToTempFile(context, rendered, fmt, config.quality)
                    val outW = rendered.width
                    val outH = rendered.height
                    if (!rendered.isRecycled) rendered.recycle()

                    val saveCategory = if (fmt == CutoutExportFormat.PDF) SaveCategory.DOCUMENT else SaveCategory.IMAGE
                    val res = MediaStoreSaver.saveFileToGallery(
                        context = context,
                        sourceFile = temp,
                        displayName = "clipper_cutout_${outW}x${outH}_${System.currentTimeMillis()}.${fmt.extension}",
                        mimeType = fmt.mimeType,
                        category = saveCategory,
                    )
                    temp.delete()
                    Triple(res, outW, outH)
                }
                val (res, outW, outH) = saved
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        savedResult = res,
                        statusMessage = "Exported ${fmt.label} (${outW}×${outH}px · ${MediaStoreSaver.formatByteSize(res.sizeBytes)})",
                    )
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isProcessing = false) }
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isProcessing = false, errorMessage = e.message ?: "Failed to export ${fmt.label}.")
                }
            }
        }
    }

    private suspend fun commitMask(newMask: ByteArray, message: String) {
        currentMask?.let { existing ->
            undoStack.addLast(existing.copyOf())
            while (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
        }
        redoStack.clear()
        currentMask = newMask
        recomposePreview(message)
    }

    private fun recomposePreview(message: String? = null) {
        val src = _uiState.value.sourceBitmap ?: return
        val mask = currentMask ?: return
        val snapshot = _uiState.value
        recomposeJob?.cancel()
        recomposeJob = viewModelScope.launch {
            val composed = withContext(Dispatchers.Default) {
                val cleanSource = if (snapshot.decontaminateEdges) {
                    SubjectSegmentationEngine.decontaminateEdgeColors(src, mask)
                } else {
                    src
                }
                val result = CutoutCanvasComposer.renderFramedCutout(
                    source = src,
                    cleanForegroundSource = cleanSource,
                    alphaMask = mask,
                    backgroundStyle = snapshot.backgroundStyle,
                    config = snapshot.exportConfig,
                    customBackdropBitmap = customBackdropBitmap,
                    autoCropSubject = snapshot.autoCropExport,
                    maxPreviewEdge = MAX_WORK_EDGE_PX,
                    flattenTransparencyToWhite = false,
                )
                if (cleanSource !== src && !cleanSource.isRecycled) cleanSource.recycle()
                result
            }
            val pct = SubjectSegmentationEngine.computeForegroundRatio(mask) * 100f
            _uiState.update {
                it.copy(
                    previewBitmap = composed,
                    foregroundPercent = pct,
                    canUndo = undoStack.isNotEmpty(),
                    canRedo = redoStack.isNotEmpty(),
                    isProcessing = false,
                    statusMessage = message ?: it.statusMessage,
                )
            }
        }
    }

    override fun onCleared() {
        loadJob?.cancel()
        segmentJob?.cancel()
        recomposeJob?.cancel()
        customBackdropBitmap?.let { if (!it.isRecycled) it.recycle() }
        super.onCleared()
    }
}
