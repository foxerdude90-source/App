package com.example.core.music

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Multi-Stage Deep Internal Song Research Engine.
 *
 * After capturing full-length audio (not restricted to 4 seconds), detailed beat/rhythm signatures,
 * and detailed lyrics, this engine systematically researches across every open music source and
 * mathematically verifies top candidates against the user's actual audio:
 *
 *  1. Full-Sample Beat Grid, BPM, Kick/Snare/Hi-Hat Energy, Chroma & Chromaprint Extraction
 *  2. Multi-Window SongRec/Shazam v5 Acoustic Fingerprinting across distinct musical windows
 *     (clean raw PCM first so harmonics aren't distorted, plus denoised & isolated retries)
 *  3. Detailed Multi-Phrase Lyric Research across LRCLIB (3M+ songs), Deezer, Apple iTunes,
 *     and MusicBrainz using sliding chorus/verse n-grams + full-line matching
 *  4. Embedded Video/File Credit & Catalog Cross-Research
 *  5. Beat/BPM Alignment (Deezer Track Detail BPM vs Detected BPM with 0.5x/2x tolerance)
 *     + Mathematical 30-Second Preview Acoustic Verification (downloads & decodes candidate preview
 *       audio and runs Chromaprint BER + 2D Constellation Delta-T + 12-Bin Chroma Cosine Similarity
 *       directly against the user's captured audio!)
 *  6. High-Confidence Offline Vault Fallback + Full Artwork, Synced `.lrc` Lyrics & Preview Enrichment.
 */
object DeepSongResearchEngine {

    private val STOP_WORDS = setOf(
        "the", "and", "for", "that", "with", "this", "from", "your", "have", "just",
        "like", "what", "when", "where", "they", "them", "then", "into", "about", "there",
        "here", "been", "were", "will", "would", "could", "should", "yeah", "oh", "ooh",
        "uh", "na", "la", "da", "hey", "whoa", "gonna", "wanna",
    )

    data class ScoredCandidate(
        val song: IdentifiedSong,
        val deezerTrackId: Long? = null,
        val sourceHits: MutableSet<String> = mutableSetOf(),
        var lyricMatchPercent: Int = 0,
        var candidateBpm: Float? = null,
        var beatMatchPercent: Int? = null,
        var acousticVerifyPercent: Int? = null,
        var chromaSimilarityPercent: Int? = null,
        var baseScore: Float = 0f,
    ) {
        fun totalScore(): Float {
            var s = baseScore
            // Consensus bonus when multiple independent engines find the same song
            s += (sourceHits.size - 1).coerceAtLeast(0) * 14f
            // Lyric overlap weight
            s += lyricMatchPercent * 0.42f
            // Studio BPM vs detected beats alignment
            beatMatchPercent?.let { bm ->
                s += (bm - 50).coerceAtLeast(0) * 0.35f
            }
            // Mathematical audio preview verification (strongest signal!)
            acousticVerifyPercent?.let { av ->
                s += av * 1.15f
            }
            chromaSimilarityPercent?.let { cs ->
                if (cs >= 72) s += (cs - 65) * 0.45f
            }
            return s
        }
    }

    /**
     * Pure JVM-testable helper: splits detailed multi-line captured lyrics into high-signal
     * chorus/hook search phrases (avoiding noisy single words or truncated fragments).
     */
    fun extractHighSignalLyricQueries(rawLyrics: String): List<String> {
        val cleanedLines = rawLyrics
            .replace("\r\n", "\n")
            .split('\n', ',', ';', '.', '?', '!')
            .map { line ->
                line.replace(Regex("""[^\p{L}\p{N}'\s-]"""), " ")
                    .replace(Regex("""\s+"""), " ")
                    .trim()
            }
            .filter { it.length >= 6 }

        if (cleanedLines.isEmpty()) return emptyList()

        val queries = LinkedHashSet<String>()

        // 1. Keep up to 3 longest/most distinctive complete lines (chorus lines tend to be 4..12 words)
        cleanedLines
            .sortedByDescending { line ->
                val words = line.split(' ').filter { it.length >= 2 }
                val contentWords = words.count { it.lowercase(Locale.US) !in STOP_WORDS }
                contentWords * 3 + words.size.coerceAtMost(10)
            }
            .take(3)
            .forEach { queries.add(it.take(96)) }

        // 2. Build sliding 6-word phrase windows across the full joined lyric transcript
        val allWords = cleanedLines.joinToString(" ").split(' ').filter { it.isNotBlank() }
        if (allWords.size >= 8) {
            val winSize = 6
            val step = 4
            var i = 0
            while (i + winSize <= allWords.size && queries.size < 6) {
                val slice = allWords.subList(i, i + winSize)
                val meaningful = slice.count { it.lowercase(Locale.US) !in STOP_WORDS && it.length >= 3 }
                if (meaningful >= 3) {
                    queries.add(slice.joinToString(" "))
                }
                i += step
            }
        }

        // 3. Distinctive non-stopword keyword query (great when speech recognition misheard filler words)
        val distinctKeywords = allWords
            .map { it.lowercase(Locale.US) }
            .filter { it.length >= 4 && it !in STOP_WORDS }
            .distinct()
            .take(6)
        if (distinctKeywords.size >= 3) {
            queries.add(distinctKeywords.joinToString(" "))
        }

        return queries.take(6)
    }

    /**
     * Pure JVM-testable helper: measures how strongly the user's captured lyrics appear inside
     * a candidate song's full lyrics (0..100%), combining exact phrase hit + token recall.
     */
    fun computeLyricTextMatchPercent(capturedLyrics: String, songLyrics: String?): Int {
        if (capturedLyrics.isBlank() || songLyrics.isNullOrBlank()) return 0
        val normCaptured = capturedLyrics.lowercase(Locale.US)
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        val normSong = songLyrics.lowercase(Locale.US)
            .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (normCaptured.length < 4 || normSong.length < 10) return 0

        // Exact substring bonus
        if (normSong.contains(normCaptured)) return 98

        val capWords = normCaptured.split(' ').filter { it.length >= 3 && it !in STOP_WORDS }
        val songWordSet = normSong.split(' ').filter { it.length >= 3 }.toSet()
        if (capWords.isEmpty() || songWordSet.isEmpty()) return 0

        val hitCount = capWords.count { it in songWordSet }
        val recall = hitCount.toFloat() / capWords.size.toFloat()

        // Also check 3-word consecutive n-gram matches to prevent random bag-of-words false positives
        val allCapTokens = normCaptured.split(' ').filter { it.isNotBlank() }
        var trigramHits = 0
        var trigramTotal = 0
        if (allCapTokens.size >= 3) {
            for (i in 0..allCapTokens.size - 3) {
                trigramTotal++
                val trigram = "${allCapTokens[i]} ${allCapTokens[i + 1]} ${allCapTokens[i + 2]}"
                if (normSong.contains(trigram)) trigramHits++
            }
        }
        val trigramRatio = if (trigramTotal > 0) trigramHits.toFloat() / trigramTotal.toFloat() else 0f

        val combined = (recall * 0.62f + trigramRatio * 0.38f) * 100f
        return combined.roundToInt().coerceIn(0, 97)
    }

    /**
     * Executes the complete 6-stage Deep Internal Song Research Pipeline.
     */
    suspend fun runDeepResearch(
        context: Context,
        left: FloatArray,
        right: FloatArray?,
        sampleRateHz: Int,
        filterMode: AudioDspFilterMode,
        vaultTracks: List<VaultTrackEntry>,
        sourceLabel: String,
        sourceUrl: String? = null,
        windowStartSec: Float = 0f,
        metadataFallbackCandidates: List<MusicRecognitionApiClient.ParsedMusicCandidate> = emptyList(),
        detailedLyrics: String = "",
        onStatus: (String) -> Unit = {},
        onResearchStepsUpdate: (List<DeepResearchStep>) -> Unit = {},
    ): SongDetectionResult = withContext(Dispatchers.IO) {
        val steps = mutableListOf<DeepResearchStep>()
        fun upsertStep(step: DeepResearchStep) {
            val idx = steps.indexOfFirst { it.id == step.id }
            if (idx >= 0) steps[idx] = step else steps.add(step)
            onResearchStepsUpdate(steps.toList())
        }

        val capturedLyricLines = detailedLyrics.lines().map { it.trim() }.filter { it.length >= 3 }

        // Allow lyrics-only deep research if user has detailed lyrics without loaded audio
        if (left.isEmpty() && detailedLyrics.trim().length < 4) {
            return@withContext SongDetectionResult(
                primarySong = null,
                diagnosticMessage = "Capture audio or enter lyrics first to start Deep Research.",
            )
        }

        val sampleDurationSec = if (left.isNotEmpty() && sampleRateHz > 0) {
            left.size.toFloat() / sampleRateHz.toFloat()
        } else 0f

        // ---------------------------------------------------------------------
        // STAGE 1: Full-Sample Beat Grid, Rhythm, Key, Chroma & Fingerprinting
        // ---------------------------------------------------------------------
        var beatProfile: BeatAnalysisProfile? = null
        var telemetry: MusicalTelemetry? = null
        var constellation: AudioAcousticDspEngine.ConstellationFingerprintResult? = null
        var chromaprint: ChromaprintEngine.ChromaprintFingerprint? = null
        var rawMono: FloatArray = FloatArray(0)
        var conditioned: FloatArray = FloatArray(0)
        var distinctWindows: List<AudioAcousticDspEngine.SelectedAudioWindow> = emptyList()

        if (left.isNotEmpty()) {
            val t0 = System.currentTimeMillis()
            onStatus("Stage 1/6: Analyzing beats, tempo, chroma & fingerprints across ${String.format(Locale.US, "%.1f", sampleDurationSec)}s...")
            upsertStep(
                DeepResearchStep(
                    id = "stage_dsp",
                    stageTitle = "Beat, Rhythm & Acoustic Profiling",
                    sourceLabel = "Local DSP Engine",
                    detail = "Extracting beat grid, kick/snare/hi-hat energy, chroma & Chromaprint across ${String.format(Locale.US, "%.1f", sampleDurationSec)}s...",
                    status = DeepResearchStepStatus.RUNNING,
                ),
            )

            rawMono = if (right != null && right.size == left.size) {
                FloatArray(left.size) { i -> 0.5f * (left[i] + right[i]) }
            } else {
                left
            }
            conditioned = AudioAcousticDspEngine.applyDspConditioning(left, right, sampleRateHz, filterMode)
            beatProfile = AudioAcousticDspEngine.analyzeBeatGridAndRhythm(rawMono, sampleRateHz)
            constellation = AudioAcousticDspEngine.extractConstellationFingerprint(conditioned, sampleRateHz)
            chromaprint = ChromaprintEngine.computeFingerprint(conditioned, sampleRateHz)
            telemetry = AudioAcousticDspEngine.analyzeMusicalTelemetry(
                samples = conditioned,
                sampleRateHz = sampleRateHz,
                constellation = constellation,
                windowStartSec = windowStartSec,
            ).let { t ->
                // Prefer full-sample beat grid BPM if autocorrelation returned 0
                if (t.bpm <= 0f && beatProfile.bpm > 0f) t.copy(bpm = beatProfile.bpm) else t
            }
            distinctWindows = AudioAcousticDspEngine.selectTopDistinctWindows(
                samples = rawMono,
                sampleRateHz = sampleRateHz,
                windowDurationSec = 9.0f,
                maxWindows = 4,
            )

            val bpmStr = if (beatProfile.bpm > 0f) "${String.format(Locale.US, "%.1f", beatProfile.bpm)} BPM" else "Free tempo"
            upsertStep(
                DeepResearchStep(
                    id = "stage_dsp",
                    stageTitle = "Beat, Rhythm & Acoustic Profiling",
                    sourceLabel = "Local DSP Engine",
                    detail = "$bpmStr • ${beatProfile.beatCount} beats (${beatProfile.beatRegularityPercent}% steady) • ${telemetry.musicalKey} • ${distinctWindows.size} scan windows",
                    status = DeepResearchStepStatus.CHECKED,
                    elapsedMs = System.currentTimeMillis() - t0,
                ),
            )
        }

        val cpSig = chromaprint?.encodedSignature?.takeIf { it.isNotBlank() }
        val cpSubsList = chromaprint?.subfingerprints?.toList().orEmpty()
        var sourcesSearched = 0

        // ---------------------------------------------------------------------
        // STAGE 2: Multi-Window Open Acoustic Fingerprinting (SongRec/Shazam v5)
        // ---------------------------------------------------------------------
        if (left.isNotEmpty() && telemetry != null) {
            val t0 = System.currentTimeMillis()
            sourcesSearched++
            onStatus("Stage 2/6: Multi-window acoustic fingerprint scan (${distinctWindows.size} sections)...")
            upsertStep(
                DeepResearchStep(
                    id = "stage_shazam",
                    stageTitle = "Multi-Window Acoustic Fingerprint",
                    sourceLabel = "Shazam v5 (SongRec)",
                    detail = "Scanning ${distinctWindows.size} distinct high-signal windows across full ${String.format(Locale.US, "%.1f", sampleDurationSec)}s sample...",
                    status = DeepResearchStepStatus.RUNNING,
                ),
            )

            var shazamHit: IdentifiedSong? = null
            var hitWindowDesc = ""

            // Pass A: Clean raw PCM windows (preserves true harmonic peak ratios without tanh distortion)
            for ((idx, win) in distinctWindows.withIndex()) {
                val endSec = (win.startSec + win.durationSec).coerceAtMost(sampleDurationSec)
                onStatus("Stage 2/6: Acoustic scan window ${idx + 1}/${distinctWindows.size} (${String.format(Locale.US, "%.1f", win.startSec)}s–${String.format(Locale.US, "%.1f", endSec)}s)...")
                val hit = MusicRecognitionApiClient.queryShazamOpenEndpoint(
                    pcm = win.samples,
                    sampleRateHz = sampleRateHz,
                    telemetry = telemetry,
                    sourceLabel = sourceLabel,
                    sourceUrl = sourceUrl,
                )
                if (hit != null) {
                    shazamHit = hit
                    hitWindowDesc = "Window ${idx + 1} (${String.format(Locale.US, "%.1f", win.startSec)}s–${String.format(Locale.US, "%.1f", endSec)}s)"
                    break
                }
            }

            // Pass B: Noise-gated retry on strongest hook window for noisy mic/ambient recordings
            if (shazamHit == null && distinctWindows.isNotEmpty()) {
                onStatus("Stage 2/6: Retrying peak hook with spectral noise reduction...")
                val bestWin = distinctWindows.first()
                val denoisedWin = AudioAcousticDspEngine.applyDspConditioning(
                    left = bestWin.samples,
                    right = null,
                    sampleRateHz = sampleRateHz,
                    mode = AudioDspFilterMode.CLEAN_DENOISE,
                )
                val hit = MusicRecognitionApiClient.queryShazamOpenEndpoint(
                    pcm = denoisedWin,
                    sampleRateHz = sampleRateHz,
                    telemetry = telemetry,
                    sourceLabel = sourceLabel,
                    sourceUrl = sourceUrl,
                )
                if (hit != null) {
                    shazamHit = hit
                    hitWindowDesc = "Noise-gated hook (${String.format(Locale.US, "%.1f", bestWin.startSec)}s)"
                }
            }

            // Pass C: Custom selected DSP filter (e.g., Vocals Only or Instrumental) if active
            if (shazamHit == null && filterMode != AudioDspFilterMode.FULL_MIX && filterMode != AudioDspFilterMode.CLEAN_DENOISE) {
                val bestCondWin = AudioAcousticDspEngine.selectBestMusicWindow(conditioned, sampleRateHz, windowDurationSec = 9.0f)
                val hit = MusicRecognitionApiClient.queryShazamOpenEndpoint(
                    pcm = bestCondWin.samples,
                    sampleRateHz = sampleRateHz,
                    telemetry = telemetry,
                    sourceLabel = sourceLabel,
                    sourceUrl = sourceUrl,
                )
                if (hit != null) {
                    shazamHit = hit
                    hitWindowDesc = "${filterMode.label} isolated window"
                }
            }

            if (shazamHit != null) {
                upsertStep(
                    DeepResearchStep(
                        id = "stage_shazam",
                        stageTitle = "Multi-Window Acoustic Fingerprint",
                        sourceLabel = "Shazam v5 (SongRec)",
                        detail = "Matched \"${shazamHit.title}\" by ${shazamHit.artist} on $hitWindowDesc",
                        status = DeepResearchStepStatus.MATCHED,
                        elapsedMs = System.currentTimeMillis() - t0,
                    ),
                )

                onStatus("Enriching matched song with studio BPM, artwork & synced lyrics...")
                val enriched = MusicRecognitionApiClient.enrichSongWithFreeApis(
                    shazamHit.copy(chromaprintSignature = cpSig),
                )
                val lyricScore = if (detailedLyrics.isNotBlank()) {
                    computeLyricTextMatchPercent(detailedLyrics, enriched.plainLyrics)
                } else null

                val report = DeepResearchReport(
                    steps = steps.toList(),
                    sampleDurationSec = sampleDurationSec,
                    windowsScannedCount = distinctWindows.size,
                    sourcesSearchedCount = sourcesSearched,
                    lyricMatchScorePercent = lyricScore,
                    capturedLyricsLines = capturedLyricLines,
                    summary = "Confirmed by acoustic fingerprint on $hitWindowDesc.",
                )
                return@withContext SongDetectionResult(
                    primarySong = enriched,
                    telemetry = telemetry,
                    beatProfile = beatProfile,
                    researchReport = report,
                    spectrogram = constellation?.spectrogram,
                    constellationHashes = constellation?.hashes.orEmpty(),
                    chromaprintSignature = cpSig,
                    chromaprintSubfingerprints = cpSubsList,
                    diagnosticMessage = "Exact acoustic match found on $hitWindowDesc.",
                    vocalTranscriptHint = detailedLyrics.takeIf { it.isNotBlank() },
                )
            } else {
                upsertStep(
                    DeepResearchStep(
                        id = "stage_shazam",
                        stageTitle = "Multi-Window Acoustic Fingerprint",
                        sourceLabel = "Shazam v5 (SongRec)",
                        detail = "Scanned ${distinctWindows.size} windows + noise-gated hook — pivoting to deep cross-source research",
                        status = DeepResearchStepStatus.CHECKED,
                        elapsedMs = System.currentTimeMillis() - t0,
                    ),
                )
            }
        }

        // Candidate aggregator keyed by normalized "title|artist"
        val candidateMap = LinkedHashMap<String, ScoredCandidate>()
        fun registerCandidate(
            song: IdentifiedSong,
            sourceTag: String,
            baseWeight: Float,
            lyricPct: Int = 0,
            deezerId: Long? = null,
        ) {
            val key = normalizeSongKey(song.title, song.artist)
            val existing = candidateMap[key]
            if (existing == null) {
                val parsedDeezerId = deezerId ?: song.id.removePrefix("deezer_").toLongOrNull()
                candidateMap[key] = ScoredCandidate(
                    song = song,
                    deezerTrackId = parsedDeezerId,
                    sourceHits = mutableSetOf(sourceTag),
                    lyricMatchPercent = lyricPct,
                    baseScore = baseWeight,
                )
            } else {
                existing.sourceHits.add(sourceTag)
                if (lyricPct > existing.lyricMatchPercent) existing.lyricMatchPercent = lyricPct
                if (baseWeight > existing.baseScore) existing.baseScore = baseWeight
                // Merge richer metadata (artwork, preview, lyrics, year) into existing candidate
                val mergedSong = existing.song.copy(
                    artworkUrl = existing.song.artworkUrl ?: song.artworkUrl,
                    previewAudioUrl = existing.song.previewAudioUrl ?: song.previewAudioUrl,
                    album = existing.song.album ?: song.album,
                    releaseYear = existing.song.releaseYear ?: song.releaseYear,
                    genre = existing.song.genre ?: song.genre,
                    plainLyrics = existing.song.plainLyrics ?: song.plainLyrics,
                    syncedLyrics = existing.song.syncedLyrics.ifEmpty { song.syncedLyrics },
                    externalUrl = existing.song.externalUrl ?: song.externalUrl,
                )
                val mergedDeezerId = existing.deezerTrackId ?: deezerId ?: song.id.removePrefix("deezer_").toLongOrNull()
                candidateMap[key] = existing.copy(song = mergedSong, deezerTrackId = mergedDeezerId)
            }
        }

        // ---------------------------------------------------------------------
        // STAGE 3: Detailed Multi-Phrase Lyric Research (LRCLIB + Deezer + iTunes + MusicBrainz)
        // ---------------------------------------------------------------------
        val lyricQueries = extractHighSignalLyricQueries(detailedLyrics)
        if (lyricQueries.isNotEmpty()) {
            val t0 = System.currentTimeMillis()
            sourcesSearched += 4
            onStatus("Stage 3/6: Deep lyric research (${lyricQueries.size} phrases across LRCLIB, Deezer, iTunes & MusicBrainz)...")
            upsertStep(
                DeepResearchStep(
                    id = "stage_lyrics",
                    stageTitle = "Deep Lyric & Catalog Research",
                    sourceLabel = "LRCLIB • Deezer • iTunes • MusicBrainz",
                    detail = "Searching ${lyricQueries.size} extracted lyric hooks across 4 open song databases...",
                    status = DeepResearchStepStatus.RUNNING,
                ),
            )

            var lrcHitCount = 0
            for (phrase in lyricQueries.take(4)) {
                val hits = searchLrclibDetailed(phrase, telemetry, sourceLabel, sourceUrl)
                for ((idx, hit) in hits.withIndex()) {
                    val textOverlap = computeLyricTextMatchPercent(detailedLyrics, hit.plainLyrics)
                    val score = (45f - idx * 5f).coerceAtLeast(25f)
                    registerCandidate(hit, "LRCLIB", score, lyricPct = textOverlap)
                    lrcHitCount++
                }
            }

            // Cross-search primary lyric phrases in Deezer, iTunes & MusicBrainz (handles titles/chorus hooks)
            val topPhrase = lyricQueries.first()
            val deezerLyricHits = MusicRecognitionApiClient.searchDeezerCatalog(
                titleQuery = topPhrase,
                artistQuery = null,
                matchSource = MusicMatchSource.LYRIC_RECOGNITION,
                telemetry = telemetry,
                sourceLabel = sourceLabel,
                sourceUrl = sourceUrl,
            )
            deezerLyricHits.forEachIndexed { i, s ->
                registerCandidate(s, "Deezer", (36f - i * 4f).coerceAtLeast(20f))
            }

            val itunesLyricHits = MusicRecognitionApiClient.searchItunesCatalog(
                query = topPhrase,
                matchSource = MusicMatchSource.LYRIC_RECOGNITION,
                telemetry = telemetry,
                sourceLabel = sourceLabel,
                sourceUrl = sourceUrl,
            )
            itunesLyricHits.forEachIndexed { i, s ->
                registerCandidate(s, "iTunes", (34f - i * 4f).coerceAtLeast(18f))
            }

            val mbHits = MusicRecognitionApiClient.searchMusicBrainzCatalog(
                query = topPhrase,
                telemetry = telemetry,
                sourceLabel = sourceLabel,
                sourceUrl = sourceUrl,
            )
            mbHits.forEachIndexed { i, s ->
                registerCandidate(s, "MusicBrainz", (30f - i * 4f).coerceAtLeast(16f))
            }

            upsertStep(
                DeepResearchStep(
                    id = "stage_lyrics",
                    stageTitle = "Deep Lyric & Catalog Research",
                    sourceLabel = "LRCLIB • Deezer • iTunes • MusicBrainz",
                    detail = "Found ${candidateMap.size} unique song candidates from ${lyricQueries.size} lyric phrases ($lrcHitCount LRCLIB hits)",
                    status = if (candidateMap.isNotEmpty()) DeepResearchStepStatus.MATCHED else DeepResearchStepStatus.CHECKED,
                    elapsedMs = System.currentTimeMillis() - t0,
                ),
            )
        } else {
            upsertStep(
                DeepResearchStep(
                    id = "stage_lyrics",
                    stageTitle = "Deep Lyric & Catalog Research",
                    sourceLabel = "LRCLIB • MusicBrainz",
                    detail = "No lyric lines captured yet — add or dictate lyrics to expand lyric cross-research",
                    status = DeepResearchStepStatus.SKIPPED,
                ),
            )
        }

        // ---------------------------------------------------------------------
        // STAGE 4: Social Metadata / File Title Cross-Research
        // ---------------------------------------------------------------------
        if (metadataFallbackCandidates.isNotEmpty()) {
            val t0 = System.currentTimeMillis()
            sourcesSearched += 2
            onStatus("Stage 4/6: Cross-researching embedded track credits across Deezer, iTunes & MusicBrainz...")
            upsertStep(
                DeepResearchStep(
                    id = "stage_meta",
                    stageTitle = "Embedded Credit Cross-Research",
                    sourceLabel = "Deezer • iTunes • MusicBrainz",
                    detail = "Verifying ${metadataFallbackCandidates.size} parsed title/artist credits...",
                    status = DeepResearchStepStatus.RUNNING,
                ),
            )

            val metaHits = MusicRecognitionApiClient.identifyFromMetadataCandidates(
                candidates = metadataFallbackCandidates,
                telemetry = telemetry,
                sourceLabel = sourceLabel,
                sourceUrl = sourceUrl,
            )
            metaHits.forEachIndexed { i, s ->
                registerCandidate(s, "Metadata", (46f - i * 5f).coerceAtLeast(24f))
            }

            val firstMeta = metadataFallbackCandidates.first()
            val mbMeta = MusicRecognitionApiClient.searchMusicBrainzCatalog(
                query = listOfNotNull(firstMeta.artist, firstMeta.title).joinToString(" "),
                telemetry = telemetry,
                sourceLabel = sourceLabel,
                sourceUrl = sourceUrl,
            )
            mbMeta.forEachIndexed { i, s ->
                registerCandidate(s, "MusicBrainz", (36f - i * 4f).coerceAtLeast(20f))
            }

            upsertStep(
                DeepResearchStep(
                    id = "stage_meta",
                    stageTitle = "Embedded Credit Cross-Research",
                    sourceLabel = "Deezer • iTunes • MusicBrainz",
                    detail = "Cross-referenced ${metaHits.size + mbMeta.size} catalog hits",
                    status = if (metaHits.isNotEmpty() || mbMeta.isNotEmpty()) DeepResearchStepStatus.MATCHED else DeepResearchStepStatus.CHECKED,
                    elapsedMs = System.currentTimeMillis() - t0,
                ),
            )
        }

        // ---------------------------------------------------------------------
        // STAGE 5: Beat/BPM Cross-Check + Mathematical 30s Preview Acoustic Verification!
        // ---------------------------------------------------------------------
        if (candidateMap.isNotEmpty() && left.isNotEmpty() && beatProfile != null) {
            val t0 = System.currentTimeMillis()
            sourcesSearched++
            val topCandidates = candidateMap.values
                .sortedByDescending { it.totalScore() }
                .take(4)

            onStatus("Stage 5/6: Verifying candidate BPM beats & 30s preview audio against your sample...")
            upsertStep(
                DeepResearchStep(
                    id = "stage_verify",
                    stageTitle = "Beat/BPM & 30s Preview Verification",
                    sourceLabel = "Deezer BPM • Chromaprint • Chroma",
                    detail = "Cross-checking top ${topCandidates.size} candidates' studio BPM and acoustic waveforms...",
                    status = DeepResearchStepStatus.RUNNING,
                ),
            )

            var verifiedCount = 0
            for (cand in topCandidates) {
                // Ensure candidate has Deezer track ID & 30s preview URL
                var previewUrl = cand.song.previewAudioUrl
                var dzId = cand.deezerTrackId
                if (previewUrl.isNullOrBlank() || dzId == null) {
                    val dzLookup = MusicRecognitionApiClient.searchDeezerCatalog(
                        titleQuery = cand.song.title,
                        artistQuery = cand.song.artist,
                        matchSource = cand.song.matchSource,
                        telemetry = telemetry,
                        sourceLabel = sourceLabel,
                        sourceUrl = sourceUrl,
                    ).firstOrNull()
                    if (dzLookup != null) {
                        previewUrl = previewUrl ?: dzLookup.previewAudioUrl
                        dzId = dzId ?: dzLookup.id.removePrefix("deezer_").toLongOrNull()
                        val key = normalizeSongKey(cand.song.title, cand.song.artist)
                        candidateMap[key] = cand.copy(
                            song = cand.song.copy(
                                previewAudioUrl = previewUrl,
                                artworkUrl = cand.song.artworkUrl ?: dzLookup.artworkUrl,
                                album = cand.song.album ?: dzLookup.album,
                                externalUrl = cand.song.externalUrl ?: dzLookup.externalUrl,
                            ),
                            deezerTrackId = dzId,
                        )
                    }
                }

                // 5A. Real Studio BPM alignment check via Deezer Track Detail API
                if (dzId != null && beatProfile.bpm > 0f) {
                    val studioBpm = MusicRecognitionApiClient.fetchDeezerTrackBpm(dzId)
                    if (studioBpm != null) {
                        val align = AudioAcousticDspEngine.computeBpmAlignmentScore(beatProfile.bpm, studioBpm)
                        cand.candidateBpm = studioBpm
                        cand.beatMatchPercent = align
                    }
                }

                // 5B. Real Acoustic Preview Cross-Verification (download 30s preview -> decode PCM -> Chromaprint + Constellation + Chroma)
                if (!previewUrl.isNullOrBlank()) {
                    val verifyMetrics = verifyAudioAgainstPreviewUrl(
                        context = context,
                        previewUrl = previewUrl,
                        userChromaprint = chromaprint?.subfingerprints ?: IntArray(0),
                        userHashes = constellation?.hashes.orEmpty(),
                        userBeatProfile = beatProfile,
                    )
                    if (verifyMetrics != null) {
                        verifiedCount++
                        cand.acousticVerifyPercent = verifyMetrics.acousticScorePercent
                        cand.chromaSimilarityPercent = verifyMetrics.chromaSimilarityPercent
                        if (cand.beatMatchPercent == null && verifyMetrics.previewBpm > 0f && beatProfile.bpm > 0f) {
                            cand.candidateBpm = verifyMetrics.previewBpm
                            cand.beatMatchPercent = AudioAcousticDspEngine.computeBpmAlignmentScore(
                                beatProfile.bpm,
                                verifyMetrics.previewBpm,
                            )
                        }
                    }
                }
            }

            val bestVerified = topCandidates.maxByOrNull { it.totalScore() }
            val verifySummary = buildString {
                append("Verified $verifiedCount/${topCandidates.size} 30s previews")
                bestVerified?.beatMatchPercent?.let { append(" • Best Beat Match $it%") }
                bestVerified?.acousticVerifyPercent?.let { if (it > 0) append(" • Acoustic $it%") }
                bestVerified?.chromaSimilarityPercent?.let { if (it > 0) append(" • Harmony $it%") }
            }
            upsertStep(
                DeepResearchStep(
                    id = "stage_verify",
                    stageTitle = "Beat/BPM & 30s Preview Verification",
                    sourceLabel = "Deezer BPM • Chromaprint • Chroma",
                    detail = verifySummary,
                    status = if ((bestVerified?.acousticVerifyPercent ?: 0) >= 45 || (bestVerified?.beatMatchPercent ?: 0) >= 80) {
                        DeepResearchStepStatus.MATCHED
                    } else {
                        DeepResearchStepStatus.CHECKED
                    },
                    elapsedMs = System.currentTimeMillis() - t0,
                ),
            )
        }

        // ---------------------------------------------------------------------
        // STAGE 6: Rank Deep Research Candidates or Check Offline Vault Fallback
        // ---------------------------------------------------------------------
        val ranked = candidateMap.values.sortedByDescending { it.totalScore() }
        val winner = ranked.firstOrNull()

        if (winner != null) {
            onStatus("Stage 6/6: Finalizing match, artwork & synced lyrics...")
            val verifiedByAudio = (winner.acousticVerifyPercent ?: 0) >= 45
            val finalConfidence = when {
                verifiedByAudio -> (78 + ((winner.acousticVerifyPercent ?: 0) * 0.21f).roundToInt()).coerceIn(80, 98)
                winner.lyricMatchPercent >= 75 && (winner.beatMatchPercent ?: 0) >= 80 -> 94
                winner.lyricMatchPercent >= 65 -> (76 + (winner.lyricMatchPercent * 0.18f).roundToInt()).coerceIn(76, 93)
                else -> (66 + (winner.totalScore() * 0.25f).roundToInt()).coerceIn(66, 91)
            }
            val finalSource = if (verifiedByAudio || winner.sourceHits.size >= 2) {
                MusicMatchSource.DEEP_RESEARCH_VERIFIED
            } else {
                winner.song.matchSource
            }

            val enrichedPrimary = MusicRecognitionApiClient.enrichSongWithFreeApis(
                winner.song.copy(
                    matchSource = finalSource,
                    confidencePercent = finalConfidence,
                    telemetry = telemetry ?: winner.song.telemetry,
                    chromaprintSignature = cpSig,
                ),
            )

            val alternates = ranked.drop(1).take(4).map { cand ->
                cand.song.copy(
                    confidencePercent = (58 + (cand.totalScore() * 0.22f).roundToInt()).coerceIn(58, finalConfidence - 2),
                )
            }

            val summaryText = buildString {
                append("Researched $sourcesSearched sources across ${String.format(Locale.US, "%.1f", sampleDurationSec)}s sample")
                if (winner.sourceHits.isNotEmpty()) append(" (${winner.sourceHits.joinToString(" + ")})")
                winner.beatMatchPercent?.let { append(" • Beat match $it%") }
                if (winner.lyricMatchPercent > 0) append(" • Lyric match ${winner.lyricMatchPercent}%")
                winner.acousticVerifyPercent?.let { if (it > 0) append(" • Acoustic verify $it%") }
            }

            val report = DeepResearchReport(
                steps = steps.toList(),
                sampleDurationSec = sampleDurationSec,
                windowsScannedCount = distinctWindows.size,
                sourcesSearchedCount = sourcesSearched,
                beatMatchScorePercent = winner.beatMatchPercent,
                candidateBpm = winner.candidateBpm,
                lyricMatchScorePercent = winner.lyricMatchPercent.takeIf { it > 0 },
                acousticVerifyScorePercent = winner.acousticVerifyPercent,
                chromaSimilarityPercent = winner.chromaSimilarityPercent,
                capturedLyricsLines = capturedLyricLines,
                summary = summaryText,
            )

            return@withContext SongDetectionResult(
                primarySong = enrichedPrimary,
                alternates = alternates,
                telemetry = telemetry,
                beatProfile = beatProfile,
                researchReport = report,
                spectrogram = constellation?.spectrogram,
                constellationHashes = constellation?.hashes.orEmpty(),
                chromaprintSignature = cpSig,
                chromaprintSubfingerprints = cpSubsList,
                diagnosticMessage = summaryText,
                vocalTranscriptHint = detailedLyrics.takeIf { it.isNotBlank() },
            )
        }

        // Offline Vault Fallback (Chromaprint + Constellation)
        val cleanVault = vaultTracks.filterNot {
            MusicHistoryVaultStore.isGenericCaptureLabel(it.title, it.artist)
        }
        if (cleanVault.isNotEmpty() && left.isNotEmpty()) {
            val t0 = System.currentTimeMillis()
            sourcesSearched++
            val cpVaultMatch = chromaprint?.let {
                ChromaprintEngine.matchAgainstVault(it.subfingerprints, cleanVault, maxBer = 0.19f)
                    ?.takeIf { m -> m.confidencePercent >= 74 }
            }
            val constVaultMatch = constellation?.let {
                AudioAcousticDspEngine.matchConstellationHashes(it.hashes, cleanVault, minCoherentVotes = 18)
                    ?.takeIf { m -> m.confidencePercent >= 74 }
            }
            val chosen = when {
                cpVaultMatch != null && constVaultMatch != null ->
                    if (cpVaultMatch.confidencePercent >= constVaultMatch.confidencePercent) {
                        cpVaultMatch to MusicMatchSource.CHROMAPRINT_OFFLINE
                    } else {
                        constVaultMatch to MusicMatchSource.OFFLINE_VAULT
                    }
                cpVaultMatch != null -> cpVaultMatch to MusicMatchSource.CHROMAPRINT_OFFLINE
                constVaultMatch != null -> constVaultMatch to MusicMatchSource.OFFLINE_VAULT
                else -> null
            }
            if (chosen != null) {
                val (vm, mSource) = chosen
                upsertStep(
                    DeepResearchStep(
                        id = "stage_vault",
                        stageTitle = "Offline Fingerprint Vault",
                        sourceLabel = "Local Chromaprint + Constellation",
                        detail = "Matched saved track \"${vm.entry.title}\" (${vm.confidencePercent}%)",
                        status = DeepResearchStepStatus.MATCHED,
                        elapsedMs = System.currentTimeMillis() - t0,
                    ),
                )
                val baseSong = IdentifiedSong(
                    id = "vault_${vm.entry.id}",
                    title = vm.entry.title,
                    artist = vm.entry.artist,
                    durationSec = vm.entry.durationSec.toInt(),
                    matchSource = mSource,
                    confidencePercent = vm.confidencePercent,
                    matchedOffsetSec = vm.matchedOffsetSec,
                    telemetry = telemetry,
                    sourceLabel = sourceLabel,
                    sourceUrl = sourceUrl,
                    chromaprintSignature = cpSig,
                )
                val enriched = MusicRecognitionApiClient.enrichSongWithFreeApis(baseSong)
                val report = DeepResearchReport(
                    steps = steps.toList(),
                    sampleDurationSec = sampleDurationSec,
                    windowsScannedCount = distinctWindows.size,
                    sourcesSearchedCount = sourcesSearched,
                    capturedLyricsLines = capturedLyricLines,
                    summary = "Matched in Offline Fingerprint Vault (${vm.confidencePercent}%).",
                )
                return@withContext SongDetectionResult(
                    primarySong = enriched,
                    telemetry = telemetry,
                    beatProfile = beatProfile,
                    researchReport = report,
                    spectrogram = constellation?.spectrogram,
                    constellationHashes = constellation?.hashes.orEmpty(),
                    chromaprintSignature = cpSig,
                    chromaprintSubfingerprints = cpSubsList,
                    diagnosticMessage = "Matched from your saved Offline Vault.",
                    vocalTranscriptHint = detailedLyrics.takeIf { it.isNotBlank() },
                )
            }
        }

        val noMatchSummary = buildString {
            append("Completed deep research across $sourcesSearched sources (${distinctWindows.size} windows, ${String.format(Locale.US, "%.1f", sampleDurationSec)}s sample)")
            beatProfile?.takeIf { it.bpm > 0f }?.let {
                append(" • Caught ${it.beatCount} beats at ${String.format(Locale.US, "%.0f", it.bpm)} BPM")
            }
            append(". No exact song matched yet — capture a few lyric lines or a louder chorus hook and tap Deep Research again.")
        }

        SongDetectionResult(
            primarySong = null,
            telemetry = telemetry,
            beatProfile = beatProfile,
            researchReport = DeepResearchReport(
                steps = steps.toList(),
                sampleDurationSec = sampleDurationSec,
                windowsScannedCount = distinctWindows.size,
                sourcesSearchedCount = sourcesSearched,
                capturedLyricsLines = capturedLyricLines,
                summary = noMatchSummary,
            ),
            spectrogram = constellation?.spectrogram,
            constellationHashes = constellation?.hashes.orEmpty(),
            chromaprintSignature = cpSig,
            chromaprintSubfingerprints = cpSubsList,
            diagnosticMessage = noMatchSummary,
            vocalTranscriptHint = detailedLyrics.takeIf { it.isNotBlank() },
        )
    }

    private data class PreviewVerificationMetrics(
        val acousticScorePercent: Int,
        val chromaSimilarityPercent: Int,
        val previewBpm: Float,
    )

    /**
     * Downloads a candidate song's 30-second MP3/AAC preview to cache, decodes to PCM with
     * `AudioPcmDecoder`, and mathematically correlates it against the user's captured audio
     * via Chromaprint BER + 2D Constellation Delta-T + 12-Bin Chroma Cosine Similarity.
     */
    private suspend fun verifyAudioAgainstPreviewUrl(
        context: Context,
        previewUrl: String,
        userChromaprint: IntArray,
        userHashes: List<ConstellationHash>,
        userBeatProfile: BeatAnalysisProfile,
    ): PreviewVerificationMetrics? {
        var tempFile: File? = null
        return try {
            tempFile = File.createTempFile("clipper_preview_", ".mp3", context.cacheDir)
            val req = Request.Builder()
                .url(previewUrl)
                .header("User-Agent", "ClipperAndroid/2.0")
                .get()
                .build()
            val downloaded = MusicRecognitionApiClient.client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body ?: return null
                tempFile.outputStream().use { out ->
                    body.byteStream().copyTo(out)
                }
                tempFile.length() > 8_000L
            }
            if (!downloaded) return null

            val decoded = AudioPcmDecoder.decodeToPcm(
                context = context,
                file = tempFile,
                startMs = 0L,
                maxDurationMs = 30_000L,
            ) ?: return null
            if (decoded.left.isEmpty()) return null

            val previewMono = if (decoded.right != null && decoded.right.size == decoded.left.size) {
                FloatArray(decoded.left.size) { i -> 0.5f * (decoded.left[i] + decoded.right[i]) }
            } else {
                decoded.left
            }

            // 1. Chromaprint bitwise alignment score
            var cpScore = 0
            if (userChromaprint.size >= 16) {
                val previewCp = ChromaprintEngine.computeFingerprint(previewMono, decoded.sampleRateHz)
                if (previewCp.subfingerprints.size >= 16) {
                    val dummyEntry = VaultTrackEntry(
                        id = "preview_tmp",
                        title = "preview",
                        artist = "preview",
                        durationSec = previewMono.size.toFloat() / decoded.sampleRateHz.toFloat(),
                        sampleRateHz = decoded.sampleRateHz,
                        createdAtEpochMs = 0L,
                        hashes = emptyList(),
                        chromaprintSubfingerprints = previewCp.subfingerprints.toList(),
                    )
                    val match = ChromaprintEngine.matchAgainstVault(
                        querySubfingerprints = userChromaprint,
                        vaultTracks = listOf(dummyEntry),
                        maxBer = 0.28f,
                    )
                    if (match != null) cpScore = match.confidencePercent
                }
            }

            // 2. 2D Constellation landmark time-delta match
            var constScore = 0
            if (userHashes.size >= 25) {
                val previewConst = AudioAcousticDspEngine.extractConstellationFingerprint(previewMono, decoded.sampleRateHz)
                if (previewConst.hashes.size >= 25) {
                    val dummyEntry = VaultTrackEntry(
                        id = "preview_const",
                        title = "preview",
                        artist = "preview",
                        durationSec = previewMono.size.toFloat() / decoded.sampleRateHz.toFloat(),
                        sampleRateHz = 11025,
                        createdAtEpochMs = 0L,
                        hashes = previewConst.hashes,
                    )
                    val match = AudioAcousticDspEngine.matchConstellationHashes(
                        queryHashes = userHashes,
                        vaultTracks = listOf(dummyEntry),
                        minCoherentVotes = 10,
                    )
                    if (match != null) constScore = match.confidencePercent
                }
            }

            // 3. Harmonic 12-bin Chroma cosine similarity + Preview BPM
            val previewChroma = AudioAcousticDspEngine.extractNormalizedChromaProfile(previewMono, decoded.sampleRateHz)
            val chromaPct = (AudioAcousticDspEngine.computeChromaSimilarity(userBeatProfile.chromaProfile, previewChroma) * 100f)
                .roundToInt()
                .coerceIn(0, 100)
            val previewBpm = AudioAcousticDspEngine.detectBpmAutocorrelation(previewMono, decoded.sampleRateHz)

            PreviewVerificationMetrics(
                acousticScorePercent = maxOf(cpScore, constScore),
                chromaSimilarityPercent = chromaPct,
                previewBpm = previewBpm,
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { tempFile?.delete() }
        }
    }

    private fun searchLrclibDetailed(
        phrase: String,
        telemetry: MusicalTelemetry?,
        sourceLabel: String,
        sourceUrl: String?,
    ): List<IdentifiedSong> {
        val clean = phrase.trim()
        if (clean.length < 4) return emptyList()
        val encoded = URLEncoder.encode(clean, "UTF-8")
        return runCatching {
            val req = Request.Builder()
                .url("https://lrclib.net/api/search?q=$encoded")
                .header("User-Agent", "ClipperAndroid/2.0 (https://clipper.app)")
                .get()
                .build()
            MusicRecognitionApiClient.client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList()
                val arr = JSONArray(resp.body?.string().orEmpty())
                buildList {
                    for (i in 0 until minOf(arr.length(), 5)) {
                        val o = arr.optJSONObject(i) ?: continue
                        val trackName = o.optString("trackName").trim()
                        val artistName = o.optString("artistName").trim()
                        if (trackName.isBlank() || artistName.isBlank()) continue
                        val syncedRaw = o.optString("syncedLyrics").takeIf { it.isNotBlank() }
                        val plainRaw = o.optString("plainLyrics").takeIf { it.isNotBlank() }
                        add(
                            IdentifiedSong(
                                id = "lrc_${o.optLong("id", i.toLong())}",
                                title = trackName,
                                artist = artistName,
                                album = o.optString("albumName").takeIf { it.isNotBlank() },
                                durationSec = o.optDouble("duration", 0.0).toInt(),
                                matchSource = MusicMatchSource.LYRIC_RECOGNITION,
                                confidencePercent = (86 - i * 5).coerceAtLeast(62),
                                plainLyrics = plainRaw,
                                syncedLyrics = MusicRecognitionApiClient.parseLrcSyncedLyrics(syncedRaw),
                                telemetry = telemetry,
                                sourceLabel = sourceLabel,
                                sourceUrl = sourceUrl,
                            ),
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun normalizeSongKey(title: String, artist: String): String {
        val t = title.lowercase(Locale.US).replace(Regex("""\([^)]*\)"""), "").replace(Regex("""[^a-z0-9]"""), "")
        val a = artist.lowercase(Locale.US).replace(Regex("""[^a-z0-9]"""), "").take(16)
        return "$t|$a"
    }
}
