package com.example

import com.example.core.assistant.AssistantActionType
import com.example.core.assistant.AssistantNote
import com.example.core.assistant.IndexedLocalDocument
import com.example.core.assistant.LocalAssistantEngine
import com.example.core.gallerymemory.GalleryOcrMemoryEngine
import com.example.core.gallerymemory.IndexedImageMemory
import com.example.core.gallerymemory.MemoryCollection
import com.example.core.notifications.CapturedNotification
import com.example.core.notifications.NotificationGroupMode
import com.example.core.notifications.NotificationInboxStore
import com.example.core.notifications.NotificationRule
import com.example.core.notifications.NotificationRuleAction
import com.example.core.pdfstudio.PdfStudioEngine
import com.example.core.storage.ScannedFileEntry
import com.example.core.storage.StorageCategory
import com.example.core.storage.StorageForensicsEngine
import com.example.core.storage.StorageVolumeStats
import com.example.core.vault.VaultCategory
import com.example.core.vault.VaultCryptoEngine
import com.example.core.vault.VaultRecord
import com.example.core.workspace.BulkRenameCaseMode
import com.example.core.workspace.BulkRenameRule
import com.example.core.workspace.FileWorkspaceEngine
import com.example.core.workspace.WorkspaceCategory
import com.example.core.workspace.WorkspaceFileItem
import com.example.core.workspace.WorkspaceSortOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import javax.crypto.AEADBadTagException

class ProLabSuiteUnitTests {

    // === Feature 1: Local Personal Assistant ===
    @Test
    fun localAssistant_mathUnitsSummarizerSearchAndApprovalAction() {
        val math = LocalAssistantEngine.evaluateMathOrUnit("(2400 * 0.15) + sqrt(144)")
        assertNotNull(math)
        assertEquals(372.0, math!!.numericValue, 1e-6)

        val pct = LocalAssistantEngine.evaluateMathOrUnit("20% of 450")
        assertNotNull(pct)
        assertEquals(90.0, pct!!.numericValue, 1e-6)

        val temp = LocalAssistantEngine.evaluateMathOrUnit("100 c to f")
        assertNotNull(temp)
        assertEquals(212.0, temp!!.numericValue, 1e-6)

        val dist = LocalAssistantEngine.evaluateMathOrUnit("10 km to mi")
        assertNotNull(dist)
        assertEquals(6.213711, dist!!.numericValue, 1e-3)

        val doc = IndexedLocalDocument(
            displayName = "q4_budget.txt",
            uriString = "content://local/q4",
            mimeType = "text/plain",
            sizeBytes = 640,
            extractedText = "Q4 hardware budget approved at $14,500 for server upgrades. " +
                "Storage migration completed ahead of schedule with zero downtime. " +
                "All engineering laptops must renew warranty coverage before December 20. " +
                "Offline backups are encrypted with AES-256-GCM every Friday night.",
            wordCount = 44,
        )
        val summary = LocalAssistantEngine.summarizeDocument(doc.displayName, doc.extractedText, maxBullets = 2)
        assertEquals(2, summary.bulletPoints.size)
        assertTrue(summary.keywords.isNotEmpty())

        val hits = LocalAssistantEngine.searchDocumentsAndNotes("warranty encrypted", listOf(doc), emptyList())
        assertEquals(1, hits.size)
        assertEquals("q4_budget.txt", hits.first().sourceTitle)

        // Action proposal requires user approval
        val proposal = LocalAssistantEngine.processDeterministicCommand(
            prompt = "Create note: Pay internet invoice $59 before Friday",
            documents = listOf(doc),
            notes = emptyList(),
        )
        assertNotNull(proposal.proposedAction)
        assertEquals(AssistantActionType.CREATE_NOTE, proposal.proposedAction!!.type)
        assertTrue("Finance" in proposal.proposedAction!!.payloadTags)

        // SSRF / Cloud-leak guard for local LLM endpoint
        assertTrue(LocalAssistantEngine.isAllowedLocalEndpoint("http://127.0.0.1:11434"))
        assertTrue(LocalAssistantEngine.isAllowedLocalEndpoint("http://192.168.1.50:8080"))
        assertFalse(LocalAssistantEngine.isAllowedLocalEndpoint("https://api.openai.com/v1"))
    }

    // === Feature 2: Screenshot & Gallery Visual Memory (OCR) ===
    @Test
    fun galleryMemory_classifiesReceiptsAddressesMessagesAndFuzzySearches() {
        val receiptText = """
            SUPERMART GROCERY RECEIPT
            Order #ORD-984512
            420 Market Street, Suite 4B
            Date: 2026-11-28
            Subtotal: $42.10
            Tax: $3.40
            Total Paid: $45.50
        """.trimIndent()

        val (cols, entities) = GalleryOcrMemoryEngine.classifyAndExtract(receiptText)
        assertTrue(MemoryCollection.RECEIPTS in cols)
        assertTrue(MemoryCollection.ADDRESSES in cols)
        assertTrue(MemoryCollection.DATES in cols)
        assertTrue(entities.amounts.any { it.contains("45.50") })
        assertTrue(entities.dates.contains("2026-11-28"))
        assertTrue(entities.codes.any { it.contains("ORD-984512") })

        val mem = IndexedImageMemory(
            uriString = "content://media/1",
            displayName = "Screenshot_Supermart.png",
            folderName = "Screenshots",
            sizeBytes = 120_000,
            capturedAtMs = 1_700_000_000_000L,
            extractedText = receiptText,
            collections = cols,
            entities = entities,
        )
        // Exact search
        val exactHits = GalleryOcrMemoryEngine.searchMemory(listOf(mem), "Supermart 45.50", MemoryCollection.RECEIPTS)
        assertEquals(1, exactHits.size)
        // Fuzzy typo-tolerant search ("groceri" -> "grocery")
        val fuzzyHits = GalleryOcrMemoryEngine.searchMemory(listOf(mem), "groceri", MemoryCollection.ALL)
        assertEquals(1, fuzzyHits.size)
    }

    // === Feature 3: Intelligent Notification Inbox ===
    @Test
    fun notificationInbox_appliesCustomRulesGroupsByPersonAndTracksIgnored() {
        val rule = NotificationRule(
            name = "VIP Bank Alerts",
            matchApp = "Bank",
            matchKeyword = "OTP",
            action = NotificationRuleAction.AUTO_SAVE,
            customTag = "Security",
        )
        val raw = CapturedNotification(
            packageName = "com.mybank.app",
            appLabel = "MyBank",
            senderName = "Security Desk",
            title = "One-Time OTP",
            text = "Your OTP code is 492811",
            wasIgnored = true,
        )
        val processed = NotificationInboxStore.applyRules(raw, listOf(rule))
        assertTrue(processed.saved)
        assertTrue("Security" in processed.tags)

        val msg2 = CapturedNotification(
            packageName = "com.chat.app",
            appLabel = "Signal",
            senderName = "Alex",
            title = "Alex",
            text = "Let's meet at 5pm",
        )
        val byPerson = NotificationInboxStore.filterAndGroup(listOf(processed, msg2), "", NotificationGroupMode.BY_PERSON)
        assertEquals(2, byPerson.size)

        val savedOnly = NotificationInboxStore.filterAndGroup(listOf(processed, msg2), "492811", NotificationGroupMode.SAVED)
        assertEquals(1, savedOnly.size)
        assertEquals(1, savedOnly.first().items.size)
    }

    // === Feature 4: Forensic Storage Investigator ===
    @Test
    fun storageForensics_findsExactSha256DuplicatesLargeAndOldFiles() {
        val payloadA = "IDENTICAL_VIDEO_BYTES_123456".toByteArray()
        val payloadB = "DIFFERENT_CONTENT_BYTES_9999".toByteArray()
        val now = 2_000_000_000_000L
        val oldTime = now - 120L * 86_400_000L

        val f1 = ScannedFileEntry(
            name = "clip_orig.mp4",
            pathOrUri = "/a/1",
            isSafUri = false,
            folderLabel = "Downloads",
            sizeBytes = payloadA.size.toLong(),
            lastModifiedMs = now,
            category = StorageCategory.VIDEO,
        )
        val f2 = ScannedFileEntry(
            name = "clip_copy.mp4",
            pathOrUri = "/b/2",
            isSafUri = false,
            folderLabel = "Downloads",
            sizeBytes = payloadA.size.toLong(),
            lastModifiedMs = oldTime,
            category = StorageCategory.VIDEO,
        )
        val f3 = ScannedFileEntry(
            name = "other.mp4",
            pathOrUri = "/c/3",
            isSafUri = false,
            folderLabel = "Downloads",
            sizeBytes = payloadB.size.toLong(),
            lastModifiedMs = now,
            category = StorageCategory.VIDEO,
        )

        val dupes = StorageForensicsEngine.findExactDuplicates(listOf(f1, f2, f3)) { entry ->
            when (entry.pathOrUri) {
                "/a/1", "/b/2" -> ByteArrayInputStream(payloadA)
                else -> ByteArrayInputStream(payloadB)
            }
        }
        assertEquals(1, dupes.size)
        assertEquals(2, dupes.first().files.size)
        assertEquals(payloadA.size.toLong(), dupes.first().reclaimableBytes)

        val report = StorageForensicsEngine.buildReport(
            volume = StorageVolumeStats(totalBytes = 1000L, availableBytes = 400L, usedBytes = 600L),
            entries = listOf(f1, f2, f3),
            duplicates = dupes,
            largeThresholdBytes = 20L,
            unusedCutoffMs = now - 60L * 86_400_000L,
        )
        assertEquals(3, report.largeFiles.size)
        assertEquals(1, report.oldUnusedFiles.size)
        assertEquals("clip_copy.mp4", report.oldUnusedFiles.first().name)
    }

    // === Feature 5: Offline Document & PDF Studio ===
    @Test
    fun pdfStudio_parsesPageRangesAccurately() {
        assertEquals(listOf(0, 1, 2, 4, 6, 7), PdfStudioEngine.parsePageRanges("1-3, 5, 7-8", totalPages = 10))
        assertEquals(listOf(2, 1, 0), PdfStudioEngine.parsePageRanges("3-1", totalPages = 5))
        assertEquals(listOf(0, 1, 2), PdfStudioEngine.parsePageRanges("", totalPages = 3))
    }

    // === Feature 6: Encrypted Personal Vault (AES-256-GCM + PBKDF2) ===
    @Test
    fun personalVault_aes256GcmRoundTripTamperRejectionAndSearch() {
        val salt = VaultCryptoEngine.generateSalt()
        val key = VaultCryptoEngine.deriveAesKey("MyStrongPass#2026".toCharArray(), salt)
        val wrongKey = VaultCryptoEngine.deriveAesKey("WrongPass!".toCharArray(), salt)

        val verifier = VaultCryptoEngine.computeKeyVerifier(key, salt)
        assertTrue(VaultCryptoEngine.verifyKey(key, salt, verifier))
        assertFalse(VaultCryptoEngine.verifyKey(wrongKey, salt, verifier))

        val secretMsg = "Passport #X991827 — Warranty 2028-05-01".toByteArray(Charsets.UTF_8)
        val encrypted = VaultCryptoEngine.encryptBytes(secretMsg, key)
        val decrypted = VaultCryptoEngine.decryptBytes(encrypted, key)
        assertEquals(String(secretMsg, Charsets.UTF_8), String(decrypted, Charsets.UTF_8))

        // Tamper one byte in ciphertext -> must fail GCM authentication tag check!
        val tampered = encrypted.copyOf()
        tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0xFF).toByte()
        var tamperCaught = false
        try {
            VaultCryptoEngine.decryptBytes(tampered, key)
        } catch (_: AEADBadTagException) {
            tamperCaught = true
        }
        assertTrue("Tampered GCM ciphertext must throw AEADBadTagException", tamperCaught)

        // Password generator & entropy evaluator
        val generated = VaultCryptoEngine.generateStrongPassword(20)
        assertEquals(20, generated.length)
        assertTrue(VaultCryptoEngine.evaluatePasswordStrength(generated).entropyBits >= 80.0)

        // Offline search
        val records = listOf(
            VaultRecord(category = VaultCategory.WARRANTY, title = "MacBook Pro Care", referenceNumber = "SN-991", expiryDateIso = "2028-09-01"),
            VaultRecord(category = VaultCategory.PASSWORD, title = "Proton Mail", subtitleOrAccount = "me@proton.me"),
        )
        assertEquals(1, VaultCryptoEngine.searchRecords(records, "SN-991", VaultCategory.ALL).size)
        assertEquals(1, VaultCryptoEngine.searchRecords(records, "", VaultCategory.PASSWORD).size)
    }

    // === Feature 7: Intelligent File Workspace ===
    @Test
    fun fileWorkspace_categorizesFiltersBulkRenamesAndDetectsDuplicates() {
        assertEquals(WorkspaceCategory.APKS, FileWorkspaceEngine.classifyCategory("Clipper-v2.apk", "Downloads"))
        assertEquals(WorkspaceCategory.PDFS, FileWorkspaceEngine.classifyCategory("invoice.pdf", "Documents"))
        assertEquals(WorkspaceCategory.ARCHIVES, FileWorkspaceEngine.classifyCategory("backup.zip", "Downloads"))

        val f1 = WorkspaceFileItem(
            name = "My Report Final.pdf",
            extension = "pdf",
            pathOrUri = "/1",
            isSafUri = false,
            folderName = "Downloads",
            sizeBytes = 5000,
            lastModifiedMs = 1000,
            mimeType = "application/pdf",
            category = WorkspaceCategory.PDFS,
        )
        val f2 = WorkspaceFileItem(
            name = "My Report Copy.pdf",
            extension = "pdf",
            pathOrUri = "/2",
            isSafUri = false,
            folderName = "Downloads",
            sizeBytes = 5000,
            lastModifiedMs = 2000,
            mimeType = "application/pdf",
            category = WorkspaceCategory.PDFS,
        )

        val tagged = FileWorkspaceEngine.markExactDuplicates(listOf(f1, f2)) {
            ByteArrayInputStream("SAME_PDF_BYTES".toByteArray())
        }
        assertTrue(tagged.all { it.isDuplicate })

        val filtered = FileWorkspaceEngine.filterAndSort(
            items = tagged,
            query = "report",
            category = WorkspaceCategory.DUPLICATES,
            minSizeBytes = 1000,
            sortOrder = WorkspaceSortOrder.NEWEST,
        )
        assertEquals(2, filtered.size)
        assertEquals("My Report Copy.pdf", filtered.first().name)

        // Bulk rename preview with prefix, find/replace, snake_case, sequential numbering & path traversal sanitization
        val previews = FileWorkspaceEngine.previewBulkRename(
            targets = listOf(f1, f2),
            rule = BulkRenameRule(
                prefix = "2026_",
                findText = "My ",
                replaceText = "",
                addSequentialNumbers = true,
                startNumber = 1,
                caseMode = BulkRenameCaseMode.SNAKE_CASE,
            ),
        )
        assertEquals("2026_report_final_001.pdf", previews[0].newName)
        assertEquals("2026_report_copy_002.pdf", previews[1].newName)
    }

    // === Feature 2B: Gallery OCR OTP Extraction & Digest Report ===
    @Test
    fun galleryMemory_extractsOtpCodesAndBuildsOcrDigestReport() {
        val text = """
            Bank Security Alert
            Your one-time verification code is 849201.
            Do not share this OTP with anyone.
            Promo code: SAVE-25NOW
        """.trimIndent()

        val (cols, entities) = GalleryOcrMemoryEngine.classifyAndExtract(text)
        assertTrue(MemoryCollection.CODES_LINKS in cols)
        assertTrue("Expected OTP 849201 in ${entities.codes}", entities.codes.contains("849201"))
        assertTrue("Expected promo SAVE-25NOW in ${entities.codes}", entities.codes.contains("SAVE-25NOW"))

        val mem = IndexedImageMemory(
            uriString = "content://media/external/images/media/42",
            displayName = "Screenshot_OTP.png",
            folderName = "Screenshots",
            sizeBytes = 64_000,
            capturedAtMs = 1_700_000_000_000L,
            extractedText = text,
            collections = cols,
            entities = entities,
        )
        val digest = GalleryOcrMemoryEngine.buildOcrDigestReport(listOf(mem))
        assertTrue(digest.contains("Screenshot_OTP.png"))
        assertTrue(digest.contains("849201"))
        assertTrue(digest.contains("Screenshots"))
    }

    // === Feature 4B: Perceptual dHash Similar Photo Clustering & APK/Junk Detection ===
    @Test
    fun storageForensics_clustersSimilarPhotosByDHashAndDetectsApksAndJunk() {
        val baseHash = 0x2AC5_3F0A_A3C9_6C35L
        val nearHash1 = baseHash xor 0b11L // Hamming distance 2
        val nearHash2 = baseHash xor 0b10100L // Hamming distance 2
        val distantHash = baseHash.inv() // Hamming distance 64

        val highRes = ScannedFileEntry(
            name = "IMG_001_HDR.jpg",
            pathOrUri = "content://media/1",
            isSafUri = false,
            isMediaStoreUri = true,
            folderLabel = "DCIM/Camera",
            sizeBytes = 4_200_000L,
            lastModifiedMs = 1_700_000_000_000L,
            category = StorageCategory.IMAGE,
            widthPx = 4000,
            heightPx = 3000,
            dHash = baseHash,
        )
        val burstCopy = ScannedFileEntry(
            name = "IMG_002_BURST.jpg",
            pathOrUri = "content://media/2",
            isSafUri = false,
            isMediaStoreUri = true,
            folderLabel = "DCIM/Camera",
            sizeBytes = 2_800_000L,
            lastModifiedMs = 1_700_000_001_000L,
            category = StorageCategory.IMAGE,
            widthPx = 2000,
            heightPx = 1500,
            dHash = nearHash1,
        )
        val editedCopy = ScannedFileEntry(
            name = "IMG_003_WA.jpg",
            pathOrUri = "content://media/3",
            isSafUri = false,
            isMediaStoreUri = true,
            folderLabel = "WhatsApp Images",
            sizeBytes = 600_000L,
            lastModifiedMs = 1_700_000_002_000L,
            category = StorageCategory.IMAGE,
            widthPx = 1280,
            heightPx = 960,
            dHash = nearHash2,
        )
        val unrelated = ScannedFileEntry(
            name = "IMG_OTHER.jpg",
            pathOrUri = "content://media/4",
            isSafUri = false,
            isMediaStoreUri = true,
            folderLabel = "DCIM/Camera",
            sizeBytes = 3_000_000L,
            lastModifiedMs = 1_700_000_003_000L,
            category = StorageCategory.IMAGE,
            widthPx = 4000,
            heightPx = 3000,
            dHash = distantHash,
        )
        val oldApk = ScannedFileEntry(
            name = "old_installer_v1.apk",
            pathOrUri = "/storage/emulated/0/Download/old_installer_v1.apk",
            isSafUri = false,
            folderLabel = "Download",
            sizeBytes = 42_000_000L,
            lastModifiedMs = 1_700_000_000_000L,
            category = StorageCategory.APK,
        )
        val zeroByteTmp = ScannedFileEntry(
            name = "partial.tmp",
            pathOrUri = "/storage/emulated/0/Download/partial.tmp",
            isSafUri = false,
            folderLabel = "Download",
            sizeBytes = 0L,
            lastModifiedMs = 1_700_000_000_000L,
            category = StorageCategory.OTHER,
        )

        val groups = StorageForensicsEngine.findSimilarPhotoGroups(
            photoEntries = listOf(burstCopy, editedCopy, highRes, unrelated),
            maxHammingDistance = 8,
            dHashProvider = { it.dHash },
        )
        assertEquals(1, groups.size)
        assertEquals(3, groups.first().files.size)
        // Highest resolution photo must be kept first ("Keep Best")
        assertEquals("IMG_001_HDR.jpg", groups.first().files.first().name)
        assertEquals(2_800_000L + 600_000L, groups.first().reclaimableBytes)

        val report = StorageForensicsEngine.buildReport(
            volume = StorageVolumeStats(totalBytes = 100_000_000L, availableBytes = 40_000_000L, usedBytes = 60_000_000L),
            entries = listOf(highRes, burstCopy, editedCopy, unrelated, oldApk, zeroByteTmp),
            duplicates = emptyList(),
            largeThresholdBytes = 10_000_000L,
            unusedCutoffMs = 1_600_000_000_000L,
            similarPhotoGroups = groups,
        )
        assertEquals(1, report.similarPhotoGroups.size)
        assertEquals(2, report.apkAndJunkFiles.size)
        assertTrue(report.apkAndJunkFiles.any { it.name == "old_installer_v1.apk" })
        assertTrue(report.apkAndJunkFiles.any { it.name == "partial.tmp" })
    }

    // === Feature 8: Voice-Synced Captions (VAD + Acoustic Forced Aligner + Offset Nudge) ===
    @Test
    fun captionsVoiceSync_detectsSpeechBurstsSkipsSilenceAndShiftsAccurately() {
        val sr = 16_000
        // 5 seconds: 0-1s silence, 1-2.5s voiced tone (440 Hz), 2.5-3.5s silence, 3.5-4.8s voiced tone
        val pcm = FloatArray(sr * 5) { i ->
            val tSec = i.toDouble() / sr
            val voiced = (tSec in 1.0..2.5) || (tSec in 3.5..4.8)
            if (voiced) (0.45 * kotlin.math.sin(2.0 * Math.PI * 440.0 * tSec)).toFloat() else 0.0005f
        }
        val regions = com.example.core.captions.VideoSpeechSyncEngine.detectSpeechRegions(pcm, sr)
        assertTrue("Expected at least 2 distinct speech bursts, got ${regions.size}", regions.size >= 2)
        // First speech burst should start near 1000ms (skipping silent intro)
        assertTrue("First speech region should skip silent intro (start=${regions.first().startMs})", regions.first().startMs >= 700L)

        val cues = com.example.core.captions.VideoSpeechSyncEngine.alignScriptToSpeechRegions(
            script = "Hello world welcome to Clipper synced video captions",
            speechRegions = regions,
            totalDurationMs = 5000L,
            wordsPerCue = 4,
        )
        assertTrue(cues.size >= 2)
        assertTrue("First caption should start when voice starts, not at 0ms", cues.first().startMs >= 700L)

        val nudged = com.example.core.captions.VideoSpeechSyncEngine.shiftCues(cues, +150L)
        assertEquals(cues.first().startMs + 150L, nudged.first().startMs)
    }

    // === Feature 9: BEN3 Temporal Video Background Remover ===
    @Test
    fun videoBgRemover_temporalAlphaSmoothsStaticPixelsAndPreventsMotionGhosting() {
        val prevAlpha = byteArrayOf(200.toByte(), 200.toByte())
        val currAlpha = byteArrayOf(100.toByte(), 100.toByte())
        // Pixel 0 is static (luma unchanged = 120 -> 120); Pixel 1 moved rapidly (luma 20 -> 240)
        val prevLuma = byteArrayOf(120.toByte(), 20.toByte())
        val currLuma = byteArrayOf(120.toByte(), 240.toByte())

        val blended = com.example.core.videobg.VideoBackgroundRemoverEngine.blendTemporalAlpha(
            currentAlpha = currAlpha,
            previousAlpha = prevAlpha,
            currentLuma = currLuma,
            previousLuma = prevLuma,
            smoothingStrength = 0.6f,
        )
        val staticPx = blended[0].toInt() and 0xFF
        val movingPx = blended[1].toInt() and 0xFF
        // Static pixel strongly smoothed toward prevAlpha (200): 0.6*200 + 0.4*100 = 160
        assertTrue("Static pixel should be temporally smoothed ($staticPx)", staticPx in 150..170)
        // Fast-moving pixel should hug currentAlpha (100) to avoid ghosting
        assertTrue("Moving pixel should avoid ghosting ($movingPx)", movingPx <= 112)

        val cli = com.example.core.videobg.VideoBackgroundRemoverEngine.buildCliCommand("clip.mp4", transparentMov = true)
        assertTrue(cli.contains("backgroundremover"))
        val ben3Py = com.example.core.videobg.VideoBackgroundRemoverEngine.buildBen3PythonScript("clip.mp4")
        assertTrue(ben3Py.contains("BEN"))
    }

    // === Feature 10: Demucs 4-Stem & DeepFilterNet Voice Denoiser ===
    @Test
    fun audioStemDenoise_separatesFourWavStemsAndReducesBackgroundNoise() {
        val sr = 16_000
        val n = sr * 2 // 2 seconds
        val left = FloatArray(n)
        val right = FloatArray(n)
        val rng = java.util.Random(42L)
        for (i in 0 until n) {
            val t = i.toDouble() / sr
            val bass = 0.35 * kotlin.math.sin(2.0 * Math.PI * 80.0 * t)
            val vocal = 0.40 * kotlin.math.sin(2.0 * Math.PI * 520.0 * t)
            val widePad = 0.20 * kotlin.math.sin(2.0 * Math.PI * 1400.0 * t)
            left[i] = (bass + vocal + widePad).toFloat().coerceIn(-0.95f, 0.95f)
            right[i] = (bass + vocal - widePad).toFloat().coerceIn(-0.95f, 0.95f)
        }
        val tmpDir = kotlin.io.path.createTempDirectory("demucs_test").toFile()
        try {
            val stems = com.example.core.audio.AudioStemDenoiseEngine.separateIntoFourStems(
                audio = com.example.core.audio.DecodedStereoAudio(left, right, sr, 2000L),
                outDir = tmpDir,
            )
            assertEquals(4, stems.size)
            assertTrue(stems.all { it.wavFile.exists() && it.wavFile.length() > 44L })

            // DeepFilterNet STFT denoiser: 1s stationary noise + 1s voice tone + noise
            val noisyVoice = FloatArray(n) { i ->
                val t = i.toDouble() / sr
                val noise = (rng.nextGaussian() * 0.08).toFloat()
                val voice = if (t >= 1.0) (0.55 * kotlin.math.sin(2.0 * Math.PI * 350.0 * t)).toFloat() else 0f
                (voice + noise).coerceIn(-0.95f, 0.95f)
            }
            val cleanedFile = java.io.File(tmpDir, "cleaned.wav")
            val denoiseRes = com.example.core.audio.AudioStemDenoiseEngine.denoiseVoicePcm(
                mono = noisyVoice,
                sampleRate = sr,
                strength = 0.85f,
                outFile = cleanedFile,
            )
            assertTrue(cleanedFile.exists() && cleanedFile.length() > 44L)
            assertTrue("Expected positive dB noise reduction, got ${denoiseRes.noiseReductionDb}", denoiseRes.noiseReductionDb > 1.0f)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    // === Feature 11: JSON Lab Structural Tape Scanner Benchmark (pure Kotlin, JVM-safe) ===
    @Test
    fun jsonLab_structuralTapeBenchmarkCountsTokensDepthAndMinifies() {
        val sample = """{ "name": "Clipper", "items": [ { "id": 1 }, { "id": 2 } ] }"""
        val bench = com.example.core.jsonlab.JsonLabEngine.benchmarkFastParse(sample)
        assertTrue(bench.structuralTokens > 10)
        assertTrue(bench.maxDepth >= 3)
        assertTrue(bench.minifiedSize < bench.byteSize)
    }

    // === Feature 12: Next-Gen Stealth Scraping (Scrapling + Camoufox + Crawlee) & Firecrawl ===
    @Test
    fun stealthScrapeAndFirecrawl_selfHealsDomGeneratesCamoufoxJsRotatesProxiesAndExtractsMarkdown() {
        val v1Html = """<html><body><main><div class="box"><span class="price-old" data-unit="usd">$29.00 Pro Plan</span></div></main></body></html>"""
        val v2Html = """<html><body><main><section class="v2-wrap"><span class="x99-renamed" data-unit="usd">$29.00 Pro Plan</span></section></main></body></html>"""

        val fp = com.example.core.bypass.StealthScrapeEngines.captureElementFingerprint(v1Html, ".price-old")
        assertNotNull(fp)
        val healed = com.example.core.bypass.StealthScrapeEngines.findAdaptiveElement(v2Html, fp!!)
        assertNotNull(healed)
        assertFalse(healed!!.matchedDirectly)
        assertTrue("Expected self-healed similarity >= 0.5, got ${healed.similarityScore}", healed.similarityScore >= 0.5f)
        assertEquals("$29.00 Pro Plan", healed.extractedText)

        val camouJs = com.example.core.bypass.StealthScrapeEngines.buildCamoufoxStealthJs()
        assertTrue(camouJs.contains("webdriver") && camouJs.contains("WebGLRenderingContext"))

        val proxies = com.example.core.bypass.StealthScrapeEngines.parseProxyRotatorList("10.0.0.1:8080\n10.0.0.2:8080")
        assertEquals("10.0.0.1:8080", com.example.core.bypass.StealthScrapeEngines.selectProxyForIndex(proxies, 0))
        assertEquals("10.0.0.2:8080", com.example.core.bypass.StealthScrapeEngines.selectProxyForIndex(proxies, 1))
        assertEquals("10.0.0.1:8080", com.example.core.bypass.StealthScrapeEngines.selectProxyForIndex(proxies, 2))

        val mdRes = com.example.core.workflow.TemporalFirecrawlEngine.htmlToMarkdown(
            html = "<html><head><title>Clipper Docs</title></head><body><nav>Skip Nav</nav><main><h1>Welcome</h1><p>Open-source media studio.</p><a href=\"https://example.com/guide\">Guide</a></main></body></html>",
            baseUrl = "https://example.com",
        )
        assertTrue(mdRes.markdown.contains("# Clipper Docs"))
        assertTrue(mdRes.markdown.contains("Open-source media studio."))
        assertFalse(mdRes.markdown.contains("Skip Nav"))
        assertTrue(mdRes.links.contains("https://example.com/guide"))
    }

    // === Feature 13: Multi-Lock Vault (PIN / Pattern / Streaming AES-256-GCM) ===
    @Test
    fun vault_patternMidpointsValidationAndStreamingAesGcmRoundTrip() {
        // 3x3 Pattern intermediate dot auto-snap math
        assertEquals(1, VaultCryptoEngine.intermediatePatternDot(0, 2))
        assertEquals(4, VaultCryptoEngine.intermediatePatternDot(0, 8))
        assertEquals(4, VaultCryptoEngine.intermediatePatternDot(2, 6))
        assertEquals(null, VaultCryptoEngine.intermediatePatternDot(0, 5))

        val patSecret = VaultCryptoEngine.encodePatternSecret(listOf(0, 1, 2, 5, 8))
        assertEquals("PAT:0-1-2-5-8", patSecret)
        assertEquals(null, VaultCryptoEngine.validateCredentialForFormat(patSecret, com.example.core.vault.VaultLockFormat.PATTERN_3X3))
        assertEquals(null, VaultCryptoEngine.validateCredentialForFormat("482910", com.example.core.vault.VaultLockFormat.PIN_NUMERIC))
        assertNotNull(VaultCryptoEngine.validateCredentialForFormat("12", com.example.core.vault.VaultLockFormat.PIN_NUMERIC))
        assertNotNull(VaultCryptoEngine.validateCredentialForFormat("abcd", com.example.core.vault.VaultLockFormat.PIN_NUMERIC))

        // Chunked AES-256-GCM streaming round-trip (> 2 chunks = 140 KB) + tamper rejection
        val salt = VaultCryptoEngine.generateSalt()
        val key = VaultCryptoEngine.deriveAesKey("482910".toCharArray(), salt)
        val wrongKey = VaultCryptoEngine.deriveAesKey("999999".toCharArray(), salt)
        val original = ByteArray(140_000) { ((it * 31) and 0xFF).toByte() }
        val tmpBlob = java.io.File.createTempFile("vault_stream_test", ".blob")
        try {
            tmpBlob.outputStream().use { out ->
                val written = VaultCryptoEngine.encryptStream(ByteArrayInputStream(original), out, key)
                assertEquals(original.size.toLong(), written)
            }
            val restored = java.io.ByteArrayOutputStream()
            VaultCryptoEngine.decryptBlobFileToStream(tmpBlob, restored, key)
            assertTrue("Streaming AES-256-GCM decrypted payload must match byte-for-byte", original.contentEquals(restored.toByteArray()))

            // Wrong key MUST fail mathematically with AEADBadTagException
            var wrongKeyBlocked = false
            try {
                VaultCryptoEngine.decryptBlobFileToStream(tmpBlob, java.io.ByteArrayOutputStream(), wrongKey)
            } catch (_: AEADBadTagException) {
                wrongKeyBlocked = true
            }
            assertTrue("Wrong vault key must fail GCM tag verification", wrongKeyBlocked)
        } finally {
            tmpBlob.delete()
        }
    }

    // === Feature 14: Real ISO QR & Barcode Generator / Scanner Engine (ZXing Core) ===
    @Test
    fun scannerStudio_realQrAndBarcodesEncodeDecodeRoundTripAndCheckDigits() {
        // EAN-13 & UPC-A exact check-digit math
        assertEquals("4006381333931", com.example.core.scanner.ScannableCodeEngine.normalizeEan13("400638133393"))
        assertEquals("036000291452", com.example.core.scanner.ScannableCodeEngine.normalizeUpcA("03600029145"))

        // Structured payload builders
        assertEquals("https://videodownloader.docscraftpro.online", com.example.core.scanner.ScannableCodeEngine.buildLinkPayload("videodownloader.docscraftpro.online"))
        assertEquals("WIFI:T:WPA;S:StudioNet;P:Secret\\;123;;", com.example.core.scanner.ScannableCodeEngine.buildWifiPayload("StudioNet", "Secret;123"))

        // Helper to render BitMatrix into ARGB pixels on pure JVM and decode back with MultiFormatReader
        fun roundTrip(payload: String, format: com.example.core.scanner.ScannableFormat): String {
            val matrix = com.example.core.scanner.ScannableCodeEngine.encodeToMatrix(payload, format, widthPx = 420, heightPx = if (format.is2D) 420 else 200)
            val w = matrix.width
            val h = matrix.height
            val pixels = IntArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    pixels[y * w + x] = if (matrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
                }
            }
            val decoded = com.example.core.scanner.ScannableCodeEngine.decodeFromRgbPixels(pixels, w, h)
            assertNotNull("Expected $format to decode cleanly for '$payload'", decoded)
            return decoded!!.rawText
        }

        assertEquals("https://videodownloader.docscraftpro.online", roundTrip("https://videodownloader.docscraftpro.online", com.example.core.scanner.ScannableFormat.QR_CODE))
        assertEquals("CLIPPER-2026-PRO", roundTrip("CLIPPER-2026-PRO", com.example.core.scanner.ScannableFormat.CODE_128))
        assertEquals("4006381333931", roundTrip("400638133393", com.example.core.scanner.ScannableFormat.EAN_13))
        assertEquals("036000291452", roundTrip("03600029145", com.example.core.scanner.ScannableFormat.UPC_A))
        assertEquals("AZTEC-OK-99", roundTrip("AZTEC-OK-99", com.example.core.scanner.ScannableFormat.AZTEC))
        assertEquals("PDF417-PAYLOAD", roundTrip("PDF417-PAYLOAD", com.example.core.scanner.ScannableFormat.PDF_417))

        // Contrast ratio verification for all palettes
        com.example.core.scanner.ScannablePalette.entries.forEach { pal ->
            val ratio = com.example.core.scanner.ScannableCodeEngine.computeContrastRatio(pal.foregroundArgb, pal.backgroundArgb)
            assertTrue("Palette ${pal.label} contrast must be >= 7.0 for instant scanning, got $ratio", ratio >= 7.0)
        }
    }
}



