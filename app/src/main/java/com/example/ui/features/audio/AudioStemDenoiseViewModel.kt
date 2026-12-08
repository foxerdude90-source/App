package com.example.ui.features.audio

import android.app.Application
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.audio.AudioStemDenoiseEngine
import com.example.core.audio.DecodedStereoAudio
import com.example.core.audio.DenoisedVoiceResult
import com.example.core.audio.SeparatedStemResult
import com.example.core.media.MediaStoreSaver
import com.example.core.media.SaveCategory
import com.example.core.media.SavedMediaResult
import com.example.core.models.InstalledModelStatus
import com.example.core.models.OpenSourceModelCategory
import com.example.core.models.OpenSourceModelHub
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class AudioLabTab(val label: String) {
    DEMUCS_STEMS("Demucs 4-Stem"),
    DEEPFILTER_DENOISE("DeepFilterNet Denoise"),
}

data class AudioStemDenoiseUiState(
    val activeTab: AudioLabTab = AudioLabTab.DEMUCS_STEMS,
    val selectedUri: Uri? = null,
    val selectedFileName: String = "",
    val decodedDurationMs: Long = 0L,
    val sampleRateHz: Int = 0,
    val modelStatuses: List<InstalledModelStatus> = emptyList(),
    val stems: List<SeparatedStemResult> = emptyList(),
    val denoiseStrength: Float = 0.78f,
    val denoisedResult: DenoisedVoiceResult? = null,
    val playingPath: String? = null,
    val isProcessing: Boolean = false,
    val progress: Float = 0f,
    val progressLabel: String = "",
    val savedResult: SavedMediaResult? = null,
    val errorMessage: String? = null,
)

class AudioStemDenoiseViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(
        AudioStemDenoiseUiState(
            modelStatuses = OpenSourceModelHub.getStatuses(application, OpenSourceModelCategory.AUDIO_STEMS_DENOISE),
        )
    )
    val uiState: StateFlow<AudioStemDenoiseUiState> = _uiState.asStateFlow()

    private var cachedAudio: DecodedStereoAudio? = null
    private var mediaPlayer: MediaPlayer? = null

    fun selectTab(tab: AudioLabTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun setDenoiseStrength(value: Float) {
        _uiState.update { it.copy(denoiseStrength = value.coerceIn(0.15f, 1.0f)) }
    }

    fun downloadModel(modelId: String) {
        val spec = OpenSourceModelHub.getSpec(modelId) ?: return
        viewModelScope.launch {
            _uiState.update { s ->
                s.copy(
                    errorMessage = null,
                    modelStatuses = s.modelStatuses.map {
                        if (it.spec.id == modelId) it.copy(isDownloading = true, downloadProgress = 0.02f, statusNote = "Connecting...") else it
                    },
                )
            }
            try {
                OpenSourceModelHub.downloadModel(getApplication(), spec) { frac, msg ->
                    _uiState.update { s ->
                        s.copy(
                            modelStatuses = s.modelStatuses.map {
                                if (it.spec.id == modelId) it.copy(isDownloading = true, downloadProgress = frac, statusNote = msg) else it
                            },
                        )
                    }
                }
                _uiState.update {
                    it.copy(modelStatuses = OpenSourceModelHub.getStatuses(getApplication(), OpenSourceModelCategory.AUDIO_STEMS_DENOISE))
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        errorMessage = e.message ?: "Model download failed.",
                        modelStatuses = OpenSourceModelHub.getStatuses(getApplication(), OpenSourceModelCategory.AUDIO_STEMS_DENOISE),
                    )
                }
            }
        }
    }

    fun deleteModel(modelId: String) {
        OpenSourceModelHub.deleteModel(getApplication(), modelId)
        _uiState.update {
            it.copy(modelStatuses = OpenSourceModelHub.getStatuses(getApplication(), OpenSourceModelCategory.AUDIO_STEMS_DENOISE))
        }
    }

    fun selectMediaUri(uri: Uri) {
        stopPlayback()
        val ctx = getApplication<Application>()
        val name = queryDisplayName(ctx, uri)
        cachedAudio = null
        _uiState.update {
            it.copy(
                selectedUri = uri,
                selectedFileName = name,
                stems = emptyList(),
                denoisedResult = null,
                savedResult = null,
                errorMessage = null,
                isProcessing = true,
                progress = 0.05f,
                progressLabel = "Decoding audio track from $name...",
            )
        }
        viewModelScope.launch {
            try {
                val decoded = AudioStemDenoiseEngine.decodeStereoAudio(ctx, uri) { p ->
                    _uiState.update { it.copy(progress = p, progressLabel = "Decoding PCM (${(p * 100).toInt()}%)...") }
                }
                cachedAudio = decoded
                _uiState.update {
                    it.copy(
                        decodedDurationMs = decoded.durationMs,
                        sampleRateHz = decoded.sampleRate,
                        isProcessing = false,
                        progress = 1f,
                        progressLabel = "",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        progress = 0f,
                        errorMessage = e.message ?: "Could not decode audio track.",
                    )
                }
            }
        }
    }

    fun runDemucsStemSeparation() {
        val audio = cachedAudio ?: run {
            _uiState.update { it.copy(errorMessage = "Select a song or video first.") }
            return
        }
        stopPlayback()
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isProcessing = true,
                    progress = 0.05f,
                    progressLabel = "Separating Vocals, Drums, Bass & Instrumental...",
                    errorMessage = null,
                )
            }
            try {
                val stems = withContext(Dispatchers.Default) {
                    val outDir = File(ctx.cacheDir, "demucs_stems")
                    AudioStemDenoiseEngine.separateIntoFourStems(audio, outDir) { p, msg ->
                        _uiState.update { it.copy(progress = p, progressLabel = msg) }
                    }
                }
                _uiState.update {
                    it.copy(
                        stems = stems,
                        isProcessing = false,
                        progress = 1f,
                        progressLabel = "",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update { it.copy(isProcessing = false, errorMessage = e.message ?: "Stem separation failed.") }
            }
        }
    }

    fun runDeepFilterDenoise() {
        val audio = cachedAudio ?: run {
            _uiState.update { it.copy(errorMessage = "Select a voice recording or video first.") }
            return
        }
        stopPlayback()
        val ctx = getApplication<Application>()
        val strength = _uiState.value.denoiseStrength
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isProcessing = true,
                    progress = 0.05f,
                    progressLabel = "Running DeepFilterNet STFT noise suppression...",
                    errorMessage = null,
                )
            }
            try {
                val result = withContext(Dispatchers.Default) {
                    val mono = FloatArray(audio.left.size) { i -> 0.5f * (audio.left[i] + audio.right[i]) }
                    val outFile = File(ctx.cacheDir, "deepfilter_clean_${System.currentTimeMillis()}.wav")
                    AudioStemDenoiseEngine.denoiseVoicePcm(
                        mono = mono,
                        sampleRate = audio.sampleRate,
                        strength = strength,
                        outFile = outFile,
                        onProgress = { p ->
                            _uiState.update { it.copy(progress = p, progressLabel = "Denoising spectrum (${(p * 100).toInt()}%)...") }
                        },
                    )
                }
                _uiState.update {
                    it.copy(
                        denoisedResult = result,
                        isProcessing = false,
                        progress = 1f,
                        progressLabel = "",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update { it.copy(isProcessing = false, errorMessage = e.message ?: "Voice denoising failed.") }
            }
        }
    }

    fun togglePlayWav(file: File) {
        if (_uiState.value.playingPath == file.absolutePath) {
            stopPlayback()
            return
        }
        stopPlayback()
        runCatching {
            val mp = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener { stopPlayback() }
                prepare()
                start()
            }
            mediaPlayer = mp
            _uiState.update { it.copy(playingPath = file.absolutePath) }
        }.onFailure { err ->
            _uiState.update { it.copy(errorMessage = "Playback failed: ${err.message}") }
        }
    }

    fun stopPlayback() {
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
        _uiState.update { it.copy(playingPath = null) }
    }

    fun exportWavToMusic(file: File, label: String) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            try {
                val base = _uiState.value.selectedFileName.substringBeforeLast('.').ifBlank { "audio" }
                val saved = withContext(Dispatchers.IO) {
                    MediaStoreSaver.saveFileToGallery(
                        context = ctx,
                        sourceFile = file,
                        displayName = "${base}_${label.lowercase().replace(" ", "_")}.wav",
                        mimeType = "audio/wav",
                        category = SaveCategory.AUDIO,
                    )
                }
                _uiState.update { it.copy(savedResult = saved, errorMessage = null) }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = e.message ?: "Export failed.") }
            }
        }
    }

    private fun queryDisplayName(context: Application, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val name = c.getString(0)
                if (!name.isNullOrBlank()) return name
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "audio_track"
    }

    override fun onCleared() {
        stopPlayback()
        super.onCleared()
    }
}
