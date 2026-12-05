package com.example.core.bypass

import android.net.Uri
import java.util.Locale

enum class BypassStackMode(
    val label: String,
    val badge: String,
    val description: String,
) {
    AUTO_HYBRID(
        label = "Auto Smart Stack",
        badge = "HTTP -> HEADLESS",
        description = "Runs fast HTTP redirect & HTML/Base64 scraper first, and automatically escalates to Headless Chromium if JS timers or ad-walls are detected.",
    ),
    FAST_HTTP_SCRAPER(
        label = "Fast Redirect & HTML",
        badge = "OKHTTP + DOM",
        description = "Lightweight hop-by-hop redirect follower + raw HTML, meta-refresh, query & Base64 scraper (equivalent to requests+BeautifulSoup / axios+cheerio).",
    ),
    HEADLESS_BROWSER(
        label = "Headless Browser (JS)",
        badge = "CHROMIUM V8",
        description = "Real invisible Chromium WebView executing JavaScript, waiting out timers, blocking third-party ad/tracker networks, and sniffing XHR/Fetch JSON.",
    ),
    AUTO_STEP_CRAWLER(
        label = "Auto-Step Crawler",
        badge = "AUTO AGENT",
        description = "Autonomously crawls multi-step ad walls, scrolls rant pages, waits out countdowns, clicks verified Verify / Next / Get Link buttons, and captures the final download or unlocked code.",
    ),
}

enum class SignalSource(val label: String) {
    HTTP_LOCATION("HTTP 3xx Location"),
    QUERY_PARAM("Query Parameter"),
    META_REFRESH("Meta Refresh"),
    XHR_FETCH_JSON("XHR / Fetch JSON"),
    SCRIPT_URL("Script URL Match"),
    BASE64_DECODED("Base64 Decoded"),
    DOM_ANCHOR("DOM Target Link"),
    JS_NAVIGATION("JS Location Redirect"),
}

data class RedirectHop(
    val index: Int,
    val url: String,
    val statusCode: Int,
    val contentType: String = "",
    val latencyMs: Long = 0L,
    val note: String = "",
)

data class InterceptedSignal(
    val source: SignalSource,
    val extractedUrl: String,
    val detail: String,
)

data class LinkBypassResult(
    val originalUrl: String,
    val rawFinalUrl: String,
    val cleanFinalUrl: String,
    val stackUsed: BypassStackMode,
    val totalLatencyMs: Long,
    val hops: List<RedirectHop>,
    val signals: List<InterceptedSignal>,
    val blockedRequestCount: Int,
    val blockedDomains: List<String>,
    val strippedTrackingParams: List<String>,
    val detectedJsChallenge: Boolean,
    val summary: String,
)

enum class ExportScriptStack(
    val label: String,
    val languageTag: String,
) {
    PLAYWRIGHT_JS("Playwright (JS-Heavy)", "JavaScript"),
    PUPPETEER_JS("Puppeteer (JS-Heavy)", "JavaScript"),
    PYTHON_BS4("Python (requests + BS4)", "Python"),
    NODE_CHEERIO("Node.js (axios + cheerio)", "JavaScript"),
}

/**
 * Curated third-party ad network, popunder, and tracker blocklist used by the
 * headless Chromium `shouldInterceptRequest` interceptor, plus clean URL parameter sanitizer.
 */
object AdTrackerBlocklist {

    val blockedHostSuffixes: Set<String> = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "googletagmanager.com",
        "googletagservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "propellerads.com",
        "popads.net",
        "popcash.net",
        "adsterra.com",
        "highcpmgate.com",
        "topcreativeformat.com",
        "effectivegatecpm.com",
        "exoclick.com",
        "exosrv.com",
        "taboola.com",
        "outbrain.com",
        "mgid.com",
        "revcontent.com",
        "adnxs.com",
        "criteo.com",
        "criteo.net",
        "connect.facebook.net",
        "facebook.net",
        "mc.yandex.ru",
        "onesignal.com",
        "pushwoosh.com",
        "hilltopads.net",
        "monetag.com",
        "onclickalgo.com",
        "onclickperformance.com",
        "acscdn.com",
        "adskeeper.co.uk",
        "juicyads.com",
        "trafficjunky.com",
        "clickadu.com",
        "richpush.co",
        "evadav.com",
        "galaksion.com",
        "bidvertiser.com",
        "infolinks.com",
        "media.net",
        "scorecardresearch.com",
        "quantserve.com",
        "hotjar.com",
        "clarity.ms",
        "amazon-adsystem.com",
        "rubiconproject.com",
        "pubmatic.com",
        "openx.net",
        "casalemedia.com",
        "adsafeprotected.com",
        "moatads.com",
        "histats.com",
        "statcounter.com",
    )

    private val blockedPathKeywords = listOf(
        "/popunder",
        "/adserver",
        "/pagead/",
        "/ads.js",
        "/pop.js",
        "/prebid",
        "banner_ad",
        "advertorial",
        "tracker.js",
        "analytics.js",
        "gtm.js",
    )

    private val trackingQueryKeys = setOf(
        "utm_source",
        "utm_medium",
        "utm_campaign",
        "utm_term",
        "utm_content",
        "utm_id",
        "fbclid",
        "gclid",
        "dclid",
        "msclkid",
        "yclid",
        "mc_cid",
        "mc_eid",
        "ref_src",
        "ref_url",
        "igshid",
        "igsh",
        "si",
        "spm",
        "scid",
        "mkt_tok",
        "_hsenc",
        "_hsmi",
        "aff_id",
        "click_id",
    )

    fun isBlockedUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        val host = extractHost(lower) ?: return false
        if (blockedHostSuffixes.any { suffix -> host == suffix || host.endsWith(".$suffix") }) {
            return true
        }
        return blockedPathKeywords.any { lower.contains(it) }
    }

    fun extractHost(url: String): String? {
        return runCatching {
            val cleaned = url.trim()
            val afterScheme = cleaned.substringAfter("://", cleaned)
            val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
            authority.substringBefore(':').lowercase(Locale.US).ifBlank { null }
        }.getOrNull()
    }

    /**
     * Strips third-party marketing/click-ID tracking query parameters while preserving
     * functional query parameters (such as video IDs `v`, tokens, or signatures).
     */
    fun stripTrackingParams(url: String): Pair<String, List<String>> {
        val stripped = mutableListOf<String>()
        val result = runCatching {
            val uri = Uri.parse(url)
            val queryNames = uri.queryParameterNames
            if (queryNames.isEmpty()) return url to emptyList()

            val builder = uri.buildUpon().clearQuery()
            for (name in queryNames) {
                val lower = name.lowercase(Locale.US)
                if (lower in trackingQueryKeys || lower.startsWith("utm_")) {
                    stripped.add(name)
                } else {
                    uri.getQueryParameters(name).forEach { value ->
                        builder.appendQueryParameter(name, value)
                    }
                }
            }
            builder.build().toString()
        }.getOrElse { url }
        return result to stripped
    }

    fun generateExportScript(targetUrl: String, stack: ExportScriptStack): String {
        val safeUrl = targetUrl.trim().ifBlank { "https://bit.ly/example" }
        return when (stack) {
            ExportScriptStack.PLAYWRIGHT_JS -> """
                |// npm install playwright
                |import { chromium } from 'playwright';
                |
                |const AD_HOSTS = ['doubleclick.net', 'googlesyndication.com', 'propellerads.com', 'popads.net', 'adsterra.com'];
                |
                |async function bypassShortLink(shortUrl) {
                |  const browser = await chromium.launch({ headless: true });
                |  const page = await browser.newPage();
                |  const discovered = new Set();
                |
                |  await page.route('**/*', (route) => {
                |    const reqUrl = route.request().url();
                |    if (AD_HOSTS.some((h) => reqUrl.includes(h))) return route.abort();
                |    return route.continue();
                |  });
                |
                |  page.on('response', async (res) => {
                |    if ((res.headers()['content-type'] || '').includes('application/json')) {
                |      const body = await res.text().catch(() => '');
                |      const match = body.match(/https?:\/\/[^\s"'<>]+/g);
                |      if (match) match.forEach((u) => discovered.add(u));
                |    }
                |  });
                |
                |  await page.goto(shortUrl, { waitUntil: 'domcontentloaded', timeout: 20000 });
                |  await page.waitForTimeout(5000); // Wait out JS countdown timers
                |  const finalUrl = page.url();
                |  await browser.close();
                |  return { finalUrl, xhrUrls: [...discovered] };
                |}
                |
                |bypassShortLink('$safeUrl').then(console.log);
            """.trimMargin()

            ExportScriptStack.PUPPETEER_JS -> """
                |// npm install puppeteer
                |import puppeteer from 'puppeteer';
                |
                |const AD_HOSTS = ['doubleclick.net', 'googlesyndication.com', 'propellerads.com', 'popads.net', 'adsterra.com'];
                |
                |async function bypassShortLink(shortUrl) {
                |  const browser = await puppeteer.launch({ headless: 'new' });
                |  const page = await browser.newPage();
                |  await page.setRequestInterception(true);
                |
                |  page.on('request', (req) => {
                |    if (AD_HOSTS.some((h) => req.url().includes(h))) req.abort();
                |    else req.continue();
                |  });
                |
                |  await page.goto(shortUrl, { waitUntil: 'networkidle2', timeout: 20000 });
                |  const finalUrl = page.url();
                |  await browser.close();
                |  return finalUrl;
                |}
                |
                |bypassShortLink('$safeUrl').then(console.log);
            """.trimMargin()

            ExportScriptStack.PYTHON_BS4 -> """
                |# pip install requests beautifulsoup4
                |import base64, re, requests
                |from bs4 import BeautifulSoup
                |
                |def resolve_short_url(url: str):
                |    session = requests.Session()
                |    resp = session.get(url, allow_redirects=True, timeout=15, headers={'User-Agent': 'Mozilla/5.0'})
                |    soup = BeautifulSoup(resp.text, 'html.parser')
                |    meta = soup.find('meta', attrs={'http-equiv': re.compile('refresh', re.I)})
                |    if meta and 'url=' in meta.get('content', '').lower():
                |        return meta['content'].split('url=', 1)[1].strip()
                |    for b64 in re.findall(r'aHR0cHM6Ly[A-Za-z0-9+/=_-]{8,}', resp.text):
                |        try:
                |            return base64.b64decode(b64 + '===').decode('utf-8')
                |        except Exception:
                |            pass
                |    return resp.url
                |
                |print(resolve_short_url('$safeUrl'))
            """.trimMargin()

            ExportScriptStack.NODE_CHEERIO -> """
                |// npm install axios cheerio
                |import axios from 'axios';
                |import * as cheerio from 'cheerio';
                |
                |async function resolveShortUrl(url) {
                |  const res = await axios.get(url, { maxRedirects: 15, headers: { 'User-Agent': 'Mozilla/5.0' } });
                |  const finalUrl = res.request?.res?.responseUrl || url;
                |  const $ = cheerio.load(res.data || '');
                |  const meta = $('meta[http-equiv="refresh"]').attr('content') || '';
                |  const metaMatch = meta.match(/url=(.+)/i);
                |  return metaMatch ? metaMatch[1].trim() : finalUrl;
                |}
                |
                |resolveShortUrl('$safeUrl').then(console.log);
            """.trimMargin()
        }
    }
}
