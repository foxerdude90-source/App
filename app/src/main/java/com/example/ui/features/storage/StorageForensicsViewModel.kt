package com.example.ui.features.storage

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
    OVERVIEW("Overview & Trends"),
    LARGE("Large Files"),
    DUPLICATES("Duplicates"),
    UNUSED("Old Unused"),
}

data class StorageForensicsUiState(
    val activeTab: StorageTab = StorageTab.OVERVIEW,
    val report: StorageForensicReport = StorageForensicReport(),
    val trendSnapshots: List<StorageTrendSnapshot> = emptyList(),
    val connectedFolders: List<Pair<Uri, String>> = emptyList(),
    val selectedIdsForCleanup: Set<String> = emptySet(),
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
        runFullScan()
    }

    fun selectTab(tab: StorageTab) = _uiState.update { it.copy(activeTab = tab) }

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
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        val name = DocumentFile.fromTreeUri(ctx, treeUri)?.name ?: "Folder"
        _uiState.update { state ->
            val updated = (state.connectedFolders + (treeUri to name)).distinctBy { it.first }
            state.copy(connectedFolders = updated)
        }
        runFullScan()
    }

    fun runFullScan() {
        viewModelScope.launch {
            val state = _uiState.value
            _uiState.update { it.copy(isScanning = true, statusBanner = "Analyzing storage & hashing duplicates...") }
            val ctx = getApplication<Application>()
            val report = StorageForensicsEngine.runForensicScan(
                context = ctx,
                safTreeUris = state.connectedFolders.map { it.first },
                largeThresholdBytes = state.largeThresholdMb.toLong() * 1024L * 1024L,
                unusedAgeDays = state.unusedDaysThreshold,
            )
            val trends = StorageForensicsEngine.loadTrendSnapshots(ctx)
            _uiState.update {
                it.copy(
                    report = report,
                    trendSnapshots = trends,
                    selectedIdsForCleanup = emptySet(),
                    isScanning = false,
                    statusBanner = "Scanned ${report.allFiles.size} files (${formatByteSize(report.scannedTotalBytes)}) · ${report.duplicateGroups.size} duplicate group(s).",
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
        val extraIds = _uiState.value.report.duplicateGroups
            .flatMap { group -> group.files.drop(1) }
            .map { it.id }
            .toSet()
        _uiState.update { it.copy(selectedIdsForCleanup = extraIds) }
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
            val (deleted, reclaimed) = StorageForensicsEngine.safelyDeleteEntries(getApplication(), targets)
            _uiState.update {
                it.copy(
                    isScanning = false,
                    selectedIdsForCleanup = emptySet(),
                    statusBanner = "Safely cleaned $deleted file(s), reclaimed ${formatByteSize(reclaimed)}.",
                )
            }
            runFullScan()
        }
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
