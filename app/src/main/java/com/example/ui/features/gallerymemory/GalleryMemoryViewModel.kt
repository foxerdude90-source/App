package com.example.ui.features.gallerymemory

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.gallerymemory.GalleryOcrMemoryEngine
import com.example.core.gallerymemory.IndexedImageMemory
import com.example.core.gallerymemory.MemoryCollection
import com.example.core.gallerymemory.MemorySearchHit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class GalleryMemoryUiState(
    val indexedMemories: List<IndexedImageMemory> = emptyList(),
    val searchQuery: String = "",
    val selectedCollection: MemoryCollection = MemoryCollection.ALL,
    val searchResults: List<MemorySearchHit> = emptyList(),
    val inspectedMemory: IndexedImageMemory? = null,
    val isScanning: Boolean = false,
    val scanCurrent: Int = 0,
    val scanTotal: Int = 0,
    val scanStatus: String = "",
    val connectedFolderNames: List<String> = emptyList(),
)

class GalleryMemoryViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(GalleryMemoryUiState())
    val uiState: StateFlow<GalleryMemoryUiState> = _uiState.asStateFlow()
    private var scanJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = GalleryOcrMemoryEngine.loadIndex(getApplication())
            _uiState.update { state ->
                state.copy(
                    indexedMemories = saved,
                    searchResults = GalleryOcrMemoryEngine.searchMemory(saved, state.searchQuery, state.selectedCollection),
                )
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { state ->
            state.copy(
                searchQuery = query,
                searchResults = GalleryOcrMemoryEngine.searchMemory(state.indexedMemories, query, state.selectedCollection),
            )
        }
    }

    fun selectCollection(collection: MemoryCollection) {
        _uiState.update { state ->
            state.copy(
                selectedCollection = collection,
                searchResults = GalleryOcrMemoryEngine.searchMemory(state.indexedMemories, state.searchQuery, collection),
            )
        }
    }

    fun inspectMemory(memory: IndexedImageMemory?) {
        _uiState.update { it.copy(inspectedMemory = memory) }
    }

    fun scanPickedImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val ctx = getApplication<Application>()
        uris.forEach { uri ->
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        runBatchOcrScan(
            targets = uris.map { Triple(it, null as String?, "Photo Picker") },
            folderLabel = "Picked Photos",
        )
    }

    fun scanGalleryFolder(treeUri: Uri) {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        val folderName = DocumentFile.fromTreeUri(ctx, treeUri)?.name ?: "Gallery Folder"
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isScanning = true,
                    scanCurrent = 0,
                    scanTotal = 0,
                    scanStatus = "Listing images inside $folderName...",
                    connectedFolderNames = (it.connectedFolderNames + folderName).distinct(),
                )
            }
            val images = GalleryOcrMemoryEngine.collectImagesFromTreeUri(ctx, treeUri, maxImages = 200)
            if (images.isEmpty()) {
                _uiState.update {
                    it.copy(isScanning = false, scanStatus = "No images found inside $folderName.")
                }
                return@launch
            }
            runBatchOcrScanInternal(
                targets = images.map { Triple(it.first, it.second, folderName) },
                folderLabel = folderName,
            )
        }
    }

    private fun runBatchOcrScan(targets: List<Triple<Uri, String?, String>>, folderLabel: String) {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            runBatchOcrScanInternal(targets, folderLabel)
        }
    }

    private suspend fun runBatchOcrScanInternal(
        targets: List<Triple<Uri, String?, String>>,
        folderLabel: String,
    ) {
        val ctx = getApplication<Application>()
        val existingByUri = _uiState.value.indexedMemories.associateBy { it.uriString }.toMutableMap()
        val toScan = targets.filter { it.first.toString() !in existingByUri }
        if (toScan.isEmpty()) {
            _uiState.update {
                it.copy(
                    isScanning = false,
                    scanStatus = "All ${targets.size} images from $folderLabel are already indexed.",
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                isScanning = true,
                scanCurrent = 0,
                scanTotal = toScan.size,
                scanStatus = "Running on-device OCR on ${toScan.size} image(s)...",
            )
        }

        var newlyIndexed = 0
        toScan.forEachIndexed { idx, (uri, name, folder) ->
            _uiState.update {
                it.copy(
                    scanCurrent = idx + 1,
                    scanStatus = "Scanning ${idx + 1} / ${toScan.size}: ${name ?: "image"}",
                )
            }
            val memory = runCatching {
                GalleryOcrMemoryEngine.scanSingleImage(ctx, uri, fallbackName = name, folderName = folder)
            }.getOrNull()
            if (memory != null) {
                existingByUri[memory.uriString] = memory
                newlyIndexed++
                val currentList = existingByUri.values.sortedByDescending { it.scannedAtMs }
                _uiState.update { state ->
                    state.copy(
                        indexedMemories = currentList,
                        searchResults = GalleryOcrMemoryEngine.searchMemory(
                            currentList,
                            state.searchQuery,
                            state.selectedCollection,
                        ),
                    )
                }
            }
        }

        val finalList = existingByUri.values.sortedByDescending { it.scannedAtMs }
        withContext(Dispatchers.IO) {
            GalleryOcrMemoryEngine.saveIndex(ctx, finalList)
        }
        _uiState.update { state ->
            state.copy(
                isScanning = false,
                indexedMemories = finalList,
                searchResults = GalleryOcrMemoryEngine.searchMemory(finalList, state.searchQuery, state.selectedCollection),
                scanStatus = "Indexed $newlyIndexed new image(s) into your offline visual memory (${finalList.size} total).",
            )
        }
    }

    fun deleteMemoryItem(id: String) {
        viewModelScope.launch {
            val updated = _uiState.value.indexedMemories.filterNot { it.id == id }
            withContext(Dispatchers.IO) { GalleryOcrMemoryEngine.saveIndex(getApplication(), updated) }
            _uiState.update { state ->
                state.copy(
                    indexedMemories = updated,
                    inspectedMemory = if (state.inspectedMemory?.id == id) null else state.inspectedMemory,
                    searchResults = GalleryOcrMemoryEngine.searchMemory(updated, state.searchQuery, state.selectedCollection),
                )
            }
        }
    }

    fun clearAllMemoryIndex() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { GalleryOcrMemoryEngine.saveIndex(getApplication(), emptyList()) }
            _uiState.update {
                it.copy(
                    indexedMemories = emptyList(),
                    searchResults = emptyList(),
                    inspectedMemory = null,
                    scanStatus = "Cleared local visual memory index.",
                )
            }
        }
    }
}
