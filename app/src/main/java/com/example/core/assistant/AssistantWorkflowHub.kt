package com.example.core.assistant

import android.content.Context
import com.example.core.jsonlab.JsonAutoRepair
import com.example.core.models.LocalAssistantArchitecture
import com.example.core.models.OpenSourceModelCategory
import com.example.core.models.OpenSourceModelHub
import com.example.core.models.OpenSourceModelSpec
import com.example.core.workflow.TemporalFirecrawlEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.UUID

enum class WorkflowEventSource(val label: String) {
    FETCHER("Media Downloader"),
    LINK_BYPASS("Link Unshortener"),
    WEB_FETCHER("Web Fetcher & Crawl"),
    DIRECT_TASK("Local AI Assistant"),
}

enum class AssistantTaskType(val label: String) {
    GENERAL_CHAT("General Chat"),
    MEDIA_TRIAGE("Media Workflow"),
    CODE_OR_LINKS("Code & Links"),
    MATH_OR_LOGIC("Math & Logic"),
    WEB_SUMMARIZE("Web Summary"),
}

data class WorkflowAssistantEntry(
    val id: String = UUID.randomUUID().toString(),
    val source: WorkflowEventSource,
    val title: String,
    val sourceUrl: String = "",
    val modelTitle: String,
    val outputText: String,
    val extractedLinks: List<String> = emptyList(),
    val elapsedMs: Long = 0L,
    val tokensPerSec: Float = 0f,
    val timestampMs: Long = System.currentTimeMillis(),
)

data class ActiveAssistantHubState(
    val activeModelId: String? = null,
    val activeModelTitle: String? = null,
    val isModelLoadedInRam: Boolean = false,
    val autoRouteByTask: Boolean = true,
    val autoTriggerOnDownload: Boolean = true,
    val autoTriggerOnUnshorten: Boolean = true,
    val autoTriggerOnWebCrawl: Boolean = true,
    val isBusy: Boolean = false,
    val busyStage: String = "",
    val livePartialOutput: String = "",
    val latestEntry: WorkflowAssistantEntry? = null,
    val history: List<WorkflowAssistantEntry> = emptyList(),
    val lastError: String? = null,
    val jsonRepairsCount: Int = 0,
) {
    val isActivated: Boolean
        get() = !activeModelId.isNullOrBlank()
}

/**
 * Deterministic exact-precision BigDecimal arithmetic verifier used to ground local ONNX
 * models on math expressions so small on-device models never miscalculate or echo raw equations.
 */
object LocalMathVerifier {

    data class VerifiedCalculation(
        val expression: String,
        val exactResult: String,
    )

    private val EXPR_CANDIDATE_REGEX = Regex("""[\d.,()\s+\-*/%^×÷]{3,}""")
    private val OPERATOR_REGEX = Regex("""[+\-*/%^×÷]""")

    fun evaluateFromPrompt(prompt: String): VerifiedCalculation? {
        val normalized = prompt
            .replace("×", "*")
            .replace("÷", "/")
            .replace(Regex("(?i)\\bplus\\b"), "+")
            .replace(Regex("(?i)\\bminus\\b"), "-")
            .replace(Regex("(?i)\\btimes\\b|\\bmultiplied by\\b"), "*")
            .replace(Regex("(?i)\\bdivided by\\b"), "/")
            .replace(Regex("(?<=\\d),(?=\\d{3}\\b)"), "")

        val candidates = EXPR_CANDIDATE_REGEX.findAll(normalized)
            .map { it.value.trim() }
            .filter { it.any(Char::isDigit) && OPERATOR_REGEX.containsMatchIn(it) }
            .sortedByDescending { it.length }
            .toList()

        for (raw in candidates) {
            val trimmed = raw.trimEnd('.', '?', '!', ',', ' ')
            if (trimmed.count { it.isDigit() } < 2) continue
            val value = parseAndEval(trimmed) ?: continue
            val formatted = value.stripTrailingZeros().toPlainString()
            return VerifiedCalculation(expression = trimmed, exactResult = formatted)
        }
        return null
    }

    internal fun parseAndEval(expr: String): BigDecimal? {
        return try {
            val parser = ExprParser(expr)
            val result = parser.parseExpression()
            if (!parser.isAtEnd()) return null
            result
        } catch (_: Exception) {
            null
        }
    }

    private class ExprParser(input: String) {
        private val s = input.filterNot(Char::isWhitespace)
        private var pos = 0
        private val mc = MathContext(24, RoundingMode.HALF_UP)

        fun isAtEnd(): Boolean = pos >= s.length

        fun parseExpression(): BigDecimal {
            var left = parseTerm()
            while (pos < s.length && (s[pos] == '+' || s[pos] == '-')) {
                val op = s[pos++]
                val right = parseTerm()
                left = if (op == '+') left.add(right, mc) else left.subtract(right, mc)
            }
            return left
        }

        private fun parseTerm(): BigDecimal {
            var left = parsePower()
            while (pos < s.length && (s[pos] == '*' || s[pos] == '/' || s[pos] == '%')) {
                val op = s[pos++]
                val right = parsePower()
                left = when (op) {
                    '*' -> left.multiply(right, mc)
                    '/' -> {
                        if (right.compareTo(BigDecimal.ZERO) == 0) error("Division by zero")
                        left.divide(right, 12, RoundingMode.HALF_UP)
                    }
                    '%' -> {
                        if (right.compareTo(BigDecimal.ZERO) == 0) error("Modulo by zero")
                        left.remainder(right, mc)
                    }
                    else -> left
                }
            }
            return left
        }

        private fun parsePower(): BigDecimal {
            var base = parseUnary()
            if (pos < s.length && s[pos] == '^') {
                pos++
                val exp = parseUnary().intValueExact()
                if (exp < 0 || exp > 32) error("Exponent out of range")
                base = base.pow(exp, mc)
            }
            return base
        }

        private fun parseUnary(): BigDecimal {
            if (pos < s.length && s[pos] == '+') {
                pos++
                return parseUnary()
            }
            if (pos < s.length && s[pos] == '-') {
                pos++
                return parseUnary().negate()
            }
            return parsePrimary()
        }

        private fun parsePrimary(): BigDecimal {
            if (pos < s.length && s[pos] == '(') {
                pos++
                val inner = parseExpression()
                if (pos >= s.length || s[pos] != ')') error("Unmatched parenthesis")
                pos++
                return inner
            }
            val start = pos
            var seenDot = false
            while (pos < s.length && (s[pos].isDigit() || (s[pos] == '.' && !seenDot))) {
                if (s[pos] == '.') seenDot = true
                pos++
            }
            if (start == pos) error("Expected number at $pos")
            return BigDecimal(s.substring(start, pos))
        }
    }
}

/**
 * Global right-hand Local AI Assistant orchestrator with task-specific ONNX specialist routing.
 *
 * Once the user downloads one or more real local ONNX specialist models (Qwen2.5-0.5B/1.5B,
 * DeepSeek-R1-1.5B, Qwen2.5-Coder, DistilBART-CNN) and taps **Activate**, this hub stays active
 * across Media Downloader, Link Unshortener, Universal Web Fetcher, and Direct Chat — routing
 * each workflow to the strongest installed specialist without prompt echoing or repetition loops.
 */
object AssistantWorkflowHub {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(ActiveAssistantHubState())
    val state: StateFlow<ActiveAssistantHubState> = _state.asStateFlow()

    private var activeTaskJob: Job? = null
    private var hydrated = false

    private fun configFile(context: Context): File =
        File(context.filesDir, "clipper_active_assistant.json")

    fun hydrate(context: Context) {
        if (hydrated) {
            refreshActivationIntegrity(context)
            return
        }
        hydrated = true
        OpenSourceModelHub.cleanupLegacyWeakModels(context)

        val file = configFile(context)
        if (!file.isFile) return
        val raw = runCatching { file.readText() }.getOrNull()
        val obj = JsonAutoRepair.parseObjectSafe(raw) ?: return
        val savedId = obj.optString("activeModelId", "").ifBlank { null }
        val spec = savedId?.let { OpenSourceModelHub.getSpec(it) }
        val stillInstalled = spec != null && OpenSourceModelHub.isInstalled(context, spec.id)

        _state.update {
            it.copy(
                activeModelId = if (stillInstalled) spec?.id else null,
                activeModelTitle = if (stillInstalled) spec?.title else null,
                autoRouteByTask = obj.optBoolean("autoRouteByTask", true),
                autoTriggerOnDownload = obj.optBoolean("autoTriggerOnDownload", true),
                autoTriggerOnUnshorten = obj.optBoolean("autoTriggerOnUnshorten", true),
                autoTriggerOnWebCrawl = obj.optBoolean("autoTriggerOnWebCrawl", true),
                jsonRepairsCount = JsonAutoRepair.totalRepairsApplied,
            )
        }
    }

    fun refreshActivationIntegrity(context: Context) {
        val currentId = _state.value.activeModelId ?: return
        if (!OpenSourceModelHub.isInstalled(context, currentId)) {
            _state.update {
                it.copy(
                    activeModelId = null,
                    activeModelTitle = null,
                    isModelLoadedInRam = false,
                )
            }
            persistConfig(context)
        }
    }

    private fun persistConfig(context: Context) {
        runCatching {
            val st = _state.value
            val obj = JSONObject().apply {
                put("activeModelId", st.activeModelId ?: "")
                put("autoRouteByTask", st.autoRouteByTask)
                put("autoTriggerOnDownload", st.autoTriggerOnDownload)
                put("autoTriggerOnUnshorten", st.autoTriggerOnUnshorten)
                put("autoTriggerOnWebCrawl", st.autoTriggerOnWebCrawl)
            }
            configFile(context).writeText(obj.toString(2))
        }
    }

    fun setAutomationToggles(
        context: Context,
        autoRouteByTask: Boolean = _state.value.autoRouteByTask,
        onDownload: Boolean = _state.value.autoTriggerOnDownload,
        onUnshorten: Boolean = _state.value.autoTriggerOnUnshorten,
        onWebCrawl: Boolean = _state.value.autoTriggerOnWebCrawl,
    ) {
        _state.update {
            it.copy(
                autoRouteByTask = autoRouteByTask,
                autoTriggerOnDownload = onDownload,
                autoTriggerOnUnshorten = onUnshorten,
                autoTriggerOnWebCrawl = onWebCrawl,
            )
        }
        persistConfig(context)
    }

    /**
     * Activates a downloaded real local ONNX model and pre-warms its OrtSession cleanly.
     */
    suspend fun activateModel(context: Context, modelId: String): Result<OpenSourceModelSpec> {
        val spec = OpenSourceModelHub.getSpec(modelId)
            ?: return Result.failure(IllegalArgumentException("Unknown model: $modelId"))
        if (spec.category != OpenSourceModelCategory.LOCAL_AI_ASSISTANT) {
            return Result.failure(IllegalArgumentException("${spec.title} is not an Assistant model."))
        }
        if (!OpenSourceModelHub.isInstalled(context, modelId)) {
            return Result.failure(IllegalStateException("Download ${spec.title} first before activating."))
        }

        _state.update {
            it.copy(
                isBusy = true,
                busyStage = "Loading ${spec.title} into ONNX Runtime...",
                lastError = null,
            )
        }

        return try {
            val loaded = OnnxLocalModelRuntime.ensureModelLoaded(context, spec)
            if (!loaded) error("Unable to verify model weights on disk.")
            _state.update {
                it.copy(
                    activeModelId = spec.id,
                    activeModelTitle = spec.title,
                    isModelLoadedInRam = true,
                    isBusy = false,
                    busyStage = "",
                    lastError = null,
                    jsonRepairsCount = JsonAutoRepair.totalRepairsApplied,
                )
            }
            persistConfig(context)
            Result.success(spec)
        } catch (t: Throwable) {
            var root: Throwable = t
            while (root.cause != null && root.cause !== root) {
                root = root.cause!!
            }
            val msg = t.message?.takeIf { it.isNotBlank() && it != "ai.onnxruntime.OrtEnvironment" }
                ?: root.message?.takeIf { it.isNotBlank() }
                ?: "Failed to activate ${spec.title} (${root.javaClass.simpleName})."
            _state.update {
                it.copy(
                    isBusy = false,
                    busyStage = "",
                    lastError = msg,
                )
            }
            Result.failure(t)
        }
    }

    suspend fun deactivateModel(context: Context) {
        activeTaskJob?.cancel()
        OnnxLocalModelRuntime.unload()
        _state.update {
            it.copy(
                activeModelId = null,
                activeModelTitle = null,
                isModelLoadedInRam = false,
                isBusy = false,
                busyStage = "",
                livePartialOutput = "",
            )
        }
        persistConfig(context)
    }

    fun cancelActiveRun() {
        activeTaskJob?.cancel()
        _state.update { it.copy(isBusy = false, busyStage = "", livePartialOutput = "") }
    }

    fun clearError() {
        _state.update { it.copy(lastError = null) }
    }

    /**
     * Classifies a free-form user prompt into the optimal task specialist bucket.
     */
    internal fun classifyPromptTask(prompt: String): AssistantTaskType {
        val lower = prompt.lowercase()
        if (LocalMathVerifier.evaluateFromPrompt(prompt) != null ||
            Regex("""\b(calculate|solve|equation|integral|derivative|proof|math|percentage|ratio|algebra)\b""").containsMatchIn(lower)
        ) {
            return AssistantTaskType.MATH_OR_LOGIC
        }
        if (Regex("""\b(code|html|css|javascript|python|kotlin|json|regex|script|extract url|parse|scrape|api|sql|bug|function)\b""").containsMatchIn(lower)) {
            return AssistantTaskType.CODE_OR_LINKS
        }
        if (Regex("""\b(summarize|summary|tldr|tl;dr|digest|key points|article|headline)\b""").containsMatchIn(lower) && prompt.length > 140) {
            return AssistantTaskType.WEB_SUMMARIZE
        }
        return AssistantTaskType.GENERAL_CHAT
    }

    /**
     * Picks the strongest installed specialist model for [taskType] when Smart Auto-Route is enabled,
     * falling back cleanly to the user's activated primary model.
     */
    internal fun resolveModelForTask(
        context: Context,
        taskType: AssistantTaskType,
        activeSpec: OpenSourceModelSpec,
    ): OpenSourceModelSpec {
        if (!_state.value.autoRouteByTask) return activeSpec
        val preferredIds = when (taskType) {
            AssistantTaskType.WEB_SUMMARIZE -> listOf(
                OpenSourceModelHub.ID_ASSISTANT_DISTILBART_SUMMARIZER,
                OpenSourceModelHub.ID_ASSISTANT_QWEN25_15B,
                OpenSourceModelHub.ID_ASSISTANT_QWEN25_05B,
            )
            AssistantTaskType.CODE_OR_LINKS -> listOf(
                OpenSourceModelHub.ID_ASSISTANT_QWEN25_CODER_05B,
                OpenSourceModelHub.ID_ASSISTANT_QWEN25_15B,
                OpenSourceModelHub.ID_ASSISTANT_QWEN25_05B,
            )
            AssistantTaskType.MATH_OR_LOGIC -> listOf(
                OpenSourceModelHub.ID_ASSISTANT_DEEPSEEK_R1_15B,
                OpenSourceModelHub.ID_ASSISTANT_QWEN25_15B,
                OpenSourceModelHub.ID_ASSISTANT_QWEN25_05B,
            )
            AssistantTaskType.GENERAL_CHAT, AssistantTaskType.MEDIA_TRIAGE -> {
                if (activeSpec.assistantArch != LocalAssistantArchitecture.BART_SUMMARIZER) {
                    return activeSpec
                }
                listOf(
                    OpenSourceModelHub.ID_ASSISTANT_QWEN25_15B,
                    OpenSourceModelHub.ID_ASSISTANT_QWEN25_05B,
                    OpenSourceModelHub.ID_ASSISTANT_DEEPSEEK_R1_15B,
                    OpenSourceModelHub.ID_ASSISTANT_QWEN25_CODER_05B,
                )
            }
        }
        for (id in preferredIds) {
            if (OpenSourceModelHub.isInstalled(context, id)) {
                OpenSourceModelHub.getSpec(id)?.let { return it }
            }
        }
        return activeSpec
    }

    /**
     * Strips markdown heading noise, navigation menus, cookie notices, and duplicate lines from
     * scraped webpage text so local models never loop on `# Global Voices: #` nav boilerplate.
     */
    internal fun cleanWebContentForInference(rawText: String, maxChars: Int = 1400): String {
        val navNoiseRegex = Regex(
            """(?i)^(skip to|menu|navigation|search|sign in|log in|sign up|subscribe|cookie|privacy policy|terms of|follow us|share this|home|about us|contact|all rights reserved|toggle|close|open menu)""",
        )
        val seen = LinkedHashSet<String>()
        val cleanedLines = ArrayList<String>()
        for (rawLine in rawText.lines()) {
            val stripped = rawLine
                .replace(Regex("""!\[[^\]]*]\([^)]*\)"""), "")
                .replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1")
                .replace(Regex("""^#+\s*"""), "")
                .replace(Regex("""[*_`>|]{2,}"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (stripped.length < 18) continue
            if (stripped.count { it.isLetterOrDigit() } < 10) continue
            if (navNoiseRegex.containsMatchIn(stripped) && stripped.length < 70) continue
            val normKey = stripped.lowercase()
            if (seen.add(normKey)) {
                cleanedLines.add(stripped)
            }
        }
        val joined = cleanedLines.joinToString("\n")
        return if (joined.isNotBlank()) joined.take(maxChars) else rawText.replace(Regex("""[#*|`]+"""), " ").replace(Regex("""\s+"""), " ").trim().take(maxChars)
    }

    // -------------------------------------------------------------------------
    // Automated Right-Hand Hooks (Fetcher, Link Unshortener, Web Fetcher)
    // -------------------------------------------------------------------------

    fun onMediaDownloaded(
        context: Context,
        title: String,
        sourceUrl: String,
        fileName: String,
        locationLabel: String,
        sizeBytes: Long,
        isAudioOnly: Boolean,
        description: String? = null,
    ) {
        hydrate(context)
        val st = _state.value
        val activeSpec = st.activeModelId?.let { OpenSourceModelHub.getSpec(it) } ?: return
        if (!st.autoTriggerOnDownload) return
        val spec = resolveModelForTask(context, AssistantTaskType.MEDIA_TRIAGE, activeSpec)

        val proseDetails = buildString {
            append("Media title: $title. ")
            append("File: $fileName (${sizeBytes / 1024} KB, ${if (isAudioOnly) "Audio" else "Video"}). ")
            append("Saved to: $locationLabel. ")
            if (!description.isNullOrBlank()) append(cleanWebContentForInference(description, 450))
        }
        val prompt = if (spec.assistantArch == LocalAssistantArchitecture.BART_SUMMARIZER) {
            proseDetails
        } else {
            buildString {
                append("Downloaded media item:\n")
                append("Title: $title\n")
                append("File: $fileName (${sizeBytes / 1024} KB, ${if (isAudioOnly) "Audio" else "Video"})\n")
                append("Saved to: $locationLabel\n")
                if (sourceUrl.isNotBlank()) append("Source: $sourceUrl\n")
                if (!description.isNullOrBlank()) append("Details: ${cleanWebContentForInference(description, 420)}\n")
                append("\nReply with:\n1) A 1-sentence description\n2) 3 short tags\n3) One recommended Clipper Pro Lab tool (Watermark, Captions, DeepFilterNet Denoise, BEN3 BG Remover, or 4K Upscale).")
            }
        }
        launchWorkflowInference(
            context = context,
            spec = spec,
            source = WorkflowEventSource.FETCHER,
            entryTitle = "Auto-Assist: ${title.take(42)}",
            sourceUrl = sourceUrl,
            systemInstruction = "You are Clipper's private on-device media assistant. Reply concisely and factually without repeating instructions.",
            userPrompt = prompt,
            discoveredLinks = listOfNotNull(sourceUrl.takeIf { it.startsWith("http") }),
        )
    }

    fun onLinkUnshortened(
        context: Context,
        originalUrl: String,
        resolvedUrl: String,
        hopCount: Int,
        extraLinks: List<String> = emptyList(),
    ) {
        hydrate(context)
        val st = _state.value
        val activeSpec = st.activeModelId?.let { OpenSourceModelHub.getSpec(it) } ?: return
        if (!st.autoTriggerOnUnshorten) return
        val spec = resolveModelForTask(context, AssistantTaskType.CODE_OR_LINKS, activeSpec)

        val allLinks = (listOf(resolvedUrl) + extraLinks).filter { it.startsWith("http") }.distinct().take(6)
        val prompt = if (spec.assistantArch == LocalAssistantArchitecture.BART_SUMMARIZER) {
            "Unshortened redirect from $originalUrl to $resolvedUrl after $hopCount hops. Extra discovered links: ${extraLinks.take(4).joinToString(", ")}."
        } else {
            buildString {
                append("Unshortened redirect result:\n")
                append("Original URL: $originalUrl\n")
                append("Resolved destination: $resolvedUrl ($hopCount redirect hops)\n")
                if (extraLinks.isNotEmpty()) {
                    append("Sniffed URLs: ${extraLinks.take(4).joinToString(", ")}\n")
                }
                append("\nIdentify what this destination points to (video, direct download, article, social post, or webpage) and tell the user whether to open it in Media Downloader or Universal Web Fetcher.")
            }
        }
        launchWorkflowInference(
            context = context,
            spec = spec,
            source = WorkflowEventSource.LINK_BYPASS,
            entryTitle = "Unshortened: ${resolvedUrl.removePrefix("https://").removePrefix("http://").take(38)}",
            sourceUrl = resolvedUrl,
            systemInstruction = "You are Clipper's on-device URL & code analyst. Be concise, accurate, and direct.",
            userPrompt = prompt,
            discoveredLinks = allLinks,
        )
    }

    fun onWebPageCrawled(
        context: Context,
        url: String,
        pageTitle: String,
        contentSnippet: String,
        discoveredUrls: List<String> = emptyList(),
    ) {
        hydrate(context)
        val st = _state.value
        val activeSpec = st.activeModelId?.let { OpenSourceModelHub.getSpec(it) } ?: return
        if (!st.autoTriggerOnWebCrawl) return
        val spec = resolveModelForTask(context, AssistantTaskType.WEB_SUMMARIZE, activeSpec)

        val cleanLinks = discoveredUrls.filter { it.startsWith("http") }.distinct().take(8)
        val cleanedBody = cleanWebContentForInference(contentSnippet, maxChars = 1400)
        val prompt = if (spec.assistantArch == LocalAssistantArchitecture.BART_SUMMARIZER) {
            buildString {
                if (pageTitle.isNotBlank()) append("$pageTitle. ")
                append(cleanedBody.ifBlank { "Webpage at $url with ${cleanLinks.size} discovered asset links." })
            }
        } else {
            buildString {
                append("Webpage Title: $pageTitle\n")
                append("URL: $url\n")
                append("Discovered downloadable assets/links: ${cleanLinks.size}\n\n")
                if (cleanedBody.isNotBlank()) {
                    append("Cleaned page content:\n$cleanedBody\n\n")
                }
                append("Write a clean 3-bullet summary of the actual article/page content and note any useful downloadable media or files.")
            }
        }
        launchWorkflowInference(
            context = context,
            spec = spec,
            source = WorkflowEventSource.WEB_FETCHER,
            entryTitle = "Crawled: ${pageTitle.ifBlank { url }.take(40)}",
            sourceUrl = url,
            systemInstruction = "You are Clipper's on-device web summarizer. Summarize only the real page content in clear sentences. Never repeat headings or symbols.",
            userPrompt = prompt,
            discoveredLinks = cleanLinks,
        )
    }

    /**
     * Automated Crash-Safe Crawl + Real Local ONNX Specialist Analysis.
     */
    fun runAutomatedCrawlAndAnalyze(
        context: Context,
        url: String,
        userGoal: String,
    ) {
        hydrate(context)
        val activeSpec = _state.value.activeModelId?.let { OpenSourceModelHub.getSpec(it) }
        if (activeSpec == null) {
            _state.update { it.copy(lastError = "Download & Activate a Local ONNX model first.") }
            return
        }
        val taskType = if (userGoal.isBlank() || userGoal.contains("summar", ignoreCase = true)) {
            AssistantTaskType.WEB_SUMMARIZE
        } else {
            classifyPromptTask(userGoal)
        }
        val spec = resolveModelForTask(context, taskType, activeSpec)

        activeTaskJob?.cancel()
        activeTaskJob = scope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    busyStage = "Crawling URL with crash-safe checkpoints...",
                    livePartialOutput = "",
                    lastError = null,
                )
            }
            try {
                val crawled = TemporalFirecrawlEngine.firecrawlUrlToMarkdown(url)
                val links = crawled.links.filter { it.startsWith("http") }.distinct().take(8)
                val cleanedMarkdown = cleanWebContentForInference(crawled.markdown, maxChars = 1500)
                val prompt = if (spec.assistantArch == LocalAssistantArchitecture.BART_SUMMARIZER) {
                    buildString {
                        if (crawled.title.isNotBlank()) append("${crawled.title}. ")
                        append(cleanedMarkdown)
                    }
                } else {
                    buildString {
                        append("User goal: ${userGoal.ifBlank { "Summarize the page cleanly in 3 bullet points and highlight key links." }}\n")
                        append("Page title: ${crawled.title}\n")
                        append("URL: ${crawled.url}\n\n")
                        append("Cleaned page content:\n$cleanedMarkdown")
                    }
                }
                _state.update { it.copy(busyStage = "${spec.title} analyzing crawled page...") }
                val res = OnnxLocalModelRuntime.generate(
                    context = context,
                    spec = spec,
                    systemInstruction = "You are Clipper's local on-device AI assistant. Answer strictly from the cleaned webpage content in concise, clear sentences.",
                    userPrompt = prompt,
                    maxNewTokens = 144,
                    onPartialText = { partial ->
                        _state.update { it.copy(livePartialOutput = partial) }
                    },
                )
                val entry = WorkflowAssistantEntry(
                    source = WorkflowEventSource.WEB_FETCHER,
                    title = "Auto-Crawl: ${crawled.title.ifBlank { url }.take(40)}",
                    sourceUrl = crawled.url,
                    modelTitle = spec.title,
                    outputText = res.generatedText.ifBlank { "(Model finished with empty output)" },
                    extractedLinks = links,
                    elapsedMs = res.elapsedMs,
                    tokensPerSec = res.tokensPerSec,
                )
                _state.update { s ->
                    s.copy(
                        isBusy = false,
                        busyStage = "",
                        livePartialOutput = "",
                        isModelLoadedInRam = true,
                        latestEntry = entry,
                        history = (listOf(entry) + s.history).take(20),
                        jsonRepairsCount = JsonAutoRepair.totalRepairsApplied,
                    )
                }
            } catch (ce: CancellationException) {
                _state.update { it.copy(isBusy = false, busyStage = "", livePartialOutput = "") }
                throw ce
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        isBusy = false,
                        busyStage = "",
                        livePartialOutput = "",
                        lastError = t.message ?: "Automated crawl & local inference failed.",
                    )
                }
            }
        }
    }

    /**
     * Runs a direct user instruction through the best-matched Local ONNX Specialist Model,
     * with exact BigDecimal math verification when arithmetic is present.
     */
    fun runDirectPrompt(
        context: Context,
        prompt: String,
        source: WorkflowEventSource = WorkflowEventSource.DIRECT_TASK,
        title: String = "Assistant Task",
        sourceUrl: String = "",
        discoveredLinks: List<String> = emptyList(),
    ) {
        hydrate(context)
        val activeSpec = _state.value.activeModelId?.let { OpenSourceModelHub.getSpec(it) }
        if (activeSpec == null) {
            _state.update { it.copy(lastError = "Download & Activate a Local ONNX model first.") }
            return
        }

        val taskType = classifyPromptTask(prompt)
        val spec = resolveModelForTask(context, taskType, activeSpec)
        val verifiedMath = LocalMathVerifier.evaluateFromPrompt(prompt)

        // Guard: DistilBART is a dedicated article summarizer, not a short-turn chatbot
        if (spec.assistantArch == LocalAssistantArchitecture.BART_SUMMARIZER && prompt.length < 100 && verifiedMath == null) {
            _state.update {
                it.copy(
                    lastError = "DistilBART-CNN is a dedicated Web/Article Summarizer. Download Qwen2.5-0.5B or 1.5B for direct chat, or paste a longer article/URL to summarize.",
                )
            }
            return
        }

        val groundedPrompt = if (verifiedMath != null && spec.assistantArch != LocalAssistantArchitecture.BART_SUMMARIZER) {
            "$prompt\n\n[On-device exact calculator verification: ${verifiedMath.expression} = ${verifiedMath.exactResult}. State this exact result clearly.]"
        } else {
            prompt
        }

        val sysPrompt = when (taskType) {
            AssistantTaskType.MATH_OR_LOGIC ->
                "You are a precise on-device math & logic assistant. Give the exact final answer clearly and concisely."
            AssistantTaskType.CODE_OR_LINKS ->
                "You are a concise on-device code, HTML & URL extraction specialist. Give accurate, directly usable answers."
            AssistantTaskType.WEB_SUMMARIZE ->
                "You are a concise on-device summarizer. Summarize key facts clearly without repeating headings."
            else ->
                "You are a helpful, friendly, concise on-device AI assistant. Answer the user directly without repeating system instructions."
        }

        launchWorkflowInference(
            context = context,
            spec = spec,
            source = source,
            entryTitle = title,
            sourceUrl = sourceUrl,
            systemInstruction = sysPrompt,
            userPrompt = groundedPrompt,
            discoveredLinks = discoveredLinks,
            verifiedMathFallback = verifiedMath,
        )
    }

    private fun launchWorkflowInference(
        context: Context,
        spec: OpenSourceModelSpec,
        source: WorkflowEventSource,
        entryTitle: String,
        sourceUrl: String,
        systemInstruction: String,
        userPrompt: String,
        discoveredLinks: List<String>,
        verifiedMathFallback: LocalMathVerifier.VerifiedCalculation? = null,
    ) {
        activeTaskJob?.cancel()
        activeTaskJob = scope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    busyStage = "${spec.title} running (${source.label})...",
                    livePartialOutput = "",
                    lastError = null,
                )
            }
            try {
                val res = OnnxLocalModelRuntime.generate(
                    context = context,
                    spec = spec,
                    systemInstruction = systemInstruction,
                    userPrompt = userPrompt,
                    maxNewTokens = 144,
                    onPartialText = { partial ->
                        _state.update { it.copy(livePartialOutput = partial) }
                    },
                )
                val finalOutput = buildString {
                    val modelOut = res.generatedText.trim()
                    if (verifiedMathFallback != null && !modelOut.contains(verifiedMathFallback.exactResult)) {
                        append("${verifiedMathFallback.expression} = ${verifiedMathFallback.exactResult}")
                        if (modelOut.isNotBlank()) {
                            append("\n\n")
                            append(modelOut)
                        }
                    } else {
                        append(modelOut.ifBlank {
                            verifiedMathFallback?.let { "${it.expression} = ${it.exactResult}" }
                                ?: "(Model finished with empty output)"
                        })
                    }
                }
                val entry = WorkflowAssistantEntry(
                    source = source,
                    title = entryTitle,
                    sourceUrl = sourceUrl,
                    modelTitle = spec.title,
                    outputText = finalOutput,
                    extractedLinks = discoveredLinks,
                    elapsedMs = res.elapsedMs,
                    tokensPerSec = res.tokensPerSec,
                )
                _state.update { s ->
                    s.copy(
                        isBusy = false,
                        busyStage = "",
                        livePartialOutput = "",
                        isModelLoadedInRam = true,
                        latestEntry = entry,
                        history = (listOf(entry) + s.history).take(20),
                        jsonRepairsCount = JsonAutoRepair.totalRepairsApplied,
                    )
                }
            } catch (ce: CancellationException) {
                _state.update { it.copy(isBusy = false, busyStage = "", livePartialOutput = "") }
                throw ce
            } catch (t: Throwable) {
                _state.update {
                    it.copy(
                        isBusy = false,
                        busyStage = "",
                        livePartialOutput = "",
                        lastError = t.message ?: "Local ONNX inference error.",
                    )
                }
            }
        }
    }
}

