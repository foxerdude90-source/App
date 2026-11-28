package com.example.core.ads

import android.content.SharedPreferences
import java.net.URI
import java.util.Locale

/**
 * Pure state machine tracking unique downloaded social-media video URLs per cycle.
 *
 * Behavior:
 * - Every 2 distinct video URLs downloaded, the next distinct URL download triggers a
 *   Rewarded Ad gate before starting.
 * - Re-downloading the exact same video URL (even with different UTM/share query parameters)
 *   does not double-count against the user's 2-video allowance.
 * - Once the user completes the Rewarded Ad, the cycle resets to 0 and unlocks the next 2
 *   distinct video downloads.
 */
class DownloadAdGateTracker(
    private val maxFreeDistinctDownloads: Int = AdMobConfig.DOWNLOADS_PER_REWARDED_AD,
    private val persistLoad: (() -> Set<String>)? = null,
    private val persistSave: ((Set<String>) -> Unit)? = null,
) {
    private val lock = Any()
    private val downloadedUrlsInCycle: LinkedHashSet<String> = LinkedHashSet<String>().apply {
        persistLoad?.invoke()?.let { addAll(it) }
    }

    /**
     * Returns true if the user has already used [maxFreeDistinctDownloads] distinct URLs in the
     * current cycle and [rawUrl] represents a new distinct video URL.
     */
    fun requiresRewardedAdFor(rawUrl: String): Boolean = synchronized(lock) {
        val normalized = normalizeMediaUrl(rawUrl)
        if (normalized.isEmpty()) return false
        if (normalized in downloadedUrlsInCycle) return false
        downloadedUrlsInCycle.size >= maxFreeDistinctDownloads
    }

    /**
     * Returns true if the current cycle has reached [maxFreeDistinctDownloads] distinct URLs.
     */
    fun isCycleFull(): Boolean = synchronized(lock) {
        downloadedUrlsInCycle.size >= maxFreeDistinctDownloads
    }

    /**
     * Current count of distinct URLs downloaded in the active cycle.
     */
    fun distinctDownloadsInCurrentCycle(): Int = synchronized(lock) {
        downloadedUrlsInCycle.size
    }

    /**
     * Records a distinct media URL download in the active cycle.
     */
    fun recordDistinctDownload(rawUrl: String) = synchronized(lock) {
        val normalized = normalizeMediaUrl(rawUrl)
        if (normalized.isNotEmpty() && downloadedUrlsInCycle.add(normalized)) {
            persistLocked()
        }
    }

    /**
     * Called after the user earns the reward from a Rewarded Ad. Resets the active cycle so the
     * next [maxFreeDistinctDownloads] distinct downloads proceed seamlessly.
     */
    fun onRewardedAdCompleted() = synchronized(lock) {
        downloadedUrlsInCycle.clear()
        persistLocked()
    }

    private fun persistLocked() {
        persistSave?.invoke(downloadedUrlsInCycle.toSet())
    }

    companion object {
        private const val PREF_KEY_CYCLE_URLS = "dl_cycle_distinct_urls_v1"

        private val TRACKING_QUERY_PARAMS = setOf(
            "igsh", "igshid", "si", "feature", "pp", "t", "s", "ref", "ref_src", "ref_url",
            "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
            "fbclid", "gclid", "is_from_webapp", "sender_device", "web_id", "_r", "_t",
        )

        fun fromPreferences(prefs: SharedPreferences): DownloadAdGateTracker {
            return DownloadAdGateTracker(
                maxFreeDistinctDownloads = AdMobConfig.DOWNLOADS_PER_REWARDED_AD,
                persistLoad = {
                    prefs.getStringSet(PREF_KEY_CYCLE_URLS, emptySet())?.toSet().orEmpty()
                },
                persistSave = { urls ->
                    prefs.edit().putStringSet(PREF_KEY_CYCLE_URLS, urls).apply()
                },
            )
        }

        /**
         * Canonicalizes a social/media URL so duplicate shares of the same video with different
         * tracking params (e.g. `?igsh=...` or `&si=...`) normalize to the same identity, while
         * distinct video IDs (`?v=abc` vs `?v=xyz`) remain distinct.
         */
        fun normalizeMediaUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return ""
            return runCatching {
                val uri = URI(trimmed)
                val host = (uri.host ?: "").lowercase(Locale.US).removePrefix("www.").removePrefix("m.")
                val path = (uri.path ?: "").trimEnd('/')
                val keptParams = (uri.rawQuery ?: "")
                    .split('&')
                    .mapNotNull { pair ->
                        if (pair.isBlank()) return@mapNotNull null
                        val key = pair.substringBefore('=').lowercase(Locale.US)
                        if (key in TRACKING_QUERY_PARAMS) null else pair
                    }
                    .sorted()
                    .joinToString("&")
                if (host.isEmpty() && path.isEmpty()) {
                    trimmed.lowercase(Locale.US)
                } else if (keptParams.isEmpty()) {
                    "$host$path"
                } else {
                    "$host$path?$keptParams"
                }
            }.getOrElse {
                trimmed.lowercase(Locale.US).trimEnd('/')
            }
        }
    }
}
