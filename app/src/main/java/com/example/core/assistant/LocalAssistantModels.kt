package com.example.core.assistant

import java.util.UUID

enum class AssistantActionType(val label: String) {
    CREATE_NOTE("Create Local Note"),
    AUTO_TAG_NOTES("Auto-Organize & Tag Notes"),
    SUMMARIZE_DOCUMENT("Save Document Summary as Note"),
    EXPORT_NOTES_REPORT("Export Organized Notes Report"),
    CLEAR_CHAT("Clear Conversation History"),
}

enum class ActionApprovalStatus {
    PENDING,
    APPROVED,
    REJECTED,
}

data class PendingAssistantAction(
    val id: String = UUID.randomUUID().toString(),
    val type: AssistantActionType,
    val title: String,
    val description: String,
    val payloadTitle: String = "",
    val payloadBody: String = "",
    val payloadTags: List<String> = emptyList(),
    val status: ActionApprovalStatus = ActionApprovalStatus.PENDING,
)

data class AssistantNote(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val body: String,
    val tags: List<String> = emptyList(),
    val pinned: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

data class IndexedLocalDocument(
    val id: String = UUID.randomUUID().toString(),
    val displayName: String,
    val uriString: String,
    val mimeType: String,
    val sizeBytes: Long,
    val extractedText: String,
    val wordCount: Int,
    val addedAtMs: Long = System.currentTimeMillis(),
)

data class ConnectedDeviceFolder(
    val uriString: String,
    val displayName: String,
    val canWrite: Boolean = false,
)

data class DeviceFolderEntry(
    val uriString: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val mimeType: String,
    val lastModifiedMs: Long,
)

data class DocumentSummaryResult(
    val documentName: String,
    val bulletPoints: List<String>,
    val keywords: List<String>,
    val originalWordCount: Int,
    val summaryWordCount: Int,
    val estimatedReadSeconds: Int,
)

data class FileSearchMatch(
    val sourceId: String,
    val sourceTitle: String,
    val isNote: Boolean,
    val score: Double,
    val snippet: String,
    val matchCount: Int,
)

data class MathEvalResult(
    val expression: String,
    val formattedValue: String,
    val numericValue: Double,
    val detail: String,
)

data class AssistantMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val engineTag: String = "Deterministic Local",
    val timestampMs: Long = System.currentTimeMillis(),
    val proposedAction: PendingAssistantAction? = null,
    val searchMatches: List<FileSearchMatch> = emptyList(),
)

enum class LocalLlmBackend(val label: String, val defaultEndpoint: String) {
    DETERMINISTIC_ONLY("Deterministic Offline (Zero-Hallucination)", ""),
    OLLAMA_LOCAL("Ollama Local Server (127.0.0.1:11434)", "http://127.0.0.1:11434"),
    LLAMA_CPP_LOCAL("llama.cpp / GGUF Server (127.0.0.1:8080)", "http://127.0.0.1:8080"),
    VLLM_LOCAL("vLLM High-Throughput Server (127.0.0.1:8000)", "http://127.0.0.1:8000"),
}

data class OpenClawTaskStep(
    val index: Int,
    val title: String,
    val toolName: String,
    val completed: Boolean = false,
    val output: String = "",
)

data class LocalLlmConfig(
    val backend: LocalLlmBackend = LocalLlmBackend.DETERMINISTIC_ONLY,
    val endpointUrl: String = "http://127.0.0.1:11434",
    val selectedModel: String = "qwen2.5:3b",
    val discoveredModels: List<String> = listOf("qwen2.5:3b", "llama3.2:3b", "phi3.5:mini", "gemma2:2b", "Qwen/Qwen2.5-3B-Instruct"),
    val isReachable: Boolean = false,
    val statusDetail: String = "100% on-device deterministic mode active. No cloud calls.",
)

