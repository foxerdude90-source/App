package com.example.core.deeplink

import android.content.Intent
import android.net.Uri
import java.util.Locale

data class AppLinkPayload(
    val sourceUri: String,
    val prefillUrl: String? = null,
    val receivedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Validates and parses incoming Android App Links (`https://videodownloader.docscraftpro.online`)
 * and Chrome intent:// custom scheme links (`clipper://open`).
 *
 * Strictly allow-lists only our verified subdomain and custom scheme and sanitizes any optional
 * `?url=` query parameter to safe `http://` / `https://` targets.
 */
object AppLinkParser {

    const val VERIFIED_WEB_HOST = "videodownloader.docscraftpro.online"
    const val CUSTOM_SCHEME = "clipper"
    private const val MAX_URL_LENGTH = 2048

    fun parse(intent: Intent?): AppLinkPayload? {
        if (intent == null) return null
        if (intent.action != Intent.ACTION_VIEW) return null
        return parseUri(intent.data)
    }

    fun parseUri(uri: Uri?): AppLinkPayload? {
        if (uri == null) return null
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
        val host = uri.host?.lowercase(Locale.US).orEmpty()

        val isVerifiedWebLink = (scheme == "https" || scheme == "http") && host == VERIFIED_WEB_HOST
        val isCustomSchemeLink = scheme == CUSTOM_SCHEME && (host.isEmpty() || host == "open")
        if (!isVerifiedWebLink && !isCustomSchemeLink) {
            return null
        }

        val rawUrlParam = runCatching { uri.getQueryParameter("url") }.getOrNull()
        val safePrefill = sanitizeSafeHttpUrl(rawUrlParam)

        return AppLinkPayload(
            sourceUri = uri.toString(),
            prefillUrl = safePrefill,
        )
    }

    fun sanitizeSafeHttpUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > MAX_URL_LENGTH) return null
        if (trimmed.any { it.code < 0x20 || it.code == 0x7F }) return null
        val parsed = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase(Locale.US) ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = parsed.host?.trim().orEmpty()
        if (host.isEmpty() || !host.contains('.')) return null
        return trimmed
    }
}
