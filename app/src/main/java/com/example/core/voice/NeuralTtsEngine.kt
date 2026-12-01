package com.example.core.voice

import android.content.Context
import android.net.Uri
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import io.github.whitemagic2014.tts.TTS
import io.github.whitemagic2014.tts.TTSVoice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Multi-Backend Real Neural Text-to-Speech Synthesis Engine:
 *
 *  1. Kokoro-82M (On-Device Offline Neural via `com.k2fsa.sherpa.onnx.OfflineTts`, native 24 kHz float PCM)
 *  2. Piper VITS (On-Device Offline Neural via `com.k2fsa.sherpa.onnx.OfflineTts`, native 22.05 kHz float PCM)
 *  3. Edge-TTS (Microsoft Neural Read-Aloud via `io.github.whitemagic2014:tts-edge-java` Sec-MS-GEC v2)
 *  4. Coqui XTTS-v2 (Real Self-Hosted HTTP Server Client with reference `.wav` zero-shot cloning)
 *  5. Resemble Chatterbox (Real Self-Hosted FastAPI / OpenAI-compatible Server Client with exaggeration & reference `.wav`)
 *
 * All neural engines return raw uncompressed FloatArray PCM at their native sample rate.
 */
object NeuralTtsEngine {

    private val serverLock = Any()
    private var cachedPackId: String? = null
    private var cachedOfflineTts: OfflineTts? = null

    private val serverHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    /**
     * Synthesizes raw uncompressed float PCM using Kokoro-82M or Piper VITS locally via sherpa-onnx.
     */
    suspend fun synthesizeLocalSherpaOnnx(
        context: Context,
        script: String,
        profile: VoiceProfile,
        params: VoiceGenerationParams,
        onProgress: (Float) -> Unit,
    ): DecodedMonoAudio = withContext(Dispatchers.IO) {
        val resolved = GithubVoiceModelManager.resolveBestInstalledPackForVoice(context, profile)
            ?: error(
                "${profile.engine.shortLabel} model pack is not downloaded yet. Tap Download in Open-Source Neural Models first.",
            )

        onProgress(0.15f)
        val tts = obtainOrCreateOfflineTts(resolved)

        val clauses = VoiceStudioDspEngine.splitScriptIntoNaturalSentences(script, params.phrasing)
        require(clauses.isNotEmpty()) { "Enter some text to generate speech." }

        val stitched = ArrayList<Float>(resolved.backend.defaultRate() * 4)
        var nativeSr = profile.nativeSampleRate
        val safeSpeed = params.speed.coerceIn(0.60f, 1.60f)

        clauses.forEachIndexed { idx, clause ->
            onProgress(0.22f + (idx.toFloat() / clauses.size.toFloat()) * 0.58f)
            val generated = tts.generate(
                text = clause.text,
                sid = profile.speakerId.coerceAtLeast(0),
                speed = safeSpeed,
            )
            if (generated.samples.isNotEmpty()) {
                nativeSr = generated.sampleRate.takeIf { it in 8000..96000 } ?: nativeSr
                val faded = VoiceStudioDspEngine.applySmoothEdgeFades(generated.samples, nativeSr, fadeMs = 4f)
                for (s in faded) stitched.add(s)
                if (idx < clauses.lastIndex) {
                    val pauseSamples = ((clause.trailingPauseMs / 1000f) * nativeSr).roundToInt().coerceAtLeast(0)
                    repeat(pauseSamples) { stitched.add(0f) }
                }
            }
        }

        require(stitched.isNotEmpty()) {
            "Local ${profile.engine.shortLabel} ONNX model returned empty audio."
        }
        DecodedMonoAudio(stitched.toFloatArray(), nativeSr)
    }

    private fun obtainOrCreateOfflineTts(resolved: ResolvedOnnxModelFiles): OfflineTts {
        synchronized(serverLock) {
            val existing = cachedOfflineTts
            if (existing != null && cachedPackId == resolved.packId) {
                return existing
            }
            runCatching { existing?.release() }
            cachedOfflineTts = null
            cachedPackId = null

            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            val modelConfig = when (resolved.backend) {
                VoiceEngineBackend.KOKORO_LOCAL -> OfflineTtsModelConfig(
                    kokoro = OfflineTtsKokoroModelConfig(
                        model = resolved.modelPath,
                        voices = resolved.voicesPath,
                        tokens = resolved.tokensPath,
                        dataDir = resolved.dataDirPath,
                        lexicon = resolved.lexiconPath,
                        lengthScale = 1.0f,
                    ),
                    numThreads = threads,
                    debug = false,
                    provider = "cpu",
                )
                VoiceEngineBackend.PIPER_LOCAL -> OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = resolved.modelPath,
                        lexicon = resolved.lexiconPath,
                        tokens = resolved.tokensPath,
                        dataDir = resolved.dataDirPath,
                        noiseScale = 0.667f,
                        noiseScaleW = 0.8f,
                        lengthScale = 1.0f,
                    ),
                    numThreads = threads,
                    debug = false,
                    provider = "cpu",
                )
                else -> error("Unsupported local ONNX backend: ${resolved.backend}")
            }

            val config = OfflineTtsConfig(
                model = modelConfig,
                maxNumSentences = 2,
                silenceScale = 0.25f,
            )
            val created = OfflineTts(assetManager = null, config = config)
            cachedOfflineTts = created
            cachedPackId = resolved.packId
            return created
        }
    }

    fun releaseCachedLocalTts() {
        synchronized(serverLock) {
            runCatching { cachedOfflineTts?.release() }
            cachedOfflineTts = null
            cachedPackId = null
        }
    }

    /**
     * Synthesizes studio-grade Microsoft Edge Neural voices using `tts-edge-java` (Sec-MS-GEC v2)
     * and decodes immediately into raw uncompressed FloatArray PCM.
     */
    suspend fun synthesizeEdgeNeural(
        context: Context,
        script: String,
        profile: VoiceProfile,
        params: VoiceGenerationParams,
        onProgress: (Float) -> Unit,
    ): DecodedMonoAudio = withContext(Dispatchers.IO) {
        val targetShortName = profile.edgeShortName ?: "en-US-AndrewMultilingualNeural"
        onProgress(0.14f)

        val voiceList = runCatching { TTSVoice.provides() }.getOrNull().orEmpty()
        val matchedVoice = voiceList.firstOrNull {
            it.shortName.equals(targetShortName, ignoreCase = true)
        } ?: voiceList.firstOrNull {
            it.shortName.contains("Andrew", ignoreCase = true)
        } ?: voiceList.firstOrNull()
            ?: error("Edge-TTS voice catalog could not be loaded.")

        val ratePercent = (((params.speed - 1.0f) * 100f).roundToInt()).coerceIn(-45, 75)
        val rateStr = if (ratePercent >= 0) "+${ratePercent}%" else "${ratePercent}%"

        // Only shift pitch inside Edge SSML when the user explicitly requests a pitch adjustment
        val pitchHz = (params.pitchSemitones * 8f).roundToInt().coerceIn(-40, 40)
        val pitchStr = if (pitchHz >= 0) "+${pitchHz}Hz" else "${pitchHz}Hz"

        val tempDir = File(context.cacheDir, "edge_tts_tmp").apply { mkdirs() }
        val baseName = "edge_${System.currentTimeMillis()}"
        var producedFile: File? = null

        try {
            onProgress(0.30f)
            val tts = TTS(matchedVoice, script.trim())
                .storage(tempDir.absolutePath)
                .fileName(baseName)
                .overwrite(true)
                .voiceRate(rateStr)
                .voicePitch(pitchStr)
                .voiceVolume("+0%")
                .formatMp3()

            val fileNameResult = tts.trans()
            onProgress(0.64f)

            val candidates = listOfNotNull(
                fileNameResult?.let { File(tempDir, it) },
                fileNameResult?.let { File(it) },
                File(tempDir, "$baseName.mp3"),
                File(tempDir, "$baseName.wav"),
                File(tempDir, baseName),
            )
            producedFile = candidates.firstOrNull { it.exists() && it.length() > 256L }
                ?: tempDir.listFiles()
                    ?.filter { it.name.startsWith(baseName) && it.length() > 256L }
                    ?.maxByOrNull { it.lastModified() }
                ?: error("Edge-TTS did not return audio. Check your internet connection or switch to an offline Kokoro/Piper model.")

            onProgress(0.75f)
            val decoded = if (producedFile.name.endsWith(".wav", ignoreCase = true)) {
                VoiceStudioDspEngine.readWavToMonoFloat(producedFile)
                    ?: VoiceStudioDspEngine.decodeAudioUriToMonoPcm(context, Uri.fromFile(producedFile), maxDurationSec = 300f)
            } else {
                VoiceStudioDspEngine.decodeAudioUriToMonoPcm(context, Uri.fromFile(producedFile), maxDurationSec = 300f)
            }

            require(decoded.samples.isNotEmpty()) {
                "Decoded Edge-TTS stream was empty."
            }
            decoded
        } finally {
            producedFile?.delete()
            tempDir.listFiles()?.filter { it.name.startsWith(baseName) }?.forEach { it.delete() }
        }
    }

    /**
     * Real HTTP integration for Self-Hosted Open-Source Voice Cloning LLMs:
     * - Qwen3-TTS (`pip install -U qwen-tts` • 1.7B & 0.6B parameter sizes • 3-second voice cloning • Apache 2.0)
     * - Chatterbox Turbo (`resemble-ai/chatterbox` • 23 languages + emotional expression controls • MIT)
     * - OpenVoice v2 (`myshell-ai/OpenVoice` • tone color, emotion, accent & rhythm control • MIT)
     * - CosyVoice 3 (`FunAudioLLM/CosyVoice` • cross-lingual zero-shot voice cloning • Apache 2.0)
     * - Coqui XTTS-v2 (`coqui-ai/TTS` • multi-lingual WAV cloning)
     *
     * Sends the actual script + reference WAV voice sample and decodes the raw uncompressed WAV response.
     */
    suspend fun synthesizeSelfHostedServer(
        context: Context,
        backend: VoiceEngineBackend,
        serverBaseUrl: String,
        script: String,
        referenceWavFile: File?,
        params: VoiceGenerationParams,
        onProgress: (Float) -> Unit,
    ): DecodedMonoAudio = withContext(Dispatchers.IO) {
        val cleanedUrl = normalizeServerUrl(serverBaseUrl)
        require(cleanedUrl.startsWith("http://") || cleanedUrl.startsWith("https://")) {
            "Enter your self-hosted ${backend.shortLabel} server URL (e.g. http://192.168.1.50:8020) in the Voice Cloning LLM Server panel, or leave it blank to use instant On-Device Reference Matching."
        }

        onProgress(0.18f)
        val request = when (backend) {
            VoiceEngineBackend.SELF_HOSTED_QWEN3_TTS -> buildQwen3TtsRequest(
                baseUrl = cleanedUrl,
                script = script,
                paramSize = params.qwenParamSize,
                language = params.serverLanguage.ifBlank { "en" },
                speed = params.speed,
                referenceWavFile = referenceWavFile,
            )
            VoiceEngineBackend.SELF_HOSTED_CHATTERBOX -> buildChatterboxRequest(
                baseUrl = cleanedUrl,
                script = script,
                speed = params.speed,
                exaggeration = params.styleExaggeration.coerceIn(0.15f, 1.5f),
                referenceWavFile = referenceWavFile,
                turboMode = params.chatterboxTurboMode,
                language = params.serverLanguage.ifBlank { "en" },
                emotion = params.cloneEmotion.apiTag,
            )
            VoiceEngineBackend.SELF_HOSTED_OPENVOICE -> buildOpenVoiceRequest(
                baseUrl = cleanedUrl,
                script = script,
                accent = params.openVoiceAccent.accentCode,
                emotion = params.cloneEmotion.apiTag,
                rhythmScale = params.openVoiceRhythmScale,
                speed = params.speed,
                referenceWavFile = referenceWavFile,
            )
            VoiceEngineBackend.SELF_HOSTED_COSYVOICE3 -> buildCosyVoice3Request(
                baseUrl = cleanedUrl,
                script = script,
                language = params.serverLanguage.ifBlank { "en" },
                speed = params.speed,
                referenceWavFile = referenceWavFile,
            )
            VoiceEngineBackend.SELF_HOSTED_XTTS -> buildXttsV2Request(
                baseUrl = cleanedUrl,
                script = script,
                language = params.serverLanguage.ifBlank { "en" },
                referenceWavFile = referenceWavFile,
            )
            else -> error("Not a self-hosted server backend: $backend")
        }

        onProgress(0.35f)
        val tempResponseFile = File(context.cacheDir, "server_tts_${System.currentTimeMillis()}.wav")
        try {
            serverHttpClient.newCall(request).execute().use { response ->
                require(response.isSuccessful) {
                    val snippet = runCatching { response.body?.string()?.take(180) }.getOrNull().orEmpty()
                    "${backend.shortLabel} server returned HTTP ${response.code}${if (snippet.isNotBlank()) ": $snippet" else ""}"
                }
                val bytes = response.body?.bytes()
                require(bytes != null && bytes.size > 44) {
                    "${backend.shortLabel} server returned an empty audio payload."
                }
                tempResponseFile.writeBytes(bytes)
            }

            onProgress(0.75f)
            val wavDecoded = VoiceStudioDspEngine.readWavToMonoFloat(tempResponseFile)
            val decoded = wavDecoded
                ?: VoiceStudioDspEngine.decodeAudioUriToMonoPcm(context, Uri.fromFile(tempResponseFile), maxDurationSec = 300f)

            require(decoded.samples.isNotEmpty()) {
                "Could not decode audio returned from ${backend.shortLabel} server."
            }
            decoded
        } finally {
            tempResponseFile.delete()
        }
    }

    fun normalizeServerUrl(raw: String): String =
        raw.trim().trimEnd('/')

    fun buildQwen3TtsRequest(
        baseUrl: String,
        script: String,
        paramSize: Qwen3ParamSize = Qwen3ParamSize.SIZE_1_7B,
        language: String = "en",
        speed: Float = 1.0f,
        referenceWavFile: File? = null,
    ): Request {
        val hasReference = referenceWavFile != null && referenceWavFile.exists()
        val endpoint = when {
            baseUrl.endsWith("/v1/audio/speech") || baseUrl.endsWith("/api/qwen3-tts") || baseUrl.endsWith("/tts") -> baseUrl
            hasReference -> "$baseUrl/api/qwen3-tts"
            else -> "$baseUrl/v1/audio/speech"
        }
        val modelId = "Qwen3-TTS-${paramSize.modelTag}"
        val spd = String.format(Locale.US, "%.2f", speed)

        return if (hasReference) {
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("model", modelId)
                .addFormDataPart("parameter_size", paramSize.modelTag)
                .addFormDataPart("text", script)
                .addFormDataPart("input", script)
                .addFormDataPart("language", language)
                .addFormDataPart("speed", spd)
                .addFormDataPart("stream", "true")
                .addFormDataPart("response_format", "wav")
                .addFormDataPart(
                    "prompt_audio",
                    referenceWavFile!!.name,
                    referenceWavFile.asRequestBody("audio/wav".toMediaType()),
                )
                .build()
            Request.Builder()
                .url(endpoint)
                .post(multipart)
                .build()
        } else {
            val json = """{"model":${quoteJson(modelId)},"parameter_size":${quoteJson(paramSize.modelTag)},"input":${quoteJson(script)},"language":${quoteJson(language)},"speed":$spd,"response_format":"wav","stream":true}"""
            Request.Builder()
                .url(endpoint)
                .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
        }
    }

    fun buildOpenVoiceRequest(
        baseUrl: String,
        script: String,
        accent: String = "en-us",
        emotion: String = "neutral",
        rhythmScale: Float = 1.0f,
        speed: Float = 1.0f,
        referenceWavFile: File? = null,
    ): Request {
        val hasReference = referenceWavFile != null && referenceWavFile.exists()
        val endpoint = when {
            baseUrl.endsWith("/api/openvoice") || baseUrl.endsWith("/tts") || baseUrl.endsWith("/v1/audio/speech") -> baseUrl
            else -> "$baseUrl/api/openvoice"
        }
        val spd = String.format(Locale.US, "%.2f", speed)
        val rhy = String.format(Locale.US, "%.2f", rhythmScale)

        return if (hasReference) {
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("text", script)
                .addFormDataPart("accent", accent)
                .addFormDataPart("emotion", emotion)
                .addFormDataPart("rhythm", rhy)
                .addFormDataPart("speed", spd)
                .addFormDataPart("response_format", "wav")
                .addFormDataPart(
                    "reference_speaker",
                    referenceWavFile!!.name,
                    referenceWavFile.asRequestBody("audio/wav".toMediaType()),
                )
                .build()
            Request.Builder()
                .url(endpoint)
                .post(multipart)
                .build()
        } else {
            val json = """{"model":"openvoice-v2","text":${quoteJson(script)},"accent":${quoteJson(accent)},"emotion":${quoteJson(emotion)},"rhythm":$rhy,"speed":$spd,"response_format":"wav"}"""
            Request.Builder()
                .url(endpoint)
                .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
        }
    }

    fun buildCosyVoice3Request(
        baseUrl: String,
        script: String,
        language: String = "en",
        speed: Float = 1.0f,
        referenceWavFile: File? = null,
    ): Request {
        val hasReference = referenceWavFile != null && referenceWavFile.exists()
        val endpoint = when {
            baseUrl.endsWith("/inference_cross_lingual") || baseUrl.endsWith("/inference_zero_shot") || baseUrl.endsWith("/v1/audio/speech") -> baseUrl
            hasReference -> "$baseUrl/inference_cross_lingual"
            else -> "$baseUrl/v1/audio/speech"
        }
        val spd = String.format(Locale.US, "%.2f", speed)

        return if (hasReference) {
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("model", "CosyVoice3")
                .addFormDataPart("tts_text", script)
                .addFormDataPart("language", language)
                .addFormDataPart("speed", spd)
                .addFormDataPart("stream", "true")
                .addFormDataPart(
                    "prompt_wav",
                    referenceWavFile!!.name,
                    referenceWavFile.asRequestBody("audio/wav".toMediaType()),
                )
                .build()
            Request.Builder()
                .url(endpoint)
                .post(multipart)
                .build()
        } else {
            val json = """{"model":"CosyVoice3","input":${quoteJson(script)},"language":${quoteJson(language)},"speed":$spd,"response_format":"wav","stream":true}"""
            Request.Builder()
                .url(endpoint)
                .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
        }
    }

    fun buildXttsV2Request(
        baseUrl: String,
        script: String,
        language: String,
        referenceWavFile: File?,
    ): Request {
        val endpoint = if (baseUrl.endsWith("/tts_to_audio") || baseUrl.endsWith("/tts_to_audio/") || baseUrl.endsWith("/tts_stream")) {
            baseUrl
        } else {
            "$baseUrl/tts_to_audio/"
        }

        return if (referenceWavFile != null && referenceWavFile.exists()) {
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("text", script)
                .addFormDataPart("language", language)
                .addFormDataPart(
                    "speaker_wav",
                    referenceWavFile.name,
                    referenceWavFile.asRequestBody("audio/wav".toMediaType()),
                )
                .build()
            Request.Builder()
                .url(endpoint)
                .post(multipart)
                .build()
        } else {
            val json = """{"text":${quoteJson(script)},"language":${quoteJson(language)},"speaker_wav":"default"}"""
            Request.Builder()
                .url(endpoint)
                .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
        }
    }

    fun buildChatterboxRequest(
        baseUrl: String,
        script: String,
        speed: Float,
        exaggeration: Float,
        referenceWavFile: File?,
        turboMode: Boolean = true,
        language: String = "en",
        emotion: String = "neutral",
    ): Request {
        val hasReference = referenceWavFile != null && referenceWavFile.exists()
        val endpoint = when {
            baseUrl.endsWith("/tts") || baseUrl.endsWith("/v1/audio/speech") -> baseUrl
            hasReference -> "$baseUrl/tts"
            else -> "$baseUrl/v1/audio/speech"
        }
        val variant = if (turboMode) "chatterbox-turbo" else "chatterbox-standard"

        return if (hasReference) {
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("model", variant)
                .addFormDataPart("turbo", turboMode.toString())
                .addFormDataPart("text", script)
                .addFormDataPart("input", script)
                .addFormDataPart("language_id", language)
                .addFormDataPart("emotion", emotion)
                .addFormDataPart("response_format", "wav")
                .addFormDataPart("exaggeration", String.format(Locale.US, "%.2f", exaggeration))
                .addFormDataPart("cfg_weight", "0.50")
                .addFormDataPart(
                    "audio_prompt",
                    referenceWavFile!!.name,
                    referenceWavFile.asRequestBody("audio/wav".toMediaType()),
                )
                .build()
            Request.Builder()
                .url(endpoint)
                .post(multipart)
                .build()
        } else {
            val spd = String.format(Locale.US, "%.2f", speed)
            val exag = String.format(Locale.US, "%.2f", exaggeration)
            val json = """{"model":${quoteJson(variant)},"turbo":$turboMode,"input":${quoteJson(script)},"voice":"default","language_id":${quoteJson(language)},"emotion":${quoteJson(emotion)},"response_format":"wav","speed":$spd,"exaggeration":$exag,"cfg_weight":0.50}"""
            Request.Builder()
                .url(endpoint)
                .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
        }
    }

    private fun quoteJson(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append(String.format(Locale.US, "\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private fun VoiceEngineBackend.defaultRate(): Int = when (this) {
        VoiceEngineBackend.PIPER_LOCAL -> 22050
        else -> 24000
    }
}

