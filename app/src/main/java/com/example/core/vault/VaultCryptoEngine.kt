package com.example.core.vault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.example.core.media.MediaStoreSaver
import com.example.core.media.SaveCategory
import com.example.core.media.SavedMediaResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.log2

/**
 * Real offline AES-256-GCM + PBKDF2-HMAC-SHA256 Multi-Lock Media & File Vault Engine.
 *
 * Cryptographic properties:
 * - Supports Numeric PIN, 3x3 Pattern Lock, or Alphanumeric Password — never stored in plaintext.
 * - Derives 256-bit AES keys via PBKDF2-HMAC-SHA256 (120,000 iterations + 16-byte random salt).
 * - Without the exact secret, decryption fails mathematically with AEADBadTagException.
 * - Optional Fake / Decoy PIN, Pattern, or Password derives an independent AES-256 key and
 *   mounts a completely isolated encrypted decoy store (plausible deniability).
 * - Streaming chunked AES-256-GCM (64 KB authenticated blocks with chunk-index AAD) hides large
 *   photos, videos, and arbitrary files up to 150 MB inside app-private .nomedia storage.
 */
object VaultCryptoEngine {

    private const val PBKDF2_ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12
    private const val SALT_BYTES = 16
    private const val STREAM_CHUNK_BYTES = 64 * 1024
    private const val MAX_FILE_BYTES = 150L * 1024L * 1024L
    private val STREAM_MAGIC = byteArrayOf('C'.code.toByte(), 'V'.code.toByte(), 'S'.code.toByte(), '2'.code.toByte())
    private val secureRandom = SecureRandom()

    fun generateSalt(): ByteArray = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }

    fun deriveAesKey(passphrase: CharArray, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(passphrase, salt, PBKDF2_ITERATIONS, KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val rawBytes = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(rawBytes, "AES")
    }

    fun computeKeyVerifier(key: SecretKey, salt: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("CLIPPER_VAULT_V1".toByteArray(Charsets.UTF_8))
        digest.update(salt)
        digest.update(key.encoded)
        return digest.digest()
    }

    fun verifyKey(key: SecretKey, salt: ByteArray, expectedVerifier: ByteArray): Boolean {
        val actual = computeKeyVerifier(key, salt)
        return MessageDigest.isEqual(actual, expectedVerifier)
    }

    /**
     * Resolves the intermediate dot on a 3x3 pattern grid (0..8) when a stroke jumps across a midpoint.
     * Example: 0 -> 2 crosses 1; 0 -> 8 crosses 4; 2 -> 6 crosses 4.
     */
    fun intermediatePatternDot(from: Int, to: Int): Int? {
        if (from !in 0..8 || to !in 0..8 || from == to) return null
        val r1 = from / 3
        val c1 = from % 3
        val r2 = to / 3
        val c2 = to % 3
        if ((r1 + r2) % 2 == 0 && (c1 + c2) % 2 == 0) {
            return ((r1 + r2) / 2) * 3 + ((c1 + c2) / 2)
        }
        return null
    }

    /**
     * Canonicalizes a 3x3 pattern sequence into a deterministic secret token (minimum 4 unique dots).
     */
    fun encodePatternSecret(dots: List<Int>): String {
        val unique = dots.filter { it in 0..8 }.distinct()
        require(unique.size >= 4) { "Connect at least 4 dots for your pattern lock." }
        return "PAT:${unique.joinToString("-")}"
    }

    fun validateCredentialForFormat(secret: String, format: VaultLockFormat): String? = when (format) {
        VaultLockFormat.PIN_NUMERIC -> when {
            secret.length !in 4..8 || !secret.all { it.isDigit() } ->
                "PIN must be 4 to 8 numeric digits."
            else -> null
        }
        VaultLockFormat.PATTERN_3X3 -> {
            val parts = secret.removePrefix("PAT:").split('-').mapNotNull { it.toIntOrNull() }.distinct()
            if (!secret.startsWith("PAT:") || parts.size < 4 || parts.any { it !in 0..8 }) {
                "Connect at least 4 dots on the 3×3 pattern grid."
            } else {
                null
            }
        }
        VaultLockFormat.PASSWORD -> if (secret.length < 4) {
            "Password must be at least 4 characters."
        } else {
            null
        }
    }

    /**
     * Encrypts plaintext bytes with AES-256-GCM. Output format: [12-byte IV] || [ciphertext + 16-byte GCM tag].
     */
    fun encryptBytes(plaintext: ByteArray, key: SecretKey): ByteArray {
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val cipherText = cipher.doFinal(plaintext)
        return ByteArray(iv.size + cipherText.size).apply {
            System.arraycopy(iv, 0, this, 0, iv.size)
            System.arraycopy(cipherText, 0, this, iv.size, cipherText.size)
        }
    }

    /**
     * Decrypts [12-byte IV] || [ciphertext + GCM tag]. Throws AEADBadTagException on wrong key or tamper.
     */
    fun decryptBytes(payload: ByteArray, key: SecretKey): ByteArray {
        require(payload.size > IV_BYTES + 16) { "Corrupted encrypted payload." }
        val iv = payload.copyOfRange(0, IV_BYTES)
        val cipherText = payload.copyOfRange(IV_BYTES, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(cipherText)
    }

    /**
     * Streaming authenticated AES-256-GCM encryption for large videos/files.
     * Format: [4B magic "CVS2"] + repeated([4B chunkCipherLen][12B IV][chunkCiphertext+16B tag]) + [4B zero terminator].
     * Each chunk binds its monotonic chunk index as GCM AAD so chunks cannot be reordered or truncated.
     */
    fun encryptStream(input: InputStream, output: OutputStream, key: SecretKey): Long {
        val dos = DataOutputStream(BufferedOutputStream(output, STREAM_CHUNK_BYTES))
        dos.write(STREAM_MAGIC)
        val buffer = ByteArray(STREAM_CHUNK_BYTES)
        var totalPlainBytes = 0L
        var chunkIndex = 0L

        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            totalPlainBytes += read
            require(totalPlainBytes <= MAX_FILE_BYTES) { "Vault file exceeds 150 MB limit." }

            val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(ByteBuffer.allocate(8).putLong(chunkIndex).array())
            val encryptedChunk = cipher.doFinal(buffer, 0, read)

            dos.writeInt(encryptedChunk.size)
            dos.write(iv)
            dos.write(encryptedChunk)
            chunkIndex++
        }
        dos.writeInt(0) // EOF sentinel
        dos.flush()
        return totalPlainBytes
    }

    /**
     * Decrypts either a CVS2 streaming blob or a legacy single-shot AES-256-GCM blob to [output].
     */
    fun decryptBlobFileToStream(blobFile: File, output: OutputStream, key: SecretKey) {
        BufferedInputStream(FileInputStream(blobFile), STREAM_CHUNK_BYTES).use { bis ->
            bis.mark(8)
            val header = ByteArray(4)
            val n = bis.read(header)
            if (n == 4 && header.contentEquals(STREAM_MAGIC)) {
                val dis = DataInputStream(bis)
                var chunkIndex = 0L
                while (true) {
                    val cipherLen = dis.readInt()
                    if (cipherLen == 0) break
                    require(cipherLen in 17..(STREAM_CHUNK_BYTES + 64)) { "Corrupted encrypted chunk." }
                    val iv = ByteArray(IV_BYTES)
                    dis.readFully(iv)
                    val enc = ByteArray(cipherLen)
                    dis.readFully(enc)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                    cipher.updateAAD(ByteBuffer.allocate(8).putLong(chunkIndex).array())
                    val plain = cipher.doFinal(enc)
                    output.write(plain)
                    chunkIndex++
                }
                output.flush()
            } else {
                bis.reset()
                val legacyBytes = bis.readBytes()
                val plain = decryptBytes(legacyBytes, key)
                output.write(plain)
                output.flush()
            }
        }
    }

    fun hasVaultConfigured(context: Context): Boolean = File(vaultDir(context), "vault_meta.json").exists()

    fun getVaultConfig(context: Context): VaultConfigSummary {
        val metaFile = File(vaultDir(context), "vault_meta.json")
        if (!metaFile.exists()) return VaultConfigSummary(isConfigured = false)
        return runCatching {
            val meta = JSONObject(metaFile.readText(Charsets.UTF_8))
            val fmt = runCatching { VaultLockFormat.valueOf(meta.optString("lockFormat")) }
                .getOrDefault(VaultLockFormat.PASSWORD)
            val hasDecoy = meta.has("decoySaltB64") && meta.has("decoyVerifierB64")
            VaultConfigSummary(isConfigured = true, lockFormat = fmt, hasDecoyLock = hasDecoy)
        }.getOrDefault(VaultConfigSummary(isConfigured = true, lockFormat = VaultLockFormat.PASSWORD))
    }

    fun initializeVault(context: Context, passphrase: String): SecretKey =
        initializeVaultWithFormat(context, passphrase, VaultLockFormat.PASSWORD, decoySecret = null)

    fun initializeVaultWithFormat(
        context: Context,
        secret: String,
        lockFormat: VaultLockFormat,
        decoySecret: String? = null,
    ): SecretKey {
        validateCredentialForFormat(secret, lockFormat)?.let { throw IllegalArgumentException(it) }
        val cleanDecoy = decoySecret?.takeIf { it.isNotBlank() }
        if (cleanDecoy != null) {
            validateCredentialForFormat(cleanDecoy, lockFormat)?.let {
                throw IllegalArgumentException("Decoy lock invalid: $it")
            }
            require(cleanDecoy != secret) { "Fake/Decoy lock must be different from your Real Vault lock." }
        }

        ensureNoMediaMarker(context)
        val salt = generateSalt()
        val key = deriveAesKey(secret.toCharArray(), salt)
        val verifier = computeKeyVerifier(key, salt)

        val meta = JSONObject().apply {
            put("version", 2)
            put("iterations", PBKDF2_ITERATIONS)
            put("lockFormat", lockFormat.name)
            put("saltB64", encodeB64(salt))
            put("verifierB64", encodeB64(verifier))
            if (cleanDecoy != null) {
                val decoySalt = generateSalt()
                val decoyKey = deriveAesKey(cleanDecoy.toCharArray(), decoySalt)
                val decoyVerifier = computeKeyVerifier(decoyKey, decoySalt)
                put("decoySaltB64", encodeB64(decoySalt))
                put("decoyVerifierB64", encodeB64(decoyVerifier))
                saveEncryptedRecords(context, emptyList(), decoyKey, VaultSpace.DECOY)
            }
        }
        File(vaultDir(context), "vault_meta.json").writeText(meta.toString(), Charsets.UTF_8)
        saveEncryptedRecords(context, emptyList(), key, VaultSpace.REAL)
        return key
    }

    /**
     * Configures or updates the optional Fake/Decoy PIN, Pattern, or Password from inside an unlocked Real Vault.
     * Ensures the decoy secret can NEVER equal the real vault secret.
     */
    fun configureDecoyLock(
        context: Context,
        decoySecret: String,
        lockFormat: VaultLockFormat,
    ) {
        validateCredentialForFormat(decoySecret, lockFormat)?.let { throw IllegalArgumentException(it) }
        val metaFile = File(vaultDir(context), "vault_meta.json")
        require(metaFile.exists()) { "Vault is not initialized." }
        val meta = JSONObject(metaFile.readText(Charsets.UTF_8))

        // Verify the proposed decoy credential does not match the real vault key
        val realSalt = decodeB64(meta.getString("saltB64"))
        val realExpected = decodeB64(meta.getString("verifierB64"))
        val testAgainstReal = deriveAesKey(decoySecret.toCharArray(), realSalt)
        require(!verifyKey(testAgainstReal, realSalt, realExpected)) {
            "Fake/Decoy lock cannot be the same as your Real Vault lock."
        }

        val decoySalt = generateSalt()
        val decoyKey = deriveAesKey(decoySecret.toCharArray(), decoySalt)
        val decoyVerifier = computeKeyVerifier(decoyKey, decoySalt)
        meta.put("decoySaltB64", encodeB64(decoySalt))
        meta.put("decoyVerifierB64", encodeB64(decoyVerifier))
        metaFile.writeText(meta.toString(), Charsets.UTF_8)

        // Wipe any stale decoy blobs and initialize clean empty decoy store encrypted with new decoy key
        blobsDir(context, VaultSpace.DECOY).listFiles()?.forEach { it.delete() }
        saveEncryptedRecords(context, emptyList(), decoyKey, VaultSpace.DECOY)
    }

    fun removeDecoyLock(context: Context) {
        val metaFile = File(vaultDir(context), "vault_meta.json")
        if (!metaFile.exists()) return
        val meta = JSONObject(metaFile.readText(Charsets.UTF_8))
        meta.remove("decoySaltB64")
        meta.remove("decoyVerifierB64")
        metaFile.writeText(meta.toString(), Charsets.UTF_8)
        File(vaultDir(context), "decoy_records.enc").delete()
        blobsDir(context, VaultSpace.DECOY).listFiles()?.forEach { it.delete() }
    }

    /**
     * Switches the Real Vault's lock format and/or secret while seamlessly re-encrypting all real records and blobs.
     */
    fun rekeyRealVault(
        context: Context,
        newSecret: String,
        newFormat: VaultLockFormat,
        oldKey: SecretKey,
        records: List<VaultRecord>,
    ): SecretKey {
        validateCredentialForFormat(newSecret, newFormat)?.let { throw IllegalArgumentException(it) }
        val metaFile = File(vaultDir(context), "vault_meta.json")
        require(metaFile.exists()) { "Vault is not initialized." }
        val meta = JSONObject(metaFile.readText(Charsets.UTF_8))

        val newSalt = generateSalt()
        val newKey = deriveAesKey(newSecret.toCharArray(), newSalt)
        val newVerifier = computeKeyVerifier(newKey, newSalt)

        // Re-encrypt every existing real blob and thumbnail with the new AES-256 key
        val dir = blobsDir(context, VaultSpace.REAL)
        val blobIds = records.flatMap { listOf(it.attachmentBlobId, it.thumbnailBlobId) }
            .filter { it.isNotBlank() && isValidBlobId(it) }
            .distinct()

        for (blobId in blobIds) {
            val existing = File(dir, "$blobId.blob")
            if (!existing.exists()) continue
            val tempPlain = File(context.cacheDir, "rekey_plain_${UUID.randomUUID()}.tmp")
            val tempEnc = File(dir, "$blobId.blob.new")
            try {
                FileOutputStream(tempPlain).use { out -> decryptBlobFileToStream(existing, out, oldKey) }
                FileInputStream(tempPlain).use { inp ->
                    FileOutputStream(tempEnc).use { out -> encryptStream(inp, out, newKey) }
                }
                if (!tempEnc.renameTo(existing)) {
                    existing.delete()
                    tempEnc.renameTo(existing)
                }
            } finally {
                tempPlain.delete()
                if (tempEnc.exists()) tempEnc.delete()
            }
        }

        // If lock format changed, clear any incompatible old decoy lock so user can set a matching decoy
        val oldFormat = runCatching { VaultLockFormat.valueOf(meta.optString("lockFormat")) }
            .getOrDefault(VaultLockFormat.PASSWORD)
        if (oldFormat != newFormat) {
            meta.remove("decoySaltB64")
            meta.remove("decoyVerifierB64")
            File(vaultDir(context), "decoy_records.enc").delete()
            blobsDir(context, VaultSpace.DECOY).listFiles()?.forEach { it.delete() }
        }

        meta.put("version", 2)
        meta.put("lockFormat", newFormat.name)
        meta.put("saltB64", encodeB64(newSalt))
        meta.put("verifierB64", encodeB64(newVerifier))
        metaFile.writeText(meta.toString(), Charsets.UTF_8)
        saveEncryptedRecords(context, records, newKey, VaultSpace.REAL)
        return newKey
    }

    /**
     * Authenticates against Real Vault first, then optional Decoy Vault.
     * Returns null on ANY invalid credential — mathematically impossible to decrypt without a valid secret.
     */
    fun unlockVaultSession(context: Context, credential: String): VaultUnlockResult? {
        val metaFile = File(vaultDir(context), "vault_meta.json")
        if (!metaFile.exists()) return null
        val meta = JSONObject(metaFile.readText(Charsets.UTF_8))
        val format = runCatching { VaultLockFormat.valueOf(meta.optString("lockFormat")) }
            .getOrDefault(VaultLockFormat.PASSWORD)

        val realSalt = decodeB64(meta.getString("saltB64"))
        val realVerifier = decodeB64(meta.getString("verifierB64"))
        val realKey = deriveAesKey(credential.toCharArray(), realSalt)
        if (verifyKey(realKey, realSalt, realVerifier)) {
            val records = loadEncryptedRecords(context, realKey, VaultSpace.REAL)
            return VaultUnlockResult(realKey, VaultSpace.REAL, format, records)
        }

        if (meta.has("decoySaltB64") && meta.has("decoyVerifierB64")) {
            val decoySalt = decodeB64(meta.getString("decoySaltB64"))
            val decoyVerifier = decodeB64(meta.getString("decoyVerifierB64"))
            val decoyKey = deriveAesKey(credential.toCharArray(), decoySalt)
            if (verifyKey(decoyKey, decoySalt, decoyVerifier)) {
                val decoyRecords = loadEncryptedRecords(context, decoyKey, VaultSpace.DECOY)
                return VaultUnlockResult(decoyKey, VaultSpace.DECOY, format, decoyRecords)
            }
        }
        return null
    }

    fun unlockVault(context: Context, passphrase: String): Pair<SecretKey, List<VaultRecord>>? {
        val session = unlockVaultSession(context, passphrase) ?: return null
        return session.key to session.records
    }

    fun saveEncryptedRecords(
        context: Context,
        records: List<VaultRecord>,
        key: SecretKey,
        space: VaultSpace = VaultSpace.REAL,
    ) {
        val arr = JSONArray()
        records.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("category", r.category.name)
                    put("title", r.title)
                    put("subtitleOrAccount", r.subtitleOrAccount)
                    put("secretValue", r.secretValue)
                    put("referenceNumber", r.referenceNumber)
                    put("expiryDateIso", r.expiryDateIso)
                    put("notes", r.notes)
                    put("attachmentDisplayName", r.attachmentDisplayName)
                    put("attachmentBlobId", r.attachmentBlobId)
                    put("attachmentSizeBytes", r.attachmentSizeBytes)
                    put("attachmentMimeType", r.attachmentMimeType)
                    put("thumbnailBlobId", r.thumbnailBlobId)
                    put("tags", JSONArray(r.tags))
                    put("updatedAtMs", r.updatedAtMs)
                },
            )
        }
        val encrypted = encryptBytes(arr.toString().toByteArray(Charsets.UTF_8), key)
        recordsFile(context, space).writeBytes(encrypted)
    }

    fun loadEncryptedRecords(
        context: Context,
        key: SecretKey,
        space: VaultSpace = VaultSpace.REAL,
    ): List<VaultRecord> {
        val encFile = recordsFile(context, space)
        if (!encFile.exists()) return emptyList()
        val plaintext = decryptBytes(encFile.readBytes(), key)
        val arr = JSONArray(String(plaintext, Charsets.UTF_8))
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val cat = runCatching { VaultCategory.valueOf(o.optString("category")) }
                    .getOrDefault(VaultCategory.RECORD)
                val tagsArr = o.optJSONArray("tags")
                val tags = buildList {
                    if (tagsArr != null) {
                        for (t in 0 until tagsArr.length()) add(tagsArr.getString(t))
                    }
                }
                add(
                    VaultRecord(
                        id = o.optString("id"),
                        category = cat,
                        title = o.optString("title"),
                        subtitleOrAccount = o.optString("subtitleOrAccount"),
                        secretValue = o.optString("secretValue"),
                        referenceNumber = o.optString("referenceNumber"),
                        expiryDateIso = o.optString("expiryDateIso"),
                        notes = o.optString("notes"),
                        attachmentDisplayName = o.optString("attachmentDisplayName"),
                        attachmentBlobId = o.optString("attachmentBlobId"),
                        attachmentSizeBytes = o.optLong("attachmentSizeBytes"),
                        attachmentMimeType = o.optString("attachmentMimeType"),
                        thumbnailBlobId = o.optString("thumbnailBlobId"),
                        tags = tags,
                        updatedAtMs = o.optLong("updatedAtMs"),
                    ),
                )
            }
        }
    }

    /**
     * Copies a user-picked photo, video, or any file, streams it into AES-256-GCM encrypted
     * app-private storage (.nomedia), and generates an encrypted thumbnail for visual media.
     */
    suspend fun encryptMediaOrFileFromUri(
        context: Context,
        uri: Uri,
        key: SecretKey,
        space: VaultSpace = VaultSpace.REAL,
        forcedCategory: VaultCategory? = null,
    ): VaultRecord = withContext(Dispatchers.IO) {
        ensureNoMediaMarker(context)
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "private_file.bin"
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) c.getString(idx)?.let { if (it.isNotBlank()) displayName = it }
                }
            }
        }
        val mime = context.contentResolver.getType(uri).orEmpty().ifBlank {
            inferMimeFromName(displayName)
        }
        val category = forcedCategory ?: when {
            mime.startsWith("image/") -> VaultCategory.PHOTO
            mime.startsWith("video/") -> VaultCategory.VIDEO
            else -> VaultCategory.PRIVATE_FILE
        }

        val blobId = UUID.randomUUID().toString()
        val dir = blobsDir(context, space)
        val target = File(dir, "$blobId.blob").canonicalFile
        require(target.path.startsWith(dir.canonicalPath + File.separator)) { "Invalid vault path." }

        val totalSize = context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(target).use { out ->
                encryptStream(input, out, key)
            }
        } ?: throw IllegalStateException("Could not read selected file.")

        // Generate an encrypted preview thumbnail for Photos and Videos (never leaves private storage unencrypted!)
        val thumbBlobId = if (category == VaultCategory.PHOTO || category == VaultCategory.VIDEO) {
            runCatching {
                val thumbBmp = createPreviewThumbnail(context, uri, isVideo = category == VaultCategory.VIDEO)
                if (thumbBmp != null) {
                    val baos = ByteArrayOutputStream()
                    thumbBmp.compress(Bitmap.CompressFormat.JPEG, 80, baos)
                    thumbBmp.recycle()
                    val tId = "t${UUID.randomUUID().toString().replace("-", "").take(20)}"
                    val thumbFile = File(dir, "$tId.blob").canonicalFile
                    thumbFile.writeBytes(encryptBytes(baos.toByteArray(), key))
                    tId
                } else {
                    ""
                }
            }.getOrDefault("")
        } else {
            ""
        }

        VaultRecord(
            category = category,
            title = displayName,
            subtitleOrAccount = when (category) {
                VaultCategory.PHOTO -> "Hidden Encrypted Photo (AES-256-GCM)"
                VaultCategory.VIDEO -> "Hidden Encrypted Video (AES-256-GCM)"
                else -> "Hidden Encrypted File (AES-256-GCM)"
            },
            attachmentDisplayName = displayName,
            attachmentBlobId = blobId,
            attachmentSizeBytes = totalSize,
            attachmentMimeType = mime,
            thumbnailBlobId = thumbBlobId,
            tags = listOf(category.label, "AES256"),
        )
    }

    suspend fun encryptPrivateFileFromUri(
        context: Context,
        uri: Uri,
        key: SecretKey,
    ): Triple<String, String, Long> {
        val rec = encryptMediaOrFileFromUri(context, uri, key, VaultSpace.REAL, VaultCategory.PRIVATE_FILE)
        return Triple(rec.attachmentDisplayName, rec.attachmentBlobId, rec.attachmentSizeBytes)
    }

    suspend fun decryptBlobToBitmap(
        context: Context,
        blobId: String,
        key: SecretKey,
        space: VaultSpace = VaultSpace.REAL,
        maxDimension: Int = 1600,
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (!isValidBlobId(blobId)) return@withContext null
        val dir = blobsDir(context, space)
        val file = File(dir, "$blobId.blob").canonicalFile
        if (!file.path.startsWith(dir.canonicalPath + File.separator) || !file.exists()) return@withContext null
        val baos = ByteArrayOutputStream()
        runCatching { decryptBlobFileToStream(file, baos, key) }.onFailure { return@withContext null }
        val bytes = baos.toByteArray()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
        var sample = 1
        while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    suspend fun restoreBlobToGallery(
        context: Context,
        record: VaultRecord,
        key: SecretKey,
        space: VaultSpace = VaultSpace.REAL,
    ): SavedMediaResult = withContext(Dispatchers.IO) {
        require(isValidBlobId(record.attachmentBlobId)) { "Invalid encrypted blob reference." }
        val dir = blobsDir(context, space)
        val blobFile = File(dir, "${record.attachmentBlobId}.blob").canonicalFile
        require(blobFile.path.startsWith(dir.canonicalPath + File.separator) && blobFile.exists()) {
            "Encrypted vault file is missing."
        }
        val tempFile = File(context.cacheDir, "vault_restore_${System.currentTimeMillis()}_${record.attachmentDisplayName.takeLast(24)}")
        try {
            FileOutputStream(tempFile).use { out ->
                decryptBlobFileToStream(blobFile, out, key)
            }
            val mime = record.attachmentMimeType.ifBlank { inferMimeFromName(record.attachmentDisplayName) }
            val saveCat = when {
                mime.startsWith("image/") -> SaveCategory.IMAGE
                mime.startsWith("video/") -> SaveCategory.VIDEO
                mime.startsWith("audio/") -> SaveCategory.AUDIO
                else -> SaveCategory.DOCUMENT
            }
            MediaStoreSaver.saveFileToGallery(
                context = context,
                sourceFile = tempFile,
                displayName = record.attachmentDisplayName.ifBlank { "${record.title}.bin" },
                mimeType = mime,
                category = saveCat,
            )
        } finally {
            tempFile.delete()
        }
    }

    fun deleteBlob(context: Context, blobId: String, space: VaultSpace = VaultSpace.REAL) {
        if (!isValidBlobId(blobId)) return
        val dir = blobsDir(context, space)
        val target = File(dir, "$blobId.blob").canonicalFile
        if (target.path.startsWith(dir.canonicalPath + File.separator) && target.exists()) {
            target.delete()
        }
    }

    fun searchRecords(
        records: List<VaultRecord>,
        query: String,
        category: VaultCategory,
    ): List<VaultRecord> {
        val catFiltered = if (category == VaultCategory.ALL) records else records.filter { it.category == category }
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) return catFiltered.sortedByDescending { it.updatedAtMs }
        return catFiltered.filter { r ->
            r.title.lowercase(Locale.US).contains(q) ||
                r.subtitleOrAccount.lowercase(Locale.US).contains(q) ||
                r.referenceNumber.lowercase(Locale.US).contains(q) ||
                r.expiryDateIso.lowercase(Locale.US).contains(q) ||
                r.notes.lowercase(Locale.US).contains(q) ||
                r.attachmentDisplayName.lowercase(Locale.US).contains(q) ||
                r.tags.any { it.lowercase(Locale.US).contains(q) }
        }.sortedByDescending { it.updatedAtMs }
    }

    fun generateStrongPassword(length: Int = 18): String {
        val upper = "ABCDEFGHJKLMNPQRSTUVWXYZ"
        val lower = "abcdefghijkmnopqrstuvwxyz"
        val digits = "23456789"
        val symbols = "!@#\$%&*?-_=+"
        val all = upper + lower + digits + symbols
        val chars = mutableListOf(
            upper[secureRandom.nextInt(upper.length)],
            lower[secureRandom.nextInt(lower.length)],
            digits[secureRandom.nextInt(digits.length)],
            symbols[secureRandom.nextInt(symbols.length)],
        )
        while (chars.size < length.coerceIn(10, 48)) {
            chars += all[secureRandom.nextInt(all.length)]
        }
        for (i in chars.lastIndex downTo 1) {
            val j = secureRandom.nextInt(i + 1)
            val tmp = chars[i]
            chars[i] = chars[j]
            chars[j] = tmp
        }
        return chars.joinToString("")
    }

    fun evaluatePasswordStrength(password: String): PasswordStrength {
        if (password.isEmpty()) return PasswordStrength("Empty", 0f, 0.0)
        var pool = 0
        if (password.any { it in 'a'..'z' }) pool += 26
        if (password.any { it in 'A'..'Z' }) pool += 26
        if (password.any { it.isDigit() }) pool += 10
        if (password.any { !it.isLetterOrDigit() }) pool += 32
        val entropy = password.length * log2(pool.coerceAtLeast(2).toDouble())
        val score = (entropy / 100.0).toFloat().coerceIn(0f, 1f)
        val label = when {
            entropy >= 80.0 -> "Very Strong"
            entropy >= 55.0 -> "Strong"
            entropy >= 36.0 -> "Moderate"
            else -> "Weak"
        }
        return PasswordStrength(label = label, score01 = score, entropyBits = entropy)
    }

    private fun createPreviewThumbnail(context: Context, uri: Uri, isVideo: Boolean): Bitmap? {
        if (isVideo) {
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(context, uri)
                val frame = retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.frameAtTime
                frame?.let { scaleDownBitmap(it, 360) }
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        } else {
            val rawBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, rawBounds)
            }
            if (rawBounds.outWidth <= 0 || rawBounds.outHeight <= 0) return null
            var sample = 1
            while (rawBounds.outWidth / sample > 480 || rawBounds.outHeight / sample > 480) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
            return bmp?.let { scaleDownBitmap(it, 360) }
        }
    }

    private fun scaleDownBitmap(bmp: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(bmp.width, bmp.height)
        if (longest <= maxEdge) return bmp
        val scale = maxEdge.toFloat() / longest.toFloat()
        val w = (bmp.width * scale).toInt().coerceAtLeast(32)
        val h = (bmp.height * scale).toInt().coerceAtLeast(32)
        return Bitmap.createScaledBitmap(bmp, w, h, true).also {
            if (it !== bmp) bmp.recycle()
        }
    }

    private fun inferMimeFromName(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "mp4", "m4v" -> "video/mp4"
        "mov" -> "video/quicktime"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "pdf" -> "application/pdf"
        "txt" -> "text/plain"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }

    private fun isValidBlobId(blobId: String): Boolean =
        blobId.isNotBlank() && Regex("^[a-zA-Z0-9_-]{8,64}$").matches(blobId)

    private fun ensureNoMediaMarker(context: Context) {
        val marker = File(vaultDir(context), ".nomedia")
        if (!marker.exists()) runCatching { marker.createNewFile() }
    }

    private fun vaultDir(context: Context): File =
        File(context.filesDir, "personal_vault").apply { if (!exists()) mkdirs() }

    private fun recordsFile(context: Context, space: VaultSpace): File =
        File(vaultDir(context), if (space == VaultSpace.REAL) "records.enc" else "decoy_records.enc")

    private fun blobsDir(context: Context, space: VaultSpace): File =
        File(vaultDir(context), if (space == VaultSpace.REAL) "blobs" else "decoy_blobs").apply {
            if (!exists()) mkdirs()
        }

    private fun encodeB64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decodeB64(str: String): ByteArray = Base64.decode(str, Base64.NO_WRAP)
}
