package com.example.core.webfetch

import android.content.Context
import android.os.Environment
import com.example.core.comic.ComicCrawlerEngine
import com.example.core.comic.CrawlerSettings
import com.example.core.comic.OfflineChapterRecord
import com.example.core.comic.RenderReadinessStatus
import com.example.core.comic.WebViewDomExtractor
import com.example.core.media.MediaStoreSaver
import com.example.core.media.SaveCategory
import com.example.core.media.SavedMediaResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class WebFetchMode(val label: String, val subtitle: String) {
    URL_CONTENT("URL Content", "Extract 3D models (.glb/.obj/.fbx/.stl), images, videos, audio, docs & archives"),
    MANHWA_SCROLL("Manhwa Scroll", "Wait for full render, filter HD panels only & save as seamless scrollable manhwa / CBZ / PDF"),
    WHOLE_PAGE("Whole Page", "Wait for full page render & download complete offline page + all local assets"),
    SOURCE_CODE("Fetch Code", "Inspect & save HTML, CSS, JavaScript, JSON-LD & inline scripts"),
    AUTO_STEP("Auto-Step", "Automate multi-step ad walls, countdowns & verify buttons until final download or code unlocks"),
}

enum class WebAssetCategory(val label: String) {
    ALL("All"),
    MODEL_3D("3D Models"),
    IMAGE("Images"),
    VIDEO("Videos"),
    AUDIO("Audio"),
    DOCUMENT("Docs"),
    ARCHIVE("Archives"),
    OTHER("Other"),
}

data class DiscoveredWebAsset(
    val id: String,
    val url: String,
    val filename: String,
    val extension: String,
    val category: WebAssetCategory,
    val mimeType: String = "",
    val sizeBytes: Long = -1L,
    val refererUrl: String = "",
    val isSelected: Boolean = true,
)

data class FetchedSourceFile(
    val name: String,
    val language: String,
    val sourceUrl: String,
    val content: String,
    val lineCount: Int,
)

data class OfflinePageSnapshot(
    val id: String,
    val title: String,
    val sourceUrl: String,
    val snapshotDir: File,
    val indexHtmlFile: File,
    val assetCount: Int,
    val imageFiles: List<File>,
    val totalBytes: Long,
    val savedAtMs: Long,
    val isManhwaScroll: Boolean = false,
)

/**
 * Universal Web & Asset Fetcher Engine:
 * 1. Fetch URL Content: Deep-extracts 3D models (.glb, .gltf, .obj, .fbx, .stl, .usdz, .ply, .blend),
 *    images, videos, audio, PDFs, fonts & archives from any HTML/JSON/JS page OR direct asset URL.
 * 2. Fetch Whole Page: Downloads HTML + all linked images, stylesheets, scripts, and posters into
 *    local scoped storage (`ClipperWebVault/`), rewrites HTML URLs to local relative paths so the
 *    entire page renders cleanly offline without slow loading, and exports to Folder or .ZIP.
 * 3. Fetch Code: Captures page HTML + linked external CSS, JS, and inline JSON-LD/style/script blocks.
 */
object UniversalWebFetcherEngine {

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(16, TimeUnit.SECONDS)
        .readTimeout(28, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val model3dExts = setOf("glb", "gltf", "obj", "fbx", "stl", "usdz", "ply", "dae", "3ds", "blend", "mtl", "abc", "vrm")
    private val imageExts = setOf("webp", "jpg", "jpeg", "png", "gif", "avif", "svg", "bmp", "ico")
    private val videoExts = setOf("mp4", "webm", "m3u8", "mov", "mkv", "m4v", "ts")
    private val audioExts = setOf("mp3", "wav", "flac", "ogg", "m4a", "aac", "opus")
    private val docExts = setOf("pdf", "epub", "docx", "xlsx", "pptx", "csv", "txt", "md", "json", "xml")
    private val archiveExts = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "cbz", "cbr")

    private val embeddedAssetUrlRegex = Regex(
        """https?://[^\s"'<>\\)]+\.(?:glb|gltf|obj|fbx|stl|usdz|ply|blend|dae|3ds|mp4|webm|m3u8|mp3|wav|flac|ogg|m4a|pdf|zip|rar|7z|webp|png|jpe?g|gif|avif|gz|osgjs|bin)(?:\?[^\s"'<>\\)]*)?""",
        RegexOption.IGNORE_CASE,
    )

    private val sketchfabUidRegex = Regex("""([0-9a-f]{32})""", RegexOption.IGNORE_CASE)

    private fun buildBrowserRequest(
        url: String,
        referer: String? = null,
        accept: String = "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8",
    ): Request {
        val originHost = runCatching {
            val u = URI(url)
            "${u.scheme}://${u.host}"
        }.getOrNull()
        return Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", accept)
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Cache-Control", "no-cache")
            .header("Pragma", "no-cache")
            .header("Sec-Ch-Ua", "\"Chromium\";v=\"131\", \"Not_A Brand\";v=\"24\"")
            .header("Sec-Ch-Ua-Mobile", "?1")
            .header("Sec-Ch-Ua-Platform", "\"Android\"")
            .header("Sec-Fetch-Dest", "document")
            .header("Sec-Fetch-Mode", "navigate")
            .header("Sec-Fetch-Site", if (referer.isNullOrBlank()) "none" else "same-origin")
            .header("Sec-Fetch-User", "?1")
            .header("Upgrade-Insecure-Requests", "1")
            .apply {
                if (!referer.isNullOrBlank()) {
                    header("Referer", referer)
                } else if (!originHost.isNullOrBlank()) {
                    header("Referer", "$originHost/")
                }
            }
            .build()
    }

    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        require(trimmed.isNotBlank()) { "Please paste a valid URL." }
        return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun getVaultRootDir(context: Context): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
            ?: File(context.filesDir, "Documents")
        return File(base, "ClipperWebVault").apply { mkdirs() }
    }

    fun classifyExtension(ext: String, mime: String = ""): WebAssetCategory {
        val e = ext.lowercase(Locale.US).removePrefix(".")
        val m = mime.lowercase(Locale.US)
        return when {
            e in model3dExts || e == "osgjs" || m.startsWith("model/") -> WebAssetCategory.MODEL_3D
            e in imageExts || m.startsWith("image/") -> WebAssetCategory.IMAGE
            e in videoExts || m.startsWith("video/") -> WebAssetCategory.VIDEO
            e in audioExts || m.startsWith("audio/") -> WebAssetCategory.AUDIO
            e in archiveExts || m.contains("zip") || m.contains("compressed") || m.contains("gzip") -> WebAssetCategory.ARCHIVE
            e in docExts || m.contains("pdf") -> WebAssetCategory.DOCUMENT
            else -> WebAssetCategory.OTHER
        }
    }

    /**
     * Extracts a 32-char hexadecimal Sketchfab model UID from URLs such as:
     * - `https://sketchfab.com/3d-models/naruto-storm-4-boruto-uzumaki-b3d251506101427d9b3556fa884b445e`
     * - `https://sketchfab.com/models/b3d251506101427d9b3556fa884b445e`
     */
    fun extractSketchfabModelUid(url: String): String? {
        if (!url.contains("sketchfab.com", ignoreCase = true)) return null
        val clean = url.substringBefore("?").substringBefore("#").trimEnd('/')
        return sketchfabUidRegex.findAll(clean).lastOrNull()?.value?.lowercase(Locale.US)
    }

    /**
     * Mode 1: Deep-inspects any URL (either a direct downloadable asset like `.glb`/`.zip` OR
     * an HTML/SPA webpage containing 3D models, images, videos, audio, docs & archives).
     * Automatically falls back to Chromium WebView DOM extraction if the remote server returns
     * HTTP 412/403/503 or serves a client-hydrated SPA (e.g., Sketchfab, Softonic).
     */
    suspend fun fetchUrlContentAssets(
        rawUrl: String,
        context: Context? = null,
        waitForRenderDetector: Boolean = true,
        onRenderStatus: (RenderReadinessStatus) -> Unit = {},
    ): Pair<String, List<DiscoveredWebAsset>> = withContext(Dispatchers.IO) {
        val url = normalizeUrl(rawUrl)
        var finalUrl = url
        var html = ""
        var directAsset: Pair<String, List<DiscoveredWebAsset>>? = null
        var okHttpError: Throwable? = null

        runCatching {
            val req = buildBrowserRequest(url)
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("HTTP ${resp.code} fetching $url")
                }
                finalUrl = resp.request.url.toString()
                val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L

                val isHtml = contentType.contains("text/html") ||
                    contentType.contains("application/xhtml") ||
                    contentType.isBlank()
                if (!isHtml) {
                    val filename = extractFilenameFromUrl(finalUrl, contentType)
                    val ext = filename.substringAfterLast('.', "")
                    val cat = classifyExtension(ext, contentType)
                    directAsset = filename to listOf(
                        DiscoveredWebAsset(
                            id = "direct_${finalUrl.hashCode()}",
                            url = finalUrl,
                            filename = filename,
                            extension = ext.ifBlank { "bin" },
                            category = cat,
                            mimeType = contentType.substringBefore(";"),
                            sizeBytes = contentLength,
                            refererUrl = finalUrl,
                            isSelected = true,
                        ),
                    )
                } else {
                    html = resp.body?.string().orEmpty()
                }
            }
        }.onFailure { err ->
            okHttpError = err
        }

        directAsset?.let { return@withContext it }

        val mergedAssets = LinkedHashMap<String, DiscoveredWebAsset>()
        fun addAllAssets(list: List<DiscoveredWebAsset>) {
            for (a in list) {
                if (!mergedAssets.containsKey(a.url)) {
                    mergedAssets[a.url] = a
                }
            }
        }

        if (html.isNotBlank()) {
            addAllAssets(extractAssetsFromHtml(html, finalUrl))
        }

        // If URL is a Sketchfab 3D model page, also inspect Sketchfab's /i/models/<uid> and /oembed APIs
        var resolvedTitle = if (html.isNotBlank()) {
            Jsoup.parse(html, finalUrl).title().trim()
        } else {
            ""
        }
        val sketchfabUid = extractSketchfabModelUid(finalUrl) ?: extractSketchfabModelUid(url)
        if (sketchfabUid != null) {
            val (sfTitle, sfAssets) = fetchSketchfabModelAssets(sketchfabUid, finalUrl)
            if (resolvedTitle.isBlank() && sfTitle.isNotBlank()) {
                resolvedTitle = sfTitle
            }
            addAllAssets(sfAssets)
        }

        // Fallback or enrich via real Chromium WebView DOM Extractor when OkHttp hit HTTP 412/403/503 OR static HTML had < 2 assets
        if (context != null && (html.isBlank() || (waitForRenderDetector && mergedAssets.size < 2))) {
            val rendered = WebViewDomExtractor.renderAndExtract(
                context = context,
                url = url,
                timeoutMs = 26_000L,
                onStatusUpdate = onRenderStatus,
            )
            if (rendered != null && rendered.renderedHtml.isNotBlank()) {
                finalUrl = rendered.finalUrl.ifBlank { finalUrl }
                html = rendered.renderedHtml
                if (resolvedTitle.isBlank()) {
                    resolvedTitle = Jsoup.parse(html, finalUrl).title().trim()
                }
                addAllAssets(extractAssetsFromHtml(html, finalUrl))
                rendered.measuredImages.forEach { img ->
                    val imgUrl = resolveUrl(img.url, finalUrl)
                    if (imgUrl != null && !mergedAssets.containsKey(imgUrl)) {
                        val fn = extractFilenameFromUrl(imgUrl, "image/jpeg")
                        val ext = fn.substringAfterLast('.', "jpg").lowercase(Locale.US)
                        mergedAssets[imgUrl] = DiscoveredWebAsset(
                            id = "wv_${mergedAssets.size}_${imgUrl.hashCode()}",
                            url = imgUrl,
                            filename = fn,
                            extension = ext,
                            category = WebAssetCategory.IMAGE,
                            mimeType = guessMime(ext),
                            refererUrl = finalUrl,
                            isSelected = true,
                        )
                    }
                }
            }
        }

        if (html.isBlank() && mergedAssets.isEmpty() && okHttpError != null) {
            throw okHttpError!!
        }

        val finalTitle = resolvedTitle.ifBlank {
            runCatching { URI(finalUrl).host.orEmpty() }.getOrDefault("WebAssets")
        }
        finalTitle to sortDiscoveredAssets(mergedAssets.values.toList())
    }

    private fun fetchSketchfabModelAssets(uid: String, refererUrl: String): Pair<String, List<DiscoveredWebAsset>> {
        val found = LinkedHashMap<String, DiscoveredWebAsset>()
        var modelTitle = ""

        fun registerAsset(rawUrl: String?, category: WebAssetCategory, customFilename: String? = null) {
            val resolved = resolveUrl(rawUrl, refererUrl) ?: return
            if (found.containsKey(resolved)) return
            val filename = customFilename ?: extractFilenameFromUrl(resolved, if (category == WebAssetCategory.IMAGE) "image/jpeg" else "")
            val ext = filename.substringAfterLast('.', "").lowercase(Locale.US).ifBlank {
                when (category) {
                    WebAssetCategory.MODEL_3D -> "osgjs"
                    WebAssetCategory.ARCHIVE -> "gz"
                    WebAssetCategory.IMAGE -> "jpg"
                    else -> "bin"
                }
            }
            found[resolved] = DiscoveredWebAsset(
                id = "sf_${found.size}_${resolved.hashCode()}",
                url = resolved,
                filename = if (filename.contains('.')) filename else "$filename.$ext",
                extension = ext,
                category = category,
                mimeType = guessMime(ext),
                refererUrl = refererUrl,
                isSelected = true,
            )
        }

        // 1. Query Sketchfab /i/models/<uid> JSON for 3D scene files, thumbnails, and textures
        runCatching {
            val apiReq = buildBrowserRequest(
                url = "https://sketchfab.com/i/models/$uid",
                referer = refererUrl,
                accept = "application/json,text/plain,*/*",
            )
            client.newCall(apiReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    if (body.isNotBlank()) {
                        val json = JSONObject(body)
                        modelTitle = json.optString("name").trim()
                        val slug = MediaStoreSaver.sanitizeFileName(modelTitle.ifBlank { "sketchfab_$uid" }).take(32)

                        // Extract thumbnails.images (pick highest resolution & all unique large previews)
                        val imagesArr = json.optJSONObject("thumbnails")?.optJSONArray("images")
                        if (imagesArr != null) {
                            for (i in 0 until imagesArr.length()) {
                                val imgObj = imagesArr.optJSONObject(i) ?: continue
                                val imgUrl = imgObj.optString("url")
                                val w = imgObj.optInt("width", 0)
                                val h = imgObj.optInt("height", 0)
                                if (imgUrl.startsWith("http") && w >= 200) {
                                    val ext = imgUrl.substringBefore("?").substringAfterLast('.', "jpg")
                                        .lowercase(Locale.US).takeIf { it in imageExts } ?: "jpg"
                                    registerAsset(
                                        rawUrl = imgUrl,
                                        category = WebAssetCategory.IMAGE,
                                        customFilename = "${slug}_preview_${w}x${h}.$ext",
                                    )
                                }
                            }
                        }

                        // Extract 3D files array (osgjs.gz / wireframe / model_file.bin.gz)
                        val filesArr = json.optJSONArray("files")
                        if (filesArr != null) {
                            for (i in 0 until filesArr.length()) {
                                val fObj = filesArr.optJSONObject(i) ?: continue
                                val osgjsUrl = fObj.optString("osgjsUrl")
                                if (osgjsUrl.startsWith("http")) {
                                    registerAsset(
                                        rawUrl = osgjsUrl,
                                        category = WebAssetCategory.MODEL_3D,
                                        customFilename = "${slug}_scene.osgjs.gz",
                                    )
                                    val modelBinUrl = osgjsUrl.substringBeforeLast('/') + "/model_file.bin.gz"
                                    registerAsset(
                                        rawUrl = modelBinUrl,
                                        category = WebAssetCategory.MODEL_3D,
                                        customFilename = "${slug}_model_file.bin.gz",
                                    )
                                }
                                val wireframeUrl = fObj.optString("wireframeUrl")
                                if (wireframeUrl.startsWith("http")) {
                                    registerAsset(
                                        rawUrl = wireframeUrl,
                                        category = WebAssetCategory.MODEL_3D,
                                        customFilename = "${slug}_wireframe.bin.gz",
                                    )
                                }
                            }
                        }

                        // Also scan any embedded URLs inside the JSON payload
                        val unescaped = body.replace("\\u002F", "/").replace("\\/", "/")
                        embeddedAssetUrlRegex.findAll(unescaped).forEach { m ->
                            val u = m.value
                            val ext = u.substringBefore("?").substringAfterLast('.', "").lowercase(Locale.US)
                            registerAsset(u, classifyExtension(ext))
                        }
                    }
                }
            }
        }

        // 2. Query Sketchfab oEmbed endpoint as backup for thumbnail & title
        if (found.isEmpty()) {
            runCatching {
                val oembedUrl = "https://sketchfab.com/oembed?url=https://sketchfab.com/models/$uid"
                val req = buildBrowserRequest(oembedUrl, referer = refererUrl, accept = "application/json,*/*")
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val json = JSONObject(resp.body?.string().orEmpty())
                        if (modelTitle.isBlank()) modelTitle = json.optString("title").trim()
                        val thumb = json.optString("thumbnail_url")
                        if (thumb.startsWith("http")) {
                            val slug = MediaStoreSaver.sanitizeFileName(modelTitle.ifBlank { "sketchfab_$uid" }).take(32)
                            registerAsset(thumb, WebAssetCategory.IMAGE, "${slug}_thumbnail.jpg")
                        }
                    }
                }
            }
        }

        return modelTitle to found.values.toList()
    }

    /**
     * Pure deterministic HTML5 + Meta/OpenGraph/srcset + embedded JS/JSON asset extractor (unit-tested).
     */
    fun extractAssetsFromHtml(html: String, baseUrl: String): List<DiscoveredWebAsset> {
        val doc = Jsoup.parse(html, baseUrl)
        val found = LinkedHashMap<String, DiscoveredWebAsset>()

        fun register(raw: String?, hintCategory: WebAssetCategory? = null) {
            val cleanedRaw = raw?.trim()
                ?.replace("\\u002F", "/")
                ?.replace("\\u0026", "&")
                ?.replace("\\/", "/")
                ?.replace("&amp;", "&")
            val resolved = resolveUrl(cleanedRaw, baseUrl) ?: return
            if (found.containsKey(resolved)) return
            val defaultMime = when (hintCategory) {
                WebAssetCategory.IMAGE -> "image/jpeg"
                WebAssetCategory.MODEL_3D -> "model/gltf-binary"
                WebAssetCategory.VIDEO -> "video/mp4"
                WebAssetCategory.AUDIO -> "audio/mpeg"
                else -> ""
            }
            val filename = extractFilenameFromUrl(resolved, defaultMime)
            val ext = filename.substringAfterLast('.', "").lowercase(Locale.US)
            val detected = classifyExtension(ext, defaultMime)
            val cat = if (detected != WebAssetCategory.OTHER) detected else (hintCategory ?: WebAssetCategory.OTHER)
            if (cat == WebAssetCategory.OTHER && ext.isBlank()) return
            found[resolved] = DiscoveredWebAsset(
                id = "${found.size}_${resolved.hashCode()}",
                url = resolved,
                filename = filename,
                extension = ext.ifBlank { "file" },
                category = cat,
                mimeType = defaultMime.ifBlank { guessMime(ext) },
                refererUrl = baseUrl,
                isSelected = cat != WebAssetCategory.OTHER,
            )
        }

        // 1. 3D model viewers & webxr tags (<model-viewer src>, <a-asset-item src>)
        doc.select("model-viewer[src], model-viewer[ios-src], a-asset-item[src]").forEach { el ->
            register(el.attr("abs:src").ifBlank { el.attr("src") }, WebAssetCategory.MODEL_3D)
            register(el.attr("abs:ios-src").ifBlank { el.attr("ios-src") }, WebAssetCategory.MODEL_3D)
        }

        // 2. OpenGraph, Twitter Card & Schema.org meta tags (critical for Sketchfab, ArtStation, Softonic, etc.)
        doc.select(
            "meta[property=og:image], meta[property=og:image:secure_url], meta[property=og:image:url], " +
                "meta[name=twitter:image], meta[name=twitter:image:src], meta[itemprop=image], link[rel=image_src]",
        ).forEach { el ->
            val content = el.attr("abs:content").ifBlank { el.attr("content") }.ifBlank { el.attr("abs:href") }
            if (content.isNotBlank()) register(content, WebAssetCategory.IMAGE)
        }
        doc.select(
            "meta[property=og:video], meta[property=og:video:secure_url], meta[property=og:video:url], meta[name=twitter:player:stream]",
        ).forEach { el ->
            val content = el.attr("abs:content").ifBlank { el.attr("content") }
            if (content.isNotBlank() && !content.endsWith(".html")) register(content, WebAssetCategory.VIDEO)
        }
        doc.select("meta[property=og:audio], meta[property=og:audio:secure_url]").forEach { el ->
            val content = el.attr("abs:content").ifBlank { el.attr("content") }
            if (content.isNotBlank()) register(content, WebAssetCategory.AUDIO)
        }

        // 3. Direct links to downloadable files (3D models, archives, PDFs, media, APKs)
        doc.select("a[href], link[href]").forEach { el ->
            val href = el.attr("abs:href").ifBlank { el.attr("href") }
            val ext = href.substringBefore("?").substringBefore("#").substringAfterLast('.', "").lowercase(Locale.US)
            if (ext in model3dExts || ext in archiveExts || ext in videoExts || ext in audioExts || ext in docExts) {
                register(href)
            }
        }

        // 4. Videos & Audio tags (including video[poster] and <source srcset>)
        doc.select("video[src], video source[src], audio[src], audio source[src]").forEach { el ->
            val hint = if (el.tagName() == "audio" || el.parent()?.tagName() == "audio") WebAssetCategory.AUDIO else WebAssetCategory.VIDEO
            register(el.attr("abs:src").ifBlank { el.attr("src") }, hint)
        }
        doc.select("video[poster]").forEach { el ->
            register(el.attr("abs:poster").ifBlank { el.attr("poster") }, WebAssetCategory.IMAGE)
        }

        // 5. Images & <source srcset> (respecting lazy-load attributes and picking highest-res srcset candidate)
        doc.select("img, picture source").forEach { img ->
            val attrs = listOf("data-url", "data-src", "data-original", "data-lazy-src", "src")
            var matched = false
            for (attr in attrs) {
                val v = img.attr(attr).trim()
                val low = v.lowercase(Locale.US)
                if (v.isNotBlank() && !v.startsWith("data:") &&
                    !low.contains("bg_transparency") && !low.contains("blank.gif")
                ) {
                    register(img.attr("abs:$attr").ifBlank { v }, WebAssetCategory.IMAGE)
                    matched = true
                    break
                }
            }
            val srcset = img.attr("data-srcset").ifBlank { img.attr("srcset") }.trim()
            if (srcset.isNotBlank()) {
                val bestFromSrcset = srcset.split(",")
                    .mapNotNull { candidate ->
                        val urlPart = candidate.trim().substringBefore(" ").trim()
                        urlPart.takeIf { it.isNotBlank() && !it.startsWith("data:") }
                    }
                    .lastOrNull()
                if (bestFromSrcset != null) {
                    register(bestFromSrcset, WebAssetCategory.IMAGE)
                } else if (!matched) {
                    register(srcset.substringBefore(" "), WebAssetCategory.IMAGE)
                }
            }
        }

        // 6. Inline CSS background-image: url(...)
        val bgUrlRegex = Regex("""background(?:-image)?\s*:[^;]*url\(\s*['"]?([^'")\s]+)['"]?\s*\)""", RegexOption.IGNORE_CASE)
        doc.select("[style*=url(]").forEach { el ->
            val style = el.attr("style")
            bgUrlRegex.findAll(style).forEach { m ->
                val rawBg = m.groupValues.getOrNull(1)
                if (!rawBg.isNullOrBlank() && !rawBg.startsWith("data:")) {
                    register(rawBg, WebAssetCategory.IMAGE)
                }
            }
        }

        // 7. Embedded URLs inside inline JS / JSON (catches Sketchfab/Three.js/Babylon.js .glb/.gltf/.obj/.osgjs.gz & JSON-escaped \u002F URLs)
        val unescapedHtml = html
            .replace("\\u002F", "/")
            .replace("\\u0026", "&")
            .replace("\\/", "/")
        embeddedAssetUrlRegex.findAll(unescapedHtml).forEach { m ->
            register(m.value)
        }

        return sortDiscoveredAssets(found.values.toList())
    }

    private fun sortDiscoveredAssets(list: List<DiscoveredWebAsset>): List<DiscoveredWebAsset> {
        return list.sortedBy { asset ->
            when (asset.category) {
                WebAssetCategory.MODEL_3D -> 0
                WebAssetCategory.VIDEO -> 1
                WebAssetCategory.IMAGE -> 2
                WebAssetCategory.AUDIO -> 3
                WebAssetCategory.ARCHIVE -> 4
                WebAssetCategory.DOCUMENT -> 5
                else -> 6
            }
        }
    }

    /**
     * Downloads selected assets either into an organized `Downloads/Clipper/<Folder>/` directory
     * OR bundles them into a `.zip` archive in `Downloads/Clipper/`.
     */
    suspend fun downloadSelectedAssets(
        context: Context,
        folderTitle: String,
        assets: List<DiscoveredWebAsset>,
        asZipArchive: Boolean,
        mergeSplitPanels: Boolean = false,
        onProgress: (done: Int, total: Int) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val safeFolder = MediaStoreSaver.sanitizeFileName(folderTitle).take(36).ifBlank { "WebAssets" }
        val tempDir = File(context.cacheDir, "webfetch_${System.currentTimeMillis()}").apply { mkdirs() }
        val downloadedPairs = mutableListOf<Triple<Int, File, String>>()
        try {
            val sem = Semaphore(3)
            var completed = 0
            val lock = Any()
            coroutineScope {
                assets.mapIndexed { idx, asset ->
                    async {
                        sem.withPermit {
                            val file = downloadAssetToFile(asset, tempDir, idx + 1)
                            synchronized(lock) {
                                completed++
                                if (file != null) {
                                    downloadedPairs += Triple(idx, file, asset.mimeType.ifBlank { guessMime(asset.extension) })
                                }
                                onProgress(completed, assets.size)
                            }
                        }
                    }
                }.awaitAll()
            }

            // Sort strictly by original DOM order so Android Gallery never scrambles page sequence!
            val orderedFiles = downloadedPairs.sortedBy { it.first }
            if (orderedFiles.isEmpty()) {
                throw IllegalStateException("No selected files could be downloaded (remote server blocked or returned empty).")
            }

            if (mergeSplitPanels) {
                val imageFiles = orderedFiles.filter { it.third.startsWith("image/") }.map { it.second }
                if (imageFiles.isEmpty()) {
                    throw IllegalStateException("Select image files to seam-merge split panels.")
                }
                val groups = ComicCrawlerEngine.groupFilesIntoSafeStripChunks(imageFiles, maxChunkHeightPx = 3600)
                val mergedSubfolder = "${safeFolder}_Merged"
                var savedMerged = 0
                groups.forEachIndexed { chunkIdx, group ->
                    val mergedOut = File(tempDir, "merged_${String.format(Locale.US, "%03d", chunkIdx + 1)}.jpg")
                    if (ComicCrawlerEngine.renderStripChunkToJpeg(group, mergedOut, targetMaxWidth = 1080)) {
                        MediaStoreSaver.saveFileToSubfolder(
                            context = context,
                            sourceFile = mergedOut,
                            subfolderName = mergedSubfolder,
                            displayName = String.format(Locale.US, "page_%03d.jpg", chunkIdx + 1),
                            mimeType = "image/jpeg",
                        )
                        savedMerged++
                    }
                }
                return@withContext "Saved $savedMerged seam-merged HD strip pages (no half-cut faces!) -> Downloads/Clipper/$mergedSubfolder/"
            }

            if (asZipArchive) {
                val zipFile = File(context.cacheDir, "${safeFolder}_${System.currentTimeMillis()}.zip")
                try {
                    ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
                        orderedFiles.forEach { (_, f, _) ->
                            zos.putNextEntry(ZipEntry(f.name))
                            FileInputStream(f).use { fis -> fis.copyTo(zos, 32 * 1024) }
                            zos.closeEntry()
                        }
                    }
                    val saved = MediaStoreSaver.saveFileToGallery(
                        context = context,
                        sourceFile = zipFile,
                        displayName = "${safeFolder}_assets.zip",
                        mimeType = "application/zip",
                        category = SaveCategory.DOCUMENT,
                    )
                    "Saved ${orderedFiles.size} file(s) as ZIP -> ${saved.locationLabel}"
                } finally {
                    zipFile.delete()
                }
            } else {
                orderedFiles.forEach { (_, f, mime) ->
                    MediaStoreSaver.saveFileToSubfolder(
                        context = context,
                        sourceFile = f,
                        subfolderName = safeFolder,
                        displayName = f.name,
                        mimeType = mime,
                    )
                }
                "Saved ${orderedFiles.size} ordered file(s) -> Downloads/Clipper/$safeFolder/"
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    /**
     * Mode 2 (NEW): Manhwa Scrollable Format — waits for the Page Render Readiness Detector to verify
     * ALL high-res panels rendered, filters out tiny character thumbnails via dominant-width clustering,
     * downloads panels in exact vertical order (`001.jpg`, `002.jpg`...), generates a crisp zero-gap
     * vertical HTML + native Manhwa Scroll Vault entry ready for instant scrolling, CBZ, PDF, or Merged HD export!
     */
    suspend fun fetchManhwaScrollableOffline(
        context: Context,
        rawUrl: String,
        waitForRenderDetector: Boolean = true,
        onRenderStatus: (RenderReadinessStatus) -> Unit = {},
        onProgress: (stage: String, done: Int, total: Int) -> Unit,
    ): OfflinePageSnapshot = withContext(Dispatchers.IO) {
        val url = normalizeUrl(rawUrl)
        var finalUrl = url
        var html = ""
        var measuredImages = emptyList<com.example.core.comic.VisualMeasuredImage>()

        if (waitForRenderDetector) {
            onProgress("Render Detector: waiting for full manhwa page hydration...", 0, 1)
            val rendered = WebViewDomExtractor.renderAndExtract(
                context = context,
                url = url,
                timeoutMs = 34_000L,
                onStatusUpdate = onRenderStatus,
            )
            if (rendered != null && rendered.renderedHtml.isNotBlank()) {
                finalUrl = rendered.finalUrl
                html = rendered.renderedHtml
                measuredImages = rendered.measuredImages
            }
        }

        if (html.isBlank()) {
            onProgress("Fetching page HTML...", 0, 1)
            val (resolved, body) = ComicCrawlerEngine.fetchHtmlWithRetry(url, referer = null, maxRetries = 3)
            finalUrl = resolved
            html = body
        }

        val doc = Jsoup.parse(html, finalUrl)
        val pageTitle = doc.title().trim().ifBlank {
            runCatching { URI(finalUrl).host.orEmpty() }.getOrDefault("Manhwa_Chapter")
        }

        val measuredPanels = ComicCrawlerEngine.filterMeasuredPanelsByDominantWidth(
            measured = measuredImages,
            pageUrl = finalUrl,
            minWidthPx = 300,
        )
        val domPanels = ComicCrawlerEngine.extractOrderedPanelImagesFromHtml(html, finalUrl)
        val panels = if (measuredPanels.size >= 2) measuredPanels else domPanels.ifEmpty { measuredPanels }
        if (panels.isEmpty()) {
            throw IllegalStateException("No high-res manhwa panels detected on this URL.")
        }

        val snapshotId = "manhwa_${MediaStoreSaver.sanitizeFileName(pageTitle).take(28)}_${System.currentTimeMillis()}"
        val snapshotDir = File(getVaultRootDir(context), snapshotId).apply { mkdirs() }
        val assetsDir = File(snapshotDir, "assets").apply { mkdirs() }

        onProgress("Downloading ${panels.size} verified HD panels in exact order...", 0, panels.size)
        val savedCount = ComicCrawlerEngine.downloadChapterPanels(
            chapterDir = assetsDir,
            panels = panels,
            settings = CrawlerSettings(minPanelWidthPx = 300, minImageBytes = 8_000, pageConcurrency = 2),
            onPanelProgress = { done, total ->
                onProgress("Downloading HD panels ($done/$total)...", done, total)
            },
        )
        if (savedCount == 0) {
            snapshotDir.deleteRecursively()
            throw IllegalStateException("All detected panels were blocked or too small.")
        }

        val savedImages = assetsDir.listFiles()
            ?.filter { it.isFile && it.length() > 0L }
            ?.sortedBy { it.name }
            ?: emptyList()

        // Generate a crystal-clear zero-gap vertical manhwa HTML so both offline WebView AND exported ZIP work cleanly!
        val imgTags = savedImages.joinToString("\n") { f ->
            """<img src="assets/${f.name}" alt="Panel" style="display:block;width:100%;height:auto;margin:0;padding:0;border:0;" />"""
        }
        val cleanManhwaHtml = """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>${pageTitle.replace("<", "&lt;")}</title>
              <style>
                html, body { margin:0; padding:0; background:#0b0c10; overflow-x:hidden; }
                .strip { max-width:900px; margin:0 auto; font-size:0; line-height:0; }
                .strip img { display:block; width:100%; height:auto; margin:0; padding:0; opacity:1 !important; }
              </style>
            </head>
            <body><div class="strip">$imgTags</div></body>
            </html>
        """.trimIndent()
        val indexFile = File(snapshotDir, "index.html")
        indexFile.writeText(cleanManhwaHtml, Charsets.UTF_8)

        val totalBytes = snapshotDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val meta = JSONObject().apply {
            put("id", snapshotId)
            put("title", pageTitle)
            put("sourceUrl", finalUrl)
            put("assetCount", savedImages.size)
            put("isManhwaScroll", true)
            put("savedAtMs", System.currentTimeMillis())
        }
        File(snapshotDir, "snapshot_meta.json").writeText(meta.toString(2), Charsets.UTF_8)

        OfflinePageSnapshot(
            id = snapshotId,
            title = pageTitle,
            sourceUrl = finalUrl,
            snapshotDir = snapshotDir,
            indexHtmlFile = indexFile,
            assetCount = savedImages.size,
            imageFiles = savedImages,
            totalBytes = totalBytes,
            savedAtMs = System.currentTimeMillis(),
            isManhwaScroll = true,
        )
    }

    /**
     * Mode 3: Fetches the WHOLE PAGE + all images & CSS stylesheets AFTER running the Page Render
     * Readiness Detector (so JS-rendered sites never save blank white!), rewrites HTML references to
     * local relative paths (`assets/...`), strips dead offline scripts/opacity-0 hides, and saves into Offline Vault.
     */
    suspend fun fetchWholePageOffline(
        context: Context,
        rawUrl: String,
        waitForRenderDetector: Boolean = true,
        onRenderStatus: (RenderReadinessStatus) -> Unit = {},
        onProgress: (stage: String, done: Int, total: Int) -> Unit,
    ): OfflinePageSnapshot = withContext(Dispatchers.IO) {
        val url = normalizeUrl(rawUrl)
        var finalUrl = url
        var html = ""

        if (waitForRenderDetector) {
            onProgress("Render Detector: waiting for webpage to finish rendering...", 0, 1)
            val rendered = WebViewDomExtractor.renderAndExtract(
                context = context,
                url = url,
                timeoutMs = 34_000L,
                onStatusUpdate = onRenderStatus,
            )
            if (rendered != null && rendered.renderedHtml.isNotBlank()) {
                finalUrl = rendered.finalUrl
                html = rendered.renderedHtml
            }
        }

        if (html.isBlank()) {
            onProgress("Fetching webpage HTML...", 0, 1)
            val req = buildBrowserRequest(url)
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code} fetching $url")
                finalUrl = resp.request.url.toString()
                html = resp.body?.string().orEmpty()
            }
        }

        val doc = Jsoup.parse(html, finalUrl)
        val pageTitle = doc.title().trim().ifBlank {
            runCatching { URI(finalUrl).host.orEmpty() }.getOrDefault("Saved Page")
        }
        val snapshotId = "${MediaStoreSaver.sanitizeFileName(pageTitle).take(32)}_${System.currentTimeMillis()}"
        val snapshotDir = File(getVaultRootDir(context), snapshotId).apply { mkdirs() }
        val assetsDir = File(snapshotDir, "assets").apply { mkdirs() }

        // Collect all external stylesheets, images (including lazy data-src), and media posters
        val urlToLocal = LinkedHashMap<String, String>()
        val downloadQueue = mutableListOf<Triple<String, String, Boolean>>() // url, localRelPath, isImage

        var cssIdx = 0
        doc.select("link[rel=stylesheet][href]").forEach { link ->
            val abs = link.attr("abs:href").trim()
            if (abs.startsWith("http") && !urlToLocal.containsKey(abs)) {
                cssIdx++
                val rel = "assets/style_${String.format(Locale.US, "%03d", cssIdx)}.css"
                urlToLocal[abs] = rel
                downloadQueue += Triple(abs, rel, false)
            }
        }

        var imgIdx = 0
        doc.select("img").forEach { img ->
            val abs = extractBestLazyImageUrl(img) ?: return@forEach
            if (!urlToLocal.containsKey(abs)) {
                imgIdx++
                val ext = abs.substringBefore("?").substringAfterLast('.', "jpg")
                    .lowercase(Locale.US).takeIf { it in imageExts } ?: "jpg"
                val rel = "assets/img_${String.format(Locale.US, "%03d", imgIdx)}.$ext"
                urlToLocal[abs] = rel
                downloadQueue += Triple(abs, rel, true)
            }
        }

        val totalToDownload = downloadQueue.size.coerceAtLeast(1)
        val sem = Semaphore(4)
        var doneCount = 0
        val lock = Any()
        val succeededUrls = mutableSetOf<String>()

        onProgress("Downloading ${downloadQueue.size} page assets (images & CSS)...", 0, totalToDownload)

        coroutineScope {
            downloadQueue.map { (assetUrl, relPath, _) ->
                async {
                    sem.withPermit {
                        val destFile = File(snapshotDir, relPath)
                        val ok = downloadRawUrlToFile(assetUrl, finalUrl, destFile)
                        synchronized(lock) {
                            if (ok) succeededUrls += assetUrl
                            doneCount++
                            onProgress("Downloading assets ($doneCount/${downloadQueue.size})...", doneCount, totalToDownload)
                        }
                    }
                }
            }.awaitAll()
        }

        val rewrittenHtml = rewriteHtmlForOfflineSnapshot(html, finalUrl, urlToLocal.filterKeys { it in succeededUrls })
        val indexFile = File(snapshotDir, "index.html")
        indexFile.writeText(rewrittenHtml, Charsets.UTF_8)

        val savedImages = assetsDir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("img_") && it.length() > 1500L }
            ?.sortedBy { it.name }
            ?: emptyList()
        val allFiles = snapshotDir.walkTopDown().filter { it.isFile }.toList()
        val totalBytes = allFiles.sumOf { it.length() }

        val meta = JSONObject().apply {
            put("id", snapshotId)
            put("title", pageTitle)
            put("sourceUrl", finalUrl)
            put("assetCount", succeededUrls.size)
            put("savedAtMs", System.currentTimeMillis())
        }
        File(snapshotDir, "snapshot_meta.json").writeText(meta.toString(2), Charsets.UTF_8)

        OfflinePageSnapshot(
            id = snapshotId,
            title = pageTitle,
            sourceUrl = finalUrl,
            snapshotDir = snapshotDir,
            indexHtmlFile = indexFile,
            assetCount = succeededUrls.size,
            imageFiles = savedImages,
            totalBytes = totalBytes,
            savedAtMs = System.currentTimeMillis(),
        )
    }

    /**
     * Pure deterministic HTML relative-path rewriter for offline snapshots (unit-tested).
     * Fixes blank-white pages by:
     * 1. Removing `<base>` tags and `<script>` / `<noscript>` blocks that hide or blank out content offline.
     * 2. Rewriting every downloaded stylesheet and lazy-loaded image (`data-url`, `data-src`, etc.) to local `assets/...`.
     * 3. Injecting high-specificity visibility rules so opacity:0 / lazy-placeholder CSS never hides offline panels!
     */
    fun rewriteHtmlForOfflineSnapshot(
        html: String,
        baseUrl: String,
        urlToRelativePath: Map<String, String>,
    ): String {
        val doc = Jsoup.parse(html, baseUrl)
        // Remove <base> and <script> tags so offline viewer never blanks out or runs dead SPA bootstraps
        doc.select("base, script, iframe").remove()

        doc.select("link[rel=stylesheet][href]").forEach { link ->
            val abs = link.attr("abs:href").trim()
            val local = urlToRelativePath[abs]
            if (local != null) {
                link.attr("href", local)
            }
        }

        doc.select("img").forEach { img ->
            val abs = extractBestLazyImageUrl(img)
            val local = if (abs != null) urlToRelativePath[abs] else null
            if (local != null) {
                img.attr("src", local)
                img.removeAttr("srcset")
                img.removeAttr("data-url")
                img.removeAttr("data-src")
                img.removeAttr("data-original")
                img.removeAttr("data-lazy-src")
                img.removeAttr("loading")
                img.attr("style", "opacity:1 !important;visibility:visible !important;display:block !important;max-width:100% !important;height:auto !important;")
            }
        }

        // Inject clean offline-visibility CSS so lazy-load / JS-gated wrappers are NEVER stuck blank white!
        doc.head()?.append(
            """
            <style>
              html, body { overflow-x: hidden !important; overflow-y: auto !important; height: auto !important; opacity: 1 !important; visibility: visible !important; }
              img { opacity: 1 !important; visibility: visible !important; display: block !important; max-width: 100% !important; height: auto !important; }
              #_imageList, .viewer_lst, .viewer_img, #readerarea, .reading-content, .chapter-content { display: block !important; opacity: 1 !important; visibility: visible !important; height: auto !important; }
            </style>
            """.trimIndent()
        )
        return doc.outerHtml()
    }

    /**
     * Deterministically formats minified 1-line HTML, CSS, JS, or JSON into readable multi-line source code
     * so single-line pages (like Sketchfab or Cloudflare-minified sites) never render as a blank 1-line box.
     */
    fun formatSourceCodeForDisplay(rawContent: String, language: String): String {
        val trimmed = rawContent.trim()
        if (trimmed.isEmpty()) return ""

        val upperLang = language.uppercase(Locale.US)
        val rawLineCount = trimmed.count { it == '\n' } + 1
        val isMinified = rawLineCount <= 4 || (trimmed.length / rawLineCount) > 220

        val formatted = when (upperLang) {
            "HTML" -> {
                if (isMinified) {
                    runCatching {
                        val doc = Jsoup.parse(trimmed)
                        doc.outputSettings().prettyPrint(true).indentAmount(2).outline(true)
                        doc.outerHtml()
                    }.getOrDefault(trimmed)
                } else {
                    trimmed
                }
            }
            "JSON" -> {
                runCatching {
                    if (trimmed.startsWith("[")) {
                        org.json.JSONArray(trimmed).toString(2)
                    } else {
                        JSONObject(trimmed).toString(2)
                    }
                }.getOrDefault(trimmed)
            }
            "CSS", "JS" -> {
                if (isMinified) {
                    prettyBreakMinifiedCode(trimmed)
                } else {
                    trimmed
                }
            }
            else -> if (isMinified) prettyBreakMinifiedCode(trimmed) else trimmed
        }

        // Guarantee no individual line exceeds 240 characters so Android Compose Canvas never blanks out a line
        val outLines = ArrayList<String>(formatted.length / 60 + 16)
        for (line in formatted.lineSequence()) {
            if (line.length <= 240) {
                outLines += line
            } else {
                outLines += wrapLongSourceLine(line, maxLen = 200)
            }
        }
        return outLines.joinToString("\n")
    }

    private fun prettyBreakMinifiedCode(code: String): String {
        val sb = StringBuilder(code.length + code.length / 20)
        var indent = 0
        var inSingleQuote = false
        var inDoubleQuote = false
        var i = 0
        while (i < code.length) {
            val c = code[i]
            val prev = if (i > 0) code[i - 1] else '\u0000'
            if (c == '\'' && !inDoubleQuote && prev != '\\') {
                inSingleQuote = !inSingleQuote
            } else if (c == '"' && !inSingleQuote && prev != '\\') {
                inDoubleQuote = !inDoubleQuote
            }

            if (!inSingleQuote && !inDoubleQuote) {
                when (c) {
                    '{' -> {
                        sb.append(" {\n")
                        indent = (indent + 1).coerceAtMost(10)
                        sb.append("  ".repeat(indent))
                    }
                    '}' -> {
                        indent = (indent - 1).coerceAtLeast(0)
                        sb.append('\n').append("  ".repeat(indent)).append("}\n").append("  ".repeat(indent))
                    }
                    ';' -> {
                        sb.append(";\n").append("  ".repeat(indent))
                    }
                    '>' -> {
                        if (i + 1 < code.length && code[i + 1] == '<') {
                            sb.append(">\n").append("  ".repeat(indent))
                        } else {
                            sb.append(c)
                        }
                    }
                    else -> sb.append(c)
                }
            } else {
                sb.append(c)
            }
            i++
        }
        return sb.toString()
            .lineSequence()
            .map { it.trimEnd() }
            .filter { it.isNotBlank() }
            .joinToString("\n")
    }

    private fun wrapLongSourceLine(line: String, maxLen: Int): List<String> {
        val leadingSpaces = line.takeWhile { it == ' ' || it == '\t' }.take(16)
        val continuationIndent = "$leadingSpaces  "
        val result = mutableListOf<String>()
        var remaining = line
        var isFirst = true
        while (remaining.length > maxLen) {
            val window = remaining.substring(0, maxLen)
            val breakIdx = listOf(
                window.lastIndexOf("><").let { if (it > 40) it + 1 else -1 },
                window.lastIndexOf("; "),
                window.lastIndexOf(", "),
                window.lastIndexOf("} "),
                window.lastIndexOf(" "),
                window.lastIndexOf(";"),
                window.lastIndexOf(","),
                window.lastIndexOf("/"),
            ).firstOrNull { it >= maxLen / 2 } ?: maxLen

            val chunk = remaining.substring(0, breakIdx).trimEnd()
            result += if (isFirst) chunk else "$continuationIndent${chunk.trimStart()}"
            remaining = remaining.substring(breakIdx).trimStart()
            isFirst = false
        }
        if (remaining.isNotEmpty()) {
            result += if (isFirst) remaining else "$continuationIndent$remaining"
        }
        return result
    }

    /**
     * Mode 4: Fetches HTML + linked CSS, JavaScript, and inline JSON-LD/style/script blocks.
     * Uses full browser headers and automatically falls back to Chromium WebView DOM extraction if
     * the target website returns HTTP 412 / 403 / 503 (e.g., Softonic, Cloudflare-gated portals).
     */
    suspend fun fetchSourceCodeBundle(
        rawUrl: String,
        context: Context? = null,
        onRenderStatus: (RenderReadinessStatus) -> Unit = {},
    ): Pair<String, List<FetchedSourceFile>> = withContext(Dispatchers.IO) {
        val url = normalizeUrl(rawUrl)
        var finalUrl = url
        var html = ""
        var okHttpError: Throwable? = null

        runCatching {
            val req = buildBrowserRequest(url)
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code} fetching $url")
                finalUrl = resp.request.url.toString()
                html = resp.body?.string().orEmpty()
            }
        }.onFailure { err ->
            okHttpError = err
        }

        // Automatic fallback to real Chromium WebView DOM extraction on HTTP 412/403/503 or empty response
        if (html.isBlank() && context != null) {
            val rendered = WebViewDomExtractor.renderAndExtract(
                context = context,
                url = url,
                timeoutMs = 26_000L,
                onStatusUpdate = onRenderStatus,
            )
            if (rendered != null && rendered.renderedHtml.isNotBlank()) {
                finalUrl = rendered.finalUrl.ifBlank { url }
                html = rendered.renderedHtml
            }
        }

        if (html.isBlank()) {
            throw (okHttpError ?: IllegalStateException("Empty response fetching $url"))
        }

        val doc = Jsoup.parse(html, finalUrl)
        val title = doc.title().trim().ifBlank {
            runCatching { URI(finalUrl).host.orEmpty() }.getOrDefault("SourceCode")
        }

        val formattedHtml = formatSourceCodeForDisplay(html, "HTML")
        val files = mutableListOf<FetchedSourceFile>()
        files += FetchedSourceFile(
            name = "index.html",
            language = "HTML",
            sourceUrl = finalUrl,
            content = formattedHtml,
            lineCount = formattedHtml.lines().size,
        )

        // Extract inline JSON-LD structured data blocks
        doc.select("script[type=application/ld+json]").forEachIndexed { idx, el ->
            val raw = el.data().trim().ifBlank { el.html().trim() }
            if (raw.isNotBlank()) {
                val pretty = formatSourceCodeForDisplay(raw, "JSON")
                files += FetchedSourceFile(
                    name = "schema_${idx + 1}.json",
                    language = "JSON",
                    sourceUrl = finalUrl,
                    content = pretty,
                    lineCount = pretty.lines().size,
                )
            }
        }

        // Extract inline hydration/config scripts (e.g., Sketchfab prefetchedData, __NEXT_DATA__)
        doc.select("script:not([src])").filter { el ->
            val type = el.attr("type").lowercase(Locale.US)
            type != "application/ld+json" && el.data().trim().length >= 80
        }.take(3).forEachIndexed { idx, el ->
            val rawScript = el.data().trim()
            val isJsonPayload = rawScript.startsWith("{") && rawScript.endsWith("}")
            val lang = if (isJsonPayload) "JSON" else "JS"
            val ext = if (isJsonPayload) "json" else "js"
            val formattedScript = formatSourceCodeForDisplay(rawScript.take(200_000), lang)
            files += FetchedSourceFile(
                name = "inline_script_${idx + 1}.$ext",
                language = lang,
                sourceUrl = finalUrl,
                content = formattedScript,
                lineCount = formattedScript.lines().size,
            )
        }

        // Extract inline <style> blocks
        doc.select("style").filter { it.data().trim().length >= 60 }.take(2).forEachIndexed { idx, el ->
            val formattedCss = formatSourceCodeForDisplay(el.data().trim().take(150_000), "CSS")
            files += FetchedSourceFile(
                name = "inline_style_${idx + 1}.css",
                language = "CSS",
                sourceUrl = finalUrl,
                content = formattedCss,
                lineCount = formattedCss.lines().size,
            )
        }

        // Fetch up to 6 linked external CSS & JS files concurrently
        val externalLinks = mutableListOf<Pair<String, String>>()
        doc.select("link[rel=stylesheet][href]").take(4).forEach { el ->
            val abs = el.attr("abs:href").trim()
            if (abs.startsWith("http")) externalLinks += abs to "CSS"
        }
        doc.select("script[src]").take(4).forEach { el ->
            val abs = el.attr("abs:src").trim()
            if (abs.startsWith("http")) externalLinks += abs to "JS"
        }

        val sem = Semaphore(4)
        val fetchedExternals = coroutineScope {
            externalLinks.distinctBy { it.first }.map { (extUrl, lang) ->
                async {
                    sem.withPermit {
                        runCatching {
                            val r = buildBrowserRequest(
                                url = extUrl,
                                referer = finalUrl,
                                accept = if (lang == "CSS") "text/css,*/*;q=0.1" else "*/*",
                            )
                            client.newCall(r).execute().use { resp ->
                                if (!resp.isSuccessful) return@runCatching null
                                val text = resp.body?.string()?.take(250_000) ?: return@runCatching null
                                val formattedExt = formatSourceCodeForDisplay(text, lang)
                                val name = extractFilenameFromUrl(extUrl, "").ifBlank { "asset.${lang.lowercase(Locale.US)}" }
                                FetchedSourceFile(
                                    name = name,
                                    language = lang,
                                    sourceUrl = extUrl,
                                    content = formattedExt,
                                    lineCount = formattedExt.lines().size,
                                )
                            }
                        }.getOrNull()
                    }
                }
            }.awaitAll().filterNotNull()
        }

        files += fetchedExternals
        title to files
    }

    suspend fun loadOfflineVault(context: Context): List<OfflinePageSnapshot> = withContext(Dispatchers.IO) {
        val root = getVaultRootDir(context)
        val dirs = root.listFiles()?.filter { it.isDirectory }?.sortedByDescending { it.lastModified() }
            ?: return@withContext emptyList()

        dirs.mapNotNull { dir ->
            val index = File(dir, "index.html")
            if (!index.exists()) return@mapNotNull null
            val metaFile = File(dir, "snapshot_meta.json")
            val meta = if (metaFile.exists()) runCatching { JSONObject(metaFile.readText()) }.getOrNull() else null
            val title = meta?.optString("title").takeIf { !it.isNullOrBlank() } ?: dir.name
            val sourceUrl = meta?.optString("sourceUrl").orEmpty()
            val savedAt = meta?.optLong("savedAtMs", dir.lastModified()) ?: dir.lastModified()
            val isManhwa = meta?.optBoolean("isManhwaScroll", false) ?: dir.name.startsWith("manhwa_")
            val assetsDir = File(dir, "assets")
            val imgs = assetsDir.listFiles()
                ?.filter { f ->
                    f.isFile && f.length() > 1500L &&
                        (f.extension.lowercase(Locale.US) in imageExts)
                }
                ?.sortedBy { it.name }
                ?: emptyList()
            val allFiles = dir.walkTopDown().filter { it.isFile }.toList()
            OfflinePageSnapshot(
                id = dir.name,
                title = title,
                sourceUrl = sourceUrl,
                snapshotDir = dir,
                indexHtmlFile = index,
                assetCount = assetsDir.listFiles()?.size ?: 0,
                imageFiles = imgs,
                totalBytes = allFiles.sumOf { it.length() },
                savedAtMs = savedAt,
                isManhwaScroll = isManhwa,
            )
        }
    }

    suspend fun exportSnapshotAsCbz(context: Context, snapshot: OfflinePageSnapshot): SavedMediaResult {
        val ch = OfflineChapterRecord(
            folderName = "Manhwa",
            displayTitle = snapshot.title,
            chapterDir = File(snapshot.snapshotDir, "assets"),
            pageFiles = snapshot.imageFiles,
        )
        return ComicCrawlerEngine.exportChapterAsCbz(context, snapshot.title, ch)
    }

    suspend fun exportSnapshotAsPdf(context: Context, snapshot: OfflinePageSnapshot): SavedMediaResult {
        val ch = OfflineChapterRecord(
            folderName = "Manhwa",
            displayTitle = snapshot.title,
            chapterDir = File(snapshot.snapshotDir, "assets"),
            pageFiles = snapshot.imageFiles,
        )
        return ComicCrawlerEngine.exportChapterAsPdf(context, snapshot.title, ch)
    }

    suspend fun exportSnapshotMergedHdPanels(context: Context, snapshot: OfflinePageSnapshot): Int {
        val ch = OfflineChapterRecord(
            folderName = "Manhwa",
            displayTitle = snapshot.title,
            chapterDir = File(snapshot.snapshotDir, "assets"),
            pageFiles = snapshot.imageFiles,
        )
        return ComicCrawlerEngine.exportMergedManhwaPanelsToDownloads(context, snapshot.title, ch)
    }

    suspend fun exportOfflineSnapshotAsZip(
        context: Context,
        snapshot: OfflinePageSnapshot,
    ): SavedMediaResult = withContext(Dispatchers.IO) {
        val safeName = MediaStoreSaver.sanitizeFileName(snapshot.title).take(36).ifBlank { "OfflinePage" }
        val tempZip = File(context.cacheDir, "${safeName}_${System.currentTimeMillis()}.zip")
        try {
            val basePath = snapshot.snapshotDir.absolutePath
            ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZip))).use { zos ->
                snapshot.snapshotDir.walkTopDown().filter { it.isFile }.forEach { file ->
                    val entryName = file.absolutePath.removePrefix(basePath).trimStart(File.separatorChar)
                    zos.putNextEntry(ZipEntry(entryName))
                    FileInputStream(file).use { fis -> fis.copyTo(zos, 32 * 1024) }
                    zos.closeEntry()
                }
            }
            MediaStoreSaver.saveFileToGallery(
                context = context,
                sourceFile = tempZip,
                displayName = "${safeName}_offline.zip",
                mimeType = "application/zip",
                category = SaveCategory.DOCUMENT,
            )
        } finally {
            tempZip.delete()
        }
    }

    private fun downloadAssetToFile(asset: DiscoveredWebAsset, targetDir: File, idx: Int): File? {
        val safeName = String.format(Locale.US, "%03d_%s", idx, MediaStoreSaver.sanitizeFileName(asset.filename).take(54))
        val outFile = File(targetDir, safeName)
        return if (downloadRawUrlToFile(asset.url, asset.refererUrl, outFile)) outFile else null
    }

    private fun downloadRawUrlToFile(url: String, referer: String, destFile: File): Boolean {
        return runCatching {
            val req = buildBrowserRequest(url = url, referer = referer.ifBlank { null }, accept = "*/*")
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return false
                val body = resp.body ?: return false
                destFile.parentFile?.mkdirs()
                FileOutputStream(destFile).use { fos ->
                    body.byteStream().use { input -> input.copyTo(fos, 32 * 1024) }
                }
                destFile.exists() && destFile.length() > 0L
            }
        }.getOrDefault(false)
    }

    private fun extractBestLazyImageUrl(img: org.jsoup.nodes.Element): String? {
        val attrs = listOf("data-url", "data-src", "data-original", "data-lazy-src", "src")
        for (attr in attrs) {
            val raw = img.attr(attr).trim()
            val low = raw.lowercase(Locale.US)
            if (raw.isBlank() || low.startsWith("data:") || low.contains("bg_transparency") || low.contains("blank.gif")) continue
            val abs = img.attr("abs:$attr").trim().ifBlank { resolveUrl(raw, img.baseUri()).orEmpty() }
            if (abs.startsWith("http")) return abs
        }
        return null
    }

    private fun resolveUrl(raw: String?, baseUrl: String): String? {
        if (raw.isNullOrBlank()) return null
        val t = raw.trim()
        if (t.startsWith("data:") || t.startsWith("javascript:") || t.startsWith("mailto:")) return null
        val resolved = when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            t.startsWith("//") -> "https:$t"
            else -> runCatching { URI(baseUrl).resolve(t).toString() }.getOrNull() ?: return null
        }
        return if (resolved.startsWith("http")) resolved else null
    }

    private fun extractFilenameFromUrl(url: String, mimeType: String): String {
        val cleanPath = url.substringBefore("?").substringBefore("#")
        val segment = cleanPath.substringAfterLast('/').trim()
        if (segment.isNotBlank() && segment.contains('.')) {
            return MediaStoreSaver.sanitizeFileName(segment).take(64)
        }
        val extFromMime = when {
            mimeType.contains("gltf-binary") -> "glb"
            mimeType.contains("gltf+json") -> "gltf"
            mimeType.contains("png") -> "png"
            mimeType.contains("webp") -> "webp"
            mimeType.contains("jpeg") -> "jpg"
            mimeType.contains("mp4") -> "mp4"
            mimeType.contains("pdf") -> "pdf"
            mimeType.contains("zip") -> "zip"
            else -> "bin"
        }
        return "asset_${absHash(url)}.$extFromMime"
    }

    private fun absHash(s: String): String = (s.hashCode() and 0x7FFFFFFF).toString(16)

    private fun guessMime(ext: String): String = when (ext.lowercase(Locale.US)) {
        "glb" -> "model/gltf-binary"
        "gltf" -> "model/gltf+json"
        "obj", "stl", "fbx", "usdz" -> "application/octet-stream"
        "webp" -> "image/webp"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "pdf" -> "application/pdf"
        "zip" -> "application/zip"
        "css" -> "text/css"
        "js" -> "application/javascript"
        "json" -> "application/json"
        "html" -> "text/html"
        else -> "application/octet-stream"
    }
}
