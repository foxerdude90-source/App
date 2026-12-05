package com.example.ui.features.vault

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.storage.formatByteSize
import com.example.core.vault.VaultCategory
import com.example.core.vault.VaultCryptoEngine
import com.example.core.vault.VaultRecord
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.ClipperAmber
import com.example.ui.theme.ClipperEmerald
import com.example.ui.theme.ClipperRose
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
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.importEncryptedPrivateFile(uri)
    }

    if (!state.isUnlocked) {
        VaultLockGate(
            isConfigured = state.isConfigured,
            isBusy = state.isBusy,
            errorMessage = state.errorMessage,
            statusBanner = state.statusBanner,
            onCreateVault = viewModel::createVault,
            onUnlockVault = viewModel::unlockVault,
            modifier = modifier,
        )
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
            .testTag("personal_vault_unlocked_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Unlocked Header & Quick Controls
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
                                text = "Encrypted Personal Vault",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = InkObsidian,
                            )
                            Text(
                                text = "AES-256-GCM • ${state.allRecords.size} encrypted record(s) offline",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )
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

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.toggleAddEditor(!state.showAddEditor) },
                            colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vault_add_record_button"),
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (state.showAddEditor) "Close Editor" else "Add Record")
                        }
                        OutlinedButton(
                            onClick = { filePicker.launch(arrayOf("*/*")) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("vault_encrypt_file_button"),
                        ) {
                            Icon(Icons.Filled.AttachFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Encrypt File")
                        }
                    }

                    if (state.isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ClipperIndigo)
                    state.errorMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = ClipperRose) }
                    state.statusBanner?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = ClipperEmerald) }
                }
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
                placeholder = { Text("Search passwords, IDs, warranties, receipts, notes...") },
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
                        text = "No records in this category yet. Tap Add Record to store encrypted passwords, IDs, warranties, receipts, or notes, or tap Encrypt File to lock private documents.",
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
                    revealed = record.id in state.revealedRecordIds,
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
    isBusy: Boolean,
    errorMessage: String?,
    statusBanner: String?,
    onCreateVault: (String, String) -> Unit,
    onUnlockVault: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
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
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Filled.EnhancedEncryption, contentDescription = null, tint = ClipperIndigo, modifier = Modifier.size(30.dp))
                    Column {
                        Text(
                            text = if (isConfigured) "Unlock Personal Vault" else "Create Encrypted Vault",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = InkObsidian,
                        )
                        Text(
                            text = "AES-256-GCM • PBKDF2-HMAC-SHA256 • 100% Offline",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkSlate,
                        )
                    }
                }

                Text(
                    text = if (isConfigured) {
                        "Enter your master PIN or passphrase to decrypt your notes, passwords, IDs, warranties, receipts, and private files in memory."
                    } else {
                        "Set a master PIN or passphrase (min 4 characters). It derives your 256-bit AES key locally and is never stored in plaintext."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSlate,
                )

                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it },
                    label = { Text("Master PIN or Passphrase") },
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
                        label = { Text("Confirm Passphrase") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vault_confirm_passphrase_input"),
                    )
                }

                if (isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ClipperIndigo)
                errorMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = ClipperRose) }
                statusBanner?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = ClipperIndigo) }

                Button(
                    onClick = {
                        if (isConfigured) onUnlockVault(pin) else onCreateVault(pin, confirmPin)
                    },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_submit_passphrase_button"),
                ) {
                    Text(if (isConfigured) "Decrypt & Unlock Vault" else "Initialize AES-256 Vault")
                }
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
                VaultCategory.entries.filter { it != VaultCategory.ALL && it != VaultCategory.PRIVATE_FILE }.forEach { c ->
                    FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c.label) })
                }
            }
            OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title (e.g., Passport, Laptop Warranty, Gmail)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
    revealed: Boolean,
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
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                    text = "Encrypted blob: ${record.attachmentDisplayName} (${formatByteSize(record.attachmentSizeBytes)})",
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
