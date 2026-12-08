package com.example.ui.features.gallerymemory

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.gallerymemory.DeviceGalleryPhoto
import com.example.core.gallerymemory.GalleryAlbumSummary
import com.example.core.gallerymemory.GalleryOcrMemoryEngine
import com.example.core.gallerymemory.IndexedImageMemory
import com.example.core.gallerymemory.MemoryCollection
import com.example.core.gallerymemory.MemorySearchHit
import com.example.core.media.MediaStoreSaver
import com.example.core.storage.DevicePermissionsHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class GalleryMemoryUiState(
    val indexedMemories: List<IndexedImageMemory> = emptyList(),
    val searchQuery: String = "",
    val selectedCollection: MemoryCollection = MemoryCollection.ALL,
    val selectedAlbumFilter: String = "All",
    val searchResults: List<MemorySearchHit> = emptyList(),
    val inspectedMemory: IndexedImageMemory? = null,
    val hasPhotoPermission: Boolean = false,
    val hasFullPhotoPermission: Boolean = false,
    val deviceGalleryPhotos: List<DeviceGalleryPhoto> = emptyList(),
    val discoveredAlbums: List<GalleryAlbumSummary> = emptyList(),
    val isScanning: Boolean = false,
    val scanCurrent: Int = 0,
    val scanTotal: Int = 0,
    val scanStatus: String = "",
    val connectedFolders: List<Pair<Uri, String>> = emptyList(),
    val connectedFolderNames: List<String> = emptyList(),
)

class GalleryMemoryViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(GalleryMemoryUiState())
    val uiState: StateFlow<GalleryMemoryUiState> = _uiState.asStateFlow()
    private var scanJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val saved = GalleryOcrMemoryEngine.loadIndex(ctx)
            val persistedFolders = loadVerifiedPersistedFolders(ctx)
            val hasAnyPhotoPerm = DevicePermissionsHelper.hasAnyPhotoReadPermission(ctx)
            val hasFullPhotoPerm = DevicePermissionsHelper.hasFullPhotoReadPermission(ctx)
            val devicePhotos = if (hasAnyPhotoPerm) {
                GalleryOcrMemoryEngine.queryDeviceGalleryPhotos(ctx, maxImages = 500)
            } else {
                emptyList()
            }
            val albums = GalleryOcrMemoryEngine.summarizeAlbums(devicePhotos)
            _uiState.update { state ->
                state.copy(
                    indexedMemories = saved,
                    connectedFolders = persistedFolders,
                    connectedFolderNames = persistedFolders.map { it.second },
                    hasPhotoPermission = hasAnyPhotoPerm,
                    hasFullPhotoPermission = hasFullPhotoPerm,
                    deviceGalleryPhotos = devicePhotos,
                    discoveredAlbums = albums,
                    searchResults = filterAndSearch(saved, state.searchQuery, state.selectedCollection, state.selectedAlbumFilter),
                )
            }
        }
    }

    private fun loadVerifiedPersistedFolders(ctx: Application): List<Pair<Uri, String>> {
        val persisted = runCatching { ctx.contentResolver.persistedUriPermissions }.getOrDefault(emptyList())
        return persisted
            .filter { it.isReadPermission }
            .mapNotNull { perm ->
                val doc = runCatching { DocumentFile.fromTreeUri(ctx, perm.uri) }.getOrNull()
                if (doc != null && doc.exists() && doc.isDirectory) {
                    perm.uri to (doc.name?.takeIf { it.isNotBlank() } ?: "Photo Folder")
                } else {
                    null
                }
            }
            .distinctBy { it.first }
    }

    fun onPhotoPermissionResult(autoScanIfGranted: Boolean = true) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val hasAny = DevicePermissionsHelper.hasAnyPhotoReadPermission(ctx)
            val hasFull = DevicePermissionsHelper.hasFullPhotoReadPermission(ctx)
            val photos = if (hasAny) {
                GalleryOcrMemoryEngine.queryDeviceGalleryPhotos(ctx, maxImages = 500)
            } else {
                emptyList()
            }
            val albums = GalleryOcrMemoryEngine.summarizeAlbums(photos)
            _uiState.update {
                it.copy(
                    hasPhotoPermission = hasAny,
                    hasFullPhotoPermission = hasFull,
                    deviceGalleryPhotos = photos,
                    discoveredAlbums = albums,
                    scanStatus = when {
                        hasAny && photos.isNotEmpty() -> "Fetched ${photos.size} gallery photos across ${albums.size} album(s)."
                        hasAny -> "Photos permission granted — gallery is currently empty."
                        else -> "Photos permission not granted. You can still use Pick Images or Scan Folder."
                    },
                )
            }
            if (autoScanIfGranted && hasAny && photos.isNotEmpty()) {
                val screenshots = photos.filter { it.albumName.contains("screenshot", ignoreCase = true) }
                if (screenshots.isNotEmpty()) {
                    autoScanDeviceGallery(albumName = screenshots.first().albumName, maxToScan = 80)
                } else {
                    autoScanDeviceGallery(albumName = null, maxToScan = 80)
                }
            }
        }
    }

    fun refreshVerifiedFolders() {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val persisted = loadVerifiedPersistedFolders(ctx)
            val hasAny = DevicePermissionsHelper.hasAnyPhotoReadPermission(ctx)
            val hasFull = DevicePermissionsHelper.hasFullPhotoReadPermission(ctx)
            val photos = if (hasAny) {
                GalleryOcrMemoryEngine.queryDeviceGalleryPhotos(ctx, maxImages = 500)
            } else {
                emptyList()
            }
            _uiState.update {
                it.copy(
                    connectedFolders = persisted,
                    connectedFolderNames = persisted.map { p -> p.second },
                    hasPhotoPermission = hasAny,
                    hasFullPhotoPermission = hasFull,
                    deviceGalleryPhotos = photos,
                    discoveredAlbums = GalleryOcrMemoryEngine.summarizeAlbums(photos),
                )
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { state ->
            state.copy(
                searchQuery = query,
                searchResults = filterAndSearch(state.indexedMemories, query, state.selectedCollection, state.selectedAlbumFilter),
            )
        }
    }

    fun selectCollection(collection: MemoryCollection) {
        _uiState.update { state ->
            state.copy(
                selectedCollection = collection,
                searchResults = filterAndSearch(state.indexedMemories, state.searchQuery, collection, state.selectedAlbumFilter),
            )
        }
    }

    fun selectAlbumFilter(albumName: String) {
        _uiState.update { state ->
            state.copy(
                selectedAlbumFilter = albumName,
                searchResults = filterAndSearch(state.indexedMemories, state.searchQuery, state.selectedCollection, albumName),
            )
        }
    }

    fun inspectMemory(memory: IndexedImageMemory?) {
        _uiState.update { it.copy(inspectedMemory = memory) }
    }

    fun stopCurrentScan() {
        scanJob?.cancel()
        scanJob = null
        _uiState.update {
            it.copy(
                isScanning = false,
                scanStatus = "OCR scan paused (${it.indexedMemories.size} images saved in offline index).",
            )
        }
    }

    fun autoScanScreenshots() {
        val photos = _uiState.value.deviceGalleryPhotos
        val screenshotAlbum = photos.firstOrNull { it.albumName.contains("screenshot", ignoreCase = true) }?.albumName
        if (screenshotAlbum != null) {
            autoScanDeviceGallery(albumName = screenshotAlbum, maxToScan = 120)
        } else {
            autoScanDeviceGallery(albumName = null, maxToScan = 120)
        }
    }

    fun autoScanDeviceGallery(albumName: String? = null, maxToScan: Int = 150) {
        val ctx = getApplication<Application>()
        if (!DevicePermissionsHelper.hasAnyPhotoReadPermission(ctx)) {
            _uiState.update {
                it.copy(scanStatus = "Allow Photos permission first to auto-fetch and OCR your device gallery.")
            }
            return
        }
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isScanning = true,
                    scanCurrent = 0,
                    scanTotal = 0,
                    scanStatus = "Fetching ${albumName ?: "all device gallery"} photos...",
                )
            }
            val photos = GalleryOcrMemoryEngine.queryDeviceGalleryPhotos(ctx, albumFilter = albumName, maxImages = maxToScan)
            if (albumName == null) {
                _uiState.update {
                    it.copy(
                        deviceGalleryPhotos = photos,
                        discoveredAlbums = GalleryOcrMemoryEngine.summarizeAlbums(photos),
                    )
                }
            }
            if (photos.isEmpty()) {
                _uiState.update {
                    it.copy(isScanning = false, scanStatus = "No photos found in ${albumName ?: "device gallery"}.")
                }
                return@launch
            }
            runBatchOcrScanInternal(
                targets = photos.map { Triple(it.uri, it.displayName, it.albumName) },
                folderLabel = albumName ?: "Device Gallery",
            )
        }
    }

    fun scanSinglePhotoAndInspect(uri: Uri) {
        val ctx = getApplication<Application>()
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.update {
                it.copy(isScanning = true, scanCurrent = 1, scanTotal = 1, scanStatus = "Running instant on-device OCR...")
            }
            val memory = runCatching {
                GalleryOcrMemoryEngine.scanSingleImage(ctx, uri, fallbackName = null, folderName = "Quick OCR")
            }.getOrNull()
            if (memory != null) {
                val merged = (listOf(memory) + _uiState.value.indexedMemories).distinctBy { it.uriString }
                withContext(Dispatchers.IO) { GalleryOcrMemoryEngine.saveIndex(ctx, merged) }
                _uiState.update { state ->
                    state.copy(
                        isScanning = false,
                        indexedMemories = merged,
                        inspectedMemory = memory,
                        searchResults = filterAndSearch(merged, state.searchQuery, state.selectedCollection, state.selectedAlbumFilter),
                        scanStatus = "Extracted ${memory.extractedText.length} characters & ${memory.entities.totalCount} entities.",
                    )
                }
            } else {
                _uiState.update {
                    it.copy(isScanning = false, scanStatus = "Could not decode selected photo for OCR.")
                }
            }
        }
    }

    fun exportOcrDigest() {
        val visible = _uiState.value.searchResults.map { it.memory }
        if (visible.isEmpty()) {
            _uiState.update { it.copy(scanStatus = "No indexed OCR memories to export yet.") }
            return
        }
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val result = withContext(Dispatchers.IO) {
                val reportText = GalleryOcrMemoryEngine.buildOcrDigestReport(visible)
                MediaStoreSaver.saveTextToDownloads(
                    context = ctx,
                    content = reportText,
                    displayName = "clipper_ocr_memory_${System.currentTimeMillis()}.txt",
                    mimeType = "text/plain",
                )
            }
            _uiState.update {
                it.copy(scanStatus = "Exported ${visible.size} OCR record(s) to ${result.locationLabel}")
            }
        }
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
        }.onFailure {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val folderName = runCatching { DocumentFile.fromTreeUri(ctx, treeUri)?.name }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: "Gallery Folder"
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.update {
                val updatedFolders = (it.connectedFolders + (treeUri to folderName)).distinctBy { p -> p.first }
                it.copy(
                    isScanning = true,
                    scanCurrent = 0,
                    scanTotal = 0,
                    scanStatus = "Verified \"$folderName\" — listing images...",
                    connectedFolders = updatedFolders,
                    connectedFolderNames = updatedFolders.map { p -> p.second },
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

    fun rescanAllVerifiedFolders() {
        if (_uiState.value.hasPhotoPermission) {
            autoScanDeviceGallery(albumName = null, maxToScan = 150)
            return
        }
        val folders = _uiState.value.connectedFolders
        if (folders.isEmpty()) {
            _uiState.update {
                it.copy(scanStatus = "Allow Photos permission or add a photo folder first.")
            }
            return
        }
        val ctx = getApplication<Application>()
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isScanning = true,
                    scanCurrent = 0,
                    scanTotal = 0,
                    scanStatus = "Scanning ${folders.size} verified photo folder(s)...",
                )
            }
            val allTargets = mutableListOf<Triple<Uri, String?, String>>()
            folders.forEach { (treeUri, name) ->
                val imgs = GalleryOcrMemoryEngine.collectImagesFromTreeUri(ctx, treeUri, maxImages = 150)
                imgs.forEach { (u, imgName) -> allTargets += Triple(u, imgName, name) }
            }
            if (allTargets.isEmpty()) {
                _uiState.update {
                    it.copy(isScanning = false, scanStatus = "No images found across ${folders.size} verified folder(s).")
                }
                return@launch
            }
            runBatchOcrScanInternal(targets = allTargets, folderLabel = "${folders.size} verified folders")
        }
    }

    fun disconnectGalleryFolder(treeUri: Uri) {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.contentResolver.releasePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        _uiState.update { state ->
            val remaining = state.connectedFolders.filterNot { it.first == treeUri }
            state.copy(
                connectedFolders = remaining,
                connectedFolderNames = remaining.map { it.second },
                scanStatus = "Disconnected photo folder access.",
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
                    scanStatus = "All ${targets.size} images from $folderLabel are already OCR-indexed.",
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
        try {
            toScan.forEachIndexed { idx, (uri, name, folder) ->
                if (!kotlin.coroutines.coroutineContext.isActive) return@forEachIndexed
                _uiState.update {
                    it.copy(
                        scanCurrent = idx + 1,
                        scanStatus = "OCR ${idx + 1} / ${toScan.size}: ${name ?: "image"}",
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
                            searchResults = filterAndSearch(
                                currentList,
                                state.searchQuery,
                                state.selectedCollection,
                                state.selectedAlbumFilter,
                            ),
                        )
                    }
                }
            }
        } catch (ce: CancellationException) {
            val partial = existingByUri.values.sortedByDescending { it.scannedAtMs }
            withContext(Dispatchers.IO) { GalleryOcrMemoryEngine.saveIndex(ctx, partial) }
            throw ce
        }

        val finalList = existingByUri.values.sortedByDescending { it.scannedAtMs }
        withContext(Dispatchers.IO) {
            GalleryOcrMemoryEngine.saveIndex(ctx, finalList)
        }
        _uiState.update { state ->
            state.copy(
                isScanning = false,
                indexedMemories = finalList,
                searchResults = filterAndSearch(finalList, state.searchQuery, state.selectedCollection, state.selectedAlbumFilter),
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
                    searchResults = filterAndSearch(updated, state.searchQuery, state.selectedCollection, state.selectedAlbumFilter),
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

    private fun filterAndSearch(
        items: List<IndexedImageMemory>,
        query: String,
        collection: MemoryCollection,
        albumFilter: String,
    ): List<MemorySearchHit> {
        val byAlbum = if (albumFilter == "All") {
            items
        } else {
            items.filter { it.folderName.equals(albumFilter, ignoreCase = true) }
        }
        return GalleryOcrMemoryEngine.searchMemory(byAlbum, query, collection)
    }
}
