package com.example.ui.features.storage

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.storage.DevicePermissionsHelper
import com.example.core.storage.ScannedFileEntry
import com.example.core.storage.StorageForensicReport
import com.example.core.storage.StorageForensicsEngine
import com.example.core.storage.StorageTrendSnapshot
import com.example.core.storage.formatByteSize
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class StorageTab(val label: String) {
    OVERVIEW("Overview"),
    DUPLICATES("Duplicates"),
    LARGE("Large Files"),
    APKS_JUNK("APKs & Junk"),
    UNUSED("Old Unused"),
}

enum class DuplicateSubMode(val label: String) {
    EXACT("Exact SHA-256"),
    SIMILAR_PHOTOS("Similar Photos"),
}

data class StorageForensicsUiState(
    val activeTab: StorageTab = StorageTab.OVERVIEW,
    val duplicateSubMode: DuplicateSubMode = DuplicateSubMode.EXACT,
    val report: StorageForensicReport = StorageForensicReport(),
    val trendSnapshots: List<StorageTrendSnapshot> = emptyList(),
    val connectedFolders: List<Pair<Uri, String>> = emptyList(),
    val hasMediaPermission: Boolean = false,
    val hasAllFilesAccess: Boolean = false,
    val hasWriteVerified: Boolean = false,
    val selectedIdsForCleanup: Set<String> = emptySet(),
    val pendingMediaStoreDeleteUris: List<Uri> = emptyList(),
    val largeThresholdMb: Int = 5,
    val unusedDaysThreshold: Int = 30,
    val isScanning: Boolean = false,
    val showConfirmDeleteDialog: Boolean = false,
    val statusBanner: String? = null,
)

class StorageForensicsViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(StorageForensicsUiState())
    val uiState: StateFlow<StorageForensicsUiState> = _uiState.asStateFlow()

    init {
        refreshPersistedPermissions(triggerScan = true)
    }

    fun refreshPersistedPermissions(triggerScan: Boolean = true) {
        val ctx = getApplication<Application>()
        val hasMedia = DevicePermissionsHelper.hasMediaReadPermission(ctx)
        val hasAllFiles = DevicePermissionsHelper.hasAllFilesAccess()
        val persisted = runCatching { ctx.contentResolver.persistedUriPermissions }.getOrDefault(emptyList())
        val valid = persisted
            .filter { it.isReadPermission }
            .mapNotNull { perm ->
                val doc = runCatching { DocumentFile.fromTreeUri(ctx, perm.uri) }.getOrNull()
                if (doc != null && doc.exists() && doc.isDirectory) {
                    Triple(perm.uri, doc.name?.takeIf { it.isNotBlank() } ?: "Device Folder", perm.isWritePermission)
                } else {
                    null
                }
            }
            .distinctBy { it.first }

        _uiState.update { state ->
            state.copy(
                connectedFolders = valid.map { it.first to it.second },
                hasMediaPermission = hasMedia,
                hasAllFilesAccess = hasAllFiles,
                hasWriteVerified = hasAllFiles || valid.any { it.third },
            )
        }
        if (triggerScan) {
            runFullScan()
        }
    }

    fun onPermissionsResult() {
        refreshPersistedPermissions(triggerScan = true)
    }

    fun selectTab(tab: StorageTab) = _uiState.update { it.copy(activeTab = tab) }

    fun selectDuplicateSubMode(mode: DuplicateSubMode) = _uiState.update { it.copy(duplicateSubMode = mode) }

    fun setLargeThresholdMb(mb: Int) {
        _uiState.update { it.copy(largeThresholdMb = mb) }
        runFullScan()
    }

    fun setUnusedDaysThreshold(days: Int) {
        _uiState.update { it.copy(unusedDaysThreshold = days) }
        runFullScan()
    }

    fun addFolderToInvestigate(treeUri: Uri) {
        val ctx = getApplication<Application>()
        var grantedWrite = false
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            grantedWrite = true
        }.onFailure {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val name = runCatching { DocumentFile.fromTreeUri(ctx, treeUri)?.name }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: "Device Folder"
        _uiState.update { state ->
            val updated = (state.connectedFolders + (treeUri to name)).distinctBy { it.first }
            state.copy(
                connectedFolders = updated,
                hasWriteVerified = state.hasWriteVerified || grantedWrite,
                statusBanner = "Connected folder \"$name\" — starting forensic scan...",
            )
        }
        runFullScan()
    }

    fun disconnectFolder(treeUri: Uri) {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.contentResolver.releasePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        _uiState.update { state ->
            state.copy(
                connectedFolders = state.connectedFolders.filterNot { it.first == treeUri },
                statusBanner = "Disconnected folder access.",
            )
        }
        runFullScan()
    }

    fun runFullScan() {
        viewModelScope.launch {
            val state = _uiState.value
            val ctx = getApplication<Application>()
            val hasMedia = DevicePermissionsHelper.hasMediaReadPermission(ctx)
            val hasAllFiles = DevicePermissionsHelper.hasAllFilesAccess()
            _uiState.update {
                it.copy(
                    isScanning = true,
                    hasMediaPermission = hasMedia,
                    hasAllFilesAccess = hasAllFiles,
                    statusBanner = "Scanning device storage, SHA-256 duplicates & similar photos...",
                )
            }
            val report = StorageForensicsEngine.runForensicScan(
                context = ctx,
                safTreeUris = state.connectedFolders.map { it.first },
                largeThresholdBytes = state.largeThresholdMb.toLong() * 1024L * 1024L,
                unusedAgeDays = state.unusedDaysThreshold,
                scanSimilarPhotos = true,
            )
            val trends = StorageForensicsEngine.loadTrendSnapshots(ctx)
            _uiState.update {
                it.copy(
                    report = report,
                    trendSnapshots = trends,
                    selectedIdsForCleanup = emptySet(),
                    isScanning = false,
                    statusBanner = "Scanned ${report.allFiles.size} files (${formatByteSize(report.scannedTotalBytes)}) · " +
                        "${report.duplicateGroups.size} exact & ${report.similarPhotoGroups.size} similar photo group(s).",
                )
            }
        }
    }

    fun toggleSelectForCleanup(entryId: String) {
        _uiState.update { state ->
            val next = state.selectedIdsForCleanup.toMutableSet()
            if (!next.add(entryId)) next.remove(entryId)
            state.copy(selectedIdsForCleanup = next)
        }
    }

    fun selectAllExtraDuplicates() {
        val report = _uiState.value.report
        val extraIds = when (_uiState.value.duplicateSubMode) {
            DuplicateSubMode.EXACT -> report.duplicateGroups
                .flatMap { group -> group.files.drop(1) }
                .map { it.id }
                .toSet()

            DuplicateSubMode.SIMILAR_PHOTOS -> report.similarPhotoGroups
                .flatMap { group -> group.files.drop(1) }
                .map { it.id }
                .toSet()
        }
        _uiState.update { it.copy(selectedIdsForCleanup = extraIds) }
    }

    fun selectAllApksAndJunk() {
        val ids = _uiState.value.report.apkAndJunkFiles.map { it.id }.toSet()
        _uiState.update { it.copy(selectedIdsForCleanup = ids) }
    }

    fun requestCleanupConfirmation(show: Boolean) {
        _uiState.update { it.copy(showConfirmDeleteDialog = show) }
    }

    fun executeConfirmedCleanup() {
        val state = _uiState.value
        val byId = state.report.allFiles.associateBy { it.id }
        val targets: List<ScannedFileEntry> = state.selectedIdsForCleanup.mapNotNull { byId[it] }
        if (targets.isEmpty()) {
            _uiState.update { it.copy(showConfirmDeleteDialog = false) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(showConfirmDeleteDialog = false, isScanning = true) }
            val result = StorageForensicsEngine.safelyDeleteEntriesDetailed(getApplication(), targets)
            if (result.pendingMediaStoreDeleteUris.isNotEmpty()) {
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        selectedIdsForCleanup = emptySet(),
                        pendingMediaStoreDeleteUris = result.pendingMediaStoreDeleteUris,
                        statusBanner = if (result.deletedCount > 0) {
                            "Cleaned ${result.deletedCount} file(s); requesting Android permission for ${result.pendingMediaStoreDeleteUris.size} media item(s)..."
                        } else {
                            "Confirm deletion of ${result.pendingMediaStoreDeleteUris.size} media item(s) in Android dialog..."
                        },
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isScanning = false,
                        selectedIdsForCleanup = emptySet(),
                        statusBanner = "Safely cleaned ${result.deletedCount} file(s), reclaimed ${formatByteSize(result.reclaimedBytes)}.",
                    )
                }
                runFullScan()
            }
        }
    }

    fun onMediaStoreDeleteCompleted(confirmed: Boolean) {
        _uiState.update {
            it.copy(
                pendingMediaStoreDeleteUris = emptyList(),
                statusBanner = if (confirmed) "MediaStore items deleted. Refreshing storage report..." else "Media deletion cancelled.",
            )
        }
        runFullScan()
    }

    fun purgeAppCache() {
        viewModelScope.launch {
            val reclaimed = StorageForensicsEngine.purgeAppCaches(getApplication())
            _uiState.update {
                it.copy(statusBanner = "Purged app caches — reclaimed ${formatByteSize(reclaimed)}.")
            }
            runFullScan()
        }
    }
}
