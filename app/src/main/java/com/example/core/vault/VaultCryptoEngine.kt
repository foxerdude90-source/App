package com.example.core.vault

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
 * Real offline AES-256-GCM + PBKDF2-HMAC-SHA256 Personal Vault Cryptography & Storage Engine.
 * - Master passphrase/PIN is never stored in plaintext.
 * - Every write generates a fresh 12-byte SecureRandom IV.
 * - Encrypted private file blobs are confined strictly to app-private storage using UUID filenames.
 */
object VaultCryptoEngine {

    private const val PBKDF2_ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12
    private const val SALT_BYTES = 16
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

    fun hasVaultConfigured(context: Context): Boolean = File(vaultDir(context), "vault_meta.json").exists()

    fun initializeVault(context: Context, passphrase: String): SecretKey {
        require(passphrase.length >= 4) { "Passphrase or PIN must be at least 4 characters." }
        val salt = generateSalt()
        val key = deriveAesKey(passphrase.toCharArray(), salt)
        val verifier = computeKeyVerifier(key, salt)
        val meta = JSONObject().apply {
            put("version", 1)
            put("iterations", PBKDF2_ITERATIONS)
            put("saltB64", encodeB64(salt))
            put("verifierB64", encodeB64(verifier))
        }
        File(vaultDir(context), "vault_meta.json").writeText(meta.toString(), Charsets.UTF_8)
        saveEncryptedRecords(context, emptyList(), key)
        return key
    }

    fun unlockVault(context: Context, passphrase: String): Pair<SecretKey, List<VaultRecord>>? {
        val metaFile = File(vaultDir(context), "vault_meta.json")
        if (!metaFile.exists()) return null
        val meta = JSONObject(metaFile.readText(Charsets.UTF_8))
        val salt = decodeB64(meta.getString("saltB64"))
        val expectedVerifier = decodeB64(meta.getString("verifierB64"))
        val key = deriveAesKey(passphrase.toCharArray(), salt)
        if (!verifyKey(key, salt, expectedVerifier)) return null
        val records = loadEncryptedRecords(context, key)
        return key to records
    }

    fun saveEncryptedRecords(context: Context, records: List<VaultRecord>, key: SecretKey) {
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
                    put("tags", JSONArray(r.tags))
                    put("updatedAtMs", r.updatedAtMs)
                },
            )
        }
        val encrypted = encryptBytes(arr.toString().toByteArray(Charsets.UTF_8), key)
        File(vaultDir(context), "records.enc").writeBytes(encrypted)
    }

    fun loadEncryptedRecords(context: Context, key: SecretKey): List<VaultRecord> {
        val encFile = File(vaultDir(context), "records.enc")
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
                        tags = tags,
                        updatedAtMs = o.optLong("updatedAtMs"),
                    ),
                )
            }
        }
    }

    /**
     * Copies a user-picked file, encrypts it with AES-256-GCM, and confines it to vault/blobs/<uuid>.blob.
     */
    suspend fun encryptPrivateFileFromUri(
        context: Context,
        uri: Uri,
        key: SecretKey,
    ): Triple<String, String, Long> = withContext(Dispatchers.IO) {
        var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "private_file.bin"
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) c.getString(idx)?.let { if (it.isNotBlank()) displayName = it }
                }
            }
        }
        val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Could not read selected file.")
        require(raw.size <= 25 * 1024 * 1024) { "Private vault file must be <= 25 MB." }

        val blobId = UUID.randomUUID().toString()
        val blobsDir = File(vaultDir(context), "blobs").apply { if (!exists()) mkdirs() }
        val target = File(blobsDir, "$blobId.blob").canonicalFile
        require(target.path.startsWith(blobsDir.canonicalPath + File.separator)) { "Invalid vault path." }
        target.writeBytes(encryptBytes(raw, key))
        Triple(displayName, blobId, raw.size.toLong())
    }

    fun deleteBlob(context: Context, blobId: String) {
        if (blobId.isBlank() || !Regex("^[a-fA-F0-9-]{8,64}$").matches(blobId)) return
        val blobsDir = File(vaultDir(context), "blobs")
        val target = File(blobsDir, "$blobId.blob").canonicalFile
        if (target.path.startsWith(blobsDir.canonicalPath + File.separator) && target.exists()) {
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
        // Fisher-Yates shuffle using SecureRandom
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

    private fun vaultDir(context: Context): File =
        File(context.filesDir, "personal_vault").apply { if (!exists()) mkdirs() }

    private fun encodeB64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decodeB64(str: String): ByteArray = Base64.decode(str, Base64.NO_WRAP)
}
