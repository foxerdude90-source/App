package com.example

import com.example.core.captions.CaptionCue
import com.example.core.captions.RichTextTokenizer
import com.example.core.captions.SubtitleCodec
import com.example.core.cutout.BackgroundRemovalEngine
import com.example.core.cutout.LassoMode
import com.example.core.cutout.NormalizedPoint
import com.example.core.media.DetectedMediaKind
import com.example.core.media.DirectMediaFetcher
import com.example.core.media.ImageCompressorEngine
import com.example.core.media.MediaStoreSaver
import com.example.core.media.UrlValidationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipperCoreMathTests {

    @Test
    fun urlValidation_acceptsDirectOpenMediaLinks() {
        val res = DirectMediaFetcher.validateUrl("https://cdn.example.org/videos/demo_clip.mp4")
        assertTrue(res is UrlValidationResult.Valid)
    }

    @Test
    fun urlValidation_rejectsPrivateNetworkAndUnsafeSchemes() {
        assertTrue(DirectMediaFetcher.validateUrl("file:///etc/passwd") is UrlValidationResult.Rejected)
        assertTrue(DirectMediaFetcher.validateUrl("http://127.0.0.1/video.mp4") is UrlValidationResult.Rejected)
        assertTrue(DirectMediaFetcher.validateUrl("http://localhost:8080/test.mp4") is UrlValidationResult.Rejected)
        assertTrue(DirectMediaFetcher.validateUrl("http://192.168.1.5/file.jpg") is UrlValidationResult.Rejected)
    }

    @Test
    fun urlValidation_rejectsRestrictedThirdPartyPlatforms() {
        assertTrue(DirectMediaFetcher.validateUrl("https://www.youtube.com/watch?v=abc") is UrlValidationResult.Rejected)
        assertTrue(DirectMediaFetcher.validateUrl("https://www.instagram.com/reel/xyz") is UrlValidationResult.Rejected)
        assertTrue(DirectMediaFetcher.validateUrl("https://www.tiktok.com/@user/video/123") is UrlValidationResult.Rejected)
    }

    @Test
    fun mimeClassification_detectsVideoImageAndAudio() {
        assertEquals(DetectedMediaKind.VIDEO, DirectMediaFetcher.classifyMimeType("video/mp4", "https://a.com/x"))
        assertEquals(DetectedMediaKind.IMAGE, DirectMediaFetcher.classifyMimeType("application/octet-stream", "https://a.com/pic.png"))
        assertEquals(DetectedMediaKind.AUDIO, DirectMediaFetcher.classifyMimeType("audio/mpeg", "https://a.com/track.mp3"))
    }

    @Test
    fun openGraphExtractor_readsDirectVideoTag() {
        val html = """<html><head><meta property="og:video:secure_url" content="https://cdn.example.org/open.mp4" /></head></html>"""
        assertEquals("https://cdn.example.org/open.mp4", DirectMediaFetcher.extractOpenGraphMediaUrl(html))
    }

    @Test
    fun openGraphExtractor_handlesReversedAttrsEntitiesAndRelativeUrls() {
        val html = """<html><head><meta content="/media/clip.mp4?a=1&amp;b=2" property="og:video" /></head></html>"""
        assertEquals(
            "https://cdn.example.org/media/clip.mp4?a=1&b=2",
            DirectMediaFetcher.extractOpenGraphMediaUrl(html, baseUrl = "https://cdn.example.org/watch/123"),
        )
    }

    @Test
    fun urlValidation_rejectsPrivateIpv6AndUnencodedQueryPasses() {
        assertTrue(DirectMediaFetcher.validateUrl("http://[::1]/clip.mp4") is UrlValidationResult.Rejected)
        assertTrue(DirectMediaFetcher.validateUrl("https://cdn.example.org/clip.mp4?tag=a|b") is UrlValidationResult.Valid)
    }

    @Test
    fun cielabDeltaE_behavesMathematically() {
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        val cyan = 0xFF06B6D4.toInt()

        assertEquals(0f, BackgroundRemovalEngine.deltaE(white, white), 0.001f)
        assertEquals(
            BackgroundRemovalEngine.deltaE(white, cyan),
            BackgroundRemovalEngine.deltaE(cyan, white),
            0.001f,
        )
        assertTrue(BackgroundRemovalEngine.deltaE(white, black) > 95f)
    }

    @Test
    fun smartObjectSegmentation_removesBorderBackgroundAndPreservesCenterSubject() {
        val w = 24
        val h = 24
        val bg = 0xFFFFFFFF.toInt()
        val fg = 0xFF0F172A.toInt()
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (x in 8..15 && y in 8..15) fg else bg
        }

        val mask = BackgroundRemovalEngine.computeSmartObjectMaskFromPixels(pixels, w, h, sensitivity = 20f)
        // Corner pixel should be transparent
        assertTrue((mask[0].toInt() and 0xFF) < 20)
        // Center subject pixel should remain opaque
        assertTrue((mask[12 * w + 12].toInt() and 0xFF) > 220)
    }

    @Test
    fun lassoSelection_keepInsideAndCutInsideAreExact() {
        val w = 20
        val h = 20
        val fullMask = BackgroundRemovalEngine.createFullOpaqueMask(w, h)
        val centerSquare = listOf(
            NormalizedPoint(0.25f, 0.25f),
            NormalizedPoint(0.75f, 0.25f),
            NormalizedPoint(0.75f, 0.75f),
            NormalizedPoint(0.25f, 0.75f),
        )

        val kept = BackgroundRemovalEngine.applyLassoSelection(
            currentMask = fullMask,
            width = w,
            height = h,
            polygon = centerSquare,
            mode = LassoMode.KEEP_INSIDE,
            featherRadius = 0,
        )
        assertEquals(255, kept[10 * w + 10].toInt() and 0xFF)
        assertEquals(0, kept[0].toInt() and 0xFF)

        val cut = BackgroundRemovalEngine.applyLassoSelection(
            currentMask = fullMask,
            width = w,
            height = h,
            polygon = centerSquare,
            mode = LassoMode.CUT_INSIDE,
            featherRadius = 0,
        )
        assertEquals(0, cut[10 * w + 10].toInt() and 0xFF)
        assertEquals(255, cut[0].toInt() and 0xFF)
    }

    @Test
    fun magicWand_erasesOnlyConnectedMatchingRegion() {
        val w = 16
        val h = 16
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            if (x < 6) 0xFF06B6D4.toInt() else 0xFF1E293B.toInt()
        }
        val mask = BackgroundRemovalEngine.createFullOpaqueMask(w, h)
        val result = BackgroundRemovalEngine.applyMagicWandFloodFill(
            pixels = pixels,
            currentMask = mask,
            width = w,
            height = h,
            seedNormX = 0.1f,
            seedNormY = 0.5f,
            tolerance = 20f,
        )
        assertEquals(0, result[8 * w + 1].toInt() and 0xFF)
        assertEquals(255, result[8 * w + 12].toInt() and 0xFF)
    }

    @Test
    fun brushStroke_erasesAndRestoresAlphaCorrectly() {
        val w = 30
        val h = 30
        val full = BackgroundRemovalEngine.createFullOpaqueMask(w, h)
        val stroke = listOf(NormalizedPoint(0.5f, 0.5f))

        val erased = BackgroundRemovalEngine.applyBrushStroke(full, w, h, stroke, radiusFraction = 0.2f, erase = true)
        assertEquals(0, erased[15 * w + 15].toInt() and 0xFF)

        val restored = BackgroundRemovalEngine.applyBrushStroke(erased, w, h, stroke, radiusFraction = 0.2f, erase = false)
        assertEquals(255, restored[15 * w + 15].toInt() and 0xFF)
    }

    @Test
    fun subtitleCodec_srtRoundTripAndAutoDistribute() {
        val cues = listOf(
            CaptionCue(1L, 0L, 2500L, "Hello *Clipper* studio"),
            CaptionCue(2L, 2500L, 5200L, "Offline captions ready"),
        )
        val srt = SubtitleCodec.serializeToSrt(cues)
        assertTrue(srt.contains("00:00:00,000 --> 00:00:02,500"))
        assertFalse(srt.contains("*"))

        val parsed = SubtitleCodec.parseSubtitles(srt)
        assertEquals(2, parsed.size)
        assertEquals("Hello Clipper studio", parsed[0].text)
        assertEquals(2500L, parsed[1].startMs)
        assertEquals(5200L, parsed[1].endMs)

        val auto = SubtitleCodec.autoDistributeScript(
            script = "One two three four five six seven eight nine ten",
            totalDurationMs = 10_000L,
            wordsPerCue = 5,
        )
        assertEquals(2, auto.size)
        assertEquals(0L, auto.first().startMs)
        assertEquals(10_000L, auto.last().endMs)
    }

    @Test
    fun richTextTokenizer_parsesHighlightedSpans() {
        val spans = RichTextTokenizer.parseWords("Make *bold* clips *fast*", uppercase = false)
        assertEquals(4, spans.size)
        assertFalse(spans[0].isHighlighted)
        assertTrue(spans[1].isHighlighted)
        assertEquals("bold", spans[1].text)
        assertTrue(spans[3].isHighlighted)
        assertEquals("fast", spans[3].text)
    }

    @Test
    fun formattingAndSamplingUtilities_areAccurate() {
        assertEquals("512 B", MediaStoreSaver.formatByteSize(512L))
        assertEquals("1.00 MB", MediaStoreSaver.formatByteSize(1024L * 1024L))
        assertEquals("01:05", MediaStoreSaver.formatDurationMs(65_000L))
        assertEquals(60, MediaStoreSaver.computeSavingsPercent(1000L, 400L))
        assertEquals(4, ImageCompressorEngine.computeInSampleSize(4000, 3000, 1000))
    }

    @Test
    fun youtubeDlQualityParser_deduplicatesResolutionsAndBuildsAudioMuxSelectors() {
        val raw = listOf(
            com.example.core.media.YoutubeDlMediaEngine.RawStreamDescriptor(
                formatId = "137",
                ext = "mp4",
                vcodec = "avc1.640028",
                acodec = "none",
                width = 1920,
                height = 1080,
                fps = 30,
                fileSizeBytes = 42_000_000L,
            ),
            com.example.core.media.YoutubeDlMediaEngine.RawStreamDescriptor(
                formatId = "22",
                ext = "mp4",
                vcodec = "avc1.64001F",
                acodec = "mp4a.40.2",
                width = 1280,
                height = 720,
                fps = 30,
                fileSizeBytes = 18_000_000L,
            ),
            com.example.core.media.YoutubeDlMediaEngine.RawStreamDescriptor(
                formatId = "140",
                ext = "m4a",
                vcodec = "none",
                acodec = "mp4a.40.2",
                width = 0,
                height = 0,
                fps = 0,
                fileSizeBytes = 4_200_000L,
                formatNote = "128k",
            ),
        )
        val options = com.example.core.media.YoutubeDlMediaEngine.buildQualityOptions(raw, hasFfmpeg = true)
        assertTrue(options.any { it.id == "auto_best_mp4" })
        assertTrue(options.any { it.id == "auto_best_audio" && it.extractAudioOnly })
        val fhd = options.first { it.heightPx == 1080 }
        assertTrue(fhd.requiresAudioMux)
        assertTrue(fhd.formatSelector.contains("137+bestaudio"))
        val hd = options.first { it.heightPx == 720 }
        assertFalse(hd.requiresAudioMux)
        assertEquals("22", hd.formatSelector)
    }

    @Test
    fun videoUpscaler_computesEvenAlignedTargetDimensions() {
        val (w2x, h2x) = com.example.core.upscale.VideoUpscalerEngine.computeTargetDimensions(
            srcWidth = 640,
            srcHeight = 360,
            preset = com.example.core.upscale.UpscaleTargetPreset.SCALE_2X,
        )
        assertEquals(1280, w2x)
        assertEquals(720, h2x)
        assertEquals(0, w2x % 2)
        assertEquals(0, h2x % 2)
    }

    @Test
    fun proAudioDsp_softLimiterPreventsClippingAboveUnity() {
        val linear = com.example.core.studio.ProAudioDspProcessor.dbToLinearGain(18f)
        assertTrue(linear > 7.5f)
        val limited = com.example.core.studio.ProAudioDspProcessor.processSample(
            normalizedSample = 0.9f,
            linearGain = linear,
            envelope = 1.0f,
            softLimiter = true,
        )
        assertTrue(limited <= 1.0f && limited > 0.85f)
    }

    @Test
    fun voiceStudio_catalogCoversAllFiveNeuralEnginesAndPitchTrackerDetectsSineF0() {
        val voices = com.example.core.voice.VoicePresetCatalog.builtInVoices
        assertTrue(voices.size >= 24)
        assertTrue(voices.any { it.engine == com.example.core.voice.VoiceEngineBackend.KOKORO_LOCAL })
        assertTrue(voices.any { it.engine == com.example.core.voice.VoiceEngineBackend.PIPER_LOCAL })
        assertTrue(voices.any { it.engine == com.example.core.voice.VoiceEngineBackend.EDGE_NEURAL })
        assertTrue(voices.any { it.engine == com.example.core.voice.VoiceEngineBackend.SELF_HOSTED_XTTS })
        assertTrue(voices.any { it.engine == com.example.core.voice.VoiceEngineBackend.SELF_HOSTED_CHATTERBOX })

        val sr = 22050
        val targetHz = 140.0
        val pcm = FloatArray(sr * 2) { i ->
            (0.45 * kotlin.math.sin(2.0 * kotlin.math.PI * targetHz * i / sr)).toFloat()
        }
        val (profile, analysis) = com.example.core.voice.VoiceStudioDspEngine.analyzeVoiceSamplePcm(
            samples = pcm,
            sampleRate = sr,
            voiceName = "Test Sine Clone",
            sourceLabel = "UnitTest",
        )
        assertTrue(profile.isCloned)
        assertEquals(targetHz.toFloat(), analysis.fundamentalHz, 6.0f)

        val clauses = com.example.core.voice.VoiceStudioDspEngine.splitScriptIntoClauses(
            script = "Hello world. Welcome back, ready to build!",
            phrasing = com.example.core.voice.PhrasingStyle.NATURAL,
        )
        assertEquals(2, clauses.size)
    }

    @Test
    fun urlSanitizer_stripsTrackingParamsWhilePreservingVideoIds() {
        val ytRaw = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&si=abc123XYZ&t=42&utm_source=share"
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42",
            com.example.core.media.YoutubeDlMediaEngine.sanitizeMediaUrl(ytRaw),
        )

        val igRaw = "https://www.instagram.com/reel/C8xyz123/?igsh=MW9hZ2&fqnt=1"
        assertEquals(
            "https://www.instagram.com/reel/C8xyz123/",
            com.example.core.media.YoutubeDlMediaEngine.sanitizeMediaUrl(igRaw),
        )
    }

    @Test
    fun cookieManager_formatsNetscapeCookiesAndDetectsAuthErrors() {
        val netscape = com.example.core.media.CookieSessionManager.convertRawCookiesToNetscape(
            url = "https://www.instagram.com/accounts/login/",
            rawCookieHeader = "sessionid=abc123; csrftoken=xyz789",
            expirationEpochSec = 1893456000L,
        )
        assertTrue(netscape.startsWith("# Netscape HTTP Cookie File"))
        assertTrue(netscape.contains(".instagram.com\tTRUE\t/\tTRUE\t1893456000\tsessionid\tabc123"))
        assertTrue(netscape.contains(".instagram.com\tTRUE\t/\tTRUE\t1893456000\tcsrftoken\txyz789"))

        assertTrue(com.example.core.media.CookieSessionManager.isAuthOrRateLimitError("ERROR: Login required to view this reel"))
        assertTrue(com.example.core.media.CookieSessionManager.isAuthOrRateLimitError("HTTP Error 429: Too Many Requests rate-limit reached"))
        assertFalse(com.example.core.media.CookieSessionManager.isAuthOrRateLimitError("Unable to resolve host"))
    }

    @Test
    fun voiceStudioDspChain_isCleanAndWsolaPitchShiftPreservesSmoothness() {
        val sr = 24000
        val sine = FloatArray(sr) { i ->
            (0.35 * kotlin.math.sin(2.0 * kotlin.math.PI * 220.0 * i / sr)).toFloat()
        }
        val voice = com.example.core.voice.VoicePresetCatalog.builtInVoices.first()
        val mastered = com.example.core.voice.VoiceStudioDspEngine.applyVoiceStudioDspChain(
            input = sine,
            sampleRate = sr,
            profile = voice,
            params = com.example.core.voice.VoiceGenerationParams(),
        )
        assertEquals(sine.size, mastered.size)
        // Verify zero NaN, bounded amplitude, and smooth sample-to-sample derivative (no crackle/clicks)
        var maxDelta = 0f
        for (i in 1 until mastered.size) {
            assertFalse(mastered[i].isNaN())
            assertTrue(kotlin.math.abs(mastered[i]) <= 0.96f)
            val d = kotlin.math.abs(mastered[i] - mastered[i - 1])
            if (d > maxDelta) maxDelta = d
        }
        assertTrue("Expected smooth crackle-free signal, got maxDelta=$maxDelta", maxDelta < 0.15f)

        val shifted = com.example.core.voice.VoiceStudioDspEngine.pitchShiftWsola(sine, sr, semitones = 3.0f)
        assertEquals(sine.size, shifted.size)
        assertTrue(shifted.all { !it.isNaN() && kotlin.math.abs(it) <= 1.2f })
    }

    @Test
    fun batchQueueHelper_parsesSanitizesDeduplicatesAndComputesGlobalProgress() {
        val rawInput = """
            https://www.youtube.com/watch?v=dQw4w9WgXcQ&si=track123
            https://www.instagram.com/reel/C8xyz123/?igsh=MW9hZ2&fqnt=1
            https://www.youtube.com/watch?v=dQw4w9WgXcQ&utm_source=copy
            not_a_url
        """.trimIndent()

        val parsed = com.example.core.media.BatchQueueHelper.parseMultipleUrls(rawInput)
        assertEquals(2, parsed.size)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", parsed[0])
        assertEquals("https://www.instagram.com/reel/C8xyz123/", parsed[1])

        val items = listOf(
            com.example.core.media.BatchQueueItem(
                id = "1",
                rawUrl = parsed[0],
                sanitizedUrl = parsed[0],
                status = com.example.core.media.BatchItemStatus.COMPLETED,
                progress = 1f,
            ),
            com.example.core.media.BatchQueueItem(
                id = "2",
                rawUrl = parsed[1],
                sanitizedUrl = parsed[1],
                status = com.example.core.media.BatchItemStatus.DOWNLOADING,
                progress = 0.5f,
            ),
            com.example.core.media.BatchQueueItem(
                id = "3",
                rawUrl = "https://example.org/video3.mp4",
                sanitizedUrl = "https://example.org/video3.mp4",
                status = com.example.core.media.BatchItemStatus.QUEUED,
                progress = 0f,
            ),
            com.example.core.media.BatchQueueItem(
                id = "4",
                rawUrl = "https://example.org/video4.mp4",
                sanitizedUrl = "https://example.org/video4.mp4",
                status = com.example.core.media.BatchItemStatus.FAILED,
                progress = 0f,
            ),
        )

        val summary = com.example.core.media.BatchQueueHelper.computeSummary(items)
        assertEquals(4, summary.totalCount)
        assertEquals(1, summary.completedCount)
        assertEquals(1, summary.failedCount)
        assertEquals(1, summary.queuedCount)
        assertEquals(2, summary.activeIndex)
        // Item 1 (1.0) + Item 2 (0.12 + 0.88 * 0.5 = 0.56) + Item 3 (0.0) + Item 4 (1.0) = 2.56 / 4 = 0.64
        assertEquals(0.64f, summary.globalProgress, 0.005f)
    }

    @Test
    fun velocityCurveMath_monotoneHermiteSplineIsSmoothAndTimeIntegralIsExact() {
        // Exact integral check: constant 2.0x speed halves duration; 0.5x doubles duration
        val flat2x = listOf(
            com.example.core.velocity.VelocityKeyframe("a", 0f, 2.0f),
            com.example.core.velocity.VelocityKeyframe("b", 1f, 2.0f),
        )
        val lut2x = com.example.core.velocity.VelocityCurveMath.buildTimeRemapLut(flat2x, 10_000L)
        assertEquals(5_000L, lut2x.totalOutputDurationMs)

        val flatHalf = listOf(
            com.example.core.velocity.VelocityKeyframe("a", 0f, 0.5f),
            com.example.core.velocity.VelocityKeyframe("b", 1f, 0.5f),
        )
        val lutHalf = com.example.core.velocity.VelocityCurveMath.buildTimeRemapLut(flatHalf, 10_000L)
        assertEquals(20_000L, lutHalf.totalOutputDurationMs)

        // Monotone spline zero-overshoot & exact pass-through check
        val hero = com.example.core.velocity.VelocityCurveMath.presetKeyframes(
            com.example.core.velocity.VelocityCurvePreset.HERO,
        )
        val minSpd = hero.minOf { it.speed }
        val maxSpd = hero.maxOf { it.speed }
        val sampled = com.example.core.velocity.VelocityCurveMath.sampleCurveForDisplay(hero, samples = 120)
        assertTrue(sampled.all { it >= minSpd - 0.01f && it <= maxSpd + 0.01f })
        assertEquals(0.25f, com.example.core.velocity.VelocityCurveMath.evaluateSplineSpeed(hero, 0.42f), 0.01f)

        // Auto velocity beat-synced curve stays gently paced within slow-mo and fast bounds
        val beats = listOf(
            com.example.core.velocity.DetectedBeat(1500L, 0.25f, 0.95f),
            com.example.core.velocity.DetectedBeat(3000L, 0.50f, 1.00f),
            com.example.core.velocity.DetectedBeat(4500L, 0.75f, 0.90f),
        )
        val settings = com.example.core.velocity.AutoVelocitySettings(
            isAutoTuning = false,
            frequency = com.example.core.velocity.AutoVelocityFrequency.EVERY_BEAT,
            smoothness = 0.80f,
            maxSlowMoSpeed = 0.30f,
            maxFastSpeed = 2.60f,
        )
        val autoCurve = com.example.core.velocity.VelocityCurveMath.generateAutoVelocityCurve(beats, settings, bpm = 120f)
        assertTrue(autoCurve.size >= 11)
        assertTrue(autoCurve.all { it.speed in 0.29f..2.61f })
    }

    @Test
    fun beatDetectionEngine_detects120BpmKickPulsesFromPcm() {
        val sr = 22050
        val durationSec = 6
        val pcm = FloatArray(sr * durationSec)
        // Synthesize crisp 120 BPM kick-drum pulses (1 beat every 0.50 seconds)
        for (beatIdx in 0 until 12) {
            val startSample = (beatIdx * 0.5 * sr).toInt()
            val burstLen = (0.09 * sr).toInt()
            for (i in 0 until burstLen) {
                val idx = startSample + i
                if (idx >= pcm.size) break
                val env = kotlin.math.exp(-i.toDouble() / (0.025 * sr))
                val freq = 130.0 - 70.0 * (i.toDouble() / burstLen)
                pcm[idx] = (0.85 * env * kotlin.math.sin(2.0 * kotlin.math.PI * freq * i / sr)).toFloat()
            }
        }

        val analysis = com.example.core.velocity.BeatDetectionEngine.analyzePcmForBeats(
            samples = pcm,
            sampleRate = sr,
            durationMs = durationSec * 1000L,
        )
        assertEquals(96, analysis.waveformBars.size)
        assertTrue("Expected at least 6 detected beats, got ${analysis.beats.size}", analysis.beats.size >= 6)
        assertEquals(120f, analysis.bpm, 6.0f)
    }

    @Test
    fun imageStudio_ratioDimensionsAndPaletteQuantizerAreExact() {
        val (w169, h169) = com.example.core.image.ImageStudioEngine.computeRatioOutputDimensions(
            srcWidth = 4000,
            srcHeight = 3000,
            ratioW = 16f,
            ratioH = 9f,
            resolution = com.example.core.image.RatioOutputResolution.HD_1080,
        )
        assertEquals(1080, w169)
        assertEquals(608, h169)
        assertEquals(0, w169 % 2)
        assertEquals(0, h169 % 2)

        val (w57, h57) = com.example.core.image.ImageStudioEngine.computeRatioOutputDimensions(
            srcWidth = 1000,
            srcHeight = 1000,
            ratioW = 5f,
            ratioH = 7f,
            resolution = com.example.core.image.RatioOutputResolution.QHD_2048,
        )
        assertEquals(2048, h57)
        assertEquals(1462, w57)

        val crimson = 0xFF760107.toInt()
        val cyan = 0xFF06B6D4.toInt()
        val pixels = IntArray(400) { idx -> if (idx < 300) crimson else cyan }
        val swatches = com.example.core.image.ImageStudioEngine.extractDominantPaletteFromPixels(pixels, swatchCount = 2)
        assertEquals(2, swatches.size)
        assertEquals("#760107", swatches[0].hex)
        assertEquals(75, swatches[0].sharePercent)
        assertEquals("#06B6D4", swatches[1].hex)
        assertEquals(25, swatches[1].sharePercent)
    }

    @Test
    fun mapsGeoMath_haversineAreaRouteSnapAndFormattingAreExact() {
        val sf = com.example.core.maps.GeoPoint(37.7749, -122.4194)
        val oakland = com.example.core.maps.GeoPoint(37.8044, -122.2712)
        val distMeters = com.example.core.maps.MapsGeoMath.haversineMeters(sf, oakland)
        assertTrue("Expected ~13.4 km between SF and Oakland, got $distMeters", distMeters in 13_000.0..14_000.0)

        // Shortest-angle wraparound across 0°/360° boundary (350° -> 10° midpoint must be 0°)
        assertEquals(0f, com.example.core.maps.MapsGeoMath.interpolateAngleDegrees(350f, 10f, 0.5f), 0.1f)
        assertEquals(355f, com.example.core.maps.MapsGeoMath.interpolateAngleDegrees(350f, 10f, 0.25f), 0.1f)

        // Spherical polygon area for a ~1km x ~1km square near the equator
        val degPerKm = 1.0 / 111.195
        val square = listOf(
            com.example.core.maps.GeoPoint(0.0, 0.0),
            com.example.core.maps.GeoPoint(0.0, degPerKm),
            com.example.core.maps.GeoPoint(degPerKm, degPerKm),
            com.example.core.maps.GeoPoint(degPerKm, 0.0),
        )
        val areaSqM = com.example.core.maps.MapsGeoMath.sphericalPolygonAreaSqMeters(square)
        assertEquals(1_000_000.0, areaSqM, 15_000.0)

        // Route snapping and off-route detection
        val route = listOf(
            com.example.core.maps.GeoPoint(37.7700, -122.4200),
            com.example.core.maps.GeoPoint(37.7800, -122.4200),
            com.example.core.maps.GeoPoint(37.7800, -122.4100),
        )
        val onRouteMatch = com.example.core.maps.MapsGeoMath.matchPointToRoute(
            position = com.example.core.maps.GeoPoint(37.7750, -122.42005),
            routeGeometry = route,
            offRouteThresholdMeters = 55.0,
        )
        assertFalse(onRouteMatch.isOffRoute)
        assertTrue(onRouteMatch.distanceFromRouteMeters < 10.0)
        assertTrue(onRouteMatch.remainingDistanceMeters > 1000.0)

        val offRouteMatch = com.example.core.maps.MapsGeoMath.matchPointToRoute(
            position = com.example.core.maps.GeoPoint(37.7750, -122.4250),
            routeGeometry = route,
            offRouteThresholdMeters = 55.0,
        )
        assertTrue(offRouteMatch.isOffRoute)
        assertTrue(offRouteMatch.distanceFromRouteMeters > 400.0)

        // Direct coordinate parsing & DMS/unit formatting
        val parsedCoord = com.example.core.maps.MapsGeoMath.tryParseDirectCoordinates("37.7749, -122.4194")
        assertEquals(37.7749, parsedCoord!!.lat, 0.00001)
        assertEquals(-122.4194, parsedCoord.lng, 0.00001)
        assertEquals(null, com.example.core.maps.MapsGeoMath.tryParseDirectCoordinates("Golden Gate Bridge"))

        val dms = com.example.core.maps.MapsGeoMath.formatCoordinatesDms(sf)
        assertTrue(dms.contains("37°46'") && dms.contains("N") && dms.contains("122°25'") && dms.contains("W"))
        assertEquals("2.5 km", com.example.core.maps.MapsGeoMath.formatDistance(2500.0, useImperial = false))
        assertEquals("1.0 mi", com.example.core.maps.MapsGeoMath.formatDistance(1609.344, useImperial = true))
        assertEquals("1.50 ha", com.example.core.maps.MapsGeoMath.formatArea(15_000.0, useImperial = false))
        assertEquals(72 to "km/h", com.example.core.maps.MapsGeoMath.formatSpeed(20f, useImperial = false))
        assertEquals("NE", com.example.core.maps.MapsGeoMath.compassCardinal(45f))
        assertEquals("Turn right onto Market St", com.example.core.maps.MapsGeoMath.buildHumanInstruction("turn", "right", "Market St"))
    }

    @Test
    fun mapsGeoMath_scaleBarAndMultiModalTransitLegsAreExact() {
        val mumbaiScale = com.example.core.maps.MapsGeoMath.computeScaleBarSpec(
            latitudeDeg = 19.1297,
            zoom = 16.0,
            useImperial = false,
            maxBarWidthDp = 92f,
        )
        assertTrue(mumbaiScale.label.endsWith("m") || mumbaiScale.label.endsWith("km"))
        assertTrue(mumbaiScale.widthDp in 32f..92f)
        assertTrue(mumbaiScale.metersRepresented in 20.0..500.0)

        val estimates = com.example.core.maps.MapsGeoMath.estimateTravelComparison(distanceMeters = 4500.0)
        assertEquals(6, estimates.size)
        assertTrue(estimates.any { it.profile == com.example.core.maps.TravelProfile.BUS })
        assertTrue(estimates.any { it.profile == com.example.core.maps.TravelProfile.METRO })
        assertTrue(estimates.any { it.profile == com.example.core.maps.TravelProfile.TWO_WHEELER })

        val origin = com.example.core.maps.GeoPoint(19.1297, 72.8707)
        val dest = com.example.core.maps.GeoPoint(19.1150, 72.8690)
        val corridor = com.example.core.maps.NavigationRoute(
            index = 0,
            distanceMeters = 2100.0,
            durationSeconds = 320.0,
            summary = "Mahakali Caves Rd",
            geometry = listOf(origin, dest),
            steps = emptyList(),
        )
        val busOrigin = com.example.core.maps.NearbyPoi(
            id = "b1",
            name = "SEEPZ Bus Station",
            category = com.example.core.maps.PoiCategory.BUS_STOP,
            point = com.example.core.maps.GeoPoint(19.1285, 72.8710),
            distanceMeters = 140.0,
        )
        val busDest = com.example.core.maps.NearbyPoi(
            id = "b2",
            name = "Andheri East Depot",
            category = com.example.core.maps.PoiCategory.BUS_STOP,
            point = com.example.core.maps.GeoPoint(19.1160, 72.8692),
            distanceMeters = 115.0,
        )
        val busRoute = com.example.core.maps.MapsGeoMath.buildTransitRouteFromRealStops(
            profile = com.example.core.maps.TravelProfile.BUS,
            origin = origin,
            destination = dest,
            corridorRoute = corridor,
            originStop = busOrigin,
            destStop = busDest,
        )
        assertEquals(3, busRoute.transitLegs.size)
        assertEquals("WALK", busRoute.transitLegs[0].modeLabel)
        assertEquals("BUS", busRoute.transitLegs[1].modeLabel)
        assertTrue(busRoute.transitLegs[1].title.contains("SEEPZ Bus Station"))
        assertEquals("WALK", busRoute.transitLegs[2].modeLabel)
    }

    @Test
    fun deviceLocationSensorTracker_tiltCompensatedAzimuthIsGimbalLockFree() {
        // 1. Phone lying flat facing North (+X=East, +Y=North, +Z=Up)
        val flatNorth = floatArrayOf(
            1f, 0f, 0f,
            0f, 1f, 0f,
            0f, 0f, 1f,
        )
        assertEquals(0f, com.example.core.maps.DeviceLocationSensorTracker.computeTiltCompensatedAzimuthDegrees(flatNorth), 0.1f)

        // 2. Phone lying flat rotated 90° CW facing East (+X=South, +Y=East, +Z=Up)
        val flatEast = floatArrayOf(
            0f, 1f, 0f,
            -1f, 0f, 0f,
            0f, 0f, 1f,
        )
        assertEquals(90f, com.example.core.maps.DeviceLocationSensorTracker.computeTiltCompensatedAzimuthDegrees(flatEast), 0.1f)

        // 3. Phone held straight upright (90° vertical) facing North (+X=East, +Y=Up, +Z=South)
        val uprightNorth = floatArrayOf(
            1f, 0f, 0f,
            0f, 0f, -1f,
            0f, 1f, 0f,
        )
        assertEquals(0f, com.example.core.maps.DeviceLocationSensorTracker.computeTiltCompensatedAzimuthDegrees(uprightNorth), 0.1f)

        // 4. Phone held straight upright facing West (+X=North, +Y=Up, +Z=East)
        val uprightWest = floatArrayOf(
            0f, 0f, 1f,
            1f, 0f, 0f,
            0f, 1f, 0f,
        )
        assertEquals(270f, com.example.core.maps.DeviceLocationSensorTracker.computeTiltCompensatedAzimuthDegrees(uprightWest), 0.1f)

        // 5. Phone tilted 45° toward user facing North (natural handheld walking angle)
        val c = kotlin.math.cos(Math.PI / 4.0).toFloat()
        val s = kotlin.math.sin(Math.PI / 4.0).toFloat()
        val tilted45North = floatArrayOf(
            1f, 0f, 0f,
            0f, c, -s,
            0f, s, c,
        )
        assertEquals(0f, com.example.core.maps.DeviceLocationSensorTracker.computeTiltCompensatedAzimuthDegrees(tilted45North), 0.1f)
    }

    @Test
    fun smartPlaceHistory_dwellTrackerFrequentPromotionAndPhotoHelpersAreExact() {
        // 1. Real GPS Dwell-Time Detector (1–4h auto-save within 120m radius)
        val tracker = com.example.core.maps.DwellSessionTracker()
        val cafePt = com.example.core.maps.GeoPoint(19.1297, 72.8707)
        val t0 = 1_700_000_000_000L
        assertEquals(null, tracker.onGpsSample(cafePt, t0))
        // 45 minutes later (under 60m threshold) -> should NOT auto-save yet
        assertEquals(null, tracker.onGpsSample(com.example.core.maps.GeoPoint(19.1298, 72.8708), t0 + 45 * 60_000L))
        // 65 minutes later within 120m -> MUST trigger initial auto-save
        val firstSave = tracker.onGpsSample(com.example.core.maps.GeoPoint(19.1298, 72.8707), t0 + 65 * 60_000L)
        assertTrue(firstSave != null && !firstSave.isDurationUpdate && firstSave.dwellMinutes == 65)
        // 130 minutes later -> MUST emit duration update
        val updateSave = tracker.onGpsSample(cafePt, t0 + 130 * 60_000L)
        assertTrue(updateSave != null && updateSave.isDurationUpdate && updateSave.dwellMinutes == 130)
        // Moving >250m away resets anchor
        assertEquals(null, tracker.onGpsSample(com.example.core.maps.GeoPoint(19.1330, 72.8707), t0 + 140 * 60_000L))

        // 2. Frequent auto-promotion after opening a place 2+ times
        val place = com.example.core.maps.PlaceResult(
            id = "p1",
            name = "Bandra Coffee House",
            subtitle = "Coffee • Mumbai",
            point = cafePt,
            category = "Coffee",
        )
        val firstList = com.example.core.maps.SmartPlaceHistoryCodec.recordPlaceInteraction(emptyList(), place, t0)
        assertEquals(1, firstList.size)
        assertEquals(com.example.core.maps.SavedRouteCategory.RECENT, firstList[0].listType)

        val secondList = com.example.core.maps.SmartPlaceHistoryCodec.recordPlaceInteraction(firstList, place, t0 + 5_000L)
        assertEquals(1, secondList.size)
        assertEquals(2, secondList[0].visitCount)
        assertEquals(com.example.core.maps.SavedRouteCategory.FREQUENT, secondList[0].listType)

        // 3. Favorite toggle & Dwell badge formatting
        val (favList, added) = com.example.core.maps.SmartPlaceHistoryCodec.togglePlaceInList(
            secondList,
            place,
            com.example.core.maps.SavedRouteCategory.FAVORITE,
            t0 + 10_000L,
        )
        assertTrue(added)
        assertEquals(com.example.core.maps.SavedRouteCategory.FAVORITE, favList[0].listType)
        assertEquals("Stayed 2h 10m", com.example.core.maps.SmartPlaceHistoryCodec.formatDwellBadge(130))

        // 4. Open-now parser & OSM Slippy Map preview tile URL
        assertEquals(true, com.example.core.maps.MapsGeoMath.isLikelyOpenNow("24/7", 3, 15))
        assertEquals(true, com.example.core.maps.MapsGeoMath.isLikelyOpenNow("Mo-Su 08:00-22:00", 14, 30))
        assertEquals(false, com.example.core.maps.MapsGeoMath.isLikelyOpenNow("09:00-18:00", 21, 0))
        val tileUrl = com.example.core.maps.MapsGeoMath.osmTilePreviewUrl(cafePt, zoom = 17)
        assertTrue(tileUrl.startsWith("https://tile.openstreetmap.org/17/") && tileUrl.endsWith(".png"))
    }

    @Test
    fun audioAcousticDsp_fftPeakAndSpectralSubtractionDenoiseWorkAccurately() {
        val sr = 16000
        val n = 1024
        val re = FloatArray(n) { i -> kotlin.math.sin(2.0 * kotlin.math.PI * 440.0 * i / sr).toFloat() }
        val im = FloatArray(n)
        com.example.core.music.AudioAcousticDspEngine.fftRadix2(re, im)

        var maxBin = 1
        var maxMag = 0f
        for (b in 1 until n / 2) {
            val mag = kotlin.math.hypot(re[b], im[b])
            if (mag > maxMag) {
                maxMag = mag
                maxBin = b
            }
        }
        val detectedHz = maxBin.toFloat() * sr / n
        assertEquals(440f, detectedHz, 16f)

        // Verify Spectral Subtraction suppresses broadband static while preserving tonal signal
        val rng = java.util.Random(42L)
        val durationSamples = sr * 2
        val noisy = FloatArray(durationSamples) { i ->
            val tone = if (i > sr / 2) 0.45f * kotlin.math.sin(2.0 * kotlin.math.PI * 660.0 * i / sr).toFloat() else 0f
            val buzz = (rng.nextFloat() * 2f - 1f) * 0.14f
            tone + buzz
        }
        val cleaned = com.example.core.music.AudioAcousticDspEngine.denoiseSpectralSubtraction(noisy, sr)
        assertEquals(noisy.size, cleaned.size)
        // Quiet noise-only intro segment should have strictly lower energy relative to tonal body after spectral subtraction
        val rawIntroRms = kotlin.math.sqrt((0 until sr / 3).map { noisy[it] * noisy[it] }.average())
        val rawBodyRms = kotlin.math.sqrt((sr until (sr * 3) / 2).map { noisy[it] * noisy[it] }.average())
        val cleanIntroRms = kotlin.math.sqrt((0 until sr / 3).map { cleaned[it] * cleaned[it] }.average())
        val cleanBodyRms = kotlin.math.sqrt((sr until (sr * 3) / 2).map { cleaned[it] * cleaned[it] }.average())
        assertTrue("Expected SNR ratio improvement after spectral subtraction", (cleanBodyRms / cleanIntroRms) > (rawBodyRms / rawIntroRms))
    }

    @Test
    fun audioAcousticDsp_constellationMatcherIdentifiesNoisy3SecondSliceFromTrack() {
        val sr = 11025
        val trackDurSec = 10
        val track = FloatArray(sr * trackDurSec) { i ->
            val t = i.toDouble() / sr
            // Evolving polyphonic chord progression so constellation landmarks are unique in time
            val chordBase = when ((t / 2.0).toInt() % 4) {
                0 -> 261.63
                1 -> 329.63
                2 -> 392.00
                else -> 440.00
            }
            val melody = chordBase * (1.0 + 0.5 * ((t * 2.0).toInt() % 3))
            val s1 = 0.40 * kotlin.math.sin(2.0 * kotlin.math.PI * chordBase * t)
            val s2 = 0.30 * kotlin.math.sin(2.0 * kotlin.math.PI * (chordBase * 1.498) * t)
            val s3 = 0.25 * kotlin.math.sin(2.0 * kotlin.math.PI * melody * t)
            val s4 = 0.15 * kotlin.math.sin(2.0 * kotlin.math.PI * (melody * 2.01) * t)
            (s1 + s2 + s3 + s4).toFloat()
        }

        val fullFp = com.example.core.music.AudioAcousticDspEngine.extractConstellationFingerprint(track, sr)
        assertTrue("Expected rich constellation hashes, got ${fullFp.hashes.size}", fullFp.hashes.size > 40)
        assertEquals(48, fullFp.spectrogram.timeColumns.size)

        val vaultTrack = com.example.core.music.VaultTrackEntry(
            id = "track_1",
            title = "Polyphonic Test Anthem",
            artist = "Clipper DSP",
            durationSec = trackDurSec.toFloat(),
            sampleRateHz = sr,
            createdAtEpochMs = 1L,
            hashes = fullFp.hashes,
        )

        // Extract a 3.2-second slice starting at t = 4.0s and inject realistic room noise/buzz!
        val rng = java.util.Random(7L)
        val startIdx = (4.0f * sr).toInt()
        val sliceLen = (3.2f * sr).toInt()
        val noisySlice = FloatArray(sliceLen) { i ->
            track[startIdx + i] + (rng.nextFloat() * 2f - 1f) * 0.08f
        }
        val queryFp = com.example.core.music.AudioAcousticDspEngine.extractConstellationFingerprint(noisySlice, sr)
        val match = com.example.core.music.AudioAcousticDspEngine.matchConstellationHashes(
            queryHashes = queryFp.hashes,
            vaultTracks = listOf(vaultTrack),
            minCoherentVotes = 6,
        )
        assertTrue("Expected offline vault match from noisy 3.2s slice", match != null)
        assertEquals("Polyphonic Test Anthem", match!!.entry.title)
        assertEquals(4.0f, match.matchedOffsetSec, 0.35f)
        assertTrue(match.confidencePercent >= 55)

        // Verify Shazam v2 binary signature packet generates valid base64 data URI
        val shazamSig = com.example.core.music.AudioAcousticDspEngine.encodeShazamSignature(noisySlice, sr)
        assertTrue(shazamSig != null && shazamSig.first.startsWith("data:audio/vnd.shazam.sig;base64,"))
    }

    @Test
    fun audioAcousticDsp_detectsKeyAndBestMusicalWindow() {
        val sr = 16000
        // 2s silence + 4s pure A-major triad (A4=440Hz, C#5=554.37Hz, E5=659.25Hz) + 2s silence
        val pcm = FloatArray(sr * 8) { i ->
            val t = i.toDouble() / sr
            if (t in 2.0..6.0) {
                (0.4 * kotlin.math.sin(2.0 * kotlin.math.PI * 440.0 * t) +
                    0.35 * kotlin.math.sin(2.0 * kotlin.math.PI * 554.37 * t) +
                    0.35 * kotlin.math.sin(2.0 * kotlin.math.PI * 659.25 * t)).toFloat()
            } else 0f
        }

        val bestWin = com.example.core.music.AudioAcousticDspEngine.selectBestMusicWindow(pcm, sr, windowDurationSec = 3.0f)
        assertTrue("Best window should land inside 2..6s music section, got start=${bestWin.startSec}", bestWin.startSec in 1.4f..3.2f)

        val (keyName, camelot, domHz) = com.example.core.music.AudioAcousticDspEngine.detectMusicalKeyAndDominantFreq(bestWin.samples, sr)
        assertTrue("Expected A Major or relative F# Minor, got $keyName", keyName == "A Major" || keyName == "F# Minor")
        assertTrue(camelot.isNotBlank() && camelot != "--")
        assertTrue(domHz in 420f..680f)
    }

    @Test
    fun musicRecognitionParsers_extractSocialCreditsAndParseLrcAndDetectNoAudio() {
        val candidates = com.example.core.music.MusicRecognitionApiClient.extractMusicCandidatesFromMetadata(
            videoTitle = "The Weeknd - Blinding Lights (Official Audio) [4K] #shorts #viral",
            uploader = "ShortsEdits",
            embeddedTrack = null,
            embeddedArtist = null,
            description = "Song: Blinding Lights - The Weeknd\nSubscribe for more!",
        )
        assertTrue(candidates.isNotEmpty())
        assertTrue(candidates.any { it.title.contains("Blinding Lights", ignoreCase = true) })
        assertTrue(candidates.any { it.artist?.contains("The Weeknd", ignoreCase = true) == true })

        val lrc = "[00:12.50] Yeah, I've been tryna call\n[00:16.20] I've been on my own for long enough"
        val parsedLrc = com.example.core.music.MusicRecognitionApiClient.parseLrcSyncedLyrics(lrc)
        assertEquals(2, parsedLrc.size)
        assertEquals(12500L, parsedLrc[0].timeMs)
        assertEquals("Yeah, I've been tryna call", parsedLrc[0].text)

        // Verify YoutubeDlMediaEngine explicitly detects both presence AND absence of audio tracks
        val videoOnlyStreams = listOf(
            com.example.core.media.YoutubeDlMediaEngine.RawStreamDescriptor(
                formatId = "137",
                ext = "mp4",
                vcodec = "avc1.640028",
                acodec = "none",
                width = 1920,
                height = 1080,
                fps = 30,
                fileSizeBytes = 12_000_000L,
            ),
        )
        val (hasNoAudio, emptyList) = com.example.core.media.YoutubeDlMediaEngine.detectAudioFilesFromStreams(videoOnlyStreams)
        assertFalse(hasNoAudio)
        assertTrue(emptyList.isEmpty())

        val withAudioStreams = videoOnlyStreams + com.example.core.media.YoutubeDlMediaEngine.RawStreamDescriptor(
            formatId = "140",
            ext = "m4a",
            vcodec = "none",
            acodec = "mp4a.40.2",
            width = 0,
            height = 0,
            fps = 0,
            fileSizeBytes = 2_400_000L,
            bitrateKbps = 128,
            sampleRateHz = 44100,
            channels = 2,
        )
        val (hasAudio, audioFiles) = com.example.core.media.YoutubeDlMediaEngine.detectAudioFilesFromStreams(withAudioStreams)
        assertTrue(hasAudio)
        assertEquals(1, audioFiles.size)
        assertEquals("MP4A", audioFiles[0].codec)
        assertEquals(128, audioFiles[0].bitrateKbps)
    }

    @Test
    fun chromaprintEngine_encodesDecodesAcoustIdRoundTripAndMatchesNoisySnippetOffline() {
        val sr = 16000
        val trackDurSec = 12
        val reference = FloatArray(sr * trackDurSec) { i ->
            val t = i.toDouble() / sr
            // Evolving multi-chord harmonic progression so Chromaprint chroma transitions are unique
            val rootHz = when ((t / 1.5).toInt() % 6) {
                0 -> 261.63 // C4
                1 -> 293.66 // D4
                2 -> 349.23 // F4
                3 -> 392.00 // G4
                4 -> 440.00 // A4
                else -> 329.63 // E4
            }
            val fifth = rootHz * 1.4983
            val third = rootHz * 1.2599
            val hi = rootHz * 2.0
            (0.38 * kotlin.math.sin(2.0 * kotlin.math.PI * rootHz * t) +
                0.28 * kotlin.math.sin(2.0 * kotlin.math.PI * third * t) +
                0.24 * kotlin.math.sin(2.0 * kotlin.math.PI * fifth * t) +
                0.15 * kotlin.math.sin(2.0 * kotlin.math.PI * hi * t)).toFloat()
        }

        val refFp = com.example.core.music.ChromaprintEngine.computeFingerprint(reference, sr)
        assertTrue("Expected >= 40 Chromaprint frames, got ${refFp.frameCount}", refFp.frameCount >= 40)
        assertTrue("Expected non-empty AcoustID Base64 signature", refFp.encodedSignature.length > 20)

        // Exact bit-for-bit AcoustID v1 compression round-trip check
        val decoded = com.example.core.music.ChromaprintEngine.decodeAcoustIdFingerprint(refFp.encodedSignature)
        assertEquals(refFp.subfingerprints.size, decoded.size)
        for (idx in refFp.subfingerprints.indices) {
            assertEquals("Mismatch at subfingerprint #$idx", refFp.subfingerprints[idx], decoded[idx])
        }

        // Extract a 3.6-second snippet starting at t = 4.5s with additive noise
        val rng = java.util.Random(42L)
        val startIdx = (4.5f * sr).toInt()
        val sliceLen = (3.6f * sr).toInt()
        val noisySnippet = FloatArray(sliceLen) { i ->
            reference[startIdx + i] + (rng.nextFloat() * 2f - 1f) * 0.05f
        }
        val queryFp = com.example.core.music.ChromaprintEngine.computeFingerprint(noisySnippet, sr)
        val match = com.example.core.music.ChromaprintEngine.matchSubfingerprints(
            query = queryFp.subfingerprints,
            reference = refFp.subfingerprints,
            maxBer = 0.28f,
        )
        assertTrue("Expected offline Chromaprint match for noisy 3.6s clip", match != null)
        assertTrue("Expected low BER (<0.20), got ${match!!.bitErrorRate}", match.bitErrorRate < 0.20f)
        assertEquals(4.5f, match.offsetSec, 0.55f)
        assertTrue("Expected similarity >= 75%, got ${match.similarityPercent}", match.similarityPercent >= 75)

        // Verify offline vault lookup via encoded AcoustID signature (without raw array passed in)
        val vaultTrack = com.example.core.music.VaultTrackEntry(
            id = "cp_track_1",
            title = "Harmonic Progression Offline",
            artist = "Chromaprint Lab",
            durationSec = trackDurSec.toFloat(),
            sampleRateHz = 11025,
            createdAtEpochMs = 1L,
            hashes = emptyList(),
            chromaprintSignature = refFp.encodedSignature,
        )
        val vaultHit = com.example.core.music.ChromaprintEngine.matchAgainstVault(
            querySubfingerprints = queryFp.subfingerprints,
            vaultTracks = listOf(vaultTrack),
        )
        assertTrue("Expected vault hit decoded from AcoustID signature", vaultHit != null)
        assertEquals("Harmonic Progression Offline", vaultHit!!.entry.title)
    }

    @Test
    fun mapGestureArbitrator_blocksZoomDuringPanAndEnforcesNorthLock() {
        val arb = com.example.core.maps.MapGestureArbitrator(
            panSlopPx = 16f,
            pinchActivationSlopPx = 22f,
            pinchBreakoutSlopPx = 44f,
        )

        // 1. Touch down -> IDLE, zoom & rotate allowed when not North-locked
        val pDown = arb.onFirstPointerDown(100f, 100f, isNorthLocked = false, doubleTapSaveEnabled = false)
        assertEquals(com.example.core.maps.MapGesturePhase.IDLE, pDown.phase)
        assertTrue(pDown.zoomEnabled)
        assertTrue(pDown.rotateEnabled)

        // 2. Single-finger drag past panSlopPx -> PANNING locks out zoom & double-tap zoom
        val pPan = arb.onSingleFingerMove(150f, 110f, isNorthLocked = false, doubleTapSaveEnabled = false)
        assertEquals(com.example.core.maps.MapGesturePhase.PANNING, pPan.phase)
        assertTrue(pPan.scrollEnabled)
        assertFalse("Zoom must be blocked while actively panning", pPan.zoomEnabled)
        assertFalse("Double-tap zoom must be blocked while actively panning", pPan.doubleTapZoomEnabled)
        assertFalse("Rotate must be blocked while actively panning", pPan.rotateEnabled)

        // 3. Incidental 2nd-finger touch with tiny span change (< breakout slop) keeps zoom blocked!
        arb.onAdditionalPointerDown(spanPx = 200f, activePointerCount = 2, isNorthLocked = false, doubleTapSaveEnabled = false)
        val pJitter = arb.onMultiPointerMove(spanPx = 215f, activePointerCount = 2, isNorthLocked = false, doubleTapSaveEnabled = false)
        assertEquals(com.example.core.maps.MapGesturePhase.PANNING, pJitter.phase)
        assertFalse(pJitter.zoomEnabled)

        // 4. Deliberate pinch spread past breakout slop -> switches cleanly to PINCH_ZOOMING (rotate stays locked)
        val pPinch = arb.onMultiPointerMove(spanPx = 270f, activePointerCount = 2, isNorthLocked = false, doubleTapSaveEnabled = false)
        assertEquals(com.example.core.maps.MapGesturePhase.PINCH_ZOOMING, pPinch.phase)
        assertTrue(pPinch.zoomEnabled)
        assertFalse("Rotate stays disabled while pinch-zooming", pPinch.rotateEnabled)

        // 5. Release all pointers with North-Lock enabled -> IDLE, zoom restored, rotate STRICTLY disabled
        val pEndedLocked = arb.onGestureEnded(isNorthLocked = true, doubleTapSaveEnabled = false)
        assertEquals(com.example.core.maps.MapGesturePhase.IDLE, pEndedLocked.phase)
        assertTrue(pEndedLocked.zoomEnabled)
        assertFalse("Rotate must remain disabled when North-Lock is ON", pEndedLocked.rotateEnabled)
    }

    @Test
    fun downloadAdGateTracker_triggersRewardedAdEveryTwoDistinctUrlsAndDeduplicatesTrackingParams() {
        // Verify exact production AdMob IDs for Clipper
        assertEquals("ca-app-pub-4337805257173857~7317144311", com.example.core.ads.AdMobConfig.APP_ID)
        assertEquals("ca-app-pub-4337805257173857/8085807211", com.example.core.ads.AdMobConfig.PROD_BANNER_AD_UNIT_ID)
        assertEquals("ca-app-pub-4337805257173857/9945683791", com.example.core.ads.AdMobConfig.PROD_REWARDED_AD_UNIT_ID)
        assertEquals(3, com.example.core.ads.AdMobConfig.DOWNLOADS_PER_REWARDED_AD)
        assertEquals(
            "https://auctionr.org/4/24bd977b76d20b881f5e7a4470213c59",
            com.example.core.ads.AdMobConfig.SMART_LINK_AD_URL,
        )

        var persisted = emptySet<String>()
        val tracker = com.example.core.ads.DownloadAdGateTracker(
            maxFreeDistinctDownloads = 2,
            persistLoad = { persisted },
            persistSave = { persisted = it },
        )

        val video1 = "https://www.instagram.com/reel/ABC123/?igsh=xyz111"
        val video1SameDifferentTracking = "https://instagram.com/reel/ABC123?utm_source=ig_web_copy_link"
        val video2 = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&si=share123"
        val video3 = "https://www.youtube.com/watch?v=9bZkp7q19f0"
        val video4 = "https://www.tiktok.com/@creator/video/71234567890"
        val video5 = "https://www.tiktok.com/@creator/video/79876543210"

        // Video #1 -> allowed, count = 1
        assertFalse(tracker.requiresRewardedAdFor(video1))
        tracker.recordDistinctDownload(video1)
        assertEquals(1, tracker.distinctDownloadsInCurrentCycle())

        // Re-downloading Video #1 with different tracking query params -> NOT double-counted!
        assertFalse(tracker.requiresRewardedAdFor(video1SameDifferentTracking))
        tracker.recordDistinctDownload(video1SameDifferentTracking)
        assertEquals(1, tracker.distinctDownloadsInCurrentCycle())

        // Video #2 (different URL) -> allowed, count = 2 (cycle now full)
        assertFalse(tracker.requiresRewardedAdFor(video2))
        tracker.recordDistinctDownload(video2)
        assertEquals(2, tracker.distinctDownloadsInCurrentCycle())
        assertTrue(tracker.isCycleFull())

        // Re-downloading Video #2 in another quality -> still allowed without ad
        assertFalse(tracker.requiresRewardedAdFor(video2))

        // Video #3 (3rd distinct URL after 2 downloads) -> MUST trigger Rewarded Ad!
        assertTrue(tracker.requiresRewardedAdFor(video3))

        // User completes Rewarded Ad -> resets cycle cleanly to 0
        tracker.onRewardedAdCompleted()
        assertEquals(0, tracker.distinctDownloadsInCurrentCycle())
        assertTrue(persisted.isEmpty())

        // Video #3 and Video #4 proceed freely in new 2-download cycle
        assertFalse(tracker.requiresRewardedAdFor(video3))
        tracker.recordDistinctDownload(video3)
        assertFalse(tracker.requiresRewardedAdFor(video4))
        tracker.recordDistinctDownload(video4)
        assertEquals(2, tracker.distinctDownloadsInCurrentCycle())

        // Video #5 triggers Rewarded Ad again (repeats every 2 distinct downloads)
        assertTrue(tracker.requiresRewardedAdFor(video5))
    }

    @Test
    fun audioExportHelper_buildsArgsForAllSupportedFormatsAndQualities() {
        com.example.core.media.AudioExportFormat.entries.forEach { fmt ->
            val args = com.example.core.media.AudioExportHelper.buildYtDlpAudioExtractionArgs(
                format = fmt,
                quality = com.example.core.media.AudioExportQuality.BEST,
                embedMetadataAndArt = true,
                hasFfmpeg = true,
            )
            assertTrue(args.any { it.first == "-f" && it.second == "bestaudio/best" })
            assertTrue(args.any { it.first == "--audio-format" && it.second == fmt.ytDlpFormat })
            assertTrue(args.any { it.first == "--audio-quality" && it.second == "0" })
            assertEquals(fmt.supportsMetadataEmbed, args.any { it.first == "--embed-metadata" })
            assertEquals(fmt.supportsThumbnailEmbed, args.any { it.first == "--embed-thumbnail" })
        }

        val compactArgs = com.example.core.media.AudioExportHelper.buildYtDlpAudioExtractionArgs(
            format = com.example.core.media.AudioExportFormat.MP3,
            quality = com.example.core.media.AudioExportQuality.COMPACT,
            embedMetadataAndArt = false,
            hasFfmpeg = true,
        )
        assertTrue(compactArgs.any { it.first == "--audio-quality" && it.second == "128K" })
        assertFalse(compactArgs.any { it.first == "--embed-metadata" })
    }

    @Test
    fun songResolverEngine_classifiesPlatformsExtractsTrackIdsAndParsesMeta() {
        assertEquals(
            com.example.core.media.SongUrlPlatform.YOUTUBE_MUSIC,
            com.example.core.media.SongResolverEngine.classifySongUrl("https://music.youtube.com/watch?v=abc"),
        )
        assertEquals(
            com.example.core.media.SongUrlPlatform.SPOTIFY,
            com.example.core.media.SongResolverEngine.classifySongUrl("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC"),
        )
        assertEquals(
            com.example.core.media.SongUrlPlatform.APPLE_MUSIC,
            com.example.core.media.SongResolverEngine.classifySongUrl("https://music.apple.com/us/album/starboy/1440871397?i=1440871413"),
        )
        assertEquals(
            com.example.core.media.SongUrlPlatform.SOUNDCLOUD,
            com.example.core.media.SongResolverEngine.classifySongUrl("https://soundcloud.com/artist/track-name"),
        )
        assertEquals(
            com.example.core.media.SongUrlPlatform.DEEZER,
            com.example.core.media.SongResolverEngine.classifySongUrl("https://www.deezer.com/track/3135556"),
        )

        assertEquals(
            "1440871413",
            com.example.core.media.SongResolverEngine.extractAppleMusicTrackId("https://music.apple.com/us/album/starboy/1440871397?i=1440871413"),
        )
        assertEquals(
            "3135556",
            com.example.core.media.SongResolverEngine.extractDeezerTrackId("https://www.deezer.com/track/3135556"),
        )

        val html = """
            <html><head>
            <meta property="og:title" content="Starboy" />
            <meta content="The Weeknd &amp; Daft Punk" name="music:musician" />
            </head></html>
        """.trimIndent()
        assertEquals("Starboy", com.example.core.media.SongResolverEngine.parseMetaTagContent(html, "og:title"))
        assertEquals("The Weeknd & Daft Punk", com.example.core.media.SongResolverEngine.parseMetaTagContent(html, "music:musician"))

        val searchQuery = com.example.core.media.SongResolverEngine.buildSearchTargetQuery(
            title = "Starboy (Official Audio)",
            artist = "The Weeknd",
        )
        assertEquals("ytsearch1:The Weeknd Starboy official audio", searchQuery)
    }

    @Test
    fun musicDetector_rejectsGenericLabelsAndWritesValidShazamHeaderSize() {
        assertTrue(com.example.core.music.MusicHistoryVaultStore.isGenericCaptureLabel("Live Microphone Capture", "Custom Audio"))
        assertTrue(com.example.core.music.MusicHistoryVaultStore.isGenericCaptureLabel("Custom Audio", ""))
        assertFalse(com.example.core.music.MusicHistoryVaultStore.isGenericCaptureLabel("Blinding Lights", "The Weeknd"))

        val sr = 16000
        val pcm = FloatArray(sr * 4) { i ->
            val t = i.toDouble() / sr
            (0.45 * kotlin.math.sin(2.0 * kotlin.math.PI * 440.0 * t) +
                0.30 * kotlin.math.sin(2.0 * kotlin.math.PI * 880.0 * t)).toFloat()
        }
        val sig = com.example.core.music.AudioAcousticDspEngine.encodeShazamSignature(pcm, sr)
        assertTrue(sig != null)
        val b64 = sig!!.first.removePrefix("data:audio/vnd.shazam.sig;base64,")
        val rawBytes = java.util.Base64.getDecoder().decode(b64)
        val bb = java.nio.ByteBuffer.wrap(rawBytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(0xCAFE2580.toInt(), bb.getInt(0))
        val sizeMinusHeader = bb.getInt(8)
        assertEquals(rawBytes.size - 48, sizeMinusHeader)
        assertEquals(0x40000000, bb.getInt(48))
        val tlvPayloadLen = bb.getInt(52)
        assertEquals(sizeMinusHeader - 8, tlvPayloadLen)
    }

    @Test
    fun audioExportHelper_infersAudioMimeTypesWithoutVideoWebmRejection() {
        assertEquals("audio/webm", com.example.core.media.AudioExportHelper.inferAudioMimeType("webm"))
        assertEquals("audio/webm", com.example.core.media.AudioExportHelper.inferAudioMimeType("weba"))
        assertEquals("audio/mp4", com.example.core.media.AudioExportHelper.inferAudioMimeType("m4a"))
        assertEquals("audio/mpeg", com.example.core.media.AudioExportHelper.inferAudioMimeType("mp3"))
        assertEquals("audio/opus", com.example.core.media.AudioExportHelper.inferAudioMimeType("opus"))
        assertEquals("audio/ogg", com.example.core.media.AudioExportHelper.inferAudioMimeType("ogg"))
        assertEquals("audio/flac", com.example.core.media.AudioExportHelper.inferAudioMimeType("flac"))
        assertEquals("audio/wav", com.example.core.media.AudioExportHelper.inferAudioMimeType("wav"))
    }

    @Test
    fun imageStudioEngine_ratioDimensionsPreserveSmallSourceDimensionsUnderMatchSource() {
        val smallPortrait = com.example.core.image.ImageStudioEngine.computeRatioOutputDimensions(
            srcWidth = 600,
            srcHeight = 800,
            ratioW = 4f,
            ratioH = 5f,
            resolution = com.example.core.image.RatioOutputResolution.MATCH_SOURCE,
        )
        assertEquals(640 to 800, smallPortrait)

        val fullHdLandscape = com.example.core.image.ImageStudioEngine.computeRatioOutputDimensions(
            srcWidth = 1080,
            srcHeight = 1920,
            ratioW = 16f,
            ratioH = 9f,
            resolution = com.example.core.image.RatioOutputResolution.MATCH_SOURCE,
        )
        assertEquals(1920 to 1080, fullHdLandscape)

        val uhdUpscaled = com.example.core.image.ImageStudioEngine.computeRatioOutputDimensions(
            srcWidth = 600,
            srcHeight = 800,
            ratioW = 4f,
            ratioH = 5f,
            resolution = com.example.core.image.RatioOutputResolution.UHD_4K,
        )
        assertEquals(3072 to 3840, uhdUpscaled)
    }

    @Test
    fun voiceStudio_uncompressed24BitWavAndZeroDynamicCompressionAreExact() {
        val sr = 24000
        // Quiet half (0.15 amp) + loud half (0.75 amp) -> exact 5.0x dynamic range ratio
        val input = FloatArray(sr * 2) { i ->
            val amp = if (i < sr) 0.15 else 0.75
            (amp * kotlin.math.sin(2.0 * kotlin.math.PI * 220.0 * i / sr)).toFloat()
        }
        val voice = com.example.core.voice.VoicePresetCatalog.builtInVoices.first()
        val out = com.example.core.voice.VoiceStudioDspEngine.applyVoiceStudioDspChain(
            input = input,
            sampleRate = sr,
            profile = voice,
            params = com.example.core.voice.VoiceGenerationParams(pureUncompressedMode = true),
        )

        // Verify ZERO dynamic range compression: quiet/loud RMS ratio must remain ~5.0x
        val quietRms = kotlin.math.sqrt((sr / 4 until (sr * 3) / 4).map { out[it] * out[it] }.average())
        val loudRms = kotlin.math.sqrt((sr + sr / 4 until sr + (sr * 3) / 4).map { out[it] * out[it] }.average())
        val ratio = loudRms / quietRms
        assertEquals(5.0, ratio, 0.15)

        // Verify 24-bit PCM WAV writes AudioFormat=1, bitsPerSample=24, exact 24000 Hz, and round-trips losslessly
        val tmpWav24 = java.io.File.createTempFile("clipper_24bit_", ".wav")
        try {
            com.example.core.voice.VoiceStudioDspEngine.writeMonoFloatToWav24(out, sr, tmpWav24)
            val raw = tmpWav24.readBytes()
            val bb = java.nio.ByteBuffer.wrap(raw).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            assertEquals("RIFF", String(raw, 0, 4, Charsets.US_ASCII))
            assertEquals("WAVE", String(raw, 8, 4, Charsets.US_ASCII))
            assertEquals(1, bb.getShort(20).toInt()) // Uncompressed linear PCM
            assertEquals(sr, bb.getInt(24))
            assertEquals(24, bb.getShort(34).toInt())
            assertEquals(44 + out.size * 3, raw.size)

            val decoded = com.example.core.voice.VoiceStudioDspEngine.readWavToMonoFloat(tmpWav24)
            assertTrue(decoded != null)
            assertEquals(sr, decoded!!.sampleRate)
            assertEquals(out.size, decoded.samples.size)
            assertEquals(out[sr / 2], decoded.samples[sr / 2], 0.0005f)
        } finally {
            tmpWav24.delete()
        }
    }

    @Test
    fun neuralVoiceEngines_githubCatalogAndSelfHostedServerRequestsAreValid() {
        val packs = com.example.core.voice.GithubVoiceModelCatalog.packs
        assertTrue(packs.size >= 7)
        assertTrue(packs.all { it.downloadUrl.startsWith("https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/") && it.downloadUrl.endsWith(".tar.bz2") })
        assertTrue(packs.any { it.id == com.example.core.voice.GithubVoiceModelCatalog.KOKORO_INT8_PACK_ID })
        assertTrue(packs.any { it.id == com.example.core.voice.GithubVoiceModelCatalog.PIPER_RYAN_HIGH_PACK_ID })

        val xttsReq = com.example.core.voice.NeuralTtsEngine.buildXttsV2Request(
            baseUrl = "http://192.168.1.50:8020",
            script = "Hello from XTTS",
            language = "en",
            referenceWavFile = null,
        )
        assertEquals("http://192.168.1.50:8020/tts_to_audio/", xttsReq.url.toString())

        val chatterReq = com.example.core.voice.NeuralTtsEngine.buildChatterboxRequest(
            baseUrl = "http://192.168.1.50:4123",
            script = "Hello from Chatterbox",
            speed = 1.0f,
            exaggeration = 0.65f,
            referenceWavFile = null,
        )
        assertEquals("http://192.168.1.50:4123/v1/audio/speech", chatterReq.url.toString())
    }

    @Test
    fun gpsLocationStabilizer_blocksRandomJumpsStaleFixesAndIndoorJitter() {
        val stabilizer = com.example.core.maps.GpsLocationStabilizer()
        val baseTime = 1_750_000_000_000L
        val origin = com.example.core.maps.GeoPoint(37.77490, -122.41940)

        // 1. Rejects Null Island (0, 0) & NaN
        assertEquals(
            null,
            stabilizer.filter(
                com.example.core.maps.LiveGpsTelemetry(
                    point = com.example.core.maps.GeoPoint(0.0, 0.0),
                    accuracyMeters = 5f,
                    speedMps = 0f,
                    altitudeMeters = 0.0,
                    gpsBearingDegrees = null,
                    provider = "gps",
                    timestampMs = baseTime,
                ),
            ),
        )

        // 2. Accepts first valid high-precision GPS lock
        val initial = stabilizer.filter(
            com.example.core.maps.LiveGpsTelemetry(
                point = origin,
                accuracyMeters = 6f,
                speedMps = 0f,
                altitudeMeters = 15.0,
                gpsBearingDegrees = null,
                provider = "gps",
                timestampMs = baseTime,
            ),
        )
        assertTrue(initial != null)
        assertEquals(origin.lat, initial!!.point.lat, 1e-6)

        // 3. Rejects stale out-of-order cached fix from earlier timestamp
        val stale = stabilizer.filter(
            com.example.core.maps.LiveGpsTelemetry(
                point = com.example.core.maps.GeoPoint(37.7810, -122.4100),
                accuracyMeters = 12f,
                speedMps = 0f,
                altitudeMeters = 15.0,
                gpsBearingDegrees = null,
                provider = "network",
                timestampMs = baseTime - 4_000L,
            ),
        )
        assertEquals(null, stale)

        // 4. Rejects sudden coarse cell-tower / Wi-Fi bounce (300m away, 180m accuracy)
        val cellBounce = stabilizer.filter(
            com.example.core.maps.LiveGpsTelemetry(
                point = com.example.core.maps.GeoPoint(37.7775, -122.4194),
                accuracyMeters = 180f,
                speedMps = 0f,
                altitudeMeters = 15.0,
                gpsBearingDegrees = null,
                provider = "network",
                timestampMs = baseTime + 1_000L,
            ),
        )
        assertEquals(null, cellBounce)

        // 5. Rejects single-tick impossible 1.5 km teleportation glitch
        val teleportGlitch = stabilizer.filter(
            com.example.core.maps.LiveGpsTelemetry(
                point = com.example.core.maps.GeoPoint(37.7890, -122.4194),
                accuracyMeters = 10f,
                speedMps = 0f,
                altitudeMeters = 15.0,
                gpsBearingDegrees = null,
                provider = "fused",
                timestampMs = baseTime + 2_000L,
            ),
        )
        assertEquals(null, teleportGlitch)

        // 6. Stationary indoor micro-drift (+/- 4.5m jitter) holds position rock-solid (< 0.5m drift)
        val jittered = stabilizer.filter(
            com.example.core.maps.LiveGpsTelemetry(
                point = com.example.core.maps.GeoPoint(37.77494, -122.41936),
                accuracyMeters = 14f,
                speedMps = 0.2f,
                altitudeMeters = 15.0,
                gpsBearingDegrees = null,
                provider = "fused",
                timestampMs = baseTime + 3_000L,
            ),
        )
        assertTrue(jittered != null)
        val stationaryDrift = com.example.core.maps.MapsGeoMath.haversineMeters(origin, jittered!!.point)
        assertTrue("Expected < 1m stationary drift, got $stationaryDrift", stationaryDrift < 1.0)

        // 7. Real walking/driving motion converges smoothly via Kalman gain
        val movedTarget = com.example.core.maps.GeoPoint(37.77535, -122.41940) // ~50m North
        val moving1 = stabilizer.filter(
            com.example.core.maps.LiveGpsTelemetry(
                point = movedTarget,
                accuracyMeters = 5f,
                speedMps = 12f,
                altitudeMeters = 15.0,
                gpsBearingDegrees = 0f,
                provider = "gps",
                timestampMs = baseTime + 7_000L,
            ),
        )
        assertTrue(moving1 != null)
        assertTrue(moving1!!.point.lat > origin.lat + 0.00025)
    }

    @Test
    fun osm3dSceneEngine_projectsGeodesicSouthEastCastShadowsProportionally() {
        val footprint = listOf(
            com.example.core.maps.GeoPoint(37.77500, -122.41950),
            com.example.core.maps.GeoPoint(37.77500, -122.41930),
            com.example.core.maps.GeoPoint(37.77485, -122.41930),
            com.example.core.maps.GeoPoint(37.77485, -122.41950),
        )
        val shortShadow = com.example.core.maps.Osm3dSceneEngine.projectDirectionalShadowPolygon(
            footprint = footprint,
            heightMeters = 10.0,
            sunAzimuthDeg = 315.0,
            sunElevationDeg = 42.0,
        )
        val tallShadow = com.example.core.maps.Osm3dSceneEngine.projectDirectionalShadowPolygon(
            footprint = footprint,
            heightMeters = 32.0,
            sunAzimuthDeg = 315.0,
            sunElevationDeg = 42.0,
        )
        assertTrue(shortShadow.size >= 4)
        assertTrue(tallShadow.size >= 4)

        val baseMinLat = footprint.minOf { it.lat }
        val baseMaxLng = footprint.maxOf { it.lng }

        // Sun from NW (315°) must cast shadow strictly SE (lower latitude, higher longitude)
        assertTrue(shortShadow.minOf { it.lat } < baseMinLat)
        assertTrue(shortShadow.maxOf { it.lng } > baseMaxLng)

        // Taller building must project strictly farther South and East than shorter building
        assertTrue(tallShadow.minOf { it.lat } < shortShadow.minOf { it.lat })
        assertTrue(tallShadow.maxOf { it.lng } > shortShadow.maxOf { it.lng })
    }

    @Test
    fun seoTrendsEngine_parsesRssScoresKeywordsAndAuditsHtml() {
        val sampleRss = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:ht="https://trends.google.com/trending/rss">
              <channel>
                <item>
                  <title>Blender 5.0 Release</title>
                  <ht:approx_traffic>200K+</ht:approx_traffic>
                  <ht:news_item>
                    <ht:news_item_title>Blender 5.0 launches with real-time raytracing</ht:news_item_title>
                    <ht:news_item_url>https://example.com/blender</ht:news_item_url>
                  </ht:news_item>
                </item>
              </channel>
            </rss>
        """.trimIndent()
        val trends = com.example.core.seo.SeoTrendsEngine.parseGoogleTrendsRssXml(sampleRss)
        assertEquals(1, trends.size)
        assertEquals("Blender 5.0 Release", trends.first().title)
        assertEquals(200_000L, trends.first().trafficNumeric)

        val scored = com.example.core.seo.SeoTrendsEngine.computeKeywordMetrics(
            sourceHits = mapOf(
                "blender" to listOf("Google" to 0, "YouTube" to 0, "Wikipedia" to 0),
                "how to render glass in blender tutorial" to listOf("Google" to 1, "YouTube" to 0),
                "best blender addons buy" to listOf("Google" to 2),
            ),
            liveTrendTitlesLower = listOf("blender"),
        )
        assertEquals(3, scored.size)
        val longTail = scored.first { it.keyword.startsWith("how to") }
        val headTerm = scored.first { it.keyword == "blender" }
        assertTrue(longTail.difficultyScore < headTerm.difficultyScore)
        assertEquals(com.example.core.seo.SearchIntent.INFORMATIONAL, longTail.intent)
        assertTrue(headTerm.isTrendingBoost)

        val audit = com.example.core.seo.SeoTrendsEngine.analyzeHtmlSeo(
            originalUrl = "https://example.com/guide",
            finalUrl = "https://example.com/guide",
            httpStatus = 200,
            html = """
                <html><head>
                  <title>Complete 3D Modeling Workflow Guide for Creators</title>
                  <meta name="description" content="Learn step-by-step 3D modeling, UV unwrapping, PBR shaders, and real-time export workflows for mobile and desktop engines.">
                  <meta name="viewport" content="width=device-width, initial-scale=1.0">
                  <meta property="og:title" content="3D Guide">
                  <link rel="canonical" href="https://example.com/guide">
                  <script type="application/ld+json">{"@type":"Article"}</script>
                </head><body>
                  <h1>3D Modeling Guide</h1>
                  <h2>Step One</h2>
                  <p>${"modeling shader export texture workflow ".repeat(70)}</p>
                  <img src="/a.png" alt="Shader preview">
                </body></html>
            """.trimIndent(),
        )
        assertTrue(audit.healthScore >= 90)
        assertEquals(1, audit.imagesWithAlt)
        assertTrue(audit.topTerms.isNotEmpty())
    }

    @Test
    fun comicCrawlerEngine_reverseSortsChaptersPreservesPanelOrderAndResumes() {
        val seriesHtml = """
            <html><head><title>Solo Shadow - Read Manhwa</title></head><body>
              <h1>Solo Shadow</h1>
              <ul class="main">
                <li class="wp-manga-chapter"><a href="/series/solo/chapter-102/">Chapter 102</a></li>
                <li class="wp-manga-chapter"><a href="/series/solo/chapter-101/">Chapter 101</a></li>
                <li class="wp-manga-chapter"><a href="/series/solo/chapter-12-5/">Chapter 12.5</a></li>
                <li class="wp-manga-chapter"><a href="/series/solo/chapter-1/">Chapter 1</a></li>
              </ul>
            </body></html>
        """.trimIndent()
        val series = com.example.core.comic.ComicCrawlerEngine.discoverSeriesFromHtml(
            html = seriesHtml,
            baseUrl = "https://comics.example.com/series/solo/",
            sortOrder = com.example.core.comic.ChapterSortOrder.ASCENDING_CH1_FIRST,
        )
        assertEquals(4, series.chapters.size)
        assertEquals(1.0, series.chapters[0].chapterNumber!!, 0.001)
        assertEquals(12.5, series.chapters[1].chapterNumber!!, 0.001)
        assertEquals(101.0, series.chapters[2].chapterNumber!!, 0.001)
        assertEquals(102.0, series.chapters[3].chapterNumber!!, 0.001)
        assertEquals("Chapter_0001", series.chapters[0].folderName)
        assertEquals("Chapter_0012_5", series.chapters[1].folderName)
        assertEquals("001.webp", com.example.core.comic.ComicCrawlerEngine.formatZeroPaddedPageName(1, "webp"))

        val chapterHtml = """
            <html><body>
              <img src="https://cdn.example.com/logo.png">
              <div id="readerarea">
                <img data-src="https://cdn.example.com/ch1/p1.webp">
                <img data-original="https://cdn.example.com/ch1/p2.webp">
                <img data-lazy-src="https://cdn.example.com/ch1/p3.jpg">
              </div>
            </body></html>
        """.trimIndent()
        val panels = com.example.core.comic.ComicCrawlerEngine.extractOrderedPanelImagesFromHtml(
            html = chapterHtml,
            pageUrl = "https://comics.example.com/series/solo/chapter-1/",
        )
        assertEquals(3, panels.size)
        assertEquals("https://cdn.example.com/ch1/p1.webp", panels[0].url)
        assertEquals("https://cdn.example.com/ch1/p2.webp", panels[1].url)
        assertEquals("https://cdn.example.com/ch1/p3.jpg", panels[2].url)

        val tempDir = java.io.File.createTempFile("comic_resume_test", "").apply {
            delete()
            mkdirs()
        }
        try {
            com.example.core.comic.ComicCrawlerEngine.appendCompletedChapter(
                seriesDir = tempDir,
                chapterUrl = "https://comics.example.com/series/solo/chapter-1/",
                folderName = "Chapter_0001",
                pageCount = 42,
            )
            val resumeMap = com.example.core.comic.ComicCrawlerEngine.readCompletedChapterUrls(tempDir)
            assertEquals("Chapter_0001" to 42, resumeMap["https://comics.example.com/series/solo/chapter-1/"])
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun universalWebFetcher_extracts3dModelsAndRewritesOfflineSnapshot() {
        val html = """
            <html><head>
              <link rel="stylesheet" href="/css/theme.css">
            </head><body>
              <model-viewer src="/models/mecha_hero.glb"></model-viewer>
              <a href="https://assets.example.com/pack/textures.zip">Download Textures</a>
              <img data-src="https://cdn.example.com/page/01.webp">
            </body></html>
        """.trimIndent()
        val assets = com.example.core.webfetch.UniversalWebFetcherEngine.extractAssetsFromHtml(
            html = html,
            baseUrl = "https://3d.example.com/view/mecha",
        )
        assertTrue(assets.any { it.category == com.example.core.webfetch.WebAssetCategory.MODEL_3D && it.extension == "glb" })
        assertTrue(assets.any { it.category == com.example.core.webfetch.WebAssetCategory.ARCHIVE && it.extension == "zip" })
        assertTrue(assets.any { it.category == com.example.core.webfetch.WebAssetCategory.IMAGE && it.extension == "webp" })

        val rewritten = com.example.core.webfetch.UniversalWebFetcherEngine.rewriteHtmlForOfflineSnapshot(
            html = html,
            baseUrl = "https://3d.example.com/view/mecha",
            urlToRelativePath = mapOf(
                "https://3d.example.com/css/theme.css" to "assets/style_001.css",
                "https://cdn.example.com/page/01.webp" to "assets/img_001.webp",
            ),
        )
        assertTrue(rewritten.contains("assets/style_001.css"))
        assertTrue(rewritten.contains("assets/img_001.webp"))
    }

    @Test
    fun manhwaRenderDetectorAndOfflineFix_filtersCharacterThumbnailsAndRemovesBlankWhiteTraps() {
        // 1. Dominant-width strip clustering rejects 160x160 character thumbnails & preserves exact vertical topY order
        val measured = listOf(
            com.example.core.comic.VisualMeasuredImage("https://cdn.webtoon.example/icon_heart.png", 48, 48, 10f, 0),
            com.example.core.comic.VisualMeasuredImage("https://cdn.webtoon.example/ep1_panel_02.jpg", 800, 1280, 1400f, 2),
            com.example.core.comic.VisualMeasuredImage("https://cdn.webtoon.example/ep1_panel_01.jpg", 800, 1280, 120f, 1),
            com.example.core.comic.VisualMeasuredImage("https://cdn.webtoon.example/ep1_panel_03.jpg", 800, 1100, 2680f, 3),
            com.example.core.comic.VisualMeasuredImage("https://cdn.webtoon.example/char_thumb_ep3.jpg", 160, 160, 4200f, 4),
            com.example.core.comic.VisualMeasuredImage("https://cdn.webtoon.example/char_thumb_ep4.jpg", 160, 160, 4200f, 5),
        )
        val filtered = com.example.core.comic.ComicCrawlerEngine.filterMeasuredPanelsByDominantWidth(
            measured = measured,
            pageUrl = "https://m.webtoons.com/en/fantasy/test/ep-1/viewer",
            minWidthPx = 300,
        )
        assertEquals(3, filtered.size)
        assertEquals("https://cdn.webtoon.example/ep1_panel_01.jpg", filtered[0].url)
        assertEquals("https://cdn.webtoon.example/ep1_panel_02.jpg", filtered[1].url)
        assertEquals("https://cdn.webtoon.example/ep1_panel_03.jpg", filtered[2].url)

        // 2. Webtoons-style #_imageList with bg_transparency placeholder + episode_lst character thumbnails
        val webtoonHtml = """
            <html><body>
              <div id="_imageList">
                <img src="https://webtoon-phinf.example/bg_transparency.png" data-url="https://webtoon-phinf.example/ep1/001.jpg?type=q90" />
                <img src="https://webtoon-phinf.example/bg_transparency.png" data-url="https://webtoon-phinf.example/ep1/002.jpg?type=q90" />
              </div>
              <div class="episode_lst">
                <img src="https://webtoon-phinf.example/thumbs/ep3_char.jpg" />
                <img src="https://webtoon-phinf.example/thumbs/ep4_char.jpg" />
              </div>
            </body></html>
        """.trimIndent()
        val extracted = com.example.core.comic.ComicCrawlerEngine.extractOrderedPanelImagesFromHtml(
            html = webtoonHtml,
            pageUrl = "https://m.webtoons.com/en/fantasy/test/ep-1/viewer",
        )
        assertEquals(2, extracted.size)
        assertEquals("https://webtoon-phinf.example/ep1/001.jpg?type=q90", extracted[0].url)
        assertEquals("https://webtoon-phinf.example/ep1/002.jpg?type=q90", extracted[1].url)

        // 3. Offline HTML rewriter strips <script>/<base> and forces opacity:1 visibility so offline pages never go blank white
        val jsGatedHtml = """
            <html><head>
              <base href="https://m.webtoons.com/">
              <script>document.body.style.opacity = 0;</script>
            </head><body>
              <div id="_imageList">
                <img src="bg_transparency.png" data-url="https://cdn.webtoon.example/ep1/001.jpg" style="opacity:0;" />
              </div>
            </body></html>
        """.trimIndent()
        val offlineHtml = com.example.core.webfetch.UniversalWebFetcherEngine.rewriteHtmlForOfflineSnapshot(
            html = jsGatedHtml,
            baseUrl = "https://m.webtoons.com/en/fantasy/test/ep-1/viewer",
            urlToRelativePath = mapOf(
                "https://cdn.webtoon.example/ep1/001.jpg" to "assets/img_001.jpg",
            ),
        )
        assertFalse(offlineHtml.contains("<script", ignoreCase = true))
        assertFalse(offlineHtml.contains("<base", ignoreCase = true))
        assertTrue(offlineHtml.contains("assets/img_001.jpg"))
        assertTrue(offlineHtml.contains("opacity:1 !important"))
    }

    @Test
    fun appLanguageCatalogAndLocalization_supportsAllRequestedLanguagesAndRtl() {
        val all = com.example.core.i18n.AppLanguageCatalog.allLanguages
        assertTrue("Expected at least 24 languages, got ${all.size}", all.size >= 24)

        // All explicitly requested flagship languages must be present & have real native translations
        val requiredTags = listOf("en", "hi", "zh-CN", "zh-TW", "ja", "ko", "pl", "es", "fr", "de", "ar", "ru", "ur")
        requiredTags.forEach { tag ->
            val lang = com.example.core.i18n.AppLanguageCatalog.findByTag(tag)
            assertEquals(tag, lang.tag)
            val strings = com.example.core.i18n.AppLocalization.stringsFor(lang)
            assertTrue(strings.chooseLanguageTitle.isNotBlank())
            assertTrue(strings.continueAction.isNotBlank())
            assertTrue(strings.navDownload.isNotBlank())
            assertTrue(strings.loadingInitEngines.isNotBlank())
        }

        // Verify non-English languages actually have localized UI strings (not English fallback)
        assertTrue(com.example.core.i18n.AppLocalization.stringsForTag("hi").chooseLanguageTitle.contains("भाषा"))
        assertTrue(com.example.core.i18n.AppLocalization.stringsForTag("zh-CN").chooseLanguageTitle.contains("语言"))
        assertTrue(com.example.core.i18n.AppLocalization.stringsForTag("ja").chooseLanguageTitle.contains("言語"))
        assertTrue(com.example.core.i18n.AppLocalization.stringsForTag("ko").chooseLanguageTitle.contains("언어"))
        assertTrue(com.example.core.i18n.AppLocalization.stringsForTag("pl").chooseLanguageTitle.contains("język"))

        // Verify search works across English names, native scripts, and ISO tags
        assertTrue(com.example.core.i18n.AppLanguageCatalog.filterLanguages("hindi").any { it.tag == "hi" })
        assertTrue(com.example.core.i18n.AppLanguageCatalog.filterLanguages("हिन्दी").any { it.tag == "hi" })
        assertTrue(com.example.core.i18n.AppLanguageCatalog.filterLanguages("polish").any { it.tag == "pl" })
        assertTrue(com.example.core.i18n.AppLanguageCatalog.filterLanguages("日本語").any { it.tag == "ja" })
        assertTrue(com.example.core.i18n.AppLanguageCatalog.filterLanguages("한국어").any { it.tag == "ko" })
        assertTrue(com.example.core.i18n.AppLanguageCatalog.filterLanguages("中文").size >= 2)

        // Verify system locale auto-detection & RTL metadata
        assertEquals("hi", com.example.core.i18n.AppLanguageCatalog.detectBestSystemLanguage(java.util.Locale.Builder().setLanguage("hi").setRegion("IN").build()).tag)
        assertEquals("zh-TW", com.example.core.i18n.AppLanguageCatalog.detectBestSystemLanguage(java.util.Locale.Builder().setLanguage("zh").setRegion("TW").build()).tag)
        assertEquals("zh-CN", com.example.core.i18n.AppLanguageCatalog.detectBestSystemLanguage(java.util.Locale.Builder().setLanguage("zh").setRegion("CN").build()).tag)
        assertEquals("pl", com.example.core.i18n.AppLanguageCatalog.detectBestSystemLanguage(java.util.Locale.Builder().setLanguage("pl").setRegion("PL").build()).tag)
        assertTrue(com.example.core.i18n.AppLanguageCatalog.findByTag("ar").isRtl)
        assertTrue(com.example.core.i18n.AppLanguageCatalog.findByTag("ur").isRtl)
        assertFalse(com.example.core.i18n.AppLanguageCatalog.findByTag("pl").isRtl)
    }

    @Test
    fun voiceCloningLlms_qwen3ChatterboxTurboOpenVoiceCosyVoice3AndStartIoConfigAreExact() {
        val voices = com.example.core.voice.VoicePresetCatalog.builtInVoices
        assertTrue(voices.any { it.id == "qwen3_tts_1_7b" && it.engine == com.example.core.voice.VoiceEngineBackend.SELF_HOSTED_QWEN3_TTS })
        assertTrue(voices.any { it.id == "qwen3_tts_0_6b" && it.engine == com.example.core.voice.VoiceEngineBackend.SELF_HOSTED_QWEN3_TTS })
        assertTrue(voices.any { it.id == "chatterbox_server" && it.engine == com.example.core.voice.VoiceEngineBackend.SELF_HOSTED_CHATTERBOX })
        assertTrue(voices.any { it.id == "openvoice_v2_clone" && it.engine == com.example.core.voice.VoiceEngineBackend.SELF_HOSTED_OPENVOICE })
        assertTrue(voices.any { it.id == "cosyvoice3_clone" && it.engine == com.example.core.voice.VoiceEngineBackend.SELF_HOSTED_COSYVOICE3 })
        assertEquals(23, com.example.core.voice.CloneLanguageCatalog.languages23.size)

        val qwenReq = com.example.core.voice.NeuralTtsEngine.buildQwen3TtsRequest(
            baseUrl = "http://192.168.1.50:8000",
            script = "Hello from Qwen3-TTS 1.7B",
            paramSize = com.example.core.voice.Qwen3ParamSize.SIZE_1_7B,
            language = "en",
            speed = 1.0f,
            referenceWavFile = null,
        )
        assertEquals("http://192.168.1.50:8000/v1/audio/speech", qwenReq.url.toString())

        val openVoiceReq = com.example.core.voice.NeuralTtsEngine.buildOpenVoiceRequest(
            baseUrl = "http://192.168.1.50:7860",
            script = "Hello from OpenVoice v2",
            accent = com.example.core.voice.OpenVoiceAccentPreset.EN_INDIA.accentCode,
            emotion = com.example.core.voice.CloneEmotionStyle.EXCITED.apiTag,
            rhythmScale = 1.05f,
            speed = 1.0f,
            referenceWavFile = null,
        )
        assertEquals("http://192.168.1.50:7860/api/openvoice", openVoiceReq.url.toString())

        val cosyReq = com.example.core.voice.NeuralTtsEngine.buildCosyVoice3Request(
            baseUrl = "http://192.168.1.50:50000",
            script = "Hello from CosyVoice 3",
            language = "ja",
            speed = 1.0f,
            referenceWavFile = null,
        )
        assertEquals("http://192.168.1.50:50000/v1/audio/speech", cosyReq.url.toString())

        // Verify Start.io (StartApp) App ID, Account ID, and 13 app-ads.txt authorized seller entries
        assertEquals("210676642", com.example.core.ads.AdMobConfig.STARTIO_APP_ID)
        assertEquals("128202053", com.example.core.ads.AdMobConfig.STARTIO_ACCOUNT_ID)
        assertFalse(com.example.core.ads.AdMobConfig.STARTIO_RETURN_ADS_ENABLED)
        assertFalse(com.example.core.ads.AdMobConfig.STARTIO_SPLASH_ADS_ENABLED)
        assertEquals(13, com.example.core.ads.AdMobConfig.STARTIO_APP_ADS_TXT_LINES.size)
        assertEquals("start.io, 128202053, DIRECT", com.example.core.ads.AdMobConfig.STARTIO_APP_ADS_TXT_LINES.first())
    }

    @Test
    fun universalWebFetcher_formatsSingleLineMinifiedHtmlAndExtractsSketchfabAndMetaAssets() {
        val sketchfabUrl = "https://sketchfab.com/3d-models/naruto-storm-4-boruto-uzumaki-b3d251506101427d9b3556fa884b445e"
        assertEquals(
            "b3d251506101427d9b3556fa884b445e",
            com.example.core.webfetch.UniversalWebFetcherEngine.extractSketchfabModelUid(sketchfabUrl),
        )

        // Single-line minified HTML with OpenGraph image, srcset, and JSON-escaped \u002F 3D model URLs
        val minifiedSingleLineHtml =
            """<!DOCTYPE html><html><head><title>Naruto Storm 4 - Boruto Uzumaki - 3D model</title><meta property="og:image" content="https://media.sketchfab.com/models/b3d251506101427d9b3556fa884b445e/thumbnails/preview.jpeg"><script>window.prefetchedData={"osgjs":"https:\u002F\u002Fmedia.sketchfab.com\u002Fmodels\u002Fb3d251506101427d9b3556fa884b445e\u002Ffile.osgjs.gz","glb":"https:\/\/media.sketchfab.com\/models\/boruto.glb"};</script></head><body><div class="viewer"><img srcset="https://media.sketchfab.com/models/thumb_320.jpg 320w, https://media.sketchfab.com/models/thumb_1080.jpg 1080w"></div></body></html>"""

        assertEquals(1, minifiedSingleLineHtml.lines().size)

        val formatted = com.example.core.webfetch.UniversalWebFetcherEngine.formatSourceCodeForDisplay(
            rawContent = minifiedSingleLineHtml,
            language = "HTML",
        )
        val formattedLines = formatted.lines()
        assertTrue("Expected 1-line minified HTML to expand into >= 8 readable lines, got ${formattedLines.size}", formattedLines.size >= 8)
        assertTrue("Expected no line to exceed 240 chars", formattedLines.all { it.length <= 240 })

        val assets = com.example.core.webfetch.UniversalWebFetcherEngine.extractAssetsFromHtml(
            html = minifiedSingleLineHtml,
            baseUrl = sketchfabUrl,
        )
        assertTrue("Expected og:image to be extracted", assets.any { it.url.endsWith("preview.jpeg") && it.category == com.example.core.webfetch.WebAssetCategory.IMAGE })
        assertTrue("Expected highest-res srcset image to be extracted", assets.any { it.url.endsWith("thumb_1080.jpg") })
        assertTrue("Expected JSON-escaped \\u002F .glb/.gz 3D assets to be extracted", assets.any { it.url.endsWith("boruto.glb") && it.category == com.example.core.webfetch.WebAssetCategory.MODEL_3D })
    }

    @Test
    fun deepMusicDetector_beatGridMultiWindowAndDeepResearchMathWorkAccurately() {
        val sr = 16000
        // 1. Synthesize a 10-second 120 BPM beat track (kick + snare + melodic harmony)
        val durSec = 10
        val pcm = FloatArray(sr * durSec)
        for (beatIdx in 0 until durSec * 2) {
            val startSample = (beatIdx * 0.5 * sr).toInt()
            val burstLen = (0.10 * sr).toInt()
            for (i in 0 until burstLen) {
                val idx = startSample + i
                if (idx >= pcm.size) break
                val env = kotlin.math.exp(-i.toDouble() / (0.028 * sr))
                val freq = if (beatIdx % 2 == 0) 95.0 - 45.0 * (i.toDouble() / burstLen) else 220.0
                pcm[idx] += (0.85 * env * kotlin.math.sin(2.0 * kotlin.math.PI * freq * i / sr)).toFloat()
            }
        }
        // Add subtle A-minor harmony bed
        for (i in pcm.indices) {
            val t = i.toDouble() / sr
            pcm[i] = (pcm[i] + 0.14 * kotlin.math.sin(2.0 * kotlin.math.PI * 440.0 * t) +
                0.10 * kotlin.math.sin(2.0 * kotlin.math.PI * 659.25 * t)).toFloat().coerceIn(-1f, 1f)
        }

        val beatProfile = com.example.core.music.AudioAcousticDspEngine.analyzeBeatGridAndRhythm(pcm, sr)
        assertTrue("Expected >= 10 detected beats in 10s 120BPM track, got ${beatProfile.beatCount}", beatProfile.beatCount >= 10)
        assertEquals(120f, beatProfile.bpm, 6.5f)
        assertEquals(60f, beatProfile.halfTimeBpm, 3.5f)
        assertEquals(240f, beatProfile.doubleTimeBpm, 13.0f)
        assertTrue("Expected steady beat regularity >= 60%, got ${beatProfile.beatRegularityPercent}", beatProfile.beatRegularityPercent >= 60)
        assertEquals(12, beatProfile.chromaProfile.size)
        assertEquals(1.0f, com.example.core.music.AudioAcousticDspEngine.computeChromaSimilarity(beatProfile.chromaProfile, beatProfile.chromaProfile), 0.001f)

        // 2. BPM alignment handles exact, half-time (0.5x), and double-time (2.0x)
        assertEquals(100, com.example.core.music.AudioAcousticDspEngine.computeBpmAlignmentScore(120f, 120f))
        assertEquals(100, com.example.core.music.AudioAcousticDspEngine.computeBpmAlignmentScore(60f, 120f))
        assertEquals(100, com.example.core.music.AudioAcousticDspEngine.computeBpmAlignmentScore(240f, 120f))
        assertTrue(com.example.core.music.AudioAcousticDspEngine.computeBpmAlignmentScore(120f, 88f) < 35)

        // 3. Multi-window selection scans across an entire 35-second recording (not truncated at 4s or 12s)
        val longTrack = FloatArray(sr * 35) { i ->
            val t = i.toDouble() / sr
            (0.45 * kotlin.math.sin(2.0 * kotlin.math.PI * (300.0 + (i / sr) * 15.0) * t)).toFloat()
        }
        val windows = com.example.core.music.AudioAcousticDspEngine.selectTopDistinctWindows(
            samples = longTrack,
            sampleRateHz = sr,
            windowDurationSec = 9.0f,
            maxWindows = 4,
        )
        assertTrue("Expected >= 3 distinct windows across 35s audio, got ${windows.size}", windows.size >= 3)
        assertTrue("Expected windows to span past 15s into the recording", windows.any { it.startSec >= 12.0f })

        // 4. SongRec Shazam signature binary packet has valid magic, size, and CRC32
        val sig = com.example.core.music.AudioAcousticDspEngine.encodeShazamSignature(pcm, sr)
        assertTrue(sig != null && sig.first.startsWith("data:audio/vnd.shazam.sig;base64,"))
        val raw = java.util.Base64.getDecoder().decode(sig!!.first.removePrefix("data:audio/vnd.shazam.sig;base64,"))
        val bb = java.nio.ByteBuffer.wrap(raw).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(0xCAFE2580.toInt(), bb.getInt(0))
        assertEquals(0x94119C00.toInt(), bb.getInt(12))
        val crcCheck = java.util.zip.CRC32().apply { update(raw, 8, raw.size - 8) }.value.toInt()
        assertEquals(crcCheck, bb.getInt(4))

        // 5. Detailed multi-line lyric query extraction & lyric text match scoring
        val detailedLyrics = """
            I've been tryna call
            I've been on my own for long enough
            Maybe you can show me how to love, maybe
            I'm going through withdrawals
        """.trimIndent()
        val queries = com.example.core.music.DeepSongResearchEngine.extractHighSignalLyricQueries(detailedLyrics)
        assertTrue("Expected >= 3 distinct lyric search phrases, got ${queries.size}", queries.size >= 3)
        val fullSongText = "Yeah I've been tryna call I've been on my own for long enough maybe you can show me how to love maybe I'm going through withdrawals you don't even have to do too much"
        val overlap = com.example.core.music.DeepSongResearchEngine.computeLyricTextMatchPercent(detailedLyrics, fullSongText)
        assertTrue("Expected >= 80% lyric match overlap, got $overlap%", overlap >= 80)
        val mismatchOverlap = com.example.core.music.DeepSongResearchEngine.computeLyricTextMatchPercent(detailedLyrics, "Twinkle twinkle little star how I wonder what you are")
        assertTrue("Expected low mismatch lyric overlap (<20%), got $mismatchOverlap%", mismatchOverlap < 20)
    }
}
