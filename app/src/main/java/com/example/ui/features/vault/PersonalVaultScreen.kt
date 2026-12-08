package com.example.ui.features.vault

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.storage.formatByteSize
import com.example.core.vault.VaultCategory
import com.example.core.vault.VaultCryptoEngine
import com.example.core.vault.VaultLockFormat
import com.example.core.vault.VaultRecord
import com.example.core.vault.VaultSpace
import com.example.ui.theme.ClipperAmber
import com.example.ui.theme.ClipperCyan
import com.example.ui.theme.ClipperEmerald
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.ClipperRose
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite

@Composable
fun PersonalVaultScreen(
    viewModel: PersonalVaultViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 12),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importEncryptedMediaBatch(uris, VaultCategory.PHOTO)
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 6),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.importEncryptedMediaBatch(uris, VaultCategory.VIDEO)
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.importEncryptedPrivateFile(uri)
    }

    if (!state.isUnlocked) {
        VaultLockGate(
            isConfigured = state.isConfigured,
            activeFormat = state.lockFormat,
            isBusy = state.isBusy,
            errorMessage = state.errorMessage,
            statusBanner = state.statusBanner,
            onCreateVault = viewModel::createVault,
            onUnlockVault = viewModel::unlockVault,
            modifier = modifier,
        )
        return
    }

    // Full-screen in-memory decrypted photo viewer dialog
    val previewRecord = state.fullScreenPreviewRecord
    val previewBmp = state.fullScreenPreviewBitmap
    if (previewRecord != null && previewBmp != null) {
        Dialog(
            onDismissRequest = viewModel::closePhotoPreview,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.94f))
                    .padding(16.dp),
            ) {
                Image(
                    bitmap = previewBmp.asImageBitmap(),
                    contentDescription = previewRecord.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        onClick = { viewModel.restoreToGallery(previewRecord) },
                        shape = RoundedCornerShape(12.dp),
                        color = ClipperIndigo,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, tint = StudioWhite, modifier = Modifier.size(18.dp))
                            Text("Unhide", style = MaterialTheme.typography.labelMedium, color = StudioWhite)
                        }
                    }
                    IconButton(
                        onClick = viewModel::closePhotoPreview,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.16f)),
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close preview", tint = StudioWhite)
                    }
                }
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
            .testTag("personal_vault_unlocked_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Unlocked Header & Quick Media Hiding Actions (identical appearance in Real & Decoy space!)
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = StudioWhite,
                border = BorderStroke(1.dp, ClipperEmerald.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Filled.LockOpen, contentDescription = null, tint = ClipperEmerald)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Encrypted Private Vault",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = InkObsidian,
                            )
                            Text(
                                text = "AES-256-GCM • ${state.lockFormat.label} Lock • ${state.allRecords.size} hidden item(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )
                        }
                        // Security / Fake PIN config only shown in Real Vault space (plausible deniability!)
                        if (state.activeSpace == VaultSpace.REAL) {
                            IconButton(
                                onClick = { viewModel.toggleSecuritySettings(!state.showSecuritySettings) },
                                modifier = Modifier.testTag("vault_security_settings_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Shield,
                                    contentDescription = "Lock & Fake PIN settings",
                                    tint = if (state.showSecuritySettings) ClipperIndigo else InkSlate,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = viewModel::lockVault,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("vault_lock_button"),
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Lock")
                        }
                    }

                    // Primary Hide Media Row: Photos & Videos
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vault_hide_photos_button"),
                        ) {
                            Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Hide Photos")
                        }
                        Button(
                            onClick = {
                                videoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ClipperCyan),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vault_hide_videos_button"),
                        ) {
                            Icon(Icons.Filled.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Hide Videos")
                        }
                    }

                    // Secondary Row: Hide Any File + Add Secret Note/Password
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { filePicker.launch(arrayOf("*/*")) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vault_encrypt_file_button"),
                        ) {
                            Icon(Icons.Filled.AttachFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Hide File")
                        }
                        OutlinedButton(
                            onClick = { viewModel.toggleAddEditor(!state.showAddEditor) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vault_add_record_button"),
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.showAddEditor) "Close Note" else "Secret Note")
                        }
                    }

                    if (state.isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ClipperIndigo)
                    state.errorMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = ClipperRose) }
                    state.statusBanner?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = ClipperEmerald) }
                }
            }
        }

        if (state.showSecuritySettings && state.activeSpace == VaultSpace.REAL) {
            item {
                VaultSecuritySettingsCard(
                    currentFormat = state.lockFormat,
                    hasDecoyLock = state.hasDecoyLock,
                    isBusy = state.isBusy,
                    onSaveDecoySecret = viewModel::configureDecoySecret,
                    onRemoveDecoy = viewModel::removeDecoyLock,
                    onChangeRealLock = viewModel::changeRealLock,
                    onClose = { viewModel.toggleSecuritySettings(false) },
                )
            }
        }

        if (state.showAddEditor) {
            item {
                VaultRecordEditorCard(
                    onSave = viewModel::addRecord,
                )
            }
        }

        // Offline Encrypted Search
        item {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::updateSearchQuery,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search vault") },
                placeholder = { Text("Search hidden photos, videos, files, passwords...") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vault_search_input"),
            )
        }

        // Category Filter Row
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                VaultCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = state.selectedCategory == cat,
                        onClick = { viewModel.selectCategory(cat) },
                        label = { Text(cat.label) },
                        modifier = Modifier.testTag("vault_cat_${cat.name.lowercase()}"),
                    )
                }
            }
        }

        if (state.visibleRecords.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = StudioWhite,
                    border = BorderStroke(1.dp, StudioBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Nothing hidden in this category yet. Tap Hide Photos, Hide Videos, or Hide File to encrypt media into private AES-256 storage invisible to your gallery.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(state.visibleRecords, key = { it.id }) { record ->
                VaultRecordCard(
                    record = record,
                    thumbnail = state.decryptedThumbnails[record.id],
                    revealed = record.id in state.revealedRecordIds,
                    onOpenPreview = { viewModel.openPhotoPreview(record) },
                    onRestoreToGallery = { viewModel.restoreToGallery(record) },
                    onToggleReveal = { viewModel.toggleRevealSecret(record.id) },
                    onCopySecret = { value -> clipboard.setText(AnnotatedString(value)) },
                    onDelete = { viewModel.deleteRecord(record) },
                )
            }
        }
    }
}

@Composable
private fun VaultLockGate(
    isConfigured: Boolean,
    activeFormat: VaultLockFormat,
    isBusy: Boolean,
    errorMessage: String?,
    statusBanner: String?,
    onCreateVault: (String, String, VaultLockFormat, String?) -> Unit,
    onUnlockVault: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var chosenFormat by remember(activeFormat, isConfigured) {
        mutableStateOf(if (isConfigured) activeFormat else VaultLockFormat.PIN_NUMERIC)
    }

    // Unlock / Setup states
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var isConfirmStage by remember { mutableStateOf(false) }

    var patternDots by remember { mutableStateOf<List<Int>>(emptyList()) }
    var firstPatternToken by remember { mutableStateOf<String?>(null) }

    var showOptionalDecoy by remember { mutableStateOf(false) }
    var decoySecret by remember { mutableStateOf("") }
    var decoyPatternDots by remember { mutableStateOf<List<Int>>(emptyList()) }

    val hasError = errorMessage != null

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
            .testTag("personal_vault_lock_screen"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = StudioWhite,
            border = BorderStroke(1.dp, StudioBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Filled.EnhancedEncryption, contentDescription = null, tint = ClipperIndigo, modifier = Modifier.size(30.dp))
                    Column {
                        Text(
                            text = if (isConfigured) "Unlock Private Vault" else "Create Private Vault",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = InkObsidian,
                        )
                        Text(
                            text = "AES-256-GCM • PBKDF2-SHA256 • Impossible to open without key",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkSlate,
                        )
                    }
                }

                // During initial vault creation, let user choose ANY lock format (PIN / 3x3 Pattern / Password)
                if (!isConfigured) {
                    VaultLockFormatSelector(
                        selected = chosenFormat,
                        onSelect = { fmt ->
                            chosenFormat = fmt
                            pin = ""
                            confirmPin = ""
                            isConfirmStage = false
                            patternDots = emptyList()
                            firstPatternToken = null
                            decoySecret = ""
                            decoyPatternDots = emptyList()
                        },
                    )
                }

                when (chosenFormat) {
                    VaultLockFormat.PIN_NUMERIC -> {
                        if (isConfigured) {
                            VaultNumericPinPad(
                                pin = pin,
                                label = "Enter your Vault PIN",
                                isError = hasError,
                                submitLabel = "Decrypt & Unlock Vault",
                                onPinChange = { pin = it },
                                onSubmit = {
                                    onUnlockVault(pin)
                                    pin = ""
                                },
                            )
                        } else {
                            VaultNumericPinPad(
                                pin = if (!isConfirmStage) pin else confirmPin,
                                label = if (!isConfirmStage) "Choose a 4–8 digit Real Vault PIN" else "Confirm your Real Vault PIN",
                                isError = hasError,
                                submitLabel = if (!isConfirmStage) "Next: Confirm PIN" else "Initialize AES-256 Vault",
                                onPinChange = { next ->
                                    if (!isConfirmStage) pin = next else confirmPin = next
                                },
                                onSubmit = {
                                    if (!isConfirmStage) {
                                        isConfirmStage = true
                                    } else {
                                        onCreateVault(pin, confirmPin, VaultLockFormat.PIN_NUMERIC, decoySecret.takeIf { showOptionalDecoy })
                                    }
                                },
                            )
                            if (isConfirmStage) {
                                OutlinedButton(
                                    onClick = {
                                        isConfirmStage = false
                                        confirmPin = ""
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text("Change First PIN")
                                }
                            }
                        }
                    }

                    VaultLockFormat.PATTERN_3X3 -> {
                        Text(
                            text = when {
                                isConfigured -> "Draw your 3×3 unlock pattern (min 4 dots)"
                                firstPatternToken == null -> "Draw your Real Vault pattern (min 4 dots)"
                                else -> "Draw the same pattern again to confirm"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = if (hasError) ClipperRose else InkSlate,
                        )
                        VaultPatternLockCanvas(
                            selectedDots = patternDots,
                            isError = hasError,
                            onPatternChanged = { patternDots = it },
                            onPatternCompleted = { dots ->
                                if (dots.size < 4) return@VaultPatternLockCanvas
                                val token = VaultCryptoEngine.encodePatternSecret(dots)
                                if (isConfigured) {
                                    onUnlockVault(token)
                                    patternDots = emptyList()
                                } else if (firstPatternToken == null) {
                                    firstPatternToken = token
                                    patternDots = emptyList()
                                } else {
                                    onCreateVault(
                                        firstPatternToken!!,
                                        token,
                                        VaultLockFormat.PATTERN_3X3,
                                        decoySecret.takeIf { showOptionalDecoy },
                                    )
                                    patternDots = emptyList()
                                }
                            },
                        )
                        if (!isConfigured && firstPatternToken != null) {
                            OutlinedButton(
                                onClick = {
                                    firstPatternToken = null
                                    patternDots = emptyList()
                                },
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("Redraw Pattern")
                            }
                        }
                    }

                    VaultLockFormat.PASSWORD -> {
                        OutlinedTextField(
                            value = pin,
                            onValueChange = { pin = it },
                            label = { Text("Master Password / Passphrase") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("vault_passphrase_input"),
                        )
                        if (!isConfigured) {
                            OutlinedTextField(
                                value = confirmPin,
                                onValueChange = { confirmPin = it },
                                label = { Text("Confirm Master Password") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("vault_confirm_passphrase_input"),
                            )
                        }
                        Button(
                            onClick = {
                                if (isConfigured) {
                                    onUnlockVault(pin)
                                } else {
                                    onCreateVault(pin, confirmPin, VaultLockFormat.PASSWORD, decoySecret.takeIf { showOptionalDecoy })
                                }
                            },
                            enabled = !isBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("vault_submit_passphrase_button"),
                        ) {
                            Text(if (isConfigured) "Decrypt & Unlock Vault" else "Initialize AES-256 Vault")
                        }
                    }
                }

                // Optional Fake / Decoy Lock setup right during onboarding!
                if (!isConfigured) {
                    OutlinedButton(
                        onClick = { showOptionalDecoy = !showOptionalDecoy },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_setup_toggle_decoy_button"),
                    ) {
                        Icon(Icons.Filled.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (showOptionalDecoy) "Hide Fake/Decoy Lock Option" else "+ Add Optional Fake / Decoy ${chosenFormat.label}")
                    }
                    if (showOptionalDecoy) {
                        if (chosenFormat == VaultLockFormat.PATTERN_3X3) {
                            Text(
                                text = "Draw a separate Fake/Decoy pattern (optional)",
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSlate,
                            )
                            VaultPatternLockCanvas(
                                selectedDots = decoyPatternDots,
                                isError = false,
                                onPatternChanged = { decoyPatternDots = it },
                                onPatternCompleted = { dots ->
                                    if (dots.size >= 4) decoySecret = VaultCryptoEngine.encodePatternSecret(dots)
                                },
                                modifier = Modifier.widthIn(max = 200.dp),
                            )
                        } else {
                            OutlinedTextField(
                                value = decoySecret,
                                onValueChange = { raw ->
                                    decoySecret = if (chosenFormat == VaultLockFormat.PIN_NUMERIC) {
                                        raw.filter { it.isDigit() }.take(8)
                                    } else {
                                        raw
                                    }
                                },
                                label = { Text("Optional Fake / Decoy ${chosenFormat.label}") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("vault_setup_decoy_input"),
                            )
                        }
                    }
                }

                if (isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ClipperIndigo)
                errorMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = ClipperRose) }
                statusBanner?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = ClipperIndigo) }
            }
        }
    }
}

@Composable
private fun VaultRecordEditorCard(
    onSave: (VaultCategory, String, String, String, String, String, String, String) -> Unit,
) {
    var category by remember { mutableStateOf(VaultCategory.PASSWORD) }
    var title by remember { mutableStateOf("") }
    var subtitle by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var refNum by remember { mutableStateOf("") }
    var expiry by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    val strength = remember(secret) { VaultCryptoEngine.evaluatePasswordStrength(secret) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = StudioWhite,
        border = BorderStroke(1.dp, ClipperIndigo.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("New Encrypted Record", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                VaultCategory.entries.filter {
                    it != VaultCategory.ALL && it != VaultCategory.PHOTO && it != VaultCategory.VIDEO && it != VaultCategory.PRIVATE_FILE
                }.forEach { c ->
                    FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c.label) })
                }
            }
            OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title (e.g., Passport, Recovery Key, Note)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = subtitle, onValueChange = { subtitle = it }, label = { Text("Username / Issuer / Store") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = secret,
                    onValueChange = { secret = it },
                    label = { Text("Secret / Password / ID Number") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { secret = VaultCryptoEngine.generateStrongPassword(18) }) {
                    Icon(Icons.Filled.Password, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Gen")
                }
            }
            if (secret.isNotEmpty()) {
                Text(
                    text = "Strength: ${strength.label} (${strength.entropyBits.toInt()} bits)",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (strength.score01 >= 0.55f) ClipperEmerald else ClipperAmber,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = refNum, onValueChange = { refNum = it }, label = { Text("Serial / Order #") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = expiry, onValueChange = { expiry = it }, label = { Text("Expiry YYYY-MM-DD") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Encrypted notes / details") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = tags, onValueChange = { tags = it }, label = { Text("Tags (comma separated)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(
                onClick = { onSave(category, title, subtitle, secret, refNum, expiry, notes, tags) },
                colors = ButtonDefaults.buttonColors(containerColor = ClipperEmerald),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Encrypt & Save Record")
            }
        }
    }
}

@Composable
private fun VaultRecordCard(
    record: VaultRecord,
    thumbnail: Bitmap?,
    revealed: Boolean,
    onOpenPreview: () -> Unit,
    onRestoreToGallery: () -> Unit,
    onToggleReveal: () -> Unit,
    onCopySecret: (String) -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = StudioWhite,
        border = BorderStroke(1.dp, StudioBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Decrypted in-memory thumbnail for hidden Photos & Videos
                if (thumbnail != null) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(InkObsidian)
                            .clickable(enabled = record.category == VaultCategory.PHOTO) { onOpenPreview() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = thumbnail.asImageBitmap(),
                            contentDescription = record.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (record.category == VaultCategory.VIDEO) {
                            Icon(
                                imageVector = Icons.Filled.PlayCircleOutline,
                                contentDescription = "Hidden video",
                                tint = StudioWhite,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.category.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = ClipperIndigo,
                    )
                    Text(
                        text = record.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                    )
                }

                if (record.attachmentBlobId.isNotBlank()) {
                    IconButton(onClick = onRestoreToGallery) {
                        Icon(Icons.Filled.Download, contentDescription = "Unhide and restore to gallery", tint = ClipperEmerald)
                    }
                }
                if (record.secretValue.isNotBlank()) {
                    IconButton(onClick = onToggleReveal) {
                        Icon(
                            imageVector = if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = "Toggle secret visibility",
                        )
                    }
                    IconButton(onClick = { onCopySecret(record.secretValue) }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "Copy secret", tint = ClipperIndigo)
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete record", tint = ClipperRose)
                }
            }
            if (record.subtitleOrAccount.isNotBlank()) {
                Text(record.subtitleOrAccount, style = MaterialTheme.typography.bodySmall, color = InkSlate)
            }
            if (record.secretValue.isNotBlank()) {
                Surface(shape = RoundedCornerShape(8.dp), color = ClipperIndigoSoft) {
                    Text(
                        text = if (revealed) record.secretValue else "••••••••••••••",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
            if (record.referenceNumber.isNotBlank() || record.expiryDateIso.isNotBlank()) {
                Text(
                    text = buildString {
                        if (record.referenceNumber.isNotBlank()) append("Ref: ${record.referenceNumber}")
                        if (record.referenceNumber.isNotBlank() && record.expiryDateIso.isNotBlank()) append("  •  ")
                        if (record.expiryDateIso.isNotBlank()) append("Expires: ${record.expiryDateIso}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = ClipperAmber,
                )
            }
            if (record.attachmentDisplayName.isNotBlank()) {
                Text(
                    text = "AES-256 Blob: ${record.attachmentDisplayName} (${formatByteSize(record.attachmentSizeBytes)})",
                    style = MaterialTheme.typography.labelSmall,
                    color = ClipperEmerald,
                )
            }
            if (record.notes.isNotBlank()) {
                Text(record.notes, style = MaterialTheme.typography.bodySmall, color = InkSlate)
            }
            if (record.tags.isNotEmpty()) {
                Text(
                    text = record.tags.joinToString("  ") { "#$it" },
                    style = MaterialTheme.typography.labelSmall,
                    color = InkMuted,
                )
            }
        }
    }
}
