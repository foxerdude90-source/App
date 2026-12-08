package com.example.ui.features.vault

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.vault.VaultCategory
import com.example.core.vault.VaultCryptoEngine
import com.example.core.vault.VaultLockFormat
import com.example.core.vault.VaultRecord
import com.example.core.vault.VaultSpace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.crypto.SecretKey

data class PersonalVaultUiState(
    val isConfigured: Boolean = false,
    val lockFormat: VaultLockFormat = VaultLockFormat.PIN_NUMERIC,
    val hasDecoyLock: Boolean = false,
    val isUnlocked: Boolean = false,
    val activeSpace: VaultSpace = VaultSpace.REAL,
    val failedAttempts: Int = 0,
    val searchQuery: String = "",
    val selectedCategory: VaultCategory = VaultCategory.ALL,
    val allRecords: List<VaultRecord> = emptyList(),
    val visibleRecords: List<VaultRecord> = emptyList(),
    val revealedRecordIds: Set<String> = emptySet(),
    val decryptedThumbnails: Map<String, Bitmap> = emptyMap(),
    val fullScreenPreviewRecord: VaultRecord? = null,
    val fullScreenPreviewBitmap: Bitmap? = null,
    val showAddEditor: Boolean = false,
    val showSecuritySettings: Boolean = false,
    val isBusy: Boolean = false,
    val errorMessage: String? = null,
    val statusBanner: String? = null,
)

class PersonalVaultViewModel(application: Application) : AndroidViewModel(application) {

    private var activeKey: SecretKey? = null
    private val initialConfig = VaultCryptoEngine.getVaultConfig(application)
    private val _uiState = MutableStateFlow(
        PersonalVaultUiState(
            isConfigured = initialConfig.isConfigured,
            lockFormat = initialConfig.lockFormat,
            hasDecoyLock = initialConfig.hasDecoyLock,
        ),
    )
    val uiState: StateFlow<PersonalVaultUiState> = _uiState.asStateFlow()

    fun createVault(
        secret: String,
        confirmSecret: String,
        lockFormat: VaultLockFormat = VaultLockFormat.PASSWORD,
        decoySecret: String? = null,
    ) {
        val validationError = VaultCryptoEngine.validateCredentialForFormat(secret, lockFormat)
        if (validationError != null) {
            _uiState.update { it.copy(errorMessage = validationError) }
            return
        }
        if (secret != confirmSecret) {
            _uiState.update { it.copy(errorMessage = "Confirmation ${lockFormat.label} does not match.") }
            return
        }
        val cleanDecoy = decoySecret?.takeIf { it.isNotBlank() }
        if (cleanDecoy != null) {
            val decoyErr = VaultCryptoEngine.validateCredentialForFormat(cleanDecoy, lockFormat)
            if (decoyErr != null) {
                _uiState.update { it.copy(errorMessage = "Fake ${lockFormat.label}: $decoyErr") }
                return
            }
            if (cleanDecoy == secret) {
                _uiState.update { it.copy(errorMessage = "Fake ${lockFormat.label} must be different from your Real Vault ${lockFormat.label}.") }
                return
            }
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            try {
                val key = withContext(Dispatchers.Default) {
                    VaultCryptoEngine.initializeVaultWithFormat(
                        context = getApplication(),
                        secret = secret,
                        lockFormat = lockFormat,
                        decoySecret = cleanDecoy,
                    )
                }
                activeKey = key
                _uiState.update {
                    it.copy(
                        isConfigured = true,
                        lockFormat = lockFormat,
                        hasDecoyLock = cleanDecoy != null,
                        isUnlocked = true,
                        activeSpace = VaultSpace.REAL,
                        failedAttempts = 0,
                        isBusy = false,
                        allRecords = emptyList(),
                        visibleRecords = emptyList(),
                        statusBanner = "AES-256-GCM Vault created (${lockFormat.label}${if (cleanDecoy != null) " + Fake Decoy Lock" else ""}).",
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = e.message ?: "Vault setup failed.") }
            }
        }
    }

    fun unlockVault(credential: String) {
        if (credential.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val session = withContext(Dispatchers.Default) {
                runCatching { VaultCryptoEngine.unlockVaultSession(getApplication(), credential) }.getOrNull()
            }
            if (session == null) {
                _uiState.update { state ->
                    val nextFails = state.failedAttempts + 1
                    state.copy(
                        isBusy = false,
                        failedAttempts = nextFails,
                        errorMessage = "Wrong ${state.lockFormat.label} (attempt #$nextFails). Decryption denied.",
                    )
                }
                return@launch
            }
            activeKey = session.key
            val config = VaultCryptoEngine.getVaultConfig(getApplication())
            _uiState.update { state ->
                state.copy(
                    isUnlocked = true,
                    activeSpace = session.space,
                    lockFormat = session.lockFormat,
                    hasDecoyLock = config.hasDecoyLock,
                    failedAttempts = 0,
                    isBusy = false,
                    allRecords = session.records,
                    visibleRecords = VaultCryptoEngine.searchRecords(session.records, state.searchQuery, state.selectedCategory),
                    decryptedThumbnails = emptyMap(),
                    showSecuritySettings = false,
                    statusBanner = "Vault unlocked (${session.records.size} encrypted item(s)).",
                )
            }
            preloadThumbnails(session.records, session.key, session.space)
        }
    }

    fun lockVault() {
        activeKey = null
        _uiState.update {
            it.copy(
                isUnlocked = false,
                activeSpace = VaultSpace.REAL,
                allRecords = emptyList(),
                visibleRecords = emptyList(),
                revealedRecordIds = emptySet(),
                decryptedThumbnails = emptyMap(),
                fullScreenPreviewRecord = null,
                fullScreenPreviewBitmap = null,
                showAddEditor = false,
                showSecuritySettings = false,
                statusBanner = "Vault locked — AES-256 key & previews cleared from memory.",
            )
        }
    }

    fun toggleSecuritySettings(show: Boolean) {
        // Security / Decoy settings are strictly unavailable while in Decoy Space (plausible deniability!)
        if (_uiState.value.activeSpace != VaultSpace.REAL) return
        _uiState.update { it.copy(showSecuritySettings = show, errorMessage = null) }
    }

    fun configureDecoySecret(decoySecret: String) {
        if (_uiState.value.activeSpace != VaultSpace.REAL) return
        val format = _uiState.value.lockFormat
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            try {
                withContext(Dispatchers.Default) {
                    VaultCryptoEngine.configureDecoyLock(getApplication(), decoySecret, format)
                }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        hasDecoyLock = true,
                        statusBanner = "Fake/Decoy ${format.label} enabled. Lock and enter it to add harmless decoy items.",
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = e.message ?: "Failed to set fake lock.") }
            }
        }
    }

    fun removeDecoyLock() {
        if (_uiState.value.activeSpace != VaultSpace.REAL) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            withContext(Dispatchers.IO) { VaultCryptoEngine.removeDecoyLock(getApplication()) }
            _uiState.update {
                it.copy(
                    isBusy = false,
                    hasDecoyLock = false,
                    statusBanner = "Fake/Decoy lock removed and decoy storage wiped.",
                )
            }
        }
    }

    fun changeRealLock(newFormat: VaultLockFormat, newSecret: String) {
        val oldKey = activeKey ?: return
        if (_uiState.value.activeSpace != VaultSpace.REAL) return
        val currentRecords = _uiState.value.allRecords
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            try {
                val newKey = withContext(Dispatchers.Default) {
                    VaultCryptoEngine.rekeyRealVault(getApplication(), newSecret, newFormat, oldKey, currentRecords)
                }
                activeKey = newKey
                val cfg = VaultCryptoEngine.getVaultConfig(getApplication())
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        lockFormat = newFormat,
                        hasDecoyLock = cfg.hasDecoyLock,
                        showSecuritySettings = false,
                        statusBanner = "Re-encrypted vault with new ${newFormat.label} lock.",
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = e.message ?: "Failed to change vault lock.") }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { state ->
            state.copy(
                searchQuery = query,
                visibleRecords = VaultCryptoEngine.searchRecords(state.allRecords, query, state.selectedCategory),
            )
        }
    }

    fun selectCategory(cat: VaultCategory) {
        _uiState.update { state ->
            state.copy(
                selectedCategory = cat,
                visibleRecords = VaultCryptoEngine.searchRecords(state.allRecords, state.searchQuery, cat),
            )
        }
    }

    fun toggleAddEditor(show: Boolean) {
        _uiState.update { it.copy(showAddEditor = show, errorMessage = null) }
    }

    fun toggleRevealSecret(recordId: String) {
        _uiState.update { state ->
            val next = state.revealedRecordIds.toMutableSet()
            if (!next.add(recordId)) next.remove(recordId)
            state.copy(revealedRecordIds = next)
        }
    }

    fun addRecord(
        category: VaultCategory,
        title: String,
        subtitleOrAccount: String,
        secretValue: String,
        referenceNumber: String,
        expiryDateIso: String,
        notes: String,
        tagsRaw: String,
    ) {
        val key = activeKey ?: return
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Enter a title for this vault record.") }
            return
        }
        val tags = tagsRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val record = VaultRecord(
            category = if (category == VaultCategory.ALL) VaultCategory.RECORD else category,
            title = cleanTitle,
            subtitleOrAccount = subtitleOrAccount.trim(),
            secretValue = secretValue,
            referenceNumber = referenceNumber.trim(),
            expiryDateIso = expiryDateIso.trim(),
            notes = notes.trim(),
            tags = tags,
        )
        persistUpdatedRecords(listOf(record) + _uiState.value.allRecords, key, "Encrypted & saved \"$cleanTitle\".")
        _uiState.update { it.copy(showAddEditor = false) }
    }

    fun importEncryptedMediaBatch(uris: List<Uri>, forcedCategory: VaultCategory?) {
        val key = activeKey ?: return
        if (uris.isEmpty()) return
        val space = _uiState.value.activeSpace
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            try {
                val added = mutableListOf<VaultRecord>()
                for (uri in uris) {
                    val rec = VaultCryptoEngine.encryptMediaOrFileFromUri(
                        context = getApplication(),
                        uri = uri,
                        key = key,
                        space = space,
                        forcedCategory = forcedCategory,
                    )
                    added.add(rec)
                }
                val updated = added + _uiState.value.allRecords
                persistUpdatedRecords(
                    updated = updated,
                    key = key,
                    banner = "Hidden & encrypted ${added.size} item(s) with AES-256-GCM.",
                )
                preloadThumbnails(added, key, space)
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = e.message ?: "Failed to encrypt selected items.") }
            }
        }
    }

    fun importEncryptedPrivateFile(uri: Uri) = importEncryptedMediaBatch(listOf(uri), forcedCategory = null)

    fun openPhotoPreview(record: VaultRecord) {
        val key = activeKey ?: return
        if (record.category != VaultCategory.PHOTO || record.attachmentBlobId.isBlank()) return
        val space = _uiState.value.activeSpace
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val bmp = VaultCryptoEngine.decryptBlobToBitmap(getApplication(), record.attachmentBlobId, key, space, maxDimension = 1800)
            _uiState.update {
                it.copy(
                    isBusy = false,
                    fullScreenPreviewRecord = if (bmp != null) record else null,
                    fullScreenPreviewBitmap = bmp,
                    errorMessage = if (bmp == null) "Unable to decode encrypted photo." else null,
                )
            }
        }
    }

    fun closePhotoPreview() {
        _uiState.update { it.copy(fullScreenPreviewRecord = null, fullScreenPreviewBitmap = null) }
    }

    fun restoreToGallery(record: VaultRecord) {
        val key = activeKey ?: return
        val space = _uiState.value.activeSpace
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            try {
                val saved = VaultCryptoEngine.restoreBlobToGallery(getApplication(), record, key, space)
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        statusBanner = "Unhidden & restored \"${saved.displayName}\" to ${saved.locationLabel}.",
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = e.message ?: "Restore failed.") }
            }
        }
    }

    fun deleteRecord(record: VaultRecord) {
        val key = activeKey ?: return
        val space = _uiState.value.activeSpace
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                if (record.attachmentBlobId.isNotBlank()) {
                    VaultCryptoEngine.deleteBlob(getApplication(), record.attachmentBlobId, space)
                }
                if (record.thumbnailBlobId.isNotBlank()) {
                    VaultCryptoEngine.deleteBlob(getApplication(), record.thumbnailBlobId, space)
                }
            }
            val updated = _uiState.value.allRecords.filterNot { it.id == record.id }
            persistUpdatedRecords(updated, key, "Securely wiped \"${record.title}\" from vault.")
        }
    }

    private fun preloadThumbnails(records: List<VaultRecord>, key: SecretKey, space: VaultSpace) {
        val withThumbs = records.filter { it.thumbnailBlobId.isNotBlank() }
        if (withThumbs.isEmpty()) return
        viewModelScope.launch {
            val loaded = mutableMapOf<String, Bitmap>()
            for (rec in withThumbs) {
                val bmp = VaultCryptoEngine.decryptBlobToBitmap(getApplication(), rec.thumbnailBlobId, key, space, maxDimension = 360)
                if (bmp != null) loaded[rec.id] = bmp
            }
            if (loaded.isNotEmpty()) {
                _uiState.update { state ->
                    if (!state.isUnlocked) state else state.copy(decryptedThumbnails = state.decryptedThumbnails + loaded)
                }
            }
        }
    }

    private fun persistUpdatedRecords(updated: List<VaultRecord>, key: SecretKey, banner: String) {
        val space = _uiState.value.activeSpace
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                VaultCryptoEngine.saveEncryptedRecords(getApplication(), updated, key, space)
            }
            _uiState.update { state ->
                state.copy(
                    isBusy = false,
                    allRecords = updated,
                    visibleRecords = VaultCryptoEngine.searchRecords(updated, state.searchQuery, state.selectedCategory),
                    statusBanner = banner,
                )
            }
        }
    }
}
