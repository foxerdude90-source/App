package com.example.core.vault

import java.util.UUID

enum class VaultCategory(val label: String) {
    ALL("All Vault"),
    NOTE("Notes"),
    PASSWORD("Passwords"),
    ID_CARD("IDs"),
    WARRANTY("Warranties"),
    RECEIPT("Receipts"),
    PRIVATE_FILE("Private Files"),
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
    val tags: List<String> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)

data class PasswordStrength(
    val label: String,
    val score01: Float,
    val entropyBits: Double,
)
