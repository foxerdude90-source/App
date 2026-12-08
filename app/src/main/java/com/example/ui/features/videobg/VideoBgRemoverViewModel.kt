package com.example.ui.features.videobg

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.media.DirectMediaFetcher
import com.example.core.media.MediaStoreSaver
import com.example.core.media.ProbedMediaInfo
import com.example.core.media.SaveCategory
import com.example.core.media.SavedMediaResult
import com.example.core.models.InstalledModelStatus
import com.example.core.models.OpenSourceModelCategory
import com.example.core.models.OpenSourceModelHub
import com.example.core.videobg.VideoBackgroundRemoverEngine
import com.example.core.videobg.VideoBgBackdrop
import com.example.core.videobg.VideoBgRemoveConfig
import com.example.core.videobg.VideoMattingBackend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class VideoBgRemoverUiState(
    val sourceVideo: ProbedMediaInfo? = null,
    val config: VideoBgRemoveConfig = VideoBgRemoveConfig(),
    val modelStatuses: List<InstalledModelStatus> = emptyList(),
    val previewTimeMs: Long = 0L,
    val originalFrame: Bitmap? = null,
    val mattedFrame: Bitmap? = null,
    val showOriginalOverlay: Boolean = false,
    val customBackdropBitmap: Bitmap? = null,
    val customHexInput: String = "#4F46E5",
    val isPreviewing: Boolean = false,
    val isProcessing: Boolean = false,
    val progress: Float = 0f,
    val progressLabel: String = "",
    val savedResult: SavedMediaResult? = null,
    val errorMessage: String? = null,
)

class VideoBgRemoverViewModel(application: Application) : AndroidViewModel(application) {

    private val fetcher = DirectMediaFetcher()
    private val _uiState = MutableStateFlow(
        VideoBgRemoverUiState(
            modelStatuses = OpenSourceModelHub.getStatuses(application, OpenSourceModelCategory.VIDEO_MATTING),
        )
    )
    val uiState: StateFlow<VideoBgRemoverUiState> = _uiState.asStateFlow()

    private var previewJob: Job? = null
    private var renderJob: Job? = null

    fun refreshModels() {
        _uiState.update {
            it.copy(
                modelStatuses = OpenSourceModelHub.getStatuses(
                    getApplication(),
                    OpenSourceModelCategory.VIDEO_MATTING,
                )
            )
        }
    }

    fun downloadModel(modelId: String) {
        val spec = OpenSourceModelHub.getSpec(modelId) ?: return
        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    errorMessage = null,
                    modelStatuses = state.modelStatuses.map {
                        if (it.spec.id == modelId) it.copy(isDownloading = true, downloadProgress = 0.02f, statusNote = "Connecting...") else it
                    },
                )
            }
            try {
                OpenSourceModelHub.downloadModel(getApplication(), spec) { frac, msg ->
                    _uiState.update { state ->
                        state.copy(
                            modelStatuses = state.modelStatuses.map {
                                if (it.spec.id == modelId) it.copy(isDownloading = true, downloadProgress = frac, statusNote = msg) else it
                            },
                        )
                    }
                }
                val autoBackend = when (modelId) {
                    OpenSourceModelHub.ID_BEN3_MATTING_ONNX -> VideoMattingBackend.BEN3_ONNX
                    OpenSourceModelHub.ID_MODNET_VIDEO_ONNX -> VideoMattingBackend.MODNET_ONNX
                    else -> _uiState.value.config.backend
                }
                _uiState.update {
                    it.copy(
                        config = it.config.copy(backend = autoBackend),
                        modelStatuses = OpenSourceModelHub.getStatuses(getApplication(), OpenSourceModelCategory.VIDEO_MATTING),
                    )
                }
                refreshLivePreview()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        errorMessage = e.message ?: "Model download failed.",
                        modelStatuses = OpenSourceModelHub.getStatuses(getApplication(), OpenSourceModelCategory.VIDEO_MATTING),
                    )
                }
            }
        }
    }

    fun deleteModel(modelId: String) {
        OpenSourceModelHub.deleteModel(getApplication(), modelId)
        refreshModels()
    }

    fun selectVideoUri(uri: Uri) {
        previewJob?.cancel()
        viewModelScope.launch {
            _uiState.update { it.copy(isPreviewing = true, errorMessage = null, savedResult = null) }
            try {
                val info = fetcher.inspectLocalUri(getApplication(), uri)
                val midMs = (info.durationMs / 4L).coerceAtLeast(0L)
                _uiState.update {
                    it.copy(
                        sourceVideo = info,
                        previewTimeMs = midMs,
                    )
                }
                refreshLivePreview()
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isPreviewing = false, errorMessage = e.message ?: "Could not load selected video.")
                }
            }
        }
    }

    fun selectCustomBackdropPhoto(uri: Uri) {
        viewModelScope.launch {
            try {
                val bmp = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                } ?: error("Could not decode backdrop image.")
                _uiState.update {
                    it.copy(
                        customBackdropBitmap = bmp,
                        config = it.config.copy(backdrop = VideoBgBackdrop.CUSTOM_IMAGE),
                        errorMessage = null,
                    )
                }
                refreshLivePreview()
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = e.message ?: "Failed to load backdrop photo.") }
            }
        }
    }

    fun selectBackend(backend: VideoMattingBackend) {
        _uiState.update { it.copy(config = it.config.copy(backend = backend)) }
        refreshLivePreview()
    }

    fun selectBackdrop(backdrop: VideoBgBackdrop) {
        _uiState.update { it.copy(config = it.config.copy(backdrop = backdrop)) }
        refreshLivePreview()
    }

    fun setCustomHex(hex: String) {
        val cleaned = hex.trim().uppercase()
        val parsed = com.example.core.cutout.CutoutCanvasComposer.parseHexColor(cleaned)
        _uiState.update {
            it.copy(
                customHexInput = cleaned,
                config = if (parsed != null) it.config.copy(backdrop = VideoBgBackdrop.CUSTOM_HEX, customHexColor = parsed) else it.config,
            )
        }
        if (parsed != null) refreshLivePreview()
    }

    fun setTemporalSmoothing(value: Float) {
        _uiState.update { it.copy(config = it.config.copy(temporalSmoothing = value.coerceIn(0f, 0.85f))) }
    }

    fun setEdgeFeather(px: Int) {
        _uiState.update { it.copy(config = it.config.copy(edgeFeatherPx = px.coerceIn(0, 6))) }
        refreshLivePreview()
    }

    fun setTargetFps(fps: Int) {
        _uiState.update { it.copy(config = it.config.copy(targetFps = fps.coerceIn(12, 30))) }
    }

    fun togglePreserveAudio() {
        _uiState.update { it.copy(config = it.config.copy(preserveAudio = !it.config.preserveAudio)) }
    }

    fun toggleShowOriginal() {
        _uiState.update { it.copy(showOriginalOverlay = !it.showOriginalOverlay) }
    }

    fun scrubPreviewTime(timeMs: Long) {
        val dur = _uiState.value.sourceVideo?.durationMs ?: 0L
        _uiState.update { it.copy(previewTimeMs = timeMs.coerceIn(0L, dur.coerceAtLeast(0L))) }
        refreshLivePreview()
    }

    private fun refreshLivePreview() {
        val uri = _uiState.value.sourceVideo?.localUri ?: return
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            _uiState.update { it.copy(isPreviewing = true) }
            try {
                val (orig, matted) = VideoBackgroundRemoverEngine.previewFrameAtTime(
                    context = getApplication(),
                    videoUri = uri,
                    timeMs = _uiState.value.previewTimeMs,
                    config = _uiState.value.config,
                    customBackdropBitmap = _uiState.value.customBackdropBitmap,
                )
                _uiState.update {
                    it.copy(
                        originalFrame = orig,
                        mattedFrame = matted,
                        isPreviewing = false,
                        errorMessage = null,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update { it.copy(isPreviewing = false, errorMessage = e.message) }
            }
        }
    }

    fun renderAndExportVideo() {
        val video = _uiState.value.sourceVideo ?: run {
            _uiState.update { it.copy(errorMessage = "Select a video first.") }
            return
        }
        val uri = video.localUri ?: return
        val context = getApplication<Application>()
        renderJob?.cancel()
        renderJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isProcessing = true,
                    progress = 0.02f,
                    progressLabel = "Starting BEN3 temporal video matting...",
                    errorMessage = null,
                    savedResult = null,
                )
            }
            val outFile = File(context.cacheDir, "clipper_videobg_${System.currentTimeMillis()}.mp4")
            try {
                val res = VideoBackgroundRemoverEngine.renderVideoBackgroundRemoved(
                    context = context,
                    videoUri = uri,
                    outputFile = outFile,
                    config = _uiState.value.config,
                    customBackdropBitmap = _uiState.value.customBackdropBitmap,
                    onProgress = { p, label ->
                        _uiState.update { it.copy(progress = p, progressLabel = label) }
                    },
                )
                val baseName = video.fileName.substringBeforeLast('.').ifBlank { "video" }
                val saved = withContext(Dispatchers.IO) {
                    MediaStoreSaver.saveFileToGallery(
                        context = context,
                        sourceFile = res.outputFile,
                        displayName = "${baseName}_ben3_cutout.mp4",
                        mimeType = "video/mp4",
                        category = SaveCategory.VIDEO,
                    )
                }
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        progress = 1f,
                        progressLabel = "",
                        savedResult = saved,
                    )
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isProcessing = false, progress = 0f, progressLabel = "") }
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        progress = 0f,
                        progressLabel = "",
                        errorMessage = e.message ?: "Video background removal failed.",
                    )
                }
            } finally {
                outFile.delete()
            }
        }
    }
}
