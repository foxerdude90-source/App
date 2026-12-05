package com.example.core.bypass

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.URLDecoder
import java.util.Base64
import java.util.Collections
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Real dual-stack Link Unshortener & Headless Browser Bypass Engine for Android:
 *
 * 1. **Fast HTTP Redirect & HTML/Base64 Scraper** (Android native equivalent of `requests+BS4` / `axios+cheerio`):
 *    - Traces `301/302/303/307/308` Location headers hop-by-hop with status codes & latency.
 *    - Extracts target URLs from query parameters (`?url=`, `?target=`, `?dest=`, `?u=`, etc.),
 *      `<meta http-equiv="refresh">`, JS location statements, JSON payloads in `<script>` tags,
 *      and Base64-encoded `http(s)://` strings (`aHR0cHM6Ly...` / `atob("...")`).
 *
 * 2. **Invisible Headless Chromium Browser** (Android native equivalent of Playwright / Puppeteer):
 *    - Spins up a real offscreen Android Chromium `WebView` with JS enabled and popups blocked.
 *    - Intercepts & blocks third-party ad networks, popunders, and trackers via `shouldInterceptRequest`.
 *    - Hooks `window.fetch` and `XMLHttpRequest` to capture destination URLs returned inside JSON APIs.
 *    - Waits out JS countdown timers while continuously scanning live DOM & `<script>` elements.
 */
object LinkBypassEngine {

    private const val CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val noRedirectClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(14, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    private val redirectParamKeys = setOf(
        "url", "u", "target", "dest", "destination", "redirect", "redirect_url",
        "next", "go", "link", "to", "out", "r", "continue", "href", "q",
    )

    private val metaRefreshRegex = Regex(
        """<meta[^>]*http-equiv\s*=\s*["']?refresh["']?[^>]*content\s*=\s*["'][^"']*url\s*=\s*([^"'\s>]+)["']""",
        setOf(RegexOption.IGNORE_CASE),
    )

    private val jsRedirectRegex = Regex(
        """(?:window\.location(?:\.href)?|location\.href|top\.location(?:\.href)?|location\.replace|location\.assign)\s*(?:=|\()\s*["'](https?://[^"'\s<>]+)["']""",
        setOf(RegexOption.IGNORE_CASE),
    )

    private val jsonTargetUrlRegex = Regex(
        """["'](?:url|target|destination|redirect|redirect_url|final_url|download_url|direct_url|link|href|go)["']\s*:\s*["'](https?:\\?/\\?/[^"'\s<>]+)["']""",
        setOf(RegexOption.IGNORE_CASE),
    )

    // Matches Base64 strings that decode to "https://" ("aHR0cHM6Ly") or "http://" ("aHR0cDovLw")
    private val base64HttpRegex = Regex(
        """(aHR0c(?:HM6Ly|DovLw)[A-Za-z0-9+/_=-]{8,512})""",
    )

    private val atobCallRegex = Regex(
        """atob\(\s*["']([A-Za-z0-9+/=_-]{12,512})["']\s*\)""",
        setOf(RegexOption.IGNORE_CASE),
    )

    private val jsGateIndicators = listOf(
        "please wait",
        "getting link",
        "get link",
        "countdown",
        "skip ad",
        "redirecting in",
        "seconds remaining",
        "enable javascript",
        "just a moment",
        "verify you are human",
        "click here to continue",
        "generate link",
        "link is almost ready",
    )

    suspend fun bypassLink(
        context: Context,
        rawUrl: String,
        stackMode: BypassStackMode,
        blockAdsAndTrackers: Boolean = true,
        blockHeavyMedia: Boolean = true,
        headlessTimeoutSec: Int = 10,
        onStatusUpdate: (String) -> Unit = {},
    ): LinkBypassResult {
        val startedMs = SystemClock.elapsedRealtime()
        val normalizedUrl = normalizeInputUrl(rawUrl)
            ?: throw IllegalArgumentException("Please enter a valid http:// or https:// URL.")

        if (stackMode == BypassStackMode.HEADLESS_BROWSER || stackMode == BypassStackMode.AUTO_STEP_CRAWLER) {
            onStatusUpdate("Launching headless Chromium WebView...")
            return runHeadlessChromiumBypass(
                context = context,
                startUrl = normalizedUrl,
                initialHops = emptyList(),
                initialSignals = emptyList(),
                blockAds = blockAdsAndTrackers,
                blockHeavyMedia = blockHeavyMedia,
                timeoutSec = headlessTimeoutSec.coerceIn(4, 20),
                startedMs = startedMs,
                onStatusUpdate = onStatusUpdate,
            )
        }

        // Step 1: Fast HTTP Redirect Follower & HTML/Base64 Scraper
        onStatusUpdate("Tracing HTTP redirects & inspecting raw HTML...")
        val fastResult = runFastHttpAndHtmlScraper(
            startUrl = normalizedUrl,
            onStatusUpdate = onStatusUpdate,
        )

        // If user chose AUTO_HYBRID and a JS countdown / interstitial wall was detected, escalate automatically!
        val shouldEscalateToHeadless = stackMode == BypassStackMode.AUTO_HYBRID &&
            (fastResult.detectedJsChallenge || fastResult.cleanFinalUrl == normalizedUrl) &&
            !isRobolectricRuntime()

        if (shouldEscalateToHeadless) {
            onStatusUpdate("JS timer / challenge detected — escalating to headless Chromium...")
            val headlessResult = runHeadlessChromiumBypass(
                context = context,
                startUrl = fastResult.rawFinalUrl,
                initialHops = fastResult.hops,
                initialSignals = fastResult.signals,
                blockAds = blockAdsAndTrackers,
                blockHeavyMedia = blockHeavyMedia,
                timeoutSec = headlessTimeoutSec.coerceIn(4, 20),
                startedMs = startedMs,
                onStatusUpdate = onStatusUpdate,
            )
            return headlessResult.copy(
                originalUrl = normalizedUrl,
                stackUsed = BypassStackMode.AUTO_HYBRID,
            )
        }

        return fastResult.copy(
            totalLatencyMs = (SystemClock.elapsedRealtime() - startedMs).coerceAtLeast(1L),
        )
    }

    /**
     * Pure JVM-testable fast redirect follower & HTML/DOM/Base64 scraper.
     */
    suspend fun runFastHttpAndHtmlScraper(
        startUrl: String,
        maxHops: Int = 15,
        onStatusUpdate: (String) -> Unit = {},
    ): LinkBypassResult = withContext(Dispatchers.IO) {
        val startedMs = SystemClock.elapsedRealtime()
        val hops = mutableListOf<RedirectHop>()
        val signals = mutableListOf<InterceptedSignal>()
        var currentUrl = startUrl
        val visited = mutableSetOf<String>()
        var lastHtml = ""
        var jsChallengeDetected = false

        // First check if the input URL itself wraps a direct URL in a query parameter
        extractTargetFromQueryParams(currentUrl).forEach { extracted ->
            signals.add(
                InterceptedSignal(
                    source = SignalSource.QUERY_PARAM,
                    extractedUrl = extracted,
                    detail = "Decoded target from query parameter",
                ),
            )
        }

        var hopIndex = 0
        while (hopIndex < maxHops && visited.add(currentUrl)) {
            hopIndex++
            onStatusUpdate("Hop #$hopIndex: ${AdTrackerBlocklist.extractHost(currentUrl) ?: currentUrl}")
            val hopStart = SystemClock.elapsedRealtime()

            val request = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", CHROME_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .get()
                .build()

            val response = try {
                noRedirectClient.newCall(request).execute()
            } catch (e: Exception) {
                hops.add(
                    RedirectHop(
                        index = hopIndex,
                        url = currentUrl,
                        statusCode = 0,
                        latencyMs = SystemClock.elapsedRealtime() - hopStart,
                        note = "Network error: ${e.message ?: "connection failed"}",
                    ),
                )
                break
            }

            response.use { res ->
                val status = res.code
                val contentType = res.header("Content-Type").orEmpty().substringBefore(';').trim()
                val locationHeader = res.header("Location")?.trim()
                val hopLatency = SystemClock.elapsedRealtime() - hopStart

                if (status in 300..399 && !locationHeader.isNullOrBlank()) {
                    val resolvedNext = resolveRelativeUrl(currentUrl, locationHeader)
                    hops.add(
                        RedirectHop(
                            index = hopIndex,
                            url = currentUrl,
                            statusCode = status,
                            contentType = contentType,
                            latencyMs = hopLatency,
                            note = "Redirect -> ${AdTrackerBlocklist.extractHost(resolvedNext) ?: resolvedNext}",
                        ),
                    )
                    signals.add(
                        InterceptedSignal(
                            source = SignalSource.HTTP_LOCATION,
                            extractedUrl = resolvedNext,
                            detail = "HTTP $status Location header",
                        ),
                    )
                    currentUrl = resolvedNext
                } else {
                    val bodyStr = if (contentType.contains("html", ignoreCase = true) ||
                        contentType.contains("text", ignoreCase = true) ||
                        contentType.contains("json", ignoreCase = true) ||
                        contentType.isBlank()
                    ) {
                        runCatching { res.body?.string()?.take(250_000).orEmpty() }.getOrDefault("")
                    } else {
                        ""
                    }
                    lastHtml = bodyStr
                    hops.add(
                        RedirectHop(
                            index = hopIndex,
                            url = currentUrl,
                            statusCode = status,
                            contentType = contentType,
                            latencyMs = hopLatency,
                            note = if (bodyStr.isNotEmpty()) "HTML/Payload (${bodyStr.length} chars)" else "Direct resource",
                        ),
                    )

                    if (bodyStr.isNotBlank()) {
                        val htmlAnalysis = analyzeRawHtmlForTargets(currentUrl, bodyStr)
                        signals.addAll(htmlAnalysis.signals)
                        jsChallengeDetected = htmlAnalysis.looksLikeJsChallenge

                        // Follow instant meta-refresh or immediate JS redirect hops once if on a different URL
                        val immediateNext = htmlAnalysis.signals.firstOrNull {
                            it.source == SignalSource.META_REFRESH || it.source == SignalSource.JS_NAVIGATION
                        }?.extractedUrl
                        if (!immediateNext.isNullOrBlank() && immediateNext != currentUrl && !visited.contains(immediateNext)) {
                            currentUrl = immediateNext
                            continue
                        }
                    }
                    break
                }
            }
        }

        val bestRawUrl = selectBestExtractedUrl(startUrl, currentUrl, signals)
        val (cleanUrl, strippedParams) = AdTrackerBlocklist.stripTrackingParams(bestRawUrl)

        val summary = buildString {
            append("Resolved in ${hops.size} hop(s)")
            if (signals.isNotEmpty()) append(" • ${signals.size} signal(s) extracted")
            if (strippedParams.isNotEmpty()) append(" • ${strippedParams.size} tracker param(s) stripped")
            if (jsChallengeDetected) append(" • JS timer/wall detected")
        }

        LinkBypassResult(
            originalUrl = startUrl,
            rawFinalUrl = bestRawUrl,
            cleanFinalUrl = cleanUrl,
            stackUsed = BypassStackMode.FAST_HTTP_SCRAPER,
            totalLatencyMs = (SystemClock.elapsedRealtime() - startedMs).coerceAtLeast(1L),
            hops = hops,
            signals = signals.distinctBy { "${it.source}:${it.extractedUrl}" },
            blockedRequestCount = 0,
            blockedDomains = emptyList(),
            strippedTrackingParams = strippedParams,
            detectedJsChallenge = jsChallengeDetected,
            summary = summary,
        )
    }

    data class HtmlTargetAnalysis(
        val signals: List<InterceptedSignal>,
        val looksLikeJsChallenge: Boolean,
    )

    /**
     * Pure deterministic HTML & Script parser (extracts meta-refresh, JS redirects, JSON URLs,
     * Base64-encoded `http(s)://` payloads, and `atob(...)` calls).
     */
    fun analyzeRawHtmlForTargets(pageUrl: String, html: String): HtmlTargetAnalysis {
        val signals = mutableListOf<InterceptedSignal>()
        val pageHost = AdTrackerBlocklist.extractHost(pageUrl).orEmpty()

        // 1. <meta http-equiv="refresh" content="0;url=...">
        metaRefreshRegex.find(html)?.groupValues?.getOrNull(1)?.let { target ->
            val resolved = resolveRelativeUrl(pageUrl, target.trim('\'', '"'))
            if (isValidHttpUrl(resolved) && !AdTrackerBlocklist.isBlockedUrl(resolved)) {
                signals.add(
                    InterceptedSignal(
                        source = SignalSource.META_REFRESH,
                        extractedUrl = resolved,
                        detail = "Extracted from <meta http-equiv=\"refresh\">",
                    ),
                )
            }
        }

        // 2. JavaScript location redirects
        jsRedirectRegex.findAll(html).take(6).forEach { match ->
            val target = unescapeJsonUrl(match.groupValues[1])
            if (isValidHttpUrl(target) && !AdTrackerBlocklist.isBlockedUrl(target)) {
                signals.add(
                    InterceptedSignal(
                        source = SignalSource.JS_NAVIGATION,
                        extractedUrl = target,
                        detail = "Extracted from JS location redirect",
                    ),
                )
            }
        }

        // 3. Base64-encoded https:// or http:// payloads (e.g. aHR0cHM6Ly...)
        base64HttpRegex.findAll(html).take(12).forEach { match ->
            val decoded = decodeBase64UrlCandidate(match.groupValues[1])
            if (decoded != null && !AdTrackerBlocklist.isBlockedUrl(decoded)) {
                signals.add(
                    InterceptedSignal(
                        source = SignalSource.BASE64_DECODED,
                        extractedUrl = decoded,
                        detail = "Decoded Base64 payload (${match.groupValues[1].take(16)}...)",
                    ),
                )
            }
        }

        // 4. atob("...") calls
        atobCallRegex.findAll(html).take(10).forEach { match ->
            val decoded = decodeBase64UrlCandidate(match.groupValues[1])
            if (decoded != null && !AdTrackerBlocklist.isBlockedUrl(decoded)) {
                signals.add(
                    InterceptedSignal(
                        source = SignalSource.BASE64_DECODED,
                        extractedUrl = decoded,
                        detail = "Decoded atob() script string",
                    ),
                )
            }
        }

        // 5. JSON keys inside <script> blocks ("url", "destination", "target", "redirect", etc.)
        jsonTargetUrlRegex.findAll(html).take(12).forEach { match ->
            val candidate = unescapeJsonUrl(match.groupValues[1])
            val host = AdTrackerBlocklist.extractHost(candidate).orEmpty()
            if (isValidHttpUrl(candidate) && !AdTrackerBlocklist.isBlockedUrl(candidate) && host != pageHost) {
                signals.add(
                    InterceptedSignal(
                        source = SignalSource.SCRIPT_URL,
                        extractedUrl = candidate,
                        detail = "Matched JSON key URL in <script>",
                    ),
                )
            }
        }

        val lowerHtml = html.lowercase(Locale.US)
        val hasJsGateWords = jsGateIndicators.any { lowerHtml.contains(it) }
        val isTinyJsShell = html.length < 4000 && lowerHtml.contains("<script") && signals.isEmpty()

        return HtmlTargetAnalysis(
            signals = signals.distinctBy { "${it.source}:${it.extractedUrl}" },
            looksLikeJsChallenge = hasJsGateWords || isTinyJsShell,
        )
    }

    /**
     * Extracts embedded target URLs from common redirect query parameters (`?url=`, `?u=`, `?dest=`, etc.),
     * including both URL-encoded and Base64-encoded values.
     */
    fun extractTargetFromQueryParams(url: String): List<String> {
        val found = mutableListOf<String>()
        runCatching {
            val query = URI(url).rawQuery ?: return emptyList()
            query.split('&').forEach { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) return@forEach
                val key = pair.substring(0, idx).lowercase(Locale.US)
                if (key !in redirectParamKeys) return@forEach
                val rawVal = pair.substring(idx + 1)
                val decodedVal = runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal).trim()
                if (isValidHttpUrl(decodedVal) && !AdTrackerBlocklist.isBlockedUrl(decodedVal)) {
                    found.add(decodedVal)
                } else {
                    decodeBase64UrlCandidate(decodedVal)?.let { b64Url ->
                        if (!AdTrackerBlocklist.isBlockedUrl(b64Url)) {
                            found.add(b64Url)
                        }
                    }
                }
            }
        }
        return found.distinct()
    }

    fun decodeBase64UrlCandidate(raw: String): String? {
        val cleaned = raw.trim().replace('-', '+').replace('_', '/')
        if (cleaned.length < 10) return null
        val padded = cleaned + "=".repeat((4 - cleaned.length % 4) % 4)
        val decoded = runCatching {
            String(Base64.getDecoder().decode(padded), Charsets.UTF_8).trim()
        }.getOrNull() ?: return null
        val extracted = Regex("""https?://[^\s"'<>]+""").find(decoded)?.value ?: return null
        return if (isValidHttpUrl(extracted)) extracted else null
    }

    /**
     * Launches a real invisible offscreen Android Chromium `WebView` to execute JS, block third-party
     * ad/tracker requests, intercept `fetch()`/`XHR` JSON responses, wait out countdown timers, and
     * extract the clean direct destination URL.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun runHeadlessChromiumBypass(
        context: Context,
        startUrl: String,
        initialHops: List<RedirectHop>,
        initialSignals: List<InterceptedSignal>,
        blockAds: Boolean,
        blockHeavyMedia: Boolean,
        timeoutSec: Int,
        startedMs: Long,
        onStatusUpdate: (String) -> Unit,
    ): LinkBypassResult {
        val hops = Collections.synchronizedList(initialHops.toMutableList())
        val signals = Collections.synchronizedList(initialSignals.toMutableList())
        val blockedDomains = Collections.synchronizedSet(linkedSetOf<String>())
        val blockedCount = AtomicInteger(0)
        val currentPageUrl = AtomicReference(startUrl)
        val originHost = AdTrackerBlocklist.extractHost(startUrl).orEmpty()

        val xhrSnifferJs = """
            (function() {
              if (window.__clipperHooked) return;
              window.__clipperHooked = true;
              const urlRx = /https?:\/\/[^\s"'<>\\]+/g;
              function scanPayload(source, txt) {
                if (!txt || typeof txt !== 'string') return;
                const matches = txt.match(urlRx);
                if (matches && window.ClipperBypassBridge) {
                  matches.slice(0, 8).forEach(function(u) {
                    window.ClipperBypassBridge.onXhrUrlFound(source, u);
                  });
                }
              }
              const origFetch = window.fetch;
              if (origFetch) {
                window.fetch = function() {
                  return origFetch.apply(this, arguments).then(function(resp) {
                    try {
                      const ct = (resp.headers && resp.headers.get('content-type')) || '';
                      if (ct.indexOf('json') !== -1 || ct.indexOf('text') !== -1) {
                        resp.clone().text().then(function(t) { scanPayload('fetch', t); }).catch(function(){});
                      }
                    } catch (e) {}
                    return resp;
                  });
                };
              }
              const origOpen = XMLHttpRequest.prototype.open;
              const origSend = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.open = function(m, u) {
                this.__clipperUrl = u;
                return origOpen.apply(this, arguments);
              };
              XMLHttpRequest.prototype.send = function() {
                this.addEventListener('load', function() {
                  try {
                    if (this.responseText) scanPayload('xhr:' + (this.__clipperUrl || ''), this.responseText);
                  } catch (e) {}
                });
                return origSend.apply(this, arguments);
              };
            })();
        """.trimIndent()

        val domInspectorJs = """
            (function() {
              try {
                const out = { href: window.location.href || '', links: [], scripts: [] };
                const anchors = document.querySelectorAll('a[href], button[data-url], [data-href]');
                for (let i = 0; i < Math.min(anchors.length, 40); i++) {
                  const el = anchors[i];
                  const href = el.getAttribute('href') || el.getAttribute('data-url') || el.getAttribute('data-href') || '';
                  const txt = (el.innerText || '').trim().toLowerCase();
                  if (/^https?:\/\//i.test(href)) {
                    out.links.push({ url: href, text: txt.slice(0, 40) });
                  }
                }
                const scripts = document.querySelectorAll('script');
                for (let i = 0; i < Math.min(scripts.length, 20); i++) {
                  const s = (scripts[i].textContent || '').slice(0, 8000);
                  if (s.indexOf('http') !== -1 || s.indexOf('aHR0c') !== -1) {
                    out.scripts.push(s);
                  }
                }
                if (window.ClipperBypassBridge) {
                  window.ClipperBypassBridge.onDomSnapshot(JSON.stringify(out));
                }
              } catch (e) {}
            })();
        """.trimIndent()

        var webView: WebView? = null
        try {
            webView = withContext(Dispatchers.Main) {
                WebView(context.applicationContext).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    settings.setSupportMultipleWindows(false)
                    settings.loadsImagesAutomatically = !blockHeavyMedia
                    settings.blockNetworkImage = blockHeavyMedia
                    settings.userAgentString = CHROME_UA
                    settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    layout(0, 0, 1080, 1920)

                    addJavascriptInterface(
                        object {
                            @JavascriptInterface
                            fun onXhrUrlFound(source: String, foundUrl: String) {
                                val cleaned = unescapeJsonUrl(foundUrl)
                                val foundHost = AdTrackerBlocklist.extractHost(cleaned).orEmpty()
                                if (isValidHttpUrl(cleaned) &&
                                    !AdTrackerBlocklist.isBlockedUrl(cleaned) &&
                                    foundHost != originHost
                                ) {
                                    signals.add(
                                        InterceptedSignal(
                                            source = SignalSource.XHR_FETCH_JSON,
                                            extractedUrl = cleaned,
                                            detail = "Captured via $source JSON response",
                                        ),
                                    )
                                }
                            }

                            @JavascriptInterface
                            fun onDomSnapshot(json: String) {
                                runCatching {
                                    val obj = org.json.JSONObject(json)
                                    val liveHref = obj.optString("href")
                                    if (isValidHttpUrl(liveHref)) {
                                        currentPageUrl.set(liveHref)
                                    }
                                    val links = obj.optJSONArray("links")
                                    if (links != null) {
                                        for (i in 0 until links.length()) {
                                            val item = links.optJSONObject(i) ?: continue
                                            val href = item.optString("url")
                                            val text = item.optString("text")
                                            val host = AdTrackerBlocklist.extractHost(href).orEmpty()
                                            val isActionCta = text.contains("get link") ||
                                                text.contains("continue") ||
                                                text.contains("proceed") ||
                                                text.contains("skip") ||
                                                text.contains("download") ||
                                                text.contains("go to")
                                            if (isValidHttpUrl(href) &&
                                                !AdTrackerBlocklist.isBlockedUrl(href) &&
                                                host != originHost &&
                                                isActionCta
                                            ) {
                                                signals.add(
                                                    InterceptedSignal(
                                                        source = SignalSource.DOM_ANCHOR,
                                                        extractedUrl = href,
                                                        detail = "Matched DOM CTA \"$text\"",
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                    val scripts = obj.optJSONArray("scripts")
                                    if (scripts != null) {
                                        for (i in 0 until scripts.length()) {
                                            val scriptBody = scripts.optString(i)
                                            val parsed = analyzeRawHtmlForTargets(liveHref.ifBlank { startUrl }, scriptBody)
                                            signals.addAll(parsed.signals)
                                        }
                                    }
                                }
                            }
                        },
                        "ClipperBypassBridge",
                    )

                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): WebResourceResponse? {
                            val reqUrl = request?.url?.toString() ?: return null
                            if (blockAds && AdTrackerBlocklist.isBlockedUrl(reqUrl)) {
                                blockedCount.incrementAndGet()
                                AdTrackerBlocklist.extractHost(reqUrl)?.let { blockedDomains.add(it) }
                                return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                            }
                            if (blockHeavyMedia) {
                                val lower = reqUrl.lowercase(Locale.US)
                                if (lower.endsWith(".woff2") || lower.endsWith(".woff") ||
                                    lower.endsWith(".mp4") || lower.endsWith(".webm") ||
                                    lower.endsWith(".gif")
                                ) {
                                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                }
                            }
                            return super.shouldInterceptRequest(view, request)
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val nextUrl = request?.url?.toString() ?: return false
                            if (blockAds && AdTrackerBlocklist.isBlockedUrl(nextUrl)) {
                                blockedCount.incrementAndGet()
                                AdTrackerBlocklist.extractHost(nextUrl)?.let { blockedDomains.add(it) }
                                return true
                            }
                            currentPageUrl.set(nextUrl)
                            hops.add(
                                RedirectHop(
                                    index = hops.size + 1,
                                    url = nextUrl,
                                    statusCode = 302,
                                    note = "Headless JS navigation",
                                ),
                            )
                            return false
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            super.onPageStarted(view, url, favicon)
                            if (!url.isNullOrBlank()) {
                                currentPageUrl.set(url)
                            }
                            view?.evaluateJavascript(xhrSnifferJs, null)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            if (!url.isNullOrBlank()) {
                                currentPageUrl.set(url)
                            }
                            view?.evaluateJavascript(xhrSnifferJs, null)
                            view?.evaluateJavascript(domInspectorJs, null)
                        }
                    }

                    loadUrl(startUrl)
                }
            }

            // Wait out JS countdown timers & inspect DOM/XHR every 1 second up to timeoutSec
            for (sec in 1..timeoutSec) {
                delay(1000L)
                val liveUrl = currentPageUrl.get()
                val liveHost = AdTrackerBlocklist.extractHost(liveUrl).orEmpty()
                onStatusUpdate(
                    "Headless Chromium (${sec}s/${timeoutSec}s) • Blocked ${blockedCount.get()} ad/tracker reqs",
                )
                withContext(Dispatchers.Main) {
                    runCatching {
                        webView?.evaluateJavascript(xhrSnifferJs, null)
                        webView?.evaluateJavascript(domInspectorJs, null)
                    }
                }
                // Stop early if headless browser already navigated away from the shortener domain
                if (liveHost.isNotBlank() && liveHost != originHost && !AdTrackerBlocklist.isBlockedUrl(liveUrl)) {
                    delay(450L)
                    break
                }
                // Also stop early if an explicit XHR JSON or DOM CTA target was captured after 3s
                if (sec >= 3 && signals.any { it.source == SignalSource.XHR_FETCH_JSON || it.source == SignalSource.DOM_ANCHOR }) {
                    break
                }
            }
        } finally {
            withContext(Dispatchers.Main) {
                runCatching {
                    webView?.stopLoading()
                    webView?.loadUrl("about:blank")
                    webView?.removeAllViews()
                    webView?.destroy()
                }
            }
        }

        val finalSignals = signals.distinctBy { "${it.source}:${it.extractedUrl}" }
        val finalHops = hops.toList().ifEmpty {
            listOf(
                RedirectHop(
                    index = 1,
                    url = currentPageUrl.get(),
                    statusCode = 200,
                    note = "Headless Chromium settled",
                ),
            )
        }
        val bestRawUrl = selectBestExtractedUrl(startUrl, currentPageUrl.get(), finalSignals)
        val (cleanUrl, strippedParams) = AdTrackerBlocklist.stripTrackingParams(bestRawUrl)
        val blockedCountVal = blockedCount.get()

        val summary = buildString {
            append("Headless Chromium settled")
            if (blockedCountVal > 0) append(" • Blocked $blockedCountVal ad/tracker request(s)")
            if (finalSignals.isNotEmpty()) append(" • ${finalSignals.size} signal(s) extracted")
            if (strippedParams.isNotEmpty()) append(" • ${strippedParams.size} tracker param(s) stripped")
        }

        return LinkBypassResult(
            originalUrl = startUrl,
            rawFinalUrl = bestRawUrl,
            cleanFinalUrl = cleanUrl,
            stackUsed = BypassStackMode.HEADLESS_BROWSER,
            totalLatencyMs = (SystemClock.elapsedRealtime() - startedMs).coerceAtLeast(1L),
            hops = finalHops,
            signals = finalSignals,
            blockedRequestCount = blockedCountVal,
            blockedDomains = blockedDomains.toList().take(25),
            strippedTrackingParams = strippedParams,
            detectedJsChallenge = true,
            summary = summary,
        )
    }

    private fun selectBestExtractedUrl(
        startUrl: String,
        settledUrl: String,
        signals: List<InterceptedSignal>,
    ): String {
        val originHost = AdTrackerBlocklist.extractHost(startUrl).orEmpty()
        val settledHost = AdTrackerBlocklist.extractHost(settledUrl).orEmpty()
        if (settledUrl != startUrl && settledHost.isNotBlank() && settledHost != originHost && !AdTrackerBlocklist.isBlockedUrl(settledUrl)) {
            return settledUrl
        }
        val priorityOrder = listOf(
            SignalSource.XHR_FETCH_JSON,
            SignalSource.DOM_ANCHOR,
            SignalSource.BASE64_DECODED,
            SignalSource.META_REFRESH,
            SignalSource.JS_NAVIGATION,
            SignalSource.QUERY_PARAM,
            SignalSource.SCRIPT_URL,
            SignalSource.HTTP_LOCATION,
        )
        for (source in priorityOrder) {
            val hit = signals.firstOrNull { sig ->
                sig.source == source &&
                    AdTrackerBlocklist.extractHost(sig.extractedUrl).orEmpty() != originHost &&
                    !AdTrackerBlocklist.isBlockedUrl(sig.extractedUrl)
            }
            if (hit != null) return hit.extractedUrl
        }
        return settledUrl
    }

    fun normalizeInputUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return if (isValidHttpUrl(withScheme)) withScheme else null
    }

    private fun isValidHttpUrl(candidate: String): Boolean {
        val trimmed = candidate.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            return false
        }
        return runCatching {
            val uri = URI(trimmed)
            !uri.host.isNullOrBlank() && uri.host.contains('.')
        }.getOrDefault(false)
    }

    private fun resolveRelativeUrl(baseUrl: String, target: String): String {
        return runCatching {
            URI(baseUrl).resolve(target).toString()
        }.getOrDefault(target)
    }

    private fun unescapeJsonUrl(raw: String): String {
        return raw
            .replace("\\/", "/")
            .replace("\\u0026", "&")
            .replace("\\u003d", "=")
            .replace("\\u002f", "/")
            .trimEnd('"', '\'', ')', ']', '}', ',', ';')
    }

    private fun isRobolectricRuntime(): Boolean {
        return Build.FINGERPRINT?.equals("robolectric", ignoreCase = true) == true
    }
}
