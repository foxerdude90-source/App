package com.example.ui.features.vault

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.vault.VaultCategory
import com.example.core.vault.VaultCryptoEngine
import com.example.core.vault.VaultRecord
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
    val isUnlocked: Boolean = false,
    val searchQuery: String = "",
    val selectedCategory: VaultCategory = VaultCategory.ALL,
    val allRecords: List<VaultRecord> = emptyList(),
    val visibleRecords: List<VaultRecord> = emptyList(),
    val revealedRecordIds: Set<String> = emptySet(),
    val showAddEditor: Boolean = false,
    val isBusy: Boolean = false,
    val errorMessage: String? = null,
    val statusBanner: String? = null,
)

class PersonalVaultViewModel(application: Application) : AndroidViewModel(application) {

    private var activeKey: SecretKey? = null
    private val _uiState = MutableStateFlow(
        PersonalVaultUiState(isConfigured = VaultCryptoEngine.hasVaultConfigured(application)),
    )
    val uiState: StateFlow<PersonalVaultUiState> = _uiState.asStateFlow()

    fun createVault(passphrase: String, confirmPassphrase: String) {
        if (passphrase.length < 4) {
            _uiState.update { it.copy(errorMessage = "Use at least 4 characters for your Vault PIN or passphrase.") }
            return
        }
        if (passphrase != confirmPassphrase) {
            _uiState.update { it.copy(errorMessage = "Passphrases do not match.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            try {
                val key = withContext(Dispatchers.Default) {
                    VaultCryptoEngine.initializeVault(getApplication(), passphrase)
                }
                activeKey = key
                _uiState.update {
                    it.copy(
                        isConfigured = true,
                        isUnlocked = true,
                        isBusy = false,
                        allRecords = emptyList(),
                        visibleRecords = emptyList(),
                        statusBanner = "AES-256-GCM Encrypted Vault initialized locally.",
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = e.message ?: "Vault setup failed.") }
            }
        }
    }

    fun unlockVault(passphrase: String) {
        if (passphrase.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            val result = withContext(Dispatchers.Default) {
                runCatching { VaultCryptoEngine.unlockVault(getApplication(), passphrase) }.getOrNull()
            }
            if (result == null) {
                _uiState.update {
                    it.copy(isBusy = false, errorMessage = "Incorrect PIN / passphrase. Decryption denied.")
                }
                return@launch
            }
            activeKey = result.first
            val records = result.second
            _uiState.update { state ->
                state.copy(
                    isUnlocked = true,
                    isBusy = false,
                    allRecords = records,
                    visibleRecords = VaultCryptoEngine.searchRecords(records, state.searchQuery, state.selectedCategory),
                    statusBanner = "Vault unlocked (${records.size} encrypted record(s)).",
                )
            }
        }
    }

    fun lockVault() {
        activeKey = null
        _uiState.update {
            it.copy(
                isUnlocked = false,
                allRecords = emptyList(),
                visibleRecords = emptyList(),
                revealedRecordIds = emptySet(),
                showAddEditor = false,
                statusBanner = "Vault locked — encryption key cleared from memory.",
            )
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

    fun importEncryptedPrivateFile(uri: Uri) {
        val key = activeKey ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            try {
                val (name, blobId, sizeBytes) = VaultCryptoEngine.encryptPrivateFileFromUri(getApplication(), uri, key)
                val record = VaultRecord(
                    category = VaultCategory.PRIVATE_FILE,
                    title = name,
                    subtitleOrAccount = "AES-256-GCM Encrypted Attachment",
                    attachmentDisplayName = name,
                    attachmentBlobId = blobId,
                    attachmentSizeBytes = sizeBytes,
                    tags = listOf("EncryptedFile"),
                )
                persistUpdatedRecords(
                    listOf(record) + _uiState.value.allRecords,
                    key,
                    "Encrypted private file \"$name\" inside offline vault.",
                )
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = e.message ?: "Failed to encrypt file.") }
            }
        }
    }

    fun deleteRecord(record: VaultRecord) {
        val key = activeKey ?: return
        viewModelScope.launch {
            if (record.attachmentBlobId.isNotBlank()) {
                withContext(Dispatchers.IO) { VaultCryptoEngine.deleteBlob(getApplication(), record.attachmentBlobId) }
            }
            val updated = _uiState.value.allRecords.filterNot { it.id == record.id }
            persistUpdatedRecords(updated, key, "Deleted \"${record.title}\" from vault.")
        }
    }

    private fun persistUpdatedRecords(updated: List<VaultRecord>, key: SecretKey, banner: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                VaultCryptoEngine.saveEncryptedRecords(getApplication(), updated, key)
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
