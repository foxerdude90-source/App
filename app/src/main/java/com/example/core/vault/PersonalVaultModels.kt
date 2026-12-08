package com.example.core.vault

import java.util.UUID
import javax.crypto.SecretKey

enum class VaultLockFormat(
    val label: String,
    val subtitle: String,
) {
    PIN_NUMERIC("PIN", "4–8 digit numeric keypad"),
    PATTERN_3X3("Pattern", "3×3 dot-matrix gesture lock"),
    PASSWORD("Password", "Alphanumeric master passphrase"),
}

enum class VaultSpace {
    REAL,
    DECOY,
}

enum class VaultCategory(val label: String) {
    ALL("All Vault"),
    PHOTO("Photos"),
    VIDEO("Videos"),
    PRIVATE_FILE("Private Files"),
    NOTE("Notes"),
    PASSWORD("Passwords"),
    ID_CARD("IDs"),
    WARRANTY("Warranties"),
    RECEIPT("Receipts"),
    RECORD("Records"),
}

data class VaultRecord(
    val id: String = UUID.randomUUID().toString(),
    val category: VaultCategory,
    val title: String,
    val subtitleOrAccount: String = "",
    val secretValue: String = "",
    val referenceNumber: String = "",
    val expiryDateIso: String = "", // YYYY-MM-DD optional
    val notes: String = "",
    val attachmentDisplayName: String = "",
    val attachmentBlobId: String = "",
    val attachmentSizeBytes: Long = 0L,
    val attachmentMimeType: String = "",
    val thumbnailBlobId: String = "",
    val tags: List<String> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)

data class VaultConfigSummary(
    val isConfigured: Boolean,
    val lockFormat: VaultLockFormat = VaultLockFormat.PIN_NUMERIC,
    val hasDecoyLock: Boolean = false,
)

data class VaultUnlockResult(
    val key: SecretKey,
    val space: VaultSpace,
    val lockFormat: VaultLockFormat,
    val records: List<VaultRecord>,
)

data class PasswordStrength(
    val label: String,
    val score01: Float,
    val entropyBits: Double,
)
