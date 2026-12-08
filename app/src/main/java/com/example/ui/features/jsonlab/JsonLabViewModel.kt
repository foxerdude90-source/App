package com.example.ui.features.jsonlab

import androidx.lifecycle.ViewModel
import com.example.core.jsonlab.JsonLabEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class JsonLabMode(val label: String) {
    REPAIR("json_repair"),
    JQ("jq Query"),
    GRON("gron / ungron"),
    BENCHMARK("simdjson / orjson"),
}

data class JsonLabUiState(
    val activeMode: JsonLabMode = JsonLabMode.REPAIR,
    val jsonInput: String = SAMPLE_BROKEN_JSON,
    val jqExpression: String = ".items[] | select(.active == true) | .name",
    val gronFilter: String = "",
    val outputText: String = "",
    val fixesApplied: List<String> = emptyList(),
    val isValidJson: Boolean? = null,
    val benchmark: JsonLabEngine.FastParseBenchmark? = null,
    val statusBanner: String? = null,
) {
    companion object {
        val SAMPLE_BROKEN_JSON: String = """
            ```json
            {
              // LLM truncated response example
              project: 'Clipper',
              active: True,
              items: [
                { id: 1, name: 'BEN3 Video Matting', active: True, },
                { id: 2, name: 'Demucs 4-Stem', active: True },
                { id: 3, name: 'Legacy Codec', active: False, }
              ],
              notes: None,
            ```
        """.trimIndent()
    }
}

class JsonLabViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(JsonLabUiState())
    val uiState: StateFlow<JsonLabUiState> = _uiState.asStateFlow()

    fun selectMode(mode: JsonLabMode) {
        _uiState.update { it.copy(activeMode = mode, statusBanner = null) }
    }

    fun updateJsonInput(text: String) {
        _uiState.update { it.copy(jsonInput = text) }
    }

    fun updateJqExpression(expr: String) {
        _uiState.update { it.copy(jqExpression = expr) }
    }

    fun updateGronFilter(filter: String) {
        _uiState.update { it.copy(gronFilter = filter) }
    }

    fun runRepair(applyToInput: Boolean = true) {
        val raw = _uiState.value.jsonInput
        val result = JsonLabEngine.repairJson(raw)
        _uiState.update {
            it.copy(
                jsonInput = if (applyToInput && result.isValidAfterRepair) result.repairedJson else it.jsonInput,
                outputText = result.repairedJson,
                fixesApplied = result.fixesApplied,
                isValidJson = result.isValidAfterRepair,
                statusBanner = if (result.isValidAfterRepair) {
                    "Repaired cleanly (${result.fixesApplied.size} fix${if (result.fixesApplied.size == 1) "" else "es"})."
                } else {
                    "Partial repair completed — check syntax near output end."
                }
            )
        }
    }

    fun runJqQuery() {
        val current = _uiState.value
        val candidate = runCatching {
            val repaired = JsonLabEngine.repairJson(current.jsonInput)
            if (repaired.isValidAfterRepair) repaired.repairedJson else current.jsonInput
        }.getOrDefault(current.jsonInput)

        val result = JsonLabEngine.evaluateJq(candidate, current.jqExpression)
        _uiState.update {
            it.copy(
                outputText = result.error ?: result.output,
                statusBanner = result.error ?: "jq matched ${result.matchedCount} result(s)."
            )
        }
    }

    fun runGronFlatten() {
        val current = _uiState.value
        val source = JsonLabEngine.repairJson(current.jsonInput).let {
            if (it.isValidAfterRepair) it.repairedJson else current.jsonInput
        }
        runCatching { JsonLabEngine.toGron(source, current.gronFilter) }
            .onSuccess { res ->
                _uiState.update {
                    it.copy(
                        outputText = res.lines.joinToString("\n"),
                        statusBanner = "gron flattened ${res.lines.size}/${res.totalPaths} greppable paths."
                    )
                }
            }
            .onFailure { err ->
                _uiState.update { it.copy(statusBanner = "gron error: ${err.message}") }
            }
    }

    fun runUngronReconstruct() {
        val source = _uiState.value.outputText.ifBlank { _uiState.value.jsonInput }
        runCatching { JsonLabEngine.fromGron(source) }
            .onSuccess { rebuilt ->
                _uiState.update {
                    it.copy(
                        outputText = rebuilt,
                        jsonInput = rebuilt,
                        statusBanner = "gron --ungron reconstructed valid JSON."
                    )
                }
            }
            .onFailure { err ->
                _uiState.update { it.copy(statusBanner = "ungron error: ${err.message}") }
            }
    }

    fun runFastParseBenchmark() {
        val current = _uiState.value
        val bench = JsonLabEngine.benchmarkFastParse(current.jsonInput)
        _uiState.update {
            it.copy(
                benchmark = bench,
                outputText = JsonLabEngine.buildSimdJsonOrjsonSnippet(),
                statusBanner = String.format(
                    java.util.Locale.US,
                    "Scanned %d bytes (%d tokens, depth %d) in %.1f µs — %.1f MB/s",
                    bench.byteSize,
                    bench.structuralTokens,
                    bench.maxDepth,
                    bench.parseTimeMicros,
                    bench.throughputMbPerSec
                )
            )
        }
    }
}
