package com.example.core.assistant

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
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

/**
 * Real on-device ONNX Runtime (`ai.onnxruntime.OrtSession`) generative language model engine.
 * Executes downloaded HuggingFace ONNX weights directly on CPU — zero cloud calls, zero simulation.
 *
 * Supports:
 * - Seq2Seq Encoder-Decoder models (`Flan-T5-Small`: `encoder_model.onnx` + `decoder_model.onnx`)
 * - Causal LM ChatML models (`SmolLM2-135M`, `SmolLM2-360M`, `Qwen2.5-0.5B`: `model.onnx` with dynamic KV cache)
 */
object OnnxLocalModelRuntime {

    private val mutex = Mutex()

    private var loadedModelId: String? = null
    private var loadedSpec: OpenSourceModelSpec? = null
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
    }

    suspend fun ensureModelLoaded(context: Context, spec: OpenSourceModelSpec): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (loadedModelId == spec.id && primarySession != null && tokenizer != null) {
                return@withContext true
            }
            if (!OpenSourceModelHub.isInstalled(context, spec.id)) {
                return@withContext false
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
                when (spec.assistantArch) {
                    LocalAssistantArchitecture.SEQ2SEQ_ENCODER_DECODER -> {
                        val encFile = File(dir, "encoder_model.onnx")
                        val decFile = File(dir, "decoder_model.onnx")
                        require(encFile.isFile && decFile.isFile) {
                            "Encoder/Decoder ONNX files missing for ${spec.title}."
                        }
                        primarySession = env.createSession(encFile.absolutePath, opts)
                        decoderSession = env.createSession(decFile.absolutePath, opts)
                    }
                    LocalAssistantArchitecture.CAUSAL_LM_CHATML -> {
                        val modelFile = File(dir, "model.onnx")
                        require(modelFile.isFile) { "model.onnx missing for ${spec.title}." }
                        primarySession = env.createSession(modelFile.absolutePath, opts)
                        decoderSession = null
                    }
                    LocalAssistantArchitecture.NONE -> {
                        error("${spec.title} is not an assistant text model.")
                    }
                }
                tokenizer = tok
                loadedModelId = spec.id
                loadedSpec = spec
                true
            } catch (t: Throwable) {
                releaseLocked()
                throw IllegalStateException("Failed to initialize ${spec.title} ONNX runtime: ${t.message}", t)
            }
        }
    }

    /**
     * Runs real autoregressive ONNX inference on the loaded local model.
     */
    suspend fun generate(
        context: Context,
        spec: OpenSourceModelSpec,
        systemInstruction: String,
        userPrompt: String,
        maxNewTokens: Int = 96,
        onPartialText: ((String) -> Unit)? = null,
    ): LocalModelInferenceResult = mutex.withLock {
        withContext(Dispatchers.Default) {
            if (loadedModelId != spec.id || primarySession == null || tokenizer == null) {
                // Release lock? We already hold it, so load inline
                loadInsideLock(context, spec)
            }
            val tok = tokenizer ?: error("Tokenizer not loaded.")
            val session = primarySession ?: error("ONNX session not loaded.")
            val env = OrtEnvironment.getEnvironment()
            val startMs = System.currentTimeMillis()

            val (promptLen, generatedIds, finalText) = when (spec.assistantArch) {
                LocalAssistantArchitecture.SEQ2SEQ_ENCODER_DECODER -> {
                    val dec = decoderSession ?: error("Decoder ONNX session not loaded.")
                    runSeq2Seq(
                        env = env,
                        encoder = session,
                        decoder = dec,
                        tokenizer = tok,
                        prompt = "$systemInstruction\n\n$userPrompt",
                        maxNewTokens = maxNewTokens.coerceIn(16, 128),
                        onPartialText = onPartialText,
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
                        prompt = chatPrompt,
                        maxNewTokens = maxNewTokens.coerceIn(16, 128),
                        onPartialText = onPartialText,
                    )
                }
                LocalAssistantArchitecture.NONE -> error("Unsupported assistant architecture.")
            }

            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val tps = generatedIds.size * 1000f / elapsed.toFloat()

            LocalModelInferenceResult(
                modelId = spec.id,
                modelTitle = spec.title,
                generatedText = finalText.trim(),
                promptTokenCount = promptLen,
                generatedTokenCount = generatedIds.size,
                elapsedMs = elapsed,
                tokensPerSec = tps,
            )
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

        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            val cores = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
            setIntraOpNumThreads(cores)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
        }
        try {
            val tok = HuggingFaceTokenizer.loadFromFile(tokFile)
            when (spec.assistantArch) {
                LocalAssistantArchitecture.SEQ2SEQ_ENCODER_DECODER -> {
                    primarySession = env.createSession(File(dir, "encoder_model.onnx").absolutePath, opts)
                    decoderSession = env.createSession(File(dir, "decoder_model.onnx").absolutePath, opts)
                }
                LocalAssistantArchitecture.CAUSAL_LM_CHATML -> {
                    primarySession = env.createSession(File(dir, "model.onnx").absolutePath, opts)
                    decoderSession = null
                }
                LocalAssistantArchitecture.NONE -> error("Invalid assistant model.")
            }
            tokenizer = tok
            loadedModelId = spec.id
            loadedSpec = spec
        } catch (t: Throwable) {
            releaseLocked()
            throw IllegalStateException("Could not load ${spec.title}: ${t.message}", t)
        }
    }

    private suspend fun runSeq2Seq(
        env: OrtEnvironment,
        encoder: OrtSession,
        decoder: OrtSession,
        tokenizer: HuggingFaceTokenizer,
        prompt: String,
        maxNewTokens: Int,
        onPartialText: ((String) -> Unit)?,
    ): Triple<Int, List<Long>, String> {
        val rawIds = tokenizer.encode(prompt, addEos = true)
        val srcIds = if (rawIds.size > 384) rawIds.copyOfRange(0, 384) else rawIds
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

            val decSequence = ArrayList<Long>(maxNewTokens + 1).apply { add(tokenizer.padTokenId.toLong()) }
            val generated = ArrayList<Long>(maxNewTokens)
            val decInputNames = decoder.inputNames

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
                    val nextId = selectNextTokenFromLogits(logitsTensor, generated)
                    if (nextId in tokenizer.eosTokenIds) break

                    generated.add(nextId.toLong())
                    decSequence.add(nextId.toLong())
                    onPartialText?.invoke(tokenizer.decode(generated.toLongArray()))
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
        prompt: String,
        maxNewTokens: Int,
        onPartialText: ((String) -> Unit)?,
    ): Triple<Int, List<Long>, String> {
        val rawIds = tokenizer.encode(prompt, addEos = false)
        val promptIds = if (rawIds.size > 384) rawIds.copyOfRange(rawIds.size - 384, rawIds.size) else rawIds
        val promptLen = promptIds.size

        val inputInfo = session.inputInfo
        val inputNames = session.inputNames
        val outputNames = session.outputNames.toList()
        val pastNames = inputNames.filter { it.startsWith("past_key_values.") }.sorted()

        val generated = ArrayList<Long>(maxNewTokens)
        var currentInputIds = promptIds
        var totalSeqLen = promptLen
        var pastSequenceLen = 0

        // Maintain owned KV cache tensors across steps
        var activeKvResult: OrtSession.Result? = null
        var kvTensors = createEmptyKvCache(env, pastNames, inputInfo)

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
                    val nextId = selectNextTokenFromLogits(logitsTensor, generated)

                    if (nextId in tokenizer.eosTokenIds) {
                        newResult.close()
                        break
                    }

                    generated.add(nextId.toLong())
                    onPartialText?.invoke(tokenizer.decode(generated.toLongArray()))

                    // Advance KV cache cleanly
                    if (pastNames.isNotEmpty()) {
                        val nextKv = LinkedHashMap<String, OnnxTensor>(pastNames.size)
                        for (pName in pastNames) {
                            val presentName = pName.replaceFirst("past_key_values.", "present.")
                            val outIdx = outputNames.indexOf(presentName)
                            if (outIdx >= 0) {
                                nextKv[pName] = newResult[outIdx] as OnnxTensor
                            }
                        }
                        // Close previous step's KV owners AFTER running current step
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
                    idx == 2 -> 0L // empty past sequence length on prefill step
                    dim > 0L -> dim
                    else -> if (idx == 1) 4L else 64L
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
     * Extracts final-position logits from [1, seqLen, vocabSize] FLOAT or FLOAT16 tensor,
     * applies mild repetition penalty over recent tokens, and selects the top token.
     */
    private fun selectNextTokenFromLogits(logitsTensor: OnnxTensor, recentTokens: List<Long>): Int {
        val info = logitsTensor.info
        val shape = info.shape
        val seqLen = if (shape.size >= 3) shape[1].toInt().coerceAtLeast(1) else 1
        val vocabSize = shape.last().toInt().coerceAtLeast(1)
        val offset = (seqLen - 1) * vocabSize

        val recentCounts = HashMap<Int, Int>()
        for (i in max(0, recentTokens.size - 24) until recentTokens.size) {
            val id = recentTokens[i].toInt()
            recentCounts[id] = (recentCounts[id] ?: 0) + 1
        }

        var bestId = 0
        var bestVal = Float.NEGATIVE_INFINITY

        if (info.type == OnnxJavaType.FLOAT16) {
            val bb = logitsTensor.byteBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            val byteOffset = offset * 2
            for (v in 0 until vocabSize) {
                val half = bb.getShort(byteOffset + v * 2).toInt() and 0xFFFF
                var score = halfToFloat(half)
                val count = recentCounts[v] ?: 0
                if (count > 0) {
                    val penalty = 1.15f + (count - 1) * 0.08f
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
                var score = fb.get(offset + v)
                val count = recentCounts[v] ?: 0
                if (count > 0) {
                    val penalty = 1.15f + (count - 1) * 0.08f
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
