package com.example.core.jsonlab

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.math.max
import kotlin.system.measureNanoTime

/**
 * High-performance on-device JSON toolkit inspired by:
 * - json_repair: deterministic state-machine repair for malformed / LLM-truncated JSON.
 * - jq: composable filter & pipe query engine (.a.b, .[], select(), keys, length, sort, unique, reverse).
 * - gron: flattens nested JSON into greppable assignment lines and reconstructs via --ungron.
 * - simdjson / orjson: single-pass structural tape tokenizer & throughput benchmark + Python/C++ exporters.
 */
object JsonLabEngine {

    data class RepairResult(
        val repairedJson: String,
        val fixesApplied: List<String>,
        val isValidAfterRepair: Boolean
    )

    data class JqResult(
        val output: String,
        val matchedCount: Int,
        val error: String? = null
    )

    data class GronResult(
        val lines: List<String>,
        val totalPaths: Int
    )

    data class FastParseBenchmark(
        val byteSize: Int,
        val structuralTokens: Int,
        val maxDepth: Int,
        val objectCount: Int,
        val arrayCount: Int,
        val stringCount: Int,
        val numberCount: Int,
        val parseTimeMicros: Double,
        val throughputMbPerSec: Double,
        val minifiedSize: Int
    )

    // -------------------------------------------------------------------------
    // 1. json_repair — Real deterministic repair state machine
    // -------------------------------------------------------------------------

    fun repairJson(broken: String): RepairResult {
        val fixes = mutableListOf<String>()
        var s = broken.trim()

        // Strip markdown code fences (```json ... ```)
        if (s.startsWith("```")) {
            s = s.replace(Regex("^```[a-zA-Z0-9_-]*\\s*"), "")
                .replace(Regex("\\s*```$"), "")
                .trim()
            fixes += "Stripped markdown code fence"
        }

        // Extract JSON body if surrounded by prose preamble
        val firstObj = s.indexOf('{')
        val firstArr = s.indexOf('[')
        val startIdx = when {
            firstObj >= 0 && firstArr >= 0 -> minOf(firstObj, firstArr)
            firstObj >= 0 -> firstObj
            firstArr >= 0 -> firstArr
            else -> -1
        }
        if (startIdx > 0) {
            s = s.substring(startIdx)
            fixes += "Trimmed leading non-JSON text"
        }

        // Remove single-line // and block /* ... */ comments outside strings
        val noComments = stripCommentsOutsideStrings(s)
        if (noComments != s) {
            s = noComments
            fixes += "Removed JS/JSONC comments"
        }

        // Convert single-quoted strings/keys to double-quoted strings
        val doubleQuoted = convertSingleQuotesToDouble(s)
        if (doubleQuoted != s) {
            s = doubleQuoted
            fixes += "Normalized single quotes to double quotes"
        }

        // Quote bare/unquoted object keys: { foo: 1, bar_2: "x" } -> { "foo": 1, "bar_2": "x" }
        val quotedKeys = quoteUnquotedKeys(s)
        if (quotedKeys != s) {
            s = quotedKeys
            fixes += "Quoted unquoted object keys"
        }

        // Replace Python literals True / False / None outside strings
        val normalizedLiterals = normalizePythonLiterals(s)
        if (normalizedLiterals != s) {
            s = normalizedLiterals
            fixes += "Normalized Python literals (True/False/None)"
        }

        // Remove trailing commas before } or ]
        val noTrailingCommas = removeTrailingCommas(s)
        if (noTrailingCommas != s) {
            s = noTrailingCommas
            fixes += "Removed trailing commas"
        }

        // Balance truncated quotes, braces, and brackets
        val balanced = balanceDelimiters(s)
        if (balanced != s) {
            s = balanced
            fixes += "Closed truncated strings/brackets/braces"
        }

        // Final trailing comma cleanup after closing truncated tokens
        val finalClean = removeTrailingCommas(s)
        if (finalClean != s) {
            s = finalClean
        }

        val (formatted, valid) = try {
            val parsed = JSONTokener(s).nextValue()
            when (parsed) {
                is JSONObject -> parsed.toString(2) to true
                is JSONArray -> parsed.toString(2) to true
                else -> s to false
            }
        } catch (_: Exception) {
            s to false
        }

        return RepairResult(
            repairedJson = formatted,
            fixesApplied = if (fixes.isEmpty() && valid) listOf("Already valid JSON — pretty formatted") else fixes,
            isValidAfterRepair = valid
        )
    }

    private fun stripCommentsOutsideStrings(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        var inDouble = false
        var inSingle = false
        var escaped = false
        while (i < input.length) {
            val c = input[i]
            if (escaped) {
                out.append(c)
                escaped = false
                i++
                continue
            }
            if ((inDouble || inSingle) && c == '\\') {
                out.append(c)
                escaped = true
                i++
                continue
            }
            if (!inSingle && c == '"') {
                inDouble = !inDouble
                out.append(c)
                i++
                continue
            }
            if (!inDouble && c == '\'') {
                inSingle = !inSingle
                out.append(c)
                i++
                continue
            }
            if (!inDouble && !inSingle && c == '/' && i + 1 < input.length) {
                val next = input[i + 1]
                if (next == '/') {
                    i += 2
                    while (i < input.length && input[i] != '\n') i++
                    continue
                } else if (next == '*') {
                    i += 2
                    while (i + 1 < input.length && !(input[i] == '*' && input[i + 1] == '/')) i++
                    i = (i + 2).coerceAtMost(input.length)
                    continue
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private fun convertSingleQuotesToDouble(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        var inDouble = false
        var inSingle = false
        var escaped = false
        while (i < input.length) {
            val c = input[i]
            if (escaped) {
                out.append(c)
                escaped = false
                i++
                continue
            }
            if (c == '\\' && (inDouble || inSingle)) {
                out.append(c)
                escaped = true
                i++
                continue
            }
            if (!inSingle && c == '"') {
                inDouble = !inDouble
                out.append(c)
            } else if (!inDouble && c == '\'') {
                inSingle = !inSingle
                out.append('"')
            } else if (inSingle && c == '"') {
                out.append("\\\"")
            } else {
                out.append(c)
            }
            i++
        }
        return out.toString()
    }

    private fun quoteUnquotedKeys(input: String): String {
        val out = StringBuilder(input.length + 16)
        var i = 0
        var inString = false
        var escaped = false
        while (i < input.length) {
            val c = input[i]
            if (escaped) {
                out.append(c)
                escaped = false
                i++
                continue
            }
            if (inString) {
                if (c == '\\') escaped = true
                else if (c == '"') inString = false
                out.append(c)
                i++
                continue
            }
            if (c == '"') {
                inString = true
                out.append(c)
                i++
                continue
            }
            // After { or , (ignoring whitespace), look for bare identifier followed by :
            if (c == '{' || c == ',') {
                out.append(c)
                i++
                while (i < input.length && input[i].isWhitespace()) {
                    out.append(input[i])
                    i++
                }
                if (i < input.length && (input[i].isLetter() || input[i] == '_' || input[i] == '$')) {
                    val start = i
                    while (i < input.length && (input[i].isLetterOrDigit() || input[i] == '_' || input[i] == '$' || input[i] == '-')) {
                        i++
                    }
                    val token = input.substring(start, i)
                    var ws = i
                    while (ws < input.length && input[ws].isWhitespace()) ws++
                    if (ws < input.length && input[ws] == ':') {
                        out.append('"').append(token).append('"')
                    } else {
                        out.append(token)
                    }
                }
                continue
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private fun normalizePythonLiterals(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        var inString = false
        var escaped = false
        while (i < input.length) {
            val c = input[i]
            if (escaped) {
                out.append(c)
                escaped = false
                i++
                continue
            }
            if (inString) {
                if (c == '\\') escaped = true
                else if (c == '"') inString = false
                out.append(c)
                i++
                continue
            }
            if (c == '"') {
                inString = true
                out.append(c)
                i++
                continue
            }
            if (c.isLetter()) {
                val start = i
                while (i < input.length && input[i].isLetterOrDigit()) i++
                when (val word = input.substring(start, i)) {
                    "True" -> out.append("true")
                    "False" -> out.append("false")
                    "None", "undefined" -> out.append("null")
                    else -> out.append(word)
                }
                continue
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private fun removeTrailingCommas(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        var inString = false
        var escaped = false
        while (i < input.length) {
            val c = input[i]
            if (escaped) {
                out.append(c)
                escaped = false
                i++
                continue
            }
            if (inString) {
                if (c == '\\') escaped = true
                else if (c == '"') inString = false
                out.append(c)
                i++
                continue
            }
            if (c == '"') {
                inString = true
                out.append(c)
                i++
                continue
            }
            if (c == ',') {
                var look = i + 1
                while (look < input.length && input[look].isWhitespace()) look++
                if (look < input.length && (input[look] == '}' || input[look] == ']')) {
                    i++
                    continue
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    private fun balanceDelimiters(input: String): String {
        val stack = ArrayDeque<Char>()
        val out = StringBuilder(input)
        var inString = false
        var escaped = false
        for (c in input) {
            if (escaped) {
                escaped = false
                continue
            }
            if (inString) {
                if (c == '\\') escaped = true
                else if (c == '"') inString = false
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> stack.addLast('}')
                '[' -> stack.addLast(']')
                '}', ']' -> if (stack.isNotEmpty() && stack.last() == c) stack.removeLast()
            }
        }
        if (inString) {
            out.append('"')
        }
        // If input ended with a dangling colon (e.g. `"key":`), supply null
        val trimmed = out.toString().trimEnd()
        if (trimmed.endsWith(":")) {
            out.append(" null")
        }
        while (stack.isNotEmpty()) {
            out.append(stack.removeLast())
        }
        return out.toString()
    }

    // -------------------------------------------------------------------------
    // 2. jq — Composable filter & pipe engine
    // -------------------------------------------------------------------------

    fun evaluateJq(jsonText: String, expr: String): JqResult {
        val trimmedExpr = expr.trim().ifEmpty { "." }
        val root = try {
            JSONTokener(jsonText.trim()).nextValue()
        } catch (e: Exception) {
            return JqResult("", 0, "Invalid JSON input: ${e.message}. Run Repair JSON first.")
        }

        val stages = splitTopLevelPipes(trimmedExpr)
        var currentValues: List<Any?> = listOf(root)

        try {
            for (stage in stages) {
                val nextValues = mutableListOf<Any?>()
                for (item in currentValues) {
                    nextValues.addAll(applyJqStage(item, stage.trim()))
                }
                currentValues = nextValues
            }
        } catch (e: Exception) {
            return JqResult("", 0, "jq query error: ${e.message}")
        }

        val rendered = currentValues.joinToString("\n") { formatValue(it) }
        return JqResult(output = rendered, matchedCount = currentValues.size)
    }

    private fun splitTopLevelPipes(expr: String): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var parenDepth = 0
        var bracketDepth = 0
        var inQuote = false
        for (c in expr) {
            when {
                c == '"' -> {
                    inQuote = !inQuote
                    current.append(c)
                }
                !inQuote && c == '(' -> {
                    parenDepth++
                    current.append(c)
                }
                !inQuote && c == ')' -> {
                    parenDepth--
                    current.append(c)
                }
                !inQuote && c == '[' -> {
                    bracketDepth++
                    current.append(c)
                }
                !inQuote && c == ']' -> {
                    bracketDepth--
                    current.append(c)
                }
                !inQuote && parenDepth == 0 && bracketDepth == 0 && c == '|' -> {
                    parts += current.toString()
                    current.clear()
                }
                else -> current.append(c)
            }
        }
        if (current.isNotEmpty()) parts += current.toString()
        return parts
    }

    private fun applyJqStage(value: Any?, stage: String): List<Any?> {
        if (stage.isEmpty() || stage == ".") return listOf(value)
        when (stage) {
            "keys" -> return when (value) {
                is JSONObject -> listOf(JSONArray(value.keys().asSequence().sorted().toList()))
                is JSONArray -> listOf(JSONArray((0 until value.length()).toList()))
                else -> listOf(JSONArray())
            }
            "length" -> return when (value) {
                is JSONObject -> listOf(value.length())
                is JSONArray -> listOf(value.length())
                is String -> listOf(value.length)
                null, JSONObject.NULL -> listOf(0)
                else -> listOf(1)
            }
            "reverse" -> return if (value is JSONArray) {
                val arr = JSONArray()
                for (i in value.length() - 1 downTo 0) arr.put(value.get(i))
                listOf(arr)
            } else listOf(value)
            "sort" -> return if (value is JSONArray) {
                val list = (0 until value.length()).map { value.get(it) }
                    .sortedWith(compareBy { it.toString() })
                val arr = JSONArray()
                list.forEach { arr.put(it) }
                listOf(arr)
            } else listOf(value)
            "unique" -> return if (value is JSONArray) {
                val seen = linkedSetOf<String>()
                val arr = JSONArray()
                for (i in 0 until value.length()) {
                    val el = value.get(i)
                    if (seen.add(el.toString())) arr.put(el)
                }
                listOf(arr)
            } else listOf(value)
            "type" -> return listOf(
                when (value) {
                    is JSONObject -> "object"
                    is JSONArray -> "array"
                    is String -> "string"
                    is Number -> "number"
                    is Boolean -> "boolean"
                    else -> "null"
                }
            )
        }

        // select(.field op val)
        if (stage.startsWith("select(") && stage.endsWith(")")) {
            val predicate = stage.removePrefix("select(").removeSuffix(")").trim()
            return if (evalSelectPredicate(value, predicate)) listOf(value) else emptyList()
        }

        // Array wrapping: [ .a | .b ]
        if (stage.startsWith("[") && stage.endsWith("]") && !stage.startsWith(".[")) {
            val inner = stage.removePrefix("[").removeSuffix("]").trim()
            val innerStages = splitTopLevelPipes(inner)
            var vals: List<Any?> = listOf(value)
            for (st in innerStages) {
                vals = vals.flatMap { applyJqStage(it, st.trim()) }
            }
            val arr = JSONArray()
            vals.forEach { arr.put(it ?: JSONObject.NULL) }
            return listOf(arr)
        }

        // Path traversal: .users[0].name, .items[].title, .[1], .[]
        if (stage.startsWith(".")) {
            return traversePath(value, stage.removePrefix("."))
        }

        throw IllegalArgumentException("Unsupported jq filter '$stage'")
    }

    private fun traversePath(startValue: Any?, path: String): List<Any?> {
        if (path.isEmpty()) return listOf(startValue)
        var current: List<Any?> = listOf(startValue)
        var i = 0
        while (i < path.length) {
            when (path[i]) {
                '.' -> i++
                '[' -> {
                    val end = path.indexOf(']', i)
                    if (end < 0) throw IllegalArgumentException("Unclosed '[' in .$path")
                    val idxExpr = path.substring(i + 1, end).trim()
                    current = current.flatMap { v ->
                        when {
                            idxExpr.isEmpty() -> when (v) {
                                is JSONArray -> (0 until v.length()).map { v.get(it) }
                                is JSONObject -> v.keys().asSequence().map { k -> v.get(k) }.toList()
                                else -> emptyList()
                            }
                            idxExpr.startsWith("\"") && idxExpr.endsWith("\"") -> {
                                val key = idxExpr.removeSurrounding("\"")
                                listOf(if (v is JSONObject && v.has(key)) v.get(key) else JSONObject.NULL)
                            }
                            else -> {
                                val rawIdx = idxExpr.toIntOrNull()
                                    ?: throw IllegalArgumentException("Invalid array index '$idxExpr'")
                                if (v is JSONArray && v.length() > 0) {
                                    val resolved = if (rawIdx < 0) v.length() + rawIdx else rawIdx
                                    if (resolved in 0 until v.length()) listOf(v.get(resolved)) else listOf(JSONObject.NULL)
                                } else listOf(JSONObject.NULL)
                            }
                        }
                    }
                    i = end + 1
                }
                else -> {
                    val start = i
                    while (i < path.length && path[i] != '.' && path[i] != '[') i++
                    val rawKey = path.substring(start, i).removeSuffix("?")
                    current = current.map { v ->
                        if (v is JSONObject && v.has(rawKey)) v.get(rawKey) else JSONObject.NULL
                    }
                }
            }
        }
        return current
    }

    private fun evalSelectPredicate(value: Any?, predicate: String): Boolean {
        val ops = listOf("==", "!=", ">=", "<=", ">", "<")
        for (op in ops) {
            val idx = predicate.indexOf(op)
            if (idx > 0) {
                val lhsExpr = predicate.substring(0, idx).trim()
                val rhsRaw = predicate.substring(idx + op.length).trim()
                val lhsVal = if (lhsExpr.startsWith(".")) {
                    traversePath(value, lhsExpr.removePrefix(".")).firstOrNull()
                } else lhsExpr
                return compareValues(lhsVal, rhsRaw, op)
            }
        }
        // Truthiness check e.g. select(.active)
        val evaluated = if (predicate.startsWith(".")) {
            traversePath(value, predicate.removePrefix(".")).firstOrNull()
        } else value
        return when (evaluated) {
            null, JSONObject.NULL -> false
            is Boolean -> evaluated
            is Number -> evaluated.toDouble() != 0.0
            is String -> evaluated.isNotEmpty()
            else -> true
        }
    }

    private fun compareValues(lhs: Any?, rhsRaw: String, op: String): Boolean {
        val rhsNum = rhsRaw.toDoubleOrNull()
        val lhsNum = (lhs as? Number)?.toDouble() ?: lhs?.toString()?.toDoubleOrNull()
        if (rhsNum != null && lhsNum != null) {
            return when (op) {
                "==" -> lhsNum == rhsNum
                "!=" -> lhsNum != rhsNum
                ">" -> lhsNum > rhsNum
                ">=" -> lhsNum >= rhsNum
                "<" -> lhsNum < rhsNum
                "<=" -> lhsNum <= rhsNum
                else -> false
            }
        }
        val rhsStr = rhsRaw.removeSurrounding("\"")
        val lhsStr = if (lhs == null || lhs == JSONObject.NULL) "null" else lhs.toString()
        return when (op) {
            "==" -> lhsStr == rhsStr
            "!=" -> lhsStr != rhsStr
            ">" -> lhsStr > rhsStr
            ">=" -> lhsStr >= rhsStr
            "<" -> lhsStr < rhsStr
            "<=" -> lhsStr <= rhsStr
            else -> false
        }
    }

    private fun formatValue(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> value.toString(2)
        is JSONArray -> value.toString(2)
        is String -> JSONObject.quote(value)
        else -> value.toString()
    }

    // -------------------------------------------------------------------------
    // 3. gron & --ungron — Greppable JSON flattener & reconstructor
    // -------------------------------------------------------------------------

    fun toGron(jsonText: String, filterQuery: String = ""): GronResult {
        val root = JSONTokener(jsonText.trim()).nextValue()
        val allLines = mutableListOf<String>()
        emitGron("json", root, allLines)
        val q = filterQuery.trim()
        val filtered = if (q.isEmpty()) allLines else allLines.filter { it.contains(q, ignoreCase = true) }
        return GronResult(lines = filtered, totalPaths = allLines.size)
    }

    private fun emitGron(prefix: String, value: Any?, out: MutableList<String>) {
        when (value) {
            is JSONObject -> {
                out += "$prefix = {};"
                val keys = value.keys().asSequence().sorted().toList()
                for (k in keys) {
                    val childPrefix = if (isSimpleIdentifier(k)) "$prefix.$k" else "$prefix[${JSONObject.quote(k)}]"
                    emitGron(childPrefix, value.get(k), out)
                }
            }
            is JSONArray -> {
                out += "$prefix = [];"
                for (i in 0 until value.length()) {
                    emitGron("$prefix[$i]", value.get(i), out)
                }
            }
            is String -> out += "$prefix = ${JSONObject.quote(value)};"
            null, JSONObject.NULL -> out += "$prefix = null;"
            else -> out += "$prefix = $value;"
        }
    }

    private fun isSimpleIdentifier(key: String): Boolean {
        if (key.isEmpty()) return false
        if (!(key[0].isLetter() || key[0] == '_' || key[0] == '$')) return false
        return key.all { it.isLetterOrDigit() || it == '_' || it == '$' }
    }

    fun fromGron(gronText: String): String {
        val lines = gronText.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("//") }
        if (lines.isEmpty()) return "{}"

        var root: Any = if (lines.first().endsWith("= [];")) JSONArray() else JSONObject()
        for (line in lines) {
            val eqIdx = line.indexOf('=')
            if (eqIdx <= 0) continue
            val lhs = line.substring(0, eqIdx).trim()
            val rhsRaw = line.substring(eqIdx + 1).trim().removeSuffix(";").trim()
            if (lhs == "json") {
                root = parseGronValue(rhsRaw) ?: JSONObject()
                continue
            }
            val segments = parseGronPath(lhs.removePrefix("json"))
            val parsedVal = parseGronValue(rhsRaw)
            if (segments.isNotEmpty()) {
                assignAtPath(root, segments, parsedVal)
            }
        }
        return when (root) {
            is JSONObject -> root.toString(2)
            is JSONArray -> root.toString(2)
            else -> root.toString()
        }
    }

    private sealed interface PathSeg {
        data class Key(val name: String) : PathSeg
        data class Index(val idx: Int) : PathSeg
    }

    private fun parseGronPath(path: String): List<PathSeg> {
        val segs = mutableListOf<PathSeg>()
        var i = 0
        while (i < path.length) {
            when (path[i]) {
                '.' -> {
                    i++
                    val start = i
                    while (i < path.length && path[i] != '.' && path[i] != '[') i++
                    if (i > start) segs += PathSeg.Key(path.substring(start, i))
                }
                '[' -> {
                    val end = path.indexOf(']', i)
                    if (end < 0) break
                    val inside = path.substring(i + 1, end).trim()
                    if (inside.startsWith("\"") && inside.endsWith("\"")) {
                        segs += PathSeg.Key(JSONTokener(inside).nextValue().toString())
                    } else {
                        inside.toIntOrNull()?.let { segs += PathSeg.Index(it) }
                    }
                    i = end + 1
                }
                else -> i++
            }
        }
        return segs
    }

    private fun parseGronValue(raw: String): Any? = when (raw) {
        "{}" -> JSONObject()
        "[]" -> JSONArray()
        "null" -> JSONObject.NULL
        "true" -> true
        "false" -> false
        else -> try {
            JSONTokener(raw).nextValue()
        } catch (_: Exception) {
            raw.removeSurrounding("\"")
        }
    }

    private fun assignAtPath(root: Any, segments: List<PathSeg>, value: Any?) {
        var cur: Any = root
        for (idx in 0 until segments.lastIndex) {
            val seg = segments[idx]
            val nextSeg = segments[idx + 1]
            cur = when (seg) {
                is PathSeg.Key -> {
                    val obj = cur as? JSONObject ?: return
                    if (!obj.has(seg.name) || (obj.get(seg.name) !is JSONObject && obj.get(seg.name) !is JSONArray)) {
                        obj.put(seg.name, if (nextSeg is PathSeg.Index) JSONArray() else JSONObject())
                    }
                    obj.get(seg.name)
                }
                is PathSeg.Index -> {
                    val arr = cur as? JSONArray ?: return
                    while (arr.length() <= seg.idx) arr.put(JSONObject.NULL)
                    val existing = arr.get(seg.idx)
                    if (existing !is JSONObject && existing !is JSONArray) {
                        val created: Any = if (nextSeg is PathSeg.Index) JSONArray() else JSONObject()
                        arr.put(seg.idx, created)
                        created
                    } else existing
                }
            }
        }
        when (val last = segments.last()) {
            is PathSeg.Key -> (cur as? JSONObject)?.put(last.name, value ?: JSONObject.NULL)
            is PathSeg.Index -> {
                val arr = cur as? JSONArray ?: return
                while (arr.length() <= last.idx) arr.put(JSONObject.NULL)
                arr.put(last.idx, value ?: JSONObject.NULL)
            }
        }
    }

    // -------------------------------------------------------------------------
    // 4. simdjson / orjson — Single-pass structural tape scanner & benchmark
    // -------------------------------------------------------------------------

    fun benchmarkFastParse(jsonText: String): FastParseBenchmark {
        val bytes = jsonText.toByteArray(Charsets.UTF_8)
        var structural = 0
        var maxDepth = 0
        var objCount = 0
        var arrCount = 0
        var strCount = 0
        var numCount = 0
        val minified = StringBuilder(bytes.size)

        val nanos = measureNanoTime {
            var depth = 0
            var i = 0
            val n = jsonText.length
            while (i < n) {
                val c = jsonText[i]
                when (c) {
                    ' ', '\n', '\r', '\t' -> i++
                    '{' -> {
                        structural++
                        objCount++
                        depth++
                        maxDepth = max(maxDepth, depth)
                        minified.append(c)
                        i++
                    }
                    '[' -> {
                        structural++
                        arrCount++
                        depth++
                        maxDepth = max(maxDepth, depth)
                        minified.append(c)
                        i++
                    }
                    '}', ']' -> {
                        structural++
                        depth = (depth - 1).coerceAtLeast(0)
                        minified.append(c)
                        i++
                    }
                    ':', ',' -> {
                        structural++
                        minified.append(c)
                        i++
                    }
                    '"' -> {
                        strCount++
                        minified.append(c)
                        i++
                        while (i < n) {
                            val sc = jsonText[i]
                            minified.append(sc)
                            if (sc == '\\' && i + 1 < n) {
                                i++
                                minified.append(jsonText[i])
                            } else if (sc == '"') {
                                i++
                                break
                            }
                            i++
                        }
                    }
                    '-', in '0'..'9' -> {
                        numCount++
                        while (i < n && (jsonText[i].isDigit() || jsonText[i] in ".-+eE")) {
                            minified.append(jsonText[i])
                            i++
                        }
                    }
                    else -> {
                        minified.append(c)
                        i++
                    }
                }
            }
        }

        val micros = nanos / 1000.0
        val seconds = (nanos / 1_000_000_000.0).coerceAtLeast(1e-7)
        val mbPerSec = (bytes.size / (1024.0 * 1024.0)) / seconds
        return FastParseBenchmark(
            byteSize = bytes.size,
            structuralTokens = structural,
            maxDepth = maxDepth,
            objectCount = objCount,
            arrayCount = arrCount,
            stringCount = strCount,
            numberCount = numCount,
            parseTimeMicros = micros,
            throughputMbPerSec = mbPerSec,
            minifiedSize = minified.length
        )
    }

    fun buildSimdJsonOrjsonSnippet(): String = """
        # Ultra-fast gigabyte-scale JSON (simdjson + orjson + json_repair)
        import orjson, simdjson
        from json_repair import repair_json

        raw = open("payload.json", "rb").read()
        parser = simdjson.Parser()
        doc = parser.parse(raw)  # SIMD AVX2/NEON gigabyte/sec tape parse
        fast_bytes = orjson.dumps(doc.as_dict(), option=orjson.OPT_INDENT_2)
    """.trimIndent()
}
