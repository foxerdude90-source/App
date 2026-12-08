package com.example.ui.features.captions

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.captions.CaptionAlignment
import com.example.core.captions.CaptionBitmapRenderer
import com.example.core.captions.CaptionCue
import com.example.core.captions.CaptionStyle
import com.example.core.captions.DecodedAudioTrack
import com.example.core.captions.SpeechRegion
import com.example.core.captions.SubtitleCodec
import com.example.core.captions.VideoSpeechSyncEngine
import com.example.core.media.DirectMediaFetcher
import com.example.core.media.MediaStoreSaver
import com.example.core.media.ProbedMediaInfo
import com.example.core.media.SaveCategory
import com.example.core.media.SavedMediaResult
import com.example.core.media.VideoProcessingEngine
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
import java.io.FileOutputStream

data class CaptionsUiState(
    val selectedVideo: ProbedMediaInfo? = null,
    val playbackPositionMs: Long = 0L,
    val scriptInput: String = "Create *crisp* studio captions with *ten* custom offline fonts and *vibrant* multi-color highlights.",
    val cues: List<CaptionCue> = SubtitleCodec.autoDistributeScript(
        script = "Create *crisp* studio captions with *ten* custom offline fonts and *vibrant* multi-color highlights.",
        totalDurationMs = 9000L,
        wordsPerCue = 5,
    ),
    val selectedCueId: Long = 1L,
    val style: CaptionStyle = CaptionStyle(),
    val wordsPerCue: Int = 5,
    val syncOffsetMs: Long = 0L,
    val speechRegions: List<SpeechRegion> = emptyList(),
    val waveformEnvelope: List<Float> = emptyList(),
    val isWhisperInstalled: Boolean = false,
    val isSyncingVoice: Boolean = false,
    val syncProgress: Float = 0f,
    val syncStatusLabel: String = "",
    val activeSyncEngineLabel: String = "Attach a video to auto-sync with spoken voice",
    val isDictating: Boolean = false,
    val isExporting: Boolean = false,
    val exportProgress: Float = 0f,
    val exportLabel: String = "",
    val savedResult: SavedMediaResult? = null,
    val errorMessage: String? = null,
) {
    val activePreviewCue: CaptionCue?
        get() {
            if (selectedVideo != null) {
                // Strictly show caption ONLY during its synchronized speech window (clean silence during pauses)
                return cues.firstOrNull { playbackPositionMs in it.startMs..it.endMs }
            }
            return cues.firstOrNull { it.id == selectedCueId } ?: cues.firstOrNull()
        }
}

class CaptionsViewModel(application: Application) : AndroidViewModel(application) {

    private val inspector = DirectMediaFetcher()
    private val _uiState = MutableStateFlow(
        CaptionsUiState(
            isWhisperInstalled = OpenSourceModelHub.isInstalled(application, OpenSourceModelHub.ID_WHISPER_TINY_EN),
        )
    )
    val uiState: StateFlow<CaptionsUiState> = _uiState.asStateFlow()

    private var cachedAudioTrack: DecodedAudioTrack? = null

    fun selectVideoUri(uri: Uri) {
        viewModelScope.launch {
            cachedAudioTrack = null
            _uiState.update {
                it.copy(
                    isSyncingVoice = true,
                    syncProgress = 0.05f,
                    syncStatusLabel = "Extracting video audio track for voice sync...",
                    errorMessage = null,
                )
            }
            try {
                val info = inspector.inspectLocalUri(getApplication(), uri)
                _uiState.update {
                    it.copy(
                        selectedVideo = info,
                        playbackPositionMs = 0L,
                        syncOffsetMs = 0L,
                    )
                }

                // Decode real video PCM audio and locate exact spoken voice bursts
                val decoded = VideoSpeechSyncEngine.decodeVideoAudioToPcm16k(
                    context = getApplication(),
                    videoUri = uri,
                    onProgress = { p ->
                        _uiState.update {
                            it.copy(
                                syncProgress = 0.1f + p * 0.6f,
                                syncStatusLabel = "Analyzing voice activity in audio track...",
                            )
                        }
                    },
                )
                cachedAudioTrack = decoded

                val whisperReady = OpenSourceModelHub.isInstalled(
                    getApplication(),
                    OpenSourceModelHub.ID_WHISPER_TINY_EN,
                )
                if (whisperReady) {
                    val result = VideoSpeechSyncEngine.transcribeVideoWithWhisper(
                        context = getApplication(),
                        decoded = decoded,
                        wordsPerCue = _uiState.value.wordsPerCue,
                        onProgress = { p, msg ->
                            _uiState.update {
                                it.copy(syncProgress = 0.7f + p * 0.3f, syncStatusLabel = msg)
                            }
                        },
                    )
                    if (result.cues.isNotEmpty()) {
                        _uiState.update {
                            it.copy(
                                scriptInput = result.transcript,
                                cues = result.cues,
                                selectedCueId = result.cues.first().id,
                                speechRegions = decoded.speechRegions,
                                waveformEnvelope = decoded.waveformEnvelope,
                                isWhisperInstalled = true,
                                isSyncingVoice = false,
                                syncProgress = 1f,
                                syncStatusLabel = "",
                                activeSyncEngineLabel = "Whisper ASR • ${result.cues.size} voice-synced cues (${decoded.speechRegions.size} speech bursts)",
                            )
                        }
                        return@launch
                    }
                }

                // Instant zero-download Acoustic VAD alignment to exact spoken regions
                val aligned = if (_uiState.value.scriptInput.isNotBlank()) {
                    VideoSpeechSyncEngine.alignScriptToSpeechRegions(
                        script = _uiState.value.scriptInput,
                        speechRegions = decoded.speechRegions,
                        totalDurationMs = decoded.durationMs.coerceAtLeast(info.durationMs),
                        wordsPerCue = _uiState.value.wordsPerCue,
                    )
                } else {
                    _uiState.value.cues
                }

                _uiState.update {
                    it.copy(
                        cues = aligned,
                        selectedCueId = aligned.firstOrNull()?.id ?: 1L,
                        speechRegions = decoded.speechRegions,
                        waveformEnvelope = decoded.waveformEnvelope,
                        isWhisperInstalled = whisperReady,
                        isSyncingVoice = false,
                        syncProgress = 1f,
                        syncStatusLabel = "",
                        activeSyncEngineLabel = "Acoustic VAD Voice Sync • ${decoded.speechRegions.size} spoken regions detected",
                        errorMessage = null,
                    )
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isSyncingVoice = false, syncProgress = 0f, syncStatusLabel = "") }
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSyncingVoice = false,
                        syncProgress = 0f,
                        syncStatusLabel = "",
                        errorMessage = e.message ?: "Failed to analyze video voice track.",
                    )
                }
            }
        }
    }

    /**
     * Downloads Whisper Tiny.en (Sherpa-ONNX) if needed and transcribes the EXACT spoken words
     * from the attached video synced tightly to the audio track.
     */
    fun autoTranscribeVideoSpeech() {
        val video = _uiState.value.selectedVideo
        val uri = video?.localUri
        if (uri == null) {
            _uiState.update { it.copy(errorMessage = "Attach a video first to transcribe its spoken voice.") }
            return
        }
        val context = getApplication<Application>()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSyncingVoice = true,
                    syncProgress = 0.02f,
                    syncStatusLabel = "Preparing Whisper Tiny.en ASR...",
                    errorMessage = null,
                )
            }
            try {
                val spec = OpenSourceModelHub.getSpec(OpenSourceModelHub.ID_WHISPER_TINY_EN)
                    ?: error("Whisper model spec not found.")
                if (!OpenSourceModelHub.isInstalled(context, spec.id)) {
                    OpenSourceModelHub.downloadModel(context, spec) { frac, label ->
                        _uiState.update {
                            it.copy(syncProgress = frac * 0.55f, syncStatusLabel = label)
                        }
                    }
                }
                _uiState.update { it.copy(isWhisperInstalled = true) }

                val decoded = cachedAudioTrack ?: VideoSpeechSyncEngine.decodeVideoAudioToPcm16k(
                    context = context,
                    videoUri = uri,
                    onProgress = { p ->
                        _uiState.update {
                            it.copy(syncProgress = 0.55f + p * 0.15f, syncStatusLabel = "Decoding 16 kHz voice track...")
                        }
                    },
                ).also { cachedAudioTrack = it }

                val result = VideoSpeechSyncEngine.transcribeVideoWithWhisper(
                    context = context,
                    decoded = decoded,
                    wordsPerCue = _uiState.value.wordsPerCue,
                    onProgress = { p, msg ->
                        _uiState.update {
                            it.copy(syncProgress = 0.70f + p * 0.30f, syncStatusLabel = msg)
                        }
                    },
                )
                if (result.cues.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isSyncingVoice = false,
                            syncProgress = 0f,
                            errorMessage = "No clear spoken words detected in the audio track.",
                        )
                    }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        scriptInput = result.transcript,
                        cues = result.cues,
                        selectedCueId = result.cues.first().id,
                        speechRegions = result.speechRegions,
                        waveformEnvelope = result.waveformEnvelope,
                        syncOffsetMs = 0L,
                        isSyncingVoice = false,
                        syncProgress = 1f,
                        syncStatusLabel = "",
                        activeSyncEngineLabel = "Whisper ASR • ${result.cues.size} exact spoken cues synced",
                    )
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isSyncingVoice = false, syncProgress = 0f, syncStatusLabel = "") }
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSyncingVoice = false,
                        syncProgress = 0f,
                        syncStatusLabel = "",
                        errorMessage = e.message ?: "Whisper transcription failed.",
                    )
                }
            }
        }
    }

    /**
     * Aligns the current script directly onto the video's detected spoken voice bursts (zero download).
     */
    fun syncScriptToVideoVoice() {
        val script = _uiState.value.scriptInput.trim()
        if (script.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Enter a script or transcribe speech first.") }
            return
        }
        val decoded = cachedAudioTrack
        val durationMs = decoded?.durationMs
            ?: _uiState.value.selectedVideo?.durationMs?.takeIf { it > 0L }
            ?: (script.split(Regex("\\s+")).size * 520L).coerceAtLeast(4000L)
        val aligned = if (decoded != null && decoded.speechRegions.isNotEmpty()) {
            VideoSpeechSyncEngine.alignScriptToSpeechRegions(
                script = script,
                speechRegions = decoded.speechRegions,
                totalDurationMs = durationMs,
                wordsPerCue = _uiState.value.wordsPerCue,
            )
        } else {
            SubtitleCodec.autoDistributeScript(script, durationMs, wordsPerCue = _uiState.value.wordsPerCue)
        }
        val shifted = if (_uiState.value.syncOffsetMs != 0L) {
            VideoSpeechSyncEngine.shiftCues(aligned, _uiState.value.syncOffsetMs)
        } else {
            aligned
        }
        _uiState.update {
            it.copy(
                cues = shifted,
                selectedCueId = shifted.firstOrNull()?.id ?: 1L,
                activeSyncEngineLabel = if (decoded != null && decoded.speechRegions.isNotEmpty()) {
                    "Acoustic VAD Locked • ${shifted.size} cues aligned to ${decoded.speechRegions.size} voice bursts"
                } else {
                    "Timed ${shifted.size} cues"
                },
                errorMessage = null,
            )
        }
    }

    fun setWordsPerCue(count: Int) {
        val clamped = count.coerceIn(2, 8)
        _uiState.update { it.copy(wordsPerCue = clamped) }
        if (_uiState.value.scriptInput.isNotBlank()) {
            syncScriptToVideoVoice()
        }
    }

    fun nudgeAllCues(deltaMs: Long) {
        _uiState.update { state ->
            state.copy(
                cues = VideoSpeechSyncEngine.shiftCues(state.cues, deltaMs),
                syncOffsetMs = state.syncOffsetMs + deltaMs,
            )
        }
    }

    fun clearVideo() {
        cachedAudioTrack = null
        _uiState.update {
            it.copy(
                selectedVideo = null,
                playbackPositionMs = 0L,
                speechRegions = emptyList(),
                waveformEnvelope = emptyList(),
                syncOffsetMs = 0L,
                activeSyncEngineLabel = "Attach a video to auto-sync with spoken voice",
            )
        }
    }

    fun onPlaybackPositionChanged(positionMs: Long) {
        _uiState.update { it.copy(playbackPositionMs = positionMs) }
    }

    fun onScriptChanged(newScript: String) {
        _uiState.update { it.copy(scriptInput = newScript) }
    }

    fun generateCuesFromScript() {
        syncScriptToVideoVoice()
    }

    fun appendDictatedText(recognizedText: String) {
        if (recognizedText.isBlank()) return
        val combined = buildString {
            val current = _uiState.value.scriptInput.trim()
            if (current.isNotEmpty()) {
                append(current).append(' ')
            }
            append(recognizedText.trim())
        }
        _uiState.update { it.copy(scriptInput = combined, isDictating = false) }
        syncScriptToVideoVoice()
    }

    fun setDictating(active: Boolean) {
        _uiState.update { it.copy(isDictating = active) }
    }

    fun reportError(message: String) {
        _uiState.update { it.copy(errorMessage = message, isDictating = false) }
    }

    fun selectCue(cueId: Long) {
        _uiState.update { it.copy(selectedCueId = cueId) }
    }

    fun updateCueText(cueId: Long, newText: String) {
        _uiState.update { state ->
            state.copy(
                cues = state.cues.map { cue ->
                    if (cue.id == cueId) cue.copy(text = newText) else cue
                }
            )
        }
    }

    fun deleteCue(cueId: Long) {
        _uiState.update { state ->
            val next = state.cues.filterNot { it.id == cueId }
            state.copy(cues = next, selectedCueId = next.firstOrNull()?.id ?: -1L)
        }
    }

    fun addBlankCue() {
        _uiState.update { state ->
            val lastEnd = state.cues.maxOfOrNull { it.endMs } ?: 0L
            val nextId = (state.cues.maxOfOrNull { it.id } ?: 0L) + 1L
            val cue = CaptionCue(
                id = nextId,
                startMs = lastEnd,
                endMs = lastEnd + 2500L,
                text = "New *highlight* line",
            )
            state.copy(cues = state.cues + cue, selectedCueId = nextId)
        }
    }

    fun importSrtUri(uri: Uri) {
        viewModelScope.launch {
            try {
                val content = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }
                        ?: error("Could not read subtitle file.")
                }
                val parsed = SubtitleCodec.parseSubtitles(content)
                if (parsed.isEmpty()) {
                    _uiState.update { it.copy(errorMessage = "No valid SRT/VTT cues found in file.") }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        cues = parsed,
                        selectedCueId = parsed.first().id,
                        scriptInput = parsed.joinToString(" ") { c -> c.text },
                        errorMessage = null,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = e.message ?: "Failed to import SRT.") }
            }
        }
    }

    // Styling Controls
    fun selectFont(fontId: String) {
        _uiState.update { it.copy(style = it.style.copy(fontId = fontId)) }
    }

    fun selectTextColor(color: Color) {
        _uiState.update { it.copy(style = it.style.copy(textColor = color)) }
    }

    fun selectAccentColor(color: Color) {
        _uiState.update { it.copy(style = it.style.copy(accentColor = color)) }
    }

    fun selectBackgroundColor(color: Color) {
        _uiState.update { it.copy(style = it.style.copy(backgroundColor = color)) }
    }

    fun setBackgroundAlpha(alpha: Float) {
        _uiState.update { it.copy(style = it.style.copy(backgroundAlpha = alpha.coerceIn(0f, 1f))) }
    }

    fun setFontSize(sp: Float) {
        _uiState.update { it.copy(style = it.style.copy(fontSizeSp = sp.coerceIn(16f, 44f))) }
    }

    fun setVerticalPosition(pos: Float) {
        _uiState.update { it.copy(style = it.style.copy(verticalPosition = pos.coerceIn(0.15f, 0.88f))) }
    }

    fun toggleStroke() {
        _uiState.update { it.copy(style = it.style.copy(strokeEnabled = !it.style.strokeEnabled)) }
    }

    fun toggleUppercase() {
        _uiState.update { it.copy(style = it.style.copy(uppercase = !it.style.uppercase)) }
    }

    fun setAlignment(alignment: CaptionAlignment) {
        _uiState.update { it.copy(style = it.style.copy(alignment = alignment)) }
    }

    fun exportSrt() {
        val cues = _uiState.value.cues
        if (cues.isEmpty()) return
        viewModelScope.launch {
            try {
                val srtText = SubtitleCodec.serializeToSrt(cues)
                val saved = withContext(Dispatchers.IO) {
                    MediaStoreSaver.saveTextToDownloads(
                        context = getApplication(),
                        content = srtText,
                        displayName = "clipper_captions_${System.currentTimeMillis()}.srt",
                        mimeType = "application/x-subrip",
                    )
                }
                _uiState.update { it.copy(savedResult = saved, errorMessage = null) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = e.message ?: "Failed to export SRT.") }
            }
        }
    }

    fun exportStyledCaptionCard() {
        val activeText = _uiState.value.activePreviewCue?.text ?: _uiState.value.scriptInput
        if (activeText.isBlank()) return
        val style = _uiState.value.style
        val context = getApplication<Application>()

        viewModelScope.launch {
            _uiState.update { it.copy(isExporting = true, exportProgress = 0.5f, exportLabel = "Rendering 1080×1350 caption card...", errorMessage = null) }
            val tempFile = File(context.cacheDir, "caption_card_${System.currentTimeMillis()}.png")
            try {
                val saved = withContext(Dispatchers.Default) {
                    val cardBitmap = CaptionBitmapRenderer.renderStandaloneCardBitmap(context, activeText, style)
                    try {
                        FileOutputStream(tempFile).use { out ->
                            cardBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                            out.flush()
                        }
                    } finally {
                        cardBitmap.recycle()
                    }
                    MediaStoreSaver.saveFileToGallery(
                        context = context,
                        sourceFile = tempFile,
                        displayName = "clipper_card_${System.currentTimeMillis()}.png",
                        mimeType = "image/png",
                        category = SaveCategory.IMAGE,
                    )
                }
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 1f,
                        savedResult = saved,
                    )
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isExporting = false, exportProgress = 0f, exportLabel = "") }
                throw ce
            } catch (e: Exception) {
                _uiState.update { it.copy(isExporting = false, errorMessage = e.message ?: "Card export failed.") }
            } finally {
                tempFile.delete()
            }
        }
    }

    fun exportBurnedVideo() {
        val state = _uiState.value
        val video = state.selectedVideo ?: return
        val uri = video.localUri ?: return
        if (state.cues.isEmpty()) return
        val context = getApplication<Application>()

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isExporting = true,
                    exportProgress = 0f,
                    exportLabel = "Burning styled captions into video...",
                    errorMessage = null,
                    savedResult = null,
                )
            }
            val outFile = File(context.cacheDir, "captioned_${System.currentTimeMillis()}.mp4")
            try {
                VideoProcessingEngine.burnCaptionsIntoVideo(
                    context = context,
                    inputUri = uri,
                    outputFile = outFile,
                    cues = state.cues,
                    style = state.style,
                    videoWidth = video.width,
                    videoHeight = video.height,
                    onProgress = { p ->
                        _uiState.update { it.copy(exportProgress = p, exportLabel = "Burning captions into MP4...") }
                    },
                )
                val baseName = video.fileName.substringBeforeLast('.').ifBlank { "clip" }
                val saved = withContext(Dispatchers.IO) {
                    MediaStoreSaver.saveFileToGallery(
                        context = context,
                        sourceFile = outFile,
                        displayName = "${baseName}_captioned.mp4",
                        mimeType = "video/mp4",
                        category = SaveCategory.VIDEO,
                    )
                }
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        exportProgress = 1f,
                        savedResult = saved,
                    )
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isExporting = false, exportProgress = 0f, exportLabel = "") }
                throw ce
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        errorMessage = e.message ?: "Caption burn-in failed.",
                    )
                }
            } finally {
                outFile.delete()
            }
        }
    }
}
