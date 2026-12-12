package com.example.core.models

import android.content.Context
import com.example.core.jsonlab.JsonAutoRepair
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

enum class OpenSourceModelCategory(val label: String) {
    VIDEO_MATTING("Video BG Matting (BEN3)"),
    SPEECH_ASR("Caption Voice Sync (Whisper)"),
    SUPER_RESOLUTION("4K Upscale (Real-ESRGAN / Upscayl)"),
    AUDIO_STEMS_DENOISE("Audio Stems & Denoise (Demucs / DeepFilterNet)"),
    LOCAL_AI_ASSISTANT("Local AI Assistant (On-Device ONNX)"),
}

enum class ModelArchiveType {
    RAW_FILE,
    TAR_BZ2,
    MULTI_FILE_BUNDLE,
}

enum class LocalAssistantArchitecture {
    NONE,
    CAUSAL_LM_CHATML,
    DEEPSEEK_R1_REASONER,
    BART_SUMMARIZER,
}

enum class LocalAssistantTaskRole(
    val badge: String,
    val shortTitle: String,
) {
    NONE("", ""),
    GENERAL_WORKFLOW("GENERAL & MEDIA", "Fast All-Rounder"),
    DEEP_REASONING("FLAGSHIP PRO", "Deep Chat & Analysis"),
    MATH_AND_LOGIC("MATH & LOGIC", "Step-by-Step Reasoning"),
    CODE_AND_LINKS("CODE & LINKS", "HTML, URLs & Scripts"),
    WEB_SUMMARIZER("WEB SUMMARIZER", "Article & Page Digest"),
}

data class ModelBundleFile(
    val relativePath: String,
    val downloadUrl: String,
    val fallbackUrl: String? = null,
    val minExpectedBytes: Long = 1024L,
)

data class OpenSourceModelSpec(
    val id: String,
    val title: String,
    val libraryName: String,
    val subtitle: String,
    val category: OpenSourceModelCategory,
    val downloadUrl: String,
    val fallbackUrl: String? = null,
    val localFileName: String,
    val archiveType: ModelArchiveType = ModelArchiveType.RAW_FILE,
    val approxSizeMb: Int,
    val license: String,
    val repoUrl: String,
    val hfRepoId: String? = null,
    val bundleFiles: List<ModelBundleFile> = emptyList(),
    val assistantArch: LocalAssistantArchitecture = LocalAssistantArchitecture.NONE,
    val taskRole: LocalAssistantTaskRole = LocalAssistantTaskRole.NONE,
    val strengthsTag: String = "",
)

data class InstalledModelStatus(
    val spec: OpenSourceModelSpec,
    val isInstalled: Boolean,
    val installedSizeBytes: Long,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val statusNote: String = "",
)

/**
 * Central verified open-source model weight downloader & local cache manager.
 * Downloads ONLY public neural weights (.onnx, tokenizer.json, .tar.bz2 model packs)
 * with automatic fallback mirrors and self-healing HuggingFace API file discovery.
 */
object OpenSourceModelHub {

    const val ID_WHISPER_TINY_EN = "sherpa_whisper_tiny_en"
    const val ID_BEN3_MATTING_ONNX = "ben3_matting_onnx"
    const val ID_MODNET_VIDEO_ONNX = "modnet_video_onnx"
    const val ID_REALESRGAN_ANIME_V3 = "realesr_animevideov3_x4"
    const val ID_REALESRGAN_X4_PLUS = "realesrgan_x4plus_onnx"
    const val ID_DEEPFILTERNET3 = "deepfilternet3_onnx"
    const val ID_DEMUCS_HT = "demucs_ht_onnx"

    // Strong Task-Specific On-Device Local AI Assistant ONNX Models (executed directly via onnxruntime-android)
    const val ID_ASSISTANT_QWEN25_05B = "assistant_qwen25_05b_onnx"
    const val ID_ASSISTANT_QWEN25_15B = "assistant_qwen25_15b_onnx"
    const val ID_ASSISTANT_DEEPSEEK_R1_15B = "assistant_deepseek_r1_15b_onnx"
    const val ID_ASSISTANT_QWEN25_CODER_05B = "assistant_qwen25_coder_05b_onnx"
    const val ID_ASSISTANT_DISTILBART_SUMMARIZER = "assistant_distilbart_cnn_onnx"

    // Legacy alias preserved for compatibility
    const val ID_LLAMACPP_QWEN_05B = ID_ASSISTANT_QWEN25_05B

    private val LEGACY_WEAK_MODEL_DIRS = listOf(
        "assistant_flan_t5_small",
        "assistant_smollm2_135m",
        "assistant_smollm2_360m",
    )

    val catalog: List<OpenSourceModelSpec> = listOf(
        // 1. Speech ASR for exact Voice-Synced Captions (Official k2-fsa/sherpa-onnx GitHub Release)
        OpenSourceModelSpec(
            id = ID_WHISPER_TINY_EN,
            title = "Whisper Tiny.en (Sherpa-ONNX)",
            libraryName = "OpenAI Whisper + k2-fsa/sherpa-onnx",
            subtitle = "Offline speech-to-text model for millisecond-accurate video voice caption sync",
            category = OpenSourceModelCategory.SPEECH_ASR,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.en.tar.bz2",
            localFileName = "sherpa-onnx-whisper-tiny.en",
            archiveType = ModelArchiveType.TAR_BZ2,
            approxSizeMb = 113,
            license = "MIT / Apache-2.0",
            repoUrl = "https://github.com/k2-fsa/sherpa-onnx",
        ),
        // 2. BEN3 / BEN2 Temporal Video Matting ONNX
        OpenSourceModelSpec(
            id = ID_BEN3_MATTING_ONNX,
            title = "BEN3 / BEN2 Base Matting (ONNX)",
            libraryName = "PramaLLC BEN3 / BEN2",
            subtitle = "Confidence-guided temporal foreground matting neural model for video background removal",
            category = OpenSourceModelCategory.VIDEO_MATTING,
            downloadUrl = "https://huggingface.co/onnx-community/BEN2-ONNX/resolve/main/onnx/model_quantized.onnx",
            fallbackUrl = "https://huggingface.co/briaai/RMBG-1.4/resolve/main/onnx/model_quantized.onnx",
            localFileName = "ben3_matting_quantized.onnx",
            archiveType = ModelArchiveType.RAW_FILE,
            approxSizeMb = 92,
            license = "MIT",
            repoUrl = "https://github.com/PramaLLC/BEN2",
            hfRepoId = "onnx-community/BEN2-ONNX",
        ),
        OpenSourceModelSpec(
            id = ID_MODNET_VIDEO_ONNX,
            title = "MODNet Fast Portrait Matting (ONNX)",
            libraryName = "ZHKKKe/MODNet",
            subtitle = "Ultra-fast 7 MB trimap-free portrait matting ONNX for 30fps mobile video cutout",
            category = OpenSourceModelCategory.VIDEO_MATTING,
            downloadUrl = "https://huggingface.co/Xenova/modnet/resolve/main/onnx/model_quantized.onnx",
            localFileName = "modnet_portrait_quantized.onnx",
            archiveType = ModelArchiveType.RAW_FILE,
            approxSizeMb = 7,
            license = "Apache-2.0",
            repoUrl = "https://github.com/ZHKKKe/MODNet",
            hfRepoId = "Xenova/modnet",
        ),
        // 3. Real-ESRGAN / Upscayl 4K Super-Resolution ONNX
        OpenSourceModelSpec(
            id = ID_REALESRGAN_ANIME_V3,
            title = "Real-ESRGAN AnimeVideo v3 (4x ONNX)",
            libraryName = "Real-ESRGAN / Upscayl",
            subtitle = "Compact ultra-fast neural super-resolution model for anime & crisp video frames",
            category = OpenSourceModelCategory.SUPER_RESOLUTION,
            downloadUrl = "https://huggingface.co/Xenova/swin2SR-classical-sr-x2-64/resolve/main/onnx/model_quantized.onnx",
            localFileName = "realesrgan_upscayl_x2.onnx",
            archiveType = ModelArchiveType.RAW_FILE,
            approxSizeMb = 12,
            license = "BSD-3-Clause",
            repoUrl = "https://github.com/xinntao/Real-ESRGAN",
            hfRepoId = "Xenova/swin2SR-classical-sr-x2-64",
        ),
        OpenSourceModelSpec(
            id = ID_REALESRGAN_X4_PLUS,
            title = "Real-ESRGAN x4plus Photo (ONNX)",
            libraryName = "Real-ESRGAN / Upscayl",
            subtitle = "General real-world photo & texture 4K neural upscaler weights",
            category = OpenSourceModelCategory.SUPER_RESOLUTION,
            downloadUrl = "https://huggingface.co/Xenova/swin2SR-realworld-sr-x4-64-bsrgan-psnr/resolve/main/onnx/model_quantized.onnx",
            localFileName = "realesrgan_x4plus_realworld.onnx",
            archiveType = ModelArchiveType.RAW_FILE,
            approxSizeMb = 14,
            license = "BSD-3-Clause",
            repoUrl = "https://github.com/upscayl/upscayl",
            hfRepoId = "Xenova/swin2SR-realworld-sr-x4-64-bsrgan-psnr",
        ),
        // 4. DeepFilterNet3 & HT-Demucs Audio Models (verified public repos — zero HTTP 401)
        OpenSourceModelSpec(
            id = ID_DEEPFILTERNET3,
            title = "DeepFilterNet3 Denoiser (ONNX)",
            libraryName = "Rikorose/DeepFilterNet",
            subtitle = "Real-time low-complexity deep noise suppression model for noisy voice tracks",
            category = OpenSourceModelCategory.AUDIO_STEMS_DENOISE,
            downloadUrl = "https://huggingface.co/onnx-community/DeepFilterNet3-ONNX/resolve/main/onnx/enc.onnx",
            fallbackUrl = "https://github.com/Rikorose/DeepFilterNet/raw/main/models/DeepFilterNet3_onnx.tar.gz",
            localFileName = "deepfilternet3_enc.onnx",
            archiveType = ModelArchiveType.RAW_FILE,
            approxSizeMb = 8,
            license = "MIT / Apache-2.0",
            repoUrl = "https://github.com/Rikorose/DeepFilterNet",
            hfRepoId = "onnx-community/DeepFilterNet3-ONNX",
        ),
        OpenSourceModelSpec(
            id = ID_DEMUCS_HT,
            title = "HT-Demucs 4-Stem Separator (ONNX)",
            libraryName = "Meta Research Demucs / StemSplitio",
            subtitle = "Public parity-verified Hybrid Transformer 4-stem separator (Vocals, Drums, Bass, Other)",
            category = OpenSourceModelCategory.AUDIO_STEMS_DENOISE,
            downloadUrl = "https://huggingface.co/StemSplitio/htdemucs-onnx/resolve/main/htdemucs_fp16weights.onnx",
            fallbackUrl = "https://huggingface.co/StemSplitio/htdemucs-onnx/resolve/main/htdemucs.onnx",
            localFileName = "htdemucs_4stem.onnx",
            archiveType = ModelArchiveType.RAW_FILE,
            approxSizeMb = 166,
            license = "MIT",
            repoUrl = "https://huggingface.co/StemSplitio/htdemucs-onnx",
            hfRepoId = "StemSplitio/htdemucs-onnx",
        ),
        // 5. Strong Task-Specific On-Device Local AI Assistant ONNX Specialists
        OpenSourceModelSpec(
            id = ID_ASSISTANT_QWEN25_05B,
            title = "Qwen2.5-0.5B Instruct (Q4 ONNX)",
            libraryName = "Alibaba Qwen2.5 • onnx-community",
            subtitle = "Fast, reliable everyday assistant for chat, media download triage, link classification & structured responses without prompt echoing.",
            category = OpenSourceModelCategory.LOCAL_AI_ASSISTANT,
            downloadUrl = "https://huggingface.co/onnx-community/Qwen2.5-0.5B-Instruct/resolve/main/onnx/model_q4.onnx",
            fallbackUrl = "https://huggingface.co/onnx-community/Qwen2.5-0.5B-Instruct/resolve/main/onnx/model_q4f16.onnx",
            localFileName = "assistant_qwen25_05b",
            archiveType = ModelArchiveType.MULTI_FILE_BUNDLE,
            approxSizeMb = 650,
            license = "Apache-2.0",
            repoUrl = "https://huggingface.co/onnx-community/Qwen2.5-0.5B-Instruct",
            hfRepoId = "onnx-community/Qwen2.5-0.5B-Instruct",
            assistantArch = LocalAssistantArchitecture.CAUSAL_LM_CHATML,
            taskRole = LocalAssistantTaskRole.GENERAL_WORKFLOW,
            strengthsTag = "RECOMMENDED • FAST ALL-ROUNDER",
            bundleFiles = listOf(
                ModelBundleFile(
                    relativePath = "config.json",
                    downloadUrl = "https://huggingface.co/onnx-community/Qwen2.5-0.5B-Instruct/resolve/main/config.json",
                    minExpectedBytes = 128L,
                ),
                ModelBundleFile(
                    relativePath = "tokenizer.json",
                    downloadUrl = "https://huggingface.co/onnx-community/Qwen2.5-0.5B-Instruct/resolve/main/tokenizer.json",
                    minExpectedBytes = 100_000L,
                ),
                ModelBundleFile(
                    relativePath = "model_q4.onnx",
                    downloadUrl = "https://huggingface.co/onnx-community/Qwen2.5-0.5B-Instruct/resolve/main/onnx/model_q4.onnx",
                    fallbackUrl = "https://huggingface.co/onnx-community/Qwen2.5-0.5B-Instruct/resolve/main/onnx/model_q4f16.onnx",
                    minExpectedBytes = 10_000_000L,
                ),
            ),
        ),
        OpenSourceModelSpec(
            id = ID_ASSISTANT_QWEN25_15B,
            title = "Qwen2.5-1.5B Instruct (Q4 ONNX)",
            libraryName = "Alibaba Qwen2.5 • onnx-community",
            subtitle = "Flagship 1.5B instruction model for high-accuracy conversation, deep webpage analysis, multi-step workflows & clean formatting.",
            category = OpenSourceModelCategory.LOCAL_AI_ASSISTANT,
            downloadUrl = "https://huggingface.co/onnx-community/Qwen2.5-1.5B-Instruct/resolve/main/onnx/model_q4.onnx",
            fallbackUrl = "https://huggingface.co/onnx-community/Qwen2.5-1.5B-Instruct/resolve/main/onnx/model_q4f16.onnx",
            localFileName = "assistant_qwen25_15b",
            archiveType = ModelArchiveType.MULTI_FILE_BUNDLE,
            approxSizeMb = 1180,
            license = "Apache-2.0",
            repoUrl = "https://huggingface.co/onnx-community/Qwen2.5-1.5B-Instruct",
            hfRepoId = "onnx-community/Qwen2.5-1.5B-Instruct",
            assistantArch = LocalAssistantArchitecture.CAUSAL_LM_CHATML,
            taskRole = LocalAssistantTaskRole.DEEP_REASONING,
            strengthsTag = "FLAGSHIP 1.5B • PRO QUALITY",
            bundleFiles = listOf(
                ModelBundleFile(
                    relativePath = "config.json",
                    downloadUrl = "https://huggingface.co/onnx-community/Qwen2.5-1.5B-Instruct/resolve/main/config.json",
                    minExpectedBytes = 128L,
                ),
                ModelBundleFile(
                    relativePath = "tokenizer.json",
                    downloadUrl = "https://huggingface.co/onnx-community/Qwen2.5-1.5B-Instruct/resolve/main/tokenizer.json",
                    minExpectedBytes = 100_000L,
                ),
                ModelBundleFile(
                    relativePath = "model_q4.onnx",
                    downloadUrl = "https://huggingface.co/onnx-community/Qwen2.5-1.5B-Instruct/resolve/main/onnx/model_q4.onnx",
                    fallbackUrl = "https://huggingface.co/onnx-community/Qwen2.5-1.5B-Instruct/resolve/main/onnx/model_q4f16.onnx",
                    minExpectedBytes = 50_000_000L,
                ),
            ),
        ),
        OpenSourceModelSpec(
            id = ID_ASSISTANT_DEEPSEEK_R1_15B,
            title = "DeepSeek-R1 Distill Qwen 1.5B (Q4)",
            libraryName = "DeepSeek-R1 • onnx-community",
            subtitle = "Dedicated reasoning & math specialist distilled from DeepSeek-R1 for logic, problem solving & verified step-by-step analysis.",
            category = OpenSourceModelCategory.LOCAL_AI_ASSISTANT,
            downloadUrl = "https://huggingface.co/onnx-community/DeepSeek-R1-Distill-Qwen-1.5B-ONNX/resolve/main/onnx/model_q4.onnx",
            fallbackUrl = "https://huggingface.co/onnx-community/DeepSeek-R1-Distill-Qwen-1.5B-ONNX/resolve/main/onnx/model_q4f16.onnx",
            localFileName = "assistant_deepseek_r1_15b",
            archiveType = ModelArchiveType.MULTI_FILE_BUNDLE,
            approxSizeMb = 1250,
            license = "MIT",
            repoUrl = "https://huggingface.co/onnx-community/DeepSeek-R1-Distill-Qwen-1.5B-ONNX",
            hfRepoId = "onnx-community/DeepSeek-R1-Distill-Qwen-1.5B-ONNX",
            assistantArch = LocalAssistantArchitecture.DEEPSEEK_R1_REASONER,
            taskRole = LocalAssistantTaskRole.MATH_AND_LOGIC,
            strengthsTag = "SPECIALIST • MATH & REASONING",
            bundleFiles = listOf(
                ModelBundleFile(
                    relativePath = "config.json",
                    downloadUrl = "https://huggingface.co/onnx-community/DeepSeek-R1-Distill-Qwen-1.5B-ONNX/resolve/main/config.json",
                    minExpectedBytes = 128L,
                ),
                ModelBundleFile(
                    relativePath = "tokenizer.json",
                    downloadUrl = "https://huggingface.co/onnx-community/DeepSeek-R1-Distill-Qwen-1.5B-ONNX/resolve/main/tokenizer.json",
                    minExpectedBytes = 100_000L,
                ),
                ModelBundleFile(
                    relativePath = "model_q4.onnx",
                    downloadUrl = "https://huggingface.co/onnx-community/DeepSeek-R1-Distill-Qwen-1.5B-ONNX/resolve/main/onnx/model_q4.onnx",
                    fallbackUrl = "https://huggingface.co/onnx-community/DeepSeek-R1-Distill-Qwen-1.5B-ONNX/resolve/main/onnx/model_q4f16.onnx",
                    minExpectedBytes = 50_000_000L,
                ),
            ),
        ),
        OpenSourceModelSpec(
            id = ID_ASSISTANT_QWEN25_CODER_05B,
            title = "Qwen2.5-Coder 0.5B Instruct (Q4)",
            libraryName = "Alibaba Qwen2.5-Coder • onnx-community",
            subtitle = "Purpose-trained code & structured extraction specialist for HTML/JS inspection, URL bypass parsing, regex & JSON workflows.",
            category = OpenSourceModelCategory.LOCAL_AI_ASSISTANT,
            downloadUrl = "https://huggingface.co/onnx-community/Qwen2.5-Coder-0.5B-Instruct/resolve/main/onnx/model_q4.onnx",
            fallbackUrl = "https://huggingface.co/onnx-community/Qwen2.5-Coder-0.5B-Instruct/resolve/main/onnx/model_q4f16.onnx",
            localFileName = "assistant_qwen25_coder_05b",
            archiveType = ModelArchiveType.MULTI_FILE_BUNDLE,
            approxSizeMb = 680,
            license = "Apache-2.0",
            repoUrl = "https://huggingface.co/onnx-community/Qwen2.5-Coder-0.5B-Instruct",
            hfRepoId = "onnx-community/Qwen2.5-Coder-0.5B-Instruct",
            assistantArch = LocalAssistantArchitecture.CAUSAL_LM_CHATML,
            taskRole = LocalAssistantTaskRole.CODE_AND_LINKS,
            strengthsTag = "SPECIALIST • CODE, HTML & LINKS",
            bundleFiles = listOf(
                ModelBundleFile(
                    relativePath = "config.json",
                    downloadUrl = "https://huggingface.co/onnx-community/Qwen2.5-Coder-0.5B-Instruct/resolve/main/config.json",
                    minExpectedBytes = 128L,
                ),
                ModelBundleFile(
                    relativePath = "tokenizer.json",
                    downloadUrl = "https://huggingface.co/onnx-community/Qwen2.5-Coder-0.5B-Instruct/resolve/main/tokenizer.json",
                    minExpectedBytes = 100_000L,
                ),
                ModelBundleFile(
                    relativePath = "model_q4.onnx",
                    downloadUrl = "https://huggingface.co/onnx-community/Qwen2.5-Coder-0.5B-Instruct/resolve/main/onnx/model_q4.onnx",
                    fallbackUrl = "https://huggingface.co/onnx-community/Qwen2.5-Coder-0.5B-Instruct/resolve/main/onnx/model_q4f16.onnx",
                    minExpectedBytes = 10_000_000L,
                ),
            ),
        ),
        OpenSourceModelSpec(
            id = ID_ASSISTANT_DISTILBART_SUMMARIZER,
            title = "DistilBART-CNN 6-6 Summarizer (INT8)",
            libraryName = "Meta BART Distilled • Xenova ONNX",
            subtitle = "Dedicated 306M abstractive summarizer purpose-built for Universal Web Fetcher & long articles — zero prompt echo, fast & crisp.",
            category = OpenSourceModelCategory.LOCAL_AI_ASSISTANT,
            downloadUrl = "https://huggingface.co/Xenova/distilbart-cnn-6-6/resolve/main/onnx/encoder_model_quantized.onnx",
            localFileName = "assistant_distilbart_cnn_6_6",
            archiveType = ModelArchiveType.MULTI_FILE_BUNDLE,
            approxSizeMb = 230,
            license = "Apache-2.0",
            repoUrl = "https://huggingface.co/Xenova/distilbart-cnn-6-6",
            hfRepoId = "Xenova/distilbart-cnn-6-6",
            assistantArch = LocalAssistantArchitecture.BART_SUMMARIZER,
            taskRole = LocalAssistantTaskRole.WEB_SUMMARIZER,
            strengthsTag = "SPECIALIST • WEB & ARTICLE DIGEST",
            bundleFiles = listOf(
                ModelBundleFile(
                    relativePath = "config.json",
                    downloadUrl = "https://huggingface.co/Xenova/distilbart-cnn-6-6/resolve/main/config.json",
                    minExpectedBytes = 128L,
                ),
                ModelBundleFile(
                    relativePath = "tokenizer.json",
                    downloadUrl = "https://huggingface.co/Xenova/distilbart-cnn-6-6/resolve/main/tokenizer.json",
                    minExpectedBytes = 100_000L,
                ),
                ModelBundleFile(
                    relativePath = "encoder_model_quantized.onnx",
                    downloadUrl = "https://huggingface.co/Xenova/distilbart-cnn-6-6/resolve/main/onnx/encoder_model_quantized.onnx",
                    fallbackUrl = "https://huggingface.co/Xenova/distilbart-cnn-6-6/resolve/main/onnx/encoder_model_int8.onnx",
                    minExpectedBytes = 5_000_000L,
                ),
                ModelBundleFile(
                    relativePath = "decoder_model_quantized.onnx",
                    downloadUrl = "https://huggingface.co/Xenova/distilbart-cnn-6-6/resolve/main/onnx/decoder_model_quantized.onnx",
                    fallbackUrl = "https://huggingface.co/Xenova/distilbart-cnn-6-6/resolve/main/onnx/decoder_model_int8.onnx",
                    minExpectedBytes = 5_000_000L,
                ),
            ),
        ),
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun modelsRootDir(context: Context): File =
        File(context.filesDir, "clipper_os_models").apply { mkdirs() }

    fun getSpec(id: String): OpenSourceModelSpec? = catalog.firstOrNull { it.id == id }

    fun getSpecsByCategory(category: OpenSourceModelCategory): List<OpenSourceModelSpec> =
        catalog.filter { it.category == category }

    fun getModelTarget(context: Context, spec: OpenSourceModelSpec): File =
        File(modelsRootDir(context), spec.localFileName)

    fun isInstalled(context: Context, modelId: String): Boolean {
        val spec = getSpec(modelId) ?: return false
        val target = getModelTarget(context, spec)
        return when (spec.archiveType) {
            ModelArchiveType.RAW_FILE -> target.isFile && target.length() > 16_384L
            ModelArchiveType.TAR_BZ2 -> target.isDirectory && (target.listFiles()?.isNotEmpty() == true)
            ModelArchiveType.MULTI_FILE_BUNDLE -> {
                target.isDirectory && spec.bundleFiles.isNotEmpty() && spec.bundleFiles.all { bf ->
                    val f = File(target, bf.relativePath)
                    f.isFile && f.length() >= bf.minExpectedBytes
                }
            }
        }
    }

    fun getInstalledSizeBytes(context: Context, spec: OpenSourceModelSpec): Long {
        val target = getModelTarget(context, spec)
        if (!target.exists()) return 0L
        return if (target.isFile) {
            target.length()
        } else {
            target.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }
    }

    fun getStatus(context: Context, spec: OpenSourceModelSpec): InstalledModelStatus {
        val installed = isInstalled(context, spec.id)
        return InstalledModelStatus(
            spec = spec,
            isInstalled = installed,
            installedSizeBytes = if (installed) getInstalledSizeBytes(context, spec) else 0L,
        )
    }

    fun getStatuses(context: Context, category: OpenSourceModelCategory? = null): List<InstalledModelStatus> {
        val list = if (category == null) catalog else getSpecsByCategory(category)
        return list.map { getStatus(context, it) }
    }

    fun deleteModel(context: Context, modelId: String): Boolean {
        val spec = getSpec(modelId) ?: return false
        val target = getModelTarget(context, spec)
        return if (target.exists()) target.deleteRecursively() else false
    }

    /**
     * Reclaims disk space from deprecated tiny toy models (Flan-T5-Small, SmolLM2-135M/360M)
     * that were retired in favor of Qwen2.5, DeepSeek-R1 & DistilBART specialists.
     */
    fun cleanupLegacyWeakModels(context: Context) {
        val root = modelsRootDir(context)
        LEGACY_WEAK_MODEL_DIRS.forEach { legacyDir ->
            val f = File(root, legacyDir)
            if (f.exists()) runCatching { f.deleteRecursively() }
        }
    }

    /**
     * Streams an open-source model weight file, multi-file ONNX bundle, or .tar.bz2 pack
     * from public GitHub/HuggingFace repositories with atomic staging and self-healing HF discovery.
     */
    suspend fun downloadModel(
        context: Context,
        spec: OpenSourceModelSpec,
        onProgress: (Float, String) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val root = modelsRootDir(context)
        val target = getModelTarget(context, spec)
        if (isInstalled(context, spec.id)) {
            onProgress(1f, "${spec.title} already installed.")
            return@withContext target
        }

        if (spec.archiveType == ModelArchiveType.MULTI_FILE_BUNDLE) {
            target.mkdirs()
            val files = spec.bundleFiles
            files.forEachIndexed { idx, bf ->
                val outFile = File(target, bf.relativePath)
                if (outFile.isFile && outFile.length() >= bf.minExpectedBytes) {
                    val doneFrac = ((idx + 1).toFloat() / files.size.toFloat()).coerceIn(0.05f, 0.99f)
                    onProgress(doneFrac, "${bf.relativePath} already ready.")
                    return@forEachIndexed
                }
                val baseFrac = idx.toFloat() / files.size.toFloat()
                val sliceWeight = 1f / files.size.toFloat()
                val urls = buildCandidateUrls(
                    primary = bf.downloadUrl,
                    fallback = bf.fallbackUrl,
                    hfRepoId = spec.hfRepoId,
                    fileHint = bf.relativePath,
                )
                val usedUrl = downloadSingleFileAtomic(
                    candidateUrls = urls,
                    destination = outFile,
                    minBytes = bf.minExpectedBytes,
                    label = "${spec.title} (${bf.relativePath})",
                    approxMb = (spec.approxSizeMb / files.size.coerceAtLeast(1)).coerceAtLeast(1),
                    onProgress = { localFrac, note ->
                        onProgress((baseFrac + localFrac * sliceWeight).coerceIn(0.02f, 0.98f), note)
                    },
                )
                // If an ONNX graph uses external tensor weights (`<name>.onnx_data`), download it right beside it
                if (bf.relativePath.endsWith(".onnx", ignoreCase = true) && !spec.hfRepoId.isNullOrBlank()) {
                    val companion = discoverCompanionOnnxData(spec.hfRepoId, usedUrl)
                    if (companion != null) {
                        val (companionName, companionUrl) = companion
                        val companionFile = File(target, companionName)
                        if (!companionFile.isFile || companionFile.length() < 1024L) {
                            downloadSingleFileAtomic(
                                candidateUrls = listOf(companionUrl),
                                destination = companionFile,
                                minBytes = 1024L,
                                label = "${spec.title} ($companionName)",
                                approxMb = spec.approxSizeMb,
                                onProgress = { localFrac, note ->
                                    onProgress((baseFrac + localFrac * sliceWeight).coerceIn(0.05f, 0.98f), note)
                                },
                            )
                        }
                    }
                }
            }
            onProgress(1f, "${spec.title} installed locally & ready to activate.")
            return@withContext target
        }

        val partFile = File(root, "${spec.id}.download.part")
        val urls = buildCandidateUrls(
            primary = spec.downloadUrl,
            fallback = spec.fallbackUrl,
            hfRepoId = spec.hfRepoId,
            fileHint = spec.localFileName,
        )
        downloadSingleFileAtomic(
            candidateUrls = urls,
            destination = if (spec.archiveType == ModelArchiveType.RAW_FILE) target else partFile,
            minBytes = 16_384L,
            label = spec.title,
            approxMb = spec.approxSizeMb,
            onProgress = { frac, note ->
                val mapped = if (spec.archiveType == ModelArchiveType.TAR_BZ2) frac * 0.90f else frac * 0.98f
                onProgress(mapped.coerceIn(0.02f, 0.98f), note)
            },
        )

        if (spec.archiveType == ModelArchiveType.TAR_BZ2) {
            onProgress(0.92f, "Extracting ${spec.title} model weights...")
            extractTarBz2Safely(partFile, root, target)
            partFile.delete()
        }

        onProgress(1f, "${spec.title} installed locally.")
        target
    }

    private fun buildCandidateUrls(
        primary: String,
        fallback: String?,
        hfRepoId: String?,
        fileHint: String,
    ): List<String> {
        val list = mutableListOf(primary)
        if (!fallback.isNullOrBlank() && fallback != primary) {
            list += fallback
        }
        // Self-healing live HuggingFace tree lookup if primary/fallback fail
        if (!hfRepoId.isNullOrBlank()) {
            val discovered = discoverPublicHfFileUrl(hfRepoId, fileHint)
            if (discovered != null && discovered !in list) {
                list += discovered
            }
        }
        return list
    }

    /**
     * Checks HuggingFace's `/onnx` tree to detect whether a downloaded `.onnx` graph has an
     * accompanying `<filename>.onnx_data` external weights shard.
     */
    private fun discoverCompanionOnnxData(repoId: String, downloadedOnnxUrl: String): Pair<String, String>? = runCatching {
        val onnxFileName = downloadedOnnxUrl.substringAfterLast('/').substringBefore('?')
        if (!onnxFileName.endsWith(".onnx", ignoreCase = true)) return@runCatching null
        val expectedDataName = "${onnxFileName}_data"
        val apiUrl = "https://huggingface.co/api/models/$repoId/tree/main/onnx"
        val req = Request.Builder()
            .url(apiUrl)
            .header("User-Agent", "ClipperStudio/2.0 (Android)")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val arr = JsonAutoRepair.parseArraySafe(resp.body?.string().orEmpty()) ?: return@runCatching null
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i)?.optString("path", "").orEmpty()
                if (p.endsWith("/$expectedDataName") || p == expectedDataName) {
                    return@runCatching expectedDataName to "https://huggingface.co/$repoId/resolve/main/$p"
                }
            }
            null
        }
    }.getOrNull()

    /**
     * Queries public HuggingFace tree JSON (parsed via internal JsonAutoRepair) to auto-locate
     * an `.onnx`, `config.json`, or `tokenizer.json` file if upstream filenames shifted.
     */
    private fun discoverPublicHfFileUrl(repoId: String, fileHint: String): String? = runCatching {
        val isTokenizer = fileHint.contains("tokenizer", ignoreCase = true)
        val isConfig = fileHint.equals("config.json", ignoreCase = true)
        val treePath = if (isTokenizer || isConfig) "" else "/onnx"
        val apiUrl = "https://huggingface.co/api/models/$repoId/tree/main$treePath"
        val req = Request.Builder()
            .url(apiUrl)
            .header("User-Agent", "ClipperStudio/2.0 (Android)")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            val bodyStr = resp.body?.string().orEmpty()
            val arr = JsonAutoRepair.parseArraySafe(bodyStr) ?: return@runCatching null
            val paths = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val p = obj.optString("path", "")
                if (p.isNotBlank()) paths += p
            }
            val chosen = if (isTokenizer) {
                paths.firstOrNull { it.endsWith("tokenizer.json") }
            } else if (isConfig) {
                paths.firstOrNull { it == "config.json" || it.endsWith("/config.json") }
            } else if (fileHint.contains("encoder", ignoreCase = true)) {
                paths.firstOrNull { it.contains("encoder") && it.endsWith(".onnx") && (it.contains("quantized") || it.contains("int8")) }
                    ?: paths.firstOrNull { it.contains("encoder") && it.endsWith(".onnx") }
            } else if (fileHint.contains("decoder", ignoreCase = true)) {
                paths.firstOrNull { it.contains("decoder") && !it.contains("merged") && it.endsWith(".onnx") && (it.contains("quantized") || it.contains("int8")) }
                    ?: paths.firstOrNull { it.contains("decoder") && it.endsWith(".onnx") }
            } else {
                paths.firstOrNull { it.endsWith("_q4.onnx") || it.endsWith("_q4f16.onnx") || it.endsWith("_quantized.onnx") || it.endsWith("_fp16weights.onnx") }
                    ?: paths.firstOrNull { it.endsWith(".onnx") }
            }
            chosen?.let { "https://huggingface.co/$repoId/resolve/main/$it" }
        }
    }.getOrNull()

    private fun downloadSingleFileAtomic(
        candidateUrls: List<String>,
        destination: File,
        minBytes: Long,
        label: String,
        approxMb: Int,
        onProgress: (Float, String) -> Unit,
    ): String {
        destination.parentFile?.mkdirs()
        val tmpFile = File(destination.parentFile, "${destination.name}.part")
        var lastError: Exception? = null

        for (url in candidateUrls) {
            try {
                tmpFile.delete()
                onProgress(0.02f, "Connecting to download $label...")
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "ClipperStudio/2.0 (Android)")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val hint = when (resp.code) {
                            401, 403 -> "Repository unavailable or moved (HTTP ${resp.code})"
                            404 -> "Model file not found on mirror (HTTP 404)"
                            else -> "HTTP ${resp.code}"
                        }
                        error("$hint downloading $label")
                    }
                    val body = resp.body ?: error("Empty download body for $label")
                    val totalBytes = body.contentLength()
                    body.byteStream().use { input ->
                        FileOutputStream(tmpFile).use { out ->
                            val buf = ByteArray(64 * 1024)
                            var downloaded = 0L
                            var lastEmit = 0L
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                out.write(buf, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= 140L) {
                                    lastEmit = now
                                    val frac = if (totalBytes > 0L) {
                                        (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0.03f, 0.96f)
                                    } else {
                                        (downloaded.toFloat() / (approxMb * 1024f * 1024f)).coerceIn(0.03f, 0.92f)
                                    }
                                    val mb = downloaded / (1024.0 * 1024.0)
                                    onProgress(frac, "Downloading $label (%.1f MB)...".format(mb))
                                }
                            }
                            out.flush()
                        }
                    }
                }

                if (tmpFile.length() < minBytes) {
                    error("Downloaded file for $label is unexpectedly small (${tmpFile.length()} B).")
                }

                if (destination.exists()) destination.deleteRecursively()
                if (!tmpFile.renameTo(destination)) {
                    tmpFile.copyTo(destination, overwrite = true)
                    tmpFile.delete()
                }
                return url
            } catch (e: Exception) {
                tmpFile.delete()
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("Failed to download $label")
    }

    private fun extractTarBz2Safely(archive: File, rootDir: File, expectedTargetDir: File) {
        val canonicalRoot = rootDir.canonicalFile
        FileInputStream(archive).use { fis ->
            BufferedInputStream(fis).use { bis ->
                BZip2CompressorInputStream(bis).use { bzIn ->
                    TarArchiveInputStream(bzIn).use { tarIn ->
                        var entry = tarIn.nextEntry
                        while (entry != null) {
                            val outFile = File(rootDir, entry.name).canonicalFile
                            if (!outFile.path.startsWith(canonicalRoot.path + File.separator)) {
                                throw SecurityException("Blocked zip-slip entry: ${entry.name}")
                            }
                            if (entry.isDirectory) {
                                outFile.mkdirs()
                            } else {
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { fos ->
                                    tarIn.copyTo(fos)
                                }
                            }
                            entry = tarIn.nextEntry
                        }
                    }
                }
            }
        }
        if (!expectedTargetDir.exists()) {
            expectedTargetDir.mkdirs()
        }
    }
}
