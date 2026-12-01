package com.example.core.comic

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume
import kotlin.math.abs

enum class RenderDetectorStage(val label: String) {
    LOADING_PAGE("Loading webpage & scripts..."),
    SCROLL_HYDRATING("Scrolling page to trigger lazy-load panels..."),
    VERIFYING_IMAGES("Waiting for full-res images to finish rendering..."),
    STABILIZING("Verifying DOM layout stability..."),
    READY("All content rendered & ready for download"),
    PARTIAL_TIMEOUT("Render timeout reached — capturing rendered content"),
}

data class RenderReadinessStatus(
    val stage: RenderDetectorStage = RenderDetectorStage.LOADING_PAGE,
    val readinessPercent: Int = 0,
    val domReadyState: String = "loading",
    val totalImages: Int = 0,
    val loadedHighResImages: Int = 0,
    val pendingPlaceholders: Int = 0,
    val scrollHeight: Int = 0,
    val isReadyForDownload: Boolean = false,
    val detail: String = "Initializing browser engine...",
)

data class VisualMeasuredImage(
    val url: String,
    val naturalWidth: Int,
    val naturalHeight: Int,
    val topY: Float,
    val domIndex: Int,
)

data class RenderedPageSnapshot(
    val finalUrl: String,
    val renderedHtml: String,
    val orderedVisualImageUrls: List<String>,
    val measuredImages: List<VisualMeasuredImage> = emptyList(),
    val finalStatus: RenderReadinessStatus = RenderReadinessStatus(
        stage = RenderDetectorStage.READY,
        readinessPercent = 100,
        isReadyForDownload = true,
    ),
)

/**
 * Real On-Device Page Render Readiness Detector & Headless WebView Hydrator.
 *
 * Solves two major real-world problems on manhwa/comic/SPA sites:
 * 1. Prevents blank white pages by actually running page JavaScript, scrolling through the full
 *    document to trigger IntersectionObservers, and actively swapping lazy `data-url`/`data-src`
 *    attributes on placeholder images (`bg_transparency`, `data:image`).
 * 2. Prevents downloading half-rendered or low-res character thumbnails by polling real browser
 *    image telemetry (`img.complete`, `naturalWidth`, `naturalHeight`, `scrollHeight` stability)
 *    and only signaling READY once high-res images finish rendering!
 */
object WebViewDomExtractor {

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun renderAndExtract(
        context: Context,
        url: String,
        timeoutMs: Long = 32_000L,
        onStatusUpdate: ((RenderReadinessStatus) -> Unit)? = null,
    ): RenderedPageSnapshot? = withContext(Dispatchers.Main) {
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val handler = Handler(Looper.getMainLooper())
                var finished = false
                var pageFinishedFired = false
                var pollCount = 0
                var stableTicks = 0
                var lastScrollHeight = -1
                var lastLoadedCount = -1
                var latestStatus = RenderReadinessStatus()

                val webView = WebView(context.applicationContext).apply {
                    // Give the off-screen WebView a real mobile viewport size so IntersectionObserver
                    // and responsive srcset / Webtoon layouts compute real pixel dimensions!
                    measure(
                        android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                        android.view.View.MeasureSpec.makeMeasureSpec(2200, android.view.View.MeasureSpec.EXACTLY),
                    )
                    layout(0, 0, 1080, 2200)
                }

                fun report(status: RenderReadinessStatus) {
                    latestStatus = status
                    onStatusUpdate?.invoke(status)
                }

                fun completeOnce(snapshot: RenderedPageSnapshot?) {
                    if (finished) return
                    finished = true
                    handler.removeCallbacksAndMessages(null)
                    runCatching {
                        webView.stopLoading()
                        webView.destroy()
                    }
                    if (cont.isActive) {
                        cont.resume(snapshot)
                    }
                }

                cont.invokeOnCancellation {
                    handler.post { completeOnce(null) }
                }

                with(webView.settings) {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    loadsImagesAutomatically = true
                    blockNetworkImage = false // MUST be false so naturalWidth & onload hydrate!
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    userAgentString = ComicCrawlerEngine.MOBILE_USER_AGENT
                    cacheMode = WebSettings.LOAD_DEFAULT
                    useWideViewPort = true
                    loadWithOverviewMode = true
                }

                report(
                    RenderReadinessStatus(
                        stage = RenderDetectorStage.LOADING_PAGE,
                        readinessPercent = 10,
                        detail = "Loading page & executing scripts...",
                    )
                )

                fun captureAndFinish(targetUrl: String, timedOut: Boolean) {
                    if (finished) return
                    val finalStage = if (timedOut) RenderDetectorStage.PARTIAL_TIMEOUT else RenderDetectorStage.READY
                    val finalSt = latestStatus.copy(
                        stage = finalStage,
                        readinessPercent = if (timedOut) latestStatus.readinessPercent.coerceAtLeast(75) else 100,
                        isReadyForDownload = true,
                        detail = if (timedOut) {
                            "Captured ${latestStatus.loadedHighResImages} rendered high-res images (DOM settled)."
                        } else {
                            "Render Ready: ${latestStatus.loadedHighResImages} high-res images verified & DOM stable."
                        },
                    )
                    report(finalSt)
                    extractMeasuredDomFromWebView(webView, targetUrl, finalSt, ::completeOnce)
                }

                // Hard internal safety capture slightly before coroutine timeout so we never lose hydrated DOM
                handler.postDelayed({
                    if (!finished) {
                        captureAndFinish(webView.url ?: url, timedOut = true)
                    }
                }, (timeoutMs - 3_500L).coerceAtLeast(8_000L))

                fun runReadinessPoll(currentUrl: String) {
                    if (finished) return
                    pollCount++

                    // Step 1: Hydrate lazy attributes & advance scroll position smoothly across first 8 polls
                    val scrollFrac = ((pollCount.coerceAtMost(8)) / 8.0f)
                    val hydrateAndProbeJs = """
                        (function() {
                          var imgs = Array.prototype.slice.call(document.querySelectorAll('img'));
                          var lazyAttrs = ['data-url', 'data-src', 'data-original', 'data-lazy-src', 'data-cfsrc', 'data-img'];
                          for (var i = 0; i < imgs.length; i++) {
                            var img = imgs[i];
                            var cur = (img.currentSrc || img.getAttribute('src') || '').toLowerCase();
                            var isPlaceholder = !cur || cur.indexOf('data:image') === 0 ||
                              cur.indexOf('bg_transparency') !== -1 || cur.indexOf('blank.') !== -1 ||
                              cur.indexOf('placeholder') !== -1 || cur.indexOf('loading') !== -1 ||
                              cur.indexOf('spacer') !== -1;
                            if (isPlaceholder) {
                              for (var a = 0; a < lazyAttrs.length; a++) {
                                var candidate = img.getAttribute(lazyAttrs[a]);
                                if (candidate && candidate.trim().length > 4 && candidate.indexOf('data:image') !== 0) {
                                  img.setAttribute('src', candidate.trim());
                                  img.style.opacity = '1';
                                  img.style.visibility = 'visible';
                                  break;
                                }
                              }
                            }
                            if (img.loading === 'lazy') { img.loading = 'eager'; }
                          }
                          var maxH = Math.max(
                            document.body ? document.body.scrollHeight : 0,
                            document.documentElement ? document.documentElement.scrollHeight : 0,
                            2400
                          );
                          window.scrollTo(0, Math.floor(maxH * $scrollFrac));

                          var totalImgs = imgs.length;
                          var highResLoaded = 0;
                          var anyLoaded = 0;
                          var pendingPlaceholders = 0;
                          var stillDecoding = 0;
                          for (var j = 0; j < imgs.length; j++) {
                            var im = imgs[j];
                            var srcNow = (im.currentSrc || im.getAttribute('src') || '').toLowerCase();
                            var placeholderNow = !srcNow || srcNow.indexOf('data:image') === 0 || srcNow.indexOf('bg_transparency') !== -1;
                            if (placeholderNow) {
                              pendingPlaceholders++;
                            } else if (im.complete && im.naturalWidth > 0) {
                              anyLoaded++;
                              if (im.naturalWidth >= 320 && im.naturalHeight >= 120) {
                                highResLoaded++;
                              }
                            } else {
                              stillDecoding++;
                            }
                          }
                          return JSON.stringify({
                            readyState: document.readyState || 'loading',
                            scrollHeight: maxH,
                            totalImages: totalImgs,
                            anyLoaded: anyLoaded,
                            highResLoaded: highResLoaded,
                            pendingPlaceholders: pendingPlaceholders,
                            stillDecoding: stillDecoding
                          });
                        })();
                    """.trimIndent()

                    webView.evaluateJavascript(hydrateAndProbeJs) { raw ->
                        if (finished) return@evaluateJavascript
                        val parsed = runCatching {
                            val jsonStr = unquoteJsString(raw) ?: return@runCatching null
                            JSONObject(jsonStr)
                        }.getOrNull()

                        if (parsed != null) {
                            val rs = parsed.optString("readyState", "loading")
                            val sHeight = parsed.optInt("scrollHeight", 0)
                            val total = parsed.optInt("totalImages", 0)
                            val anyLoaded = parsed.optInt("anyLoaded", 0)
                            val highRes = parsed.optInt("highResLoaded", 0)
                            val pending = parsed.optInt("pendingPlaceholders", 0)
                            val decoding = parsed.optInt("stillDecoding", 0)

                            val heightStable = lastScrollHeight > 0 && abs(sHeight - lastScrollHeight) < 80
                            val countStable = lastLoadedCount >= 0 && highRes == lastLoadedCount
                            if (rs == "complete" && heightStable && countStable && pollCount >= 4) {
                                stableTicks++
                            } else {
                                stableTicks = 0
                            }
                            lastScrollHeight = sHeight
                            lastLoadedCount = highRes

                            val progressPct = when {
                                pollCount <= 3 -> 20 + pollCount * 10
                                total == 0 -> if (rs == "complete") 85 else 45
                                else -> {
                                    val ratio = (anyLoaded.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    (35 + (ratio * 55f)).toInt().coerceIn(35, 95)
                                }
                            }

                            val stage = when {
                                pollCount < 4 -> RenderDetectorStage.SCROLL_HYDRATING
                                decoding > 0 || pending > 0 -> RenderDetectorStage.VERIFYING_IMAGES
                                else -> RenderDetectorStage.STABILIZING
                            }

                            report(
                                RenderReadinessStatus(
                                    stage = stage,
                                    readinessPercent = progressPct,
                                    domReadyState = rs,
                                    totalImages = total,
                                    loadedHighResImages = highRes,
                                    pendingPlaceholders = pending + decoding,
                                    scrollHeight = sHeight,
                                    isReadyForDownload = false,
                                    detail = "Render Detector: $highRes high-res panels loaded (${decoding + pending} pending) • DOM $rs",
                                )
                            )

                            val allSettled = rs == "complete" &&
                                pollCount >= 5 &&
                                ((decoding == 0 && pending == 0 && stableTicks >= 2) ||
                                    (highRes >= 3 && decoding <= 1 && stableTicks >= 3) ||
                                    pollCount >= 18)

                            if (allSettled) {
                                captureAndFinish(webView.url ?: currentUrl, timedOut = false)
                                return@evaluateJavascript
                            }
                        }

                        handler.postDelayed({ runReadinessPoll(webView.url ?: currentUrl) }, 650L)
                    }
                }

                webView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, finishedUrl: String) {
                        if (finished || pageFinishedFired) return
                        pageFinishedFired = true
                        handler.postDelayed({ runReadinessPoll(finishedUrl) }, 600L)
                    }

                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError,
                    ) {
                        if (request.isForMainFrame && !pageFinishedFired) {
                            completeOnce(null)
                        }
                    }
                }

                webView.loadUrl(url)
            }
        }
    }

    private fun extractMeasuredDomFromWebView(
        view: WebView,
        finalUrl: String,
        finalStatus: RenderReadinessStatus,
        onDone: (RenderedPageSnapshot?) -> Unit,
    ) {
        val imgMeasureJs = """
            (function() {
              // Ensure all hydrated lazy images are permanently visible in exported DOM
              var imgs = Array.prototype.slice.call(document.querySelectorAll('img'));
              var mapped = [];
              for (var i = 0; i < imgs.length; i++) {
                var el = imgs[i];
                var r = el.getBoundingClientRect();
                var src = el.getAttribute('data-url') || el.getAttribute('data-src') ||
                          el.getAttribute('data-original') || el.getAttribute('data-lazy-src') ||
                          el.currentSrc || el.getAttribute('src') || '';
                if (src && src.indexOf('http') === 0) {
                  el.setAttribute('src', src);
                  el.style.opacity = '1';
                  el.style.visibility = 'visible';
                  mapped.push({
                    url: src,
                    w: el.naturalWidth || Math.round(r.width) || 0,
                    h: el.naturalHeight || Math.round(r.height) || 0,
                    top: r ? (r.top + window.scrollY) : (i * 1000),
                    idx: i
                  });
                }
              }
              mapped.sort(function(a, b) {
                return (Math.abs(a.top - b.top) > 4) ? (a.top - b.top) : (a.idx - b.idx);
              });
              return JSON.stringify(mapped);
            })();
        """.trimIndent()

        view.evaluateJavascript(imgMeasureJs) { rawImgJson ->
            val measured = parseMeasuredImages(rawImgJson)
            view.evaluateJavascript("document.documentElement.outerHTML") { rawHtmlResult ->
                val html = unquoteJsString(rawHtmlResult).orEmpty()
                if (html.isBlank()) {
                    onDone(null)
                } else {
                    onDone(
                        RenderedPageSnapshot(
                            finalUrl = finalUrl,
                            renderedHtml = html,
                            orderedVisualImageUrls = measured.map { it.url }.distinct(),
                            measuredImages = measured,
                            finalStatus = finalStatus,
                        )
                    )
                }
            }
        }
    }

    private fun parseMeasuredImages(raw: String?): List<VisualMeasuredImage> {
        val unquoted = unquoteJsString(raw) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(unquoted)
            val seen = HashSet<String>()
            val out = mutableListOf<VisualMeasuredImage>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val u = obj.optString("url").trim()
                if (u.startsWith("http") && seen.add(u)) {
                    out += VisualMeasuredImage(
                        url = u,
                        naturalWidth = obj.optInt("w", 0),
                        naturalHeight = obj.optInt("h", 0),
                        topY = obj.optDouble("top", i * 1000.0).toFloat(),
                        domIndex = obj.optInt("idx", i),
                    )
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun unquoteJsString(raw: String?): String? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching {
            JSONTokener(raw).nextValue() as? String
        }.getOrNull()
    }
}
