package com.example.ui.features.watermark

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.media.SavedMediaResult
import com.example.core.watermark.AiWatermarkPreset
import com.example.core.watermark.WatermarkMediaInfo
import com.example.core.watermark.WatermarkMediaType
import com.example.core.watermark.WatermarkRegion
import com.example.core.watermark.WatermarkRemovalGlEffect
import com.example.core.watermark.WatermarkRemovalMode
import com.example.core.watermark.WatermarkRemoverEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class WatermarkRemoverUiState(
    val mediaInfo: WatermarkMediaInfo? = null,
    val originalPreviewFrame: Bitmap? = null,
    val cleanedPreviewFrame: Bitmap? = null,
    val regions: List<WatermarkRegion> = listOf(
        WatermarkRemoverEngine.presetToRegion(AiWatermarkPreset.GOOGLE_FLOW_VEO),
    ),
    val selectedRegionId: String? = null,
    val activePreset: AiWatermarkPreset? = AiWatermarkPreset.GOOGLE_FLOW_VEO,
    val removalMode: WatermarkRemovalMode = WatermarkRemovalMode.SMART_INPAINT,
    val featherStrength: Float = 0.012f,
    val showCleanedPreview: Boolean = true,
    val compareSplitFraction: Float = 1.0f, // 1.0 = full cleaned, 0.0 = full original, 0.5 = split wipe
    val videoPreviewPositionMs: Long = 0L,
    val isDetecting: Boolean = false,
    val detectionNote: String? = null,
    val isLoadingMedia: Boolean = false,
    val isProcessing: Boolean = false,
    val progress: Float = 0f,
    val progressLabel: String = "",
    val errorMessage: String? = null,
    val savedResult: SavedMediaResult? = null,
)

class WatermarkRemoverViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(
        run {
            val initialRegion = WatermarkRemoverEngine.presetToRegion(AiWatermarkPreset.GOOGLE_FLOW_VEO)
            WatermarkRemoverUiState(
                regions = listOf(initialRegion),
                selectedRegionId = initialRegion.id,
            )
        },
    )
    val uiState: StateFlow<WatermarkRemoverUiState> = _uiState.asStateFlow()

    private var previewJob: Job? = null
    private var scrubJob: Job? = null
    private var exportJob: Job? = null

    fun loadMedia(uri: Uri) {
        exportJob?.cancel()
        previewJob?.cancel()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingMedia = true,
                    errorMessage = null,
                    savedResult = null,
                    detectionNote = null,
                )
            }
            try {
                val info = WatermarkRemoverEngine.inspectMediaUri(getApplication(), uri)
                val initialPosMs = if (info.mediaType == WatermarkMediaType.VIDEO) {
                    (info.durationMs / 4L).coerceAtLeast(0L)
                } else {
                    0L
                }
                val frame = WatermarkRemoverEngine.extractPreviewFrame(
                    context = getApplication(),
                    info = info,
                    positionMs = initialPosMs,
                    maxDimension = 1080,
                ) ?: error("Unable to load preview frame for this media file.")

                _uiState.update { current ->
                    val currentRegions = current.regions.ifEmpty {
                        listOf(WatermarkRemoverEngine.presetToRegion(AiWatermarkPreset.GOOGLE_FLOW_VEO))
                    }
                    current.copy(
                        mediaInfo = info,
                        originalPreviewFrame = frame,
                        cleanedPreviewFrame = null,
                        videoPreviewPositionMs = initialPosMs,
                        regions = currentRegions,
                        selectedRegionId = current.selectedRegionId ?: currentRegions.first().id,
                        isLoadingMedia = false,
                    )
                }
                schedulePreviewRecompute(immediate = true)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                _uiState.update {
                    it.copy(
                        isLoadingMedia = false,
                        errorMessage = t.message ?: "Failed to load selected media.",
                    )
                }
            }
        }
    }

    fun applyPreset(preset: AiWatermarkPreset) {
        val region = WatermarkRemoverEngine.presetToRegion(preset)
        _uiState.update {
            it.copy(
                regions = listOf(region),
                selectedRegionId = region.id,
                activePreset = preset,
                removalMode = preset.recommendedMode,
                detectionNote = "Applied ${preset.label} preset (${preset.description})",
                savedResult = null,
                errorMessage = null,
            )
        }
        schedulePreviewRecompute(immediate = true)
    }

    fun addExtraRegion() {
        val current = _uiState.value.regions
        if (current.size >= WatermarkRemovalGlEffect.MAX_SHADER_BOXES) return
        val offset = (current.size * 0.06f).coerceAtMost(0.45f)
        val newRegion = WatermarkRegion(
            left = (0.10f + offset).coerceAtMost(0.70f),
            top = (0.12f + offset).coerceAtMost(0.75f),
            right = (0.34f + offset).coerceAtMost(0.96f),
            bottom = (0.22f + offset).coerceAtMost(0.88f),
            label = "Region ${current.size + 1}",
        ).clamped()
        _uiState.update {
            it.copy(
                regions = it.regions + newRegion,
                selectedRegionId = newRegion.id,
                activePreset = null,
                savedResult = null,
            )
        }
        schedulePreviewRecompute(immediate = true)
    }

    fun removeRegion(regionId: String) {
        val remaining = _uiState.value.regions.filterNot { it.id == regionId }
        val finalRegions = remaining.ifEmpty {
            listOf(WatermarkRemoverEngine.presetToRegion(AiWatermarkPreset.GEMINI_SPARKLE))
        }
        _uiState.update {
            it.copy(
                regions = finalRegions,
                selectedRegionId = finalRegions.last().id,
                activePreset = null,
                savedResult = null,
            )
        }
        schedulePreviewRecompute(immediate = true)
    }

    fun selectRegion(regionId: String) {
        _uiState.update { it.copy(selectedRegionId = regionId) }
    }

    fun updateRegion(updated: WatermarkRegion) {
        val clamped = updated.clamped()
        _uiState.update { state ->
            state.copy(
                regions = state.regions.map { if (it.id == clamped.id) clamped else it },
                selectedRegionId = clamped.id,
                activePreset = null,
                savedResult = null,
            )
        }
        schedulePreviewRecompute(immediate = false)
    }

    fun setRemovalMode(mode: WatermarkRemovalMode) {
        _uiState.update { it.copy(removalMode = mode, savedResult = null) }
        schedulePreviewRecompute(immediate = true)
    }

    fun setFeatherStrength(feather: Float) {
        _uiState.update { it.copy(featherStrength = feather.coerceIn(0.002f, 0.04f), savedResult = null) }
        schedulePreviewRecompute(immediate = false)
    }

    fun setShowCleanedPreview(show: Boolean) {
        _uiState.update {
            it.copy(
                showCleanedPreview = show,
                compareSplitFraction = if (show) 1.0f else 0.0f,
            )
        }
    }

    fun setCompareSplitFraction(fraction: Float) {
        val f = fraction.coerceIn(0f, 1f)
        _uiState.update {
            it.copy(
                compareSplitFraction = f,
                showCleanedPreview = f > 0.02f,
            )
        }
    }

    fun scrubVideoPreview(positionMs: Long) {
        val info = _uiState.value.mediaInfo ?: return
        if (info.mediaType != WatermarkMediaType.VIDEO) return
        val clamped = positionMs.coerceIn(0L, info.durationMs.coerceAtLeast(0L))
        _uiState.update { it.copy(videoPreviewPositionMs = clamped) }
        scrubJob?.cancel()
        scrubJob = viewModelScope.launch {
            delay(120L)
            val frame = WatermarkRemoverEngine.extractPreviewFrame(
                context = getApplication(),
                info = info,
                positionMs = clamped,
                maxDimension = 1080,
            ) ?: return@launch
            _uiState.update { it.copy(originalPreviewFrame = frame) }
            schedulePreviewRecompute(immediate = true)
        }
    }

    fun autoDetectWatermark() {
        val info = _uiState.value.mediaInfo
        val frame = _uiState.value.originalPreviewFrame
        if (info == null && frame == null) return
        if (_uiState.value.isDetecting) return

        viewModelScope.launch {
            _uiState.update { it.copy(isDetecting = true, detectionNote = "Scanning corners & static overlay regions...") }
            try {
                val detected = withContext(Dispatchers.IO) {
                    val sampleFrames = if (info != null) {
                        WatermarkRemoverEngine.extractMultiFramesForDetection(getApplication(), info)
                    } else {
                        listOfNotNull(frame)
                    }
                    try {
                        WatermarkRemoverEngine.detectWatermarkRegions(sampleFrames)
                    } finally {
                        sampleFrames.forEach { bmp ->
                            if (bmp !== frame && !bmp.isRecycled) bmp.recycle()
                        }
                    }
                }
                val first = detected.firstOrNull()
                _uiState.update { state ->
                    state.copy(
                        isDetecting = false,
                        regions = detected.ifEmpty { state.regions },
                        selectedRegionId = first?.id ?: state.selectedRegionId,
                        activePreset = null,
                        detectionNote = first?.let {
                            "Auto-detected ${it.label} — drag box handles to fine-tune if needed."
                        } ?: "No strong corner overlay detected — drag the box onto the watermark.",
                        savedResult = null,
                    )
                }
                schedulePreviewRecompute(immediate = true)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                _uiState.update {
                    it.copy(
                        isDetecting = false,
                        detectionNote = "Auto-detect skipped: ${t.message ?: "adjust box manually"}",
                    )
                }
            }
        }
    }

    fun exportCleanMedia() {
        val state = _uiState.value
        val info = state.mediaInfo ?: return
        if (state.isProcessing || state.regions.isEmpty()) return

        exportJob?.cancel()
        exportJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isProcessing = true,
                    progress = 0.04f,
                    progressLabel = if (info.mediaType == WatermarkMediaType.VIDEO) {
                        "Starting zero-quality-loss GPU render..."
                    } else {
                        "Removing watermark at full resolution..."
                    },
                    errorMessage = null,
                    savedResult = null,
                )
            }
            try {
                val saved = if (info.mediaType == WatermarkMediaType.VIDEO) {
                    WatermarkRemoverEngine.exportCleanVideoToGallery(
                        context = getApplication(),
                        info = info,
                        regions = state.regions,
                        mode = state.removalMode,
                        featherStrength = state.featherStrength,
                        onProgress = { pct, label ->
                            _uiState.update { it.copy(progress = pct, progressLabel = label) }
                        },
                    )
                } else {
                    WatermarkRemoverEngine.exportCleanImageToGallery(
                        context = getApplication(),
                        info = info,
                        regions = state.regions,
                        mode = state.removalMode,
                        featherStrength = state.featherStrength,
                        onProgress = { pct, label ->
                            _uiState.update { it.copy(progress = pct, progressLabel = label) }
                        },
                    )
                }
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        progress = 1f,
                        progressLabel = "Watermark removed cleanly!",
                        savedResult = saved,
                    )
                }
            } catch (t: Throwable) {
                if (t is CancellationException) {
                    _uiState.update { it.copy(isProcessing = false, progress = 0f, progressLabel = "") }
                } else {
                    _uiState.update {
                        it.copy(
                            isProcessing = false,
                            errorMessage = t.message ?: "Failed to remove watermark.",
                        )
                    }
                }
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        _uiState.update { it.copy(isProcessing = false, progress = 0f, progressLabel = "") }
    }

    private fun schedulePreviewRecompute(immediate: Boolean) {
        val baseFrame = _uiState.value.originalPreviewFrame ?: return
        val regions = _uiState.value.regions
        val mode = _uiState.value.removalMode
        val feather = _uiState.value.featherStrength

        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            if (!immediate) delay(75L)
            val cleaned = withContext(Dispatchers.Default) {
                WatermarkRemoverEngine.removeWatermarkFromBitmap(
                    source = baseFrame,
                    regions = regions,
                    mode = mode,
                    featherStrength = feather,
                )
            }
            _uiState.update { it.copy(cleanedPreviewFrame = cleaned) }
        }
    }

    override fun onCleared() {
        previewJob?.cancel()
        scrubJob?.cancel()
        exportJob?.cancel()
        super.onCleared()
    }
}
