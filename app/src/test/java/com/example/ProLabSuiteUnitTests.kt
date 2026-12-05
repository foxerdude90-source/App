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
}
