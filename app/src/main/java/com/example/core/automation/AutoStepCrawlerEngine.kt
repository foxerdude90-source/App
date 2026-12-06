package com.example.core.automation

import android.content.Context
import com.example.core.bypass.AdTrackerBlocklist
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Locale

/**
 * Pure, deterministic decision & verification engine for the Auto-Step Page Automation Crawler.
 *
 * Designed to automate multi-step ad walls, countdown gates, rant/scroll pages, verify-step chains,
 * and content lockers 100% locally on-device with zero external API keys:
 *  - Scores DOM buttons/links/forms while rejecting ad-banner decoys & honeypots.
 *  - Verifies genuine step progression (URL transitions, step counters, DOM mutations, revealed unlocks).
 *  - Detects countdown timers, CAPTCHA gates (for safe 1-tap user resume), direct downloads,
 *    unlocked codes/scripts/keys, and final off-locker destination URLs.
 */
object AutoStepCrawlerEngine {

    private val directFileExtensions = setOf(
        "mp4", "mkv", "webm", "mov", "avi", "m3u8",
        "mp3", "flac", "wav", "ogg", "m4a", "opus",
        "zip", "rar", "7z", "tar", "gz", "bz2", "xz",
        "apk", "xapk", "apks", "ipa", "exe", "msi", "dmg", "deb", "iso",
        "pdf", "epub", "cbz", "cbr", "docx", "xlsx", "pptx",
        "glb", "gltf", "obj", "fbx", "stl", "blend", "usdz",
        "lua", "py", "js", "json", "txt", "cfg", "ini",
    )

    private val knownDestinationFileHosts = setOf(
        "drive.google.com",
        "docs.google.com",
        "mediafire.com",
        "mega.nz",
        "mega.io",
        "gofile.io",
        "pixeldrain.com",
        "github.com",
        "raw.githubusercontent.com",
        "gist.github.com",
        "pastebin.com",
        "pastefy.app",
        "rentry.co",
        "controlc.com",
        "dropbox.com",
        "1fichier.com",
        "krakenfiles.com",
        "buzzheavier.com",
        "huggingface.co",
        "sourceforge.net",
        "archive.org",
        "t.me",
        "discord.gg",
        "youtube.com",
        "youtu.be",
        "tiktok.com",
        "instagram.com",
        "terabox.com",
        "1024terabox.com",
        "send.cm",
        "workupload.com",
        "uploadhaven.com",
        "qiwi.gg",
        "vikingfile.com",
        "filebin.net",
        "catbox.moe",
        "files.catbox.moe",
    )

    private val knownWallOrShortenerHostTokens = listOf(
        "linkvertise", "loot-link", "lootdest", "lootlabs", "work.ink", "boost.ink",
        "sub2unlock", "sub4unlock", "rekonise", "social-unlock", "lockr",
        "ouo.io", "ouo.press", "shrinkme", "shrinkearn", "exe.io", "fc.lc",
        "gplinks", "droplink", "mdiskshortner", "rocklinks", "vplink", "earnlinks",
        "adf.ly", "adfoc.us", "shorte.st", "bc.vc", "clk.sh", "cuty.io", "cutyion",
        "bit.ly", "tinyurl", "t.co", "rb.gy", "is.gd", "v.gd", "shorturl", "cutt.ly",
        "receb.net", "za.gl", "clicksfly", "try2link", "arolinks", "modijiurl",
        "linkrex", "shortox", "adrinolinks", "inshorturl", "tnshort", "linkpays",
        "direct-link.net", "file-link.net", "link-target.net", "link-hub.net",
    )

    private val tier1UnlockPhrases = listOf(
        "get link", "get your link", "unlock link", "unlock content", "unlock download",
        "generate link", "generate download", "direct download", "download file",
        "go to link", "go to destination", "proceed to target", "final link",
        "show code", "reveal code", "get key", "get script", "reveal link",
        "free access with ads", "free access", "open destination", "access content",
        "download now", "start download", "claim link",
    )

    private val tier2ProgressionPhrases = listOf(
        "click here to continue", "tap here to continue", "continue to", "continue",
        "verify you are human", "human verification", "i am not a robot", "i'm not a robot",
        "i am human", "i'm human", "tap to verify", "click to verify", "dual tap",
        "verify", "next step", "proceed to next", "proceed", "skip ad", "skip this ad",
        "go to download", "open link", "go to next", "click to proceed", "step ",
        "ready to continue", "link is ready", "almost ready", "create download link",
    )

    private val tier3GenericActionPhrases = listOf(
        "download", "next", "unlock", "submit", "confirm", "start", "open", "go", "access", "get",
    )

    private val decoyOrNavigationPhrases = listOf(
        "privacy policy", "terms of service", "terms and conditions", "cookie policy",
        "cookie settings", "manage cookies", "reject all", "sign in", "log in", "login",
        "sign up", "register", "create account", "forgot password", "contact us",
        "about us", "dmca", "report abuse", "advertise", "sponsored", "advertisement",
        "install app", "get the app", "open in app", "allow notifications", "push notification",
        "share on", "tweet", "facebook", "pinterest", "whatsapp", "reddit",
        "telegram channel", "join telegram", "join channel", "subscribe now",
        "casino", "bet now", "play now", "spin to win", "claim bonus", "adult",
        "home", "menu", "search", "categories", "blog", "faq", "help center",
        "upgrade to pro", "go premium", "buy premium", "remove ads", "vip access",
        "fast download (premium)", "high speed download (ad)",
    )

    private val wallPageTextMarkers = listOf(
        "please wait", "seconds remaining", "step 1", "step 2", "step 3", "step 4",
        "click here to continue", "human verification", "verify you are human",
        "link is almost ready", "generating link", "get link", "dual tap",
        "scroll down", "complete the steps", "unlock your link", "free access",
    )

    fun normalizeSafeHttpUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val withScheme = when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.contains("://") -> return null // Reject javascript:, file:, content:, intent:, data:
            else -> "https://$trimmed"
        }
        return runCatching {
            val uri = URI(withScheme)
            val scheme = uri.scheme?.lowercase(Locale.US)
            val host = uri.host?.lowercase(Locale.US)
            if ((scheme == "http" || scheme == "https") && !host.isNullOrBlank() && host.contains('.')) {
                withScheme
            } else {
                null
            }
        }.getOrNull()
    }

    fun isSafeHttpUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return false
        }
        return runCatching {
            val uri = URI(trimmed)
            !uri.host.isNullOrBlank() && uri.host.contains('.')
        }.getOrDefault(false)
    }

    fun isDirectDownloadUrl(url: String): Boolean {
        if (url.startsWith("magnet:?xt=", ignoreCase = true)) return true
        if (!isSafeHttpUrl(url)) return false
        if (AdTrackerBlocklist.isBlockedUrl(url)) return false
        val lower = url.lowercase(Locale.US)
        val path = runCatching { URI(url).path.orEmpty().lowercase(Locale.US) }.getOrDefault(lower)
        val ext = path.substringAfterLast('/', "").substringAfterLast('.', "")
        if (ext in directFileExtensions) return true
        if (lower.contains("download=1") || lower.contains("dl=1") || lower.contains("attachment=")) {
            return !isKnownWallOrShortenerHost(url)
        }
        return false
    }

    fun isKnownDestinationFileHost(url: String): Boolean {
        val host = AdTrackerBlocklist.extractHost(url) ?: return false
        return knownDestinationFileHosts.any { h -> host == h || host.endsWith(".$h") }
    }

    fun isKnownWallOrShortenerHost(url: String): Boolean {
        val host = AdTrackerBlocklist.extractHost(url) ?: return false
        if (knownWallOrShortenerHostTokens.any { token -> host.contains(token) }) return true
        val path = runCatching { URI(url).path.orEmpty().lowercase(Locale.US) }.getOrDefault("")
        return path.contains("lv-verify") ||
            path.contains("/verify") ||
            path.contains("/get-link") ||
            path.contains("/step-") ||
            path.contains("/safelink") ||
            path.contains("/adlink")
    }

    /**
     * Scores a clickable DOM element for how likely it is to be the REAL step-progression or
     * final-unlock button, while aggressively penalizing/rejecting ad decoys and honeypots.
     * Supports user-defined custom keyword weights (positive = boost/target, negative = avoid/block).
     */
    fun scoreCandidate(
        candidate: DomCandidateAction,
        currentUrl: String,
        clickHistory: Map<String, Int>,
        customWeights: List<KeywordWeightRule> = emptyList(),
    ): Int {
        if (!candidate.isVisible || candidate.isDisabled) return Int.MIN_VALUE
        if (candidate.isInAdContainer || candidate.isBlockedAdHost) return Int.MIN_VALUE
        if (candidate.rectArea in 1..220) return Int.MIN_VALUE // Tiny 1x1 or hidden honeypot pixel

        val priorClicks = clickHistory[candidate.fingerprint] ?: 0
        if (priorClicks >= 2) return Int.MIN_VALUE

        val label = candidate.label.trim().lowercase(Locale.US)
        val idClass = "${candidate.elementId} ${candidate.className}".lowercase(Locale.US)
        val href = candidate.href.trim()
        val combinedMeta = "$label $idClass ${href.lowercase(Locale.US)}"

        if (href.startsWith("javascript:void", ignoreCase = true) && label.isBlank()) {
            return Int.MIN_VALUE
        }
        if (href.isNotBlank() && AdTrackerBlocklist.isBlockedUrl(href)) {
            return Int.MIN_VALUE
        }
        if (label.isBlank() && !candidate.isFormSubmit) return Int.MIN_VALUE
        if (label.length > 90) return Int.MIN_VALUE // Whole paragraph, not a button CTA

        // Evaluate user-defined custom keyword weights first so explicit user overrides work reliably
        var customWeightDelta = 0
        var hasPositiveCustomMatch = false
        for (rule in customWeights) {
            val kw = rule.keyword.trim().lowercase(Locale.US)
            if (kw.isBlank()) continue
            if (label.contains(kw) || combinedMeta.contains(kw)) {
                customWeightDelta += rule.weight
                if (rule.weight > 0) hasPositiveCustomMatch = true
                if (rule.weight <= -100) return Int.MIN_VALUE // Explicit user block word
            }
        }

        // Reject obvious non-progression navigation / spam / cookie / ad-banner labels
        // (unless the user explicitly added a positive custom keyword weight matching it)
        if (!hasPositiveCustomMatch && decoyOrNavigationPhrases.any { label.contains(it) }) {
            return Int.MIN_VALUE
        }

        // Reject container IDs/classes that scream ad banner
        if (idClass.contains("adsense") ||
            idClass.contains("adsbygoogle") ||
            idClass.contains("popunder") ||
            idClass.contains("banner-ad") ||
            idClass.contains("sponsor")
        ) {
            return Int.MIN_VALUE
        }

        var score = customWeightDelta

        val matchedTier1 = tier1UnlockPhrases.firstOrNull { label.contains(it) }
        val matchedTier2 = tier2ProgressionPhrases.firstOrNull { label.contains(it) }
        val matchedTier3 = tier3GenericActionPhrases.firstOrNull { label == it || label.startsWith("$it ") || label.endsWith(" $it") }

        score += when {
            matchedTier1 != null -> 95
            matchedTier2 != null -> 75
            matchedTier3 != null -> 48
            candidate.isFormSubmit -> 58
            else -> 0
        }

        // Extra confidence from semantic button IDs/classes often used by real link-lockers
        if (idClass.contains("get-link") ||
            idClass.contains("getlink") ||
            idClass.contains("verify") ||
            idClass.contains("continue") ||
            idClass.contains("unlock") ||
            idClass.contains("btn-next") ||
            idClass.contains("next-step") ||
            idClass.contains("submit-btn") ||
            idClass.contains("download-btn") ||
            idClass.contains("btn-primary") ||
            idClass.contains("btn-success")
        ) {
            score += 24
        }

        if (candidate.isFormSubmit) {
            score += 24
        }

        val tagLower = candidate.tag.lowercase(Locale.US)
        if (tagLower == "button" || tagLower == "input") {
            score += 14
        }

        // Prominent in-viewport button size boost (helps catch modern styled CTA buttons)
        if (candidate.rectArea in 3000..120000 && candidate.viewportY in 40..820 && score > 0) {
            score += 12
        }

        val currentHost = AdTrackerBlocklist.extractHost(currentUrl).orEmpty()
        val hrefHost = if (href.isNotBlank()) AdTrackerBlocklist.extractHost(href).orEmpty() else ""

        if (href.isNotBlank()) {
            when {
                isDirectDownloadUrl(href) -> score += 45
                isKnownDestinationFileHost(href) -> score += 38
                hrefHost.isNotBlank() && hrefHost == currentHost -> score += 16
                candidate.isExternalHost -> {
                    // External links that only say generic "Download" or "Continue" are frequently ad decoys
                    if (!hasPositiveCustomMatch && matchedTier1 == null && !isKnownDestinationFileHost(href) && !isDirectDownloadUrl(href)) {
                        score -= 42
                    }
                }
            }
        } else if (!candidate.isExternalHost) {
            score += 10
        }

        // Mild penalty if clicked once already so we prefer fresh newly-revealed buttons first
        if (priorClicks == 1) {
            score -= 30
        }

        return score
    }

    /**
     * Verifies whether the previous automated step genuinely moved the user forward.
     */
    fun verifyStepProgression(
        previous: DomObservation?,
        current: DomObservation,
    ): StepVerificationOutcome {
        if (previous == null) {
            return StepVerificationOutcome(true, "Initial page loaded")
        }
        if (previous.currentUrl != current.currentUrl && current.currentUrl.isNotBlank()) {
            val prevHost = AdTrackerBlocklist.extractHost(previous.currentUrl).orEmpty()
            val currHost = AdTrackerBlocklist.extractHost(current.currentUrl).orEmpty()
            return if (prevHost != currHost) {
                StepVerificationOutcome(true, "Verified navigation to $currHost")
            } else {
                StepVerificationOutcome(true, "Verified URL transition to next step")
            }
        }
        if (previous.stepBadgeText.isNotBlank() &&
            current.stepBadgeText.isNotBlank() &&
            previous.stepBadgeText != current.stepBadgeText
        ) {
            return StepVerificationOutcome(
                true,
                "Step counter advanced: ${previous.stepBadgeText} -> ${current.stepBadgeText}",
            )
        }
        if (current.downloadLinks.size > previous.downloadLinks.size) {
            return StepVerificationOutcome(true, "New direct download link unlocked")
        }
        if (current.revealedSnippets.size > previous.revealedSnippets.size) {
            return StepVerificationOutcome(true, "Unlocked code/key content revealed")
        }
        if (previous.countdownSeconds != null && current.countdownSeconds == null) {
            return StepVerificationOutcome(true, "Countdown timer completed")
        }
        if (previous.domSignature.isNotBlank() &&
            current.domSignature.isNotBlank() &&
            previous.domSignature != current.domSignature
        ) {
            return StepVerificationOutcome(true, "Page state updated with new controls")
        }
        return StepVerificationOutcome(false, "Waiting for page response")
    }

    /**
     * Core state-machine decision step: inspects the live DOM observation and picks the exact
     * next automated action (wait timer, click verified button, scroll to reveal hidden gate,
     * pause for visual CAPTCHA, or finalize unlocked content).
     */
    fun chooseNextDecision(
        observation: DomObservation,
        originUrl: String,
        stepsCompleted: Int,
        clickHistory: Map<String, Int>,
        scrollAttemptsOnUrl: Int,
        config: AutoStepConfig,
    ): AutoStepDecision {
        val originHost = AdTrackerBlocklist.extractHost(originUrl).orEmpty()
        val currentHost = AdTrackerBlocklist.extractHost(observation.currentUrl).orEmpty()
        val cleanDownloadLinks = observation.downloadLinks
            .filter { isDirectDownloadUrl(it) || isKnownDestinationFileHost(it) }
            .filterNot { AdTrackerBlocklist.isBlockedUrl(it) }
            .distinct()
        val cleanXhrTargets = observation.xhrCapturedUrls
            .filter { isSafeHttpUrl(it) && !AdTrackerBlocklist.isBlockedUrl(it) }
            .filter { url ->
                val h = AdTrackerBlocklist.extractHost(url).orEmpty()
                h.isNotBlank() && h != currentHost && h != originHost && !isKnownWallOrShortenerHost(url)
            }
            .distinct()

        // Evaluate best clickable button on the page (incorporating user's custom keyword weights)
        val scoredCandidates = observation.candidates
            .map { it to scoreCandidate(it, observation.currentUrl, clickHistory, config.customKeywordWeights) }
            .filter { it.second >= 32 }
            .sortedByDescending { it.second }
        val topCandidate = scoredCandidates.firstOrNull()

        // 1. If the current URL itself is already a direct downloadable file -> Immediate Unlock!
        if (isDirectDownloadUrl(observation.currentUrl)) {
            return AutoStepDecision.CompleteUnlock(
                kind = UnlockedContentKind.DIRECT_DOWNLOAD,
                primaryUrl = observation.currentUrl,
                downloadUrls = (listOf(observation.currentUrl) + cleanDownloadLinks).distinct(),
                snippets = observation.revealedSnippets,
                reason = "Reached direct file download URL",
            )
        }

        // 2. Active countdown timer -> Wait authentically (or let Turbo Timer finish)
        val remainingTimer = observation.countdownSeconds
        if (remainingTimer != null && remainingTimer > 0) {
            // Only bypass waiting if a confirmed direct download link is ALREADY unlocked and active
            val hasUnlockedFinalDownload = cleanDownloadLinks.any { isDirectDownloadUrl(it) } &&
                topCandidate == null
            if (!hasUnlockedFinalDownload) {
                return AutoStepDecision.WaitForTimer(
                    seconds = remainingTimer,
                    reason = if (config.humanPacedTimers && !config.turboTimerBoost) {
                        "Waiting out site countdown (${remainingTimer}s) so verification passes cleanly"
                    } else {
                        "Timer active (${remainingTimer}s) — monitoring unlock button"
                    },
                )
            }
        }

        // 3. Visual CAPTCHA challenge blocking progress -> Pause & let user tap once, then resume!
        if (observation.hasCaptchaChallenge && (topCandidate == null || topCandidate.second < 95)) {
            return AutoStepDecision.PauseForCaptcha(
                provider = observation.captchaProvider.ifBlank { "Verification Captcha" },
                reason = "Human captcha detected — tap inside Live Preview once, then press Resume Auto-Crawl",
            )
        }

        // 4. Check if we reached a known final file host (MediaFire, Drive, Mega, GitHub, Pastebin, etc.)
        val movedOffOriginHost = currentHost.isNotBlank() && originHost.isNotBlank() && currentHost != originHost
        val isOnKnownDestinationHost = isKnownDestinationFileHost(observation.currentUrl)
        val looksLikeWall = looksLikeActiveWallPage(observation)

        if (isOnKnownDestinationHost && !looksLikeWall) {
            val bestDownload = cleanDownloadLinks.firstOrNull() ?: observation.currentUrl
            val kind = if (observation.revealedSnippets.isNotEmpty() &&
                (currentHost.contains("pastebin") || currentHost.contains("gist") || currentHost.contains("rentry") || currentHost.contains("raw.githubusercontent"))
            ) {
                UnlockedContentKind.UNLOCKED_CODE_OR_KEY
            } else if (cleanDownloadLinks.isNotEmpty()) {
                UnlockedContentKind.DIRECT_DOWNLOAD
            } else {
                UnlockedContentKind.FINAL_DESTINATION_URL
            }
            return AutoStepDecision.CompleteUnlock(
                kind = kind,
                primaryUrl = bestDownload,
                downloadUrls = cleanDownloadLinks,
                snippets = observation.revealedSnippets,
                reason = "Reached final destination host ($currentHost)",
            )
        }

        // 5. If XHR/Fetch sniffed a clean non-locker direct download or destination URL, unlock it!
        val xhrDirectDownload = cleanXhrTargets.firstOrNull { isDirectDownloadUrl(it) || isKnownDestinationFileHost(it) }
        if (xhrDirectDownload != null && (stepsCompleted >= 1 || topCandidate == null)) {
            return AutoStepDecision.CompleteUnlock(
                kind = if (isDirectDownloadUrl(xhrDirectDownload)) UnlockedContentKind.DIRECT_DOWNLOAD else UnlockedContentKind.EXTRACTED_LINKS,
                primaryUrl = xhrDirectDownload,
                downloadUrls = (listOf(xhrDirectDownload) + cleanDownloadLinks).distinct(),
                snippets = observation.revealedSnippets,
                reason = "Captured direct unlocked URL from page XHR/Fetch response",
            )
        }

        // 6. Unlocked code / key / script block revealed after completing step(s) with no wall left
        if (observation.revealedSnippets.isNotEmpty() && !looksLikeWall && (stepsCompleted >= 1 || topCandidate == null)) {
            return AutoStepDecision.CompleteUnlock(
                kind = UnlockedContentKind.UNLOCKED_CODE_OR_KEY,
                primaryUrl = cleanDownloadLinks.firstOrNull() ?: observation.currentUrl,
                downloadUrls = cleanDownloadLinks,
                snippets = observation.revealedSnippets,
                reason = "Extracted ${observation.revealedSnippets.size} unlocked code/key block(s)",
            )
        }

        // 7. Clean off-locker destination reached after automated step(s)
        if (movedOffOriginHost &&
            !isKnownWallOrShortenerHost(observation.currentUrl) &&
            !looksLikeWall &&
            (topCandidate == null || topCandidate.second < 75)
        ) {
            return AutoStepDecision.CompleteUnlock(
                kind = if (cleanDownloadLinks.isNotEmpty()) UnlockedContentKind.DIRECT_DOWNLOAD else UnlockedContentKind.FINAL_DESTINATION_URL,
                primaryUrl = cleanDownloadLinks.firstOrNull() ?: observation.currentUrl,
                downloadUrls = cleanDownloadLinks,
                snippets = observation.revealedSnippets,
                reason = "Moved past wall to clean destination ($currentHost)",
            )
        }

        // 8. Click the highest-scoring verified progression / unlock button!
        if (topCandidate != null) {
            val (cand, score) = topCandidate
            val prettyLabel = cand.label.trim().take(42).ifBlank { cand.tag.uppercase(Locale.US) }
            return AutoStepDecision.ClickCandidate(
                candidate = cand,
                score = score,
                reason = "Clicking \"$prettyLabel\" (confidence $score)",
            )
        }

        // 9. No progression button visible yet -> Scroll down to reveal hidden bottom-of-rant buttons!
        if (config.autoScrollPages &&
            observation.maxScrollY > 200 &&
            observation.scrollY < observation.maxScrollY - 120 &&
            scrollAttemptsOnUrl < 5
        ) {
            val stepPx = ((observation.maxScrollY - observation.scrollY) / 2).coerceIn(480, 1400)
            val nextY = (observation.scrollY + stepPx).coerceAtMost(observation.maxScrollY)
            return AutoStepDecision.ScrollToReveal(
                targetScrollY = nextY,
                reason = "Scrolling down to uncover hidden step / verify button (${nextY}px / ${observation.maxScrollY}px)",
            )
        }

        // 10. If we found clean direct download links on the page and no further steps remain
        if (cleanDownloadLinks.isNotEmpty()) {
            return AutoStepDecision.CompleteUnlock(
                kind = UnlockedContentKind.DIRECT_DOWNLOAD,
                primaryUrl = cleanDownloadLinks.first(),
                downloadUrls = cleanDownloadLinks,
                snippets = observation.revealedSnippets,
                reason = "Extracted ${cleanDownloadLinks.size} direct download link(s) from unlocked page",
            )
        }

        if (cleanXhrTargets.isNotEmpty()) {
            return AutoStepDecision.CompleteUnlock(
                kind = UnlockedContentKind.EXTRACTED_LINKS,
                primaryUrl = cleanXhrTargets.first(),
                downloadUrls = cleanXhrTargets,
                snippets = observation.revealedSnippets,
                reason = "Extracted clean target link from background API traffic",
            )
        }

        return AutoStepDecision.IdleWait("Monitoring page scripts and DOM for next unlock step...")
    }

    fun looksLikeActiveWallPage(observation: DomObservation): Boolean {
        if (observation.countdownSeconds != null && observation.countdownSeconds > 0) return true
        if (observation.stepBadgeText.isNotBlank()) return true
        if (observation.hasCaptchaChallenge) return true
        if (isKnownWallOrShortenerHost(observation.currentUrl)) return true
        val sample = "${observation.pageTitle} ${observation.visibleBodySample}".lowercase(Locale.US)
        val markerHits = wallPageTextMarkers.count { sample.contains(it) }
        return markerHits >= 2
    }

    /**
     * Parses the JSON string returned by `WebView.evaluateJavascript(AutoStepCrawlerJs.buildObserveJs(...))`.
     */
    fun parseObservationJson(rawEvalResult: String?): DomObservation? {
        if (rawEvalResult.isNullOrBlank() || rawEvalResult == "null") return null
        return runCatching {
            // evaluateJavascript double-encodes returned JS strings as JSON string literals
            val unquoted = if (rawEvalResult.startsWith("\"") && rawEvalResult.endsWith("\"")) {
                org.json.JSONTokener(rawEvalResult).nextValue().toString()
            } else {
                rawEvalResult
            }
            val obj = JSONObject(unquoted)
            val currentUrl = obj.optString("url")

            val candidates = mutableListOf<DomCandidateAction>()
            val candArr = obj.optJSONArray("candidates")
            if (candArr != null) {
                for (i in 0 until candArr.length()) {
                    val c = candArr.optJSONObject(i) ?: continue
                    val href = c.optString("href")
                    candidates.add(
                        DomCandidateAction(
                            index = c.optInt("idx", i),
                            fingerprint = c.optString("fp"),
                            tag = c.optString("tag"),
                            label = c.optString("label"),
                            href = href,
                            elementId = c.optString("id"),
                            className = c.optString("cls"),
                            isFormSubmit = c.optBoolean("submit", false),
                            isDisabled = c.optBoolean("disabled", false),
                            isVisible = c.optBoolean("visible", true),
                            isInAdContainer = c.optBoolean("inAd", false),
                            isExternalHost = c.optBoolean("ext", false),
                            isBlockedAdHost = href.isNotBlank() && AdTrackerBlocklist.isBlockedUrl(href),
                            rectArea = c.optInt("area", 0),
                            viewportY = c.optInt("vy", 0),
                        ),
                    )
                }
            }

            val downloadLinks = mutableListOf<String>()
            val dlArr = obj.optJSONArray("downloads")
            if (dlArr != null) {
                for (i in 0 until dlArr.length()) {
                    val u = dlArr.optString(i).trim()
                    if (u.isNotBlank()) downloadLinks.add(u)
                }
            }

            val xhrUrls = mutableListOf<String>()
            val xhrArr = obj.optJSONArray("xhrUrls")
            if (xhrArr != null) {
                for (i in 0 until xhrArr.length()) {
                    val u = xhrArr.optString(i).trim()
                    if (u.isNotBlank()) xhrUrls.add(u)
                }
            }

            val snippets = mutableListOf<RevealedSnippet>()
            val snipArr = obj.optJSONArray("snippets")
            if (snipArr != null) {
                for (i in 0 until snipArr.length()) {
                    val s = snipArr.optJSONObject(i) ?: continue
                    val content = s.optString("content").trim()
                    if (content.length >= 6) {
                        snippets.add(
                            RevealedSnippet(
                                kind = s.optString("kind", "code"),
                                content = content.take(2000),
                                sourceHint = s.optString("hint", ""),
                            ),
                        )
                    }
                }
            }

            val cdRaw = obj.optInt("countdown", -1)
            DomObservation(
                currentUrl = currentUrl,
                pageTitle = obj.optString("title"),
                readyState = obj.optString("readyState", "complete"),
                stepBadgeText = obj.optString("stepBadge"),
                countdownSeconds = if (cdRaw > 0) cdRaw else null,
                hasCaptchaChallenge = obj.optBoolean("captcha", false),
                captchaProvider = obj.optString("captchaProvider"),
                overlaysRemovedNow = obj.optInt("overlaysRemoved", 0),
                scrollY = obj.optInt("scrollY", 0),
                maxScrollY = obj.optInt("maxScrollY", 0),
                domSignature = obj.optString("domSig"),
                candidates = candidates,
                downloadLinks = downloadLinks.distinct(),
                xhrCapturedUrls = xhrUrls.distinct(),
                revealedSnippets = snippets.distinctBy { it.content },
                visibleBodySample = obj.optString("bodySample"),
            )
        }.getOrNull()
    }

    private const val PREFS_NAME = "clipper_autostep_prefs"
    private const val KEY_CUSTOM_WEIGHTS = "custom_keyword_weights_json"

    fun loadCustomKeywordWeights(context: Context): List<KeywordWeightRule> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM_WEIGHTS, null) ?: return defaultStarterKeywordWeights()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val kw = o.optString("k").trim()
                    val w = o.optInt("w", 0)
                    if (kw.isNotBlank() && w != 0) add(KeywordWeightRule(kw, w))
                }
            }
        }.getOrElse { defaultStarterKeywordWeights() }
    }

    fun saveCustomKeywordWeights(context: Context, rules: List<KeywordWeightRule>) {
        val arr = JSONArray()
        rules.forEach { r ->
            arr.put(JSONObject().put("k", r.keyword.trim()).put("w", r.weight))
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM_WEIGHTS, arr.toString())
            .apply()
    }

    fun defaultStarterKeywordWeights(): List<KeywordWeightRule> = listOf(
        KeywordWeightRule("get link", 110),
        KeywordWeightRule("dual tap", 95),
        KeywordWeightRule("verify", 85),
        KeywordWeightRule("continue", 80),
        KeywordWeightRule("install app", -150),
    )
}
