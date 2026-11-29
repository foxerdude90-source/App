package com.example.core.voice

enum class VoiceEngineBackend(
    val shortLabel: String,
    val badgeLabel: String,
    val isOffline: Boolean,
    val requiresModelDownload: Boolean,
    val isSelfHostedServer: Boolean = false,
) {
    KOKORO_LOCAL(
        shortLabel = "Kokoro-82M",
        badgeLabel = "Kokoro-82M • Local Neural",
        isOffline = true,
        requiresModelDownload = true,
    ),
    PIPER_LOCAL(
        shortLabel = "Piper VITS",
        badgeLabel = "Piper VITS • Local Neural",
        isOffline = true,
        requiresModelDownload = true,
    ),
    EDGE_NEURAL(
        shortLabel = "Edge-TTS",
        badgeLabel = "Edge Neural • Cloud",
        isOffline = false,
        requiresModelDownload = false,
    ),
    SELF_HOSTED_XTTS(
        shortLabel = "XTTS-v2",
        badgeLabel = "Coqui XTTS-v2 • Server",
        isOffline = false,
        requiresModelDownload = false,
        isSelfHostedServer = true,
    ),
    SELF_HOSTED_CHATTERBOX(
        shortLabel = "Chatterbox",
        badgeLabel = "Chatterbox • Server",
        isOffline = false,
        requiresModelDownload = false,
        isSelfHostedServer = true,
    ),
    SYSTEM_HD(
        shortLabel = "Device HD",
        badgeLabel = "Device Offline Fallback",
        isOffline = true,
        requiresModelDownload = false,
    ),
}

enum class AudioBitDepth(
    val label: String,
    val bitsPerSample: Int,
) {
    PCM_24("24-bit PCM WAV", 24),
    PCM_16("16-bit PCM WAV", 16),
}

enum class VoiceCategory(val label: String) {
    ALL("All"),
    DEEP("Deep Bass"),
    CLONED("Cloned"),
    NARRATOR("Narrator"),
    PODCAST("Podcast"),
    CREATOR("Creator"),
    CINEMA("Cinema"),
    CHARACTER("Character"),
    CALM("Calm"),
}

enum class VoiceEngineFilter(val label: String) {
    ALL("All Engines"),
    KOKORO("Kokoro-82M"),
    PIPER("Piper VITS"),
    EDGE("Edge-TTS"),
    CLONE_SERVER("XTTS / Chatterbox"),
}

enum class PhrasingStyle(
    val label: String,
    val commaPauseMs: Int,
    val sentencePauseMs: Int,
    val paragraphPauseMs: Int,
) {
    TIGHT("Tight", 110, 220, 360),
    NATURAL("Natural", 180, 380, 640),
    DRAMATIC("Dramatic", 300, 620, 980),
}

enum class StudioRoomPreset(
    val label: String,
    val wetMix: Float,
    val decay: Float,
) {
    DRY_BOOTH("Dry Booth", 0.0f, 0.0f),
    PODCAST_ROOM("Podcast Room", 0.08f, 0.26f),
    CINEMA_HALL("Cinema Hall", 0.18f, 0.45f),
}

data class GithubVoiceModelPack(
    val id: String,
    val title: String,
    val repoName: String,
    val license: String,
    val backend: VoiceEngineBackend,
    val downloadUrl: String,
    val estimatedSizeMb: Int,
    val nativeSampleRateHz: Int,
    val description: String,
    val voiceCount: Int,
)

data class ModelPackStatus(
    val pack: GithubVoiceModelPack,
    val isInstalled: Boolean = false,
    val installedSizeBytes: Long = 0L,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val statusText: String? = null,
)

data class VoiceProfile(
    val id: String,
    val name: String,
    val tagline: String,
    val category: VoiceCategory,
    val engine: VoiceEngineBackend = VoiceEngineBackend.EDGE_NEURAL,
    val modelPackId: String? = null,
    val speakerId: Int = 0,
    val edgeShortName: String? = null,
    val nativeSampleRate: Int = 24000,
    val isCloned: Boolean = false,
    val referenceWavPath: String? = null,
    val targetF0Hz: Float = 150f,
    val ttsBasePitch: Float = 1.0f,
    val ttsBaseRate: Float = 1.0f,
    val dspPitchSemitones: Float = 0f,
    val lowShelfDb: Float = 0f,
    val midPeakDb: Float = 0f,
    val highShelfDb: Float = 0f,
    val breathiness: Float = 0f,
    val warmthDrive: Float = 0.0f,
    val defaultRoomWet: Float = 0.0f,
    val cyberModHz: Float = 0f,
    val localeTag: String = "en-US",
    val preferLowVoice: Boolean = false,
    val voiceVariantSlot: Int = 0,
    val sourceSummary: String? = null,
)

data class VoiceGenerationParams(
    val speed: Float = 1.0f,                // 0.60 .. 1.60
    val pitchSemitones: Float = 0f,         // -6.0 .. +6.0
    val stability: Float = 0.80f,           // 0.0 .. 1.0
    val clarityBoost: Float = 0.50f,        // 0.0 .. 1.0 (0.50 = neutral flat EQ)
    val styleExaggeration: Float = 0.35f,   // 0.0 .. 1.0 (Chatterbox exaggeration / EQ contour)
    val phrasing: PhrasingStyle = PhrasingStyle.NATURAL,
    val roomPreset: StudioRoomPreset = StudioRoomPreset.DRY_BOOTH,
    val bitDepth: AudioBitDepth = AudioBitDepth.PCM_24,
    val pureUncompressedMode: Boolean = true, // Zero dynamic compression, bit-transparent neural output
    val serverLanguage: String = "en",
)

data class ClonedVoiceAnalysis(
    val fundamentalHz: Float,
    val pitchStdDevHz: Float,
    val lowEnergyRatio: Float,
    val midEnergyRatio: Float,
    val highEnergyRatio: Float,
    val breathiness: Float,
    val speakingTempoRatio: Float,
    val durationSec: Float,
    val voiceDescriptor: String,
    val referenceWavPath: String? = null,
)

/**
 * Verified open-source GitHub Releases neural model packs for sherpa-onnx (Kokoro-82M & Piper VITS).
 * All links point directly to official k2-fsa/sherpa-onnx tts-models GitHub release tarballs.
 */
object GithubVoiceModelCatalog {
    const val KOKORO_INT8_PACK_ID = "kokoro-int8-en-v0_19"
    const val KOKORO_FP32_PACK_ID = "kokoro-en-v0_19"
    const val PIPER_RYAN_HIGH_PACK_ID = "vits-piper-en_US-ryan-high"
    const val PIPER_LESSAC_HIGH_PACK_ID = "vits-piper-en_US-lessac-high"
    const val PIPER_CORI_HIGH_PACK_ID = "vits-piper-en_GB-cori-high"
    const val PIPER_NORTHERN_MALE_PACK_ID = "vits-piper-en_GB-northern_english_male-medium"
    const val PIPER_JOE_MEDIUM_PACK_ID = "vits-piper-en_US-joe-medium"

    val packs: List<GithubVoiceModelPack> = listOf(
        GithubVoiceModelPack(
            id = KOKORO_INT8_PACK_ID,
            title = "Kokoro-82M Studio Pack (11 Voices)",
            repoName = "hexgrad/Kokoro-82M",
            license = "Apache 2.0",
            backend = VoiceEngineBackend.KOKORO_LOCAL,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-int8-en-v0_19.tar.bz2",
            estimatedSizeMb = 110,
            nativeSampleRateHz = 24000,
            description = "11 studio US/UK neural voices (Adam, Michael, George, Bella, Emma) running 100% offline on CPU at 24 kHz PCM.",
            voiceCount = 11,
        ),
        GithubVoiceModelPack(
            id = KOKORO_FP32_PACK_ID,
            title = "Kokoro-82M Full FP32 (Unquantized)",
            repoName = "hexgrad/Kokoro-82M",
            license = "Apache 2.0",
            backend = VoiceEngineBackend.KOKORO_LOCAL,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-en-v0_19.tar.bz2",
            estimatedSizeMb = 318,
            nativeSampleRateHz = 24000,
            description = "Full 32-bit floating-point Kokoro-82M weights for maximum vocal richness with zero quantization loss.",
            voiceCount = 11,
        ),
        GithubVoiceModelPack(
            id = PIPER_RYAN_HIGH_PACK_ID,
            title = "Piper Ryan High (Deep Studio Male)",
            repoName = "rhasspy/piper",
            license = "MIT",
            backend = VoiceEngineBackend.PIPER_LOCAL,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-ryan-high.tar.bz2",
            estimatedSizeMb = 115,
            nativeSampleRateHz = 22050,
            description = "High-resolution deep American male VITS neural voice for trailers, documentaries, and narration.",
            voiceCount = 1,
        ),
        GithubVoiceModelPack(
            id = PIPER_NORTHERN_MALE_PACK_ID,
            title = "Piper Northern UK (Deep British Male)",
            repoName = "rhasspy/piper",
            license = "MIT",
            backend = VoiceEngineBackend.PIPER_LOCAL,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_GB-northern_english_male-medium.tar.bz2",
            estimatedSizeMb = 64,
            nativeSampleRateHz = 22050,
            description = "Resonant deep Northern British male voice with crisp articulation.",
            voiceCount = 1,
        ),
        GithubVoiceModelPack(
            id = PIPER_JOE_MEDIUM_PACK_ID,
            title = "Piper Joe (Warm Baritone)",
            repoName = "rhasspy/piper",
            license = "MIT",
            backend = VoiceEngineBackend.PIPER_LOCAL,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-joe-medium.tar.bz2",
            estimatedSizeMb = 64,
            nativeSampleRateHz = 22050,
            description = "Warm conversational podcast baritone running offline with fast CPU inference.",
            voiceCount = 1,
        ),
        GithubVoiceModelPack(
            id = PIPER_LESSAC_HIGH_PACK_ID,
            title = "Piper Lessac High (Studio Female)",
            repoName = "rhasspy/piper",
            license = "MIT",
            backend = VoiceEngineBackend.PIPER_LOCAL,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_US-lessac-high.tar.bz2",
            estimatedSizeMb = 115,
            nativeSampleRateHz = 22050,
            description = "Studio-mastered high-fidelity US female narrator trained on professional audiobook audio.",
            voiceCount = 1,
        ),
        GithubVoiceModelPack(
            id = PIPER_CORI_HIGH_PACK_ID,
            title = "Piper Cori High (British Cinema)",
            repoName = "rhasspy/piper",
            license = "CC-BY",
            backend = VoiceEngineBackend.PIPER_LOCAL,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-en_GB-cori-high.tar.bz2",
            estimatedSizeMb = 115,
            nativeSampleRateHz = 22050,
            description = "Expressive high-tier British female narrator for cinema and audiobooks.",
            voiceCount = 1,
        ),
    )

    fun byId(packId: String): GithubVoiceModelPack? = packs.firstOrNull { it.id == packId }
}

/**
 * Curated neural studio voice catalog covering all 5 open-source TTS engines:
 * - Edge-TTS (Microsoft Neural Read-Aloud via tts-edge-java / Sec-MS-GEC v2, works immediately)
 * - Kokoro-82M (Local offline neural via sherpa-onnx, 24 kHz uncompressed PCM)
 * - Piper VITS (Local offline neural via sherpa-onnx, 22.05 kHz uncompressed PCM)
 * - Coqui XTTS-v2 & Chatterbox (Real self-hosted server bridge for zero-shot WAV cloning)
 */
object VoicePresetCatalog {
    val builtInVoices: List<VoiceProfile> = listOf(
        // --- EDGE-TTS CLOUD NEURAL (Instant studio quality out of the box) ---
        VoiceProfile(
            id = "edge_andrew",
            name = "Andrew Neural",
            tagline = "Deep warm studio narrator • Edge Neural",
            category = VoiceCategory.DEEP,
            engine = VoiceEngineBackend.EDGE_NEURAL,
            edgeShortName = "en-US-AndrewMultilingualNeural",
            nativeSampleRate = 24000,
            targetF0Hz = 104f,
            localeTag = "en-US",
            preferLowVoice = true,
        ),
        VoiceProfile(
            id = "edge_brian",
            name = "Brian Neural",
            tagline = "Rich authoritative documentary baritone",
            category = VoiceCategory.NARRATOR,
            engine = VoiceEngineBackend.EDGE_NEURAL,
            edgeShortName = "en-US-BrianMultilingualNeural",
            nativeSampleRate = 24000,
            targetF0Hz = 108f,
            localeTag = "en-US",
            preferLowVoice = true,
        ),
        VoiceProfile(
            id = "edge_christopher",
            name = "Christopher Bass",
            tagline = "Heavy cinema trailer deep voice",
            category = VoiceCategory.CINEMA,
            engine = VoiceEngineBackend.EDGE_NEURAL,
            edgeShortName = "en-US-ChristopherNeural",
            nativeSampleRate = 24000,
            targetF0Hz = 96f,
            localeTag = "en-US",
            preferLowVoice = true,
        ),
        VoiceProfile(
            id = "edge_steffan",
            name = "Steffan Radio",
            tagline = "Smooth late-night podcast baritone",
            category = VoiceCategory.PODCAST,
            engine = VoiceEngineBackend.EDGE_NEURAL,
            edgeShortName = "en-US-SteffanNeural",
            nativeSampleRate = 24000,
            targetF0Hz = 110f,
            localeTag = "en-US",
            preferLowVoice = true,
        ),
        VoiceProfile(
            id = "edge_ryan_uk",
            name = "Ryan UK Deep",
            tagline = "Deep British cinema & thriller voice",
            category = VoiceCategory.DEEP,
            engine = VoiceEngineBackend.EDGE_NEURAL,
            edgeShortName = "en-GB-RyanNeural",
            nativeSampleRate = 24000,
            targetF0Hz = 102f,
            localeTag = "en-GB",
            preferLowVoice = true,
        ),
        VoiceProfile(
            id = "edge_ava",
            name = "Ava Neural",
            tagline = "Natural expressive studio host",
            category = VoiceCategory.CREATOR,
            engine = VoiceEngineBackend.EDGE_NEURAL,
            edgeShortName = "en-US-AvaMultilingualNeural",
            nativeSampleRate = 24000,
            targetF0Hz = 198f,
            localeTag = "en-US",
            preferLowVoice = false,
        ),
        VoiceProfile(
            id = "edge_emma",
            name = "Emma Neural",
            tagline = "Warm clear audiobook & explainer voice",
            category = VoiceCategory.NARRATOR,
            engine = VoiceEngineBackend.EDGE_NEURAL,
            edgeShortName = "en-US-EmmaMultilingualNeural",
            nativeSampleRate = 24000,
            targetF0Hz = 192f,
            localeTag = "en-US",
            preferLowVoice = false,
        ),
        VoiceProfile(
            id = "edge_sonia_uk",
            name = "Sonia UK Calm",
            tagline = "Velvet British calm & mindfulness",
            category = VoiceCategory.CALM,
            engine = VoiceEngineBackend.EDGE_NEURAL,
            edgeShortName = "en-GB-SoniaNeural",
            nativeSampleRate = 24000,
            targetF0Hz = 188f,
            localeTag = "en-GB",
            preferLowVoice = false,
        ),
        VoiceProfile(
            id = "edge_william_au",
            name = "William AU",
            tagline = "Friendly Australian podcast narrator",
            category = VoiceCategory.PODCAST,
            engine = VoiceEngineBackend.EDGE_NEURAL,
            edgeShortName = "en-AU-WilliamNeural",
            nativeSampleRate = 24000,
            targetF0Hz = 116f,
            localeTag = "en-AU",
            preferLowVoice = true,
        ),
        VoiceProfile(
            id = "edge_eric",
            name = "Eric Studio",
            tagline = "Crisp modern YouTube creator voice",
            category = VoiceCategory.CREATOR,
            engine = VoiceEngineBackend.EDGE_NEURAL,
            edgeShortName = "en-US-EricNeural",
            nativeSampleRate = 24000,
            targetF0Hz = 122f,
            localeTag = "en-US",
            preferLowVoice = true,
        ),

        // --- KOKORO-82M LOCAL NEURAL (100% Offline via sherpa-onnx, 24 kHz Uncompressed PCM) ---
        VoiceProfile(
            id = "kokoro_adam",
            name = "Kokoro Adam",
            tagline = "Deep US cinema baritone • 82M Local",
            category = VoiceCategory.DEEP,
            engine = VoiceEngineBackend.KOKORO_LOCAL,
            modelPackId = GithubVoiceModelCatalog.KOKORO_INT8_PACK_ID,
            speakerId = 5, // am_adam
            nativeSampleRate = 24000,
            targetF0Hz = 98f,
            localeTag = "en-US",
            preferLowVoice = true,
        ),
        VoiceProfile(
            id = "kokoro_michael",
            name = "Kokoro Michael",
            tagline = "Warm resonant US podcast male • 82M",
            category = VoiceCategory.PODCAST,
            engine = VoiceEngineBackend.KOKORO_LOCAL,
            modelPackId = GithubVoiceModelCatalog.KOKORO_INT8_PACK_ID,
            speakerId = 6, // am_michael
            nativeSampleRate = 24000,
            targetF0Hz = 112f,
            localeTag = "en-US",
            preferLowVoice = true,
        ),
        VoiceProfile(
            id = "kokoro_george",
            name = "Kokoro George",
            tagline = "Deep British storyteller • 82M Local",
            category = VoiceCategory.CINEMA,
            engine = VoiceEngineBackend.KOKORO_LOCAL,
            modelPackId = GithubVoiceModelCatalog.KOKORO_INT8_PACK_ID,
            speakerId = 9, // bm_george
            nativeSampleRate = 24000,
            targetF0Hz = 101f,
            localeTag = "en-GB",
            preferLowVoice = true,
        ),
        VoiceProfile(
            id = "kokoro_lewis",
            name = "Kokoro Lewis",
            tagline = "Authoritative UK narrator • 82M Local",
            category = VoiceCategory.NARRATOR,
            engine = VoiceEngineBackend.KOKORO_LOCAL,
            modelPackId = GithubVoiceModelCatalog.KOKORO_INT8_PACK_ID,
            speakerId = 10, // bm_lewis
            nativeSampleRate = 24000,
            targetF0Hz = 114f,
            localeTag = "en-GB",
            preferLowVoice = true,
        ),
        VoiceProfile(
            id = "kokoro_bella",
            name = "Kokoro Bella",
            tagline = "Expressive US studio lead • 82M Local",
            category = VoiceCategory.CREATOR,
            engine = VoiceEngineBackend.KOKORO_LOCAL,
            modelPackId = GithubVoiceModelCatalog.KOKORO_INT8_PACK_ID,
            speakerId = 1, // af_bella
            nativeSampleRate = 24000,
            targetF0Hz = 196f,
            localeTag = "en-US",
            preferLowVoice = false,
        ),
        VoiceProfile(
            id = "kokoro_sarah",
            name = "Kokoro Sarah",
            tagline = "Natural documentary host • 82M Local",
            category = VoiceCategory.NARRATOR,
            engine = VoiceEngineBackend.KOKORO_LOCAL,
            modelPackId = GithubVoiceModelCatalog.KOKORO_INT8_PACK_ID,
            speakerId = 3, // af_sarah
            nativeSampleRate = 24000,
            targetF0Hz = 202f,
            localeTag = "en-US",
            preferLowVoice = false,
        ),
        VoiceProfile(
            id = "kokoro_nicole",
            name = "Kokoro Nicole",
            tagline = "Soft intimate ASMR & calm • 82M Local",
            category = VoiceCategory.CALM,
            engine = VoiceEngineBackend.KOKORO_LOCAL,
            modelPackId = GithubVoiceModelCatalog.KOKORO_INT8_PACK_ID,
            speakerId = 2, // af_nicole
            nativeSampleRate = 24000,
            targetF0Hz = 186f,
            localeTag = "en-US",
            preferLowVoice = false,
        ),
        VoiceProfile(
            id = "kokoro_emma",
            name = "Kokoro Emma UK",
            tagline = "Crisp British audiobook • 82M Local",
            category = VoiceCategory.NARRATOR,
            engine = VoiceEngineBackend.KOKORO_LOCAL,
            modelPackId = GithubVoiceModelCatalog.KOKORO_INT8_PACK_ID,
            speakerId = 7, // bf_emma
            nativeSampleRate = 24000,
            targetF0Hz = 194f,
            localeTag = "en-GB",
            preferLowVoice = false,
        ),
        VoiceProfile(
            id = "kokoro_isabella",
            name = "Kokoro Isabella",
            tagline = "Velvet British character • 82M Local",
            category = VoiceCategory.CHARACTER,
            engine = VoiceEngineBackend.KOKORO_LOCAL,
            modelPackId = GithubVoiceModelCatalog.KOKORO_INT8_PACK_ID,
            speakerId = 8, // bf_isabella
            nativeSampleRate = 24000,
            targetF0Hz = 190f,
            localeTag = "en-GB",
            preferLowVoice = false,
        ),

        // --- PIPER VITS LOCAL NEURAL (100% Offline via sherpa-onnx, 22.05 kHz Uncompressed PCM) ---
        VoiceProfile(
            id = "piper_ryan",
            name = "Piper Ryan High",
            tagline = "Deep high-res US male • Piper VITS",
            category = VoiceCategory.DEEP,
            engine = VoiceEngineBackend.PIPER_LOCAL,
            modelPackId = GithubVoiceModelCatalog.PIPER_RYAN_HIGH_PACK_ID,
            speakerId = 0,
            nativeSampleRate = 22050,
            targetF0Hz = 100f,
            localeTag = "en-US",
            preferLowVoice = true,
        ),
        VoiceProfile(
            id = "piper_northern_uk",
            name = "Piper Northern UK",
            tagline = "Deep Northern British male • Piper VITS",
            category = VoiceCategory.CINEMA,
            engine = VoiceEngineBackend.PIPER_LOCAL,
            modelPackId = GithubVoiceModelCatalog.PIPER_NORTHERN_MALE_PACK_ID,
            speakerId = 0,
            nativeSampleRate = 22050,
            targetF0Hz = 104f,
            localeTag = "en-GB",
            preferLowVoice = true,
        ),
        VoiceProfile(
            id = "piper_joe",
            name = "Piper Joe",
            tagline = "Warm podcast baritone • Piper VITS",
            category = VoiceCategory.PODCAST,
            engine = VoiceEngineBackend.PIPER_LOCAL,
            modelPackId = GithubVoiceModelCatalog.PIPER_JOE_MEDIUM_PACK_ID,
            speakerId = 0,
            nativeSampleRate = 22050,
            targetF0Hz = 112f,
            localeTag = "en-US",
            preferLowVoice = true,
        ),
        VoiceProfile(
            id = "piper_lessac",
            name = "Piper Lessac High",
            tagline = "Audiobook studio female • Piper VITS",
            category = VoiceCategory.NARRATOR,
            engine = VoiceEngineBackend.PIPER_LOCAL,
            modelPackId = GithubVoiceModelCatalog.PIPER_LESSAC_HIGH_PACK_ID,
            speakerId = 0,
            nativeSampleRate = 22050,
            targetF0Hz = 198f,
            localeTag = "en-US",
            preferLowVoice = false,
        ),
        VoiceProfile(
            id = "piper_cori",
            name = "Piper Cori High",
            tagline = "Expressive UK cinema voice • Piper VITS",
            category = VoiceCategory.CHARACTER,
            engine = VoiceEngineBackend.PIPER_LOCAL,
            modelPackId = GithubVoiceModelCatalog.PIPER_CORI_HIGH_PACK_ID,
            speakerId = 0,
            nativeSampleRate = 22050,
            targetF0Hz = 192f,
            localeTag = "en-GB",
            preferLowVoice = false,
        ),

        // --- SELF-HOSTED ZERO-SHOT CLONE SERVERS (Coqui XTTS-v2 & Resemble Chatterbox) ---
        VoiceProfile(
            id = "xtts_v2_server",
            name = "Coqui XTTS-v2",
            tagline = "Zero-shot WAV cloning • Self-Hosted Server",
            category = VoiceCategory.CHARACTER,
            engine = VoiceEngineBackend.SELF_HOSTED_XTTS,
            nativeSampleRate = 24000,
            targetF0Hz = 130f,
            localeTag = "en-US",
            preferLowVoice = true,
        ),
        VoiceProfile(
            id = "chatterbox_server",
            name = "Chatterbox Clone",
            tagline = "Expressive zero-shot cloning • Self-Hosted Server",
            category = VoiceCategory.CINEMA,
            engine = VoiceEngineBackend.SELF_HOSTED_CHATTERBOX,
            nativeSampleRate = 24000,
            targetF0Hz = 130f,
            localeTag = "en-US",
            preferLowVoice = true,
        ),
    )
}
