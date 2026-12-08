package com.example.core.media

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.core.ads.AdMobConfig
import com.example.core.ads.AdMobManager
import com.example.core.assistant.AssistantWorkflowHub
import com.example.core.jsonlab.JsonAutoRepair
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class BackgroundSingleDownloadState(
    val isDownloading: Boolean = false,
    val activeUrl: String = "",
    val titleHint: String = "",
    val progress: Float = -1f,
    val etaSeconds: Long = -1L,
    val statusLine: String = "",
    val savedResult: SavedMediaResult? = null,
    val errorMessage: String? = null,
    val showAuthPromptOnError: Boolean = false,
)

data class BackgroundBatchState(
    val items: List<BatchQueueItem> = emptyList(),
    val isRunning: Boolean = false,
    val serviceActive: Boolean = false,
    val waitingForSmartLinkAd: Boolean = false,
    val pendingSmartLinkAdBreak: Boolean = false,
    val totalCompletedDownloads: Int = 0,
    val lastNotificationTitle: String = "",
    val lastNotificationDetail: String = "",
)

object BackgroundDownloadCoordinator {
    private const val TAG = "ClipperBgDownloader"
    private const val QUEUE_FILE_NAME = "clipper_batch_queue_v2.json"
    private const val PREFS_NAME = "clipper_bg_dl_prefs"
    private const val KEY_COMPLETED_COUNT = "completed_download_count_v1"
    private const val KEY_PENDING_SMART_LINK = "pending_smart_link_break_v1"
    private const val METADATA_TIMEOUT_MS = 22_000L
    private const val STALL_WATCHDOG_MS = 90_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initialized = AtomicBoolean(false)

    private val _batchState = MutableStateFlow(BackgroundBatchState())
    val batchState: StateFlow<BackgroundBatchState> = _batchState.asStateFlow()

    private val _singleState = MutableStateFlow(BackgroundSingleDownloadState())
    val singleState: StateFlow<BackgroundSingleDownloadState> = _singleState.asStateFlow()

    @Volatile
    private var batchJob: Job? = null

    @Volatile
    private var singleJob: Job? = null

    @Volatile
    private var activeBatchProcessId: String? = null

    @Volatile
    private var activeSingleProcessId: String? = null

    @Volatile
    private var smartLinkGateDeferred: CompletableDeferred<Unit>? = null

    @Volatile
    private var statusListener: ((title: String, detail: String, progressPct: Int, indeterminate: Boolean) -> Unit)? = null

    @Volatile
    private var completionListener: ((summaryText: String) -> Unit)? = null

    fun setServiceCallbacks(
        onStatusUpdate: ((title: String, detail: String, progressPct: Int, indeterminate: Boolean) -> Unit)?,
        onAllWorkDone: ((summaryText: String) -> Unit)?,
    ) {
        statusListener = onStatusUpdate
        completionListener = onAllWorkDone
    }

    fun markServiceActive(active: Boolean) {
        _batchState.update { it.copy(serviceActive = active) }
    }

    fun hasAnyActiveWork(): Boolean {
        val batch = _batchState.value
        val single = _singleState.value
        return batch.isRunning || single.isDownloading ||
            batch.items.any {
                it.status == BatchItemStatus.QUEUED ||
                    it.status == BatchItemStatus.FETCHING_INFO ||
                    it.status == BatchItemStatus.DOWNLOADING
            }
    }

    fun ensureLoaded(context: Context) {
        val appCtx = context.applicationContext
        if (!initialized.compareAndSet(false, true)) return
        val prefs = runCatching {
            appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }.getOrNull()
        val savedCompleted = prefs?.getInt(KEY_COMPLETED_COUNT, 0) ?: 0
        val savedPendingAd = prefs?.getBoolean(KEY_PENDING_SMART_LINK, false) ?: false
        val restoredItems = loadQueueFromDisk(appCtx).map { item ->
            if (item.status == BatchItemStatus.FETCHING_INFO || item.status == BatchItemStatus.DOWNLOADING) {
                item.copy(
                    status = BatchItemStatus.QUEUED,
                    progress = 0f,
                    etaSeconds = -1L,
                    statusDetail = "Recovered — ready to resume",
                )
            } else {
                item
            }
        }
        _batchState.update {
            it.copy(
                items = restoredItems,
                totalCompletedDownloads = savedCompleted,
                pendingSmartLinkAdBreak = savedPendingAd,
            )
        }
    }

    fun addUrlsToBatchQueue(
        context: Context,
        urls: List<String>,
        preset: BatchQualityPreset,
    ): Int {
        ensureLoaded(context)
        val current = _batchState.value.items
        val activeOrQueuedUrls = current
            .filter {
                it.status == BatchItemStatus.QUEUED ||
                    it.status == BatchItemStatus.FETCHING_INFO ||
                    it.status == BatchItemStatus.DOWNLOADING
            }
            .map { it.sanitizedUrl }
            .toSet()

        val newItems = urls
            .filterNot { it in activeOrQueuedUrls }
            .map { sanitized ->
                BatchQueueItem(
                    rawUrl = sanitized,
                    sanitizedUrl = sanitized,
                    preset = preset,
                )
            }

        if (newItems.isEmpty()) return 0

        _batchState.update { it.copy(items = it.items + newItems) }
        persistQueueToDisk(context.applicationContext)
        return newItems.size
    }

    fun removeBatchItem(context: Context, itemId: String) {
        ensureLoaded(context)
        _batchState.update { state ->
            state.copy(
                items = state.items.filterNot { item ->
                    item.id == itemId &&
                        item.status != BatchItemStatus.FETCHING_INFO &&
                        item.status != BatchItemStatus.DOWNLOADING
                },
            )
        }
        persistQueueToDisk(context.applicationContext)
    }

    fun retryFailedBatchItems(context: Context) {
        ensureLoaded(context)
        if (_batchState.value.isRunning) return
        _batchState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.status == BatchItemStatus.FAILED || item.status == BatchItemStatus.CANCELLED) {
                        item.copy(
                            status = BatchItemStatus.QUEUED,
                            progress = 0f,
                            etaSeconds = -1L,
                            statusDetail = "Waiting in queue",
                            errorMessage = null,
                            requiresAuth = false,
                        )
                    } else {
                        item
                    }
                },
            )
        }
        persistQueueToDisk(context.applicationContext)
    }

    fun clearCompletedBatchItems(context: Context) {
        ensureLoaded(context)
        if (_batchState.value.isRunning) return
        _batchState.update { state ->
            state.copy(items = state.items.filterNot { it.status == BatchItemStatus.COMPLETED })
        }
        persistQueueToDisk(context.applicationContext)
    }

    fun clearAllBatchItems(context: Context) {
        ensureLoaded(context)
        if (_batchState.value.isRunning) return
        _batchState.update { it.copy(items = emptyList()) }
        persistQueueToDisk(context.applicationContext)
    }

    fun startBatchQueue(context: Context) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        if (_batchState.value.isRunning) return

        _batchState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.status == BatchItemStatus.CANCELLED) {
                        item.copy(
                            status = BatchItemStatus.QUEUED,
                            progress = 0f,
                            etaSeconds = -1L,
                            statusDetail = "Waiting in queue",
                            errorMessage = null,
                        )
                    } else {
                        item
                    }
                },
            )
        }
        persistQueueToDisk(appCtx)

        val hasQueued = _batchState.value.items.any { it.status == BatchItemStatus.QUEUED }
        if (!hasQueued) return

        ClipperBackgroundDownloadService.start(appCtx)
        launchBatchWorkerIfNeeded(appCtx)
    }

    fun resumeFromServiceIfNeeded(context: Context) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)
        if (!_batchState.value.isRunning &&
            _batchState.value.items.any { it.status == BatchItemStatus.QUEUED }
        ) {
            launchBatchWorkerIfNeeded(appCtx)
        }
    }

    fun startSingleBackgroundDownload(
        context: Context,
        originalUrl: String,
        quality: MediaQualityOption,
        titleHint: String,
        description: String? = null,
    ) {
        val appCtx = context.applicationContext
        ensureLoaded(appCtx)

        cancelSingleDownload()
        ClipperBackgroundDownloadService.start(appCtx)

        val processId = "clipper_single_${UUID.randomUUID()}"
        activeSingleProcessId = processId

        singleJob = scope.launch {
            _singleState.value = BackgroundSingleDownloadState(
                isDownloading = true,
                activeUrl = originalUrl,
                titleHint = titleHint,
                progress = -1f,
                etaSeconds = -1L,
                statusLine = "Running in background — safe to minimize app...",
            )
            emitServiceNotification(
                title = "Downloading • ${titleHint.take(36)}",
                detail = "Preparing stream...",
                progressPct = 0,
                indeterminate = true,
            )

            try {
                val saved = executeDownloadWithStallWatchdog(
                    context = appCtx,
                    originalUrl = originalUrl,
                    quality = quality,
                    titleHint = titleHint,
                    processIdProvider = { id -> activeSingleProcessId = id },
                    onProgress = { update ->
                        val pct = if (update.progressFraction >= 0f) {
                            (update.progressFraction * 100f).toInt().coerceIn(0, 100)
                        } else {
                            0
                        }
                        _singleState.update {
                            it.copy(
                                progress = update.progressFraction,
                                etaSeconds = update.etaSeconds,
                                statusLine = update.statusLine,
                            )
                        }
                        emitServiceNotification(
                            title = "Downloading • ${titleHint.take(34)}",
                            detail = if (update.etaSeconds > 0L) {
                                "${update.statusLine} • ETA ${update.etaSeconds}s"
                            } else {
                                update.statusLine
                            },
                            progressPct = pct,
                            indeterminate = update.progressFraction < 0f,
                        )
                    },
                )

                val triggerAdBreak = recordCompletedDownload(appCtx)

                _singleState.update {
                    it.copy(
                        isDownloading = false,
                        progress = 1f,
                        etaSeconds = 0L,
                        statusLine = "Saved to Gallery (${saved.locationLabel})",
                        savedResult = saved,
                        errorMessage = null,
                        showAuthPromptOnError = false,
                    )
                }

                AssistantWorkflowHub.onMediaDownloaded(
                    context = appCtx,
                    title = titleHint.ifBlank { saved.displayName },
                    sourceUrl = originalUrl,
                    fileName = saved.displayName,
                    locationLabel = saved.locationLabel,
                    sizeBytes = saved.sizeBytes,
                    isAudioOnly = quality.trackType == QualityTrackType.AUDIO,
                    description = description,
                )

                if (triggerAdBreak) {
                    Log.i(TAG, "3-download Smart Link ad break queued after single download.")
                }

                notifyIfAllWorkComplete("Saved ${saved.displayName} to Gallery")
            } catch (ce: CancellationException) {
                _singleState.update {
                    it.copy(
                        isDownloading = false,
                        progress = -1f,
                        statusLine = "Download cancelled",
                    )
                }
                notifyIfAllWorkComplete(null)
                throw ce
            } catch (t: Throwable) {
                val authNeeded = CookieSessionManager.isAuthOrRateLimitError(t.message)
                _singleState.update {
                    it.copy(
                        isDownloading = false,
                        progress = -1f,
                        errorMessage = formatFriendlyError(t),
                        showAuthPromptOnError = authNeeded,
                    )
                }
                notifyIfAllWorkComplete(null)
            } finally {
                if (activeSingleProcessId == processId) activeSingleProcessId = null
            }
        }
    }

    fun cancelSingleDownload() {
        activeSingleProcessId?.let { YoutubeDlMediaEngine.cancelDownload(it) }
        activeSingleProcessId = null
        singleJob?.cancel()
        singleJob = null
        _singleState.update {
            it.copy(
                isDownloading = false,
                progress = -1f,
                statusLine = "",
            )
        }
    }

    fun clearSingleSavedBanner() {
        _singleState.update { it.copy(savedResult = null, errorMessage = null, showAuthPromptOnError = false) }
    }

    fun stopBatchQueue(context: Context) {
        val appCtx = context.applicationContext
        smartLinkGateDeferred?.complete(Unit)
        smartLinkGateDeferred = null
        activeBatchProcessId?.let { YoutubeDlMediaEngine.cancelDownload(it) }
        activeBatchProcessId = null
        batchJob?.cancel()
        batchJob = null
        _batchState.update { state ->
            state.copy(
                isRunning = false,
                waitingForSmartLinkAd = false,
                items = state.items.map { item ->
                    if (item.status == BatchItemStatus.FETCHING_INFO || item.status == BatchItemStatus.DOWNLOADING) {
                        item.copy(
                            status = BatchItemStatus.CANCELLED,
                            statusDetail = "Stopped by user",
                        )
                    } else {
                        item
                    }
                },
            )
        }
        persistQueueToDisk(appCtx)
        notifyIfAllWorkComplete(null)
    }

    fun stopAllBackgroundDownloads(context: Context) {
        cancelSingleDownload()
        stopBatchQueue(context)
    }

    fun onSmartLinkAdCompleted(context: Context) {
        val appCtx = context.applicationContext
        persistPendingSmartLink(appCtx, pending = false)
        _batchState.update {
            it.copy(
                pendingSmartLinkAdBreak = false,
                waitingForSmartLinkAd = false,
            )
        }
        smartLinkGateDeferred?.complete(Unit)
        smartLinkGateDeferred = null
    }

    internal fun recordCompletedDownload(context: Context?): Boolean {
        var shouldTrigger = false
        _batchState.update { state ->
            val nextTotal = state.totalCompletedDownloads + 1
            shouldTrigger = nextTotal > 0 && nextTotal % AdMobConfig.DOWNLOADS_PER_REWARDED_AD == 0
            state.copy(
                totalCompletedDownloads = nextTotal,
                pendingSmartLinkAdBreak = if (shouldTrigger) true else state.pendingSmartLinkAdBreak,
            )
        }
        if (context != null) {
            val current = _batchState.value
            runCatching {
                context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putInt(KEY_COMPLETED_COUNT, current.totalCompletedDownloads)
                    .putBoolean(KEY_PENDING_SMART_LINK, current.pendingSmartLinkAdBreak)
                    .apply()
            }
        }
        return shouldTrigger
    }

    internal fun resetForTests(context: Context? = null) {
        smartLinkGateDeferred?.complete(Unit)
        smartLinkGateDeferred = null
        batchJob?.cancel()
        singleJob?.cancel()
        batchJob = null
        singleJob = null
        activeBatchProcessId = null
        activeSingleProcessId = null
        initialized.set(false)
        _batchState.value = BackgroundBatchState()
        _singleState.value = BackgroundSingleDownloadState()
        if (context != null) {
            runCatching { File(context.applicationContext.filesDir, QUEUE_FILE_NAME).delete() }
            runCatching {
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .apply()
            }
        }
    }

    private fun launchBatchWorkerIfNeeded(appCtx: Context) {
        if (batchJob?.isActive == true) return
        batchJob = scope.launch {
            _batchState.update { it.copy(isRunning = true) }
            var completedInThisRun = 0
            try {
                while (isActive) {
                    val nextItem = _batchState.value.items.firstOrNull {
                        it.status == BatchItemStatus.QUEUED
                    } ?: break

                    val summaryBefore = BatchQueueHelper.computeSummary(_batchState.value.items)
                    val itemNumber = (summaryBefore.completedCount + summaryBefore.failedCount + 1)
                        .coerceAtMost(summaryBefore.totalCount.coerceAtLeast(1))

                    val infoProcId = "clipper_batch_info_${UUID.randomUUID()}"
                    activeBatchProcessId = infoProcId
                    updateBatchItem(appCtx, nextItem.id) {
                        it.copy(
                            status = BatchItemStatus.FETCHING_INFO,
                            progress = -1f,
                            etaSeconds = -1L,
                            statusDetail = "Fetching info (background safe)...",
                            errorMessage = null,
                            requiresAuth = false,
                        )
                    }
                    emitServiceNotification(
                        title = "Batch $itemNumber/${summaryBefore.totalCount} • Fetching Info",
                        detail = nextItem.title ?: nextItem.sanitizedUrl,
                        progressPct = (summaryBefore.globalProgress * 100f).toInt().coerceIn(0, 99),
                        indeterminate = true,
                    )

                    var resolvedTitle: String? = nextItem.title
                    var resolvedDescription: String? = null
                    var authErrorFromInfo: Throwable? = null
                    try {
                        val info = YoutubeDlMediaEngine.fetchMediaMetadata(
                            context = appCtx,
                            rawUrl = nextItem.sanitizedUrl,
                            processId = infoProcId,
                            timeoutMs = METADATA_TIMEOUT_MS,
                        )
                        resolvedTitle = info.title
                        resolvedDescription = info.description
                    } catch (ce: CancellationException) {
                        YoutubeDlMediaEngine.cancelDownload(infoProcId)
                        updateBatchItem(appCtx, nextItem.id) {
                            it.copy(status = BatchItemStatus.CANCELLED, statusDetail = "Stopped by user")
                        }
                        throw ce
                    } catch (t: Throwable) {
                        YoutubeDlMediaEngine.cancelDownload(infoProcId)
                        if (CookieSessionManager.isAuthOrRateLimitError(t.message)) {
                            authErrorFromInfo = t
                        } else {
                            Log.w(TAG, "Metadata fallback to direct download for ${nextItem.sanitizedUrl}: ${t.message}")
                        }
                    } finally {
                        if (activeBatchProcessId == infoProcId) activeBatchProcessId = null
                    }

                    if (authErrorFromInfo != null) {
                        updateBatchItem(appCtx, nextItem.id) {
                            it.copy(
                                status = BatchItemStatus.FAILED,
                                progress = 0f,
                                etaSeconds = -1L,
                                statusDetail = "Authentication required",
                                errorMessage = formatFriendlyError(authErrorFromInfo),
                                requiresAuth = true,
                            )
                        }
                        continue
                    }

                    updateBatchItem(appCtx, nextItem.id) {
                        it.copy(
                            title = resolvedTitle ?: it.title,
                            status = BatchItemStatus.DOWNLOADING,
                            progress = 0f,
                            etaSeconds = -1L,
                            statusDetail = "Downloading in background...",
                        )
                    }

                    try {
                        val quality = BatchQueueHelper.presetToQualityOption(nextItem.preset)
                        val saved = executeDownloadWithStallWatchdog(
                            context = appCtx,
                            originalUrl = nextItem.sanitizedUrl,
                            quality = quality,
                            titleHint = resolvedTitle ?: "clipper_video",
                            processIdProvider = { id -> activeBatchProcessId = id },
                            onProgress = { update ->
                                updateBatchItem(appCtx, nextItem.id, persist = false) { currentItem ->
                                    currentItem.copy(
                                        progress = update.progressFraction,
                                        etaSeconds = update.etaSeconds,
                                        statusDetail = update.statusLine,
                                    )
                                }
                                val pct = if (update.progressFraction >= 0f) {
                                    (update.progressFraction * 100f).toInt().coerceIn(0, 100)
                                } else {
                                    0
                                }
                                emitServiceNotification(
                                    title = "Batch $itemNumber/${summaryBefore.totalCount} • ${pct}%",
                                    detail = resolvedTitle ?: update.statusLine,
                                    progressPct = pct,
                                    indeterminate = update.progressFraction < 0f,
                                )
                            },
                        )

                        completedInThisRun++
                        val hitThirdDownload = recordCompletedDownload(appCtx)

                        updateBatchItem(appCtx, nextItem.id) {
                            it.copy(
                                title = resolvedTitle ?: saved.displayName,
                                status = BatchItemStatus.COMPLETED,
                                progress = 1f,
                                etaSeconds = 0L,
                                statusDetail = "Saved to Gallery (${saved.locationLabel})",
                                savedResult = saved,
                                errorMessage = null,
                                requiresAuth = false,
                            )
                        }

                        AssistantWorkflowHub.onMediaDownloaded(
                            context = appCtx,
                            title = resolvedTitle ?: saved.displayName,
                            sourceUrl = nextItem.sanitizedUrl,
                            fileName = saved.displayName,
                            locationLabel = saved.locationLabel,
                            sizeBytes = saved.sizeBytes,
                            isAudioOnly = quality.trackType == QualityTrackType.AUDIO,
                            description = resolvedDescription,
                        )

                        val hasMoreQueued = _batchState.value.items.any { it.status == BatchItemStatus.QUEUED }
                        if (hitThirdDownload && hasMoreQueued && AdMobManager.isAppInForeground.value) {
                            val gate = CompletableDeferred<Unit>()
                            smartLinkGateDeferred = gate
                            _batchState.update { it.copy(waitingForSmartLinkAd = true) }
                            emitServiceNotification(
                                title = "Ad Break • ${_batchState.value.totalCompletedDownloads} Downloaded",
                                detail = "Queue ready to continue right after ad",
                                progressPct = 100,
                                indeterminate = false,
                            )
                            val backgroundWatcher = scope.launch {
                                while (!gate.isCompleted) {
                                    delay(1_500L)
                                    if (!AdMobManager.isAppInForeground.value) {
                                        gate.complete(Unit)
                                    }
                                }
                            }
                            try {
                                gate.await()
                            } finally {
                                backgroundWatcher.cancel()
                                _batchState.update { it.copy(waitingForSmartLinkAd = false) }
                                if (smartLinkGateDeferred === gate) smartLinkGateDeferred = null
                            }
                        }
                    } catch (ce: CancellationException) {
                        updateBatchItem(appCtx, nextItem.id) {
                            it.copy(
                                status = BatchItemStatus.CANCELLED,
                                statusDetail = "Stopped by user",
                            )
                        }
                        throw ce
                    } catch (t: Throwable) {
                        val authNeeded = CookieSessionManager.isAuthOrRateLimitError(t.message)
                        updateBatchItem(appCtx, nextItem.id) {
                            it.copy(
                                status = BatchItemStatus.FAILED,
                                progress = 0f,
                                etaSeconds = -1L,
                                statusDetail = "Download failed",
                                errorMessage = formatFriendlyError(t),
                                requiresAuth = authNeeded,
                            )
                        }
                    } finally {
                        activeBatchProcessId = null
                    }
                }
            } finally {
                activeBatchProcessId = null
                _batchState.update { it.copy(isRunning = false, waitingForSmartLinkAd = false) }
                persistQueueToDisk(appCtx)
                val summaryMsg = if (completedInThisRun > 0) {
                    "$completedInThisRun download${if (completedInThisRun == 1) "" else "s"} saved to Gallery"
                } else {
                    null
                }
                notifyIfAllWorkComplete(summaryMsg)
            }
        }
    }

    private suspend fun executeDownloadWithStallWatchdog(
        context: Context,
        originalUrl: String,
        quality: MediaQualityOption,
        titleHint: String,
        processIdProvider: (String) -> Unit,
        onProgress: (DownloadProgressUpdate) -> Unit,
    ): SavedMediaResult {
        var lastError: Throwable? = null
        for (attempt in 1..2) {
            val procId = "clipper_dl_a${attempt}_${UUID.randomUUID()}"
            processIdProvider(procId)
            val lastHeartbeat = AtomicLong(System.currentTimeMillis())
            val stalledFlag = AtomicBoolean(false)

            val watchdog = scope.launch {
                while (isActive) {
                    delay(5_000L)
                    if (System.currentTimeMillis() - lastHeartbeat.get() > STALL_WATCHDOG_MS) {
                        stalledFlag.set(true)
                        YoutubeDlMediaEngine.cancelDownload(procId)
                        break
                    }
                }
            }

            try {
                return YoutubeDlMediaEngine.downloadMediaToDownloads(
                    context = context,
                    originalUrl = originalUrl,
                    quality = quality,
                    titleHint = titleHint,
                    processId = procId,
                    onProgress = { update ->
                        lastHeartbeat.set(System.currentTimeMillis())
                        onProgress(update)
                    },
                )
            } catch (ce: CancellationException) {
                YoutubeDlMediaEngine.cancelDownload(procId)
                throw ce
            } catch (t: Throwable) {
                YoutubeDlMediaEngine.cancelDownload(procId)
                lastError = if (stalledFlag.get()) {
                    java.net.SocketTimeoutException("Connection stalled in background (attempt $attempt/2).")
                } else {
                    t
                }
                if (CookieSessionManager.isAuthOrRateLimitError(t.message) || attempt >= 2) {
                    throw lastError
                }
                onProgress(
                    DownloadProgressUpdate(
                        progressFraction = -1f,
                        etaSeconds = -1L,
                        statusLine = "Reconnecting background stream (retry 2/2)...",
                    ),
                )
                delay(2_500L)
            } finally {
                watchdog.cancel()
            }
        }
        throw (lastError ?: IllegalStateException("Download failed."))
    }

    private fun updateBatchItem(
        context: Context,
        itemId: String,
        persist: Boolean = true,
        transform: (BatchQueueItem) -> BatchQueueItem,
    ) {
        _batchState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.id == itemId) transform(item) else item
                },
            )
        }
        if (persist) {
            persistQueueToDisk(context)
        }
    }

    private fun emitServiceNotification(
        title: String,
        detail: String,
        progressPct: Int,
        indeterminate: Boolean,
    ) {
        _batchState.update {
            it.copy(
                lastNotificationTitle = title,
                lastNotificationDetail = detail,
            )
        }
        statusListener?.invoke(title, detail, progressPct, indeterminate)
    }

    private fun notifyIfAllWorkComplete(summaryText: String?) {
        val stillRunning = _batchState.value.isRunning || _singleState.value.isDownloading
        if (!stillRunning) {
            completionListener?.invoke(summaryText.orEmpty())
        }
    }

    private fun persistPendingSmartLink(context: Context, pending: Boolean) {
        runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_PENDING_SMART_LINK, pending)
                .apply()
        }
    }

    private fun persistQueueToDisk(context: Context) {
        runCatching {
            val arr = JSONArray()
            _batchState.value.items.forEach { item ->
                val obj = JSONObject().apply {
                    put("id", item.id)
                    put("rawUrl", item.rawUrl)
                    put("sanitizedUrl", item.sanitizedUrl)
                    put("title", item.title ?: JSONObject.NULL)
                    put("preset", item.preset.name)
                    put("status", item.status.name)
                    put("progress", item.progress.toDouble())
                    put("statusDetail", item.statusDetail)
                    put("errorMessage", item.errorMessage ?: JSONObject.NULL)
                    put("requiresAuth", item.requiresAuth)
                    item.savedResult?.let { saved ->
                        put("savedUri", saved.uri.toString())
                        put("savedName", saved.displayName)
                        put("savedSize", saved.sizeBytes)
                        put("savedLocation", saved.locationLabel)
                    }
                }
                arr.put(obj)
            }
            val file = File(context.filesDir, QUEUE_FILE_NAME)
            file.writeText(arr.toString(), Charsets.UTF_8)
        }
    }

    internal fun loadQueueFromDisk(context: Context): List<BatchQueueItem> {
        val file = File(context.filesDir, QUEUE_FILE_NAME)
        if (!file.exists()) return emptyList()
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
        if (raw.isBlank()) return emptyList()
        val arr = JsonAutoRepair.parseArraySafe(raw) ?: return emptyList()
        val result = mutableListOf<BatchQueueItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val sanitized = obj.optString("sanitizedUrl", "").trim()
            if (sanitized.isBlank()) continue
            val preset = runCatching {
                BatchQualityPreset.valueOf(obj.optString("preset", BatchQualityPreset.BEST_MP4.name))
            }.getOrDefault(BatchQualityPreset.BEST_MP4)
            val status = runCatching {
                BatchItemStatus.valueOf(obj.optString("status", BatchItemStatus.QUEUED.name))
            }.getOrDefault(BatchItemStatus.QUEUED)
            val savedUriStr = obj.optString("savedUri", "")
            val savedResult = if (savedUriStr.isNotBlank()) {
                SavedMediaResult(
                    uri = Uri.parse(savedUriStr),
                    displayName = obj.optString("savedName", "Clipper_Video.mp4"),
                    sizeBytes = obj.optLong("savedSize", 0L),
                    locationLabel = obj.optString("savedLocation", "Movies/Clipper"),
                )
            } else null

            result += BatchQueueItem(
                id = obj.optString("id", UUID.randomUUID().toString()),
                rawUrl = obj.optString("rawUrl", sanitized),
                sanitizedUrl = sanitized,
                title = obj.optString("title", "").takeIf { it.isNotBlank() && it != "null" },
                preset = preset,
                status = status,
                progress = obj.optDouble("progress", 0.0).toFloat(),
                statusDetail = obj.optString("statusDetail", "Waiting in queue"),
                savedResult = savedResult,
                errorMessage = obj.optString("errorMessage", "").takeIf { it.isNotBlank() && it != "null" },
                requiresAuth = obj.optBoolean("requiresAuth", false),
            )
        }
        return result
    }

    private fun formatFriendlyError(t: Throwable): String {
        val raw = t.message?.trim().orEmpty()
        return when {
            raw.contains("Unable to resolve host", ignoreCase = true) ->
                "Network error: unable to reach server. Check internet connection."
            raw.contains("Unsupported URL", ignoreCase = true) ->
                "This URL is not recognized as a downloadable media page."
            raw.isNotBlank() -> raw.lines().lastOrNull { it.isNotBlank() }?.take(220) ?: raw.take(220)
            else -> "Could not download media URL."
        }
    }
}
