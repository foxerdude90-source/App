package com.example.ui.features.fetch

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.ads.AdMobManager
import com.example.core.ads.DownloadAdGateTracker
import com.example.core.media.BackgroundDownloadCoordinator
import com.example.core.media.BatchItemStatus
import com.example.core.media.BatchQualityPreset
import com.example.core.media.BatchQueueHelper
import com.example.core.media.BatchQueueItem
import com.example.core.media.CookieSessionManager
import com.example.core.media.DirectMediaFetcher
import com.example.core.media.EngineUpdateOutcome
import com.example.core.media.EngineUpdateResult
import com.example.core.media.FetchWorkspaceMode
import com.example.core.media.FetchedMediaMetadata
import com.example.core.media.MediaQualityOption
import com.example.core.media.MediaStoreSaver
import com.example.core.media.ProbedMediaInfo
import com.example.core.media.QualityTrackType
import com.example.core.media.SaveCategory
import com.example.core.media.SavedMediaResult
import com.example.core.media.VideoProcessingEngine
import com.example.core.media.YoutubeDlMediaEngine
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.example.core.music.AudioDspFilterMode
import com.example.core.music.AudioPcmDecoder
import com.example.core.music.IdentifiedSong
import com.example.core.music.MusicHistoryVaultStore
import com.example.core.music.MusicRecognitionApiClient
import com.example.core.music.MusicalTelemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

enum class PendingDownloadAction {
    SINGLE,
    BATCH,
}

data class FetchUiState(
    val mode: FetchWorkspaceMode = FetchWorkspaceMode.SINGLE,
    val urlInput: String = "",
    val isFetchingInfo: Boolean = false,
    val metadata: FetchedMediaMetadata? = null,
    val selectedQuality: MediaQualityOption? = null,
    val showQualitySheet: Boolean = false,
    val qualityFilter: QualityTrackType? = null, // null = All
    val isDownloading: Boolean = false,
    val downloadProgress: Float = -1f, // -1f = indeterminate, 0f..1f = live progress
    val downloadEtaSeconds: Long = -1L,
    val downloadStatusLine: String = "",
    val savedResult: SavedMediaResult? = null,
    val errorMessage: String? = null,
    val showAuthPromptOnError: Boolean = false,
    // Queue-based batch downloader state
    val batchUrlInput: String = "",
    val batchPreset: BatchQualityPreset = BatchQualityPreset.BEST_MP4,
    val batchItems: List<BatchQueueItem> = emptyList(),
    val isBatchRunning: Boolean = false,
    val batchNotice: String? = null,
    // Optional WebView Cookie Manager state
    val hasSavedCookies: Boolean = false,
    val showCookieDialog: Boolean = false,
    val cookieDialogUrl: String = "https://www.instagram.com/accounts/login/",
    val cookieStatusMessage: String? = null,
    // Optional local file import / audio extraction support
    val localProbed: ProbedMediaInfo? = null,
    // Inline Audio File & Song Detector state (side feature on fetched URL)
    val isDetectingSong: Boolean = false,
    val songDetectionStatus: String = "",
    val detectedSong: IdentifiedSong? = null,
    val detectedSongTelemetry: MusicalTelemetry? = null,
    val songDetectionNotice: String? = null,
    val isPlayingInlineSongPreview: Boolean = false,
    val showInlineLyrics: Boolean = false,
    val showRewardedUnlockPrompt: Boolean = false,
    val isBackgroundServiceActive: Boolean = false,
    val showSmartLinkAdBreak: Boolean = false,
    val totalCompletedDownloads: Int = 0,
    // yt-dlp Nightly Engine Updater (top of Downloader page with update recommendation)
    val isUpdatingEngine: Boolean = false,
    val engineUpdateResult: EngineUpdateResult? = null,
    val engineLastUpdatedAtMs: Long = 0L,
    val isEngineUpdateRecommended: Boolean = true,
)

class FetchViewModel(application: Application) : AndroidViewModel(application) {

    private val enginePrefs = application.getSharedPreferences("clipper_ytdlp_engine_prefs", Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(
        run {
            val lastUpdated = enginePrefs.getLong(KEY_YTDLP_LAST_UPDATED_MS, 0L)
            val staleOrNever = lastUpdated <= 0L || (System.currentTimeMillis() - lastUpdated) >= YTDLP_RECOMMEND_STALE_MS
            FetchUiState(
                hasSavedCookies = CookieSessionManager.hasSavedCookies(application),
                engineLastUpdatedAtMs = lastUpdated,
                isEngineUpdateRecommended = staleOrNever,
            )
        },
    )
    val uiState: StateFlow<FetchUiState> = _uiState.asStateFlow()

    private val downloadAdGate = DownloadAdGateTracker.fromPreferences(
        application.getSharedPreferences("clipper_dl_session_prefs", Context.MODE_PRIVATE),
    )
    private var pendingRewardedAction: PendingDownloadAction? = null

    private val localInspector = DirectMediaFetcher()
    private var activeJob: Job? = null
    private var activeInfoProcessId: String? = null
    private var activeSongScanJob: Job? = null
    private var activeSongScanProcessId: String? = null
    private var inlinePreviewJob: Job? = null
    private var inlinePreviewPlayer: MediaPlayer? = null

    init {
        BackgroundDownloadCoordinator.ensureLoaded(application)
        viewModelScope.launch {
            BackgroundDownloadCoordinator.batchState.collect { bg ->
                _uiState.update { current ->
                    current.copy(
                        batchItems = bg.items,
                        isBatchRunning = bg.isRunning,
                        isBackgroundServiceActive = bg.serviceActive || bg.isRunning,
                        showSmartLinkAdBreak = bg.pendingSmartLinkAdBreak,
                        totalCompletedDownloads = bg.totalCompletedDownloads,
                    )
                }
            }
        }
        viewModelScope.launch {
            BackgroundDownloadCoordinator.singleState.collect { single ->
                _uiState.update { current ->
                    if (single.isDownloading || single.savedResult != null || single.errorMessage != null) {
                        current.copy(
                            isDownloading = single.isDownloading,
                            downloadProgress = single.progress,
                            downloadEtaSeconds = single.etaSeconds,
                            downloadStatusLine = single.statusLine,
                            savedResult = single.savedResult ?: current.savedResult,
                            errorMessage = single.errorMessage ?: current.errorMessage,
                            showAuthPromptOnError = single.showAuthPromptOnError || current.showAuthPromptOnError,
                        )
                    } else {
                        current.copy(
                            isDownloading = false,
                            downloadProgress = single.progress,
                            downloadEtaSeconds = single.etaSeconds,
                            downloadStatusLine = single.statusLine,
                        )
                    }
                }
            }
        }
    }

    fun selectMode(mode: FetchWorkspaceMode) {
        _uiState.update { it.copy(mode = mode, batchNotice = null) }
    }

    fun onUrlChanged(value: String) {
        _uiState.update { current ->
            val urlChanged = value.trim() != current.urlInput.trim()
            if (urlChanged && current.metadata != null) {
                cancelInlineSongScan()
                stopInlineSongPreview()
            }
            current.copy(
                urlInput = value,
                errorMessage = null,
                metadata = if (urlChanged) null else current.metadata,
                selectedQuality = if (urlChanged) null else current.selectedQuality,
                savedResult = if (urlChanged) null else current.savedResult,
                detectedSong = if (urlChanged) null else current.detectedSong,
                detectedSongTelemetry = if (urlChanged) null else current.detectedSongTelemetry,
                songDetectionNotice = if (urlChanged) null else current.songDetectionNotice,
                showInlineLyrics = if (urlChanged) false else current.showInlineLyrics,
            )
        }
    }

    fun clearUrl() {
        cancelInlineSongScan()
        stopInlineSongPreview()
        _uiState.update {
            it.copy(
                urlInput = "",
                metadata = null,
                selectedQuality = null,
                errorMessage = null,
                showAuthPromptOnError = false,
                savedResult = null,
                detectedSong = null,
                detectedSongTelemetry = null,
                songDetectionNotice = null,
                showInlineLyrics = false,
            )
        }
    }

    fun openCookieDialog() {
        val suggested = CookieSessionManager.suggestLoginUrlForMediaUrl(_uiState.value.urlInput)
        _uiState.update {
            it.copy(
                showCookieDialog = true,
                cookieDialogUrl = suggested,
            )
        }
    }

    fun openCookieDialogForUrl(url: String) {
        val suggested = CookieSessionManager.suggestLoginUrlForMediaUrl(url)
        _uiState.update {
            it.copy(
                showCookieDialog = true,
                cookieDialogUrl = suggested,
            )
        }
    }

    fun dismissCookieDialog() {
        _uiState.update {
            it.copy(
                showCookieDialog = false,
                hasSavedCookies = CookieSessionManager.hasSavedCookies(getApplication()),
            )
        }
    }

    fun onCookiesUpdated(saved: Boolean, statusMessage: String) {
        _uiState.update {
            it.copy(
                hasSavedCookies = saved,
                cookieStatusMessage = statusMessage,
                showAuthPromptOnError = if (saved) false else it.showAuthPromptOnError,
            )
        }
    }

    fun openQualitySheet() {
        if (_uiState.value.metadata != null) {
            _uiState.update { it.copy(showQualitySheet = true) }
        }
    }

    fun dismissQualitySheet() {
        _uiState.update { it.copy(showQualitySheet = false) }
    }

    fun selectQualityFilter(filter: QualityTrackType?) {
        _uiState.update { it.copy(qualityFilter = filter) }
    }

    fun selectQuality(option: MediaQualityOption) {
        _uiState.update {
            it.copy(
                selectedQuality = option,
                showQualitySheet = false,
            )
        }
    }

    fun fetchMetadata() {
        val rawUrl = _uiState.value.urlInput.trim()
        if (rawUrl.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Paste a media URL to fetch metadata.") }
            return
        }

        activeJob?.cancel()
        cancelInlineSongScan()
        stopInlineSongPreview()
        activeJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isFetchingInfo = true,
                    errorMessage = null,
                    showAuthPromptOnError = false,
                    savedResult = null,
                    localProbed = null,
                    metadata = null,
                    selectedQuality = null,
                    detectedSong = null,
                    detectedSongTelemetry = null,
                    songDetectionNotice = null,
                    songDetectionStatus = "",
                    isDetectingSong = false,
                    showInlineLyrics = false,
                )
            }
            val infoProcId = "clipper_single_info_${UUID.randomUUID()}"
            activeInfoProcessId = infoProcId
            try {
                val info = YoutubeDlMediaEngine.fetchMediaMetadata(
                    context = getApplication(),
                    rawUrl = rawUrl,
                    processId = infoProcId,
                    timeoutMs = 28_000L,
                )
                _uiState.update {
                    it.copy(
                        isFetchingInfo = false,
                        metadata = info,
                        selectedQuality = info.qualities.firstOrNull(),
                    )
                }
                if (info.hasAudioTrack) {
                    launchQuickInlineSongAttribution(info)
                } else {
                    _uiState.update {
                        it.copy(songDetectionNotice = "No audio file detected in this video/short.")
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                val authNeeded = CookieSessionManager.isAuthOrRateLimitError(t.message)
                _uiState.update {
                    it.copy(
                        isFetchingInfo = false,
                        errorMessage = formatFriendlyError(t),
                        showAuthPromptOnError = authNeeded,
                    )
                }
            }
        }
    }

    private fun launchQuickInlineSongAttribution(info: FetchedMediaMetadata) {
        activeSongScanJob?.cancel()
        activeSongScanJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDetectingSong = true,
                    songDetectionStatus = "Checking embedded audio credits...",
                    songDetectionNotice = null,
                )
            }
            try {
                val matches = MusicRecognitionApiClient.quickIdentifyFromSocialMetadata(
                    videoTitle = info.title,
                    uploader = info.uploader,
                    embeddedTrack = info.embeddedTrack,
                    embeddedArtist = info.embeddedArtist,
                    description = info.description,
                    sourceUrl = info.sourceUrl,
                )
                val first = matches.firstOrNull()
                if (first != null) {
                    MusicHistoryVaultStore.saveSongToHistory(getApplication(), first)
                }
                _uiState.update {
                    it.copy(
                        isDetectingSong = false,
                        songDetectionStatus = "",
                        detectedSong = first,
                        songDetectionNotice = if (first == null) {
                            "Tap Deep Audio Scan to fingerprint the actual 2–4s audio & vocals inside this clip."
                        } else null,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(
                        isDetectingSong = false,
                        songDetectionStatus = "",
                    )
                }
            }
        }
    }

    /**
     * Extracts a compact audio sample from the fetched social media URL, applies Spectral Subtraction
     * noise reduction + 2–4s peak musicality windowing + acoustic fingerprinting, and identifies the exact song.
     */
    fun runDeepSongScanForFetchedMedia() {
        val meta = _uiState.value.metadata ?: return
        if (!meta.hasAudioTrack) {
            _uiState.update { it.copy(songDetectionNotice = "No audio file detected in this video/short.") }
            return
        }
        stopInlineSongPreview()
        activeSongScanJob?.cancel()
        val procId = "clipper_inline_song_${UUID.randomUUID()}"
        activeSongScanProcessId = procId

        activeSongScanJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDetectingSong = true,
                    songDetectionStatus = "Extracting audio clip for 2–4s acoustic scan...",
                    songDetectionNotice = null,
                )
            }
            var tempAudio: File? = null
            try {
                tempAudio = YoutubeDlMediaEngine.extractAudioSampleFile(
                    context = getApplication(),
                    originalUrl = meta.sourceUrl,
                    processId = procId,
                    maxDurationSec = 18,
                )
                _uiState.update { it.copy(songDetectionStatus = "Decoding audio & removing noise/buzz...") }
                val decoded = AudioPcmDecoder.decodeToPcm(
                    context = getApplication(),
                    file = tempAudio,
                    startMs = 0L,
                    maxDurationMs = 18_000L,
                )
                if (decoded == null || !decoded.audioInfo.hasAudioTrack || decoded.left.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isDetectingSong = false,
                            songDetectionStatus = "",
                            songDetectionNotice = "No decodable audio signal detected in this clip.",
                        )
                    }
                    return@launch
                }

                val candidates = MusicRecognitionApiClient.extractMusicCandidatesFromMetadata(
                    videoTitle = meta.title,
                    uploader = meta.uploader,
                    embeddedTrack = meta.embeddedTrack,
                    embeddedArtist = meta.embeddedArtist,
                    description = meta.description,
                )
                val vault = MusicHistoryVaultStore.loadVault(getApplication())
                val result = MusicRecognitionApiClient.recognizeFromPcm(
                    left = decoded.left,
                    right = decoded.right,
                    sampleRateHz = decoded.sampleRateHz,
                    filterMode = AudioDspFilterMode.CLEAN_DENOISE,
                    vaultTracks = vault,
                    sourceLabel = meta.extractorName ?: "Social Downloader",
                    sourceUrl = meta.sourceUrl,
                    metadataFallbackCandidates = candidates,
                    onStatus = { s -> _uiState.update { it.copy(songDetectionStatus = s) } },
                )
                result.primarySong?.let { song ->
                    MusicHistoryVaultStore.saveSongToHistory(getApplication(), song)
                }
                _uiState.update {
                    it.copy(
                        isDetectingSong = false,
                        songDetectionStatus = "",
                        detectedSong = result.primarySong ?: it.detectedSong,
                        detectedSongTelemetry = result.telemetry,
                        songDetectionNotice = if (result.primarySong == null) result.diagnosticMessage else null,
                    )
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isDetectingSong = false, songDetectionStatus = "") }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isDetectingSong = false,
                        songDetectionStatus = "",
                        songDetectionNotice = t.message?.take(160) ?: "Deep audio scan failed.",
                    )
                }
            } finally {
                if (activeSongScanProcessId == procId) activeSongScanProcessId = null
                tempAudio?.delete()
            }
        }
    }

    /**
     * Identifies the song directly from a freshly downloaded or extracted local media file
     * using offline Chromaprint / AcoustID fingerprinting + acoustic recognition.
     */
    fun identifySongFromSavedDownload() {
        val saved = _uiState.value.savedResult ?: return
        stopInlineSongPreview()
        activeSongScanJob?.cancel()
        activeSongScanJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDetectingSong = true,
                    songDetectionStatus = "Decoding downloaded audio track for Chromaprint scan...",
                    songDetectionNotice = null,
                )
            }
            try {
                val decoded = AudioPcmDecoder.decodeToPcm(
                    context = getApplication(),
                    uri = saved.uri,
                    startMs = 0L,
                    maxDurationMs = 20_000L,
                )
                if (decoded == null || !decoded.audioInfo.hasAudioTrack || decoded.left.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isDetectingSong = false,
                            songDetectionStatus = "",
                            songDetectionNotice = "No audio file detected in ${saved.displayName}.",
                        )
                    }
                    return@launch
                }
                val meta = _uiState.value.metadata
                val candidates = if (meta != null) {
                    MusicRecognitionApiClient.extractMusicCandidatesFromMetadata(
                        videoTitle = meta.title,
                        uploader = meta.uploader,
                        embeddedTrack = meta.embeddedTrack,
                        embeddedArtist = meta.embeddedArtist,
                        description = meta.description,
                    )
                } else emptyList()
                val vault = MusicHistoryVaultStore.loadVault(getApplication())
                val result = MusicRecognitionApiClient.recognizeFromPcm(
                    left = decoded.left,
                    right = decoded.right,
                    sampleRateHz = decoded.sampleRateHz,
                    filterMode = AudioDspFilterMode.CLEAN_DENOISE,
                    vaultTracks = vault,
                    sourceLabel = saved.displayName,
                    sourceUrl = meta?.sourceUrl,
                    metadataFallbackCandidates = candidates,
                    onStatus = { s -> _uiState.update { it.copy(songDetectionStatus = s) } },
                )
                result.primarySong?.let { song ->
                    MusicHistoryVaultStore.saveSongToHistory(getApplication(), song)
                }
                _uiState.update {
                    it.copy(
                        isDetectingSong = false,
                        songDetectionStatus = "",
                        detectedSong = result.primarySong ?: it.detectedSong,
                        detectedSongTelemetry = result.telemetry,
                        songDetectionNotice = if (result.primarySong == null) result.diagnosticMessage else null,
                    )
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isDetectingSong = false, songDetectionStatus = "") }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isDetectingSong = false,
                        songDetectionStatus = "",
                        songDetectionNotice = t.message?.take(160) ?: "Could not fingerprint downloaded audio.",
                    )
                }
            }
        }
    }

    fun selectBestAudioAndDownload() {
        val meta = _uiState.value.metadata ?: return
        val audioOpt = meta.qualities.firstOrNull { it.trackType == QualityTrackType.AUDIO } ?: return
        _uiState.update { it.copy(selectedQuality = audioOpt) }
        startDownload()
    }

    fun toggleInlineLyrics() {
        _uiState.update { it.copy(showInlineLyrics = !it.showInlineLyrics) }
    }

    fun toggleInlineSongPreview() {
        val url = _uiState.value.detectedSong?.previewAudioUrl ?: return
        if (_uiState.value.isPlayingInlineSongPreview) {
            stopInlineSongPreview()
            return
        }
        stopInlineSongPreview()
        inlinePreviewJob = viewModelScope.launch(Dispatchers.IO) {
            var createdPlayer: MediaPlayer? = null
            try {
                val player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    setDataSource(url)
                    setOnCompletionListener { mp ->
                        if (inlinePreviewPlayer === mp) {
                            _uiState.update { it.copy(isPlayingInlineSongPreview = false) }
                            inlinePreviewPlayer = null
                        }
                        runCatching { mp.release() }
                    }
                    setOnErrorListener { mp, _, _ ->
                        if (inlinePreviewPlayer === mp) {
                            _uiState.update { it.copy(isPlayingInlineSongPreview = false) }
                            inlinePreviewPlayer = null
                        }
                        runCatching { mp.release() }
                        true
                    }
                    prepare()
                }
                createdPlayer = player
                if (!isActive) {
                    runCatching { player.release() }
                    return@launch
                }
                inlinePreviewPlayer = player
                player.start()
                _uiState.update { it.copy(isPlayingInlineSongPreview = true) }
            } catch (ce: CancellationException) {
                runCatching { createdPlayer?.release() }
                throw ce
            } catch (_: Throwable) {
                runCatching { createdPlayer?.release() }
                _uiState.update { it.copy(isPlayingInlineSongPreview = false) }
            }
        }
    }

    private fun cancelInlineSongScan() {
        activeSongScanProcessId?.let { YoutubeDlMediaEngine.cancelDownload(it) }
        activeSongScanProcessId = null
        activeSongScanJob?.cancel()
        activeSongScanJob = null
    }

    private fun stopInlineSongPreview() {
        inlinePreviewJob?.cancel()
        inlinePreviewJob = null
        runCatching {
            inlinePreviewPlayer?.stop()
            inlinePreviewPlayer?.release()
        }
        inlinePreviewPlayer = null
        _uiState.update { it.copy(isPlayingInlineSongPreview = false) }
    }

    fun dismissRewardedUnlockPrompt() {
        pendingRewardedAction = null
        _uiState.update { it.copy(showRewardedUnlockPrompt = false) }
    }

    fun onRewardedAdEarnedAndProceed() {
        val action = pendingRewardedAction
        pendingRewardedAction = null
        downloadAdGate.onRewardedAdCompleted()
        _uiState.update { it.copy(showRewardedUnlockPrompt = false) }
        when (action) {
            PendingDownloadAction.SINGLE -> startDownload(bypassAdGate = true)
            PendingDownloadAction.BATCH -> startBatchQueue(bypassAdGate = true)
            null -> Unit
        }
    }

    fun onRewardedAdUnavailableProceed() {
        val action = pendingRewardedAction
        pendingRewardedAction = null
        _uiState.update { it.copy(showRewardedUnlockPrompt = false) }
        when (action) {
            PendingDownloadAction.SINGLE -> startDownload(bypassAdGate = true)
            PendingDownloadAction.BATCH -> startBatchQueue(bypassAdGate = true)
            null -> Unit
        }
    }

    fun onSmartLinkAdCompleted() {
        BackgroundDownloadCoordinator.onSmartLinkAdCompleted(getApplication())
        AdMobManager.preloadRewardedAd()
        AdMobManager.preloadStartIoInterstitialAd()
    }

    fun startDownload(bypassAdGate: Boolean = false) {
        val current = _uiState.value
        val metadata = current.metadata
        val quality = current.selectedQuality
        val url = metadata?.sourceUrl ?: current.urlInput.trim()

        if (url.isBlank() || quality == null) {
            _uiState.update { it.copy(errorMessage = "Fetch media info and choose a quality first.") }
            return
        }

        if (!bypassAdGate && downloadAdGate.requiresRewardedAdFor(url)) {
            if (AdMobManager.isRewardedAdReady()) {
                pendingRewardedAction = PendingDownloadAction.SINGLE
                _uiState.update { it.copy(showRewardedUnlockPrompt = true) }
                return
            } else {
                AdMobManager.preloadRewardedAd()
            }
        }

        downloadAdGate.recordDistinctDownload(url)
        if (downloadAdGate.isCycleFull()) {
            AdMobManager.preloadRewardedAd()
        }

        _uiState.update {
            it.copy(
                errorMessage = null,
                showAuthPromptOnError = false,
                savedResult = null,
            )
        }
        BackgroundDownloadCoordinator.clearSingleSavedBanner()
        BackgroundDownloadCoordinator.startSingleBackgroundDownload(
            context = getApplication(),
            originalUrl = url,
            quality = quality,
            titleHint = metadata?.title ?: "clipper_video",
            description = metadata?.description,
        )
    }

    fun cancelActiveTask() {
        activeInfoProcessId?.let { YoutubeDlMediaEngine.cancelDownload(it) }
        activeInfoProcessId = null
        activeJob?.cancel()
        activeJob = null
        BackgroundDownloadCoordinator.cancelSingleDownload()
        _uiState.update {
            it.copy(
                isFetchingInfo = false,
                isDownloading = false,
                downloadProgress = -1f,
                downloadStatusLine = "",
            )
        }
    }

    fun importLocalFile(uri: Uri) {
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isFetchingInfo = true,
                    errorMessage = null,
                    savedResult = null,
                )
            }
            try {
                val probed = localInspector.inspectLocalUri(getApplication(), uri)
                _uiState.update {
                    it.copy(
                        isFetchingInfo = false,
                        localProbed = probed,
                    )
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isFetchingInfo = false) }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isFetchingInfo = false,
                        errorMessage = t.message ?: "Could not inspect selected local file.",
                    )
                }
            }
        }
    }

    fun extractAudioFromLocalFile() {
        val local = _uiState.value.localProbed ?: return
        val localUri = local.localUri ?: return
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDownloading = true,
                    downloadProgress = 0.05f,
                    downloadStatusLine = "Extracting hardware M4A audio...",
                    errorMessage = null,
                    savedResult = null,
                )
            }
            val tempOut = File(getApplication<Application>().cacheDir, "audio_${System.currentTimeMillis()}.m4a")
            try {
                VideoProcessingEngine.extractAudioToM4a(
                    context = getApplication(),
                    inputUri = localUri,
                    outputFile = tempOut,
                    onProgress = { p ->
                        _uiState.update { it.copy(downloadProgress = p) }
                    },
                )
                val baseName = local.fileName.substringBeforeLast('.').ifBlank { "audio_track" }
                val saved = MediaStoreSaver.saveFileToGallery(
                    context = getApplication(),
                    sourceFile = tempOut,
                    displayName = "${baseName}_audio.m4a",
                    mimeType = "audio/mp4",
                    category = SaveCategory.DOCUMENT,
                )
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = 1f,
                        savedResult = saved,
                    )
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isDownloading = false, downloadProgress = -1f) }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        errorMessage = t.message ?: "Audio extraction failed.",
                    )
                }
            } finally {
                tempOut.delete()
            }
        }
    }

    private fun formatFriendlyError(t: Throwable): String {
        val raw = t.message?.trim().orEmpty()
        return when {
            raw.contains("Unable to resolve host", ignoreCase = true) ->
                "Network error: unable to reach the server. Check your internet connection."
            raw.contains("Unsupported URL", ignoreCase = true) ->
                "This URL is not recognized as a downloadable media page."
            raw.isNotBlank() -> raw.lines().lastOrNull { it.isNotBlank() }?.take(220) ?: raw.take(220)
            else -> "Could not process media URL."
        }
    }

    // --- Sequential Batch Queue Management ---

    fun onBatchUrlInputChanged(value: String) {
        _uiState.update { it.copy(batchUrlInput = value, batchNotice = null) }
    }

    fun selectBatchPreset(preset: BatchQualityPreset) {
        _uiState.update { it.copy(batchPreset = preset) }
    }

    fun addUrlsToBatchQueue() {
        val current = _uiState.value
        val parsedUrls = BatchQueueHelper.parseMultipleUrls(current.batchUrlInput)
        if (parsedUrls.isEmpty()) {
            _uiState.update { it.copy(batchNotice = "Enter at least one valid media URL (one per line).") }
            return
        }

        val addedCount = BackgroundDownloadCoordinator.addUrlsToBatchQueue(
            context = getApplication(),
            urls = parsedUrls,
            preset = current.batchPreset,
        )

        if (addedCount == 0) {
            _uiState.update {
                it.copy(
                    batchUrlInput = "",
                    batchNotice = "Those URLs are already waiting in the queue.",
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                batchUrlInput = "",
                batchNotice = null,
            )
        }
    }

    fun removeBatchItem(itemId: String) {
        BackgroundDownloadCoordinator.removeBatchItem(getApplication(), itemId)
    }

    fun retryFailedBatchItems() {
        BackgroundDownloadCoordinator.retryFailedBatchItems(getApplication())
        _uiState.update { it.copy(batchNotice = null) }
    }

    fun clearCompletedBatchItems() {
        BackgroundDownloadCoordinator.clearCompletedBatchItems(getApplication())
    }

    fun clearAllBatchItems() {
        BackgroundDownloadCoordinator.clearAllBatchItems(getApplication())
        _uiState.update { it.copy(batchNotice = null) }
    }

    fun startBatchQueue(bypassAdGate: Boolean = false) {
        if (_uiState.value.isBatchRunning) return
        _uiState.update { it.copy(batchNotice = null) }
        BackgroundDownloadCoordinator.startBatchQueue(getApplication())
    }

    fun stopBatchQueue() {
        BackgroundDownloadCoordinator.stopBatchQueue(getApplication())
    }

    fun updateYtDlpEngine() {
        if (_uiState.value.isUpdatingEngine) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isUpdatingEngine = true,
                    engineUpdateResult = null,
                )
            }
            val result = YoutubeDlMediaEngine.updateYtDlpEngine(getApplication())
            val nowMs = System.currentTimeMillis()
            val succeeded = result.outcome == EngineUpdateOutcome.DONE ||
                result.outcome == EngineUpdateOutcome.ALREADY_UP_TO_DATE
            if (succeeded) {
                enginePrefs.edit().putLong(KEY_YTDLP_LAST_UPDATED_MS, nowMs).apply()
            }
            _uiState.update { current ->
                current.copy(
                    isUpdatingEngine = false,
                    engineUpdateResult = result,
                    engineLastUpdatedAtMs = if (succeeded) nowMs else current.engineLastUpdatedAtMs,
                    isEngineUpdateRecommended = !succeeded,
                )
            }
        }
    }

    override fun onCleared() {
        activeInfoProcessId?.let { YoutubeDlMediaEngine.cancelDownload(it) }
        activeSongScanProcessId?.let { YoutubeDlMediaEngine.cancelDownload(it) }
        stopInlineSongPreview()
        super.onCleared()
    }

    companion object {
        private const val KEY_YTDLP_LAST_UPDATED_MS = "ytdlp_last_updated_ms"
        private const val YTDLP_RECOMMEND_STALE_MS = 7L * 24L * 60L * 60L * 1000L
    }
}
