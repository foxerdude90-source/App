package com.example.core.assistant

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import com.example.core.jsonlab.JsonAutoRepair
import com.example.core.models.LocalAssistantArchitecture
import com.example.core.models.OpenSourceModelHub
import com.example.core.models.OpenSourceModelSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.max

data class LocalModelInferenceResult(
    val modelId: String,
    val modelTitle: String,
    val generatedText: String,
    val promptTokenCount: Int,
    val generatedTokenCount: Int,
    val elapsedMs: Long,
    val tokensPerSec: Float,
)

private data class ModelGraphConfig(
    val numKvHeads: Long = 2L,
    val headDim: Long = 64L,
    val decoderStartTokenId: Int? = null,
    val bosTokenId: Int? = null,
    val extraEosTokenIds: Set<Int> = emptySet(),
)

/**
 * Real on-device ONNX Runtime (`ai.onnxruntime.OrtSession`) generative language model engine.
 * Executes downloaded HuggingFace ONNX specialist weights directly on CPU — zero cloud calls, zero simulation.
 *
 * Deep-wired architectures:
 * - `CAUSAL_LM_CHATML`: Qwen2.5-0.5B, Qwen2.5-1.5B, Qwen2.5-Coder-0.5B (exact ChatML + dynamic KV cache)
 * - `DEEPSEEK_R1_REASONER`: DeepSeek-R1-Distill-Qwen-1.5B (exact R1 template + `<think>` separation)
 * - `BART_SUMMARIZER`: DistilBART-CNN-6-6 (clean prose-only encoder-decoder summarization, zero prompt echo)
 *
 * Anti-bug decoding guarantees:
 * - Hard No-Repeat 3-Gram Blocking (prevents infinite phrase looping)
 * - 64-token sliding repetition penalty + live stop-sequence & phrase-cycle truncation
 * - Exact `config.json` KV-cache shapes and BART decoder start tokens
 */
object OnnxLocalModelRuntime {

    private val mutex = Mutex()

    private var loadedModelId: String? = null
    private var loadedSpec: OpenSourceModelSpec? = null
    private var loadedConfig: ModelGraphConfig = ModelGraphConfig()
    private var tokenizer: HuggingFaceTokenizer? = null
    private var primarySession: OrtSession? = null
    private var decoderSession: OrtSession? = null

    fun currentLoadedModelId(): String? = loadedModelId

    suspend fun unload() = mutex.withLock {
        withContext(Dispatchers.IO) {
            releaseLocked()
        }
    }

    private fun releaseLocked() {
        runCatching { primarySession?.close() }
        runCatching { decoderSession?.close() }
        primarySession = null
        decoderSession = null
        tokenizer = null
        loadedModelId = null
        loadedSpec = null
        loadedConfig = ModelGraphConfig()
    }

    suspend fun ensureModelLoaded(context: Context, spec: OpenSourceModelSpec): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (loadedModelId == spec.id && primarySession != null && tokenizer != null) {
                return@withContext true
            }
            if (!OpenSourceModelHub.isInstalled(context, spec.id)) {
                return@withContext false
            }
            loadInsideLock(context, spec)
            true
        }
    }

    /**
     * Runs real autoregressive ONNX inference on the loaded local specialist model.
     */
    suspend fun generate(
        context: Context,
        spec: OpenSourceModelSpec,
        systemInstruction: String,
        userPrompt: String,
        maxNewTokens: Int = 128,
        onPartialText: ((String) -> Unit)? = null,
    ): LocalModelInferenceResult = mutex.withLock {
        withContext(Dispatchers.Default) {
            if (loadedModelId != spec.id || primarySession == null || tokenizer == null) {
                loadInsideLock(context, spec)
            }
            val tok = tokenizer ?: error("Tokenizer not loaded.")
            val session = primarySession ?: error("ONNX session not loaded.")
            val cfg = loadedConfig
            val env = OrtEnvironment.getEnvironment()
            val startMs = System.currentTimeMillis()
            val eosSet = tok.eosTokenIds + cfg.extraEosTokenIds

            val (promptLen, generatedIds, rawText) = when (spec.assistantArch) {
                LocalAssistantArchitecture.BART_SUMMARIZER -> {
                    val dec = decoderSession ?: error("Decoder ONNX session not loaded.")
                    // BART is a dedicated news/article summarizer — NEVER prepend system instructions!
                    runBartSummarizer(
                        env = env,
                        encoder = session,
                        decoder = dec,
                        tokenizer = tok,
                        config = cfg,
                        eosSet = eosSet,
                        sourceText = userPrompt.trim(),
                        maxNewTokens = maxNewTokens.coerceIn(32, 140),
                        onPartialText = onPartialText,
                    )
                }
                LocalAssistantArchitecture.DEEPSEEK_R1_REASONER -> {
                    val prompt = buildDeepSeekPrompt(tok, systemInstruction, userPrompt)
                    runCausalLm(
                        env = env,
                        session = session,
                        tokenizer = tok,
                        config = cfg,
                        eosSet = eosSet,
                        prompt = prompt,
                        maxNewTokens = maxNewTokens.coerceIn(48, 220),
                        onPartialText = { partial ->
                            onPartialText?.invoke(formatDeepSeekOutput(partial))
                        },
                    )
                }
                LocalAssistantArchitecture.CAUSAL_LM_CHATML -> {
                    val chatPrompt = buildString {
                        append("<|im_start|>system\n")
                        append(systemInstruction.trim())
                        append("<|im_end|>\n<|im_start|>user\n")
                        append(userPrompt.trim())
                        append("<|im_end|>\n<|im_start|>assistant\n")
                    }
                    runCausalLm(
                        env = env,
                        session = session,
                        tokenizer = tok,
                        config = cfg,
                        eosSet = eosSet,
                        prompt = chatPrompt,
                        maxNewTokens = maxNewTokens.coerceIn(32, 192),
                        onPartialText = onPartialText,
                    )
                }
                LocalAssistantArchitecture.NONE -> error("Unsupported assistant architecture.")
            }

            val cleaned = if (spec.assistantArch == LocalAssistantArchitecture.DEEPSEEK_R1_REASONER) {
                formatDeepSeekOutput(rawText)
            } else {
                sanitizeGeneratedText(rawText)
            }

            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val tps = generatedIds.size * 1000f / elapsed.toFloat()

            LocalModelInferenceResult(
                modelId = spec.id,
                modelTitle = spec.title,
                generatedText = cleaned,
                promptTokenCount = promptLen,
                generatedTokenCount = generatedIds.size,
                elapsedMs = elapsed,
                tokensPerSec = tps,
            )
        }
    }

    private fun buildDeepSeekPrompt(
        tokenizer: HuggingFaceTokenizer,
        systemInstruction: String,
        userPrompt: String,
    ): String {
        val bos = "<｜begin▁of▁sentence｜>"
        val userTok = "<｜User｜>"
        val asstTok = "<｜Assistant｜>"
        return if (tokenizer.hasToken(userTok) && tokenizer.hasToken(asstTok)) {
            buildString {
                if (tokenizer.hasToken(bos)) append(bos)
                append(systemInstruction.trim())
                append("\n")
                append(userTok)
                append(userPrompt.trim())
                append(asstTok)
                append("<think>\n")
            }
        } else {
            buildString {
                append("<|im_start|>system\n")
                append(systemInstruction.trim())
                append("<|im_end|>\n<|im_start|>user\n")
                append(userPrompt.trim())
                append("<|im_end|>\n<|im_start|>assistant\n")
            }
        }
    }

    private fun loadInsideLock(context: Context, spec: OpenSourceModelSpec) {
        if (!OpenSourceModelHub.isInstalled(context, spec.id)) {
            error("${spec.title} is not downloaded yet.")
        }
        releaseLocked()
        val dir = OpenSourceModelHub.getModelTarget(context, spec)
        val tokFile = File(dir, "tokenizer.json")
        require(tokFile.isFile) { "Missing tokenizer.json for ${spec.title}." }

        val env = try {
            runCatching { System.loadLibrary("onnxruntime") }
            OrtEnvironment.getEnvironment()
        } catch (t: Throwable) {
            var root: Throwable = t
            while (root.cause != null && root.cause !== root) {
                root = root.cause!!
            }
            throw IllegalStateException(
                "ONNX Runtime failed to initialize: ${root.javaClass.simpleName}: ${root.message ?: "native library error"}",
                t,
            )
        }
        val opts = OrtSession.SessionOptions().apply {
            val cores = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            setIntraOpNumThreads(cores)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
        }
        try {
            val tok = HuggingFaceTokenizer.loadFromFile(tokFile)
            val cfg = parseModelGraphConfig(File(dir, "config.json"))
            when (spec.assistantArch) {
                LocalAssistantArchitecture.BART_SUMMARIZER -> {
                    val encFile = listOf("encoder_model_quantized.onnx", "encoder_model.onnx")
                        .map { File(dir, it) }
                        .firstOrNull { it.isFile }
                        ?: error("Missing encoder ONNX file for ${spec.title}.")
                    val decFile = listOf("decoder_model_quantized.onnx", "decoder_model.onnx")
                        .map { File(dir, it) }
                        .firstOrNull { it.isFile }
                        ?: error("Missing decoder ONNX file for ${spec.title}.")
                    primarySession = env.createSession(encFile.absolutePath, opts)
                    decoderSession = env.createSession(decFile.absolutePath, opts)
                }
                LocalAssistantArchitecture.CAUSAL_LM_CHATML,
                LocalAssistantArchitecture.DEEPSEEK_R1_REASONER,
                -> {
                    val modelFile = listOf("model_q4.onnx", "model_q4f16.onnx", "model.onnx")
                        .map { File(dir, it) }
                        .firstOrNull { it.isFile }
                        ?: error("Missing ONNX model file for ${spec.title}.")
                    primarySession = env.createSession(modelFile.absolutePath, opts)
                    decoderSession = null
                }
                LocalAssistantArchitecture.NONE -> error("Invalid assistant model.")
            }
            tokenizer = tok
            loadedConfig = cfg
            loadedModelId = spec.id
            loadedSpec = spec
        } catch (t: Throwable) {
            releaseLocked()
            throw IllegalStateException("Could not load ${spec.title}: ${t.message}", t)
        }
    }

    private fun parseModelGraphConfig(configFile: File): ModelGraphConfig {
        if (!configFile.isFile) return ModelGraphConfig()
        val obj = runCatching { JsonAutoRepair.parseObjectSafe(configFile.readText()) }.getOrNull()
            ?: return ModelGraphConfig()
        val hiddenSize = obj.optInt("hidden_size", obj.optInt("d_model", 896)).coerceAtLeast(64)
        val numHeads = obj.optInt("num_attention_heads", obj.optInt("decoder_attention_heads", 14)).coerceAtLeast(1)
        val kvHeads = obj.optInt("num_key_value_heads", numHeads).coerceAtLeast(1)
        val headDim = obj.optInt("head_dim", hiddenSize / numHeads).coerceAtLeast(16)
        val decStart = if (obj.has("decoder_start_token_id")) obj.optInt("decoder_start_token_id", -1).takeIf { it >= 0 } else null
        val bos = if (obj.has("bos_token_id")) obj.optInt("bos_token_id", -1).takeIf { it >= 0 } else null
        val extraEos = HashSet<Int>()
        val rawEos = obj.opt("eos_token_id")
        when (rawEos) {
            is Number -> extraEos += rawEos.toInt()
            is org.json.JSONArray -> {
                for (i in 0 until rawEos.length()) {
                    val id = rawEos.optInt(i, -1)
                    if (id >= 0) extraEos += id
                }
            }
        }
        return ModelGraphConfig(
            numKvHeads = kvHeads.toLong(),
            headDim = headDim.toLong(),
            decoderStartTokenId = decStart,
            bosTokenId = bos,
            extraEosTokenIds = extraEos,
        )
    }

    private suspend fun runBartSummarizer(
        env: OrtEnvironment,
        encoder: OrtSession,
        decoder: OrtSession,
        tokenizer: HuggingFaceTokenizer,
        config: ModelGraphConfig,
        eosSet: Set<Int>,
        sourceText: String,
        maxNewTokens: Int,
        onPartialText: ((String) -> Unit)?,
    ): Triple<Int, List<Long>, String> {
        val rawIds = tokenizer.encode(sourceText, addBos = true, addEos = true)
        val srcIds = if (rawIds.size > 512) {
            val cut = rawIds.copyOfRange(0, 512)
            cut[511] = (eosSet.firstOrNull() ?: 2).toLong()
            cut
        } else {
            rawIds
        }
        val srcLen = srcIds.size
        val attnMask = LongArray(srcLen) { 1L }

        val encInputIds = OnnxTensor.createTensor(env, LongBuffer.wrap(srcIds), longArrayOf(1L, srcLen.toLong()))
        val encAttnMask = OnnxTensor.createTensor(env, LongBuffer.wrap(attnMask), longArrayOf(1L, srcLen.toLong()))

        var encResult: OrtSession.Result? = null
        try {
            val encInputs = LinkedHashMap<String, OnnxTensor>()
            encInputs["input_ids"] = encInputIds
            if ("attention_mask" in encoder.inputNames) {
                encInputs["attention_mask"] = encAttnMask
            }
            encResult = encoder.run(encInputs)
            val hiddenTensor = encResult[0] as OnnxTensor

            // DistilBART-CNN starts decoder with [decoder_start_token_id=2 (</s>), forced_bos_token_id=0 (<s>)]
            val startTok = (config.decoderStartTokenId ?: 2).toLong()
            val bosTok = (config.bosTokenId ?: tokenizer.bosTokenId ?: 0).toLong()
            val decSequence = ArrayList<Long>(maxNewTokens + 2).apply {
                add(startTok)
                if (bosTok != startTok) add(bosTok)
            }
            val generated = ArrayList<Long>(maxNewTokens)
            val decInputNames = decoder.inputNames
            val minTokensBeforeEos = 14

            for (step in 0 until maxNewTokens) {
                if (!coroutineContext.isActive) break
                val decIdsArr = decSequence.toLongArray()
                val decIdsTensor = OnnxTensor.createTensor(
                    env,
                    LongBuffer.wrap(decIdsArr),
                    longArrayOf(1L, decIdsArr.size.toLong()),
                )
                var decResult: OrtSession.Result? = null
                try {
                    val decInputs = LinkedHashMap<String, OnnxTensor>()
                    if ("input_ids" in decInputNames) decInputs["input_ids"] = decIdsTensor
                    if ("decoder_input_ids" in decInputNames) decInputs["decoder_input_ids"] = decIdsTensor
                    if ("encoder_hidden_states" in decInputNames) decInputs["encoder_hidden_states"] = hiddenTensor
                    if ("encoder_attention_mask" in decInputNames) decInputs["encoder_attention_mask"] = encAttnMask

                    decResult = decoder.run(decInputs)
                    val logitsTensor = decResult[0] as OnnxTensor
                    val blocked = computeNoRepeatNgramBlockedTokens(generated, ngramSize = 3).toMutableSet()
                    if (step < minTokensBeforeEos) {
                        blocked += eosSet
                    }
                    val nextId = selectNextTokenFromLogits(
                        logitsTensor = logitsTensor,
                        recentTokens = generated,
                        blockedTokenIds = blocked,
                    )
                    if (nextId in eosSet) break

                    generated.add(nextId.toLong())
                    decSequence.add(nextId.toLong())
                    val partial = sanitizeGeneratedText(tokenizer.decode(generated.toLongArray()))
                    onPartialText?.invoke(partial)
                    if (detectDegenerateRepetition(partial)) break
                } finally {
                    decResult?.close()
                    decIdsTensor.close()
                }
            }
            val text = tokenizer.decode(generated.toLongArray())
            return Triple(srcLen, generated, text)
        } finally {
            encResult?.close()
            encInputIds.close()
            encAttnMask.close()
        }
    }

    private suspend fun runCausalLm(
        env: OrtEnvironment,
        session: OrtSession,
        tokenizer: HuggingFaceTokenizer,
        config: ModelGraphConfig,
        eosSet: Set<Int>,
        prompt: String,
        maxNewTokens: Int,
        onPartialText: ((String) -> Unit)?,
    ): Triple<Int, List<Long>, String> {
        val rawIds = tokenizer.encode(prompt, addEos = false, addBos = false)
        val promptIds = if (rawIds.size > 640) rawIds.copyOfRange(rawIds.size - 640, rawIds.size) else rawIds
        val promptLen = promptIds.size

        val inputInfo = session.inputInfo
        val inputNames = session.inputNames
        val outputNames = session.outputNames.toList()
        val pastNames = inputNames.filter { it.startsWith("past_key_values.") }.sorted()

        val generated = ArrayList<Long>(maxNewTokens)
        var currentInputIds = promptIds
        var totalSeqLen = promptLen
        var pastSequenceLen = 0

        var activeKvResult: OrtSession.Result? = null
        var kvTensors = createEmptyKvCache(env, pastNames, inputInfo, config)

        try {
            for (step in 0 until maxNewTokens) {
                if (!coroutineContext.isActive) break
                val stepLen = currentInputIds.size
                val idsTensor = OnnxTensor.createTensor(
                    env,
                    LongBuffer.wrap(currentInputIds),
                    longArrayOf(1L, stepLen.toLong()),
                )
                val attnArr = LongArray(totalSeqLen) { 1L }
                val attnTensor = OnnxTensor.createTensor(
                    env,
                    LongBuffer.wrap(attnArr),
                    longArrayOf(1L, totalSeqLen.toLong()),
                )
                val posArr = LongArray(stepLen) { i -> (pastSequenceLen + i).toLong() }
                val posTensor = if ("position_ids" in inputNames) {
                    OnnxTensor.createTensor(env, LongBuffer.wrap(posArr), longArrayOf(1L, stepLen.toLong()))
                } else null

                val stepInputs = LinkedHashMap<String, OnnxTensor>()
                stepInputs["input_ids"] = idsTensor
                if ("attention_mask" in inputNames) stepInputs["attention_mask"] = attnTensor
                if (posTensor != null) stepInputs["position_ids"] = posTensor
                for ((k, v) in kvTensors) {
                    stepInputs[k] = v
                }

                var newResult: OrtSession.Result? = null
                try {
                    newResult = session.run(stepInputs)
                    val logitsIdx = outputNames.indexOfFirst { it == "logits" }.takeIf { it >= 0 } ?: 0
                    val logitsTensor = newResult[logitsIdx] as OnnxTensor
                    val blocked = computeNoRepeatNgramBlockedTokens(generated, ngramSize = 3)
                    val nextId = selectNextTokenFromLogits(
                        logitsTensor = logitsTensor,
                        recentTokens = generated,
                        blockedTokenIds = blocked,
                    )

                    if (nextId in eosSet) {
                        newResult.close()
                        break
                    }

                    generated.add(nextId.toLong())
                    val partialRaw = tokenizer.decode(generated.toLongArray())
                    if (containsStopBoundary(partialRaw) || detectDegenerateRepetition(partialRaw)) {
                        newResult.close()
                        break
                    }
                    onPartialText?.invoke(sanitizeGeneratedText(partialRaw))

                    if (pastNames.isNotEmpty()) {
                        val nextKv = LinkedHashMap<String, OnnxTensor>(pastNames.size)
                        for (pName in pastNames) {
                            val presentName = pName.replaceFirst("past_key_values.", "present.")
                            val outIdx = outputNames.indexOf(presentName)
                            if (outIdx >= 0) {
                                nextKv[pName] = newResult[outIdx] as OnnxTensor
                            }
                        }
                        if (activeKvResult != null) {
                            activeKvResult.close()
                        } else {
                            kvTensors.values.forEach { runCatching { it.close() } }
                        }
                        activeKvResult = newResult
                        kvTensors = nextKv
                        pastSequenceLen = totalSeqLen
                        currentInputIds = longArrayOf(nextId.toLong())
                        totalSeqLen += 1
                    } else {
                        newResult.close()
                        currentInputIds = promptIds + generated.toLongArray()
                        totalSeqLen = currentInputIds.size
                        pastSequenceLen = 0
                    }
                } finally {
                    idsTensor.close()
                    attnTensor.close()
                    posTensor?.close()
                }
            }
            val text = tokenizer.decode(generated.toLongArray())
            return Triple(promptLen, generated, text)
        } finally {
            if (activeKvResult != null) {
                runCatching { activeKvResult.close() }
            } else {
                kvTensors.values.forEach { runCatching { it.close() } }
            }
        }
    }

    private fun createEmptyKvCache(
        env: OrtEnvironment,
        pastNames: List<String>,
        inputInfo: Map<String, ai.onnxruntime.NodeInfo>,
        config: ModelGraphConfig,
    ): Map<String, OnnxTensor> {
        val map = LinkedHashMap<String, OnnxTensor>(pastNames.size)
        for (name in pastNames) {
            val ti = inputInfo[name]?.info as? TensorInfo ?: continue
            val rawShape = ti.shape
            // Typical shape: [batch, num_kv_heads, past_seq_len, head_dim]
            val shape = LongArray(rawShape.size) { idx ->
                val dim = rawShape[idx]
                when {
                    idx == 0 -> 1L
                    idx == 2 -> 0L
                    dim > 0L -> dim
                    idx == 1 -> config.numKvHeads
                    else -> config.headDim
                }
            }
            val tensor = when (ti.type) {
                OnnxJavaType.FLOAT16 -> {
                    val emptyBuf = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
                    OnnxTensor.createTensor(env, emptyBuf, shape, OnnxJavaType.FLOAT16)
                }
                else -> {
                    OnnxTensor.createTensor(env, FloatBuffer.allocate(0), shape)
                }
            }
            map[name] = tensor
        }
        return map
    }

    /**
     * Pure mathematical No-Repeat N-Gram Blocker:
     * Given token history `[t_0, ..., t_{k-1}]`, blocks any candidate token `x` that would
     * complete an n-gram `[t_{k-n+1}, ..., t_{k-1}, x]` already emitted earlier in the output.
     * Eliminates degenerate infinite loops (`Global Voices: # Global Voices: #...`).
     */
    internal fun computeNoRepeatNgramBlockedTokens(
        history: List<Long>,
        ngramSize: Int = 3,
    ): Set<Int> {
        if (ngramSize < 2 || history.size < ngramSize) return emptySet()
        val prefixLen = ngramSize - 1
        val tailStart = history.size - prefixLen
        val blocked = HashSet<Int>()
        for (i in 0..(history.size - ngramSize)) {
            var matches = true
            for (j in 0 until prefixLen) {
                if (history[i + j] != history[tailStart + j]) {
                    matches = false
                    break
                }
            }
            if (matches) {
                blocked += history[i + prefixLen].toInt()
            }
        }
        return blocked
    }

    internal fun containsStopBoundary(text: String): Boolean {
        return text.contains("<|im_start|>") ||
            text.contains("<|im_end|>") ||
            text.contains("<｜User｜>") ||
            text.contains("\nUser:") ||
            text.contains("\nHuman:")
    }

    internal fun detectDegenerateRepetition(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < 48) return false
        val tail = trimmed.takeLast(160)
        for (unitLen in 10..40) {
            if (tail.length < unitLen * 3) continue
            val chunk = tail.takeLast(unitLen)
            if (chunk.isBlank()) continue
            val prev1 = tail.substring(tail.length - unitLen * 2, tail.length - unitLen)
            val prev2 = tail.substring(tail.length - unitLen * 3, tail.length - unitLen * 2)
            if (chunk == prev1 && chunk == prev2) return true
        }
        return false
    }

    internal fun sanitizeGeneratedText(raw: String): String {
        var clean = raw
        val stopMarkers = listOf("<|im_start|>", "<|im_end|>", "<｜User｜>", "<｜end▁of▁sentence｜>", "\nUser:", "\nHuman:")
        for (marker in stopMarkers) {
            val idx = clean.indexOf(marker)
            if (idx >= 0) clean = clean.substring(0, idx)
        }
        // Collapse accidental trailing repeated phrase if loop breaker fired
        val lines = clean.lines().map { it.trimEnd() }
        val deduped = ArrayList<String>(lines.size)
        for (line in lines) {
            if (line.isNotBlank() && deduped.lastOrNull() == line) continue
            deduped.add(line)
        }
        return deduped.joinToString("\n").trim()
    }

    internal fun formatDeepSeekOutput(raw: String): String {
        val sanitized = sanitizeGeneratedText(raw)
        val closeIdx = sanitized.indexOf("</think>")
        if (closeIdx >= 0) {
            val finalAnswer = sanitized.substring(closeIdx + "</think>".length).trim()
            if (finalAnswer.isNotEmpty()) return finalAnswer
        }
        return sanitized.removePrefix("<think>").trim()
    }

    /**
     * Extracts final-position logits from [1, seqLen, vocabSize] FLOAT or FLOAT16 tensor,
     * masks no-repeat n-gram collisions, applies 64-token repetition penalty, and picks the top token.
     */
    private fun selectNextTokenFromLogits(
        logitsTensor: OnnxTensor,
        recentTokens: List<Long>,
        blockedTokenIds: Set<Int> = emptySet(),
    ): Int {
        val info = logitsTensor.info
        val shape = info.shape
        val seqLen = if (shape.size >= 3) shape[1].toInt().coerceAtLeast(1) else 1
        val vocabSize = shape.last().toInt().coerceAtLeast(1)
        val offset = (seqLen - 1) * vocabSize

        val recentCounts = HashMap<Int, Int>()
        for (i in max(0, recentTokens.size - 64) until recentTokens.size) {
            val id = recentTokens[i].toInt()
            recentCounts[id] = (recentCounts[id] ?: 0) + 1
        }

        var bestId = 0
        var bestVal = Float.NEGATIVE_INFINITY

        if (info.type == OnnxJavaType.FLOAT16) {
            val bb = logitsTensor.byteBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            val byteOffset = offset * 2
            for (v in 0 until vocabSize) {
                if (v in blockedTokenIds) continue
                val half = bb.getShort(byteOffset + v * 2).toInt() and 0xFFFF
                var score = halfToFloat(half)
                val count = recentCounts[v] ?: 0
                if (count > 0) {
                    val penalty = 1.18f + (count - 1) * 0.08f
                    score = if (score > 0f) score / penalty else score * penalty
                }
                if (score > bestVal) {
                    bestVal = score
                    bestId = v
                }
            }
        } else {
            val fb = logitsTensor.floatBuffer
            for (v in 0 until vocabSize) {
                if (v in blockedTokenIds) continue
                var score = fb.get(offset + v)
                val count = recentCounts[v] ?: 0
                if (count > 0) {
                    val penalty = 1.18f + (count - 1) * 0.08f
                    score = if (score > 0f) score / penalty else score * penalty
                }
                if (score > bestVal) {
                    bestVal = score
                    bestId = v
                }
            }
        }
        return bestId
    }

    private fun halfToFloat(hbits: Int): Float {
        val mant = hbits and 0x03FF
        var exp = hbits and 0x7C00
        if (exp == 0x7C00) {
            exp = 0x3FC00
        } else if (exp != 0) {
            exp += 0x1C000
        } else if (mant != 0) {
            exp = 0x1C400
            var m = mant
            while ((m and 0x0400) == 0) {
                m = m shl 1
                exp -= 0x400
            }
            val bits = ((hbits and 0x8000) shl 16) or ((exp or (m and 0x03FF)) shl 13)
            return java.lang.Float.intBitsToFloat(bits)
        }
        val bits = ((hbits and 0x8000) shl 16) or ((exp or mant) shl 13)
        return java.lang.Float.intBitsToFloat(bits)
    }
}

