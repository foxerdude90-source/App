package com.example.core.jsonlab

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.atomic.AtomicInteger

/**
 * Internal self-healing JSON parser used silently across Clipper workflows
 * (yt-dlp metadata, HuggingFace API responses, web-crawl checkpoints, local assistant state).
 *
 * Whenever a workflow encounters malformed, truncated, single-quoted, commented, or
 * markdown-fenced JSON, this engine repairs it automatically so pipelines never crash.
 */
object JsonAutoRepair {

    private val repairCount = AtomicInteger(0)

    val totalRepairsApplied: Int
        get() = repairCount.get()

    /**
     * Parses a [JSONObject], transparently running [JsonLabEngine.repairJson] if standard parsing fails.
     */
    fun parseObjectSafe(raw: String?): JSONObject? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim().removePrefix("\uFEFF")
        try {
            return JSONObject(trimmed)
        } catch (_: Throwable) {
            // Fall through to deterministic self-healing repair
        }
        val repaired = runCatching { JsonLabEngine.repairJson(trimmed) }.getOrNull() ?: return null
        if (!repaired.isValidAfterRepair) return null
        return runCatching {
            val value = JSONTokener(repaired.repairedJson).nextValue()
            if (value is JSONObject) {
                repairCount.incrementAndGet()
                value
            } else {
                null
            }
        }.getOrNull()
    }

    /**
     * Parses a [JSONArray], transparently running [JsonLabEngine.repairJson] if standard parsing fails.
     */
    fun parseArraySafe(raw: String?): JSONArray? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim().removePrefix("\uFEFF")
        try {
            return JSONArray(trimmed)
        } catch (_: Throwable) {
            // Fall through to deterministic self-healing repair
        }
        val repaired = runCatching { JsonLabEngine.repairJson(trimmed) }.getOrNull() ?: return null
        if (!repaired.isValidAfterRepair) return null
        return runCatching {
            val value = JSONTokener(repaired.repairedJson).nextValue()
            if (value is JSONArray) {
                repairCount.incrementAndGet()
                value
            } else {
                null
            }
        }.getOrNull()
    }

    /**
     * Repairs arbitrary JSON text and returns valid formatted JSON (or null if unrecoverable).
     */
    fun repairIfBroken(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim().removePrefix("\uFEFF")
        val alreadyValid = runCatching {
            val v = JSONTokener(trimmed).nextValue()
            v is JSONObject || v is JSONArray
        }.getOrDefault(false)
        if (alreadyValid) return trimmed

        val repaired = runCatching { JsonLabEngine.repairJson(trimmed) }.getOrNull() ?: return null
        if (repaired.isValidAfterRepair) {
            repairCount.incrementAndGet()
            return repaired.repairedJson
        }
        return null
    }
}
