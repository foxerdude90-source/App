package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.core.automation.AutoStepConfig
import com.example.core.automation.AutoStepCrawlerEngine
import com.example.core.automation.AutoStepCrawlerJs
import com.example.core.automation.AutoStepDecision
import com.example.core.automation.AutomationRunStatus
import com.example.core.automation.AutomationStepLog
import com.example.core.automation.DomObservation
import com.example.core.automation.KeywordWeightRule
import com.example.core.automation.RevealedSnippet
import com.example.core.automation.UnlockedContentKind
import com.example.core.automation.UnlockedContentResult
import com.example.core.automation.WallStepKind
import com.example.core.bypass.AdTrackerBlocklist
import com.example.core.i18n.tr
import com.example.core.llm.LocalOllamaClient
import com.example.ui.theme.ClipperAmber
import com.example.ui.theme.ClipperAmberSoft
import com.example.ui.theme.ClipperCyan
import com.example.ui.theme.ClipperCyanSoft
import com.example.ui.theme.ClipperEmerald
import com.example.ui.theme.ClipperEmeraldSoft
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.ClipperMagenta
import com.example.ui.theme.ClipperMagentaSoft
import com.example.ui.theme.ClipperRose
import com.example.ui.theme.ClipperRoseSoft
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

private const val MOBILE_CHROME_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

private const val DESKTOP_CHROME_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

/**
 * Reusable on-device Chromium Auto-Step Automation Runner used in both
 * **Universal Web Fetcher** and **Link Unshortener & Bypass**.
 *
 * Uses zero API keys: opens the target URL in a real sandboxed Android Chromium WebView,
 * blocks ad/tracker networks & pop-unders, clears clickjack overlays, scrolls rant walls,
 * waits out countdown timers, clicks verified progression buttons, verifies every step
 * transition, pauses cleanly if a visual CAPTCHA requires a human tap, and delivers the
 * final unlocked download URL / code / destination link.
 */
@OptIn(ExperimentalLayoutApi::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AutoStepRunnerPanel(
    urlInput: String,
    testTagPrefix: String = "auto_step",
    onSendToDownloader: ((String) -> Unit)? = null,
    onInspectUnlockedUrl: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var config by remember {
        mutableStateOf(
            AutoStepConfig(
                customKeywordWeights = AutoStepCrawlerEngine.loadCustomKeywordWeights(context),
            ),
        )
    }
    var showKeywordWeightsEditor by remember { mutableStateOf(false) }
    var newKeywordText by remember { mutableStateOf("") }
    var newKeywordWeight by remember { mutableIntStateOf(100) }
    var showOllamaManager by remember { mutableStateOf(false) }

    var status by remember { mutableStateOf(AutomationRunStatus.IDLE) }
    var liveHeadline by remember { mutableStateOf("") }
    var activePageUrl by remember { mutableStateOf("") }
    var activeCountdownSec by remember { mutableStateOf<Int?>(null) }
    var captchaProvider by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var runSessionId by remember { mutableIntStateOf(0) }
    var isWebViewMounted by remember { mutableStateOf(false) }
    var showLivePreview by remember { mutableStateOf(false) }
    var activeStartUrl by remember { mutableStateOf("") }
    var startedElapsedMs by remember { mutableLongStateOf(0L) }
    var stepsAutomated by remember { mutableIntStateOf(0) }
    var overlaysClearedTotal by remember { mutableIntStateOf(0) }
    val adsBlockedAtomic = remember { AtomicInteger(0) }
    var adsBlockedDisplay by remember { mutableIntStateOf(0) }

    var unlockedResult by remember { mutableStateOf<UnlockedContentResult?>(null) }
    var lastObservation by remember { mutableStateOf<DomObservation?>(null) }
    val stepLogs = remember { mutableStateListOf<AutomationStepLog>() }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val isRunning = status == AutomationRunStatus.LOADING ||
        status == AutomationRunStatus.CRAWLING ||
        status == AutomationRunStatus.WAITING_TIMER

    fun appendLog(
        kind: WallStepKind,
        title: String,
        detail: String,
        url: String = activePageUrl,
        verified: Boolean = false,
    ) {
        val nextNum = stepLogs.size + 1
        stepLogs.add(
            0,
            AutomationStepLog(
                id = "${runSessionId}_$nextNum",
                stepNumber = nextNum,
                timestampMs = System.currentTimeMillis(),
                url = url,
                kind = kind,
                title = title,
                detail = detail,
                verifiedProgress = verified,
            ),
        )
        if (stepLogs.size > 40) {
            stepLogs.removeAt(stepLogs.lastIndex)
        }
    }

    fun finishWithUnlock(
        kind: UnlockedContentKind,
        rawPrimaryUrl: String,
        downloadUrls: List<String>,
        snippets: List<RevealedSnippet>,
        xhrUrls: List<String>,
        pageTitle: String,
        reason: String,
    ) {
        val (cleanPrimary, _) = AdTrackerBlocklist.stripTrackingParams(rawPrimaryUrl)
        val elapsed = (SystemClock.elapsedRealtime() - startedElapsedMs).coerceAtLeast(1L)
        val logKind = when (kind) {
            UnlockedContentKind.DIRECT_DOWNLOAD -> WallStepKind.DOWNLOAD_CAPTURED
            UnlockedContentKind.UNLOCKED_CODE_OR_KEY -> WallStepKind.CODE_UNLOCKED
            else -> WallStepKind.DESTINATION_UNLOCKED
        }
        appendLog(
            kind = logKind,
            title = kind.label,
            detail = reason,
            url = cleanPrimary,
            verified = true,
        )
        unlockedResult = UnlockedContentResult(
            kind = kind,
            primaryUrl = cleanPrimary,
            pageTitle = pageTitle.ifBlank { AdTrackerBlocklist.extractHost(cleanPrimary).orEmpty() },
            downloadUrls = downloadUrls.map { AdTrackerBlocklist.stripTrackingParams(it).first }.distinct(),
            revealedSnippets = snippets.distinctBy { it.content },
            xhrDiscoveredUrls = xhrUrls.distinct(),
            cleanSummary = reason,
            stepsAutomated = stepsAutomated,
            adsBlockedCount = adsBlockedAtomic.get(),
            overlaysClearedCount = overlaysClearedTotal,
            elapsedMs = elapsed,
        )
        status = AutomationRunStatus.COMPLETED
        liveHeadline = reason
        activeCountdownSec = null
        webViewRef?.stopLoading()
    }

    fun startAutomation() {
        val normalized = AutoStepCrawlerEngine.normalizeSafeHttpUrl(urlInput)
        if (normalized == null) {
            errorMessage = "Paste a valid http:// or https:// URL to automate."
            return
        }
        errorMessage = null
        unlockedResult = null
        lastObservation = null
        stepLogs.clear()
        stepsAutomated = 0
        overlaysClearedTotal = 0
        adsBlockedAtomic.set(0)
        adsBlockedDisplay = 0
        activeCountdownSec = null
        captchaProvider = ""
        activeStartUrl = normalized
        activePageUrl = normalized
        startedElapsedMs = SystemClock.elapsedRealtime()
        status = AutomationRunStatus.LOADING
        liveHeadline = "Launching sandboxed Chromium crawler..."
        isWebViewMounted = true
        runSessionId += 1
        appendLog(
            kind = WallStepKind.PAGE_LOADED,
            title = "Automation Session Started",
            detail = "Opening ${AdTrackerBlocklist.extractHost(normalized) ?: normalized} (zero API keys, on-device)",
            url = normalized,
            verified = true,
        )
    }

    fun stopAutomation() {
        webViewRef?.stopLoading()
        status = AutomationRunStatus.STOPPED
        liveHeadline = "Automation stopped by user."
        activeCountdownSec = null
        appendLog(
            kind = WallStepKind.ERROR,
            title = "Stopped",
            detail = "User stopped the Auto-Step runner.",
        )
    }

    fun resumeAfterCaptcha() {
        if (status != AutomationRunStatus.PAUSED_CAPTCHA) return
        captchaProvider = ""
        status = AutomationRunStatus.CRAWLING
        liveHeadline = "Resuming Auto-Step verification..."
        appendLog(
            kind = WallStepKind.STEP_VERIFIED,
            title = "Captcha Completed — Resumed",
            detail = "Continuing autonomous step crawling.",
            verified = true,
        )
    }

    fun captureCurrentPageManually() {
        val obs = lastObservation
        val bestUrl = obs?.downloadLinks?.firstOrNull()
            ?: obs?.currentUrl?.takeIf { it.isNotBlank() }
            ?: activePageUrl.takeIf { it.isNotBlank() }
            ?: return
        val snippets = obs?.revealedSnippets.orEmpty()
        val kind = when {
            AutoStepCrawlerEngine.isDirectDownloadUrl(bestUrl) -> UnlockedContentKind.DIRECT_DOWNLOAD
            snippets.isNotEmpty() -> UnlockedContentKind.UNLOCKED_CODE_OR_KEY
            else -> UnlockedContentKind.FINAL_DESTINATION_URL
        }
        finishWithUnlock(
            kind = kind,
            rawPrimaryUrl = bestUrl,
            downloadUrls = obs?.downloadLinks.orEmpty(),
            snippets = snippets,
            xhrUrls = obs?.xhrCapturedUrls.orEmpty(),
            pageTitle = obs?.pageTitle.orEmpty(),
            reason = "Captured current unlocked page content",
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.loadUrl("about:blank")
                webViewRef?.destroy()
                webViewRef = null
            }
        }
    }

    // Load the target URL whenever a new runSessionId starts and webViewRef is ready
    LaunchedEffect(runSessionId, webViewRef) {
        val view = webViewRef ?: return@LaunchedEffect
        if (runSessionId <= 0 || activeStartUrl.isBlank()) return@LaunchedEffect
        view.settings.userAgentString = if (config.preferDesktopAgent) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
        view.loadUrl(activeStartUrl)
    }

    // Core Autonomous Step-by-Step Verification & Clicking Loop
    LaunchedEffect(runSessionId, status, webViewRef) {
        if (runSessionId <= 0 || !isRunning) return@LaunchedEffect
        val view = webViewRef ?: return@LaunchedEffect
        if (Build.FINGERPRINT?.equals("robolectric", ignoreCase = true) == true) return@LaunchedEffect

        val clickHistory = mutableMapOf<String, Int>()
        var prevObs: DomObservation? = lastObservation
        var scrollAttemptsOnUrl = 0
        var lastObservedUrl = activeStartUrl
        var consecutiveIdleTicks = 0

        // Brief initial load grace period before first DOM crawl
        if (status == AutomationRunStatus.LOADING) {
            delay(1600L)
            if (status == AutomationRunStatus.LOADING) {
                status = AutomationRunStatus.CRAWLING
            }
        }

        while (status == AutomationRunStatus.CRAWLING || status == AutomationRunStatus.WAITING_TIMER) {
            val elapsedSec = (SystemClock.elapsedRealtime() - startedElapsedMs) / 1000L
            adsBlockedDisplay = adsBlockedAtomic.get()

            if (elapsedSec >= config.maxDurationSec) {
                val fallbackUrl = lastObservation?.currentUrl?.takeIf { it.isNotBlank() } ?: activePageUrl
                appendLog(
                    kind = WallStepKind.ERROR,
                    title = "Time Budget Reached (${config.maxDurationSec}s)",
                    detail = "Stopping safely — you can tap Capture Current Page or inspect Live Preview.",
                    url = fallbackUrl,
                )
                status = AutomationRunStatus.STOPPED
                liveHeadline = "Reached ${config.maxDurationSec}s limit — tap Show Live Page or Capture Now."
                break
            }

            if (stepsAutomated >= config.maxSteps) {
                val fallbackUrl = lastObservation?.currentUrl?.takeIf { it.isNotBlank() } ?: activePageUrl
                finishWithUnlock(
                    kind = UnlockedContentKind.FINAL_DESTINATION_URL,
                    rawPrimaryUrl = fallbackUrl,
                    downloadUrls = lastObservation?.downloadLinks.orEmpty(),
                    snippets = lastObservation?.revealedSnippets.orEmpty(),
                    xhrUrls = lastObservation?.xhrCapturedUrls.orEmpty(),
                    pageTitle = lastObservation?.pageTitle.orEmpty(),
                    reason = "Completed max ${config.maxSteps} automated steps — captured final state",
                )
                break
            }

            // Inject network/popup hooks & observe live DOM
            evaluateJsSuspending(view, AutoStepCrawlerJs.buildBootstrapHooksJs(config.turboTimerBoost))
            val rawObsJson = evaluateJsSuspending(
                view,
                AutoStepCrawlerJs.buildObserveAndCleanJs(config.blockAdsAndPopups),
            )
            val obs = AutoStepCrawlerEngine.parseObservationJson(rawObsJson)
            if (obs == null || obs.currentUrl.isBlank() || obs.currentUrl == "about:blank") {
                delay(1100L)
                continue
            }

            activePageUrl = obs.currentUrl
            if (obs.currentUrl != lastObservedUrl) {
                scrollAttemptsOnUrl = 0
                consecutiveIdleTicks = 0
                lastObservedUrl = obs.currentUrl
            }

            if (obs.overlaysRemovedNow > 0) {
                overlaysClearedTotal += obs.overlaysRemovedNow
                appendLog(
                    kind = WallStepKind.OVERLAY_CLEARED,
                    title = "Cleared ${obs.overlaysRemovedNow} Ad Overlay(s)",
                    detail = "Removed blocking ad/pop-up layer(s) to expose real controls.",
                    url = obs.currentUrl,
                )
            }

            // Verify progression from previous DOM state
            val verification = AutoStepCrawlerEngine.verifyStepProgression(prevObs, obs)
            if (prevObs != null && verification.progressed) {
                consecutiveIdleTicks = 0
                appendLog(
                    kind = WallStepKind.STEP_VERIFIED,
                    title = "Step Verified",
                    detail = verification.reason,
                    url = obs.currentUrl,
                    verified = true,
                )
            }
            prevObs = obs
            lastObservation = obs

            var decision = AutoStepCrawlerEngine.chooseNextDecision(
                observation = obs,
                originUrl = activeStartUrl,
                stepsCompleted = stepsAutomated,
                clickHistory = clickHistory,
                scrollAttemptsOnUrl = scrollAttemptsOnUrl,
                config = config,
            )

            // Optional Local Ollama AI navigator fallback when heuristic is uncertain or idle
            val shouldConsultLocalOllama = config.useLocalOllama &&
                obs.candidates.isNotEmpty() &&
                (decision is AutoStepDecision.IdleWait ||
                    (decision is AutoStepDecision.ClickCandidate && decision.score < 78))
            if (shouldConsultLocalOllama) {
                liveHeadline = "Asking local Ollama (${config.ollamaModel}) to locate next control..."
                val aiDecision = LocalOllamaClient.decideCrawlerActionWithOllama(
                    endpoint = config.ollamaEndpoint,
                    model = config.ollamaModel,
                    observation = obs,
                    customWeights = config.customKeywordWeights,
                    clickHistory = clickHistory,
                )
                if (aiDecision != null) {
                    when (aiDecision.action) {
                        "click" -> {
                            val targetIdx = aiDecision.candidateIndex
                            val matched = obs.candidates.firstOrNull {
                                it.index == targetIdx && it.isVisible && !it.isDisabled &&
                                    !it.isInAdContainer && !it.isBlockedAdHost &&
                                    (clickHistory[it.fingerprint] ?: 0) < 2
                            }
                            if (matched != null) {
                                decision = AutoStepDecision.ClickCandidate(
                                    candidate = matched,
                                    score = 99,
                                    reason = "Local Ollama (${config.ollamaModel}): ${aiDecision.reason.ifBlank { matched.label }}",
                                )
                            }
                        }
                        "scroll" -> {
                            val canScrollMore = obs.maxScrollY > 200 && obs.scrollY < (obs.maxScrollY - 120)
                            if (canScrollMore && scrollAttemptsOnUrl < 5) {
                                val nextY = (obs.scrollY + 750).coerceAtMost(obs.maxScrollY)
                                decision = AutoStepDecision.ScrollToReveal(
                                    targetScrollY = nextY,
                                    reason = "Local Ollama (${config.ollamaModel}): ${aiDecision.reason.ifBlank { "Scroll to reveal next step" }}",
                                )
                            }
                        }
                    }
                }
            }

            when (decision) {
                is AutoStepDecision.WaitForTimer -> {
                    consecutiveIdleTicks = 0
                    status = AutomationRunStatus.WAITING_TIMER
                    activeCountdownSec = decision.seconds
                    liveHeadline = decision.reason
                    if (stepLogs.firstOrNull()?.kind != WallStepKind.TIMER_WAIT) {
                        appendLog(
                            kind = WallStepKind.TIMER_WAIT,
                            title = "Countdown Detected (${decision.seconds}s)",
                            detail = decision.reason,
                            url = obs.currentUrl,
                        )
                    }
                    delay(1050L)
                }

                is AutoStepDecision.PauseForCaptcha -> {
                    status = AutomationRunStatus.PAUSED_CAPTCHA
                    activeCountdownSec = null
                    captchaProvider = decision.provider
                    showLivePreview = true
                    liveHeadline = decision.reason
                    appendLog(
                        kind = WallStepKind.CAPTCHA_PAUSE,
                        title = "${decision.provider} Detected",
                        detail = decision.reason,
                        url = obs.currentUrl,
                    )
                    break
                }

                is AutoStepDecision.ClickCandidate -> {
                    consecutiveIdleTicks = 0
                    status = AutomationRunStatus.CRAWLING
                    activeCountdownSec = null
                    val cand = decision.candidate
                    clickHistory[cand.fingerprint] = (clickHistory[cand.fingerprint] ?: 0) + 1
                    stepsAutomated += 1
                    liveHeadline = decision.reason
                    appendLog(
                        kind = if (cand.isFormSubmit) WallStepKind.FORM_SUBMITTED else WallStepKind.BUTTON_CLICKED,
                        title = "Step #$stepsAutomated • ${cand.label.ifBlank { "Submit" }.take(34)}",
                        detail = decision.reason,
                        url = obs.currentUrl,
                    )
                    evaluateJsSuspending(view, AutoStepCrawlerJs.buildClickCandidateJs(cand.index))
                    delay(1900L)
                }

                is AutoStepDecision.ScrollToReveal -> {
                    consecutiveIdleTicks = 0
                    status = AutomationRunStatus.CRAWLING
                    activeCountdownSec = null
                    scrollAttemptsOnUrl += 1
                    liveHeadline = decision.reason
                    appendLog(
                        kind = WallStepKind.SCROLL_REVEAL,
                        title = "Auto-Scrolling Wall Page",
                        detail = decision.reason,
                        url = obs.currentUrl,
                    )
                    evaluateJsSuspending(view, AutoStepCrawlerJs.buildScrollJs(decision.targetScrollY))
                    delay(1300L)
                }

                is AutoStepDecision.CompleteUnlock -> {
                    finishWithUnlock(
                        kind = decision.kind,
                        rawPrimaryUrl = decision.primaryUrl,
                        downloadUrls = decision.downloadUrls,
                        snippets = decision.snippets,
                        xhrUrls = obs.xhrCapturedUrls,
                        pageTitle = obs.pageTitle,
                        reason = decision.reason,
                    )
                    break
                }

                is AutoStepDecision.IdleWait -> {
                    status = AutomationRunStatus.CRAWLING
                    activeCountdownSec = null
                    liveHeadline = decision.reason
                    consecutiveIdleTicks += 1
                    if (consecutiveIdleTicks >= 12) {
                        if (stepsAutomated > 0 || obs.currentUrl != activeStartUrl || obs.revealedSnippets.isNotEmpty() || obs.downloadLinks.isNotEmpty()) {
                            finishWithUnlock(
                                kind = if (obs.downloadLinks.isNotEmpty()) UnlockedContentKind.DIRECT_DOWNLOAD
                                else if (obs.revealedSnippets.isNotEmpty()) UnlockedContentKind.UNLOCKED_CODE_OR_KEY
                                else UnlockedContentKind.FINAL_DESTINATION_URL,
                                rawPrimaryUrl = obs.downloadLinks.firstOrNull() ?: obs.currentUrl,
                                downloadUrls = obs.downloadLinks,
                                snippets = obs.revealedSnippets,
                                xhrUrls = obs.xhrCapturedUrls,
                                pageTitle = obs.pageTitle,
                                reason = "Page settled with no further walls — extracted final content",
                            )
                            break
                        } else {
                            showLivePreview = true
                            status = AutomationRunStatus.PAUSED_CAPTCHA
                            captchaProvider = "Interactive Page Gate"
                            liveHeadline = "No automatic button matched yet — tap inside Live Page or press Capture Current Page."
                            appendLog(
                                kind = WallStepKind.CAPTCHA_PAUSE,
                                title = "Manual Assist Available",
                                detail = "Opened Live Page so you can tap any custom widget and hit Resume.",
                                url = obs.currentUrl,
                            )
                            break
                        }
                    }
                    delay(1350L)
                }
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Auto-Step Control & Strategy Card
        StudioCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        color = ClipperMagentaSoft,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = ClipperMagenta,
                            modifier = Modifier.padding(7.dp).size(18.dp),
                        )
                    }
                    Column {
                        Text(
                            text = tr("Auto-Step Wall Automation"),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = InkObsidian,
                        )
                        Text(
                            text = "100% Free On-Device Chromium • Zero API Keys",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkSlate,
                        )
                    }
                }
                Surface(
                    color = when (status) {
                        AutomationRunStatus.COMPLETED -> ClipperEmeraldSoft
                        AutomationRunStatus.PAUSED_CAPTCHA -> ClipperAmberSoft
                        AutomationRunStatus.FAILED, AutomationRunStatus.STOPPED -> ClipperRoseSoft
                        AutomationRunStatus.IDLE -> StudioSnow
                        else -> ClipperMagentaSoft
                    },
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = status.label.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = when (status) {
                            AutomationRunStatus.COMPLETED -> ClipperEmerald
                            AutomationRunStatus.PAUSED_CAPTCHA -> ClipperAmber
                            AutomationRunStatus.FAILED, AutomationRunStatus.STOPPED -> ClipperRose
                            AutomationRunStatus.IDLE -> InkSlate
                            else -> ClipperMagenta
                        },
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }

            Text(
                text = "Opens any ad-walled or multi-step page in the background, blocks pop-ups, scrolls rant walls, waits out timers, clicks verified Next / Verify / Get Link buttons, and extracts the final download link, code, or destination.",
                style = MaterialTheme.typography.bodySmall,
                color = InkSlate,
            )

            // Automation Toggles
            AutoStepToggleRow(
                title = "Block Ad Networks, Pop-unders & Overlays",
                subtitle = "Drops ad trackers and clears full-screen clickjack overlays automatically",
                checked = config.blockAdsAndPopups,
                onCheckedChange = { config = config.copy(blockAdsAndPopups = it) },
                testTag = "${testTagPrefix}_toggle_adblock",
            )
            AutoStepToggleRow(
                title = "Auto-Scroll Long Rant / Article Walls",
                subtitle = "Scrolls down to uncover hidden Verify & Continue buttons",
                checked = config.autoScrollPages,
                onCheckedChange = { config = config.copy(autoScrollPages = it) },
                testTag = "${testTagPrefix}_toggle_autoscroll",
            )
            AutoStepToggleRow(
                title = "Turbo Timer Acceleration (Optional)",
                subtitle = "Speeds up client-side JS timers (leave OFF for strict server-checked countdowns)",
                checked = config.turboTimerBoost,
                onCheckedChange = {
                    config = config.copy(turboTimerBoost = it, humanPacedTimers = !it)
                },
                testTag = "${testTagPrefix}_toggle_turbo",
            )
            AutoStepToggleRow(
                title = "Local Ollama AI Target Navigator",
                subtitle = "Consults your local Ollama model (${config.ollamaModel}) when buttons use tricky labels",
                checked = config.useLocalOllama,
                onCheckedChange = { enabled ->
                    config = config.copy(useLocalOllama = enabled)
                    if (enabled) showOllamaManager = true
                },
                testTag = "${testTagPrefix}_toggle_ollama",
            )

            // Quick expandable triggers for Custom Keyword Weights & Local Ollama Manager
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { showKeywordWeightsEditor = !showKeywordWeightsEditor },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        1.dp,
                        if (showKeywordWeightsEditor || config.customKeywordWeights.isNotEmpty()) ClipperIndigo else StudioBorder,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .testTag("${testTagPrefix}_keyword_weights_toggle"),
                ) {
                    Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(16.dp), tint = ClipperIndigo)
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "Weights (${config.customKeywordWeights.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = InkObsidian,
                        maxLines = 1,
                    )
                }
                OutlinedButton(
                    onClick = { showOllamaManager = !showOllamaManager },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(
                        1.dp,
                        if (showOllamaManager || config.useLocalOllama) ClipperCyan else StudioBorder,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .testTag("${testTagPrefix}_ollama_manager_toggle"),
                ) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp), tint = ClipperCyan)
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "Ollama Server",
                        style = MaterialTheme.typography.labelMedium,
                        color = InkObsidian,
                        maxLines = 1,
                    )
                }
            }

            // Collapsible Custom Keyword Weights Editor
            AnimatedVisibility(visible = showKeywordWeightsEditor) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = StudioSnow,
                    border = BorderStroke(1.dp, ClipperIndigo.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Custom Click Keyword Weights",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = InkObsidian,
                            )
                            Text(
                                text = "Reset",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = ClipperIndigo,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        val defaults = AutoStepCrawlerEngine.defaultStarterKeywordWeights()
                                        config = config.copy(customKeywordWeights = defaults)
                                        AutoStepCrawlerEngine.saveCustomKeywordWeights(context, defaults)
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                        Text(
                            text = "Add exact button words from any site: positive weight (+80 / +120) forces the crawler to find & click it; negative (-150) blocks decoy ads.",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkSlate,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = newKeywordText,
                                onValueChange = { newKeywordText = it },
                                label = { Text("Word or phrase (e.g. dual tap)") },
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("${testTagPrefix}_keyword_input"),
                            )
                            Button(
                                onClick = {
                                    val clean = newKeywordText.trim()
                                    if (clean.isNotEmpty()) {
                                        val updated = (config.customKeywordWeights.filterNot {
                                            it.keyword.equals(clean, ignoreCase = true)
                                        } + KeywordWeightRule(clean, newKeywordWeight))
                                        config = config.copy(customKeywordWeights = updated)
                                        AutoStepCrawlerEngine.saveCustomKeywordWeights(context, updated)
                                        newKeywordText = ""
                                    }
                                },
                                enabled = newKeywordText.isNotBlank(),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo, contentColor = StudioWhite),
                                modifier = Modifier
                                    .height(52.dp)
                                    .testTag("${testTagPrefix}_keyword_add_button"),
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "Add weight rule", modifier = Modifier.size(18.dp))
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Weight:", style = MaterialTheme.typography.labelSmall, color = InkSlate)
                            listOf(120 to "+120 Must Click", 80 to "+80 Boost", -150 to "-150 Block").forEach { (w, lbl) ->
                                FilterChip(
                                    selected = newKeywordWeight == w,
                                    onClick = { newKeywordWeight = w },
                                    label = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }
                        if (config.customKeywordWeights.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                config.customKeywordWeights.forEach { rule ->
                                    val positive = rule.weight >= 0
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (positive) ClipperEmeraldSoft else ClipperRoseSoft,
                                        border = BorderStroke(
                                            0.75.dp,
                                            if (positive) ClipperEmerald.copy(alpha = 0.4f) else ClipperRose.copy(alpha = 0.4f),
                                        ),
                                        modifier = Modifier.clickable {
                                            val updated = config.customKeywordWeights.filterNot {
                                                it.keyword.equals(rule.keyword, ignoreCase = true)
                                            }
                                            config = config.copy(customKeywordWeights = updated)
                                            AutoStepCrawlerEngine.saveCustomKeywordWeights(context, updated)
                                        },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = "${rule.keyword} (${if (positive) "+" else ""}${rule.weight})",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = JetBrainsMono,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                color = if (positive) ClipperEmerald else ClipperRose,
                                            )
                                            Icon(
                                                imageVector = Icons.Outlined.Close,
                                                contentDescription = "Remove ${rule.keyword}",
                                                tint = if (positive) ClipperEmerald else ClipperRose,
                                                modifier = Modifier.size(13.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Collapsible Local Ollama Server & Model Manager Card
            AnimatedVisibility(visible = showOllamaManager) {
                LocalOllamaManagerCard(
                    endpoint = config.ollamaEndpoint,
                    selectedModel = config.ollamaModel,
                    onEndpointChange = { ep -> config = config.copy(ollamaEndpoint = ep) },
                    onModelSelected = { model -> config = config.copy(ollamaModel = model) },
                    onServerStatusChanged = { st ->
                        if (st.isOnline && !config.useLocalOllama) {
                            config = config.copy(useLocalOllama = true)
                        }
                    },
                    testTagPrefix = "${testTagPrefix}_ollama",
                )
            }

            // Primary Start / Stop / Live View Action Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { startAutomation() },
                    enabled = !isRunning && urlInput.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ClipperMagenta,
                        contentColor = StudioWhite,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("${testTagPrefix}_start_button"),
                ) {
                    if (isRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = StudioWhite,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = activeCountdownSec?.let { "Timer ${it}s..." } ?: "Step #$stepsAutomated...",
                            maxLines = 1,
                        )
                    } else {
                        Icon(Icons.Outlined.Bolt, contentDescription = null, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (status == AutomationRunStatus.COMPLETED) "Run Again" else "Start Auto-Step",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (isRunning) {
                    OutlinedButton(
                        onClick = { stopAutomation() },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ClipperRose),
                        modifier = Modifier
                            .height(50.dp)
                            .testTag("${testTagPrefix}_stop_button"),
                    ) {
                        Icon(Icons.Outlined.Stop, contentDescription = "Stop Automation", tint = ClipperRose)
                    }
                }

                if (isWebViewMounted) {
                    OutlinedButton(
                        onClick = { showLivePreview = !showLivePreview },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, if (showLivePreview) ClipperIndigo else StudioBorder),
                        modifier = Modifier
                            .height(50.dp)
                            .testTag("${testTagPrefix}_live_preview_toggle"),
                    ) {
                        Icon(
                            imageVector = if (showLivePreview) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = "Toggle Live Page",
                            tint = if (showLivePreview) ClipperIndigo else InkSlate,
                        )
                    }
                }
            }

            // Live Telemetry Strip
            if (isWebViewMounted) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TelemetryChip("Steps", "$stepsAutomated", ClipperMagenta, ClipperMagentaSoft)
                    TelemetryChip("Controls", "${lastObservation?.candidates?.size ?: 0}", ClipperIndigo, ClipperIndigoSoft)
                    TelemetryChip("Ads Blocked", "$adsBlockedDisplay", ClipperRose, ClipperRoseSoft)
                    TelemetryChip("Overlays", "$overlaysClearedTotal", ClipperAmber, ClipperAmberSoft)
                    activeCountdownSec?.let { sec ->
                        TelemetryChip("Countdown", "${sec}s", ClipperCyan, ClipperCyanSoft)
                    }
                }
            }

            if (liveHeadline.isNotBlank()) {
                Surface(
                    color = if (status == AutomationRunStatus.PAUSED_CAPTCHA) ClipperAmberSoft else ClipperIndigoSoft.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = when (status) {
                                AutomationRunStatus.WAITING_TIMER -> Icons.Outlined.Timer
                                AutomationRunStatus.PAUSED_CAPTCHA -> Icons.Outlined.TouchApp
                                AutomationRunStatus.COMPLETED -> Icons.Outlined.CheckCircle
                                else -> Icons.Outlined.AutoAwesome
                            },
                            contentDescription = null,
                            tint = if (status == AutomationRunStatus.PAUSED_CAPTCHA) ClipperAmber else ClipperIndigo,
                            modifier = Modifier.size(16.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = liveHeadline,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = InkObsidian,
                            )
                            if (activePageUrl.isNotBlank()) {
                                Text(
                                    text = activePageUrl,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = InkSlate,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // CAPTCHA / Manual Assist Resume Bar
            if (status == AutomationRunStatus.PAUSED_CAPTCHA) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { resumeAfterCaptcha() },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ClipperEmerald, contentColor = StudioWhite),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .testTag("${testTagPrefix}_resume_button"),
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Resume Auto-Crawl", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { captureCurrentPageManually() },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.height(46.dp),
                    ) {
                        Text("Capture Now", maxLines = 1)
                    }
                }
            } else if (isWebViewMounted && status != AutomationRunStatus.COMPLETED && status != AutomationRunStatus.IDLE) {
                OutlinedButton(
                    onClick = { captureCurrentPageManually() },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                ) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp), tint = ClipperEmerald)
                    Spacer(Modifier.width(6.dp))
                    Text("Capture Unlocked Content Now", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        // Error Banner
        errorMessage?.let { err ->
            StudioCard(
                containerColor = ClipperRoseSoft,
                borderColor = ClipperRose.copy(alpha = 0.35f),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = ClipperRose)
                    Text(err, style = MaterialTheme.typography.bodySmall, color = InkObsidian)
                }
            }
        }

        // 2. Live Sandboxed Chromium Runner (Background 1dp when hidden, 380dp interactive when toggled/CAPTCHA)
        if (isWebViewMounted) {
            StudioCard(
                containerColor = StudioWhite,
                borderColor = if (showLivePreview) ClipperIndigo.copy(alpha = 0.45f) else StudioBorder,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showLivePreview = !showLivePreview },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Security,
                            contentDescription = null,
                            tint = ClipperIndigo,
                            modifier = Modifier.size(17.dp),
                        )
                        Text(
                            text = if (showLivePreview) "Live Chromium Runner (Interactive)" else "Running in Background (Tap to Watch Live)",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = InkObsidian,
                        )
                    }
                    Text(
                        text = if (showLivePreview) "Hide" else "Show",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = ClipperIndigo,
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (showLivePreview) 380.dp else 1.dp)
                        .alpha(if (showLivePreview) 1f else 0f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(StudioSnow),
                ) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.javaScriptCanOpenWindowsAutomatically = false
                                settings.setSupportMultipleWindows(false)
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.cacheMode = WebSettings.LOAD_DEFAULT
                                settings.userAgentString = if (config.preferDesktopAgent) DESKTOP_CHROME_UA else MOBILE_CHROME_UA
                                CookieManager.getInstance().setAcceptCookie(true)
                                runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) }

                                webChromeClient = WebChromeClient()

                                setDownloadListener { downloadUrl, _, _, _, _ ->
                                    if (AutoStepCrawlerEngine.isSafeHttpUrl(downloadUrl) &&
                                        !AdTrackerBlocklist.isBlockedUrl(downloadUrl)
                                    ) {
                                        finishWithUnlock(
                                            kind = UnlockedContentKind.DIRECT_DOWNLOAD,
                                            rawPrimaryUrl = downloadUrl,
                                            downloadUrls = listOf(downloadUrl),
                                            snippets = lastObservation?.revealedSnippets.orEmpty(),
                                            xhrUrls = lastObservation?.xhrCapturedUrls.orEmpty(),
                                            pageTitle = title.orEmpty(),
                                            reason = "Intercepted triggered file download from final step!",
                                        )
                                    }
                                }

                                webViewClient = object : WebViewClient() {
                                    override fun shouldInterceptRequest(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                    ): WebResourceResponse? {
                                        val reqUrl = request?.url?.toString() ?: return null
                                        if (config.blockAdsAndPopups && AdTrackerBlocklist.isBlockedUrl(reqUrl)) {
                                            adsBlockedAtomic.incrementAndGet()
                                            return WebResourceResponse(
                                                "text/plain",
                                                "utf-8",
                                                ByteArrayInputStream(ByteArray(0)),
                                            )
                                        }
                                        return super.shouldInterceptRequest(view, request)
                                    }

                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                    ): Boolean {
                                        val nextUrl = request?.url?.toString() ?: return true
                                        // Capture magnet links safely without launching arbitrary intents
                                        if (nextUrl.startsWith("magnet:?xt=", ignoreCase = true)) {
                                            finishWithUnlock(
                                                kind = UnlockedContentKind.DIRECT_DOWNLOAD,
                                                rawPrimaryUrl = nextUrl,
                                                downloadUrls = listOf(nextUrl),
                                                snippets = listOf(RevealedSnippet("magnet", nextUrl, "magnet")),
                                                xhrUrls = emptyList(),
                                                pageTitle = title.orEmpty(),
                                                reason = "Captured magnet link unlocked by page",
                                            )
                                            return true
                                        }
                                        // Strictly permit http:// and https:// only
                                        if (!AutoStepCrawlerEngine.isSafeHttpUrl(nextUrl)) {
                                            return true
                                        }
                                        if (config.blockAdsAndPopups && AdTrackerBlocklist.isBlockedUrl(nextUrl)) {
                                            adsBlockedAtomic.incrementAndGet()
                                            return true
                                        }
                                        if (AutoStepCrawlerEngine.isDirectDownloadUrl(nextUrl)) {
                                            finishWithUnlock(
                                                kind = UnlockedContentKind.DIRECT_DOWNLOAD,
                                                rawPrimaryUrl = nextUrl,
                                                downloadUrls = listOf(nextUrl),
                                                snippets = lastObservation?.revealedSnippets.orEmpty(),
                                                xhrUrls = lastObservation?.xhrCapturedUrls.orEmpty(),
                                                pageTitle = title.orEmpty(),
                                                reason = "Intercepted direct downloadable file URL!",
                                            )
                                            return true
                                        }
                                        activePageUrl = nextUrl
                                        return false
                                    }

                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        super.onPageStarted(view, url, favicon)
                                        if (!url.isNullOrBlank() && AutoStepCrawlerEngine.isSafeHttpUrl(url)) {
                                            activePageUrl = url
                                            view?.evaluateJavascript(
                                                AutoStepCrawlerJs.buildBootstrapHooksJs(config.turboTimerBoost),
                                                null,
                                            )
                                        }
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        if (!url.isNullOrBlank() && AutoStepCrawlerEngine.isSafeHttpUrl(url)) {
                                            activePageUrl = url
                                            view?.evaluateJavascript(
                                                AutoStepCrawlerJs.buildBootstrapHooksJs(config.turboTimerBoost),
                                                null,
                                            )
                                        }
                                    }
                                }
                                webViewRef = this
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(if (showLivePreview) 380.dp else 1.dp),
                    )
                }
            }
        }

        // 3. Final Unlocked Content Result Card
        unlockedResult?.let { result ->
            UnlockedContentResultCard(
                result = result,
                onCopyText = { text -> clipboard.setText(AnnotatedString(text)) },
                onOpenBrowser = { url ->
                    if (AutoStepCrawlerEngine.isSafeHttpUrl(url)) {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }
                },
                onSendToDownloader = onSendToDownloader,
                onInspectUnlockedUrl = onInspectUnlockedUrl,
                testTagPrefix = testTagPrefix,
            )
        }

        // 4. Live Step-by-Step Verification Audit Trail
        AnimatedVisibility(visible = stepLogs.isNotEmpty()) {
            StudioCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Automated Step Audit Trail (${stepLogs.size})",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                    )
                    Text(
                        text = "LIVE VERIFIED",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = ClipperEmerald,
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    stepLogs.take(12).forEach { log ->
                        StepLogItemRow(log = log)
                    }
                }
            }
        }
    }
}

@Composable
private fun AutoStepToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = InkObsidian,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = InkSlate,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = StudioWhite,
                checkedTrackColor = ClipperMagenta,
            ),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnlockedContentResultCard(
    result: UnlockedContentResult,
    onCopyText: (String) -> Unit,
    onOpenBrowser: (String) -> Unit,
    onSendToDownloader: ((String) -> Unit)?,
    onInspectUnlockedUrl: ((String) -> Unit)?,
    testTagPrefix: String,
) {
    StudioCard(
        containerColor = ClipperEmeraldSoft.copy(alpha = 0.55f),
        borderColor = ClipperEmerald.copy(alpha = 0.45f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = ClipperEmerald, modifier = Modifier.size(21.dp))
                Column {
                    Text(
                        text = result.kind.label,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                    )
                    Text(
                        text = result.cleanSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSlate,
                    )
                }
            }
            Text(
                text = "${result.elapsedMs / 1000.0}s",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                color = ClipperEmerald,
            )
        }

        // Primary Unlocked URL Box
        Surface(
            color = StudioWhite,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ClipperEmerald.copy(alpha = 0.35f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("${testTagPrefix}_result_url_box"),
        ) {
            Text(
                text = result.primaryUrl,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Medium,
                ),
                color = InkObsidian,
                modifier = Modifier.padding(12.dp),
            )
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TelemetryChip("Steps Automated", "${result.stepsAutomated}", ClipperMagenta, StudioWhite)
            TelemetryChip("Ads Blocked", "${result.adsBlockedCount}", ClipperRose, StudioWhite)
            if (result.overlaysClearedCount > 0) {
                TelemetryChip("Overlays Cleared", "${result.overlaysClearedCount}", ClipperAmber, StudioWhite)
            }
            if (result.downloadUrls.isNotEmpty()) {
                TelemetryChip("Downloads", "${result.downloadUrls.size}", ClipperCyan, StudioWhite)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { onCopyText(result.primaryUrl) },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .testTag("${testTagPrefix}_copy_result_button"),
            ) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("Copy URL"), maxLines = 1)
            }
            OutlinedButton(
                onClick = { onOpenBrowser(result.primaryUrl) },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
            ) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("Open Link"), maxLines = 1)
            }
        }

        if (onSendToDownloader != null && AutoStepCrawlerEngine.isSafeHttpUrl(result.primaryUrl)) {
            Button(
                onClick = { onSendToDownloader(result.primaryUrl) },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo, contentColor = StudioWhite),
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("Send to Downloader"))
            }
        }

        if (onInspectUnlockedUrl != null && AutoStepCrawlerEngine.isSafeHttpUrl(result.primaryUrl)) {
            OutlinedButton(
                onClick = { onInspectUnlockedUrl(result.primaryUrl) },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, ClipperCyan),
                modifier = Modifier.fillMaxWidth().height(46.dp),
            ) {
                Icon(Icons.Outlined.Code, contentDescription = null, tint = ClipperCyan, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text("Inspect Assets on Unlocked URL", color = ClipperCyan)
            }
        }

        // Extra Unlocked Code / Key / Script Blocks
        if (result.revealedSnippets.isNotEmpty()) {
            HorizontalDivider(color = ClipperEmerald.copy(alpha = 0.25f))
            Text(
                text = "Unlocked Code / Key Content (${result.revealedSnippets.size})",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = InkObsidian,
            )
            result.revealedSnippets.take(4).forEach { snip ->
                Surface(
                    color = Color(0xFF10131C),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${snip.kind.uppercase()} • ${snip.sourceHint.ifBlank { "unlocked" }}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                color = ClipperCyan,
                            )
                            Surface(
                                color = StudioWhite.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onCopyText(snip.content) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy code", tint = StudioWhite, modifier = Modifier.size(13.dp))
                                    Text(tr("Copy"), style = MaterialTheme.typography.labelSmall, color = StudioWhite)
                                }
                            }
                        }
                        Text(
                            text = snip.content.take(600),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                            color = StudioSnow,
                        )
                    }
                }
            }
        }

        // Additional discovered download URLs if multiple were unlocked
        if (result.downloadUrls.size > 1) {
            HorizontalDivider(color = ClipperEmerald.copy(alpha = 0.25f))
            Text(
                text = "Additional Unlocked Download Links (${result.downloadUrls.size})",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = InkObsidian,
            )
            result.downloadUrls.take(5).forEach { dlUrl ->
                Surface(
                    color = StudioWhite,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(0.75.dp, StudioBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onCopyText(dlUrl) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = dlUrl,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = InkObsidian,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy link", tint = ClipperIndigo, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun StepLogItemRow(log: AutomationStepLog) {
    val (bg, fg) = when (log.kind) {
        WallStepKind.STEP_VERIFIED,
        WallStepKind.DOWNLOAD_CAPTURED,
        WallStepKind.CODE_UNLOCKED,
        WallStepKind.DESTINATION_UNLOCKED,
        -> ClipperEmeraldSoft to ClipperEmerald
        WallStepKind.BUTTON_CLICKED, WallStepKind.FORM_SUBMITTED -> ClipperMagentaSoft to ClipperMagenta
        WallStepKind.TIMER_WAIT -> ClipperCyanSoft to ClipperCyan
        WallStepKind.OVERLAY_CLEARED, WallStepKind.CAPTCHA_PAUSE -> ClipperAmberSoft to ClipperAmber
        WallStepKind.ERROR -> ClipperRoseSoft to ClipperRose
        else -> ClipperIndigoSoft to ClipperIndigo
    }

    Surface(
        color = StudioSnow,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(0.75.dp, StudioBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = log.kind.badge,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = fg,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = log.title,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = InkObsidian,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "#${log.stepNumber}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                    color = InkSlate,
                )
            }
            Text(
                text = log.detail,
                style = MaterialTheme.typography.bodySmall,
                color = InkSlate,
            )
        }
    }
}

private suspend fun evaluateJsSuspending(
    webView: WebView,
    script: String,
): String? = suspendCancellableCoroutine { cont ->
    runCatching {
        webView.post {
            runCatching {
                webView.evaluateJavascript(script) { value ->
                    if (cont.isActive) cont.resume(value)
                }
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }.onFailure {
        if (cont.isActive) cont.resume(null)
    }
}
