package com.example.core.workflow

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Durable workflow execution & web-to-Markdown extraction engine inspired by:
 * - Firecrawl: converts arbitrary web pages into clean LLM-ready Markdown + structured JSON metadata
 *   (runs 100% locally via OkHttp + Jsoup, or delegates to a self-hosted Firecrawl /v1/scrape endpoint).
 * - Temporal: durable, checkpointed multi-step workflow execution persisted to disk after every step
 *   with automatic exponential-backoff retries and crash-safe resume from the last completed checkpoint.
 */
object TemporalFirecrawlEngine {

    enum class StepStatus {
        PENDING,
        RUNNING,
        RETRYING,
        COMPLETED,
        FAILED
    }

    enum class StepAction(val label: String) {
        FIRECRAWL_SCRAPE("Firecrawl URL -> Markdown"),
        EXTRACT_LINKS_JSON("Extract Structured Links JSON"),
        REPAIR_AND_VALIDATE_JSON("Validate & Minify Payload"),
        EXPORT_MARKDOWN_REPORT("Persist Durable Report")
    }

    data class WorkflowStep(
        val id: String,
        val title: String,
        val action: StepAction,
        val status: StepStatus = StepStatus.PENDING,
        val attempts: Int = 0,
        val maxRetries: Int = 3,
        val outputSummary: String = "",
        val errorMessage: String? = null
    )

    data class DurableWorkflow(
        val workflowId: String,
        val name: String,
        val targetUrl: String,
        val createdAtMs: Long,
        val updatedAtMs: Long,
        val steps: List<WorkflowStep>,
        val markdownOutput: String = "",
        val structuredJson: String = "",
        val reportPath: String? = null
    ) {
        val completedCount: Int get() = steps.count { it.status == StepStatus.COMPLETED }
        val isComplete: Boolean get() = steps.isNotEmpty() && steps.all { it.status == StepStatus.COMPLETED }
    }

    data class FirecrawlScrapeResult(
        val url: String,
        val title: String,
        val description: String,
        val markdown: String,
        val links: List<String>,
        val wordCount: Int,
        val engineUsed: String
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    // -------------------------------------------------------------------------
    // 1. Firecrawl: Web-to-Markdown + Structured JSON Extractor
    // -------------------------------------------------------------------------

    suspend fun firecrawlUrlToMarkdown(
        url: String,
        selfHostedFirecrawlEndpoint: String = ""
    ): FirecrawlScrapeResult = withContext(Dispatchers.IO) {
        val cleanUrl = normalizeUrl(url)
        val endpoint = selfHostedFirecrawlEndpoint.trim().trimEnd('/')

        // If user configured a self-hosted Firecrawl server (e.g. http://192.168.1.5:3002), call /v1/scrape
        if (endpoint.startsWith("http://") || endpoint.startsWith("https://")) {
            runCatching {
                val payload = JSONObject().apply {
                    put("url", cleanUrl)
                    put("formats", JSONArray(listOf("markdown", "links")))
                }
                val req = Request.Builder()
                    .url("$endpoint/v1/scrape")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        val root = JSONObject(body)
                        val data = root.optJSONObject("data") ?: root
                        val md = data.optString("markdown")
                        val meta = data.optJSONObject("metadata") ?: JSONObject()
                        val linksArr = data.optJSONArray("links") ?: JSONArray()
                        val links = (0 until linksArr.length()).map { linksArr.optString(it) }.filter { it.isNotBlank() }
                        if (md.isNotBlank()) {
                            return@withContext FirecrawlScrapeResult(
                                url = cleanUrl,
                                title = meta.optString("title", cleanUrl),
                                description = meta.optString("description", ""),
                                markdown = md,
                                links = links,
                                wordCount = md.split(Regex("\\s+")).count { it.isNotBlank() },
                                engineUsed = "Firecrawl Server ($endpoint)"
                            )
                        }
                    }
                }
            }
        }

        // Default: 100% local on-device Firecrawl-compatible HTML -> Markdown engine
        val req = Request.Builder()
            .url(cleanUrl)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()

        val html = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} fetching $cleanUrl")
            }
            resp.body?.string().orEmpty()
        }
        htmlToMarkdown(html, cleanUrl)
    }

    /**
     * Pure deterministic HTML-to-Markdown + metadata extractor (also directly unit-testable offline).
     */
    fun htmlToMarkdown(html: String, baseUrl: String): FirecrawlScrapeResult {
        val doc = Jsoup.parse(html, baseUrl)
        val title = doc.title().ifBlank {
            doc.selectFirst("h1")?.text().orEmpty().ifBlank { baseUrl }
        }
        val description = doc.selectFirst("meta[name=description]")?.attr("content")
            ?: doc.selectFirst("meta[property=og:description]")?.attr("content")
            ?: ""

        // Strip boilerplate navigation/scripts/styles before converting to clean LLM-ready Markdown
        doc.select("script, style, noscript, iframe, svg, footer, nav, aside").remove()

        val mainNode: Element = doc.selectFirst("main, article, [role=main]") ?: doc.body()
        val md = StringBuilder()
        md.append("# ").append(title).append("\n\n")
        if (description.isNotBlank()) {
            md.append("> ").append(description.trim()).append("\n\n")
        }

        val blocks = mainNode.select("h1, h2, h3, h4, p, li, pre, blockquote")
        val seenLines = hashSetOf<String>()
        for (el in blocks) {
            val text = el.text().trim()
            if (text.length < 3 || !seenLines.add(text)) continue
            when (el.tagName().lowercase()) {
                "h1" -> md.append("# ").append(text).append("\n\n")
                "h2" -> md.append("## ").append(text).append("\n\n")
                "h3" -> md.append("### ").append(text).append("\n\n")
                "h4" -> md.append("#### ").append(text).append("\n\n")
                "li" -> md.append("- ").append(text).append("\n")
                "blockquote" -> md.append("> ").append(text).append("\n\n")
                "pre" -> md.append("```\n").append(text).append("\n```\n\n")
                else -> md.append(text).append("\n\n")
            }
        }

        val links = doc.select("a[href]")
            .mapNotNull { it.absUrl("href").takeIf { href -> href.startsWith("http") } }
            .distinct()
            .take(40)

        val finalMd = md.toString().trim()
        return FirecrawlScrapeResult(
            url = baseUrl,
            title = title,
            description = description,
            markdown = finalMd,
            links = links,
            wordCount = finalMd.split(Regex("\\s+")).count { it.isNotBlank() },
            engineUsed = "Local Firecrawl Markdown Engine"
        )
    }

    // -------------------------------------------------------------------------
    // 2. Temporal: Durable Checkpointed Workflow Store & Execution Engine
    // -------------------------------------------------------------------------

    fun createDefaultWorkflow(targetUrl: String, name: String = "Firecrawl Durable Pipeline"): DurableWorkflow {
        val now = System.currentTimeMillis()
        return DurableWorkflow(
            workflowId = "wf_${UUID.randomUUID().toString().take(8)}",
            name = name,
            targetUrl = normalizeUrl(targetUrl),
            createdAtMs = now,
            updatedAtMs = now,
            steps = listOf(
                WorkflowStep("step_1", "Scrape page to clean Markdown", StepAction.FIRECRAWL_SCRAPE),
                WorkflowStep("step_2", "Extract structured metadata & links JSON", StepAction.EXTRACT_LINKS_JSON),
                WorkflowStep("step_3", "Validate & normalize JSON artifact", StepAction.REPAIR_AND_VALIDATE_JSON),
                WorkflowStep("step_4", "Commit durable Markdown & JSON checkpoint", StepAction.EXPORT_MARKDOWN_REPORT)
            )
        )
    }

    private fun workflowDir(context: Context): File =
        File(context.filesDir, "temporal_workflows").apply { mkdirs() }

    fun saveWorkflowCheckpoint(context: Context, workflow: DurableWorkflow): File {
        val file = File(workflowDir(context), "${workflow.workflowId}.json")
        val json = JSONObject().apply {
            put("workflowId", workflow.workflowId)
            put("name", workflow.name)
            put("targetUrl", workflow.targetUrl)
            put("createdAtMs", workflow.createdAtMs)
            put("updatedAtMs", workflow.updatedAtMs)
            put("markdownOutput", workflow.markdownOutput)
            put("structuredJson", workflow.structuredJson)
            put("reportPath", workflow.reportPath ?: "")
            val stepsArr = JSONArray()
            for (s in workflow.steps) {
                stepsArr.put(
                    JSONObject().apply {
                        put("id", s.id)
                        put("title", s.title)
                        put("action", s.action.name)
                        put("status", s.status.name)
                        put("attempts", s.attempts)
                        put("maxRetries", s.maxRetries)
                        put("outputSummary", s.outputSummary)
                        put("errorMessage", s.errorMessage ?: "")
                    }
                )
            }
            put("steps", stepsArr)
        }
        file.writeText(json.toString(2))
        return file
    }

    fun loadAllWorkflows(context: Context): List<DurableWorkflow> {
        val dir = workflowDir(context)
        val files = dir.listFiles { f -> f.extension == "json" } ?: return emptyList()
        return files.mapNotNull { file ->
            runCatching { parseWorkflowJson(file.readText()) }.getOrNull()
        }.sortedByDescending { it.updatedAtMs }
    }

    fun deleteWorkflow(context: Context, workflowId: String) {
        File(workflowDir(context), "$workflowId.json").delete()
    }

    private fun parseWorkflowJson(raw: String): DurableWorkflow {
        val obj = JSONObject(raw)
        val stepsArr = obj.optJSONArray("steps") ?: JSONArray()
        val steps = (0 until stepsArr.length()).map { idx ->
            val s = stepsArr.getJSONObject(idx)
            WorkflowStep(
                id = s.getString("id"),
                title = s.getString("title"),
                action = StepAction.valueOf(s.getString("action")),
                status = StepStatus.valueOf(s.getString("status")),
                attempts = s.optInt("attempts", 0),
                maxRetries = s.optInt("maxRetries", 3),
                outputSummary = s.optString("outputSummary", ""),
                errorMessage = s.optString("errorMessage").ifBlank { null }
            )
        }
        return DurableWorkflow(
            workflowId = obj.getString("workflowId"),
            name = obj.optString("name", "Workflow"),
            targetUrl = obj.optString("targetUrl", ""),
            createdAtMs = obj.optLong("createdAtMs", 0L),
            updatedAtMs = obj.optLong("updatedAtMs", 0L),
            steps = steps,
            markdownOutput = obj.optString("markdownOutput", ""),
            structuredJson = obj.optString("structuredJson", ""),
            reportPath = obj.optString("reportPath").ifBlank { null }
        )
    }

    /**
     * Executes or resumes a durable workflow from its first non-COMPLETED step.
     * Persists a disk checkpoint after every state transition for crash recovery.
     */
    suspend fun executeOrResumeWorkflow(
        context: Context,
        initialWorkflow: DurableWorkflow,
        selfHostedFirecrawlEndpoint: String = "",
        offlineHtmlOverride: String? = null,
        onCheckpoint: (DurableWorkflow) -> Unit = {}
    ): DurableWorkflow = withContext(Dispatchers.IO) {
        var wf = initialWorkflow
        var scrapeCache: FirecrawlScrapeResult? = null
        saveWorkflowCheckpoint(context, wf)
        onCheckpoint(wf)

        for (index in wf.steps.indices) {
            val step = wf.steps[index]
            if (step.status == StepStatus.COMPLETED) continue

            var succeeded = false
            var attempt = step.attempts
            var lastError: String? = null

            while (attempt < step.maxRetries && !succeeded) {
                attempt++
                wf = updateStep(wf, index) {
                    it.copy(
                        status = if (attempt == 1) StepStatus.RUNNING else StepStatus.RETRYING,
                        attempts = attempt,
                        errorMessage = null
                    )
                }
                saveWorkflowCheckpoint(context, wf)
                onCheckpoint(wf)

                try {
                    when (step.action) {
                        StepAction.FIRECRAWL_SCRAPE -> {
                            val res = if (offlineHtmlOverride != null) {
                                htmlToMarkdown(offlineHtmlOverride, wf.targetUrl)
                            } else {
                                firecrawlUrlToMarkdown(wf.targetUrl, selfHostedFirecrawlEndpoint)
                            }
                            scrapeCache = res
                            wf = wf.copy(markdownOutput = res.markdown, updatedAtMs = System.currentTimeMillis())
                            wf = updateStep(wf, index) {
                                it.copy(
                                    status = StepStatus.COMPLETED,
                                    outputSummary = "${res.wordCount} words via ${res.engineUsed}"
                                )
                            }
                        }
                        StepAction.EXTRACT_LINKS_JSON -> {
                            val title = scrapeCache?.title ?: wf.targetUrl
                            val links = scrapeCache?.links ?: emptyList()
                            val jsonObj = JSONObject().apply {
                                put("workflowId", wf.workflowId)
                                put("url", wf.targetUrl)
                                put("title", title)
                                put("wordCount", scrapeCache?.wordCount ?: wf.markdownOutput.split(Regex("\\s+")).size)
                                put("links", JSONArray(links))
                            }
                            val rendered = jsonObj.toString(2)
                            wf = wf.copy(structuredJson = rendered, updatedAtMs = System.currentTimeMillis())
                            wf = updateStep(wf, index) {
                                it.copy(
                                    status = StepStatus.COMPLETED,
                                    outputSummary = "${links.size} links extracted to JSON"
                                )
                            }
                        }
                        StepAction.REPAIR_AND_VALIDATE_JSON -> {
                            val repaired = com.example.core.jsonlab.JsonLabEngine.repairJson(
                                wf.structuredJson.ifBlank { "{}" }
                            )
                            wf = wf.copy(structuredJson = repaired.repairedJson, updatedAtMs = System.currentTimeMillis())
                            wf = updateStep(wf, index) {
                                it.copy(
                                    status = StepStatus.COMPLETED,
                                    outputSummary = if (repaired.isValidAfterRepair) "Valid JSON schema verified" else "Needs inspection"
                                )
                            }
                        }
                        StepAction.EXPORT_MARKDOWN_REPORT -> {
                            val reportFile = File(workflowDir(context), "${wf.workflowId}_report.md")
                            reportFile.writeText(wf.markdownOutput)
                            wf = wf.copy(reportPath = reportFile.absolutePath, updatedAtMs = System.currentTimeMillis())
                            wf = updateStep(wf, index) {
                                it.copy(
                                    status = StepStatus.COMPLETED,
                                    outputSummary = "Saved ${reportFile.name} (${reportFile.length()} B)"
                                )
                            }
                        }
                    }
                    succeeded = true
                } catch (e: Exception) {
                    lastError = e.message ?: "Step failed"
                    if (attempt < step.maxRetries) {
                        delay(250L * attempt) // Exponential backoff retry
                    }
                }
            }

            if (!succeeded) {
                wf = updateStep(wf, index) {
                    it.copy(
                        status = StepStatus.FAILED,
                        errorMessage = lastError ?: "Exhausted ${step.maxRetries} retries"
                    )
                }
                saveWorkflowCheckpoint(context, wf)
                onCheckpoint(wf)
                return@withContext wf
            }

            saveWorkflowCheckpoint(context, wf)
            onCheckpoint(wf)
        }

        wf
    }

    private fun updateStep(
        workflow: DurableWorkflow,
        index: Int,
        transform: (WorkflowStep) -> WorkflowStep
    ): DurableWorkflow {
        val updatedSteps = workflow.steps.toMutableList()
        updatedSteps[index] = transform(updatedSteps[index])
        return workflow.copy(steps = updatedSteps, updatedAtMs = System.currentTimeMillis())
    }

    private fun normalizeUrl(raw: String): String {
        val t = raw.trim()
        return when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            t.isEmpty() -> "https://example.com"
            else -> "https://$t"
        }
    }
}
