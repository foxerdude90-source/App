package com.example.core.webfetch

import android.content.Context
import android.os.Environment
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
    WHOLE_PAGE("Whole Page", "Download full rendered page + all images/CSS/media into Offline Vault & ZIP"),
    SOURCE_CODE("Fetch Code", "Inspect & save HTML, CSS, JavaScript, JSON-LD & inline scripts"),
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
        """https?://[^\s"'<>\\)]+\.(?:glb|gltf|obj|fbx|stl|usdz|ply|blend|dae|3ds|mp4|webm|m3u8|mp3|wav|flac|ogg|m4a|pdf|zip|rar|7z|webp|png|jpe?g|gif|avif)(?:\?[^\s"'<>\\)]*)?""",
        RegexOption.IGNORE_CASE,
    )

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
            e in model3dExts || m.startsWith("model/") -> WebAssetCategory.MODEL_3D
            e in imageExts || m.startsWith("image/") -> WebAssetCategory.IMAGE
            e in videoExts || m.startsWith("video/") -> WebAssetCategory.VIDEO
            e in audioExts || m.startsWith("audio/") -> WebAssetCategory.AUDIO
            e in archiveExts || m.contains("zip") || m.contains("compressed") -> WebAssetCategory.ARCHIVE
            e in docExts || m.contains("pdf") -> WebAssetCategory.DOCUMENT
            else -> WebAssetCategory.OTHER
        }
    }

    /**
     * Mode 1: Deep-inspects any URL (either a direct downloadable asset like `.glb`/`.zip` OR
     * an HTML webpage containing 3D models, images, videos, audio, docs & archives).
     */
    suspend fun fetchUrlContentAssets(rawUrl: String): Pair<String, List<DiscoveredWebAsset>> = withContext(Dispatchers.IO) {
        val url = normalizeUrl(rawUrl)
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "*/*")
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code} fetching $url")
            }
            val finalUrl = resp.request.url.toString()
            val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
            val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L

            // Direct non-HTML file URL (e.g. direct .glb, .obj, .zip, .pdf, .mp4, .png)
            val isHtml = contentType.contains("text/html") || contentType.contains("application/xhtml")
            if (!isHtml) {
                val filename = extractFilenameFromUrl(finalUrl, contentType)
                val ext = filename.substringAfterLast('.', "")
                val cat = classifyExtension(ext, contentType)
                return@withContext filename to listOf(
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
                    )
                )
            }

            val html = resp.body?.string().orEmpty()
            val title = Jsoup.parse(html, finalUrl).title().trim().ifBlank {
                runCatching { URI(finalUrl).host.orEmpty() }.getOrDefault("WebAssets")
            }
            val assets = extractAssetsFromHtml(html, finalUrl)
            title to assets
        }
    }

    /**
     * Pure deterministic HTML5 + embedded JS/JSON asset extractor (unit-tested).
     */
    fun extractAssetsFromHtml(html: String, baseUrl: String): List<DiscoveredWebAsset> {
        val doc = Jsoup.parse(html, baseUrl)
        val found = LinkedHashMap<String, DiscoveredWebAsset>()

        fun register(raw: String?, hintCategory: WebAssetCategory? = null) {
            val resolved = resolveUrl(raw, baseUrl) ?: return
            if (found.containsKey(resolved)) return
            val filename = extractFilenameFromUrl(resolved, "")
            val ext = filename.substringAfterLast('.', "").lowercase(Locale.US)
            val detected = classifyExtension(ext)
            val cat = if (detected != WebAssetCategory.OTHER) detected else (hintCategory ?: WebAssetCategory.OTHER)
            if (cat == WebAssetCategory.OTHER && ext.isBlank()) return
            found[resolved] = DiscoveredWebAsset(
                id = "${found.size}_${resolved.hashCode()}",
                url = resolved,
                filename = filename,
                extension = ext.ifBlank { "file" },
                category = cat,
                refererUrl = baseUrl,
                isSelected = cat != WebAssetCategory.OTHER,
            )
        }

        // 1. 3D model viewers & webxr tags (<model-viewer src>, <a-asset-item src>)
        doc.select("model-viewer[src], model-viewer[ios-src], a-asset-item[src]").forEach { el ->
            register(el.attr("abs:src").ifBlank { el.attr("src") }, WebAssetCategory.MODEL_3D)
            register(el.attr("abs:ios-src").ifBlank { el.attr("ios-src") }, WebAssetCategory.MODEL_3D)
        }

        // 2. Direct links to downloadable files (3D models, archives, PDFs, media)
        doc.select("a[href], link[href]").forEach { el ->
            val href = el.attr("abs:href").ifBlank { el.attr("href") }
            val ext = href.substringBefore("?").substringBefore("#").substringAfterLast('.', "").lowercase(Locale.US)
            if (ext in model3dExts || ext in archiveExts || ext in videoExts || ext in audioExts || ext in docExts) {
                register(href)
            }
        }

        // 3. Videos & Audio tags
        doc.select("video[src], video source[src], audio[src], audio source[src]").forEach { el ->
            val hint = if (el.tagName() == "audio" || el.parent()?.tagName() == "audio") WebAssetCategory.AUDIO else WebAssetCategory.VIDEO
            register(el.attr("abs:src").ifBlank { el.attr("src") }, hint)
        }

        // 4. Images (respecting lazy-load attributes in DOM order)
        doc.select("img").forEach { img ->
            val attrs = listOf("data-src", "data-original", "data-lazy-src", "data-url", "src")
            for (attr in attrs) {
                val v = img.attr(attr).trim()
                if (v.isNotBlank() && !v.startsWith("data:")) {
                    register(img.attr("abs:$attr").ifBlank { v }, WebAssetCategory.IMAGE)
                    break
                }
            }
        }

        // 5. Embedded URLs inside inline JS / JSON (catches Sketchfab/Three.js/Babylon.js .glb/.gltf/.obj & CDN media)
        embeddedAssetUrlRegex.findAll(html).forEach { m ->
            val cleaned = m.value.replace("\\/", "/")
            register(cleaned)
        }

        // Sort 3D models & videos first, then images, audio, docs, archives
        return found.values.sortedBy { asset ->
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
        onProgress: (done: Int, total: Int) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val safeFolder = MediaStoreSaver.sanitizeFileName(folderTitle).take(36).ifBlank { "WebAssets" }
        val tempDir = File(context.cacheDir, "webfetch_${System.currentTimeMillis()}").apply { mkdirs() }
        val downloadedFiles = mutableListOf<Pair<File, String>>()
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
                                    downloadedFiles += file to asset.mimeType.ifBlank { guessMime(asset.extension) }
                                }
                                onProgress(completed, assets.size)
                            }
                        }
                    }
                }.awaitAll()
            }

            if (downloadedFiles.isEmpty()) {
                throw IllegalStateException("No selected files could be downloaded (remote server blocked or returned empty).")
            }

            if (asZipArchive) {
                val zipFile = File(context.cacheDir, "${safeFolder}_${System.currentTimeMillis()}.zip")
                try {
                    ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
                        downloadedFiles.forEach { (f, _) ->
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
                    "Saved ${downloadedFiles.size} file(s) as ZIP -> ${saved.locationLabel}"
                } finally {
                    zipFile.delete()
                }
            } else {
                downloadedFiles.forEach { (f, mime) ->
                    MediaStoreSaver.saveFileToSubfolder(
                        context = context,
                        sourceFile = f,
                        subfolderName = safeFolder,
                        displayName = f.name,
                        mimeType = mime,
                    )
                }
                "Saved ${downloadedFiles.size} file(s) -> Downloads/Clipper/$safeFolder/"
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    /**
     * Mode 2: Fetches the WHOLE PAGE + all images, CSS stylesheets, and JS assets at once,
     * rewrites HTML references to local relative paths (`assets/...`), and saves into the
     * Offline Vault so it opens instantly offline with zero slow loading.
     */
    suspend fun fetchWholePageOffline(
        context: Context,
        rawUrl: String,
        onProgress: (stage: String, done: Int, total: Int) -> Unit,
    ): OfflinePageSnapshot = withContext(Dispatchers.IO) {
        val url = normalizeUrl(rawUrl)
        onProgress("Fetching webpage HTML...", 0, 1)
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()

        val (finalUrl, html) = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code} fetching $url")
            resp.request.url.toString() to resp.body?.string().orEmpty()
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
     */
    fun rewriteHtmlForOfflineSnapshot(
        html: String,
        baseUrl: String,
        urlToRelativePath: Map<String, String>,
    ): String {
        val doc = Jsoup.parse(html, baseUrl)
        // Remove <base> tags that would break local relative file:// resolution
        doc.select("base").remove()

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
                img.removeAttr("data-src")
                img.removeAttr("data-original")
                img.removeAttr("data-lazy-src")
                img.removeAttr("loading")
            }
        }

        // Inject clean mobile responsive polish so offline pages always fit screen cleanly
        doc.head()?.append(
            "<style>img{max-width:100%!important;height:auto!important;}body{overflow-x:hidden!important;}</style>"
        )
        return doc.outerHtml()
    }

    /**
     * Mode 3: Fetches HTML + linked CSS, JavaScript, and inline JSON-LD/style/script blocks.
     */
    suspend fun fetchSourceCodeBundle(rawUrl: String): Pair<String, List<FetchedSourceFile>> = withContext(Dispatchers.IO) {
        val url = normalizeUrl(rawUrl)
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()

        val (finalUrl, html) = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code} fetching $url")
            resp.request.url.toString() to resp.body?.string().orEmpty()
        }

        val doc = Jsoup.parse(html, finalUrl)
        val title = doc.title().trim().ifBlank {
            runCatching { URI(finalUrl).host.orEmpty() }.getOrDefault("SourceCode")
        }

        val files = mutableListOf<FetchedSourceFile>()
        files += FetchedSourceFile(
            name = "index.html",
            language = "HTML",
            sourceUrl = finalUrl,
            content = html,
            lineCount = html.lines().size,
        )

        // Extract inline JSON-LD structured data blocks
        doc.select("script[type=application/ld+json]").forEachIndexed { idx, el ->
            val raw = el.data().trim()
            if (raw.isNotBlank()) {
                val pretty = runCatching { JSONObject(raw).toString(2) }.getOrDefault(raw)
                files += FetchedSourceFile(
                    name = "schema_${idx + 1}.json",
                    language = "JSON",
                    sourceUrl = finalUrl,
                    content = pretty,
                    lineCount = pretty.lines().size,
                )
            }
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
                            val r = Request.Builder().url(extUrl).header("User-Agent", USER_AGENT).header("Referer", finalUrl).build()
                            client.newCall(r).execute().use { resp ->
                                if (!resp.isSuccessful) return@runCatching null
                                val text = resp.body?.string()?.take(250_000) ?: return@runCatching null
                                val name = extractFilenameFromUrl(extUrl, "").ifBlank { "asset.${lang.lowercase(Locale.US)}" }
                                FetchedSourceFile(
                                    name = name,
                                    language = lang,
                                    sourceUrl = extUrl,
                                    content = text,
                                    lineCount = text.lines().size,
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
            val assetsDir = File(dir, "assets")
            val imgs = assetsDir.listFiles()
                ?.filter { it.isFile && it.name.startsWith("img_") && it.length() > 1500L }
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
            )
        }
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
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .apply { if (referer.isNotBlank()) header("Referer", referer) }
                .build()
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
        val attrs = listOf("data-src", "data-original", "data-lazy-src", "data-url", "src")
        for (attr in attrs) {
            val raw = img.attr(attr).trim()
            if (raw.isBlank() || raw.startsWith("data:")) continue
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
