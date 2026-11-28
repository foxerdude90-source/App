package com.example.ui.features.audio

import android.app.Application
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.media.AudioExportFormat
import com.example.core.media.AudioExportQuality
import com.example.core.media.FetchedMediaMetadata
import com.example.core.media.SavedMediaResult
import com.example.core.media.YoutubeDlMediaEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class ExtractedSoundRecord(
    val displayName: String,
    val formatLabel: String,
    val sizeBytes: Long,
    val locationLabel: String,
    val uri: Uri,
)

data class SoundExtractorUiState(
    val urlInput: String = "",
    val selectedFormat: AudioExportFormat = AudioExportFormat.MP3,
    val selectedQuality: AudioExportQuality = AudioExportQuality.BEST,
    val embedArtworkAndTags: Boolean = true,
    val isInspecting: Boolean = false,
    val isExtracting: Boolean = false,
    val progressFraction: Float = -1f,
    val statusLine: String = "",
    val errorMessage: String? = null,
    val inspectedMedia: FetchedMediaMetadata? = null,
    val lastSaved: SavedMediaResult? = null,
    val recentExtractions: List<ExtractedSoundRecord> = emptyList(),
    val playingUri: Uri? = null,
)

class SoundExtractorViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(SoundExtractorUiState())
    val uiState: StateFlow<SoundExtractorUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null
    private var activeProcessId: String? = null
    private var playbackJob: Job? = null
    private var mediaPlayer: MediaPlayer? = null

    fun onUrlChanged(url: String) {
        _uiState.update { current ->
            val urlChanged = url.trim() != current.urlInput.trim()
            current.copy(
                urlInput = url,
                errorMessage = null,
                inspectedMedia = if (urlChanged) null else current.inspectedMedia,
                lastSaved = if (urlChanged) null else current.lastSaved,
            )
        }
    }

    fun selectFormat(format: AudioExportFormat) {
        _uiState.update { it.copy(selectedFormat = format) }
    }

    fun selectQuality(quality: AudioExportQuality) {
        _uiState.update { it.copy(selectedQuality = quality) }
    }

    fun toggleEmbedArtworkAndTags() {
        _uiState.update { it.copy(embedArtworkAndTags = !it.embedArtworkAndTags) }
    }

    fun inspectVideoAudio() {
        val rawUrl = _uiState.value.urlInput.trim()
        if (rawUrl.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Paste a video link first (YouTube, Shorts, Reels, TikTok, X, etc.).") }
            return
        }
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInspecting = true,
                    errorMessage = null,
                    lastSaved = null,
                    inspectedMedia = null,
                    statusLine = "Inspecting full video & embedded audio stream...",
                )
            }
            try {
                val meta = YoutubeDlMediaEngine.fetchMediaMetadata(getApplication(), rawUrl)
                _uiState.update {
                    it.copy(
                        isInspecting = false,
                        inspectedMedia = meta,
                        statusLine = "",
                        errorMessage = if (!meta.hasAudioTrack) {
                            "This video does not contain an audio track to extract."
                        } else null,
                    )
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isInspecting = false, statusLine = "") }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isInspecting = false,
                        statusLine = "",
                        errorMessage = t.message?.take(220) ?: "Could not inspect video link.",
                    )
                }
            }
        }
    }

    fun extractFullSound() {
        val snap = _uiState.value
        val targetUrl = snap.inspectedMedia?.sourceUrl ?: snap.urlInput.trim()
        if (targetUrl.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Paste an online video link first.") }
            return
        }
        if (snap.inspectedMedia != null && !snap.inspectedMedia.hasAudioTrack) {
            _uiState.update { it.copy(errorMessage = "No audio stream detected in this video.") }
            return
        }

        stopPlayback()
        activeJob?.cancel()
        val procId = "clipper_sound_ext_${UUID.randomUUID()}"
        activeProcessId = procId

        activeJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isExtracting = true,
                    progressFraction = -1f,
                    statusLine = "Fetching full video to extract ${snap.selectedFormat.label} sound...",
                    errorMessage = null,
                    lastSaved = null,
                )
            }
            try {
                // Ensure we have inspected video title if user pressed Extract directly
                val meta = snap.inspectedMedia ?: try {
                    YoutubeDlMediaEngine.fetchMediaMetadata(getApplication(), targetUrl)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    null
                }

                if (meta != null) {
                    _uiState.update { it.copy(inspectedMedia = meta) }
                    if (!meta.hasAudioTrack) {
                        _uiState.update {
                            it.copy(
                                isExtracting = false,
                                statusLine = "",
                                errorMessage = "This video contains no audio stream.",
                            )
                        }
                        return@launch
                    }
                }

                val saved = YoutubeDlMediaEngine.extractAndSaveFullAudio(
                    context = getApplication(),
                    targetUrlOrSearch = meta?.sourceUrl ?: targetUrl,
                    format = snap.selectedFormat,
                    quality = snap.selectedQuality,
                    titleHint = meta?.title.orEmpty(),
                    embedMetadataAndArt = snap.embedArtworkAndTags,
                    processId = procId,
                    onProgress = { upd ->
                        _uiState.update {
                            it.copy(
                                progressFraction = upd.progressFraction,
                                statusLine = upd.statusLine,
                            )
                        }
                    },
                )

                val record = ExtractedSoundRecord(
                    displayName = saved.displayName,
                    formatLabel = snap.selectedFormat.label,
                    sizeBytes = saved.sizeBytes,
                    locationLabel = saved.locationLabel,
                    uri = saved.uri,
                )
                _uiState.update { state ->
                    state.copy(
                        isExtracting = false,
                        progressFraction = 1f,
                        statusLine = "",
                        lastSaved = saved,
                        recentExtractions = (listOf(record) + state.recentExtractions.filterNot { it.uri == saved.uri }).take(10),
                    )
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isExtracting = false, statusLine = "Cancelled") }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isExtracting = false,
                        progressFraction = 0f,
                        statusLine = "",
                        errorMessage = t.message?.take(220) ?: "Sound extraction failed.",
                    )
                }
            } finally {
                if (activeProcessId == procId) activeProcessId = null
            }
        }
    }

    fun cancelActiveTask() {
        activeProcessId?.let { YoutubeDlMediaEngine.cancelDownload(it) }
        activeProcessId = null
        activeJob?.cancel()
        activeJob = null
        _uiState.update {
            it.copy(
                isInspecting = false,
                isExtracting = false,
                progressFraction = 0f,
                statusLine = "",
            )
        }
    }

    fun togglePlaySavedAudio(uri: Uri) {
        if (_uiState.value.playingUri == uri) {
            stopPlayback()
            return
        }
        stopPlayback()
        playbackJob = viewModelScope.launch(Dispatchers.IO) {
            var createdPlayer: MediaPlayer? = null
            try {
                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    setDataSource(getApplication(), uri)
                    setOnCompletionListener { mp ->
                        if (mediaPlayer === mp) {
                            _uiState.update { it.copy(playingUri = null) }
                            mediaPlayer = null
                        }
                        runCatching { mp.release() }
                    }
                    setOnErrorListener { mp, _, _ ->
                        if (mediaPlayer === mp) {
                            _uiState.update { it.copy(playingUri = null) }
                            mediaPlayer = null
                        }
                        runCatching { mp.release() }
                        true
                    }
                    prepare()
                }
                createdPlayer = player
                if (!kotlinx.coroutines.currentCoroutineContext()[Job]?.isActive.let { it == true }) {
                    runCatching { player.release() }
                    return@launch
                }
                mediaPlayer = player
                player.start()
                _uiState.update { it.copy(playingUri = uri) }
            } catch (ce: CancellationException) {
                runCatching { createdPlayer?.release() }
                throw ce
            } catch (err: Throwable) {
                runCatching { createdPlayer?.release() }
                _uiState.update {
                    it.copy(
                        playingUri = null,
                        errorMessage = "Device player cannot preview this format directly: ${err.message?.take(80)}",
                    )
                }
            }
        }
    }

    private fun stopPlayback() {
        playbackJob?.cancel()
        playbackJob = null
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        _uiState.update { it.copy(playingUri = null) }
    }

    override fun onCleared() {
        activeProcessId?.let { YoutubeDlMediaEngine.cancelDownload(it) }
        activeJob?.cancel()
        stopPlayback()
        super.onCleared()
    }
}
