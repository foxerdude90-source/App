package com.example.ui.features.voice

import android.app.Application
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.media.MediaStoreSaver
import com.example.core.media.SaveCategory
import com.example.core.media.SavedMediaResult
import com.example.core.voice.AudioBitDepth
import com.example.core.voice.CloneEmotionStyle
import com.example.core.voice.ClonedVoiceAnalysis
import com.example.core.voice.GithubVoiceModelCatalog
import com.example.core.voice.GithubVoiceModelManager
import com.example.core.voice.GithubVoiceModelPack
import com.example.core.voice.ModelPackStatus
import com.example.core.voice.NeuralTtsEngine
import com.example.core.voice.OpenVoiceAccentPreset
import com.example.core.voice.PhrasingStyle
import com.example.core.voice.Qwen3ParamSize
import com.example.core.voice.StudioRoomPreset
import com.example.core.voice.VoiceCategory
import com.example.core.voice.VoiceEngineBackend
import com.example.core.voice.VoiceEngineFilter
import com.example.core.voice.VoiceGenerationParams
import com.example.core.voice.VoicePresetCatalog
import com.example.core.voice.VoiceProfile
import com.example.core.voice.VoiceStudioDspEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

data class VoiceUiState(
    val voices: List<VoiceProfile> = VoicePresetCatalog.builtInVoices,
    val selectedEngineFilter: VoiceEngineFilter = VoiceEngineFilter.ALL,
    val selectedCategory: VoiceCategory = VoiceCategory.ALL,
    val selectedVoiceId: String = VoicePresetCatalog.builtInVoices.first().id,
    val scriptText: String = "Welcome to Clipper Neural Voice Studio. Every voice renders pure, uncompressed PCM audio with zero dynamic compression.",
    val params: VoiceGenerationParams = VoiceGenerationParams(),
    // Open-source GitHub model packs (Kokoro-82M & Piper VITS via sherpa-onnx)
    val modelPacks: List<ModelPackStatus> = emptyList(),
    val showModelsDrawer: Boolean = true,
    // Self-hosted zero-shot clone server configuration (Qwen3-TTS, Chatterbox Turbo, OpenVoice v2, CosyVoice 3, XTTS-v2)
    val qwen3ServerUrl: String = "",
    val chatterboxServerUrl: String = "",
    val openVoiceServerUrl: String = "",
    val cosyVoiceServerUrl: String = "",
    val xttsServerUrl: String = "",
    val activeReferenceWavPath: String? = null,
    val activeReferenceLabel: String? = null,
    // Voice cloning state (Mic & File Upload)
    val cloneNameInput: String = "",
    val isRecordingMic: Boolean = false,
    val micLevel: Float = 0f,
    val micElapsedSec: Int = 0,
    val isAnalyzingClone: Boolean = false,
    val lastCloneAnalysis: ClonedVoiceAnalysis? = null,
    // Speech synthesis & playback state
    val isGenerating: Boolean = false,
    val generationProgress: Float = 0f,
    val generationStatusLabel: String = "",
    val generatedWavFile: File? = null,
    val generatedDurationMs: Long = 0L,
    val generatedSampleRateHz: Int = 24000,
    val generatedBitsPerSample: Int = 24,
    val generatedEngineUsed: VoiceEngineBackend? = null,
    val generatedWaveform: List<Float> = emptyList(),
    val isPlaying: Boolean = false,
    val playbackProgress: Float = 0f,
    val savedResult: SavedMediaResult? = null,
    val errorMessage: String? = null,
) {
    val selectedVoice: VoiceProfile
        get() = voices.firstOrNull { it.id == selectedVoiceId } ?: voices.first()

    val installedPackIds: Set<String>
        get() = modelPacks.filter { it.isInstalled }.map { it.pack.id }.toSet()

    val isSelectedVoiceReadyLocally: Boolean
        get() {
            val v = selectedVoice
            return when (v.engine) {
                VoiceEngineBackend.KOKORO_LOCAL ->
                    installedPackIds.contains(GithubVoiceModelCatalog.KOKORO_FP32_PACK_ID) ||
                        installedPackIds.contains(GithubVoiceModelCatalog.KOKORO_INT8_PACK_ID)
                VoiceEngineBackend.PIPER_LOCAL ->
                    v.modelPackId != null && installedPackIds.contains(v.modelPackId)
                else -> true
            }
        }

    val filteredVoices: List<VoiceProfile>
        get() = voices.filter { v ->
            val engineMatches = when (selectedEngineFilter) {
                VoiceEngineFilter.ALL -> true
                VoiceEngineFilter.KOKORO -> v.engine == VoiceEngineBackend.KOKORO_LOCAL
                VoiceEngineFilter.PIPER -> v.engine == VoiceEngineBackend.PIPER_LOCAL
                VoiceEngineFilter.EDGE -> v.engine == VoiceEngineBackend.EDGE_NEURAL
                VoiceEngineFilter.CLONE_LLMS ->
                    v.engine.isSelfHostedServer || v.isCloned
            }
            val categoryMatches = when (selectedCategory) {
                VoiceCategory.ALL -> true
                VoiceCategory.CLONED -> v.isCloned || v.engine.isSelfHostedServer
                else -> v.category == selectedCategory
            }
            engineMatches && categoryMatches
        }
}

class VoiceViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(
        VoiceUiState(
            qwen3ServerUrl = prefs.getString(KEY_QWEN3_URL, "").orEmpty(),
            chatterboxServerUrl = prefs.getString(KEY_CHATTERBOX_URL, "").orEmpty(),
            openVoiceServerUrl = prefs.getString(KEY_OPENVOICE_URL, "").orEmpty(),
            cosyVoiceServerUrl = prefs.getString(KEY_COSYVOICE_URL, "").orEmpty(),
            xttsServerUrl = prefs.getString(KEY_XTTS_URL, "").orEmpty(),
        ),
    )
    val uiState: StateFlow<VoiceUiState> = _uiState.asStateFlow()

    private val recordingActive = AtomicBoolean(false)
    private var recordingJob: Job? = null
    private var timerJob: Job? = null
    private var generateJob: Job? = null
    private var playbackJob: Job? = null
    private val downloadJobs = mutableMapOf<String, Job>()
    private var mediaPlayer: MediaPlayer? = null
    private var pcmAudioTrack: AudioTrack? = null

    init {
        refreshInstalledModelPacks()
    }

    fun refreshInstalledModelPacks() {
        viewModelScope.launch(Dispatchers.IO) {
            val statuses = GithubVoiceModelManager.getAllPackStatuses(getApplication())
            _uiState.update { state ->
                val currentById = state.modelPacks.associateBy { it.pack.id }
                val merged = statuses.map { fresh ->
                    val existing = currentById[fresh.pack.id]
                    if (existing != null && existing.isDownloading) {
                        fresh.copy(
                            isDownloading = true,
                            downloadProgress = existing.downloadProgress,
                            statusText = existing.statusText,
                        )
                    } else {
                        fresh
                    }
                }
                state.copy(modelPacks = merged)
            }
        }
    }

    fun toggleModelsDrawer() {
        _uiState.update { it.copy(showModelsDrawer = !it.showModelsDrawer) }
    }

    fun selectEngineFilter(filter: VoiceEngineFilter) {
        _uiState.update { it.copy(selectedEngineFilter = filter) }
    }

    fun selectCategory(category: VoiceCategory) {
        _uiState.update { it.copy(selectedCategory = category) }
    }

    fun selectVoice(voiceId: String) {
        _uiState.update { state ->
            val qwenSize = when (voiceId) {
                "qwen3_tts_0_6b" -> Qwen3ParamSize.SIZE_0_6B
                "qwen3_tts_1_7b" -> Qwen3ParamSize.SIZE_1_7B
                else -> state.params.qwenParamSize
            }
            state.copy(
                selectedVoiceId = voiceId,
                params = state.params.copy(qwenParamSize = qwenSize),
                errorMessage = null,
            )
        }
    }

    fun updateScript(text: String) {
        _uiState.update { it.copy(scriptText = text, errorMessage = null) }
    }

    fun updateCloneName(name: String) {
        _uiState.update { it.copy(cloneNameInput = name) }
    }

    fun updateQwen3ServerUrl(url: String) {
        prefs.edit().putString(KEY_QWEN3_URL, url).apply()
        _uiState.update { it.copy(qwen3ServerUrl = url, errorMessage = null) }
    }

    fun updateChatterboxServerUrl(url: String) {
        prefs.edit().putString(KEY_CHATTERBOX_URL, url).apply()
        _uiState.update { it.copy(chatterboxServerUrl = url, errorMessage = null) }
    }

    fun updateOpenVoiceServerUrl(url: String) {
        prefs.edit().putString(KEY_OPENVOICE_URL, url).apply()
        _uiState.update { it.copy(openVoiceServerUrl = url, errorMessage = null) }
    }

    fun updateCosyVoiceServerUrl(url: String) {
        prefs.edit().putString(KEY_COSYVOICE_URL, url).apply()
        _uiState.update { it.copy(cosyVoiceServerUrl = url, errorMessage = null) }
    }

    fun updateXttsServerUrl(url: String) {
        prefs.edit().putString(KEY_XTTS_URL, url).apply()
        _uiState.update { it.copy(xttsServerUrl = url, errorMessage = null) }
    }

    fun selectQwenParamSize(size: Qwen3ParamSize) {
        _uiState.update { state ->
            val updatedVoiceId = if (state.selectedVoice.engine == VoiceEngineBackend.SELF_HOSTED_QWEN3_TTS) {
                if (size == Qwen3ParamSize.SIZE_0_6B) "qwen3_tts_0_6b" else "qwen3_tts_1_7b"
            } else {
                state.selectedVoiceId
            }
            state.copy(
                selectedVoiceId = updatedVoiceId,
                params = state.params.copy(qwenParamSize = size),
            )
        }
    }

    fun setChatterboxTurboMode(enabled: Boolean) {
        _uiState.update { it.copy(params = it.params.copy(chatterboxTurboMode = enabled)) }
    }

    fun selectCloneEmotion(emotion: CloneEmotionStyle) {
        _uiState.update {
            it.copy(
                params = it.params.copy(
                    cloneEmotion = emotion,
                    styleExaggeration = emotion.defaultExaggeration,
                ),
            )
        }
    }

    fun selectCloneLanguage(langCode: String) {
        _uiState.update { it.copy(params = it.params.copy(serverLanguage = langCode)) }
    }

    fun selectOpenVoiceAccent(accent: OpenVoiceAccentPreset) {
        _uiState.update { it.copy(params = it.params.copy(openVoiceAccent = accent)) }
    }

    fun updateOpenVoiceRhythm(rhythm: Float) {
        _uiState.update { it.copy(params = it.params.copy(openVoiceRhythmScale = rhythm.coerceIn(0.75f, 1.35f))) }
    }

    fun updateSpeed(speed: Float) {
        _uiState.update { it.copy(params = it.params.copy(speed = speed.coerceIn(0.60f, 1.60f))) }
    }

    fun updatePitch(semitones: Float) {
        _uiState.update { it.copy(params = it.params.copy(pitchSemitones = semitones.coerceIn(-6f, 6f))) }
    }

    fun updateStability(stability: Float) {
        _uiState.update { it.copy(params = it.params.copy(stability = stability.coerceIn(0f, 1f))) }
    }

    fun updateClarity(clarity: Float) {
        _uiState.update { it.copy(params = it.params.copy(clarityBoost = clarity.coerceIn(0f, 1f))) }
    }

    fun updateStyle(style: Float) {
        _uiState.update { it.copy(params = it.params.copy(styleExaggeration = style.coerceIn(0f, 1f))) }
    }

    fun selectPhrasing(phrasing: PhrasingStyle) {
        _uiState.update { it.copy(params = it.params.copy(phrasing = phrasing)) }
    }

    fun selectRoom(room: StudioRoomPreset) {
        _uiState.update { it.copy(params = it.params.copy(roomPreset = room)) }
    }

    fun selectBitDepth(bitDepth: AudioBitDepth) {
        _uiState.update { it.copy(params = it.params.copy(bitDepth = bitDepth)) }
    }

    fun togglePureUncompressedMode(enabled: Boolean) {
        _uiState.update { it.copy(params = it.params.copy(pureUncompressedMode = enabled)) }
    }

    fun resetControls() {
        _uiState.update { it.copy(params = VoiceGenerationParams()) }
    }

    // -------------------------------------------------------------------------
    // GITHUB OPEN-SOURCE NEURAL MODEL PACK DOWNLOADER (KOKORO-82M & PIPER VITS)
    // -------------------------------------------------------------------------

    fun downloadModelPack(packId: String) {
        val pack = GithubVoiceModelCatalog.byId(packId) ?: return
        if (downloadJobs[packId]?.isActive == true) return

        updatePackStatus(packId) {
            it.copy(isDownloading = true, downloadProgress = 0.02f, statusText = "Starting GitHub download...")
        }
        _uiState.update { it.copy(errorMessage = null) }

        val job = viewModelScope.launch {
            try {
                GithubVoiceModelManager.downloadAndInstallPack(
                    context = getApplication(),
                    pack = pack,
                    onProgress = { progress, statusText ->
                        updatePackStatus(packId) {
                            it.copy(isDownloading = true, downloadProgress = progress, statusText = statusText)
                        }
                    },
                )
                val sizeBytes = GithubVoiceModelManager.getPackDiskSizeBytes(getApplication(), packId)
                updatePackStatus(packId) {
                    it.copy(
                        isInstalled = true,
                        installedSizeBytes = sizeBytes,
                        isDownloading = false,
                        downloadProgress = 1f,
                        statusText = "Ready offline",
                    )
                }
            } catch (ce: CancellationException) {
                updatePackStatus(packId) {
                    it.copy(isDownloading = false, downloadProgress = 0f, statusText = "Download cancelled")
                }
                throw ce
            } catch (t: Throwable) {
                updatePackStatus(packId) {
                    it.copy(isDownloading = false, downloadProgress = 0f, statusText = null)
                }
                _uiState.update {
                    it.copy(errorMessage = t.message ?: "Failed to download ${pack.title} from GitHub Releases.")
                }
            } finally {
                downloadJobs.remove(packId)
            }
        }
        downloadJobs[packId] = job
    }

    fun cancelModelPackDownload(packId: String) {
        downloadJobs.remove(packId)?.cancel()
    }

    fun deleteModelPack(packId: String) {
        downloadJobs.remove(packId)?.cancel()
        viewModelScope.launch(Dispatchers.IO) {
            NeuralTtsEngine.releaseCachedLocalTts()
            GithubVoiceModelManager.deletePack(getApplication(), packId)
            updatePackStatus(packId) {
                it.copy(isInstalled = false, installedSizeBytes = 0L, isDownloading = false, downloadProgress = 0f, statusText = null)
            }
        }
    }

    private fun updatePackStatus(packId: String, transform: (ModelPackStatus) -> ModelPackStatus) {
        _uiState.update { state ->
            val updated = state.modelPacks.map { status ->
                if (status.pack.id == packId) transform(status) else status
            }
            state.copy(modelPacks = updated)
        }
    }

    // -------------------------------------------------------------------------
    // REAL MICROPHONE & FILE VOICE CLONING (SAVES UNCOMPRESSED REFERENCE WAV)
    // -------------------------------------------------------------------------

    fun startMicCloneRecording() {
        if (recordingActive.get()) return
        stopPlayback()
        recordingActive.set(true)
        _uiState.update {
            it.copy(
                isRecordingMic = true,
                micLevel = 0f,
                micElapsedSec = 0,
                errorMessage = null,
            )
        }

        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            var sec = 0
            while (isActive && recordingActive.get() && sec < 12) {
                delay(1000L)
                sec++
                _uiState.update { it.copy(micElapsedSec = sec) }
            }
            if (recordingActive.get()) {
                recordingActive.set(false)
            }
        }

        recordingJob?.cancel()
        recordingJob = viewModelScope.launch {
            try {
                val decoded = VoiceStudioDspEngine.recordMicSamplePcm(
                    isRecordingFlag = { recordingActive.get() },
                    onLevel = { lvl -> _uiState.update { it.copy(micLevel = lvl) } },
                    sampleRate = 24000,
                    maxSeconds = 12,
                )
                _uiState.update {
                    it.copy(
                        isRecordingMic = false,
                        isAnalyzingClone = true,
                        micLevel = 0f,
                    )
                }
                val customName = _uiState.value.cloneNameInput.trim()
                    .ifBlank { "My Mic Clone #${_uiState.value.voices.count { it.isCloned } + 1}" }
                val clonesDir = File(getApplication<Application>().filesDir, "voice_clones").apply { mkdirs() }
                val refWav = File(clonesDir, "mic_ref_${System.currentTimeMillis()}.wav")
                val (profile, analysis) = VoiceStudioDspEngine.analyzeVoiceSamplePcm(
                    samples = decoded.samples,
                    sampleRate = decoded.sampleRate,
                    voiceName = customName,
                    sourceLabel = "Mic Capture (24 kHz PCM)",
                    referenceWavFile = refWav,
                )
                _uiState.update { state ->
                    state.copy(
                        isAnalyzingClone = false,
                        voices = listOf(profile) + state.voices,
                        selectedVoiceId = profile.id,
                        selectedCategory = VoiceCategory.ALL,
                        selectedEngineFilter = VoiceEngineFilter.ALL,
                        cloneNameInput = "",
                        lastCloneAnalysis = analysis,
                        activeReferenceWavPath = refWav.absolutePath,
                        activeReferenceLabel = "$customName (${refWav.name})",
                    )
                }
            } catch (ce: CancellationException) {
                recordingActive.set(false)
                _uiState.update {
                    it.copy(isRecordingMic = false, isAnalyzingClone = false, micLevel = 0f)
                }
                throw ce
            } catch (t: Throwable) {
                recordingActive.set(false)
                _uiState.update {
                    it.copy(
                        isRecordingMic = false,
                        isAnalyzingClone = false,
                        micLevel = 0f,
                        errorMessage = t.message ?: "Microphone capture failed. Speak clearly for at least 2 seconds.",
                    )
                }
            } finally {
                timerJob?.cancel()
            }
        }
    }

    fun stopMicRecordingAndClone() {
        recordingActive.set(false)
        timerJob?.cancel()
    }

    fun cloneFromAudioUri(uri: Uri) {
        stopPlayback()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isAnalyzingClone = true,
                    errorMessage = null,
                )
            }
            try {
                val decoded = VoiceStudioDspEngine.decodeAudioUriToMonoPcm(
                    context = getApplication(),
                    uri = uri,
                    maxDurationSec = 15f,
                )
                val customName = _uiState.value.cloneNameInput.trim()
                    .ifBlank { "Uploaded Clone #${_uiState.value.voices.count { it.isCloned } + 1}" }
                val clonesDir = File(getApplication<Application>().filesDir, "voice_clones").apply { mkdirs() }
                val refWav = File(clonesDir, "upload_ref_${System.currentTimeMillis()}.wav")
                val (profile, analysis) = VoiceStudioDspEngine.analyzeVoiceSamplePcm(
                    samples = decoded.samples,
                    sampleRate = decoded.sampleRate,
                    voiceName = customName,
                    sourceLabel = "Uploaded WAV Reference",
                    referenceWavFile = refWav,
                )
                _uiState.update { state ->
                    state.copy(
                        isAnalyzingClone = false,
                        voices = listOf(profile) + state.voices,
                        selectedVoiceId = profile.id,
                        selectedCategory = VoiceCategory.ALL,
                        selectedEngineFilter = VoiceEngineFilter.ALL,
                        cloneNameInput = "",
                        lastCloneAnalysis = analysis,
                        activeReferenceWavPath = refWav.absolutePath,
                        activeReferenceLabel = "$customName (${refWav.name})",
                    )
                }
            } catch (ce: CancellationException) {
                _uiState.update { it.copy(isAnalyzingClone = false) }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isAnalyzingClone = false,
                        errorMessage = t.message ?: "Could not decode uploaded audio file for voice cloning.",
                    )
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // MULTI-ENGINE UNCOMPRESSED VOICE SYNTHESIS, PLAYBACK & WAV EXPORT
    // -------------------------------------------------------------------------

    fun generateVoice() {
        val current = _uiState.value
        val script = current.scriptText.trim()
        if (script.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Enter a script to generate speech.") }
            return
        }

        val voice = current.selectedVoice
        // If user selected a local Kokoro or Piper voice whose pack isn't downloaded yet, kick off real download first!
        if (voice.engine.requiresModelDownload && !current.isSelectedVoiceReadyLocally) {
            val packId = voice.modelPackId
            if (packId != null) {
                _uiState.update { it.copy(showModelsDrawer = true, errorMessage = null) }
                downloadModelPack(packId)
                return
            }
        }

        stopPlayback()
        generateJob?.cancel()
        generateJob = viewModelScope.launch {
            val engineLabel = voice.engine.shortLabel
            _uiState.update {
                it.copy(
                    isGenerating = true,
                    generationProgress = 0.05f,
                    generationStatusLabel = "Synthesizing with $engineLabel (uncompressed PCM)...",
                    savedResult = null,
                    errorMessage = null,
                )
            }
            try {
                val outWav = File(
                    getApplication<Application>().cacheDir,
                    "voice_${voice.id}_${System.currentTimeMillis()}.wav",
                )
                val serverUrl = when (voice.engine) {
                    VoiceEngineBackend.SELF_HOSTED_QWEN3_TTS -> current.qwen3ServerUrl
                    VoiceEngineBackend.SELF_HOSTED_CHATTERBOX -> current.chatterboxServerUrl
                    VoiceEngineBackend.SELF_HOSTED_OPENVOICE -> current.openVoiceServerUrl
                    VoiceEngineBackend.SELF_HOSTED_COSYVOICE3 -> current.cosyVoiceServerUrl
                    VoiceEngineBackend.SELF_HOSTED_XTTS -> current.xttsServerUrl
                    else -> ""
                }
                val refFile = (voice.referenceWavPath ?: current.activeReferenceWavPath)
                    ?.let { File(it) }
                    ?.takeIf { it.exists() }

                val output = VoiceStudioDspEngine.synthesizeVoiceToWav(
                    context = getApplication(),
                    script = script,
                    profile = voice,
                    params = current.params,
                    outputWavFile = outWav,
                    serverBaseUrl = serverUrl,
                    serverReferenceWav = refFile,
                    onProgress = { p ->
                        _uiState.update { it.copy(generationProgress = p) }
                    },
                )
                current.generatedWavFile?.takeIf { it != outWav }?.delete()
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        generationProgress = 1f,
                        generationStatusLabel = "",
                        generatedWavFile = output.wavFile,
                        generatedDurationMs = output.durationMs,
                        generatedSampleRateHz = output.sampleRate,
                        generatedBitsPerSample = output.bitsPerSample,
                        generatedEngineUsed = output.engineUsed,
                        generatedWaveform = output.waveformBars,
                        playbackProgress = 0f,
                    )
                }
                togglePlayback()
            } catch (ce: CancellationException) {
                if (generateJob === kotlin.coroutines.coroutineContext[Job]) {
                    _uiState.update { it.copy(isGenerating = false, generationProgress = 0f, generationStatusLabel = "") }
                }
                throw ce
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        generationStatusLabel = "",
                        errorMessage = t.message ?: "Voice generation failed.",
                    )
                }
            }
        }
    }

    fun togglePlayback() {
        val wavFile = _uiState.value.generatedWavFile ?: return
        if (!wavFile.exists()) return

        if (_uiState.value.isPlaying) {
            stopPlayback()
            return
        }

        stopPlayback()
        try {
            val mp = MediaPlayer().apply {
                setDataSource(wavFile.absolutePath)
                prepare()
                setOnCompletionListener { player ->
                    if (mediaPlayer === player) stopPlayback()
                }
                setOnErrorListener { player, _, _ ->
                    if (mediaPlayer === player) stopPlayback()
                    true
                }
                start()
            }
            mediaPlayer = mp
            _uiState.update { it.copy(isPlaying = true, playbackProgress = 0f) }

            playbackJob?.cancel()
            playbackJob = viewModelScope.launch {
                val total = mp.duration.coerceAtLeast(1)
                while (isActive && mediaPlayer === mp && mp.isPlaying) {
                    val pos = mp.currentPosition
                    _uiState.update { it.copy(playbackProgress = (pos.toFloat() / total.toFloat()).coerceIn(0f, 1f)) }
                    delay(45L)
                }
            }
        } catch (_: Throwable) {
            // Fallback for 24-bit WAV on devices where MediaPlayer only accepts 16-bit WAV:
            // stream the exact uncompressed float PCM through Android AudioTrack!
            playUncompressedViaAudioTrack(wavFile)
        }
    }

    private fun playUncompressedViaAudioTrack(wavFile: File) {
        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            try {
                val decoded = withContext(Dispatchers.IO) {
                    VoiceStudioDspEngine.readWavToMonoFloat(wavFile)
                } ?: error("Unable to read uncompressed WAV for playback.")

                val samples = decoded.samples
                val sr = decoded.sampleRate
                val minBuf = AudioTrack.getMinBufferSize(
                    sr,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_FLOAT,
                ).coerceAtLeast(8192)

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                            .setSampleRate(sr)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                pcmAudioTrack = track
                _uiState.update { it.copy(isPlaying = true, playbackProgress = 0f) }

                withContext(Dispatchers.IO) {
                    track.play()
                    var offset = 0
                    val chunkSize = 2048
                    while (isActive && offset < samples.size && pcmAudioTrack === track) {
                        val count = minOf(chunkSize, samples.size - offset)
                        val written = track.write(samples, offset, count, AudioTrack.WRITE_BLOCKING)
                        if (written <= 0) break
                        offset += written
                        _uiState.update {
                            it.copy(playbackProgress = (offset.toFloat() / samples.size.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
                stopPlayback()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                stopPlayback()
                _uiState.update { it.copy(errorMessage = t.message ?: "Unable to play uncompressed WAV audio.") }
            }
        }
    }

    fun stopPlayback() {
        playbackJob?.cancel()
        playbackJob = null
        mediaPlayer?.let { mp ->
            runCatching {
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        mediaPlayer = null
        pcmAudioTrack?.let { at ->
            runCatching {
                at.pause()
                at.flush()
                at.stop()
                at.release()
            }
        }
        pcmAudioTrack = null
        _uiState.update { it.copy(isPlaying = false, playbackProgress = 0f) }
    }

    fun exportWavToDevice() {
        val current = _uiState.value
        val wavFile = current.generatedWavFile ?: return
        if (!wavFile.exists()) return

        viewModelScope.launch {
            try {
                val safeVoice = MediaStoreSaver.sanitizeFileName(current.selectedVoice.name)
                val bitSuffix = "${current.generatedBitsPerSample}bit"
                val saved = MediaStoreSaver.saveFileToGallery(
                    context = getApplication(),
                    sourceFile = wavFile,
                    displayName = "Clipper_${safeVoice}_${bitSuffix}_${System.currentTimeMillis() % 100000}.wav",
                    mimeType = "audio/wav",
                    category = SaveCategory.AUDIO,
                )
                _uiState.update { it.copy(savedResult = saved, errorMessage = null) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _uiState.update { it.copy(errorMessage = t.message ?: "Failed to save uncompressed WAV file.") }
            }
        }
    }

    override fun onCleared() {
        recordingActive.set(false)
        recordingJob?.cancel()
        timerJob?.cancel()
        generateJob?.cancel()
        downloadJobs.values.forEach { it.cancel() }
        downloadJobs.clear()
        stopPlayback()
        NeuralTtsEngine.releaseCachedLocalTts()
        _uiState.value.generatedWavFile?.delete()
        super.onCleared()
    }

    companion object {
        private const val PREFS_NAME = "clipper_voice_studio_prefs"
        private const val KEY_QWEN3_URL = "qwen3_server_url"
        private const val KEY_CHATTERBOX_URL = "chatterbox_server_url"
        private const val KEY_OPENVOICE_URL = "openvoice_server_url"
        private const val KEY_COSYVOICE_URL = "cosyvoice_server_url"
        private const val KEY_XTTS_URL = "xtts_server_url"
    }
}

