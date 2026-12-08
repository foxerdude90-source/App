package com.example.core.assistant

import android.content.Context
import com.example.core.jsonlab.JsonAutoRepair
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
import java.util.UUID

enum class WorkflowEventSource(val label: String) {
    FETCHER("Media Downloader"),
    LINK_BYPASS("Link Unshortener"),
    WEB_FETCHER("Web Fetcher & Crawl"),
    DIRECT_TASK("Local AI Assistant"),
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
 * Global right-hand Local AI Assistant orchestrator.
 *
 * Once the user downloads ANY real local ONNX model and taps **Activate**, this hub stays active
 * across Media Downloader, Link Unshortener, Universal Web Fetcher, and Pro Lab — automatically
 * running real on-device ONNX inference + internal crash-safe Firecrawl/JSON auto-repair whenever
 * media is downloaded, a link is unshortened, or a web page is crawled.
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
                put("autoTriggerOnDownload", st.autoTriggerOnDownload)
                put("autoTriggerOnUnshorten", st.autoTriggerOnUnshorten)
                put("autoTriggerOnWebCrawl", st.autoTriggerOnWebCrawl)
            }
            configFile(context).writeText(obj.toString(2))
        }
    }

    fun setAutomationToggles(
        context: Context,
        onDownload: Boolean = _state.value.autoTriggerOnDownload,
        onUnshorten: Boolean = _state.value.autoTriggerOnUnshorten,
        onWebCrawl: Boolean = _state.value.autoTriggerOnWebCrawl,
    ) {
        _state.update {
            it.copy(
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
        val spec = st.activeModelId?.let { OpenSourceModelHub.getSpec(it) } ?: return
        if (!st.autoTriggerOnDownload) return

        val prompt = buildString {
            append("Downloaded media item:\n")
            append("Title: $title\n")
            append("File: $fileName (${sizeBytes / 1024} KB, ${if (isAudioOnly) "Audio" else "Video"})\n")
            append("Saved to: $locationLabel\n")
            if (sourceUrl.isNotBlank()) append("Source: $sourceUrl\n")
            if (!description.isNullOrBlank()) append("Details: ${description.take(450)}\n")
            append("\nGive a concise 2-line summary, 3 short tags, and the best next editing action (Captions, DeepFilterNet Denoise, BEN3 BG Remover, or 4K Upscale).")
        }
        launchWorkflowInference(
            context = context,
            spec = spec,
            source = WorkflowEventSource.FETCHER,
            entryTitle = "Auto-Assist: ${title.take(42)}",
            sourceUrl = sourceUrl,
            systemInstruction = "You are Clipper's on-device local media workflow assistant. Be concise, factual, and actionable.",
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
        val spec = st.activeModelId?.let { OpenSourceModelHub.getSpec(it) } ?: return
        if (!st.autoTriggerOnUnshorten) return

        val allLinks = (listOf(resolvedUrl) + extraLinks).filter { it.startsWith("http") }.distinct().take(6)
        val prompt = buildString {
            append("Unshortened redirect result:\n")
            append("Original: $originalUrl\n")
            append("Final destination: $resolvedUrl ($hopCount redirect hops)\n")
            if (extraLinks.isNotEmpty()) {
                append("Sniffed URLs: ${extraLinks.take(4).joinToString(", ")}\n")
            }
            append("\nClassify what this destination link is (video, file download, article, social post, or webpage) and recommend whether to send it to Media Downloader or Web Fetcher.")
        }
        launchWorkflowInference(
            context = context,
            spec = spec,
            source = WorkflowEventSource.LINK_BYPASS,
            entryTitle = "Unshortened: ${resolvedUrl.removePrefix("https://").removePrefix("http://").take(38)}",
            sourceUrl = resolvedUrl,
            systemInstruction = "You are Clipper's on-device link intelligence assistant. Be concise and direct.",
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
        val spec = st.activeModelId?.let { OpenSourceModelHub.getSpec(it) } ?: return
        if (!st.autoTriggerOnWebCrawl) return

        val cleanLinks = discoveredUrls.filter { it.startsWith("http") }.distinct().take(8)
        val prompt = buildString {
            append("Crawled web page:\n")
            append("Title: $pageTitle\n")
            append("URL: $url\n")
            append("Assets/Links found: ${cleanLinks.size}\n")
            if (contentSnippet.isNotBlank()) {
                append("Content excerpt:\n${contentSnippet.take(700)}\n")
            }
            append("\nSummarize the key content in 3 concise bullet points and identify the most useful media/downloadable assets.")
        }
        launchWorkflowInference(
            context = context,
            spec = spec,
            source = WorkflowEventSource.WEB_FETCHER,
            entryTitle = "Crawled: ${pageTitle.ifBlank { url }.take(40)}",
            sourceUrl = url,
            systemInstruction = "You are Clipper's on-device web crawl & automation assistant. Summarize accurately without hallucinating.",
            userPrompt = prompt,
            discoveredLinks = cleanLinks,
        )
    }

    /**
     * Automated Crash-Safe Crawl + Real Local ONNX Model Analysis (uses TemporalFirecrawlEngine
     * + internal JsonAutoRepair silently under the hood).
     */
    fun runAutomatedCrawlAndAnalyze(
        context: Context,
        url: String,
        userGoal: String,
    ) {
        hydrate(context)
        val spec = _state.value.activeModelId?.let { OpenSourceModelHub.getSpec(it) }
        if (spec == null) {
            _state.update { it.copy(lastError = "Download & Activate a Local ONNX model first.") }
            return
        }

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
                val prompt = buildString {
                    append("User goal: ${userGoal.ifBlank { "Summarize page and extract key actionable links." }}\n")
                    append("Page title: ${crawled.title}\n")
                    append("URL: ${crawled.url}\n")
                    append("Markdown content:\n${crawled.markdown.take(900)}")
                }
                _state.update { it.copy(busyStage = "Running ${spec.title} on crawled content...") }
                val res = OnnxLocalModelRuntime.generate(
                    context = context,
                    spec = spec,
                    systemInstruction = "You are Clipper's local on-device AI assistant. Answer strictly from the crawled page content.",
                    userPrompt = prompt,
                    maxNewTokens = 96,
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
     * Runs a direct user instruction through the Activated Local ONNX Model.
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
        val spec = _state.value.activeModelId?.let { OpenSourceModelHub.getSpec(it) }
        if (spec == null) {
            _state.update { it.copy(lastError = "Download & Activate a Local ONNX model first.") }
            return
        }
        launchWorkflowInference(
            context = context,
            spec = spec,
            source = source,
            entryTitle = title,
            sourceUrl = sourceUrl,
            systemInstruction = "You are Clipper's private on-device AI assistant running locally via ONNX Runtime. Be clear, direct, and concise.",
            userPrompt = prompt,
            discoveredLinks = discoveredLinks,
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
    ) {
        activeTaskJob?.cancel()
        activeTaskJob = scope.launch {
            _state.update {
                it.copy(
                    isBusy = true,
                    busyStage = "${spec.title} analyzing (${source.label})...",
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
                    maxNewTokens = 96,
                    onPartialText = { partial ->
                        _state.update { it.copy(livePartialOutput = partial) }
                    },
                )
                val entry = WorkflowAssistantEntry(
                    source = source,
                    title = entryTitle,
                    sourceUrl = sourceUrl,
                    modelTitle = spec.title,
                    outputText = res.generatedText.ifBlank { "(No output generated)" },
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
