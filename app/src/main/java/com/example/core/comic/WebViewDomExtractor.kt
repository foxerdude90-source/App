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
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONTokener
import kotlin.coroutines.resume

data class RenderedPageSnapshot(
    val finalUrl: String,
    val renderedHtml: String,
    val orderedVisualImageUrls: List<String>,
)

/**
 * Real headless on-device Android WebView DOM extractor for JavaScript-rendered / SPA comic,
 * manhwa, and web gallery pages.
 *
 * Loads the URL in an off-screen WebView, scrolls progressively to trigger IntersectionObserver
 * lazy-loaded images, then reads the hydrated `document.documentElement.outerHTML` and the exact
 * visual top-to-bottom `getBoundingClientRect().top` image URL order.
 */
object WebViewDomExtractor {

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun renderAndExtract(
        context: Context,
        url: String,
        timeoutMs: Long = 22_000L,
    ): RenderedPageSnapshot? = withContext(Dispatchers.Main) {
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val handler = Handler(Looper.getMainLooper())
                var finished = false
                val webView = WebView(context.applicationContext)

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
                    loadsImagesAutomatically = false
                    blockNetworkImage = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    userAgentString = ComicCrawlerEngine.MOBILE_USER_AGENT
                    cacheMode = WebSettings.LOAD_DEFAULT
                }

                webView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, finishedUrl: String) {
                        if (finished) return
                        // Trigger lazy-load scroll passes then extract hydrated DOM + visual image order
                        val scrollJs = """
                            (function() {
                              var h = Math.max(document.body ? document.body.scrollHeight : 0, 4000);
                              window.scrollTo(0, Math.floor(h * 0.35));
                              setTimeout(function(){ window.scrollTo(0, Math.floor(h * 0.70)); }, 350);
                              setTimeout(function(){ window.scrollTo(0, h); }, 700);
                            })();
                        """.trimIndent()
                        view.evaluateJavascript(scrollJs, null)

                        handler.postDelayed({
                            if (finished) return@postDelayed
                            extractDomFromWebView(view, finishedUrl, ::completeOnce)
                        }, 1600L)
                    }

                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError,
                    ) {
                        if (request.isForMainFrame) {
                            completeOnce(null)
                        }
                    }
                }

                webView.loadUrl(url)
            }
        }
    }

    private fun extractDomFromWebView(
        view: WebView,
        finalUrl: String,
        onDone: (RenderedPageSnapshot?) -> Unit,
    ) {
        val imgOrderJs = """
            (function() {
              var imgs = Array.prototype.slice.call(document.querySelectorAll('img'));
              var mapped = imgs.map(function(el, idx) {
                var r = el.getBoundingClientRect();
                var src = el.getAttribute('data-src') || el.getAttribute('data-original') ||
                          el.getAttribute('data-lazy-src') || el.getAttribute('data-url') ||
                          el.currentSrc || el.src || '';
                return { top: r ? (r.top + window.scrollY) : idx * 1000, idx: idx, url: src };
              }).filter(function(item) {
                return item.url && item.url.indexOf('http') === 0;
              });
              mapped.sort(function(a, b) {
                return (Math.abs(a.top - b.top) > 4) ? (a.top - b.top) : (a.idx - b.idx);
              });
              return JSON.stringify(mapped.map(function(i){ return i.url; }));
            })();
        """.trimIndent()

        view.evaluateJavascript(imgOrderJs) { rawImgJson ->
            val orderedUrls = parseJsStringArrayResult(rawImgJson)
            view.evaluateJavascript("document.documentElement.outerHTML") { rawHtmlResult ->
                val html = unquoteJsString(rawHtmlResult).orEmpty()
                if (html.isBlank()) {
                    onDone(null)
                } else {
                    onDone(
                        RenderedPageSnapshot(
                            finalUrl = finalUrl,
                            renderedHtml = html,
                            orderedVisualImageUrls = orderedUrls,
                        )
                    )
                }
            }
        }
    }

    private fun parseJsStringArrayResult(raw: String?): List<String> {
        val unquoted = unquoteJsString(raw) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(unquoted)
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.startsWith("http") } }.distinct()
        }.getOrDefault(emptyList())
    }

    private fun unquoteJsString(raw: String?): String? {
        if (raw.isNullOrBlank() || raw == "null") return null
        return runCatching {
            JSONTokener(raw).nextValue() as? String
        }.getOrNull()
    }
}
