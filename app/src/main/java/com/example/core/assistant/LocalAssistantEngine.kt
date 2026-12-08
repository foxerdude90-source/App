package com.example.core.assistant

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure offline Local Personal Assistant engine.
 * - Zero cloud AI calls: deterministic math & unit parser, TF-IDF extractive document summarizer,
 *   full-text local file/note search, auto-tagger, and approval-gated action proposals.
 * - Optional local-only HTTP bridge to user's own Ollama or llama.cpp server (strictly loopback/LAN).
 */
object LocalAssistantEngine {

    private val localHttpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    private val STOP_WORDS = setOf(
        "the", "a", "an", "and", "or", "but", "in", "on", "at", "to", "for", "of", "with", "by",
        "from", "as", "is", "was", "are", "were", "be", "been", "being", "have", "has", "had",
        "do", "does", "did", "will", "would", "could", "should", "may", "might", "can", "this",
        "that", "these", "those", "it", "its", "they", "them", "their", "we", "our", "you", "your",
        "i", "me", "my", "he", "she", "his", "her", "not", "no", "so", "if", "then", "than", "when",
        "what", "which", "who", "how", "where", "why", "into", "over", "after", "before", "about",
        "just", "very", "also", "more", "most", "some", "any", "all", "each", "other", "such",
    )

    private val UNIT_CONVERSION_REGEX = Regex(
        """^\s*(?:convert\s+)?(-?\d+(?:\.\d+)?)\s*([a-zA-Z°/]+)\s+(?:to|in|->)\s+([a-zA-Z°/]+)\s*$""",
        RegexOption.IGNORE_CASE,
    )

    private val PERCENT_OF_REGEX = Regex(
        """^\s*(-?\d+(?:\.\d+)?)\s*%\s+of\s+(-?\d+(?:\.\d+)?)\s*$""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Evaluates deterministic math expressions and unit conversions.
     * Returns null if input is not a valid math or unit expression.
     */
    fun evaluateMathOrUnit(rawInput: String): MathEvalResult? {
        val cleaned = rawInput.trim()
            .removePrefix("calculate ")
            .removePrefix("calc ")
            .removePrefix("compute ")
            .removePrefix("=")
            .trim()
        if (cleaned.isEmpty()) return null

        // 1. Check "X% of Y"
        PERCENT_OF_REGEX.matchEntire(cleaned)?.let { m ->
            val pct = m.groupValues[1].toDoubleOrNull() ?: return null
            val base = m.groupValues[2].toDoubleOrNull() ?: return null
            val result = (pct / 100.0) * base
            return MathEvalResult(
                expression = cleaned,
                formattedValue = formatNumber(result),
                numericValue = result,
                detail = "${formatNumber(pct)}% × ${formatNumber(base)}",
            )
        }

        // 2. Check unit conversion ("100 km to mi", "37 c to f", "2.5 gb to mb")
        UNIT_CONVERSION_REGEX.matchEntire(cleaned)?.let { m ->
            val value = m.groupValues[1].toDoubleOrNull() ?: return null
            val from = normalizeUnit(m.groupValues[2])
            val to = normalizeUnit(m.groupValues[3])
            val converted = convertUnit(value, from, to) ?: return null
            return MathEvalResult(
                expression = cleaned,
                formattedValue = "${formatNumber(converted)} $to",
                numericValue = converted,
                detail = "${formatNumber(value)} $from = ${formatNumber(converted)} $to",
            )
        }

        // 3. Pure arithmetic/scientific parser
        val hasMathToken = cleaned.any { it.isDigit() } &&
            (cleaned.any { it in "+-*/^%()" } || cleaned.contains("sqrt", true) ||
                cleaned.contains("sin", true) || cleaned.contains("cos", true) ||
                cleaned.contains("tan", true) || cleaned.contains("log", true) ||
                cleaned.contains("ln", true) || cleaned.contains("abs", true) ||
                cleaned.contains("pi", true))
        if (!hasMathToken) return null

        return runCatching {
            val parser = RecursiveMathParser(cleaned)
            val result = parser.parse()
            if (result.isNaN() || result.isInfinite()) return null
            MathEvalResult(
                expression = cleaned,
                formattedValue = formatNumber(result),
                numericValue = result,
                detail = "Exact local IEEE-754 evaluation",
            )
        }.getOrNull()
    }

    private fun normalizeUnit(u: String): String = when (u.lowercase(Locale.US).replace("°", "")) {
        "km", "kilometer", "kilometers", "kilometre", "kilometres" -> "km"
        "m", "meter", "meters", "metre", "metres" -> "m"
        "cm", "centimeter", "centimeters" -> "cm"
        "mm", "millimeter", "millimeters" -> "mm"
        "mi", "mile", "miles" -> "mi"
        "ft", "foot", "feet" -> "ft"
        "in", "inch", "inches" -> "in"
        "yd", "yard", "yards" -> "yd"
        "kg", "kilogram", "kilograms" -> "kg"
        "g", "gram", "grams" -> "g"
        "lb", "lbs", "pound", "pounds" -> "lb"
        "oz", "ounce", "ounces" -> "oz"
        "c", "celsius" -> "°C"
        "f", "fahrenheit" -> "°F"
        "k", "kelvin" -> "K"
        "b", "byte", "bytes" -> "B"
        "kb" -> "KB"
        "mb" -> "MB"
        "gb" -> "GB"
        "tb" -> "TB"
        "l", "liter", "liters", "litre", "litres" -> "L"
        "ml", "milliliter", "milliliters" -> "mL"
        "gal", "gallon", "gallons" -> "gal"
        "s", "sec", "secs", "second", "seconds" -> "s"
        "min", "mins", "minute", "minutes" -> "min"
        "h", "hr", "hrs", "hour", "hours" -> "hr"
        "d", "day", "days" -> "day"
        else -> u.lowercase(Locale.US)
    }

    private fun convertUnit(value: Double, from: String, to: String): Double? {
        if (from == to) return value
        // Temperature
        if (from in setOf("°C", "°F", "K") && to in setOf("°C", "°F", "K")) {
            val celsius = when (from) {
                "°C" -> value
                "°F" -> (value - 32.0) * 5.0 / 9.0
                "K" -> value - 273.15
                else -> return null
            }
            return when (to) {
                "°C" -> celsius
                "°F" -> celsius * 9.0 / 5.0 + 32.0
                "K" -> celsius + 273.15
                else -> null
            }
        }
        val lengthMeters = mapOf(
            "m" to 1.0, "km" to 1000.0, "cm" to 0.01, "mm" to 0.001,
            "mi" to 1609.344, "yd" to 0.9144, "ft" to 0.3048, "in" to 0.0254,
        )
        if (from in lengthMeters && to in lengthMeters) {
            return value * lengthMeters[from]!! / lengthMeters[to]!!
        }
        val massGrams = mapOf("g" to 1.0, "kg" to 1000.0, "lb" to 453.59237, "oz" to 28.349523125)
        if (from in massGrams && to in massGrams) {
            return value * massGrams[from]!! / massGrams[to]!!
        }
        val dataBytes = mapOf(
            "B" to 1.0,
            "KB" to 1024.0,
            "MB" to 1024.0 * 1024.0,
            "GB" to 1024.0 * 1024.0 * 1024.0,
            "TB" to 1024.0 * 1024.0 * 1024.0 * 1024.0,
        )
        if (from in dataBytes && to in dataBytes) {
            return value * dataBytes[from]!! / dataBytes[to]!!
        }
        val volumeMl = mapOf("mL" to 1.0, "L" to 1000.0, "gal" to 3785.411784)
        if (from in volumeMl && to in volumeMl) {
            return value * volumeMl[from]!! / volumeMl[to]!!
        }
        val timeSec = mapOf("s" to 1.0, "min" to 60.0, "hr" to 3600.0, "day" to 86400.0)
        if (from in timeSec && to in timeSec) {
            return value * timeSec[from]!! / timeSec[to]!!
        }
        return null
    }

    private fun formatNumber(value: Double): String {
        val rounded = round(value)
        if (abs(value - rounded) < 1e-9 && abs(value) < 1e14) {
            return rounded.toLong().toString()
        }
        return String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')
    }

    /**
     * Deterministic TF-IDF + position-weighted extractive summarizer.
     * Never fabricates facts — every bullet is extracted verbatim from the document.
     */
    fun summarizeDocument(
        documentName: String,
        text: String,
        maxBullets: Int = 5,
    ): DocumentSummaryResult {
        val normalized = text.replace(Regex("\\s+"), " ").trim()
        val words = tokenize(normalized)
        if (normalized.isEmpty()) {
            return DocumentSummaryResult(
                documentName = documentName,
                bulletPoints = listOf("Document contains no extractable text."),
                keywords = emptyList(),
                originalWordCount = 0,
                summaryWordCount = 0,
                estimatedReadSeconds = 0,
            )
        }

        val sentences = normalized
            .split(Regex("(?<=[.!?])\\s+|\\n+"))
            .map { it.trim() }
            .filter { it.length >= 16 }
            .ifEmpty { listOf(normalized.take(280)) }

        val termFreq = mutableMapOf<String, Int>()
        val sentenceDocFreq = mutableMapOf<String, Int>()
        val sentenceTokens = sentences.map { sentence ->
            val tokens = tokenize(sentence).filter { it.length > 2 && it !in STOP_WORDS }
            tokens.forEach { t -> termFreq[t] = (termFreq[t] ?: 0) + 1 }
            tokens.toSet().forEach { t -> sentenceDocFreq[t] = (sentenceDocFreq[t] ?: 0) + 1 }
            tokens
        }

        val totalSentences = sentences.size.toDouble().coerceAtLeast(1.0)
        val scored = sentences.mapIndexed { idx, sentence ->
            val tokens = sentenceTokens[idx]
            if (tokens.isEmpty()) {
                idx to 0.0
            } else {
                val tfidfSum = tokens.sumOf { token ->
                    val tf = (termFreq[token] ?: 1).toDouble()
                    val idf = ln(1.0 + totalSentences / ((sentenceDocFreq[token] ?: 1).toDouble()))
                    tf * idf
                }
                val lengthNorm = sqrt(tokens.size.toDouble().coerceAtLeast(1.0))
                val positionBoost = if (idx == 0) 1.32 else if (idx == 1) 1.12 else 1.0
                val dataBoost = if (sentence.any { it.isDigit() }) 1.15 else 1.0
                idx to (tfidfSum / lengthNorm) * positionBoost * dataBoost
            }
        }

        val chosenIndices = scored
            .sortedByDescending { it.second }
            .take(maxBullets.coerceIn(1, sentences.size))
            .map { it.first }
            .sorted()

        val bullets = chosenIndices.map { sentences[it] }
        val keywords = termFreq.entries
            .sortedByDescending { it.value }
            .take(7)
            .map { it.key }

        val summaryWords = bullets.sumOf { tokenize(it).size }
        return DocumentSummaryResult(
            documentName = documentName,
            bulletPoints = bullets,
            keywords = keywords,
            originalWordCount = words.size,
            summaryWordCount = summaryWords,
            estimatedReadSeconds = ((words.size / 3.5).toInt()).coerceAtLeast(1),
        )
    }

    /**
     * Full-text offline search across selected local documents and notes.
     */
    fun searchDocumentsAndNotes(
        query: String,
        documents: List<IndexedLocalDocument>,
        notes: List<AssistantNote>,
    ): List<FileSearchMatch> {
        val rawTokens = tokenize(query).filter { it.length >= 2 }
        if (rawTokens.isEmpty()) return emptyList()
        val queryTokens = rawTokens.filter { it !in STOP_WORDS }.ifEmpty { rawTokens }
        val results = mutableListOf<FileSearchMatch>()

        documents.forEach { doc ->
            val match = scoreTextSource(
                id = doc.id,
                title = doc.displayName,
                body = doc.extractedText,
                isNote = false,
                queryTokens = queryTokens,
                rawQuery = query.trim(),
            )
            if (match != null) results += match
        }

        notes.forEach { note ->
            val combined = "${note.title}\n${note.tags.joinToString(" ")}\n${note.body}"
            val match = scoreTextSource(
                id = note.id,
                title = note.title,
                body = combined,
                isNote = true,
                queryTokens = queryTokens,
                rawQuery = query.trim(),
            )
            if (match != null) results += match
        }

        return results.sortedByDescending { it.score }
    }

    private fun scoreTextSource(
        id: String,
        title: String,
        body: String,
        isNote: Boolean,
        queryTokens: List<String>,
        rawQuery: String,
    ): FileSearchMatch? {
        val lowerTitle = title.lowercase(Locale.US)
        val lowerBody = body.lowercase(Locale.US)
        var score = 0.0
        var totalMatches = 0
        var firstIdx = -1

        if (rawQuery.length >= 3 && lowerBody.contains(rawQuery.lowercase(Locale.US))) {
            score += 8.0
            firstIdx = lowerBody.indexOf(rawQuery.lowercase(Locale.US))
        }

        for (token in queryTokens) {
            if (lowerTitle.contains(token)) {
                score += 4.5
                totalMatches++
            }
            var idx = lowerBody.indexOf(token)
            var tokenHits = 0
            while (idx >= 0) {
                if (firstIdx < 0) firstIdx = idx
                tokenHits++
                idx = lowerBody.indexOf(token, idx + token.length)
            }
            if (tokenHits > 0) {
                totalMatches += tokenHits
                score += 2.0 + ln(1.0 + tokenHits.toDouble())
            }
        }

        if (score <= 0.0) return null
        val snippetStart = (firstIdx - 50).coerceAtLeast(0)
        val snippetEnd = ((if (firstIdx >= 0) firstIdx else 0) + 140).coerceAtMost(body.length)
        val rawSnippet = body.substring(snippetStart, snippetEnd).replace('\n', ' ').trim()
        val prefix = if (snippetStart > 0) "…" else ""
        val suffix = if (snippetEnd < body.length) "…" else ""

        return FileSearchMatch(
            sourceId = id,
            sourceTitle = title,
            isNote = isNote,
            score = score,
            snippet = "$prefix$rawSnippet$suffix",
            matchCount = totalMatches,
        )
    }

    /**
     * Auto-classifies notes with deterministic topical tags.
     */
    fun suggestTagsForNote(title: String, body: String): List<String> {
        val text = "$title $body".lowercase(Locale.US)
        val tags = linkedSetOf<String>()
        if (Regex("\\b(todo|task|checklist|deadline|due|remind|tomorrow|urgent)\\b").containsMatchIn(text)) tags += "Tasks"
        if (Regex("\\b(invoice|receipt|budget|total|usd|eur|inr|cost|price|paid|tax|\\$)\\b").containsMatchIn(text)) tags += "Finance"
        if (Regex("\\b(meeting|call|agenda|minutes|team|client|project|milestone)\\b").containsMatchIn(text)) tags += "Work"
        if (Regex("\\b(recipe|grocery|shop|buy|store|order|shipping)\\b").containsMatchIn(text)) tags += "Personal"
        if (Regex("\\b(kotlin|code|api|bug|server|git|build|android|python|sql)\\b").containsMatchIn(text)) tags += "Tech"
        if (Regex("\\b(study|exam|chapter|summary|research|paper|lecture)\\b").containsMatchIn(text)) tags += "Study"
        if (Regex("\\b(flight|hotel|trip|itinerary|passport|booking|address)\\b").containsMatchIn(text)) tags += "Travel"
        if (tags.isEmpty()) tags += "General"
        return tags.toList()
    }

    /**
     * Routes user command through deterministic local capabilities and generates
     * explicit approval-gated actions for any state-mutating request.
     */
    fun processDeterministicCommand(
        prompt: String,
        documents: List<IndexedLocalDocument>,
        notes: List<AssistantNote>,
    ): AssistantMessage {
        val trimmed = prompt.trim()
        val lower = trimmed.lowercase(Locale.US)

        // 1. Direct Math or Unit Calculation
        evaluateMathOrUnit(trimmed)?.let { math ->
            return AssistantMessage(
                isUser = false,
                text = "Calculation result:\n${math.expression} = ${math.formattedValue}\n(${math.detail})",
                engineTag = "Exact Math Engine",
            )
        }

        // 2. Create Note Proposal (Requires User Approval!)
        if (lower.startsWith("note:") || lower.startsWith("create note") || lower.startsWith("save note") || lower.startsWith("remember ")) {
            val body = trimmed
                .replaceFirst(Regex("^(note:|create note[: ]*|save note[: ]*|remember\\s+)", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifEmpty { trimmed }
            val title = body.split('\n', '.', '!', '?').firstOrNull()?.take(48)?.trim().orEmpty().ifEmpty { "Quick Note" }
            val tags = suggestTagsForNote(title, body)
            val action = PendingAssistantAction(
                type = AssistantActionType.CREATE_NOTE,
                title = "Create Note: \"$title\"",
                description = "Save to private local notes with tags: ${tags.joinToString(", ")}.",
                payloadTitle = title,
                payloadBody = body,
                payloadTags = tags,
            )
            return AssistantMessage(
                isUser = false,
                text = "I prepared a local note with auto-detected tags (${tags.joinToString(", ")}). Tap Approve below to save it.",
                engineTag = "Action Proposal",
                proposedAction = action,
            )
        }

        // 3. Auto-Organize Notes Proposal
        if (lower.contains("organize note") || lower.contains("tag note") || lower.contains("sort note")) {
            val action = PendingAssistantAction(
                type = AssistantActionType.AUTO_TAG_NOTES,
                title = "Auto-Tag & Organize ${notes.size} Local Notes",
                description = "Deterministically scan all local notes and assign topical tags (Tasks, Finance, Work, Tech, Study, Travel).",
            )
            return AssistantMessage(
                isUser = false,
                text = if (notes.isEmpty()) {
                    "You have no local notes yet. Try typing \"Create note: Buy groceries tomorrow\" or add one in the Notes tab."
                } else {
                    "Ready to organize and auto-tag ${notes.size} notes locally. Review and approve the action below."
                },
                engineTag = "Note Organizer",
                proposedAction = if (notes.isNotEmpty()) action else null,
            )
        }

        // 4. Summarize Selected Document(s)
        if (lower.startsWith("summarize") || lower.contains("summary")) {
            if (documents.isEmpty() && notes.isEmpty()) {
                return AssistantMessage(
                    isUser = false,
                    text = "No local documents or notes are loaded yet. Open the Files tab to select text, Markdown, CSV, JSON, or log files to summarize offline.",
                    engineTag = "Extractive Summarizer",
                )
            }
            val queryTarget = trimmed.replaceFirst(Regex("^summarize\\s*", RegexOption.IGNORE_CASE), "").trim()
            val targetDoc = documents.firstOrNull {
                queryTarget.isNotBlank() && it.displayName.contains(queryTarget, ignoreCase = true)
            } ?: documents.firstOrNull()

            if (targetDoc != null) {
                val summary = summarizeDocument(targetDoc.displayName, targetDoc.extractedText, maxBullets = 5)
                val formatted = buildString {
                    appendLine("Extractive Summary — ${summary.documentName}")
                    appendLine("(${summary.originalWordCount} words → ${summary.summaryWordCount} words · ~${summary.estimatedReadSeconds}s read)")
                    appendLine()
                    summary.bulletPoints.forEachIndexed { idx, line ->
                        appendLine("${idx + 1}. $line")
                    }
                    if (summary.keywords.isNotEmpty()) {
                        appendLine()
                        append("Top keywords: ${summary.keywords.joinToString(", ")}")
                    }
                }
                val saveAction = PendingAssistantAction(
                    type = AssistantActionType.SUMMARIZE_DOCUMENT,
                    title = "Save Summary Note for ${targetDoc.displayName}",
                    description = "Store this verified extractive summary inside your local Notes.",
                    payloadTitle = "Summary: ${targetDoc.displayName}",
                    payloadBody = formatted,
                    payloadTags = listOf("Summary") + suggestTagsForNote(targetDoc.displayName, formatted),
                )
                return AssistantMessage(
                    isUser = false,
                    text = formatted,
                    engineTag = "TF-IDF Summarizer",
                    proposedAction = saveAction,
                )
            }
        }

        // 5. Export Notes Report Proposal
        if (lower.contains("export note") || lower.contains("export report")) {
            val action = PendingAssistantAction(
                type = AssistantActionType.EXPORT_NOTES_REPORT,
                title = "Export Markdown Digest (${notes.size} Notes)",
                description = "Generates a local offline Markdown digest file inside Clipper Documents.",
            )
            return AssistantMessage(
                isUser = false,
                text = "Tap Approve to export your organized local notes into an offline Markdown report.",
                engineTag = "Action Proposal",
                proposedAction = action,
            )
        }

        // 6. Search across Selected Documents & Local Notes
        val searchQuery = trimmed
            .replaceFirst(Regex("^(search|find|lookup|look for|where is)\\s+", RegexOption.IGNORE_CASE), "")
            .trim()
        val matches = searchDocumentsAndNotes(searchQuery, documents, notes)
        if (matches.isNotEmpty()) {
            val top = matches.take(5)
            val summaryText = buildString {
                appendLine("Found ${matches.size} local match(es) for \"$searchQuery\":")
                top.forEachIndexed { i, m ->
                    val kind = if (m.isNote) "Note" else "File"
                    appendLine("${i + 1}. [$kind] ${m.sourceTitle} (${m.matchCount} hits)")
                }
            }.trim()
            return AssistantMessage(
                isUser = false,
                text = summaryText,
                engineTag = "Offline Full-Text Index",
                searchMatches = top,
            )
        }

        // 7. Helpful offline guidance
        return AssistantMessage(
            isUser = false,
            text = buildString {
                appendLine("No matching local files or notes for \"$trimmed\".")
                appendLine("Try any offline command:")
                appendLine("• Math & units: \"(2450 * 0.18) + 499\", \"15% of 840\", \"42 km to mi\", \"98.6 f to c\"")
                appendLine("• Summarize: \"Summarize\" (after selecting a file in Files tab)")
                appendLine("• Notes: \"Create note: Renew passport next month\" or \"Organize notes\"")
                append("• Search: \"Search <keyword>\" across ${documents.size} files and ${notes.size} notes")
            },
            engineTag = "Deterministic Local",
        )
    }

    /**
     * Extracts plain text from user-selected SAF files (TXT, MD, CSV, JSON, XML, HTML, LOG, etc.).
     */
    suspend fun readLocalDocument(context: Context, uri: Uri): IndexedLocalDocument = withContext(Dispatchers.IO) {
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "document.txt"
        var sizeBytes = 0L
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) cursor.getString(nameIdx)?.let { displayName = it }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                }
            }
        val mimeType = context.contentResolver.getType(uri) ?: "text/plain"
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { input ->
            input.readNBytesCompat(2 * 1024 * 1024) // cap at 2 MB for fast offline indexing
        } ?: ByteArray(0)
        if (sizeBytes <= 0L) sizeBytes = rawBytes.size.toLong()

        val lowerName = displayName.lowercase(Locale.US)
        val isLikelyBinary = mimeType.startsWith("image/") ||
            mimeType.startsWith("video/") ||
            mimeType.startsWith("audio/") ||
            mimeType == "application/pdf" ||
            mimeType == "application/zip" ||
            lowerName.endsWith(".pdf") ||
            lowerName.endsWith(".zip") ||
            lowerName.endsWith(".apk") ||
            lowerName.endsWith(".mp4") ||
            lowerName.endsWith(".mp3") ||
            lowerName.endsWith(".png") ||
            lowerName.endsWith(".jpg") ||
            lowerName.endsWith(".jpeg")

        val rawText = when {
            mimeType.contains("html", ignoreCase = true) || lowerName.endsWith(".html") || lowerName.endsWith(".htm") -> {
                org.jsoup.Jsoup.parse(String(rawBytes, Charsets.UTF_8)).text()
            }
            isLikelyBinary -> {
                val printableStrings = Regex("[\\x20-\\x7E]{6,}")
                    .findAll(String(rawBytes, Charsets.ISO_8859_1))
                    .map { it.value.trim() }
                    .filter { it.any(Char::isLetter) }
                    .distinct()
                    .take(120)
                    .joinToString("\n")
                buildString {
                    appendLine("File: $displayName ($mimeType, ${(sizeBytes / 1024L).coerceAtLeast(1)} KB)")
                    if (printableStrings.isNotBlank()) {
                        appendLine("Extracted metadata / readable strings:")
                        append(printableStrings.take(4000))
                    } else {
                        append("Binary device file indexed by filename and metadata.")
                    }
                }
            }
            else -> {
                String(rawBytes, Charsets.UTF_8)
                    .replace(Regex("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]"), " ")
            }
        }.trim()

        IndexedLocalDocument(
            displayName = displayName,
            uriString = uri.toString(),
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            extractedText = rawText,
            wordCount = tokenize(rawText).size,
        )
    }

    /**
     * Loads all verified persisted SAF folders currently granted by the user.
     */
    fun listConnectedSafFolders(context: Context): List<ConnectedDeviceFolder> {
        val persisted = runCatching { context.contentResolver.persistedUriPermissions }.getOrDefault(emptyList())
        return persisted
            .filter { it.isReadPermission }
            .mapNotNull { perm ->
                val doc = runCatching { DocumentFile.fromTreeUri(context, perm.uri) }.getOrNull()
                if (doc != null && doc.exists() && doc.isDirectory) {
                    ConnectedDeviceFolder(
                        uriString = perm.uri.toString(),
                        displayName = doc.name?.takeIf { it.isNotBlank() } ?: "Device Folder",
                        canWrite = perm.isWritePermission,
                    )
                } else {
                    null
                }
            }
            .distinctBy { it.uriString }
    }

    /**
     * Lists immediate subdirectories and files inside a user-granted SAF folder.
     */
    suspend fun browseSafDirectory(
        context: Context,
        folderUri: Uri,
    ): List<DeviceFolderEntry> = withContext(Dispatchers.IO) {
        val dir = runCatching {
            DocumentFile.fromTreeUri(context, folderUri) ?: DocumentFile.fromSingleUri(context, folderUri)
        }.getOrNull() ?: return@withContext emptyList()
        if (!dir.exists() || !dir.isDirectory) return@withContext emptyList()

        dir.listFiles()
            .mapNotNull { child ->
                val name = child.name ?: return@mapNotNull null
                DeviceFolderEntry(
                    uriString = child.uri.toString(),
                    name = name,
                    isDirectory = child.isDirectory,
                    sizeBytes = if (child.isDirectory) 0L else child.length().coerceAtLeast(0L),
                    mimeType = child.type ?: if (child.isDirectory) "vnd.android.document/directory" else "application/octet-stream",
                    lastModifiedMs = child.lastModified(),
                )
            }
            .sortedWith(compareByDescending<DeviceFolderEntry> { it.isDirectory }.thenBy { it.name.lowercase(Locale.US) })
    }

    /**
     * Collects indexable text/code/doc files from a browsed SAF folder (non-recursive 1-level fast batch).
     */
    suspend fun collectIndexableFilesInFolder(
        context: Context,
        folderUri: Uri,
        maxFiles: Int = 30,
    ): List<Uri> = withContext(Dispatchers.IO) {
        val entries = browseSafDirectory(context, folderUri)
        val textExtensions = setOf(
            "txt", "md", "markdown", "csv", "tsv", "json", "xml", "html", "htm", "log",
            "kt", "java", "py", "js", "ts", "yaml", "yml", "ini", "conf", "cfg", "sql", "sh",
        )
        entries
            .filter { !it.isDirectory }
            .filter { entry ->
                val ext = entry.name.substringAfterLast('.', "").lowercase(Locale.US)
                entry.mimeType.startsWith("text/") ||
                    entry.mimeType.contains("json") ||
                    entry.mimeType.contains("xml") ||
                    ext in textExtensions
            }
            .take(maxFiles)
            .map { Uri.parse(it.uriString) }
    }

    /**
     * Automatically discovers readable documents/text/code/PDF files from device Downloads & Documents
     * via MediaStore and direct external storage (when All Files Access is granted), without forcing
     * manual SAF folder picking.
     */
    suspend fun discoverDeviceDocuments(
        context: Context,
        maxFiles: Int = 40,
    ): List<DeviceFolderEntry> = withContext(Dispatchers.IO) {
        val allowedExts = setOf(
            "txt", "md", "markdown", "csv", "tsv", "json", "xml", "html", "htm", "log",
            "pdf", "kt", "java", "py", "js", "ts", "yaml", "yml", "ini", "sql", "sh",
        )
        val results = mutableListOf<DeviceFolderEntry>()
        val seenKeys = hashSetOf<String>()

        // 1. Direct scan of public Downloads & Documents when All Files Access (or legacy read) allows it
        val publicDirs = listOfNotNull(
            runCatching { android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS) }.getOrNull(),
            runCatching { android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOCUMENTS) }.getOrNull(),
            context.getExternalFilesDir(null),
        )
        for (root in publicDirs) {
            if (!root.exists() || !root.canRead()) continue
            val stack = ArrayDeque<File>()
            stack.add(root)
            var depthChecked = 0
            while (stack.isNotEmpty() && results.size < maxFiles && depthChecked < 500) {
                val cur = stack.removeLast()
                depthChecked++
                val children = cur.listFiles() ?: continue
                for (child in children) {
                    if (results.size >= maxFiles) break
                    if (child.isDirectory) {
                        if (!child.name.startsWith(".")) stack.add(child)
                    } else if (child.isFile && child.length() in 1L..(15L * 1024L * 1024L)) {
                        val ext = child.name.substringAfterLast('.', "").lowercase(Locale.US)
                        if (ext in allowedExts) {
                            val key = "${child.name.lowercase(Locale.US)}:${child.length()}"
                            if (seenKeys.add(key)) {
                                results += DeviceFolderEntry(
                                    uriString = Uri.fromFile(child).toString(),
                                    name = child.name,
                                    isDirectory = false,
                                    sizeBytes = child.length(),
                                    mimeType = guessMimeForExtension(ext),
                                    lastModifiedMs = child.lastModified(),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. MediaStore.Files query for shared readable files on API 29+
        if (results.size < maxFiles) {
            runCatching {
                val uri = android.provider.MediaStore.Files.getContentUri("external")
                val projection = arrayOf(
                    android.provider.MediaStore.Files.FileColumns._ID,
                    android.provider.MediaStore.Files.FileColumns.DISPLAY_NAME,
                    android.provider.MediaStore.Files.FileColumns.SIZE,
                    android.provider.MediaStore.Files.FileColumns.MIME_TYPE,
                    android.provider.MediaStore.Files.FileColumns.DATE_MODIFIED,
                )
                context.contentResolver.query(
                    uri,
                    projection,
                    null,
                    null,
                    "${android.provider.MediaStore.Files.FileColumns.DATE_MODIFIED} DESC",
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(android.provider.MediaStore.Files.FileColumns._ID)
                    val nameIdx = cursor.getColumnIndex(android.provider.MediaStore.Files.FileColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(android.provider.MediaStore.Files.FileColumns.SIZE)
                    val mimeIdx = cursor.getColumnIndex(android.provider.MediaStore.Files.FileColumns.MIME_TYPE)
                    val modIdx = cursor.getColumnIndex(android.provider.MediaStore.Files.FileColumns.DATE_MODIFIED)
                    while (cursor.moveToNext() && results.size < maxFiles) {
                        if (idIdx < 0 || nameIdx < 0) break
                        val name = cursor.getString(nameIdx) ?: continue
                        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                        if (ext !in allowedExts) continue
                        val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                        if (size <= 0L || size > 15L * 1024L * 1024L) continue
                        val key = "${name.lowercase(Locale.US)}:$size"
                        if (!seenKeys.add(key)) continue
                        val rowId = cursor.getLong(idIdx)
                        val contentUri = android.content.ContentUris.withAppendedId(uri, rowId)
                        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                        val modMs = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) * 1000L else 0L
                        results += DeviceFolderEntry(
                            uriString = contentUri.toString(),
                            name = name,
                            isDirectory = false,
                            sizeBytes = size,
                            mimeType = mime ?: guessMimeForExtension(ext),
                            lastModifiedMs = modMs,
                        )
                    }
                }
            }
        }

        results.sortedByDescending { it.lastModifiedMs }
    }

    private fun guessMimeForExtension(ext: String): String = when (ext) {
        "txt", "log", "md", "markdown" -> "text/plain"
        "csv", "tsv" -> "text/csv"
        "json" -> "application/json"
        "xml" -> "application/xml"
        "html", "htm" -> "text/html"
        "pdf" -> "application/pdf"
        else -> "text/plain"
    }

    /**
     * Strict loopback/LAN validation for optional local open-source LLM servers (Ollama / llama.cpp).
     * Never sends user data to external cloud domains.
     */
    fun isAllowedLocalEndpoint(url: String): Boolean {
        val parsed = runCatching { URI(url.trim()) }.getOrNull() ?: return false
        if (parsed.scheme !in setOf("http", "https")) return false
        val host = parsed.host?.lowercase(Locale.US) ?: return false
        return host == "localhost" ||
            host == "127.0.0.1" ||
            host == "10.0.2.2" ||
            host.startsWith("192.168.") ||
            host.startsWith("10.") ||
            Regex("^172\\.(1[6-9]|2\\d|3[0-1])\\.").containsMatchIn(host)
    }

    suspend fun probeLocalLlmServer(config: LocalLlmConfig): Pair<Boolean, List<String>> = withContext(Dispatchers.IO) {
        if (config.backend == LocalLlmBackend.DETERMINISTIC_ONLY) {
            return@withContext false to config.discoveredModels
        }
        val base = config.endpointUrl.trim().trimEnd('/')
        if (!isAllowedLocalEndpoint(base)) {
            return@withContext false to emptyList()
        }
        val url = when (config.backend) {
            LocalLlmBackend.OLLAMA_LOCAL -> "$base/api/tags"
            LocalLlmBackend.LLAMA_CPP_LOCAL,
            LocalLlmBackend.VLLM_LOCAL -> "$base/v1/models"
            LocalLlmBackend.DETERMINISTIC_ONLY -> return@withContext false to emptyList()
        }
        runCatching {
            val req = Request.Builder().url(url).get().build()
            localHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false to emptyList()
                val body = resp.body?.string().orEmpty()
                val json = JSONObject(body)
                val models = mutableListOf<String>()
                if (json.has("models")) {
                    val arr = json.getJSONArray("models")
                    for (i in 0 until arr.length()) {
                        models += arr.getJSONObject(i).optString("name").ifBlank { arr.getJSONObject(i).optString("id") }
                    }
                } else if (json.has("data")) {
                    val arr = json.getJSONArray("data")
                    for (i in 0 until arr.length()) {
                        models += arr.getJSONObject(i).optString("id")
                    }
                }
                true to models.filter { it.isNotBlank() }
            }
        }.getOrDefault(false to emptyList())
    }

    suspend fun queryLocalLlmIfReachable(
        config: LocalLlmConfig,
        prompt: String,
        contextSnippet: String,
    ): String? = withContext(Dispatchers.IO) {
        if (config.backend == LocalLlmBackend.DETERMINISTIC_ONLY) return@withContext null
        val base = config.endpointUrl.trim().trimEnd('/')
        if (!isAllowedLocalEndpoint(base)) return@withContext null
        val fullPrompt = if (contextSnippet.isNotBlank()) {
            "Use ONLY this local context to answer concisely without inventing facts:\n$contextSnippet\n\nUser: $prompt"
        } else {
            prompt
        }
        runCatching {
            val jsonMedia = "application/json; charset=utf-8".toMediaType()
            when (config.backend) {
                LocalLlmBackend.OLLAMA_LOCAL -> {
                    val payload = JSONObject().apply {
                        put("model", config.selectedModel)
                        put("prompt", fullPrompt)
                        put("stream", false)
                    }
                    val req = Request.Builder()
                        .url("$base/api/generate")
                        .post(payload.toString().toRequestBody(jsonMedia))
                        .build()
                    localHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) null
                        else JSONObject(resp.body?.string().orEmpty()).optString("response").takeIf { it.isNotBlank() }
                    }
                }

                LocalLlmBackend.LLAMA_CPP_LOCAL,
                LocalLlmBackend.VLLM_LOCAL -> {
                    val payload = JSONObject().apply {
                        put("model", config.selectedModel)
                        put("temperature", 0.2)
                        put(
                            "messages",
                            JSONArray().apply {
                                put(JSONObject().put("role", "user").put("content", fullPrompt))
                            },
                        )
                    }
                    val req = Request.Builder()
                        .url("$base/v1/chat/completions")
                        .post(payload.toString().toRequestBody(jsonMedia))
                        .build()
                    localHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) null
                        else {
                            val root = JSONObject(resp.body?.string().orEmpty())
                            root.optJSONArray("choices")
                                ?.optJSONObject(0)
                                ?.optJSONObject("message")
                                ?.optString("content")
                                ?.takeIf { it.isNotBlank() }
                        }
                    }
                }

                LocalLlmBackend.DETERMINISTIC_ONLY -> null
            }
        }.getOrNull()
    }

    // --- Local Persistence ---
    fun loadNotes(context: Context): List<AssistantNote> {
        val file = File(ensureDir(context), "notes.json")
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val tagsArr = obj.optJSONArray("tags")
                    val tags = buildList {
                        if (tagsArr != null) {
                            for (t in 0 until tagsArr.length()) add(tagsArr.getString(t))
                        }
                    }
                    add(
                        AssistantNote(
                            id = obj.optString("id"),
                            title = obj.optString("title"),
                            body = obj.optString("body"),
                            tags = tags,
                            pinned = obj.optBoolean("pinned", false),
                            updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis()),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveNotes(context: Context, notes: List<AssistantNote>) {
        val arr = JSONArray()
        notes.forEach { note ->
            arr.put(
                JSONObject().apply {
                    put("id", note.id)
                    put("title", note.title)
                    put("body", note.body)
                    put("tags", JSONArray(note.tags))
                    put("pinned", note.pinned)
                    put("updatedAtMs", note.updatedAtMs)
                },
            )
        }
        File(ensureDir(context), "notes.json").writeText(arr.toString(), Charsets.UTF_8)
    }

    fun loadDocuments(context: Context): List<IndexedLocalDocument> {
        val file = File(ensureDir(context), "documents.json")
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        IndexedLocalDocument(
                            id = obj.optString("id"),
                            displayName = obj.optString("displayName"),
                            uriString = obj.optString("uriString"),
                            mimeType = obj.optString("mimeType"),
                            sizeBytes = obj.optLong("sizeBytes"),
                            extractedText = obj.optString("extractedText"),
                            wordCount = obj.optInt("wordCount"),
                            addedAtMs = obj.optLong("addedAtMs"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveDocuments(context: Context, docs: List<IndexedLocalDocument>) {
        val arr = JSONArray()
        docs.forEach { d ->
            arr.put(
                JSONObject().apply {
                    put("id", d.id)
                    put("displayName", d.displayName)
                    put("uriString", d.uriString)
                    put("mimeType", d.mimeType)
                    put("sizeBytes", d.sizeBytes)
                    put("extractedText", d.extractedText.take(250_000))
                    put("wordCount", d.wordCount)
                    put("addedAtMs", d.addedAtMs)
                },
            )
        }
        File(ensureDir(context), "documents.json").writeText(arr.toString(), Charsets.UTF_8)
    }

    fun exportNotesMarkdown(context: Context, notes: List<AssistantNote>): File {
        val outDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "ClipperAssistantExports")
        if (!outDir.exists()) outDir.mkdirs()
        val outFile = File(outDir, "assistant_notes_${System.currentTimeMillis()}.md")
        val content = buildString {
            appendLine("# Clipper Local Assistant Notes Export")
            appendLine("Total notes: ${notes.size}")
            appendLine()
            notes.forEach { note ->
                appendLine("## ${note.title}")
                if (note.tags.isNotEmpty()) {
                    appendLine("Tags: ${note.tags.joinToString(", ") { "#$it" }}")
                }
                appendLine()
                appendLine(note.body)
                appendLine()
                appendLine("---")
                appendLine()
            }
        }
        outFile.writeText(content, Charsets.UTF_8)
        return outFile
    }

    private fun ensureDir(context: Context): File =
        File(context.filesDir, "local_assistant").apply { if (!exists()) mkdirs() }

    private fun tokenize(text: String): List<String> =
        Regex("[a-zA-Z0-9_]+").findAll(text.lowercase(Locale.US)).map { it.value }.toList()

    private fun java.io.InputStream.readNBytesCompat(maxBytes: Int): ByteArray {
        val buffer = ByteArray(8192)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        while (total < maxBytes) {
            val read = read(buffer, 0, minOf(buffer.size, maxBytes - total))
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }
}

/**
 * Recursive-descent mathematical expression parser supporting:
 * +, -, *, /, ^, %, parentheses, unary +/-, pi, e, sqrt, abs, sin, cos, tan, log, ln, ceil, floor, round.
 */
private class RecursiveMathParser(private val expr: String) {
    private var pos = -1
    private var ch = -1

    fun parse(): Double {
        nextChar()
        val value = parseExpression()
        if (pos < expr.length) throw IllegalArgumentException("Unexpected character: '${ch.toChar()}'")
        return value
    }

    private fun nextChar() {
        pos++
        ch = if (pos < expr.length) expr[pos].code else -1
    }

    private fun eat(charToEat: Int): Boolean {
        while (ch == ' '.code || ch == '\t'.code) nextChar()
        if (ch == charToEat) {
            nextChar()
            return true
        }
        return false
    }

    private fun parseExpression(): Double {
        var x = parseTerm()
        while (true) {
            x = when {
                eat('+'.code) -> x + parseTerm()
                eat('-'.code) -> x - parseTerm()
                else -> return x
            }
        }
    }

    private fun parseTerm(): Double {
        var x = parsePower()
        while (true) {
            x = when {
                eat('*'.code) || eat('×'.code) -> x * parsePower()
                eat('/'.code) || eat('÷'.code) -> {
                    val divisor = parsePower()
                    if (divisor == 0.0) throw ArithmeticException("Division by zero")
                    x / divisor
                }
                eat('%'.code) -> x % parsePower()
                else -> return x
            }
        }
    }

    private fun parsePower(): Double {
        var x = parseFactor()
        if (eat('^'.code)) {
            x = x.pow(parsePower())
        }
        return x
    }

    private fun parseFactor(): Double {
        if (eat('+'.code)) return parseFactor()
        if (eat('-'.code)) return -parseFactor()

        val startPos = pos
        val x: Double = when {
            eat('('.code) -> {
                val inner = parseExpression()
                if (!eat(')'.code)) throw IllegalArgumentException("Missing closing parenthesis")
                inner
            }
            (ch in '0'.code..'9'.code) || ch == '.'.code -> {
                while ((ch in '0'.code..'9'.code) || ch == '.'.code) nextChar()
                expr.substring(startPos, pos).toDouble()
            }
            ch in 'a'.code..'z'.code || ch in 'A'.code..'Z'.code -> {
                while (ch in 'a'.code..'z'.code || ch in 'A'.code..'Z'.code) nextChar()
                val ident = expr.substring(startPos, pos).lowercase(Locale.US)
                when (ident) {
                    "pi" -> Math.PI
                    "e" -> Math.E
                    else -> {
                        val arg = parseFactor()
                        when (ident) {
                            "sqrt" -> sqrt(arg)
                            "abs" -> abs(arg)
                            "sin" -> sin(Math.toRadians(arg))
                            "cos" -> cos(Math.toRadians(arg))
                            "tan" -> tan(Math.toRadians(arg))
                            "log" -> log10(arg)
                            "ln" -> ln(arg)
                            "ceil" -> ceil(arg)
                            "floor" -> floor(arg)
                            "round" -> round(arg)
                            else -> throw IllegalArgumentException("Unknown function: $ident")
                        }
                    }
                }
            }
            else -> throw IllegalArgumentException("Unexpected token at position $pos")
        }
        return if (eat('%'.code)) x / 100.0 else x
    }
}
