package com.example.ui.features.music

import android.app.Application
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.media.YoutubeDlMediaEngine
import com.example.core.music.AudioAcousticDspEngine
import com.example.core.music.AudioDspFilterMode
import com.example.core.music.AudioPcmDecoder
import com.example.core.music.BeatAnalysisProfile
import com.example.core.music.ChromaprintEngine
import com.example.core.music.ConstellationHash
import com.example.core.music.DeepResearchReport
import com.example.core.music.DeepResearchStep
import com.example.core.music.DeepSongResearchEngine
import com.example.core.music.DetectedAudioFileInfo
import com.example.core.music.IdentifiedSong
import com.example.core.music.MusicHistoryVaultStore
import com.example.core.music.MusicRecognitionApiClient
import com.example.core.music.MusicalTelemetry
import com.example.core.music.SpectrogramFrameVisual
import com.example.core.music.VaultTrackEntry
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
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

enum class MusicInputMode(val label: String) {
    LIVE_MIC("Live Mic"),
    SOCIAL_URL("Social URL"),
    LOCAL_FILE("Audio / Video"),
}

data class MusicDetectorUiState(
    val inputMode: MusicInputMode = MusicInputMode.LIVE_MIC,
    val urlInput: String = "",
    val lyricInput: String = "",
    val selectedDspMode: AudioDspFilterMode = AudioDspFilterMode.FULL_MIX,
    // Unlimited continuous capture by default (0f = record as long as available until user taps Stop, up to 120s)
    val isContinuousCapture: Boolean = true,
    val listenDurationSec: Float = 120.0f,
    // Loaded PCM clip window controls (supports full-length sample or custom slice)
    val hasLoadedAudio: Boolean = false,
    val loadedSourceTitle: String = "",
    val loadedDurationSec: Float = 0f,
    val windowStartSec: Float = 0f,
    val windowDurationSec: Float = 9.0f,
    val detectedAudioFile: DetectedAudioFileInfo? = null,
    // Live capture & beat-tracking telemetry
    val isListeningMic: Boolean = false,
    val micElapsedSec: Float = 0f,
    val liveRmsLevel: Float = 0f,
    val liveBeatPulse: Float = 0f,
    val liveDetectedBpm: Float = 0f,
    val liveBeatCount: Int = 0,
    val liveSpectrumBars: FloatArray = FloatArray(32),
    val isAnalyzing: Boolean = false,
    val statusLine: String = "",
    val errorMessage: String? = null,
    // DSP preview playback & 30s track preview playback
    val isPlayingDspPreview: Boolean = false,
    val playingPreviewSongId: String? = null,
    // Results + Beat Profile + Deep Research Trace
    val identifiedSong: IdentifiedSong? = null,
    val alternateMatches: List<IdentifiedSong> = emptyList(),
    val telemetry: MusicalTelemetry? = null,
    val beatProfile: BeatAnalysisProfile? = null,
    val researchSteps: List<DeepResearchStep> = emptyList(),
    val researchReport: DeepResearchReport? = null,
    val spectrogram: SpectrogramFrameVisual? = null,
    val lastHashes: List<ConstellationHash> = emptyList(),
    val lastChromaprintSignature: String? = null,
    val lastChromaprintSubfingerprints: List<Int> = emptyList(),
    val diagnosticMessage: String? = null,
    val showLyricsExpanded: Boolean = false,
    // Offline Fingerprint Vault & History
    val history: List<IdentifiedSong> = emptyList(),
    val vaultTracks: List<VaultTrackEntry> = emptyList(),
    val vaultNotice: String? = null,
)

class MusicDetectorViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(
        MusicDetectorUiState(
            history = MusicHistoryVaultStore.loadHistory(application),
            vaultTracks = MusicHistoryVaultStore.loadVault(application),
        ),
    )
    val uiState: StateFlow<MusicDetectorUiState> = _uiState.asStateFlow()

    // In-memory full-length PCM buffer (up to 120s) for multi-window Deep Research, beat tracking & playback
    private var loadedLeft: FloatArray = FloatArray(0)
    private var loadedRight: FloatArray? = null
    private var loadedSampleRateHz: Int = 16000
    private var loadedMetadataCandidates: List<MusicRecognitionApiClient.ParsedMusicCandidate> = emptyList()
    private var loadedSourceUrl: String? = null

    private val stopMicSignal = AtomicBoolean(false)
    private var activeScanJob: Job? = null
    private var activeProcessId: String? = null
    private var dspPreviewJob: Job? = null
    private var songPreviewJob: Job? = null
    private var previewPlayer: MediaPlayer? = null

    fun selectInputMode(mode: MusicInputMode) {
        _uiState.update { it.copy(inputMode = mode, errorMessage = null, vaultNotice = null) }
    }

    fun onUrlInputChanged(url: String) {
        _uiState.update { it.copy(urlInput = url, errorMessage = null) }
    }

    fun onLyricInputChanged(phrase: String) {
        _uiState.update { it.copy(lyricInput = phrase, errorMessage = null) }
    }

    /**
     * Appends a newly spoken/sung lyric line onto the detailed lyric capture transcript
     * so users can capture full choruses or verses instead of overwriting a single phrase.
     */
    fun appendCapturedLyrics(spokenLine: String) {
        val clean = spokenLine.trim()
        if (clean.isBlank()) return
        _uiState.update { st ->
            val updated = if (st.lyricInput.isBlank()) clean else "${st.lyricInput.trim()}\n$clean"
            st.copy(lyricInput = updated, errorMessage = null)
        }
    }

    fun clearCapturedLyrics() {
        _uiState.update { it.copy(lyricInput = "", errorMessage = null) }
    }

    fun selectDspMode(mode: AudioDspFilterMode) {
        _uiState.update { it.copy(selectedDspMode = mode) }
        if (loadedLeft.isNotEmpty() && !_uiState.value.isAnalyzing) {
            refreshSpectrogramForCurrentWindow()
        }
    }

    /**
     * Sets live mic capture limit:
     *  - `continuous = true`: captures as long as available (up to 120s) until user taps Stop & Research.
     *  - `continuous = false`: auto-stops after `sec` seconds (e.g. 12s, 30s, 60s) and immediately runs Deep Research.
     */
    fun setCaptureMode(continuous: Boolean, durationSec: Float = 120f) {
        _uiState.update {
            it.copy(
                isContinuousCapture = continuous,
                listenDurationSec = if (continuous) 120f else durationSec.coerceIn(5f, 120f),
            )
        }
    }

    fun setListenDurationSec(sec: Float) {
        _uiState.update {
            it.copy(
                isContinuousCapture = false,
                listenDurationSec = sec.coerceIn(5f, 120f),
            )
        }
    }

    fun setWindowStartSec(startSec: Float) {
        val maxStart = (_uiState.value.loadedDurationSec - 2.0f).coerceAtLeast(0f)
        val clamped = startSec.coerceIn(0f, maxStart)
        _uiState.update { it.copy(windowStartSec = clamped) }
    }

    fun setWindowDurationSec(durationSec: Float) {
        val maxDur = _uiState.value.loadedDurationSec.coerceAtLeast(12f)
        val clamped = durationSec.coerceIn(3.0f, maxDur)
        _uiState.update { it.copy(windowDurationSec = clamped) }
    }

    fun toggleLyricsExpanded() {
        _uiState.update { it.copy(showLyricsExpanded = !it.showLyricsExpanded) }
    }

    fun preloadSocialUrlAndScan(url: String) {
        _uiState.update {
            it.copy(
                inputMode = MusicInputMode.SOCIAL_URL,
                urlInput = url,
                errorMessage = null,
            )
        }
        scanSocialUrl()
    }

    /**
     * Automatically locks onto the highest-musicality 8–10s hook inside the loaded full audio buffer.
     */
    fun autoSelectBestMusicalWindow() {
        if (loadedLeft.isEmpty()) return
        viewModelScope.launch(Dispatchers.Default) {
            val mono = if (loadedRight != null && loadedRight!!.size == loadedLeft.size) {
                FloatArray(loadedLeft.size) { i -> 0.5f * (loadedLeft[i] + loadedRight!![i]) }
            } else {
                loadedLeft
            }
            val winSec = minOf(9.0f, _uiState.value.loadedDurationSec.coerceAtLeast(3.0f))
            val best = AudioAcousticDspEngine.selectBestMusicWindow(mono, loadedSampleRateHz, winSec)
            _uiState.update {
                it.copy(
                    windowStartSec = best.startSec,
                    windowDurationSec = best.durationSec.coerceIn(3.0f, 12.0f),
                    diagnosticMessage = "Auto-locked onto strongest musical hook at ${String.format(Locale.US, "%.1f", best.startSec)}s (${String.format(Locale.US, "%.1f", best.durationSec)}s).",
                )
            }
            refreshSpectrogramForCurrentWindow()
        }
    }

    /**
     * Mode 1: Continuous / Unlimited Live Microphone Listening via Android `AudioRecord`.
     * Captures as long as available (up to 120s) with live beat pulse, live BPM & 32-band FFT spectrum,
     * then launches the full 6-stage Deep Internal Research Engine on the entire captured sample!
     */
    fun startLiveMicDetection() {
        stopPreviewPlayers()
        activeScanJob?.cancel()
        stopMicSignal.set(false)

        activeScanJob = viewModelScope.launch {
            val continuous = _uiState.value.isContinuousCapture
            val maxSec = if (continuous) 120f else _uiState.value.listenDurationSec.coerceIn(5f, 120f)
            _uiState.update {
                it.copy(
                    isListeningMic = true,
                    isAnalyzing = false,
                    micElapsedSec = 0f,
                    liveRmsLevel = 0f,
                    liveBeatPulse = 0f,
                    liveDetectedBpm = 0f,
                    liveBeatCount = 0,
                    errorMessage = null,
                    diagnosticMessage = null,
                    identifiedSong = null,
                    alternateMatches = emptyList(),
                    researchSteps = emptyList(),
                    researchReport = null,
                    statusLine = if (continuous) {
                        "Listening continuously (tap Stop & Research whenever ready)..."
                    } else {
                        "Listening via microphone (up to ${maxSec.toInt()}s)..."
                    },
                )
            }
            try {
                val pcm = AudioPcmDecoder.recordMicrophoneUntilStopped(
                    maxDurationSec = maxSec,
                    sampleRateHz = 16000,
                    shouldStop = { stopMicSignal.get() },
                    onLiveMeter = { elapsed, rms, bars, beatPulse, liveBpm, beatCount ->
                        _uiState.update {
                            it.copy(
                                micElapsedSec = elapsed,
                                liveRmsLevel = rms,
                                liveSpectrumBars = bars,
                                liveBeatPulse = beatPulse,
                                liveDetectedBpm = liveBpm,
                                liveBeatCount = beatCount,
                            )
                        }
                    },
                )
                if (pcm.size < 16000 * 2) {
                    _uiState.update {
                        it.copy(
                            isListeningMic = false,
                            isAnalyzing = false,
                            statusLine = "",
                            errorMessage = "Captured clip was under 2 seconds. Let the song play a few seconds before stopping.",
                        )
                    }
                    return@launch
                }

                loadedLeft = pcm
                loadedRight = null
                loadedSampleRateHz = 16000
                loadedMetadataCandidates = emptyList()
                loadedSourceUrl = null
                val durSec = pcm.size / 16000f

                _uiState.update {
                    it.copy(
                        isListeningMic = false,
                        isAnalyzing = true,
                        hasLoadedAudio = true,
                        loadedSourceTitle = "Live Mic (${String.format(Locale.US, "%.1f", durSec)}s)",
                        loadedDurationSec = durSec,
                        windowStartSec = 0f,
                        windowDurationSec = minOf(9.0f, durSec.coerceAtLeast(3.0f)),
                        detectedAudioFile = DetectedAudioFileInfo(
                            hasAudioTrack = true,
                            codec = "PCM16",
                            containerExt = "wav",
                            sampleRateHz = 16000,
                            channels = 1,
                            note = "Live Full-Length Mic Capture (${String.format(Locale.US, "%.1f", durSec)}s)",
                        ),
                        statusLine = "Starting Deep Internal Research on ${String.format(Locale.US, "%.1f", durSec)}s sample...",
                    )
                }
                runDeepResearchOnCurrentBuffer(useFullBuffer = true, sourceLabel = "Live Microphone")
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isListeningMic = false, isAnalyzing = false, statusLine = "") }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isListeningMic = false,
                        isAnalyzing = false,
                        errorMessage = t.message ?: "Microphone capture failed.",
                    )
                }
            }
        }
    }

    /**
     * Gracefully finishes continuous live mic recording RIGHT NOW keeping all captured audio
     * and immediately kicks off the Deep Internal Research Engine!
     */
    fun stopMicAndStartResearch() {
        if (_uiState.value.isListeningMic) {
            stopMicSignal.set(true)
            _uiState.update { it.copy(statusLine = "Finishing capture & starting Deep Internal Research...") }
        }
    }

    /**
     * Mode 2: Inspect a Social Media URL -> Extract full available audio sample (up to 90s)
     * -> Analyze beats, rhythm & multi-window fingerprints -> Deep Internal Research!
     */
    fun scanSocialUrl() {
        val rawUrl = _uiState.value.urlInput.trim()
        if (rawUrl.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Paste a YouTube, Shorts, Reels, TikTok, or social video link first.") }
            return
        }
        stopPreviewPlayers()
        activeScanJob?.cancel()
        val procId = "clipper_music_url_${UUID.randomUUID()}"
        activeProcessId = procId

        activeScanJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAnalyzing = true,
                    isListeningMic = false,
                    errorMessage = null,
                    diagnosticMessage = null,
                    identifiedSong = null,
                    alternateMatches = emptyList(),
                    detectedAudioFile = null,
                    researchSteps = emptyList(),
                    researchReport = null,
                    statusLine = "Inspecting social media streams & embedded audio tracks...",
                )
            }
            var tempAudioFile: File? = null
            try {
                val meta = YoutubeDlMediaEngine.fetchMediaMetadata(getApplication(), rawUrl)
                val primaryAudio = meta.detectedAudioStreams.firstOrNull()
                    ?: DetectedAudioFileInfo(hasAudioTrack = meta.hasAudioTrack)
                loadedSourceUrl = meta.sourceUrl
                loadedMetadataCandidates = MusicRecognitionApiClient.extractMusicCandidatesFromMetadata(
                    videoTitle = meta.title,
                    uploader = meta.uploader,
                    embeddedTrack = meta.embeddedTrack,
                    embeddedArtist = meta.embeddedArtist,
                    description = meta.description,
                )

                _uiState.update {
                    it.copy(
                        detectedAudioFile = primaryAudio,
                        loadedSourceTitle = meta.title,
                    )
                }

                if (!meta.hasAudioTrack) {
                    _uiState.update {
                        it.copy(
                            isAnalyzing = false,
                            hasLoadedAudio = false,
                            statusLine = "",
                            diagnosticMessage = "No audio file detected inside this video/short (video-only stream).",
                        )
                    }
                    return@launch
                }

                _uiState.update { it.copy(statusLine = "Extracting full available audio sample (up to 90s)...") }
                tempAudioFile = YoutubeDlMediaEngine.extractAudioSampleFile(
                    context = getApplication(),
                    originalUrl = meta.sourceUrl,
                    processId = procId,
                    maxDurationSec = 90,
                )

                _uiState.update { it.copy(statusLine = "Decoding full audio stream to PCM...") }
                val decoded = AudioPcmDecoder.decodeToPcm(
                    context = getApplication(),
                    file = tempAudioFile,
                    startMs = 0L,
                    maxDurationMs = 90_000L,
                )

                if (decoded == null || !decoded.audioInfo.hasAudioTrack || decoded.left.isEmpty()) {
                    val metaMatches = MusicRecognitionApiClient.quickIdentifyFromSocialMetadata(
                        videoTitle = meta.title,
                        uploader = meta.uploader,
                        embeddedTrack = meta.embeddedTrack,
                        embeddedArtist = meta.embeddedArtist,
                        description = meta.description,
                        sourceUrl = meta.sourceUrl,
                    )
                    val first = metaMatches.firstOrNull()
                    val updatedHistory = if (first != null) {
                        MusicHistoryVaultStore.saveSongToHistory(getApplication(), first)
                    } else _uiState.value.history

                    _uiState.update {
                        it.copy(
                            isAnalyzing = false,
                            identifiedSong = first,
                            alternateMatches = metaMatches.drop(1),
                            history = updatedHistory,
                            statusLine = "",
                            diagnosticMessage = if (first != null) {
                                "Identified from video music credits."
                            } else {
                                "Audio file detected (${primaryAudio.summaryLine()}), but PCM decode produced no samples."
                            },
                        )
                    }
                    return@launch
                }

                loadedLeft = decoded.left
                loadedRight = decoded.right
                loadedSampleRateHz = decoded.sampleRateHz
                val durSec = decoded.left.size.toFloat() / decoded.sampleRateHz.toFloat()

                _uiState.update {
                    it.copy(
                        hasLoadedAudio = true,
                        loadedDurationSec = durSec,
                        windowStartSec = 0f,
                        windowDurationSec = minOf(9.0f, durSec.coerceAtLeast(3.0f)),
                        detectedAudioFile = primaryAudio.copy(
                            sampleRateHz = if (primaryAudio.sampleRateHz > 0) primaryAudio.sampleRateHz else decoded.sampleRateHz,
                            channels = if (primaryAudio.channels > 0) primaryAudio.channels else decoded.audioInfo.channels,
                        ),
                    )
                }

                runDeepResearchOnCurrentBuffer(
                    useFullBuffer = true,
                    sourceLabel = meta.extractorName ?: "Social URL",
                )
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isAnalyzing = false, statusLine = "Scan cancelled") }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        statusLine = "",
                        errorMessage = t.message?.take(200) ?: "Could not scan social media URL.",
                    )
                }
            } finally {
                if (activeProcessId == procId) activeProcessId = null
                tempAudioFile?.delete()
            }
        }
    }

    /**
     * Mode 3: Load any Local Video or Audio File -> Decode up to 120s full available PCM -> Deep Research!
     */
    fun loadLocalFileAndScan(uri: Uri, displayName: String) {
        stopPreviewPlayers()
        activeScanJob?.cancel()
        activeScanJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    inputMode = MusicInputMode.LOCAL_FILE,
                    isAnalyzing = true,
                    errorMessage = null,
                    diagnosticMessage = null,
                    identifiedSong = null,
                    alternateMatches = emptyList(),
                    researchSteps = emptyList(),
                    researchReport = null,
                    statusLine = "Inspecting & decoding full local audio (up to 120s)...",
                )
            }
            try {
                val decoded = AudioPcmDecoder.decodeToPcm(
                    context = getApplication(),
                    uri = uri,
                    startMs = 0L,
                    maxDurationMs = 120_000L,
                )
                if (decoded == null || !decoded.audioInfo.hasAudioTrack || decoded.left.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isAnalyzing = false,
                            hasLoadedAudio = false,
                            detectedAudioFile = DetectedAudioFileInfo(hasAudioTrack = false),
                            statusLine = "",
                            diagnosticMessage = "No audio file detected in $displayName.",
                        )
                    }
                    return@launch
                }

                loadedLeft = decoded.left
                loadedRight = decoded.right
                loadedSampleRateHz = decoded.sampleRateHz
                // Also extract clean title hints from filename (ignoring generic IMG_/VID_/REC_ names)
                val cleanName = displayName.substringBeforeLast('.')
                loadedMetadataCandidates = if (!cleanName.matches(Regex("""(?i)^(vid|img|aud|rec|screen|clip|recording|whatsapp|audio|video)[_\-\s\d]+$"""))) {
                    MusicRecognitionApiClient.extractMusicCandidatesFromMetadata(
                        videoTitle = cleanName,
                        uploader = null,
                        embeddedTrack = null,
                        embeddedArtist = null,
                        description = null,
                    )
                } else emptyList()
                loadedSourceUrl = null
                val durSec = decoded.left.size.toFloat() / decoded.sampleRateHz.toFloat()

                _uiState.update {
                    it.copy(
                        hasLoadedAudio = true,
                        loadedSourceTitle = displayName,
                        loadedDurationSec = durSec,
                        windowStartSec = 0f,
                        windowDurationSec = minOf(9.0f, durSec.coerceAtLeast(3.0f)),
                        detectedAudioFile = decoded.audioInfo,
                    )
                }
                runDeepResearchOnCurrentBuffer(useFullBuffer = true, sourceLabel = displayName)
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isAnalyzing = false, statusLine = "Cancelled") }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        statusLine = "",
                        errorMessage = t.message ?: "Failed to decode local file audio.",
                    )
                }
            }
        }
    }

    /**
     * Re-scans either the selected clip window or the entire full captured sample with Deep Internal Research.
     */
    fun rescanSelectedWindow(fullSample: Boolean = false) {
        if (loadedLeft.isEmpty()) return
        stopPreviewPlayers()
        activeScanJob?.cancel()
        activeScanJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAnalyzing = true,
                    errorMessage = null,
                    diagnosticMessage = null,
                    researchSteps = emptyList(),
                    researchReport = null,
                    statusLine = if (fullSample) {
                        "Starting Deep Internal Research across full ${String.format(Locale.US, "%.1f", it.loadedDurationSec)}s sample..."
                    } else {
                        "Scanning selected ${String.format(Locale.US, "%.1f", it.windowDurationSec)}s clip with ${it.selectedDspMode.label}..."
                    },
                )
            }
            runDeepResearchOnCurrentBuffer(
                useFullBuffer = fullSample,
                sourceLabel = _uiState.value.loadedSourceTitle.ifBlank { "Captured Audio" },
            )
        }
    }

    /**
     * Runs Deep Internal Research combining all captured detailed lyrics + any loaded audio & beat profile!
     */
    fun searchByVocalLyrics(overridePhrase: String? = null) {
        val phrase = (overridePhrase ?: _uiState.value.lyricInput).trim()
        if (phrase.length < 4 && loadedLeft.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Type or dictate at least a short lyric phrase (4+ characters).") }
            return
        }
        stopPreviewPlayers()
        activeScanJob?.cancel()
        activeScanJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    lyricInput = phrase,
                    isAnalyzing = true,
                    errorMessage = null,
                    diagnosticMessage = null,
                    researchSteps = emptyList(),
                    researchReport = null,
                    statusLine = if (loadedLeft.isNotEmpty()) {
                        "Running Deep Research combining your audio, beats & captured lyrics..."
                    } else {
                        "Running Deep Lyric Research across LRCLIB, Deezer, iTunes & MusicBrainz..."
                    },
                )
            }
            try {
                runDeepResearchOnCurrentBuffer(
                    useFullBuffer = true,
                    sourceLabel = if (loadedLeft.isNotEmpty()) {
                        _uiState.value.loadedSourceTitle.ifBlank { "Audio + Lyrics" }
                    } else {
                        "Detailed Lyrics"
                    },
                )
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isAnalyzing = false, statusLine = "") }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        statusLine = "",
                        errorMessage = t.message ?: "Deep lyric research failed.",
                    )
                }
            }
        }
    }

    fun toggleDspAudioPreview() {
        if (_uiState.value.isPlayingDspPreview) {
            dspPreviewJob?.cancel()
            dspPreviewJob = null
            _uiState.update { it.copy(isPlayingDspPreview = false) }
            return
        }
        if (loadedLeft.isEmpty()) return
        stopPreviewPlayers()
        dspPreviewJob = viewModelScope.launch {
            _uiState.update { it.copy(isPlayingDspPreview = true) }
            try {
                val (sliceL, sliceR) = sliceCurrentWindow(useFullBuffer = false)
                val conditioned = withContext(Dispatchers.Default) {
                    AudioAcousticDspEngine.applyDspConditioning(
                        left = sliceL,
                        right = sliceR,
                        sampleRateHz = loadedSampleRateHz,
                        mode = _uiState.value.selectedDspMode,
                    )
                }
                AudioPcmDecoder.playPcmSamples(
                    samples = conditioned,
                    sampleRateHz = loadedSampleRateHz,
                    onFinished = {
                        _uiState.update { it.copy(isPlayingDspPreview = false) }
                    },
                )
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isPlayingDspPreview = false) }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isPlayingDspPreview = false,
                        errorMessage = t.message ?: "Audio preview playback failed.",
                    )
                }
            }
        }
    }

    fun toggleSongPreviewPlayback(song: IdentifiedSong) {
        val url = song.previewAudioUrl ?: return
        if (_uiState.value.playingPreviewSongId == song.id) {
            stopSongPreviewPlayer()
            return
        }
        stopPreviewPlayers()
        songPreviewJob = viewModelScope.launch(Dispatchers.IO) {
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
                        if (previewPlayer === mp) {
                            _uiState.update { it.copy(playingPreviewSongId = null) }
                            previewPlayer = null
                        }
                        runCatching { mp.release() }
                    }
                    setOnErrorListener { mp, _, _ ->
                        if (previewPlayer === mp) {
                            _uiState.update { it.copy(playingPreviewSongId = null) }
                            previewPlayer = null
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
                previewPlayer = player
                player.start()
                _uiState.update { it.copy(playingPreviewSongId = song.id) }
            } catch (ce: CancellationException) {
                runCatching { createdPlayer?.release() }
                throw ce
            } catch (err: Throwable) {
                runCatching { createdPlayer?.release() }
                _uiState.update {
                    it.copy(
                        playingPreviewSongId = null,
                        errorMessage = "Preview stream unavailable: ${err.message?.take(80)}",
                    )
                }
            }
        }
    }

    fun saveCurrentAudioToVault(customTitle: String, customArtist: String) {
        val hashes = _uiState.value.lastHashes
        val cpSig = _uiState.value.lastChromaprintSignature
        val cpSubs = _uiState.value.lastChromaprintSubfingerprints
        val title = customTitle.trim().ifBlank { _uiState.value.identifiedSong?.title ?: _uiState.value.loadedSourceTitle }
        val artist = customArtist.trim().ifBlank { _uiState.value.identifiedSong?.artist ?: "Unknown Artist" }
        if (hashes.isEmpty() && cpSubs.isEmpty()) {
            _uiState.update { it.copy(vaultNotice = "Analyze or load an audio clip first to save it to your Offline Vault.") }
            return
        }
        if (MusicHistoryVaultStore.isGenericCaptureLabel(title, artist)) {
            _uiState.update { it.copy(vaultNotice = "Enter the real song title before saving to your Offline Vault.") }
            return
        }
        val entry = VaultTrackEntry(
            id = "vt_${UUID.randomUUID().toString().take(8)}",
            title = title,
            artist = artist,
            durationSec = _uiState.value.loadedDurationSec,
            sampleRateHz = 11025,
            createdAtEpochMs = System.currentTimeMillis(),
            hashes = hashes,
            chromaprintSignature = cpSig,
            chromaprintSubfingerprints = cpSubs,
        )
        val updated = MusicHistoryVaultStore.saveTrackToVault(getApplication(), entry)
        _uiState.update {
            it.copy(
                vaultTracks = updated,
                vaultNotice = "Saved \"$title\" to Offline Vault.",
            )
        }
    }

    fun deleteHistoryItem(songId: String) {
        val updated = MusicHistoryVaultStore.deleteHistoryItem(getApplication(), songId)
        _uiState.update { it.copy(history = updated) }
    }

    fun deleteVaultTrack(trackId: String) {
        val updated = MusicHistoryVaultStore.deleteVaultTrack(getApplication(), trackId)
        _uiState.update { it.copy(vaultTracks = updated) }
    }

    fun selectAlternateMatch(song: IdentifiedSong) {
        viewModelScope.launch {
            val enriched = MusicRecognitionApiClient.enrichSongWithFreeApis(song)
            val updatedHistory = MusicHistoryVaultStore.saveSongToHistory(getApplication(), enriched)
            _uiState.update {
                it.copy(
                    identifiedSong = enriched,
                    history = updatedHistory,
                )
            }
        }
    }

    fun cancelActiveScan() {
        stopMicSignal.set(true)
        activeProcessId?.let { YoutubeDlMediaEngine.cancelDownload(it) }
        activeProcessId = null
        activeScanJob?.cancel()
        activeScanJob = null
        _uiState.update { it.copy(isListeningMic = false, isAnalyzing = false, statusLine = "") }
    }

    private suspend fun runDeepResearchOnCurrentBuffer(
        useFullBuffer: Boolean,
        sourceLabel: String,
    ) {
        val (sliceL, sliceR) = sliceCurrentWindow(useFullBuffer)
        val stateSnap = _uiState.value
        val result = DeepSongResearchEngine.runDeepResearch(
            context = getApplication(),
            left = sliceL,
            right = sliceR,
            sampleRateHz = loadedSampleRateHz,
            filterMode = stateSnap.selectedDspMode,
            vaultTracks = stateSnap.vaultTracks,
            sourceLabel = sourceLabel,
            sourceUrl = loadedSourceUrl,
            windowStartSec = if (useFullBuffer) 0f else stateSnap.windowStartSec,
            metadataFallbackCandidates = loadedMetadataCandidates,
            detailedLyrics = stateSnap.lyricInput,
            onStatus = { status -> _uiState.update { it.copy(statusLine = status) } },
            onResearchStepsUpdate = { steps -> _uiState.update { it.copy(researchSteps = steps) } },
        )

        val updatedHistory = if (result.primarySong != null) {
            MusicHistoryVaultStore.saveSongToHistory(getApplication(), result.primarySong)
        } else {
            _uiState.value.history
        }

        _uiState.update {
            it.copy(
                isAnalyzing = false,
                statusLine = "",
                identifiedSong = result.primarySong,
                alternateMatches = result.alternates,
                telemetry = result.telemetry ?: it.telemetry,
                beatProfile = result.beatProfile ?: it.beatProfile,
                researchReport = result.researchReport,
                researchSteps = result.researchReport?.steps ?: it.researchSteps,
                spectrogram = result.spectrogram ?: it.spectrogram,
                lastHashes = result.constellationHashes.ifEmpty { it.lastHashes },
                lastChromaprintSignature = result.chromaprintSignature ?: it.lastChromaprintSignature,
                lastChromaprintSubfingerprints = result.chromaprintSubfingerprints.ifEmpty { it.lastChromaprintSubfingerprints },
                diagnosticMessage = result.diagnosticMessage,
                history = updatedHistory,
            )
        }
    }

    private fun refreshSpectrogramForCurrentWindow() {
        viewModelScope.launch(Dispatchers.Default) {
            val (sliceL, sliceR) = sliceCurrentWindow(useFullBuffer = false)
            if (sliceL.isEmpty()) return@launch
            val conditioned = AudioAcousticDspEngine.applyDspConditioning(
                left = sliceL,
                right = sliceR,
                sampleRateHz = loadedSampleRateHz,
                mode = _uiState.value.selectedDspMode,
            )
            val fp = AudioAcousticDspEngine.extractConstellationFingerprint(conditioned, loadedSampleRateHz)
            val cp = ChromaprintEngine.computeFingerprint(conditioned, loadedSampleRateHz)
            val bp = AudioAcousticDspEngine.analyzeBeatGridAndRhythm(conditioned, loadedSampleRateHz)
            val tel = AudioAcousticDspEngine.analyzeMusicalTelemetry(
                samples = conditioned,
                sampleRateHz = loadedSampleRateHz,
                constellation = fp,
                windowStartSec = _uiState.value.windowStartSec,
            )
            _uiState.update {
                it.copy(
                    spectrogram = fp.spectrogram,
                    telemetry = tel,
                    beatProfile = bp,
                    lastHashes = fp.hashes,
                    lastChromaprintSignature = cp.encodedSignature.takeIf { s -> s.isNotBlank() },
                    lastChromaprintSubfingerprints = cp.subfingerprints.toList(),
                )
            }
        }
    }

    private fun sliceCurrentWindow(useFullBuffer: Boolean): Pair<FloatArray, FloatArray?> {
        if (loadedLeft.isEmpty()) return FloatArray(0) to null
        if (useFullBuffer) return loadedLeft to loadedRight
        val startIdx = (_uiState.value.windowStartSec * loadedSampleRateHz).toInt()
            .coerceIn(0, (loadedLeft.size - 1).coerceAtLeast(0))
        val length = (_uiState.value.windowDurationSec * loadedSampleRateHz).toInt()
            .coerceAtLeast(loadedSampleRateHz * 2)
        val endIdx = (startIdx + length).coerceAtMost(loadedLeft.size)
        if (endIdx <= startIdx) return loadedLeft to loadedRight
        val lSlice = loadedLeft.copyOfRange(startIdx, endIdx)
        val rSlice = loadedRight?.let { r ->
            if (r.size >= endIdx) r.copyOfRange(startIdx, endIdx) else null
        }
        return lSlice to rSlice
    }

    private fun stopSongPreviewPlayer() {
        songPreviewJob?.cancel()
        songPreviewJob = null
        runCatching {
            previewPlayer?.stop()
            previewPlayer?.release()
        }
        previewPlayer = null
        _uiState.update { it.copy(playingPreviewSongId = null) }
    }

    private fun stopPreviewPlayers() {
        dspPreviewJob?.cancel()
        dspPreviewJob = null
        _uiState.update { it.copy(isPlayingDspPreview = false) }
        stopSongPreviewPlayer()
    }

    override fun onCleared() {
        stopMicSignal.set(true)
        activeProcessId?.let { YoutubeDlMediaEngine.cancelDownload(it) }
        activeScanJob?.cancel()
        stopPreviewPlayers()
        super.onCleared()
    }
}
