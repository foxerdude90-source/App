package com.example.ui.features.scanner

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.media.MediaStoreSaver
import com.example.core.media.SaveCategory
import com.example.core.media.SavedMediaResult
import com.example.core.scanner.DecodedScanResult
import com.example.core.scanner.QrEcLevel
import com.example.core.scanner.ScannableCodeEngine
import com.example.core.scanner.ScannableContentType
import com.example.core.scanner.ScannableFormat
import com.example.core.scanner.ScannableHistoryEntry
import com.example.core.scanner.ScannablePalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

enum class ScannerStudioTab(val label: String) {
    CREATE("Make Scannable"),
    SCAN("Live Scanner"),
}

data class ScannerStudioUiState(
    val activeTab: ScannerStudioTab = ScannerStudioTab.CREATE,
    // Generator State
    val contentType: ScannableContentType = ScannableContentType.LINK,
    val format: ScannableFormat = ScannableFormat.QR_CODE,
    val ecLevel: QrEcLevel = QrEcLevel.MEDIUM,
    val palette: ScannablePalette = ScannablePalette.CLASSIC,
    val exportSizePx: Int = 1024,
    val captionText: String = "",
    // Form Inputs
    val primaryInput: String = "https://videodownloader.docscraftpro.online",
    val wifiSsid: String = "",
    val wifiPassword: String = "",
    val wifiSecurity: String = "WPA",
    val contactName: String = "",
    val contactPhone: String = "",
    val contactEmail: String = "",
    val contactOrg: String = "",
    val emailTo: String = "",
    val emailSubject: String = "",
    val emailBody: String = "",
    val phoneNumber: String = "",
    val smsMessage: String = "",
    val geoLat: String = "",
    val geoLng: String = "",
    // Live Rendered Preview
    val compiledPayload: String = "",
    val previewBitmap: Bitmap? = null,
    val isRoundTripVerified: Boolean = false,
    val contrastRatio: Double = 18.0,
    val generatorError: String? = null,
    val savedResult: SavedMediaResult? = null,
    val isBusy: Boolean = false,
    // Scanner State
    val isCameraActive: Boolean = false,
    val torchEnabled: Boolean = false,
    val lastScanResult: DecodedScanResult? = null,
    val scannerError: String? = null,
    // History
    val history: List<ScannableHistoryEntry> = emptyList(),
)

class ScannerStudioViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(ScannerStudioUiState())
    val uiState: StateFlow<ScannerStudioUiState> = _uiState.asStateFlow()

    private var previewJob: Job? = null
    private var lastCameraHitText: String = ""
    private var lastCameraHitMs: Long = 0L

    init {
        loadHistory()
        regeneratePreview(debounceMs = 0L)
    }

    fun selectTab(tab: ScannerStudioTab) {
        _uiState.update {
            it.copy(
                activeTab = tab,
                isCameraActive = if (tab == ScannerStudioTab.CREATE) false else it.isCameraActive,
                scannerError = null,
            )
        }
    }

    fun selectContentType(type: ScannableContentType) {
        _uiState.update { state ->
            val nextFormat = if (type != ScannableContentType.TEXT_OR_CODE && type != ScannableContentType.LINK && !state.format.is2D) {
                ScannableFormat.QR_CODE
            } else {
                state.format
            }
            state.copy(contentType = type, format = nextFormat, savedResult = null)
        }
        regeneratePreview()
    }

    fun selectFormat(format: ScannableFormat) {
        _uiState.update { it.copy(format = format, savedResult = null) }
        regeneratePreview(debounceMs = 0L)
    }

    fun selectEcLevel(level: QrEcLevel) {
        _uiState.update { it.copy(ecLevel = level, savedResult = null) }
        regeneratePreview(debounceMs = 0L)
    }

    fun selectPalette(palette: ScannablePalette) {
        _uiState.update { it.copy(palette = palette, savedResult = null) }
        regeneratePreview(debounceMs = 0L)
    }

    fun selectExportSize(sizePx: Int) {
        _uiState.update { it.copy(exportSizePx = sizePx.coerceIn(512, 2048)) }
    }

    fun updateCaption(caption: String) {
        _uiState.update { it.copy(captionText = caption, savedResult = null) }
        regeneratePreview()
    }

    fun updatePrimaryInput(text: String) {
        _uiState.update { it.copy(primaryInput = text, savedResult = null) }
        regeneratePreview()
    }

    fun updateWifi(ssid: String? = null, pass: String? = null, sec: String? = null) {
        _uiState.update {
            it.copy(
                wifiSsid = ssid ?: it.wifiSsid,
                wifiPassword = pass ?: it.wifiPassword,
                wifiSecurity = sec ?: it.wifiSecurity,
                savedResult = null,
            )
        }
        regeneratePreview()
    }

    fun updateContact(name: String? = null, phone: String? = null, email: String? = null, org: String? = null) {
        _uiState.update {
            it.copy(
                contactName = name ?: it.contactName,
                contactPhone = phone ?: it.contactPhone,
                contactEmail = email ?: it.contactEmail,
                contactOrg = org ?: it.contactOrg,
                savedResult = null,
            )
        }
        regeneratePreview()
    }

    fun updateEmail(to: String? = null, subject: String? = null, body: String? = null) {
        _uiState.update {
            it.copy(
                emailTo = to ?: it.emailTo,
                emailSubject = subject ?: it.emailSubject,
                emailBody = body ?: it.emailBody,
                savedResult = null,
            )
        }
        regeneratePreview()
    }

    fun updatePhoneSms(phone: String? = null, sms: String? = null) {
        _uiState.update {
            it.copy(
                phoneNumber = phone ?: it.phoneNumber,
                smsMessage = sms ?: it.smsMessage,
                savedResult = null,
            )
        }
        regeneratePreview()
    }

    fun updateGeo(lat: String? = null, lng: String? = null) {
        _uiState.update {
            it.copy(
                geoLat = lat ?: it.geoLat,
                geoLng = lng ?: it.geoLng,
                savedResult = null,
            )
        }
        regeneratePreview()
    }

    fun saveScannablePngToGallery() {
        val state = _uiState.value
        val payload = compileCurrentPayload(state)
        if (payload.isBlank()) {
            _uiState.update { it.copy(generatorError = "Enter content first to generate a scannable image.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, generatorError = null, savedResult = null) }
            val tempFile = File(getApplication<Application>().cacheDir, "clipper_code_${System.currentTimeMillis()}.png")
            try {
                val saved = withContext(Dispatchers.IO) {
                    val hdBmp = ScannableCodeEngine.renderScannableBitmap(
                        rawPayload = payload,
                        format = state.format,
                        ecLevel = state.ecLevel,
                        palette = state.palette,
                        outputSizePx = state.exportSizePx,
                        caption = state.captionText,
                    )
                    try {
                        FileOutputStream(tempFile).use { out ->
                            hdBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                            out.flush()
                        }
                    } finally {
                        hdBmp.recycle()
                    }
                    MediaStoreSaver.saveFileToGallery(
                        context = getApplication(),
                        sourceFile = tempFile,
                        displayName = "clipper_${state.format.name.lowercase()}_${System.currentTimeMillis()}.png",
                        mimeType = "image/png",
                        category = SaveCategory.IMAGE,
                    )
                }
                appendHistory(
                    mode = "CREATED",
                    formatName = state.format.label,
                    payload = payload,
                    label = state.captionText.ifBlank { state.contentType.label },
                )
                _uiState.update { it.copy(isBusy = false, savedResult = saved) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, generatorError = e.message ?: "Export failed.") }
            } finally {
                tempFile.delete()
            }
        }
    }

    // --- Live Camera & Gallery Image Scanner ---

    fun setCameraActive(active: Boolean) {
        _uiState.update {
            it.copy(
                isCameraActive = active,
                torchEnabled = if (!active) false else it.torchEnabled,
                scannerError = null,
            )
        }
    }

    fun toggleTorch() {
        _uiState.update { it.copy(torchEnabled = !it.torchEnabled) }
    }

    fun onLiveCameraCodeDetected(result: DecodedScanResult) {
        val now = System.currentTimeMillis()
        if (result.rawText == lastCameraHitText && (now - lastCameraHitMs) < 1800L) return
        lastCameraHitText = result.rawText
        lastCameraHitMs = now
        _uiState.update {
            it.copy(
                lastScanResult = result,
                scannerError = null,
                isCameraActive = false,
                torchEnabled = false,
            )
        }
        appendHistory("SCANNED", result.formatName, result.rawText, result.detectedKind)
    }

    fun scanFromGalleryImage(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, scannerError = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching { ScannableCodeEngine.decodeFromImageUri(getApplication(), uri) }.getOrNull()
            }
            if (result == null) {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        scannerError = "No QR code or barcode detected in that image. Try cropping closer or a sharper photo.",
                    )
                }
            } else {
                appendHistory("SCANNED", result.formatName, result.rawText, result.detectedKind)
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        lastScanResult = result,
                        scannerError = null,
                    )
                }
            }
        }
    }

    fun loadPayloadIntoGenerator(payload: String) {
        val isLink = payload.startsWith("http://", ignoreCase = true) || payload.startsWith("https://", ignoreCase = true)
        _uiState.update {
            it.copy(
                activeTab = ScannerStudioTab.CREATE,
                isCameraActive = false,
                contentType = if (isLink) ScannableContentType.LINK else ScannableContentType.TEXT_OR_CODE,
                format = ScannableFormat.QR_CODE,
                primaryInput = payload,
                savedResult = null,
            )
        }
        regeneratePreview(debounceMs = 0L)
    }

    fun clearHistory() {
        _uiState.update { it.copy(history = emptyList()) }
        viewModelScope.launch(Dispatchers.IO) {
            historyFile().delete()
        }
    }

    private fun regeneratePreview(debounceMs: Long = 110L) {
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            val s = _uiState.value
            val payload = compileCurrentPayload(s)
            if (payload.isBlank()) {
                _uiState.update {
                    it.copy(
                        compiledPayload = "",
                        previewBitmap = null,
                        isRoundTripVerified = false,
                        generatorError = null,
                    )
                }
                return@launch
            }
            val contrast = ScannableCodeEngine.computeContrastRatio(s.palette.foregroundArgb, s.palette.backgroundArgb)
            val outcome = withContext(Dispatchers.Default) {
                runCatching {
                    val bmp = ScannableCodeEngine.renderScannableBitmap(
                        rawPayload = payload,
                        format = s.format,
                        ecLevel = s.ecLevel,
                        palette = s.palette,
                        outputSizePx = 560,
                        caption = s.captionText,
                    )
                    // Self-verify scannability on-device using ZXing MultiFormatReader!
                    val verifyBmp = ScannableCodeEngine.renderScannableBitmap(
                        rawPayload = payload,
                        format = s.format,
                        ecLevel = s.ecLevel,
                        palette = ScannablePalette.CLASSIC,
                        outputSizePx = 420,
                        caption = "",
                    )
                    val decoded = try {
                        ScannableCodeEngine.decodeFromBitmap(verifyBmp)
                    } finally {
                        verifyBmp.recycle()
                    }
                    val expected = ScannableCodeEngine.preparePayloadForFormat(payload, s.format)
                    val verified = decoded != null && decoded.rawText == expected
                    Triple(bmp, expected, verified)
                }
            }
            outcome.fold(
                onSuccess = { (bmp, normalized, verified) ->
                    _uiState.update {
                        it.copy(
                            compiledPayload = normalized,
                            previewBitmap = bmp,
                            isRoundTripVerified = verified,
                            contrastRatio = contrast,
                            generatorError = null,
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            compiledPayload = payload,
                            previewBitmap = null,
                            isRoundTripVerified = false,
                            contrastRatio = contrast,
                            generatorError = err.message ?: "Unsupported input for ${s.format.label}.",
                        )
                    }
                },
            )
        }
    }

    private fun compileCurrentPayload(s: ScannerStudioUiState): String = when (s.contentType) {
        ScannableContentType.LINK -> ScannableCodeEngine.buildLinkPayload(s.primaryInput)
        ScannableContentType.TEXT_OR_CODE -> s.primaryInput.trim()
        ScannableContentType.WIFI -> ScannableCodeEngine.buildWifiPayload(s.wifiSsid, s.wifiPassword, s.wifiSecurity)
        ScannableContentType.CONTACT -> ScannableCodeEngine.buildVCardPayload(s.contactName, s.contactPhone, s.contactEmail, s.contactOrg)
        ScannableContentType.EMAIL -> ScannableCodeEngine.buildEmailPayload(s.emailTo, s.emailSubject, s.emailBody)
        ScannableContentType.PHONE -> ScannableCodeEngine.buildPhoneOrSmsPayload(s.phoneNumber, s.smsMessage)
        ScannableContentType.GEO -> ScannableCodeEngine.buildGeoPayload(s.geoLat, s.geoLng)
    }

    private fun appendHistory(mode: String, formatName: String, payload: String, label: String) {
        val entry = ScannableHistoryEntry(
            id = UUID.randomUUID().toString(),
            mode = mode,
            formatName = formatName,
            payload = payload,
            label = label,
            timestampMs = System.currentTimeMillis(),
        )
        val next = (listOf(entry) + _uiState.value.history.filterNot { it.payload == payload && it.mode == mode }).take(25)
        _uiState.update { it.copy(history = next) }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val arr = JSONArray()
                next.forEach { e ->
                    arr.put(
                        JSONObject().apply {
                            put("id", e.id)
                            put("mode", e.mode)
                            put("formatName", e.formatName)
                            put("payload", e.payload)
                            put("label", e.label)
                            put("timestampMs", e.timestampMs)
                        },
                    )
                }
                historyFile().writeText(arr.toString(), Charsets.UTF_8)
            }
        }
    }

    private fun loadHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            val f = historyFile()
            if (!f.exists()) return@launch
            val loaded = runCatching {
                val arr = JSONArray(f.readText(Charsets.UTF_8))
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        add(
                            ScannableHistoryEntry(
                                id = o.optString("id"),
                                mode = o.optString("mode"),
                                formatName = o.optString("formatName"),
                                payload = o.optString("payload"),
                                label = o.optString("label"),
                                timestampMs = o.optLong("timestampMs"),
                            ),
                        )
                    }
                }
            }.getOrDefault(emptyList())
            _uiState.update { it.copy(history = loaded) }
        }
    }

    private fun historyFile(): File = File(getApplication<Application>().filesDir, "scanner_studio_history.json")
}
