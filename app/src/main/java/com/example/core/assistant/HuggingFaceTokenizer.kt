package com.example.core.assistant

import com.example.core.jsonlab.JsonAutoRepair
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Real pure-Kotlin HuggingFace `tokenizer.json` tokenizer supporting:
 * - Byte-Level BPE for Qwen2.5 / Qwen2.5-Coder / DeepSeek-R1 (single-digit `\p{N}` splitting)
 * - Byte-Level BPE for BART / DistilBART / RoBERTa (`add_prefix_space`, `<s>` / `</s>`)
 * - Unigram / SentencePiece with Viterbi DP segmentation
 * - Exact special & added token matching (`<|im_start|>`, `<|im_end|>`, `<｜User｜>`, `<s>`, `</s>`, etc.)
 */
class HuggingFaceTokenizer private constructor(
    val modelType: String,
    private val tokenToId: Map<String, Int>,
    private val idToToken: Map<Int, String>,
    private val specialTokens: Map<String, Int>,
    private val specialTokenIds: Set<Int>,
    private val bpeRanks: Map<Pair<String, String>, Int>,
    private val unigramScores: Map<String, Double>,
    val bosTokenId: Int?,
    val eosTokenIds: Set<Int>,
    val padTokenId: Int,
    val unkTokenId: Int,
    private val usesByteLevel: Boolean,
    private val splitSingleDigits: Boolean,
    private val addPrefixSpace: Boolean,
) {

    fun hasToken(symbol: String): Boolean = tokenToId.containsKey(symbol)

    fun tokenId(symbol: String): Int? = tokenToId[symbol]

    fun encode(text: String, addEos: Boolean = false, addBos: Boolean = false): LongArray {
        val result = ArrayList<Long>(text.length / 3 + 10)
        if (addBos && bosTokenId != null) {
            result.add(bosTokenId.toLong())
        }
        if (text.isEmpty()) {
            if (addEos) eosTokenIds.firstOrNull()?.let { result.add(it.toLong()) }
            return result.toLongArray()
        }

        val sortedSpecials = specialTokens.keys.sortedByDescending { it.length }
        var idx = 0
        val buffer = StringBuilder()
        var isFirstTextChunk = true
        while (idx < text.length) {
            var matchedSpecial: String? = null
            for (sp in sortedSpecials) {
                if (sp.isNotEmpty() && text.startsWith(sp, idx)) {
                    matchedSpecial = sp
                    break
                }
            }
            if (matchedSpecial != null) {
                if (buffer.isNotEmpty()) {
                    encodeChunkInto(buffer.toString(), isFirstTextChunk, result)
                    buffer.setLength(0)
                    isFirstTextChunk = false
                }
                specialTokens[matchedSpecial]?.let { result.add(it.toLong()) }
                idx += matchedSpecial.length
            } else {
                buffer.append(text[idx])
                idx++
            }
        }
        if (buffer.isNotEmpty()) {
            encodeChunkInto(buffer.toString(), isFirstTextChunk, result)
        }
        if (addEos) {
            eosTokenIds.firstOrNull()?.let { result.add(it.toLong()) }
        }
        return result.toLongArray()
    }

    fun decode(ids: LongArray, skipSpecialTokens: Boolean = true): String {
        val raw = StringBuilder(ids.size * 4)
        for (rawId in ids) {
            val id = rawId.toInt()
            if (skipSpecialTokens && id in specialTokenIds) continue
            val tok = idToToken[id] ?: continue
            raw.append(tok)
        }
        val joined = raw.toString()
        return if (usesByteLevel) {
            decodeByteLevel(joined)
        } else {
            joined.replace("\u2581", " ").replace(Regex("^ "), "")
        }
    }

    fun decodeSingleToken(id: Int, skipSpecialTokens: Boolean = true): String {
        if (skipSpecialTokens && id in specialTokenIds) return ""
        val tok = idToToken[id] ?: return ""
        return if (usesByteLevel) {
            decodeByteLevel(tok)
        } else {
            tok.replace("\u2581", " ")
        }
    }

    private fun encodeChunkInto(chunk: String, isFirstChunk: Boolean, out: MutableList<Long>) {
        when (modelType) {
            "Unigram" -> encodeUnigram(chunk, out)
            "BPE" -> encodeBpe(chunk, isFirstChunk, out)
            else -> encodeGreedy(chunk, out)
        }
    }

    private fun encodeUnigram(text: String, out: MutableList<Long>) {
        val normalized = ("\u2581" + text.trim().replace(Regex("\\s+"), "\u2581"))
        val n = normalized.length
        if (n == 0) return

        val bestScore = DoubleArray(n + 1) { Double.NEGATIVE_INFINITY }
        val bestPrev = IntArray(n + 1) { -1 }
        val bestId = IntArray(n + 1) { unkTokenId }
        bestScore[0] = 0.0

        val maxPieceLen = 24
        for (i in 0 until n) {
            if (bestScore[i] == Double.NEGATIVE_INFINITY) continue
            var matchedAny = false
            val limit = minOf(n, i + maxPieceLen)
            for (j in i + 1..limit) {
                val piece = normalized.substring(i, j)
                val id = tokenToId[piece]
                if (id != null) {
                    matchedAny = true
                    val score = bestScore[i] + (unigramScores[piece] ?: -10.0)
                    if (score > bestScore[j]) {
                        bestScore[j] = score
                        bestPrev[j] = i
                        bestId[j] = id
                    }
                }
            }
            if (!matchedAny) {
                val fallbackScore = bestScore[i] - 25.0
                if (fallbackScore > bestScore[i + 1]) {
                    bestScore[i + 1] = fallbackScore
                    bestPrev[i + 1] = i
                    bestId[i + 1] = unkTokenId
                }
            }
        }

        val rev = ArrayList<Long>()
        var cur = n
        while (cur > 0 && bestPrev[cur] >= 0) {
            rev.add(bestId[cur].toLong())
            cur = bestPrev[cur]
        }
        rev.reverse()
        out.addAll(rev)
    }

    private fun encodeBpe(text: String, isFirstChunk: Boolean, out: MutableList<Long>) {
        val prepared = if (addPrefixSpace && isFirstChunk && text.isNotEmpty() && !text[0].isWhitespace()) {
            " $text"
        } else {
            text
        }
        val regex = if (splitSingleDigits) QWEN_PRETOKEN_REGEX else BPE_PRETOKEN_REGEX
        val words = regex.findAll(prepared).map { it.value }.toList()
        for (word in words) {
            val encodedWord = if (usesByteLevel) encodeByteLevel(word) else word
            val direct = tokenToId[encodedWord]
            if (direct != null) {
                out.add(direct.toLong())
                continue
            }
            val merged = applyBpeMerges(encodedWord)
            for (piece in merged) {
                val id = tokenToId[piece]
                if (id != null) {
                    out.add(id.toLong())
                } else {
                    for (ch in piece) {
                        out.add((tokenToId[ch.toString()] ?: unkTokenId).toLong())
                    }
                }
            }
        }
    }

    private fun applyBpeMerges(token: String): List<String> {
        if (token.length <= 1) return listOf(token)
        var symbols = token.map { it.toString() }.toMutableList()
        while (symbols.size > 1) {
            var bestRank = Int.MAX_VALUE
            var bestIdx = -1
            for (i in 0 until symbols.size - 1) {
                val rank = bpeRanks[symbols[i] to symbols[i + 1]]
                if (rank != null && rank < bestRank) {
                    bestRank = rank
                    bestIdx = i
                }
            }
            if (bestIdx == -1) break
            val merged = symbols[bestIdx] + symbols[bestIdx + 1]
            val next = ArrayList<String>(symbols.size - 1)
            var i = 0
            while (i < symbols.size) {
                if (i == bestIdx) {
                    next.add(merged)
                    i += 2
                } else {
                    next.add(symbols[i])
                    i++
                }
            }
            symbols = next
        }
        return symbols
    }

    private fun encodeGreedy(text: String, out: MutableList<Long>) {
        var i = 0
        while (i < text.length) {
            var matched = -1
            var matchedLen = 0
            val maxLen = minOf(20, text.length - i)
            for (len in maxLen downTo 1) {
                val sub = text.substring(i, i + len)
                val id = tokenToId[sub]
                if (id != null) {
                    matched = id
                    matchedLen = len
                    break
                }
            }
            if (matched >= 0) {
                out.add(matched.toLong())
                i += matchedLen
            } else {
                out.add(unkTokenId.toLong())
                i++
            }
        }
    }

    companion object {
        // GPT-2 / BART / RoBERTa ByteLevel BPE pre-tokenizer
        private val BPE_PRETOKEN_REGEX =
            Regex("""'s|'t|'re|'ve|'m|'ll|'d| ?\p{L}+| ?\p{N}+| ?[^\s\p{L}\p{N}]+|\s+(?!\S)|\s+""")

        // Qwen2 / Qwen2.5 / DeepSeek-R1-Distill-Qwen pre-tokenizer: splits numbers single-digit (`\p{N}`)
        private val QWEN_PRETOKEN_REGEX =
            Regex("""(?i:'s|'t|'re|'ve|'m|'ll|'d)|[^\r\n\p{L}\p{N}]?\p{L}+|\p{N}| ?[^\s\p{L}\p{N}]+[\r\n]*|\s*[\r\n]+|\s+(?!\S)|\s+""")

        private val BYTE_TO_CHAR: CharArray
        private val CHAR_TO_BYTE: Map<Char, Byte>

        init {
            val bs = ArrayList<Int>(256)
            for (b in 33..126) bs.add(b)
            for (b in 161..172) bs.add(b)
            for (b in 174..255) bs.add(b)
            val cs = ArrayList<Int>(bs)
            var n = 0
            for (b in 0..255) {
                if (b !in bs) {
                    bs.add(b)
                    cs.add(256 + n)
                    n++
                }
            }
            BYTE_TO_CHAR = CharArray(256)
            val rev = HashMap<Char, Byte>(256)
            for (i in bs.indices) {
                val ch = cs[i].toChar()
                BYTE_TO_CHAR[bs[i]] = ch
                rev[ch] = bs[i].toByte()
            }
            CHAR_TO_BYTE = rev
        }

        private fun encodeByteLevel(s: String): String {
            val bytes = s.toByteArray(StandardCharsets.UTF_8)
            val sb = StringBuilder(bytes.size)
            for (b in bytes) {
                sb.append(BYTE_TO_CHAR[b.toInt() and 0xFF])
            }
            return sb.toString()
        }

        private fun decodeByteLevel(s: String): String {
            val out = ArrayList<Byte>(s.length)
            for (ch in s) {
                val b = CHAR_TO_BYTE[ch]
                if (b != null) {
                    out.add(b)
                } else {
                    for (utf8 in ch.toString().toByteArray(StandardCharsets.UTF_8)) {
                        out.add(utf8)
                    }
                }
            }
            val arr = ByteArray(out.size) { out[it] }
            return String(arr, StandardCharsets.UTF_8)
        }

        fun loadFromFile(file: File): HuggingFaceTokenizer {
            require(file.isFile) { "tokenizer.json not found at ${file.absolutePath}" }
            return loadFromJsonString(file.readText(StandardCharsets.UTF_8))
        }

        fun loadFromJsonString(jsonText: String): HuggingFaceTokenizer {
            val root = JsonAutoRepair.parseObjectSafe(jsonText)
                ?: throw IllegalArgumentException("Unable to parse tokenizer.json")

            val model = root.optJSONObject("model") ?: JSONObject()
            val type = model.optString("type", "").ifBlank {
                if (model.optJSONArray("vocab") != null) "Unigram" else "BPE"
            }

            val tokenToId = HashMap<String, Int>(65536)
            val idToToken = HashMap<Int, String>(65536)
            val unigramScores = HashMap<String, Double>()
            val bpeRanks = HashMap<Pair<String, String>, Int>()

            when (val vocabRaw = model.opt("vocab")) {
                is JSONObject -> {
                    val keys = vocabRaw.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val id = vocabRaw.optInt(k, -1)
                        if (id >= 0) {
                            tokenToId[k] = id
                            idToToken[id] = k
                        }
                    }
                }
                is JSONArray -> {
                    for (i in 0 until vocabRaw.length()) {
                        val entry = vocabRaw.optJSONArray(i) ?: continue
                        val tok = entry.optString(0, "")
                        val score = entry.optDouble(1, -10.0)
                        tokenToId[tok] = i
                        idToToken[i] = tok
                        unigramScores[tok] = score
                    }
                }
            }

            val mergesArr = model.optJSONArray("merges")
            if (mergesArr != null) {
                for (i in 0 until mergesArr.length()) {
                    val item = mergesArr.opt(i)
                    when (item) {
                        is String -> {
                            val sp = item.indexOf(' ')
                            if (sp > 0 && sp < item.length - 1) {
                                bpeRanks[item.substring(0, sp) to item.substring(sp + 1)] = i
                            }
                        }
                        is JSONArray -> {
                            if (item.length() >= 2) {
                                bpeRanks[item.optString(0) to item.optString(1)] = i
                            }
                        }
                    }
                }
            }

            val specialTokens = HashMap<String, Int>()
            val specialTokenIds = HashSet<Int>()
            val added = root.optJSONArray("added_tokens")
            if (added != null) {
                for (i in 0 until added.length()) {
                    val obj = added.optJSONObject(i) ?: continue
                    val content = obj.optString("content", "")
                    val id = obj.optInt("id", -1)
                    if (content.isNotEmpty() && id >= 0) {
                        tokenToId[content] = id
                        idToToken[id] = content
                        specialTokens[content] = id
                        if (obj.optBoolean("special", false)) {
                            specialTokenIds += id
                        }
                    }
                }
            }

            val decoderObj = root.optJSONObject("decoder")
            val preTokObj = root.optJSONObject("pre_tokenizer")
            val preTokRaw = preTokObj?.toString().orEmpty()
            val usesByteLevel = type == "BPE" && (
                decoderObj?.optString("type", "")?.contains("ByteLevel", ignoreCase = true) == true ||
                    preTokRaw.contains("ByteLevel", ignoreCase = true)
                )
            val splitSingleDigits = preTokRaw.contains("\\p{N}|") ||
                tokenToId.containsKey("<|im_start|>") ||
                tokenToId.containsKey("<｜begin▁of▁sentence｜>")
            val addPrefixSpace = preTokRaw.contains("\"add_prefix_space\":true", ignoreCase = true) ||
                preTokRaw.contains("\"add_prefix_space\": true", ignoreCase = true)

            val eosIds = HashSet<Int>()
            listOf(
                "<|im_end|>",
                "<|endoftext|>",
                "<｜end▁of▁sentence｜>",
                "<|end_of_sentence|>",
                "</s>",
                "<|eot_id|>",
                "<eos>",
            ).forEach { sym ->
                tokenToId[sym]?.let {
                    eosIds += it
                    specialTokenIds += it
                }
            }
            if (eosIds.isEmpty()) eosIds += 1

            val bosId = listOf(
                "<｜begin▁of▁sentence｜>",
                "<s>",
                "<|begin_of_text|>",
                "<bos>",
            ).firstNotNullOfOrNull { sym ->
                tokenToId[sym]?.also { specialTokenIds += it }
            }

            val padId = tokenToId["<pad>"] ?: tokenToId["<|endoftext|>"] ?: 0
            val unkId = model.optInt("unk_id", -1).takeIf { it >= 0 }
                ?: tokenToId["<unk>"]
                ?: 0

            return HuggingFaceTokenizer(
                modelType = type,
                tokenToId = tokenToId,
                idToToken = idToToken,
                specialTokens = specialTokens,
                specialTokenIds = specialTokenIds,
                bpeRanks = bpeRanks,
                unigramScores = unigramScores,
                bosTokenId = bosId,
                eosTokenIds = eosIds,
                padTokenId = padId,
                unkTokenId = unkId,
                usesByteLevel = usesByteLevel,
                splitSingleDigits = splitSingleDigits,
                addPrefixSpace = addPrefixSpace,
            )
        }
    }
}

