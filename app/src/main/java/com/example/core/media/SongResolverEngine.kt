package com.example.core.media

import android.content.Context
import com.example.core.music.IdentifiedSong
import com.example.core.music.MusicMatchSource
import com.example.core.music.MusicRecognitionApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class SongUrlPlatform(val displayLabel: String, val badge: String) {
    YOUTUBE_MUSIC("YouTube Music", "YT MUSIC"),
    YOUTUBE("YouTube", "YOUTUBE"),
    SOUNDCLOUD("SoundCloud", "SOUNDCLOUD"),
    BANDCAMP("Bandcamp", "BANDCAMP"),
    SPOTIFY("Spotify", "SPOTIFY"),
    APPLE_MUSIC("Apple Music", "APPLE MUSIC"),
    DEEZER("Deezer", "DEEZER"),
    SHAZAM("Shazam", "SHAZAM"),
    SOCIAL_OR_OTHER("Media Link", "AUDIO"),
}

data class ResolvedSongTrack(
    val originalUrl: String,
    val resolvedUrl: String,
    val platform: SongUrlPlatform,
    val title: String,
    val artist: String,
    val album: String? = null,
    val releaseYear: String? = null,
    val durationSec: Long = 0L,
    val artworkUrl: String? = null,
    val previewAudioUrl: String? = null,
    val downloadTarget: String,
    val isBridgedCatalogLink: Boolean = false,
    val sourceNote: String = "",
)

/**
 * Resolves any pasted song URL — direct audio platforms (YouTube Music, YouTube, SoundCloud,
 * Bandcamp, TikTok/Reels/Direct audio) as well as catalog links (Spotify, Apple Music, Deezer,
 * Shazam) — into verified track metadata, artwork, preview URL, and a downloadable full-audio target.
 */
object SongResolverEngine {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun classifySongUrl(rawUrl: String): SongUrlPlatform {
        val lower = rawUrl.trim().lowercase(Locale.US)
        return when {
            lower.contains("music.youtube.com") -> SongUrlPlatform.YOUTUBE_MUSIC
            lower.contains("youtube.com") || lower.contains("youtu.be") -> SongUrlPlatform.YOUTUBE
            lower.contains("soundcloud.com") || lower.contains("on.soundcloud.com") -> SongUrlPlatform.SOUNDCLOUD
            lower.contains("bandcamp.com") -> SongUrlPlatform.BANDCAMP
            lower.contains("spotify.com") || lower.contains("spotify.link") -> SongUrlPlatform.SPOTIFY
            lower.contains("music.apple.com") || lower.contains("itunes.apple.com") -> SongUrlPlatform.APPLE_MUSIC
            lower.contains("deezer.com") || lower.contains("deezer.page.link") -> SongUrlPlatform.DEEZER
            lower.contains("shazam.com") -> SongUrlPlatform.SHAZAM
            else -> SongUrlPlatform.SOCIAL_OR_OTHER
        }
    }

    fun extractAppleMusicTrackId(url: String): String? {
        val queryMatch = Regex("""[?&]i=(\d{5,})""").find(url)
        if (queryMatch != null) return queryMatch.groupValues[1]
        val songPathMatch = Regex("""/song/[^/]+/(\d{5,})""").find(url)
        if (songPathMatch != null) return songPathMatch.groupValues[1]
        return null
    }

    fun extractDeezerTrackId(url: String): String? {
        val m = Regex("""/track/(\d{4,})""").find(url)
        return m?.groupValues?.get(1)
    }

    fun buildSearchTargetQuery(title: String, artist: String?): String {
        val cleanTitle = MusicRecognitionApiClient.stripNoiseTokens(title).ifBlank { title.trim() }
        val cleanArtist = artist?.let { MusicRecognitionApiClient.stripNoiseTokens(it) }?.takeIf { it.isNotBlank() }
        val q = listOfNotNull(cleanArtist, cleanTitle).joinToString(" ").trim()
        return "ytsearch1:$q official audio"
    }

    fun parseMetaTagContent(html: String, propertyOrName: String): String? {
        val escaped = Regex.escape(propertyOrName)
        val patternA = Regex(
            """<meta[^>]+(?:property|name)\s*=\s*["']$escaped["'][^>]+content\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE,
        )
        val patternB = Regex(
            """<meta[^>]+content\s*=\s*["']([^"']+)["'][^>]+(?:property|name)\s*=\s*["']$escaped["']""",
            RegexOption.IGNORE_CASE,
        )
        val raw = patternA.find(html)?.groupValues?.get(1)
            ?: patternB.find(html)?.groupValues?.get(1)
            ?: return null
        return decodeBasicHtmlEntities(raw).trim().takeIf { it.isNotBlank() }
    }

    private fun decodeBasicHtmlEntities(text: String): String = text
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&#x27;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")

    suspend fun resolveSongUrl(
        context: Context,
        rawUrl: String,
    ): ResolvedSongTrack = withContext(Dispatchers.IO) {
        val normalizedUrl = YoutubeDlMediaEngine.normalizeAndValidateUrl(rawUrl)
        val finalUrl = resolveRedirectIfShortLink(normalizedUrl)
        val sanitized = YoutubeDlMediaEngine.sanitizeMediaUrl(finalUrl)
        val platform = classifySongUrl(sanitized)

        when (platform) {
            SongUrlPlatform.SPOTIFY -> resolveSpotifyLink(normalizedUrl, sanitized)
            SongUrlPlatform.APPLE_MUSIC -> resolveAppleMusicLink(normalizedUrl, sanitized)
            SongUrlPlatform.DEEZER -> resolveDeezerLink(normalizedUrl, sanitized)
            SongUrlPlatform.SHAZAM -> resolveShazamLink(normalizedUrl, sanitized)
            SongUrlPlatform.YOUTUBE_MUSIC,
            SongUrlPlatform.YOUTUBE,
            SongUrlPlatform.SOUNDCLOUD,
            SongUrlPlatform.BANDCAMP,
            SongUrlPlatform.SOCIAL_OR_OTHER -> resolveDirectYtdlpSong(context, normalizedUrl, sanitized, platform)
        }
    }

    private fun resolveRedirectIfShortLink(url: String): String {
        val lower = url.lowercase(Locale.US)
        val isShort = lower.contains("spotify.link") ||
            lower.contains("deezer.page.link") ||
            lower.contains("on.soundcloud.com") ||
            lower.contains("tinyurl.com")
        if (!isShort) return url
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                resp.request.url.toString()
            }
        }.getOrDefault(url)
    }

    private suspend fun resolveDirectYtdlpSong(
        context: Context,
        originalUrl: String,
        sanitizedUrl: String,
        platform: SongUrlPlatform,
    ): ResolvedSongTrack {
        val meta = YoutubeDlMediaEngine.fetchMediaMetadata(context, sanitizedUrl)
        val candidates = MusicRecognitionApiClient.extractMusicCandidatesFromMetadata(
            videoTitle = meta.title,
            uploader = meta.uploader,
            embeddedTrack = meta.embeddedTrack,
            embeddedArtist = meta.embeddedArtist,
            description = meta.description,
        )
        val top = candidates.firstOrNull()
        val parsedTitle = meta.embeddedTrack?.takeIf { it.isNotBlank() }
            ?: top?.title
            ?: MusicRecognitionApiClient.stripNoiseTokens(meta.title).ifBlank { meta.title }
        val parsedArtist = meta.embeddedArtist?.takeIf { it.isNotBlank() }
            ?: top?.artist
            ?: meta.uploader
            ?: "Unknown Artist"

        val enriched = MusicRecognitionApiClient.enrichSongWithFreeApis(
            IdentifiedSong(
                id = "song_direct_${System.currentTimeMillis()}",
                title = parsedTitle,
                artist = parsedArtist,
                album = meta.embeddedAlbum,
                durationSec = meta.durationSec.toInt(),
                artworkUrl = meta.thumbnailUrl,
                matchSource = MusicMatchSource.CATALOG_MATCH,
                confidencePercent = 96,
                sourceLabel = platform.displayLabel,
                sourceUrl = meta.sourceUrl,
            ),
        )

        return ResolvedSongTrack(
            originalUrl = originalUrl,
            resolvedUrl = meta.sourceUrl,
            platform = platform,
            title = enriched.title,
            artist = enriched.artist,
            album = enriched.album ?: meta.embeddedAlbum,
            releaseYear = enriched.releaseYear,
            durationSec = if (meta.durationSec > 0L) meta.durationSec else enriched.durationSec.toLong(),
            artworkUrl = meta.thumbnailUrl ?: enriched.artworkUrl,
            previewAudioUrl = enriched.previewAudioUrl,
            downloadTarget = meta.sourceUrl,
            isBridgedCatalogLink = false,
            sourceNote = "Direct ${meta.extractorName ?: platform.displayLabel} stream",
        )
    }

    private suspend fun resolveSpotifyLink(originalUrl: String, cleanUrl: String): ResolvedSongTrack {
        var title = ""
        var artist = ""
        var artwork: String? = null

        // 1. Spotify oEmbed endpoint (returns exact song title & thumbnail_url with zero auth)
        runCatching {
            val enc = URLEncoder.encode(cleanUrl, "UTF-8")
            val oembedReq = Request.Builder()
                .url("https://open.spotify.com/oembed?url=$enc")
                .header("User-Agent", "ClipperAndroid/1.0")
                .get()
                .build()
            httpClient.newCall(oembedReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    title = obj.optString("title").trim()
                    artwork = obj.optString("thumbnail_url").takeIf { it.startsWith("http") }
                }
            }
        }

        // 2. Fetch Spotify page OpenGraph tags to recover artist name ("Artist · Song · Year" or "Listen to X on Spotify. Artist · Song")
        runCatching {
            val html = fetchHtmlText(cleanUrl)
            if (html != null) {
                val ogTitle = parseMetaTagContent(html, "og:title")
                val ogDesc = parseMetaTagContent(html, "og:description")
                val ogImg = parseMetaTagContent(html, "og:image")
                if (artwork.isNullOrBlank() && ogImg?.startsWith("http") == true) artwork = ogImg
                if (title.isBlank() && !ogTitle.isNullOrBlank()) title = ogTitle
                if (!ogDesc.isNullOrBlank()) {
                    // Typical format: "Artist · Song · 2024" or "Listen to Title on Spotify. Artist · Song · 2024."
                    val normalizedDesc = ogDesc
                        .replace(Regex("""(?i)^Listen to .*? on Spotify\.\s*"""), "")
                    val parts = normalizedDesc.split("·").map { it.trim() }.filter { it.isNotBlank() }
                    if (parts.isNotEmpty() && !parts[0].equals("Song", ignoreCase = true) && !parts[0].equals("Spotify", ignoreCase = true)) {
                        artist = parts[0]
                    }
                }
            }
        }

        require(title.isNotBlank()) {
            "Could not read Spotify track info. Make sure it's a public Spotify song link."
        }

        val enriched = MusicRecognitionApiClient.enrichSongWithFreeApis(
            IdentifiedSong(
                id = "spotify_${System.currentTimeMillis()}",
                title = title,
                artist = artist.ifBlank { title },
                artworkUrl = artwork,
                matchSource = MusicMatchSource.CATALOG_MATCH,
                confidencePercent = 94,
                sourceLabel = "Spotify",
                sourceUrl = cleanUrl,
            ),
        )
        val finalArtist = if (artist.isNotBlank()) artist else enriched.artist
        return ResolvedSongTrack(
            originalUrl = originalUrl,
            resolvedUrl = cleanUrl,
            platform = SongUrlPlatform.SPOTIFY,
            title = enriched.title.ifBlank { title },
            artist = finalArtist,
            album = enriched.album,
            releaseYear = enriched.releaseYear,
            durationSec = enriched.durationSec.toLong(),
            artworkUrl = artwork ?: enriched.artworkUrl,
            previewAudioUrl = enriched.previewAudioUrl,
            downloadTarget = buildSearchTargetQuery(enriched.title.ifBlank { title }, finalArtist),
            isBridgedCatalogLink = true,
            sourceNote = "Matched Spotify catalog track to full studio audio stream",
        )
    }

    private suspend fun resolveAppleMusicLink(originalUrl: String, cleanUrl: String): ResolvedSongTrack {
        val trackId = extractAppleMusicTrackId(cleanUrl)
        var baseSong: IdentifiedSong? = null

        if (trackId != null) {
            runCatching {
                val req = Request.Builder()
                    .url("https://itunes.apple.com/lookup?id=$trackId&entity=song")
                    .header("User-Agent", "ClipperAndroid/1.0")
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("results")
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val item = arr.optJSONObject(i) ?: continue
                                if (item.optString("wrapperType") == "track" || item.has("trackName")) {
                                    val t = item.optString("trackName").trim()
                                    val a = item.optString("artistName").trim()
                                    if (t.isNotBlank() && a.isNotBlank()) {
                                        baseSong = IdentifiedSong(
                                            id = "apple_$trackId",
                                            title = t,
                                            artist = a,
                                            album = item.optString("collectionName").takeIf { it.isNotBlank() },
                                            releaseYear = item.optString("releaseDate").take(4).takeIf { it.length == 4 },
                                            genre = item.optString("primaryGenreName").takeIf { it.isNotBlank() },
                                            durationSec = (item.optLong("trackTimeMillis", 0L) / 1000L).toInt(),
                                            artworkUrl = item.optString("artworkUrl100")
                                                .takeIf { it.startsWith("http") }
                                                ?.replace("100x100bb", "600x600bb"),
                                            previewAudioUrl = item.optString("previewUrl").takeIf { it.startsWith("http") },
                                            matchSource = MusicMatchSource.CATALOG_MATCH,
                                            confidencePercent = 98,
                                            sourceLabel = "Apple Music",
                                            sourceUrl = cleanUrl,
                                        )
                                        break
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (baseSong == null) {
            val html = fetchHtmlText(cleanUrl).orEmpty()
            val ogTitle = parseMetaTagContent(html, "og:title").orEmpty()
                .replace(Regex("""(?i)\s+on Apple Music$"""), "")
                .trim()
            val ogImg = parseMetaTagContent(html, "og:image")
            val byMatch = Regex("""(?i)^(.+?)\s+by\s+(.+)$""").find(ogTitle)
            val t = byMatch?.groupValues?.get(1)?.trim() ?: ogTitle
            val a = byMatch?.groupValues?.get(2)?.trim() ?: ""
            require(t.isNotBlank()) {
                "Could not resolve Apple Music track info. Try pasting a specific song link (?i=...)."
            }
            baseSong = IdentifiedSong(
                id = "apple_${System.currentTimeMillis()}",
                title = t,
                artist = a.ifBlank { t },
                artworkUrl = ogImg,
                matchSource = MusicMatchSource.CATALOG_MATCH,
                confidencePercent = 92,
                sourceLabel = "Apple Music",
                sourceUrl = cleanUrl,
            )
        }

        val enriched = MusicRecognitionApiClient.enrichSongWithFreeApis(baseSong!!)
        return ResolvedSongTrack(
            originalUrl = originalUrl,
            resolvedUrl = cleanUrl,
            platform = SongUrlPlatform.APPLE_MUSIC,
            title = enriched.title,
            artist = enriched.artist,
            album = enriched.album,
            releaseYear = enriched.releaseYear,
            durationSec = enriched.durationSec.toLong(),
            artworkUrl = enriched.artworkUrl,
            previewAudioUrl = enriched.previewAudioUrl,
            downloadTarget = buildSearchTargetQuery(enriched.title, enriched.artist),
            isBridgedCatalogLink = true,
            sourceNote = "Matched Apple Music track to full studio audio stream",
        )
    }

    private suspend fun resolveDeezerLink(originalUrl: String, cleanUrl: String): ResolvedSongTrack {
        val trackId = extractDeezerTrackId(cleanUrl)
        require(trackId != null) { "Paste a Deezer track link (e.g. deezer.com/track/...)." }

        val req = Request.Builder()
            .url("https://api.deezer.com/track/$trackId")
            .header("User-Agent", "ClipperAndroid/1.0")
            .get()
            .build()
        val item = httpClient.newCall(req).execute().use { resp ->
            require(resp.isSuccessful) { "Deezer track lookup failed (HTTP ${resp.code})." }
            JSONObject(resp.body?.string().orEmpty())
        }
        val title = item.optString("title").trim()
        val artist = item.optJSONObject("artist")?.optString("name")?.trim().orEmpty()
        require(title.isNotBlank() && artist.isNotBlank()) { "Deezer link did not return track details." }

        val albumObj = item.optJSONObject("album")
        val art = albumObj?.optString("cover_xl")?.takeIf { it.isNotBlank() }
            ?: albumObj?.optString("cover_big")?.takeIf { it.isNotBlank() }
        val durationSec = item.optLong("duration", 0L)
        val preview = item.optString("preview").takeIf { it.startsWith("http") }

        return ResolvedSongTrack(
            originalUrl = originalUrl,
            resolvedUrl = cleanUrl,
            platform = SongUrlPlatform.DEEZER,
            title = title,
            artist = artist,
            album = albumObj?.optString("title")?.takeIf { it.isNotBlank() },
            releaseYear = item.optString("release_date").take(4).takeIf { it.length == 4 },
            durationSec = durationSec,
            artworkUrl = art,
            previewAudioUrl = preview,
            downloadTarget = buildSearchTargetQuery(title, artist),
            isBridgedCatalogLink = true,
            sourceNote = "Matched Deezer track to full studio audio stream",
        )
    }

    private suspend fun resolveShazamLink(originalUrl: String, cleanUrl: String): ResolvedSongTrack {
        val html = fetchHtmlText(cleanUrl).orEmpty()
        val rawOg = parseMetaTagContent(html, "og:title").orEmpty()
            .replace(Regex("""(?i)\s*\|\s*Shazam$"""), "")
            .trim()
        val ogImg = parseMetaTagContent(html, "og:image")
        val parts = rawOg.split(" - ", " – ").map { it.trim() }.filter { it.isNotBlank() }
        val title = parts.getOrNull(0).orEmpty()
        val artist = parts.getOrNull(1).orEmpty()
        require(title.isNotBlank()) { "Could not read Shazam track details." }

        val enriched = MusicRecognitionApiClient.enrichSongWithFreeApis(
            IdentifiedSong(
                id = "shazam_link_${System.currentTimeMillis()}",
                title = title,
                artist = artist.ifBlank { title },
                artworkUrl = ogImg,
                matchSource = MusicMatchSource.CATALOG_MATCH,
                confidencePercent = 92,
                sourceLabel = "Shazam",
                sourceUrl = cleanUrl,
            ),
        )
        return ResolvedSongTrack(
            originalUrl = originalUrl,
            resolvedUrl = cleanUrl,
            platform = SongUrlPlatform.SHAZAM,
            title = enriched.title,
            artist = enriched.artist,
            album = enriched.album,
            releaseYear = enriched.releaseYear,
            durationSec = enriched.durationSec.toLong(),
            artworkUrl = ogImg ?: enriched.artworkUrl,
            previewAudioUrl = enriched.previewAudioUrl,
            downloadTarget = buildSearchTargetQuery(enriched.title, enriched.artist),
            isBridgedCatalogLink = true,
            sourceNote = "Matched Shazam track to full studio audio stream",
        )
    }

    private fun fetchHtmlText(url: String): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string()?.take(180_000) else null
        }
    }.getOrNull()
}
