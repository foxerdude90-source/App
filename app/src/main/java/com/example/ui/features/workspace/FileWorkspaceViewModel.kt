package com.example.ui.features.workspace

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.storage.formatByteSize
import com.example.core.workspace.BulkRenameCaseMode
import com.example.core.workspace.BulkRenamePreview
import com.example.core.workspace.BulkRenameRule
import com.example.core.workspace.FileMetadataDetails
import com.example.core.workspace.FileWorkspaceEngine
import com.example.core.workspace.WorkspaceCategory
import com.example.core.workspace.WorkspaceFileItem
import com.example.core.workspace.WorkspaceSortOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FileWorkspaceUiState(
    val allFiles: List<WorkspaceFileItem> = emptyList(),
    val visibleFiles: List<WorkspaceFileItem> = emptyList(),
    val connectedFolders: List<Pair<Uri, String>> = emptyList(),
    val searchQuery: String = "",
    val selectedCategory: WorkspaceCategory = WorkspaceCategory.ALL,
    val sortOrder: WorkspaceSortOrder = WorkspaceSortOrder.LARGEST,
    val minSizeMb: Int = 0,
    val selectedFileIds: Set<String> = emptySet(),
    val showBulkRenameDialog: Boolean = false,
    val bulkRule: BulkRenameRule = BulkRenameRule(),
    val bulkPreviews: List<BulkRenamePreview> = emptyList(),
    val inspectedMetadata: FileMetadataDetails? = null,
    val isScanning: Boolean = false,
    val statusBanner: String? = null,
)

class FileWorkspaceViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(FileWorkspaceUiState())
    val uiState: StateFlow<FileWorkspaceUiState> = _uiState.asStateFlow()

    init {
        refreshWorkspace()
    }

    fun connectFolder(treeUri: Uri) {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        val name = DocumentFile.fromTreeUri(ctx, treeUri)?.name ?: "Folder"
        _uiState.update { state ->
            state.copy(connectedFolders = (state.connectedFolders + (treeUri to name)).distinctBy { it.first })
        }
        refreshWorkspace()
    }

    fun refreshWorkspace() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, statusBanner = "Indexing workspace & checking SHA-256 duplicates...") }
            val uris = _uiState.value.connectedFolders.map { it.first }
            val scanned = FileWorkspaceEngine.scanWorkspace(getApplication(), uris)
            val dupes = scanned.count { it.isDuplicate }
            val totalBytes = scanned.sumOf { it.sizeBytes }
            _uiState.update { state ->
                state.copy(
                    allFiles = scanned,
                    visibleFiles = FileWorkspaceEngine.filterAndSort(
                        scanned,
                        state.searchQuery,
                        state.selectedCategory,
                        state.minSizeMb.toLong() * 1024L * 1024L,
                        state.sortOrder,
                    ),
                    selectedFileIds = emptySet(),
                    isScanning = false,
                    statusBanner = "${scanned.size} files (${formatByteSize(totalBytes)}) · $dupes duplicate file(s)",
                )
            }
        }
    }

    fun updateSearch(query: String) {
        _uiState.update { state ->
            state.copy(
                searchQuery = query,
                visibleFiles = FileWorkspaceEngine.filterAndSort(
                    state.allFiles,
                    query,
                    state.selectedCategory,
                    state.minSizeMb.toLong() * 1024L * 1024L,
                    state.sortOrder,
                ),
            )
        }
    }

    fun selectCategory(cat: WorkspaceCategory) {
        _uiState.update { state ->
            state.copy(
                selectedCategory = cat,
                visibleFiles = FileWorkspaceEngine.filterAndSort(
                    state.allFiles,
                    state.searchQuery,
                    cat,
                    state.minSizeMb.toLong() * 1024L * 1024L,
                    state.sortOrder,
                ),
            )
        }
    }

    fun selectSortOrder(order: WorkspaceSortOrder) {
        _uiState.update { state ->
            state.copy(
                sortOrder = order,
                visibleFiles = FileWorkspaceEngine.filterAndSort(
                    state.allFiles,
                    state.searchQuery,
                    state.selectedCategory,
                    state.minSizeMb.toLong() * 1024L * 1024L,
                    order,
                ),
            )
        }
    }

    fun toggleSelectFile(id: String) {
        _uiState.update { state ->
            val next = state.selectedFileIds.toMutableSet()
            if (!next.add(id)) next.remove(id)
            state.copy(selectedFileIds = next)
        }
    }

    fun openBulkRenameDialog() {
        val state = _uiState.value
        val targets = state.visibleFiles.filter { it.id in state.selectedFileIds }
        if (targets.isEmpty()) return
        val previews = FileWorkspaceEngine.previewBulkRename(targets, state.bulkRule)
        _uiState.update { it.copy(showBulkRenameDialog = true, bulkPreviews = previews) }
    }

    fun closeBulkRenameDialog() = _uiState.update { it.copy(showBulkRenameDialog = false) }

    fun updateBulkRule(transform: (BulkRenameRule) -> BulkRenameRule) {
        _uiState.update { state ->
            val newRule = transform(state.bulkRule)
            val targets = state.visibleFiles.filter { it.id in state.selectedFileIds }
            state.copy(
                bulkRule = newRule,
                bulkPreviews = FileWorkspaceEngine.previewBulkRename(targets, newRule),
            )
        }
    }

    fun applyBulkRename() {
        val state = _uiState.value
        val targets = state.visibleFiles.filter { it.id in state.selectedFileIds }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(showBulkRenameDialog = false, isScanning = true) }
            val renamed = FileWorkspaceEngine.executeBulkRename(getApplication(), targets, state.bulkRule)
            _uiState.update { it.copy(statusBanner = "Bulk renamed $renamed / ${targets.size} file(s).") }
            refreshWorkspace()
        }
    }

    fun inspectFile(file: WorkspaceFileItem) {
        viewModelScope.launch {
            val details = FileWorkspaceEngine.inspectFileMetadata(getApplication(), file)
            _uiState.update { it.copy(inspectedMetadata = details) }
        }
    }

    fun closeInspector() = _uiState.update { it.copy(inspectedMetadata = null) }
}
