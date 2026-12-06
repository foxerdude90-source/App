package com.example.core.llm

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.core.automation.AutoStepCrawlerEngine
import com.example.core.automation.DomObservation
import com.example.core.automation.KeywordWeightRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

data class OllamaInstalledModel(
    val name: String,
    val sizeBytes: Long = 0L,
)

data class OllamaServerStatus(
    val isOnline: Boolean,
    val endpoint: String,
    val models: List<OllamaInstalledModel> = emptyList(),
    val message: String = "",
)

data class OllamaPullProgress(
    val model: String,
    val status: String,
    val completedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val isDone: Boolean = false,
    val error: String? = null,
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (completedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class OllamaCrawlerDecision(
    val action: String, // "click" | "scroll" | "wait" | "unlock"
    val candidateIndex: Int? = null,
    val reason: String = "",
)

/**
 * Shared local-only Ollama REST API client (`127.0.0.1:11434` or user's LAN Ollama host).
 *
 * - Strictly restricts connections to loopback (`127.0.0.1`, `localhost`, `10.0.2.2`) or
 *   private LAN subnets (`192.168.*`, `10.*`, `172.16-31.*`) so private data never leaves
 *   the user's local network.
 * - Supports server health probing (`GET /api/tags`), real streaming model downloads
 *   (`POST /api/pull`), Termux launch helper for on-device Ollama, and structured JSON
 *   target-selection inference (`POST /api/generate`) for the Auto-Step Crawler.
 */
object LocalOllamaClient {

    const val DEFAULT_ENDPOINT = "http://127.0.0.1:11434"
    const val TERMUX_START_COMMAND = "pkg update -y && pkg install ollama -y && OLLAMA_HOST=127.0.0.1:11434 ollama serve"

    val recommendedLightweightModels: List<Pair<String, String>> = listOf(
        "qwen2.5:0.5b" to "Qwen 2.5 0.5B (~397 MB • Ultra-fast)",
        "llama3.2:1b" to "Llama 3.2 1B (~1.3 GB • Fast)",
        "qwen2.5:1.5b" to "Qwen 2.5 1.5B (~986 MB • Smart)",
        "gemma2:2b" to "Gemma 2 2B (~1.6 GB • Accurate)",
        "phi3:mini" to "Phi-3 Mini (~2.2 GB • Reasoning)",
    )

    private val quickClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private val pullClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS) // streaming model download
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun isAllowedLocalEndpoint(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        val parsed = runCatching { URI(trimmed) }.getOrNull() ?: return false
        if (parsed.scheme !in setOf("http", "https")) return false
        val host = parsed.host?.lowercase(Locale.US) ?: return false
        return host == "localhost" ||
            host == "127.0.0.1" ||
            host == "10.0.2.2" ||
            host.startsWith("192.168.") ||
            host.startsWith("10.") ||
            Regex("^172\\.(1[6-9]|2\\d|3[0-1])\\.").containsMatchIn(host)
    }

    /**
     * Launches Termux if installed on the device so the user can start `ollama serve` locally,
     * or returns clear setup guidance + clipboard command when Termux is not installed.
     */
    fun launchLocalOllamaHostApp(context: Context): Pair<Boolean, String> {
        val pm = context.packageManager
        val termuxIntent = pm.getLaunchIntentForPackage("com.termux")
        if (termuxIntent != null) {
            return runCatching {
                termuxIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(termuxIntent)
                true to "Opened Termux — paste the copied command to run `ollama serve` on 127.0.0.1:11434, then tap Check Server."
            }.getOrElse {
                false to "Could not open Termux automatically. Open Termux and run: $TERMUX_START_COMMAND"
            }
        }
        return false to "Termux is not installed yet. Install Termux (F-Droid) or run Ollama on your LAN PC, then run: $TERMUX_START_COMMAND"
    }

    fun openTermuxDownloadPage(context: Context) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/com.termux/"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    suspend fun checkServer(endpoint: String): OllamaServerStatus = withContext(Dispatchers.IO) {
        val base = endpoint.trim().trimEnd('/')
        if (!isAllowedLocalEndpoint(base)) {
            return@withContext OllamaServerStatus(
                isOnline = false,
                endpoint = base,
                message = "Blocked: Only local loopback (127.0.0.1/localhost) or LAN IPs are allowed.",
            )
        }
        runCatching {
            val req = Request.Builder().url("$base/api/tags").get().build()
            quickClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@use OllamaServerStatus(
                        isOnline = false,
                        endpoint = base,
                        message = "Ollama responded HTTP ${resp.code} at $base.",
                    )
                }
                val body = resp.body?.string().orEmpty()
                val models = parseTagsModels(body)
                OllamaServerStatus(
                    isOnline = true,
                    endpoint = base,
                    models = models,
                    message = if (models.isEmpty()) {
                        "Ollama Online at $base • No models downloaded yet — pull a small model below."
                    } else {
                        "Ollama Online at $base • ${models.size} local model(s) ready."
                    },
                )
            }
        }.getOrElse {
            OllamaServerStatus(
                isOnline = false,
                endpoint = base,
                message = "Ollama server not running at $base. Tap Start Server (Termux) or run `ollama serve` on localhost/LAN.",
            )
        }
    }

    fun parseTagsModels(jsonBody: String): List<OllamaInstalledModel> {
        return runCatching {
            val root = JSONObject(jsonBody)
            val arr = root.optJSONArray("models") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val name = item.optString("name").ifBlank { item.optString("model") }
                    if (name.isNotBlank()) {
                        add(OllamaInstalledModel(name = name, sizeBytes = item.optLong("size", 0L)))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Streams a real `POST /api/pull` model download from the user's local Ollama server.
     */
    suspend fun pullModel(
        endpoint: String,
        modelName: String,
        onProgress: (OllamaPullProgress) -> Unit,
    ): OllamaPullProgress = withContext(Dispatchers.IO) {
        val base = endpoint.trim().trimEnd('/')
        val cleanModel = modelName.trim()
        if (!isAllowedLocalEndpoint(base)) {
            val err = OllamaPullProgress(cleanModel, "Blocked", isDone = true, error = "Only local loopback/LAN endpoints allowed.")
            onProgress(err)
            return@withContext err
        }
        if (cleanModel.isBlank()) {
            val err = OllamaPullProgress("", "Invalid model", isDone = true, error = "Enter a model name like qwen2.5:0.5b.")
            onProgress(err)
            return@withContext err
        }

        val payload = JSONObject().apply {
            put("name", cleanModel)
            put("stream", true)
        }
        val media = "application/json; charset=utf-8".toMediaType()
        val req = Request.Builder()
            .url("$base/api/pull")
            .post(payload.toString().toRequestBody(media))
            .build()

        return@withContext runCatching {
            pullClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val fail = OllamaPullProgress(
                        model = cleanModel,
                        status = "Pull failed (HTTP ${resp.code})",
                        isDone = true,
                        error = "Server returned HTTP ${resp.code}",
                    )
                    onProgress(fail)
                    return@use fail
                }
                val stream = resp.body?.byteStream()
                    ?: return@use OllamaPullProgress(cleanModel, "Empty response", isDone = true, error = "No stream body")

                var lastProgress = OllamaPullProgress(cleanModel, "Starting pull...")
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    var line = reader.readLine()
                    while (line != null) {
                        if (line.isNotBlank()) {
                            runCatching {
                                val obj = JSONObject(line)
                                val errText = obj.optString("error").takeIf { it.isNotBlank() }
                                val st = obj.optString("status", "Downloading...")
                                val completed = obj.optLong("completed", lastProgress.completedBytes)
                                val total = obj.optLong("total", lastProgress.totalBytes)
                                val done = st.equals("success", ignoreCase = true) || errText != null
                                lastProgress = OllamaPullProgress(
                                    model = cleanModel,
                                    status = errText ?: st,
                                    completedBytes = completed,
                                    totalBytes = total,
                                    isDone = done,
                                    error = errText,
                                )
                                onProgress(lastProgress)
                            }
                        }
                        line = reader.readLine()
                    }
                }
                if (!lastProgress.isDone && lastProgress.error == null) {
                    lastProgress = lastProgress.copy(status = "Model ready", isDone = true)
                    onProgress(lastProgress)
                }
                lastProgress
            }
        }.getOrElse { e ->
            val fail = OllamaPullProgress(
                model = cleanModel,
                status = "Server unreachable",
                isDone = true,
                error = e.message ?: "Could not connect to local Ollama server at $base",
            )
            onProgress(fail)
            fail
        }
    }

    /**
     * Asks the user's local Ollama model to choose the exact next button/action on a tricky
     * multi-step ad-wall page using compact structured JSON output.
     */
    suspend fun decideCrawlerActionWithOllama(
        endpoint: String,
        model: String,
        observation: DomObservation,
        customWeights: List<KeywordWeightRule>,
        clickHistory: Map<String, Int>,
    ): OllamaCrawlerDecision? = withContext(Dispatchers.IO) {
        val base = endpoint.trim().trimEnd('/')
        if (!isAllowedLocalEndpoint(base) || model.isBlank()) return@withContext null

        val eligible = observation.candidates
            .filter { it.isVisible && !it.isDisabled && !it.isInAdContainer && !it.isBlockedAdHost }
            .filter { (clickHistory[it.fingerprint] ?: 0) < 2 }
            .take(25)

        if (eligible.isEmpty()) return@withContext null

        val candidatesSummary = eligible.joinToString("\n") { c ->
            val hostTag = if (c.isExternalHost) "ext" else "same"
            val submitTag = if (c.isFormSubmit) "submit" else c.tag
            "[idx=${c.index}] ($submitTag,$hostTag) label=\"${c.label.take(60)}\" href=\"${c.href.take(70)}\""
        }

        val weightSummary = if (customWeights.isNotEmpty()) {
            customWeights.joinToString(", ") { "\"${it.keyword}\":${if (it.weight >= 0) "+" else ""}${it.weight}" }
        } else {
            "none"
        }

        val prompt = """
            You are an autonomous web-page step navigator. Pick the SINGLE real progression, verification, unlock, or final download button to advance past multi-step ad walls while ignoring fake ad banners, login/cookie links, and social share buttons.
            URL: ${observation.currentUrl}
            Title: ${observation.pageTitle}
            Step badge: ${observation.stepBadgeText.ifBlank { "none" }}
            User keyword weights: $weightSummary
            Page text excerpt: ${observation.visibleBodySample.take(360)}
            Clickable elements:
            $candidatesSummary

            Respond ONLY as compact JSON with keys:
            {"action":"click"|"scroll"|"wait"|"unlock","candidateIndex":<int or null>,"reason":"<short 8-word reason>"}
        """.trimIndent()

        runCatching {
            val payload = JSONObject().apply {
                put("model", model)
                put("prompt", prompt)
                put("format", "json")
                put("stream", false)
                put("options", JSONObject().put("temperature", 0.1).put("num_predict", 96))
            }
            val media = "application/json; charset=utf-8".toMediaType()
            val req = Request.Builder()
                .url("$base/api/generate")
                .post(payload.toString().toRequestBody(media))
                .build()
            quickClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                val responseField = JSONObject(body).optString("response")
                parseOllamaCrawlerDecision(responseField)
            }
        }.getOrNull()
    }

    fun parseOllamaCrawlerDecision(rawJson: String): OllamaCrawlerDecision? {
        val cleaned = rawJson.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching {
            val obj = JSONObject(cleaned.substring(start, end + 1))
            val action = obj.optString("action").lowercase(Locale.US).trim()
            if (action !in setOf("click", "scroll", "wait", "unlock")) return null
            val idx = if (obj.has("candidateIndex") && !obj.isNull("candidateIndex")) {
                obj.optInt("candidateIndex", -1).takeIf { it >= 0 }
            } else {
                null
            }
            val reason = obj.optString("reason", "Local Ollama decision").take(120)
            OllamaCrawlerDecision(action = action, candidateIndex = idx, reason = reason)
        }.getOrNull()
    }
}
