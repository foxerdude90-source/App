package com.example.core.comic

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.os.Environment
import com.example.core.media.MediaStoreSaver
import com.example.core.media.SaveCategory
import com.example.core.media.SavedMediaResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.floor
import kotlin.random.Random

/**
 * Production Comic / Manhwa & Site Ordered Image Bot Crawler Engine.
 *
 * Implements:
 * - Accurate chapter number parsing & reverse-sorting (Ch.1 -> Latest)
 * - In-order lazy-image panel extraction (data-src, data-original, data-lazy-src, srcset,
 *   picture/source, ts_reader / JSON arrays) with UI-icon/ad filtering
 * - Zero-padded sequential filenames (`001.webp`, `002.jpg`, ...) inside scoped app storage
 *   (`getExternalFilesDir(DIRECTORY_DOCUMENTS)/ClipperComics/<Series>/Chapter_0001/`)
 * - Never stitches massive bitmaps (zero OOM on Android!)
 * - Persistent resume tracking via `downloaded.txt` per series so interrupted 100+ chapter
 *   crawls automatically skip completed chapters and pick up right where they stopped
 * - Configurable anti-block inter-chapter smart pauses (2-5s with random jitter) + retries
 * - 1-tap Export to `.CBZ` Comic Archive or `Downloads/Clipper/<Series>/<Chapter>/`
 */
object ComicCrawlerEngine {

    const val MOBILE_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private const val DOWNLOADED_MANIFEST_FILE = "downloaded.txt"
    private const val SERIES_META_FILE = "series_meta.json"

    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()

    private val cookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val host = url.host
            val existing = cookieStore.getOrPut(host) { mutableListOf() }
            synchronized(existing) {
                cookies.forEach { incoming ->
                    existing.removeAll { it.name == incoming.name && it.path == incoming.path }
                    existing.add(incoming)
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            val existing = cookieStore[url.host] ?: return emptyList()
            synchronized(existing) {
                existing.removeAll { it.expiresAt < now }
                return existing.toList()
            }
        }
    }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(18, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val noiseImageKeywords = listOf(
        "logo", "favicon", "avatar", "icon", "sprite", "banner", "advert", "ads/", "/ads",
        "doubleclick", "googlesyndication", "facebook.com/tr", "pixel", "analytics",
        "gravatar", "emoji", "smiley", "badge", "discord", "patreon", "ko-fi", "paypal",
        "spinner", "loading", "placeholder", "1x1", "spacer", "share-", "social-",
        "bg_transparency", "transparent.gif", "blank.gif", "thumb_", "/thumb/",
        "episode_thumb", "mobile_thumb", "square_thumb", "creator_icon", "profile_",
    )

    private val chapterLinkHintRegex = Regex(
        "(?i)(chapter|chap|ch[._\\-\\s]?\\d|episode|ep[._\\-\\s]?\\d|/c\\d+|/ch-?\\d+|vol[._\\-\\s]?\\d|issue[._\\-\\s]?\\d|prologue|read[-/])"
    )

    private val chapterNumberPatterns = listOf(
        Regex("(?i)(?:chapter|chap|episode|ep|issue|part)[\\s._\\-#:/]*([0-9]+(?:[._-][0-9]+)?)"),
        Regex("(?i)\\b(?:ch|c)[\\s._\\-]*([0-9]+(?:\\.[0-9]+)?)\\b"),
        Regex("(?i)v\\d+\\s*c(?:h)?\\s*([0-9]+(?:\\.[0-9]+)?)"),
        Regex("(?i)/(?:chapter|ch|ep|episode|c)-?([0-9]+(?:[._-][0-9]+)?)(?:/|\\.|\\?|#|$)"),
        Regex("(?i)^#?([0-9]+(?:\\.[0-9]+)?)\\b"),
    )

    private val imageExtSet = setOf("webp", "jpg", "jpeg", "png", "gif", "avif", "bmp")

    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        require(trimmed.isNotBlank()) { "Please paste a valid comic, manhwa, or webpage URL." }
        return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun getComicsRootDir(context: Context): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
            ?: File(context.filesDir, "Documents")
        return File(base, "ClipperComics").apply { mkdirs() }
    }

    fun getSeriesDir(context: Context, seriesSlug: String): File {
        val safe = MediaStoreSaver.sanitizeFileName(seriesSlug).take(60).ifBlank { "Series_${System.currentTimeMillis()}" }
        return File(getComicsRootDir(context), safe).apply { mkdirs() }
    }

    /**
     * Parses numeric chapter numbers cleanly (handles `Chapter 12.5`, `Ch. 004`, `Ep 89`, `v2c14`, `Prologue` -> 0.0).
     */
    fun extractChapterNumber(title: String, url: String): Double? {
        val combinedTitle = title.trim()
        if (combinedTitle.contains("prologue", ignoreCase = true) || url.contains("prologue", ignoreCase = true)) {
            return 0.0
        }
        for (pattern in chapterNumberPatterns) {
            val m = pattern.find(combinedTitle) ?: continue
            val parsed = m.groupValues[1].replace('_', '.').replace('-', '.').toDoubleOrNull()
            if (parsed != null) return parsed
        }
        val urlPath = runCatching { URI(url).path.orEmpty() }.getOrDefault(url)
        for (pattern in chapterNumberPatterns) {
            val m = pattern.find(urlPath) ?: continue
            val parsed = m.groupValues[1].replace('_', '.').replace('-', '.').toDoubleOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    /**
     * Produces clean sortable zero-padded chapter folder names:
     * `1.0` -> `Chapter_0001`, `12.5` -> `Chapter_0012_5`.
     */
    fun formatChapterFolderName(chapterNumber: Double?, fallbackOrderIndex: Int): String {
        if (chapterNumber == null) {
            return String.format(Locale.US, "Chapter_%04d", fallbackOrderIndex.coerceAtLeast(1))
        }
        val intPart = floor(chapterNumber).toInt().coerceAtLeast(0)
        val frac = abs(chapterNumber - intPart)
        return if (frac > 0.001) {
            val decStr = String.format(Locale.US, "%.2f", frac).substringAfter(".").trimEnd('0')
            String.format(Locale.US, "Chapter_%04d_%s", intPart, decStr)
        } else {
            String.format(Locale.US, "Chapter_%04d", intPart)
        }
    }

    /**
     * Zero-padded page filename (`001.webp`, `002.jpg`, ...) so file explorers and readers never
     * mis-sort `1, 10, 11, 2`.
     */
    fun formatZeroPaddedPageName(pageIndex1Based: Int, ext: String): String {
        val safeExt = ext.lowercase(Locale.US).replace(".", "").takeIf { it in imageExtSet } ?: "jpg"
        return String.format(Locale.US, "%03d.%s", pageIndex1Based.coerceAtLeast(1), safeExt)
    }

    /**
     * Reads `downloaded.txt` manifest inside a series folder to support automatic Resume
     * after drops or pauses (skips completed chapters automatically).
     */
    fun readCompletedChapterUrls(seriesDir: File): Map<String, Pair<String, Int>> {
        val manifest = File(seriesDir, DOWNLOADED_MANIFEST_FILE)
        if (!manifest.exists()) return emptyMap()
        val result = LinkedHashMap<String, Pair<String, Int>>()
        manifest.readLines(Charsets.UTF_8).forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isBlank() || trimmed.startsWith("#")) return@forEach
            val parts = trimmed.split("\t")
            if (parts.size >= 3) {
                val url = parts[0].trim()
                val folder = parts[1].trim()
                val count = parts[2].trim().toIntOrNull() ?: 0
                if (url.isNotBlank()) result[url] = folder to count
            } else {
                result[trimmed] = "" to 0
            }
        }
        return result
    }

    fun appendCompletedChapter(
        seriesDir: File,
        chapterUrl: String,
        folderName: String,
        pageCount: Int,
    ) {
        seriesDir.mkdirs()
        val manifest = File(seriesDir, DOWNLOADED_MANIFEST_FILE)
        val existing = readCompletedChapterUrls(seriesDir)
        if (!existing.containsKey(chapterUrl)) {
            if (!manifest.exists()) {
                manifest.writeText("# Clipper Comic Crawler Resume Log (URL\\tFolder\\tPages)\n", Charsets.UTF_8)
            }
            manifest.appendText("$chapterUrl\t$folderName\t$pageCount\n", Charsets.UTF_8)
        }
    }

    fun writeSeriesMetadata(
        seriesDir: File,
        seriesTitle: String,
        sourceUrl: String,
        coverImageUrl: String?,
    ) {
        seriesDir.mkdirs()
        val meta = JSONObject().apply {
            put("title", seriesTitle)
            put("sourceUrl", sourceUrl)
            put("coverUrl", coverImageUrl.orEmpty())
            put("updatedAt", System.currentTimeMillis())
        }
        File(seriesDir, SERIES_META_FILE).writeText(meta.toString(2), Charsets.UTF_8)
    }

    /**
     * Pure deterministic series & chapter discovery from HTML5 DOM (unit-tested).
     * Automatically detects reverse-ordered chapter lists (Ch. 150 -> Ch. 1) and sorts them
     * cleanly into `Ch. 1 -> Ch. 150` reading order.
     */
    fun discoverSeriesFromHtml(
        html: String,
        baseUrl: String,
        sortOrder: ChapterSortOrder = ChapterSortOrder.ASCENDING_CH1_FIRST,
        alreadyDownloadedMap: Map<String, Pair<String, Int>> = emptyMap(),
    ): DiscoveredSeries {
        val doc = Jsoup.parse(html, baseUrl)
        val seriesTitle = extractSeriesTitle(doc, baseUrl)
        val seriesSlug = MediaStoreSaver.sanitizeFileName(seriesTitle).take(54).ifBlank {
            MediaStoreSaver.sanitizeFileName(runCatching { URI(baseUrl).host.orEmpty() }.getOrDefault("series"))
        }
        val coverUrl = doc.selectFirst("meta[property=og:image]")?.attr("abs:content")?.takeIf { it.startsWith("http") }
            ?: doc.selectFirst("img[class*=cover], img[class*=thumb], .summary_image img, .thumb img")
                ?.let { extractBestImgUrl(it) }

        val host = runCatching { URI(baseUrl).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
        val baseNormalized = canonicalizeChapterUrl(baseUrl)

        data class RawChapter(val title: String, val url: String, val number: Double?, val domIndex: Int)

        val candidates = LinkedHashMap<String, RawChapter>()
        var domCounter = 0

        // Priority selectors used by Madara, MangaThemesia, Liliana, Webtoon, custom comic portals & general sites
        val priorityAnchors = doc.select(
            "li.wp-manga-chapter a[href], #chapterlist a[href], .chapter-list a[href], " +
                ".chapters a[href], .eplister a[href], ul.main a[href], .listing-chapters_wrap a[href], " +
                "a[href*=chapter], a[href*=chap], a[href*=episode], a[href*=/ch-], a[href*=/c-]"
        )
        val anchorPool = if (priorityAnchors.isNotEmpty()) priorityAnchors else doc.select("a[href]")

        for (a in anchorPool) {
            val absHref = a.attr("abs:href").trim()
            if (!absHref.startsWith("http://") && !absHref.startsWith("https://")) continue
            val canonical = canonicalizeChapterUrl(absHref)
            if (canonical == baseNormalized) continue
            if (canonical.contains("#") && canonical.substringBefore("#") == baseNormalized) continue

            val linkHost = runCatching { URI(absHref).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
            if (host.isNotBlank() && linkHost != host && !linkHost.endsWith(".$host")) continue

            val rawText = a.text().trim().replace(Regex("\\s+"), " ")
                .ifBlank { a.attr("title").trim() }
            val num = extractChapterNumber(rawText, absHref)
            val looksLikeChapter = num != null ||
                chapterLinkHintRegex.containsMatchIn(rawText) ||
                chapterLinkHintRegex.containsMatchIn(absHref)

            if (!looksLikeChapter) continue
            // Skip nav pagination / comment links / login links
            val lowHref = absHref.lowercase(Locale.US)
            if (lowHref.contains("login") || lowHref.contains("register") || lowHref.contains("comment") ||
                lowHref.contains("javascript:") || lowHref.contains("/tag/") || lowHref.contains("/genre/")
            ) continue

            if (!candidates.containsKey(canonical)) {
                val cleanTitle = rawText.ifBlank {
                    if (num != null) "Chapter ${formatDisplayNumber(num)}" else "Chapter ${domCounter + 1}"
                }
                candidates[canonical] = RawChapter(
                    title = cleanTitle.take(100),
                    url = absHref,
                    number = num,
                    domIndex = domCounter++,
                )
            }
        }

        val rawList = candidates.values.toList()
        val sortedList = when (sortOrder) {
            ChapterSortOrder.ASCENDING_CH1_FIRST -> {
                val withNums = rawList.count { it.number != null }
                if (withNums >= (rawList.size * 0.6)) {
                    rawList.sortedWith(
                        compareBy<RawChapter> { it.number ?: Double.MAX_VALUE }
                            .thenBy { it.domIndex }
                    )
                } else {
                    rawList.reversed()
                }
            }
            ChapterSortOrder.DESCENDING_LATEST_FIRST -> {
                val withNums = rawList.count { it.number != null }
                if (withNums >= (rawList.size * 0.6)) {
                    rawList.sortedWith(
                        compareByDescending<RawChapter> { it.number ?: Double.MIN_VALUE }
                            .thenBy { it.domIndex }
                    )
                } else {
                    rawList
                }
            }
            ChapterSortOrder.DOM_ORIGINAL -> rawList
        }

        val entries = sortedList.mapIndexed { idx, ch ->
            val order1 = idx + 1
            val folderName = formatChapterFolderName(ch.number, order1)
            val prev = alreadyDownloadedMap[ch.url]
            val isDone = prev != null
            ChapterEntry(
                id = "${order1}_${ch.url.hashCode()}",
                title = ch.title,
                url = ch.url,
                chapterNumber = ch.number,
                orderIndex = order1,
                folderName = prev?.first?.takeIf { it.isNotBlank() } ?: folderName,
                isSelected = !isDone,
                isAlreadyDownloaded = isDone,
                savedPageCount = prev?.second ?: 0,
                status = if (isDone) ChapterStatus.SKIPPED_RESUME else ChapterStatus.PENDING,
            )
        }

        val directImages = extractOrderedPanelImagesFromHtml(html, baseUrl)

        return DiscoveredSeries(
            seriesTitle = seriesTitle,
            seriesSlug = seriesSlug,
            sourceUrl = baseUrl,
            coverImageUrl = coverUrl,
            chapters = entries,
            directPageImageCount = directImages.size,
        )
    }

    /**
     * Re-sorts an existing chapter list cleanly without re-fetching HTML.
     */
    fun resortChapters(
        chapters: List<ChapterEntry>,
        sortOrder: ChapterSortOrder,
    ): List<ChapterEntry> {
        val sorted = when (sortOrder) {
            ChapterSortOrder.ASCENDING_CH1_FIRST -> {
                val withNums = chapters.filter { it.chapterNumber != null }
                if (withNums.size >= (chapters.size * 0.6)) {
                    chapters.sortedWith(
                        compareBy<ChapterEntry> { it.chapterNumber ?: Double.MAX_VALUE }
                            .thenBy { it.orderIndex }
                    )
                } else {
                    // Most comic portals list newest first -> reverse into reading order
                    chapters.reversed()
                }
            }
            ChapterSortOrder.DESCENDING_LATEST_FIRST -> {
                val withNums = chapters.filter { it.chapterNumber != null }
                if (withNums.size >= (chapters.size * 0.6)) {
                    chapters.sortedWith(
                        compareByDescending<ChapterEntry> { it.chapterNumber ?: Double.MIN_VALUE }
                            .thenBy { it.orderIndex }
                    )
                } else {
                    chapters
                }
            }
            ChapterSortOrder.DOM_ORIGINAL -> chapters
        }
        return sorted.mapIndexed { idx, entry ->
            val newOrder = idx + 1
            entry.copy(
                orderIndex = newOrder,
                folderName = if (entry.isAlreadyDownloaded) entry.folderName else formatChapterFolderName(entry.chapterNumber, newOrder),
            )
        }
    }

    /**
     * Pure deterministic ordered panel image scraper (unit-tested).
     * Strictly preserves top-to-bottom DOM reading order across:
     * 1. Custom CSS selector (if provided by user)
     * 2. Reader container DOM (`#readerarea`, `.reading-content`, `.chapter-content`, `.container-chapter-reader`, `article`, `main`, or whole `body`)
     * 3. Lazy-load attributes (`data-src`, `data-original`, `data-lazy-src`, `data-cfsrc`, `data-url`, `data-img`, `srcset`, `src`)
     * 4. `<picture><source>` high-res candidates
     * 5. Embedded JSON/JS panel arrays (`ts_reader.run(...)`, `"images":[...]`, `chapterImages = [...]`)
     */
    fun extractOrderedPanelImagesFromHtml(
        html: String,
        pageUrl: String,
        customCssSelector: String = "",
    ): List<ScrapedPanelImage> {
        val doc = Jsoup.parse(html, pageUrl)
        val orderedUrls = LinkedHashSet<String>()

        fun addCandidate(rawUrl: String?) {
            val cleaned = cleanImageUrl(rawUrl, pageUrl) ?: return
            if (isNoiseOrNonPanelUrl(cleaned)) return
            orderedUrls.add(cleaned)
        }

        // 1. User custom CSS selector takes top priority
        if (customCssSelector.isNotBlank()) {
            runCatching {
                doc.select(customCssSelector).forEach { el ->
                    if (el.tagName().equals("img", ignoreCase = true)) {
                        addCandidate(extractBestImgUrl(el))
                    } else {
                        el.select("img").forEach { img -> addCandidate(extractBestImgUrl(img)) }
                    }
                }
            }
        }

        // 2. Targeted comic/manhwa reader containers first (prevents scraping sidebar / episode carousels!)
        if (orderedUrls.isEmpty()) {
            val readerContainers = doc.select(
                "#_imageList, .viewer_img, #readerarea, .reading-content, .chapter-content, " +
                    ".container-chapter-reader, .vung-doc, .page-break, #chapter-reader, " +
                    ".comic-images, .reader-area, .viewer_lst, .chapter-images, [class*=reader-content]"
            )
            if (readerContainers.isNotEmpty()) {
                readerContainers.forEach { container ->
                    // Strip nested episode carousels / recommendations / comments inside containers
                    val cleanContainer = container.clone()
                    cleanContainer.select(
                        ".episode_lst, .episode_cont, .swiper-wrapper, .recommend, .related, " +
                            ".comment, .comments, .nav, header, footer, aside"
                    ).remove()
                    cleanContainer.select("img").forEach { img -> addCandidate(extractBestImgUrl(img)) }
                    cleanContainer.select("picture source").forEach { srcEl ->
                        addCandidate(pickLargestFromSrcset(srcEl.attr("srcset")))
                    }
                }
            }
        }

        // 3. Embedded JS/JSON image arrays (common in MangaThemesia `ts_reader.run`, Madara, Next.js `__NEXT_DATA__`)
        if (orderedUrls.size < 2) {
            extractEmbeddedScriptImageArrays(html, pageUrl).forEach { addCandidate(it) }
        }

        // 4. Fallback: all main content / body images in exact DOM order (excluding carousels/nav/footer)
        if (orderedUrls.isEmpty()) {
            val scope = (doc.selectFirst("main, article, #content, .content") ?: doc.body())?.clone()
            scope?.select(
                "header, footer, nav, aside, .episode_lst, .swiper-wrapper, .recommend, .related, .comment, .comments"
            )?.remove()
            scope?.select("img")?.forEach { img ->
                val wAttr = img.attr("width").toIntOrNull()
                val hAttr = img.attr("height").toIntOrNull()
                if ((wAttr != null && wAttr in 1..240) || (hAttr != null && hAttr in 1..100)) {
                    return@forEach
                }
                addCandidate(extractBestImgUrl(img))
            }
        }

        return orderedUrls.mapIndexed { idx, imgUrl ->
            ScrapedPanelImage(
                orderIndex = idx + 1,
                url = imgUrl,
                refererUrl = pageUrl,
                extension = inferImageExtension(imgUrl),
            )
        }
    }

    /**
     * Mathematical Dominant-Width Strip Clustering (unit-tested):
     * Real manhwa/webtoon episodes share a uniform column width (e.g., 800px, 720px, or 1080px),
     * whereas character thumbnails (#3, #4, #5), icons, and ad banners have tiny or wildly different widths.
     * Groups measured images into 64px width buckets, identifies the dominant high-res comic width
     * (>= minWidthPx), and keeps ONLY panels belonging to the real comic strip in exact top-to-bottom Y order!
     */
    fun filterMeasuredPanelsByDominantWidth(
        measured: List<VisualMeasuredImage>,
        pageUrl: String,
        minWidthPx: Int = 300,
    ): List<ScrapedPanelImage> {
        val candidates = measured.filter { img ->
            !isNoiseOrNonPanelUrl(img.url) &&
                img.naturalWidth >= minWidthPx &&
                img.naturalHeight >= 100
        }
        if (candidates.isEmpty()) return emptyList()

        // Find dominant column width bucket (64px bins) weighted by total vertical height
        val bucketScores = HashMap<Int, Long>()
        candidates.forEach { img ->
            val bin = (img.naturalWidth / 64) * 64
            bucketScores[bin] = (bucketScores[bin] ?: 0L) + img.naturalHeight.toLong()
        }
        val dominantBin = bucketScores.maxByOrNull { it.value }?.key ?: minWidthPx
        val minAllowedWidth = (dominantBin * 0.65).toInt().coerceAtLeast(minWidthPx)

        val filtered = candidates
            .filter { img ->
                val isTinySquareThumb = img.naturalWidth < 380 && abs(img.naturalWidth - img.naturalHeight) <= 32
                !isTinySquareThumb && img.naturalWidth >= minAllowedWidth
            }
            .sortedWith(compareBy<VisualMeasuredImage> { it.topY }.thenBy { it.domIndex })

        val finalSet = if (filtered.isNotEmpty()) filtered else candidates
        return finalSet.mapIndexed { idx, img ->
            ScrapedPanelImage(
                orderIndex = idx + 1,
                url = img.url,
                refererUrl = pageUrl,
                extension = inferImageExtension(img.url),
            )
        }
    }

    /**
     * Finds the Next Page / Next Chapter URL for multi-page site crawling.
     */
    fun discoverNextPageUrl(html: String, currentUrl: String): String? {
        val doc = Jsoup.parse(html, currentUrl)
        doc.selectFirst("link[rel=next]")?.attr("abs:href")?.takeIf { it.startsWith("http") }?.let { return it }
        doc.selectFirst("a[rel=next], a.next_page, a.ch-next-btn, a.next, .nav-next a")?.attr("abs:href")
            ?.takeIf { it.startsWith("http") && canonicalizeChapterUrl(it) != canonicalizeChapterUrl(currentUrl) }
            ?.let { return it }

        for (a in doc.select("a[href]")) {
            val txt = a.text().trim().lowercase(Locale.US)
            if (txt == "next" || txt == "next page" || txt == "next chapter" || txt == "next »" || txt == "›" || txt == "→") {
                val abs = a.attr("abs:href")
                if (abs.startsWith("http") && canonicalizeChapterUrl(abs) != canonicalizeChapterUrl(currentUrl)) {
                    return abs
                }
            }
        }
        return null
    }

    suspend fun fetchHtmlWithRetry(
        url: String,
        referer: String? = null,
        maxRetries: Int = 3,
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        var lastError: Throwable? = null
        var backoffMs = 900L
        for (attempt in 1..maxRetries.coerceAtLeast(1)) {
            try {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", MOBILE_USER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.9")
                if (!referer.isNullOrBlank()) {
                    reqBuilder.header("Referer", referer)
                }
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code == 429 || resp.code == 503 || resp.code == 502) {
                        throw IllegalStateException("HTTP ${resp.code} rate limit / temporary block on $url")
                    }
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("HTTP ${resp.code} fetching $url")
                    }
                    val html = resp.body?.string().orEmpty()
                    val finalUrl = resp.request.url.toString()
                    return@withContext finalUrl to html
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastError = t
                if (attempt < maxRetries) {
                    delay(backoffMs + Random.nextLong(250L, 750L))
                    backoffMs *= 2
                }
            }
        }
        throw lastError ?: IllegalStateException("Failed to fetch $url")
    }

    /**
     * Downloads all ordered panel images for a single chapter into `seriesDir/folderName/001.ext ...`
     * with bounded concurrency, Referer header, magic-byte validation, and zero bitmap stitching.
     */
    suspend fun downloadChapterPanels(
        chapterDir: File,
        panels: List<ScrapedPanelImage>,
        settings: CrawlerSettings,
        onPanelProgress: (completed: Int, total: Int) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        chapterDir.mkdirs()
        if (panels.isEmpty()) return@withContext 0

        // Clean any stale partial files from previous interrupted attempt in this chapter folder
        chapterDir.listFiles()?.forEach { if (it.isFile) it.delete() }

        val sem = Semaphore(settings.pageConcurrency.coerceIn(1, 4))
        var doneCount = 0
        val lock = Any()

        data class DownloadedPanelMeta(
            val orderIndex: Int,
            val file: File,
            val width: Int,
            val height: Int,
            val ext: String,
        )

        val downloaded = coroutineScope {
            panels.map { panel ->
                async {
                    sem.withPermit {
                        val saved = downloadSinglePanelImage(
                            panel = panel,
                            chapterDir = chapterDir,
                            minBytes = settings.minImageBytes,
                            maxRetries = settings.maxRetries,
                        )
                        val meta = saved?.let { f ->
                            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeFile(f.absolutePath, opts)
                            val w = opts.outWidth
                            val h = opts.outHeight
                            if (w > 0 && h > 0 && (w < settings.minPanelWidthPx || h < 90)) {
                                // Low-res icon / character avatar thumbnail -> discard!
                                f.delete()
                                null
                            } else {
                                DownloadedPanelMeta(
                                    orderIndex = panel.orderIndex,
                                    file = f,
                                    width = w,
                                    height = h,
                                    ext = f.extension.ifBlank { "jpg" },
                                )
                            }
                        }
                        synchronized(lock) {
                            doneCount++
                            onPanelProgress(doneCount, panels.size)
                        }
                        meta
                    }
                }
            }.awaitAll().filterNotNull().sortedBy { it.orderIndex }
        }

        if (downloaded.isEmpty()) return@withContext 0

        // Post-download Dominant Width Clustering: removes low-res character carousel thumbnails
        // that slipped past HTML selectors when high-res episode panels are present!
        val withDims = downloaded.filter { it.width >= settings.minPanelWidthPx && it.height >= 100 }
        val kept = if (withDims.size >= 3) {
            val bucketWeight = HashMap<Int, Long>()
            withDims.forEach { d ->
                val bin = (d.width / 64) * 64
                bucketWeight[bin] = (bucketWeight[bin] ?: 0L) + d.height.toLong()
            }
            val domBin = bucketWeight.maxByOrNull { it.value }?.key ?: settings.minPanelWidthPx
            val minWidthKeep = (domBin * 0.60).toInt().coerceAtLeast(settings.minPanelWidthPx)
            val survivors = downloaded.filter { d ->
                val keep = d.width <= 0 || d.width >= minWidthKeep
                if (!keep) d.file.delete()
                keep
            }
            if (survivors.isNotEmpty()) survivors else downloaded
        } else {
            downloaded
        }

        // Strictly re-index sequentially (001.ext, 002.ext, ...) with ordered timestamps so
        // every file explorer, gallery, CBZ, PDF, and reader sees exact reading order!
        val tmpRenamed = kept.mapIndexed { idx, item ->
            val tmpFile = File(chapterDir, "tmp_seq_${String.format(Locale.US, "%04d", idx + 1)}.${item.ext}")
            item.file.renameTo(tmpFile)
            tmpFile to item.ext
        }
        val baseTime = System.currentTimeMillis() - (tmpRenamed.size * 1000L)
        tmpRenamed.forEachIndexed { idx, (tmpFile, ext) ->
            val finalFile = File(chapterDir, formatZeroPaddedPageName(idx + 1, ext))
            tmpFile.renameTo(finalFile)
            finalFile.setLastModified(baseTime + (idx * 1000L))
        }

        tmpRenamed.size
    }

    private suspend fun downloadSinglePanelImage(
        panel: ScrapedPanelImage,
        chapterDir: File,
        minBytes: Int,
        maxRetries: Int,
    ): File? {
        var backoffMs = 600L
        for (attempt in 1..maxRetries.coerceAtLeast(1)) {
            try {
                val req = Request.Builder()
                    .url(panel.url)
                    .header("User-Agent", MOBILE_USER_AGENT)
                    .header("Referer", panel.refererUrl)
                    .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                    .build()

                httpClient.newCall(req).execute().use { resp ->
                    if (resp.code == 429 || resp.code == 503) {
                        throw IllegalStateException("HTTP ${resp.code} on panel ${panel.orderIndex}")
                    }
                    if (!resp.isSuccessful) return null
                    val bytes = resp.body?.bytes() ?: return null
                    if (bytes.size < minBytes) return null
                    val detectedExt = detectImageExtensionFromMagicBytes(bytes) ?: return null

                    val filename = formatZeroPaddedPageName(panel.orderIndex, detectedExt)
                    val outFile = File(chapterDir, filename)
                    FileOutputStream(outFile).use { fos ->
                        fos.write(bytes)
                        fos.flush()
                    }
                    return outFile
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                if (attempt < maxRetries) {
                    delay(backoffMs)
                    backoffMs *= 2
                }
            }
        }
        return null
    }

    /**
     * Verifies image magic bytes so HTML 403/Cloudflare challenge pages are never saved as corrupt images.
     */
    fun detectImageExtensionFromMagicBytes(bytes: ByteArray): String? {
        if (bytes.size < 12) return null
        // JPEG: FF D8 FF
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) {
            return "jpg"
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()) {
            return "png"
        }
        // WebP: RIFF .... WEBP
        if (bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() && bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        ) {
            return "webp"
        }
        // GIF87a / GIF89a
        if (bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() && bytes[3] == '8'.code.toByte()) {
            return "gif"
        }
        // AVIF / HEIF: .... ftypavif
        if (bytes[4] == 'f'.code.toByte() && bytes[5] == 't'.code.toByte() && bytes[6] == 'y'.code.toByte() && bytes[7] == 'p'.code.toByte()) {
            val brand = String(bytes, 8, 4, Charsets.US_ASCII)
            if (brand.contains("avif", ignoreCase = true) || brand.contains("avis", ignoreCase = true)) {
                return "avif"
            }
        }
        return null
    }

    /**
     * Scans scoped app storage (`ClipperComics/`) to populate the Offline Library & Reader.
     */
    suspend fun loadOfflineLibrary(context: Context): List<OfflineSeriesRecord> = withContext(Dispatchers.IO) {
        val root = getComicsRootDir(context)
        val seriesDirs = root.listFiles()?.filter { it.isDirectory }?.sortedByDescending { it.lastModified() }
            ?: return@withContext emptyList()

        seriesDirs.mapNotNull { seriesDir ->
            val metaFile = File(seriesDir, SERIES_META_FILE)
            val meta = if (metaFile.exists()) runCatching { JSONObject(metaFile.readText()) }.getOrNull() else null
            val title = meta?.optString("title").takeIf { !it.isNullOrBlank() }
                ?: seriesDir.name.replace('_', ' ')
            val sourceUrl = meta?.optString("sourceUrl").orEmpty()
            val manifestMap = readCompletedChapterUrls(seriesDir)
            val folderToUrl = manifestMap.entries.associate { (url, pair) -> pair.first to url }

            val chapterDirs = seriesDir.listFiles()
                ?.filter { it.isDirectory && it.name.startsWith("Chapter_", ignoreCase = true) }
                ?.sortedBy { it.name }
                ?: emptyList()

            val chapters = chapterDirs.mapNotNull { chDir ->
                val pages = chDir.listFiles()
                    ?.filter { f -> f.isFile && f.extension.lowercase(Locale.US) in imageExtSet && f.length() > 0L }
                    ?.sortedBy { it.name }
                    ?: emptyList()
                if (pages.isEmpty()) return@mapNotNull null
                OfflineChapterRecord(
                    folderName = chDir.name,
                    displayTitle = chDir.name.replace('_', ' '),
                    chapterDir = chDir,
                    pageFiles = pages,
                    sourceUrl = folderToUrl[chDir.name].orEmpty(),
                    sizeBytes = pages.sumOf { it.length() },
                )
            }

            if (chapters.isEmpty()) return@mapNotNull null
            val firstCover = chapters.firstOrNull()?.pageFiles?.firstOrNull()
            OfflineSeriesRecord(
                seriesTitle = title,
                seriesSlug = seriesDir.name,
                seriesDir = seriesDir,
                sourceUrl = sourceUrl,
                coverFile = firstCover,
                chapters = chapters,
                totalPages = chapters.sumOf { it.pageFiles.size },
                totalBytes = chapters.sumOf { it.sizeBytes },
                downloadedManifestCount = manifestMap.size,
            )
        }
    }

    /**
     * Packages an offline chapter's ordered zero-padded panels into a standard `.cbz` Comic Book Archive
     * and saves it to `Downloads/Clipper/` via Scoped Storage.
     */
    suspend fun exportChapterAsCbz(
        context: Context,
        seriesSlug: String,
        chapter: OfflineChapterRecord,
    ): SavedMediaResult = withContext(Dispatchers.IO) {
        val tempZip = File(context.cacheDir, "${seriesSlug}_${chapter.folderName}_${System.currentTimeMillis()}.cbz")
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZip))).use { zos ->
                chapter.pageFiles.forEach { pageFile ->
                    zos.putNextEntry(ZipEntry(pageFile.name))
                    FileInputStream(pageFile).use { fis -> fis.copyTo(zos, 32 * 1024) }
                    zos.closeEntry()
                }
            }
            MediaStoreSaver.saveFileToGallery(
                context = context,
                sourceFile = tempZip,
                displayName = "${MediaStoreSaver.sanitizeFileName(seriesSlug)}_${chapter.folderName}.cbz",
                mimeType = "application/vnd.comicbook+zip",
                category = SaveCategory.DOCUMENT,
            )
        } finally {
            tempZip.delete()
        }
    }

    /**
     * Exports a chapter as a clean paginated `.pdf` vertical manhwa book (zero OOM — decodes
     * and recycles one panel bitmap at a time!) into `Downloads/Clipper/`.
     */
    suspend fun exportChapterAsPdf(
        context: Context,
        seriesSlug: String,
        chapter: OfflineChapterRecord,
    ): SavedMediaResult = withContext(Dispatchers.IO) {
        val tempPdf = File(context.cacheDir, "${seriesSlug}_${chapter.folderName}_${System.currentTimeMillis()}.pdf")
        val pdf = PdfDocument()
        try {
            val targetWidth = 900
            chapter.pageFiles.forEachIndexed { idx, file ->
                val bmp = decodeBoundedBitmap(file, maxWidth = 1080) ?: return@forEachIndexed
                try {
                    val scale = targetWidth.toFloat() / bmp.width.coerceAtLeast(1)
                    val pageHeight = (bmp.height * scale).toInt().coerceIn(120, 4200)
                    val pageInfo = PdfDocument.PageInfo.Builder(targetWidth, pageHeight, idx + 1).create()
                    val page = pdf.startPage(pageInfo)
                    val dstRect = android.graphics.Rect(0, 0, targetWidth, pageHeight)
                    page.canvas.drawColor(Color.WHITE)
                    page.canvas.drawBitmap(bmp, null, dstRect, null)
                    pdf.finishPage(page)
                } finally {
                    bmp.recycle()
                }
            }
            FileOutputStream(tempPdf).use { fos -> pdf.writeTo(fos) }
            MediaStoreSaver.saveFileToGallery(
                context = context,
                sourceFile = tempPdf,
                displayName = "${MediaStoreSaver.sanitizeFileName(seriesSlug)}_${chapter.folderName}.pdf",
                mimeType = "application/pdf",
                category = SaveCategory.DOCUMENT,
            )
        } finally {
            pdf.close()
            tempPdf.delete()
        }
    }

    /**
     * Smart Seam-Merge Export:
     * Manhwa/Webtoon servers slice long scenes into horizontal tiles (splitting character heads/speech
     * bubbles across two files). This safely merges consecutive slices into cohesive tall HD strips
     * (capped at `maxChunkHeightPx = 3600` to NEVER trigger OutOfMemoryError!), then exports them
     * strictly sequentially into `Downloads/Clipper/<Series>_<Chapter>_Merged/`!
     */
    suspend fun exportMergedManhwaPanelsToDownloads(
        context: Context,
        seriesSlug: String,
        chapter: OfflineChapterRecord,
        maxChunkHeightPx: Int = 3600,
    ): Int = withContext(Dispatchers.IO) {
        val subfolder = "${seriesSlug.take(24)}_${chapter.folderName}_Merged"
        val groups = groupFilesIntoSafeStripChunks(chapter.pageFiles, maxChunkHeightPx)
        var exportedCount = 0
        groups.forEachIndexed { chunkIdx, groupFiles ->
            val mergedFile = File(context.cacheDir, "merged_${System.currentTimeMillis()}_${chunkIdx + 1}.jpg")
            try {
                val ok = renderStripChunkToJpeg(groupFiles, mergedFile, targetMaxWidth = 1080)
                if (ok) {
                    MediaStoreSaver.saveFileToSubfolder(
                        context = context,
                        sourceFile = mergedFile,
                        subfolderName = subfolder,
                        displayName = String.format(Locale.US, "page_%03d.jpg", chunkIdx + 1),
                        mimeType = "image/jpeg",
                    )
                    exportedCount++
                }
            } finally {
                mergedFile.delete()
            }
        }
        exportedCount
    }

    /**
     * Pure chunking helper that partitions sequential panel files into OOM-safe vertical strip
     * groups whose combined scaled height never exceeds `maxChunkHeightPx`.
     */
    fun groupFilesIntoSafeStripChunks(
        files: List<File>,
        maxChunkHeightPx: Int = 3600,
    ): List<List<File>> {
        if (files.isEmpty()) return emptyList()
        val chunks = mutableListOf<List<File>>()
        var current = mutableListOf<File>()
        var currentHeight = 0

        for (file in files) {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            val h = if (opts.outHeight > 0 && opts.outWidth > 0) {
                val scale = if (opts.outWidth > 1080) 1080f / opts.outWidth else 1f
                (opts.outHeight * scale).toInt()
            } else {
                1200
            }
            if (current.isNotEmpty() && currentHeight + h > maxChunkHeightPx) {
                chunks += current
                current = mutableListOf()
                currentHeight = 0
            }
            current += file
            currentHeight += h
        }
        if (current.isNotEmpty()) chunks += current
        return chunks
    }

    fun renderStripChunkToJpeg(
        chunkFiles: List<File>,
        outFile: File,
        targetMaxWidth: Int = 1080,
    ): Boolean {
        if (chunkFiles.isEmpty()) return false
        val decoded = mutableListOf<Bitmap>()
        try {
            chunkFiles.forEach { f ->
                decodeBoundedBitmap(f, maxWidth = targetMaxWidth)?.let { decoded += it }
            }
            if (decoded.isEmpty()) return false
            val outWidth = decoded.maxOf { it.width }.coerceAtMost(targetMaxWidth)
            val scaledHeights = decoded.map { bmp ->
                ((bmp.height.toFloat() * outWidth) / bmp.width.coerceAtLeast(1)).toInt().coerceAtLeast(1)
            }
            val totalHeight = scaledHeights.sum().coerceAtMost(4800)
            val canvasBmp = Bitmap.createBitmap(outWidth, totalHeight, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(canvasBmp)
                canvas.drawColor(Color.WHITE)
                var y = 0
                decoded.forEachIndexed { i, bmp ->
                    val h = scaledHeights[i]
                    if (y < totalHeight) {
                        val dst = android.graphics.Rect(0, y, outWidth, (y + h).coerceAtMost(totalHeight))
                        canvas.drawBitmap(bmp, null, dst, null)
                        y += h
                    }
                }
                FileOutputStream(outFile).use { fos ->
                    canvasBmp.compress(Bitmap.CompressFormat.JPEG, 94, fos)
                }
                return outFile.exists() && outFile.length() > 0L
            } finally {
                canvasBmp.recycle()
            }
        } finally {
            decoded.forEach { it.recycle() }
        }
    }

    private fun decodeBoundedBitmap(file: File, maxWidth: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxWidth) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    /**
     * Exports all ordered pages of a chapter strictly sequentially into `Downloads/Clipper/<Series>_<Chapter>/`.
     */
    suspend fun exportChapterFolderToDownloads(
        context: Context,
        seriesSlug: String,
        chapter: OfflineChapterRecord,
    ): Int = withContext(Dispatchers.IO) {
        val subfolder = "${seriesSlug.take(28)}_${chapter.folderName}"
        var exported = 0
        chapter.pageFiles.forEach { file ->
            val mime = when (file.extension.lowercase(Locale.US)) {
                "webp" -> "image/webp"
                "png" -> "image/png"
                "gif" -> "image/gif"
                else -> "image/jpeg"
            }
            MediaStoreSaver.saveFileToSubfolder(
                context = context,
                sourceFile = file,
                subfolderName = subfolder,
                displayName = file.name,
                mimeType = mime,
            )
            exported++
        }
        exported
    }

    fun deleteOfflineSeries(seriesDir: File): Boolean {
        return seriesDir.deleteRecursively()
    }

    private fun extractSeriesTitle(doc: Document, baseUrl: String): String {
        val h1 = doc.selectFirst("h1")?.text()?.trim()
        val ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
        val pageTitle = doc.title().trim()
        val raw = when {
            !h1.isNullOrBlank() && h1.length in 2..100 -> h1
            !ogTitle.isNullOrBlank() -> ogTitle
            pageTitle.isNotBlank() -> pageTitle
            else -> runCatching { URI(baseUrl).path?.trim('/')?.substringAfterLast('/') }.getOrNull().orEmpty()
        }
        return raw.replace(Regex("\\s*[|\\-–—]\\s*(Read|Free|Online|Manga|Manhwa|Webtoon).*$", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { "Crawled_Series" }
    }

    private fun extractBestImgUrl(img: org.jsoup.nodes.Element): String? {
        // data-url MUST come before src (Webtoons & many manhwa portals keep real full-res panel in data-url
        // while putting bg_transparency.png inside src!)
        val lazyAttrs = listOf(
            "data-url", "data-src", "data-original", "data-lazy-src",
            "data-cfsrc", "data-img", "data-full-src", "data-srcset", "srcset", "src",
        )
        for (attr in lazyAttrs) {
            val raw = img.attr(attr).trim()
            if (raw.isBlank() || raw.startsWith("data:image", ignoreCase = true)) continue
            val lowRaw = raw.lowercase(Locale.US)
            if (lowRaw.contains("bg_transparency") || lowRaw.contains("blank.gif") || lowRaw.contains("spacer")) continue
            if (attr.contains("srcset", ignoreCase = true)) {
                val picked = pickLargestFromSrcset(raw)
                if (!picked.isNullOrBlank()) return resolveRelative(picked, img.baseUri())
            } else {
                val abs = img.attr("abs:$attr").trim().ifBlank { resolveRelative(raw, img.baseUri()) }
                if (abs.startsWith("http")) return abs
            }
        }
        return null
    }

    private fun pickLargestFromSrcset(srcset: String): String? {
        if (srcset.isBlank()) return null
        val entries = srcset.split(",").mapNotNull { token ->
            val parts = token.trim().split(Regex("\\s+"))
            val url = parts.firstOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val descriptor = parts.getOrNull(1).orEmpty()
            val weight = descriptor.removeSuffix("w").removeSuffix("x").toFloatOrNull() ?: 1f
            url to weight
        }
        return entries.maxByOrNull { it.second }?.first
    }

    private fun extractEmbeddedScriptImageArrays(html: String, baseUrl: String): List<String> {
        val found = LinkedHashSet<String>()
        // Match ts_reader.run({... "images":[...] ...}) or general JSON "images":[ "https://..." ]
        val arrayRegex = Regex("\"(?:images|pages|chapter_images|chapterImages|imgs)\"\\s*:\\s*(\\[[^\\]]+\\])")
        arrayRegex.findAll(html).forEach { match ->
            val rawArray = match.groupValues[1].replace("\\/", "/")
            runCatching {
                val arr = JSONArray(rawArray)
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i).trim()
                    val resolved = cleanImageUrl(item, baseUrl)
                    if (resolved != null && !isNoiseOrNonPanelUrl(resolved)) {
                        found.add(resolved)
                    }
                }
            }
        }
        return found.toList()
    }

    private fun cleanImageUrl(raw: String?, baseUrl: String): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim().replace("\\/", "/")
        if (trimmed.startsWith("data:", ignoreCase = true) || trimmed.startsWith("javascript:", ignoreCase = true)) {
            return null
        }
        val resolved = resolveRelative(trimmed, baseUrl)
        return if (resolved.startsWith("http://") || resolved.startsWith("https://")) resolved else null
    }

    private fun resolveRelative(raw: String, baseUrl: String): String {
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        if (raw.startsWith("//")) return "https:$raw"
        return runCatching { URI(baseUrl).resolve(raw).toString() }.getOrDefault(raw)
    }

    private fun isNoiseOrNonPanelUrl(url: String): Boolean {
        val low = url.lowercase(Locale.US)
        if (low.endsWith(".svg") || low.contains(".svg?")) return true
        if (low.endsWith(".ico") || low.contains(".ico?")) return true
        return noiseImageKeywords.any { low.contains(it) }
    }

    private fun inferImageExtension(url: String): String {
        val path = url.substringBefore("?").substringBefore("#").lowercase(Locale.US)
        val ext = path.substringAfterLast('.', "")
        return if (ext in imageExtSet) ext else "jpg"
    }

    private fun canonicalizeChapterUrl(url: String): String {
        return url.trim().substringBefore("#").trimEnd('/').lowercase(Locale.US)
    }

    private fun formatDisplayNumber(n: Double): String {
        return if (abs(n - floor(n)) < 0.001) n.toInt().toString() else n.toString()
    }
}
