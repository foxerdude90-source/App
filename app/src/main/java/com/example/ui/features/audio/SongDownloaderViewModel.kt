package com.example.ui.features.audio

import android.app.Application
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.media.AudioExportFormat
import com.example.core.media.AudioExportQuality
import com.example.core.media.ResolvedSongTrack
import com.example.core.media.SavedMediaResult
import com.example.core.media.SongResolverEngine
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

data class DownloadedSongRecord(
    val title: String,
    val artist: String,
    val formatLabel: String,
    val sizeBytes: Long,
    val locationLabel: String,
    val artworkUrl: String?,
    val uri: Uri,
)

data class SongDownloaderUiState(
    val urlInput: String = "",
    val selectedFormat: AudioExportFormat = AudioExportFormat.MP3,
    val selectedQuality: AudioExportQuality = AudioExportQuality.BEST,
    val embedArtworkAndTags: Boolean = true,
    val isResolving: Boolean = false,
    val isDownloading: Boolean = false,
    val progressFraction: Float = -1f,
    val statusLine: String = "",
    val errorMessage: String? = null,
    val resolvedTrack: ResolvedSongTrack? = null,
    val lastSaved: SavedMediaResult? = null,
    val recentDownloads: List<DownloadedSongRecord> = emptyList(),
    val playingPreviewUrl: String? = null,
    val playingSavedUri: Uri? = null,
)

class SongDownloaderViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(SongDownloaderUiState())
    val uiState: StateFlow<SongDownloaderUiState> = _uiState.asStateFlow()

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
                resolvedTrack = if (urlChanged) null else current.resolvedTrack,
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

    fun fetchSongInfo() {
        val rawUrl = _uiState.value.urlInput.trim()
        if (rawUrl.isBlank()) {
            _uiState.update {
                it.copy(errorMessage = "Paste a song link (YouTube Music, Spotify, Apple Music, SoundCloud, Bandcamp, Deezer, or Shorts/Reels).")
            }
            return
        }
        stopAllPlayback()
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isResolving = true,
                    errorMessage = null,
                    lastSaved = null,
                    resolvedTrack = null,
                    statusLine = "Resolving song link & album metadata...",
                )
            }
            try {
                val track = SongResolverEngine.resolveSongUrl(getApplication(), rawUrl)
                _uiState.update {
                    it.copy(
                        isResolving = false,
                        resolvedTrack = track,
                        statusLine = "",
                    )
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isResolving = false, statusLine = "") }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isResolving = false,
                        statusLine = "",
                        errorMessage = t.message?.take(220) ?: "Could not fetch song details from URL.",
                    )
                }
            }
        }
    }

    fun downloadSong() {
        val snap = _uiState.value
        val rawUrl = snap.urlInput.trim()
        if (snap.resolvedTrack == null && rawUrl.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Paste a song URL first.") }
            return
        }

        stopAllPlayback()
        activeJob?.cancel()
        val procId = "clipper_song_dl_${UUID.randomUUID()}"
        activeProcessId = procId

        activeJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDownloading = true,
                    progressFraction = -1f,
                    errorMessage = null,
                    lastSaved = null,
                    statusLine = if (snap.resolvedTrack == null) "Resolving song link..." else "Downloading full song (${snap.selectedFormat.label})...",
                )
            }
            try {
                val track = snap.resolvedTrack ?: SongResolverEngine.resolveSongUrl(getApplication(), rawUrl).also { resolved ->
                    _uiState.update { it.copy(resolvedTrack = resolved) }
                }

                val cleanTitleHint = if (track.artist.isNotBlank() && !track.artist.equals("Unknown Artist", true)) {
                    "${track.artist} - ${track.title}"
                } else {
                    track.title
                }

                val saved = YoutubeDlMediaEngine.extractAndSaveFullAudio(
                    context = getApplication(),
                    targetUrlOrSearch = track.downloadTarget,
                    format = snap.selectedFormat,
                    quality = snap.selectedQuality,
                    titleHint = cleanTitleHint,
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

                val rec = DownloadedSongRecord(
                    title = track.title,
                    artist = track.artist,
                    formatLabel = snap.selectedFormat.label,
                    sizeBytes = saved.sizeBytes,
                    locationLabel = saved.locationLabel,
                    artworkUrl = track.artworkUrl,
                    uri = saved.uri,
                )
                _uiState.update { state ->
                    state.copy(
                        isDownloading = false,
                        progressFraction = 1f,
                        statusLine = "",
                        lastSaved = saved,
                        recentDownloads = (listOf(rec) + state.recentDownloads.filterNot { it.uri == saved.uri }).take(12),
                    )
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isDownloading = false, statusLine = "Cancelled") }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        progressFraction = 0f,
                        statusLine = "",
                        errorMessage = t.message?.take(220) ?: "Song download failed.",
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
                isResolving = false,
                isDownloading = false,
                progressFraction = 0f,
                statusLine = "",
            )
        }
    }

    fun togglePreviewUrlPlayback(previewUrl: String) {
        if (_uiState.value.playingPreviewUrl == previewUrl) {
            stopAllPlayback()
            return
        }
        stopAllPlayback()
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
                    setDataSource(previewUrl)
                    setOnCompletionListener { mp ->
                        if (mediaPlayer === mp) {
                            _uiState.update { it.copy(playingPreviewUrl = null) }
                            mediaPlayer = null
                        }
                        runCatching { mp.release() }
                    }
                    setOnErrorListener { mp, _, _ ->
                        if (mediaPlayer === mp) {
                            _uiState.update { it.copy(playingPreviewUrl = null) }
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
                _uiState.update { it.copy(playingPreviewUrl = previewUrl) }
            } catch (ce: CancellationException) {
                runCatching { createdPlayer?.release() }
                throw ce
            } catch (err: Throwable) {
                runCatching { createdPlayer?.release() }
                _uiState.update {
                    it.copy(
                        playingPreviewUrl = null,
                        errorMessage = "Preview unavailable: ${err.message?.take(80)}",
                    )
                }
            }
        }
    }

    fun toggleSavedUriPlayback(uri: Uri) {
        if (_uiState.value.playingSavedUri == uri) {
            stopAllPlayback()
            return
        }
        stopAllPlayback()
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
                            _uiState.update { it.copy(playingSavedUri = null) }
                            mediaPlayer = null
                        }
                        runCatching { mp.release() }
                    }
                    setOnErrorListener { mp, _, _ ->
                        if (mediaPlayer === mp) {
                            _uiState.update { it.copy(playingSavedUri = null) }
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
                _uiState.update { it.copy(playingSavedUri = uri) }
            } catch (ce: CancellationException) {
                runCatching { createdPlayer?.release() }
                throw ce
            } catch (err: Throwable) {
                runCatching { createdPlayer?.release() }
                _uiState.update {
                    it.copy(
                        playingSavedUri = null,
                        errorMessage = "Cannot preview this file format on device player: ${err.message?.take(80)}",
                    )
                }
            }
        }
    }

    private fun stopAllPlayback() {
        playbackJob?.cancel()
        playbackJob = null
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        _uiState.update { it.copy(playingPreviewUrl = null, playingSavedUri = null) }
    }

    override fun onCleared() {
        activeProcessId?.let { YoutubeDlMediaEngine.cancelDownload(it) }
        activeJob?.cancel()
        stopAllPlayback()
        super.onCleared()
    }
}
