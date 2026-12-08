package com.example.ui.features.scanner

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Verified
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.media.MediaStoreSaver
import com.example.core.scanner.QrEcLevel
import com.example.core.scanner.ScannableContentType
import com.example.core.scanner.ScannableFormat
import com.example.core.scanner.ScannablePalette
import com.example.ui.theme.ClipperCyan
import com.example.ui.theme.ClipperEmerald
import com.example.ui.theme.ClipperEmeraldSoft
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.ClipperRose
import com.example.ui.theme.ClipperRoseSoft
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite

@Composable
fun ScannerStudioScreen(
    viewModel: ScannerStudioViewModel,
    onSendUrlToDownloader: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var cameraPermissionDenied by remember { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        cameraPermissionDenied = !granted
        if (granted) viewModel.setCameraActive(true)
    }

    val photoScanPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.scanFromGalleryImage(uri)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
            .testTag("scanner_studio_screen"),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("scanner_studio_lazy_column"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Mode Switcher: Make Scannable | Live Scanner
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ScannerStudioTab.entries.forEach { tab ->
                        val selected = state.activeTab == tab
                        Surface(
                            onClick = { viewModel.selectTab(tab) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) ClipperIndigo else StudioWhite,
                            border = BorderStroke(1.dp, if (selected) ClipperIndigo else StudioBorder),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("scanner_tab_${tab.name.lowercase()}"),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = if (tab == ScannerStudioTab.CREATE) Icons.Filled.QrCode2 else Icons.Filled.QrCodeScanner,
                                    contentDescription = null,
                                    tint = if (selected) StudioWhite else InkObsidian,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = if (selected) StudioWhite else InkObsidian,
                                )
                            }
                        }
                    }
                }
            }

            if (state.activeTab == ScannerStudioTab.CREATE) {
                // 1. Live Real Scannable Preview Card
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = StudioWhite,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${state.format.label} Preview",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = InkObsidian,
                                )
                                if (state.isRoundTripVerified) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = ClipperEmeraldSoft,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(Icons.Filled.Verified, contentDescription = null, tint = ClipperEmerald, modifier = Modifier.size(14.dp))
                                            Text(
                                                text = "Verified Scannable",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = ClipperEmerald,
                                            )
                                        }
                                    }
                                }
                            }

                            val bmp = state.previewBitmap
                            if (bmp != null) {
                                Box(
                                    modifier = Modifier
                                        .widthIn(max = 260.dp)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color(state.palette.backgroundArgb))
                                        .padding(10.dp)
                                        .testTag("scanner_generated_preview"),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "Generated scannable ${state.format.label}",
                                        contentScale = ContentScale.Fit,
                                        filterQuality = FilterQuality.None,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()),
                                    )
                                }
                            } else {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = StudioSnow,
                                    border = BorderStroke(1.dp, StudioBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(140.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(16.dp)) {
                                        Text(
                                            text = state.generatorError ?: "Type any link, text, code, Wi-Fi, or contact below to generate a real scannable code.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (state.generatorError != null) ClipperRose else InkSlate,
                                        )
                                    }
                                }
                            }

                            if (state.isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ClipperIndigo)

                            state.savedResult?.let { saved ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = ClipperEmeraldSoft,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = ClipperEmerald, modifier = Modifier.size(18.dp))
                                        Text(
                                            text = "Saved ${saved.displayName} (${MediaStoreSaver.formatByteSize(saved.sizeBytes)})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ClipperEmerald,
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = viewModel::saveScannablePngToGallery,
                                    enabled = state.previewBitmap != null && !state.isBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("scanner_save_png_button"),
                                ) {
                                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Save HD PNG")
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (state.compiledPayload.isNotBlank()) {
                                            clipboard.setText(AnnotatedString(state.compiledPayload))
                                        }
                                    },
                                    enabled = state.compiledPayload.isNotBlank(),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.height(48.dp),
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy payload", modifier = Modifier.size(18.dp))
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (state.compiledPayload.isNotBlank()) {
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_TEXT, state.compiledPayload)
                                            }
                                            runCatching {
                                                context.startActivity(Intent.createChooser(shareIntent, "Share Scannable Payload"))
                                            }
                                        }
                                    },
                                    enabled = state.compiledPayload.isNotBlank(),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.height(48.dp),
                                ) {
                                    Icon(Icons.Filled.Share, contentDescription = "Share payload", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                // 2. Content Type & Dynamic Input Fields
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = StudioWhite,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("What to Convert into a Scannable Code", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ScannableContentType.entries.forEach { type ->
                                    FilterChip(
                                        selected = state.contentType == type,
                                        onClick = { viewModel.selectContentType(type) },
                                        label = { Text(type.label) },
                                        modifier = Modifier.testTag("scanner_content_${type.name.lowercase()}"),
                                    )
                                }
                            }

                            when (state.contentType) {
                                ScannableContentType.LINK -> {
                                    OutlinedTextField(
                                        value = state.primaryInput,
                                        onValueChange = viewModel::updatePrimaryInput,
                                        label = { Text("Any Website URL or Deep Link") },
                                        placeholder = { Text("https://example.com") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("scanner_primary_input"),
                                    )
                                }
                                ScannableContentType.TEXT_OR_CODE -> {
                                    OutlinedTextField(
                                        value = state.primaryInput,
                                        onValueChange = viewModel::updatePrimaryInput,
                                        label = { Text("Any Text, Code, Serial, JSON, or Note") },
                                        minLines = 3,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("scanner_primary_input"),
                                    )
                                }
                                ScannableContentType.WIFI -> {
                                    OutlinedTextField(
                                        value = state.wifiSsid,
                                        onValueChange = { viewModel.updateWifi(ssid = it) },
                                        label = { Text("Wi-Fi Network Name (SSID)") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    OutlinedTextField(
                                        value = state.wifiPassword,
                                        onValueChange = { viewModel.updateWifi(pass = it) },
                                        label = { Text("Wi-Fi Password") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf("WPA", "WEP", "nopass").forEach { sec ->
                                            FilterChip(
                                                selected = state.wifiSecurity == sec,
                                                onClick = { viewModel.updateWifi(sec = sec) },
                                                label = { Text(sec.uppercase()) },
                                            )
                                        }
                                    }
                                }
                                ScannableContentType.CONTACT -> {
                                    OutlinedTextField(value = state.contactName, onValueChange = { viewModel.updateContact(name = it) }, label = { Text("Full Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    OutlinedTextField(value = state.contactPhone, onValueChange = { viewModel.updateContact(phone = it) }, label = { Text("Phone Number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    OutlinedTextField(value = state.contactEmail, onValueChange = { viewModel.updateContact(email = it) }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    OutlinedTextField(value = state.contactOrg, onValueChange = { viewModel.updateContact(org = it) }, label = { Text("Company / Org") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                }
                                ScannableContentType.EMAIL -> {
                                    OutlinedTextField(value = state.emailTo, onValueChange = { viewModel.updateEmail(to = it) }, label = { Text("Recipient Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    OutlinedTextField(value = state.emailSubject, onValueChange = { viewModel.updateEmail(subject = it) }, label = { Text("Subject") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    OutlinedTextField(value = state.emailBody, onValueChange = { viewModel.updateEmail(body = it) }, label = { Text("Message Body") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                                }
                                ScannableContentType.PHONE -> {
                                    OutlinedTextField(value = state.phoneNumber, onValueChange = { viewModel.updatePhoneSms(phone = it) }, label = { Text("Phone Number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                    OutlinedTextField(value = state.smsMessage, onValueChange = { viewModel.updatePhoneSms(sms = it) }, label = { Text("Optional SMS Message (leave blank for Call)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                }
                                ScannableContentType.GEO -> {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(value = state.geoLat, onValueChange = { viewModel.updateGeo(lat = it) }, label = { Text("Latitude") }, singleLine = true, modifier = Modifier.weight(1f))
                                        OutlinedTextField(value = state.geoLng, onValueChange = { viewModel.updateGeo(lng = it) }, label = { Text("Longitude") }, singleLine = true, modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Barcode Format, Error Correction, Colors, Caption & HD Resolution
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = StudioWhite,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Code Format (1D & 2D Standards)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ScannableFormat.entries.forEach { fmt ->
                                    FilterChip(
                                        selected = state.format == fmt,
                                        onClick = { viewModel.selectFormat(fmt) },
                                        label = { Text(fmt.label) },
                                        modifier = Modifier.testTag("scanner_format_${fmt.name.lowercase()}"),
                                    )
                                }
                            }
                            Text(state.format.hint, style = MaterialTheme.typography.labelSmall, color = InkSlate)

                            if (state.format == ScannableFormat.QR_CODE) {
                                Text("Error Correction", style = MaterialTheme.typography.labelLarge, color = InkSlate)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    QrEcLevel.entries.forEach { lvl ->
                                        FilterChip(
                                            selected = state.ecLevel == lvl,
                                            onClick = { viewModel.selectEcLevel(lvl) },
                                            label = { Text(lvl.label) },
                                        )
                                    }
                                }
                            }

                            Text("High-Contrast Color Theme", style = MaterialTheme.typography.labelLarge, color = InkSlate)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ScannablePalette.entries.forEach { pal ->
                                    FilterChip(
                                        selected = state.palette == pal,
                                        onClick = { viewModel.selectPalette(pal) },
                                        leadingIcon = {
                                            Box(
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(pal.foregroundArgb)),
                                            )
                                        },
                                        label = { Text(pal.label) },
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = state.captionText,
                                onValueChange = viewModel::updateCaption,
                                label = { Text("Optional Label Under Code (printed on PNG)") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Export Size:", style = MaterialTheme.typography.labelLarge, color = InkSlate)
                                listOf(512, 1024, 2048).forEach { sz ->
                                    FilterChip(
                                        selected = state.exportSizePx == sz,
                                        onClick = { viewModel.selectExportSize(sz) },
                                        label = { Text("${sz}px") },
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // LIVE SCANNER TAB
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = StudioWhite,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = {
                                        if (state.isCameraActive) {
                                            viewModel.setCameraActive(false)
                                        } else {
                                            val granted = ContextCompat.checkSelfPermission(
                                                context,
                                                Manifest.permission.CAMERA,
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (granted) {
                                                viewModel.setCameraActive(true)
                                            } else {
                                                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (state.isCameraActive) ClipperRose else ClipperIndigo,
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("scanner_toggle_camera_button"),
                                ) {
                                    Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (state.isCameraActive) "Stop Camera" else "Live Camera Scan")
                                }

                                OutlinedButton(
                                    onClick = {
                                        photoScanPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                        )
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("scanner_scan_image_button"),
                                ) {
                                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Scan Image")
                                }
                            }

                            if (cameraPermissionDenied) {
                                Surface(shape = RoundedCornerShape(10.dp), color = ClipperRoseSoft) {
                                    Text(
                                        text = "Camera permission denied — grant Camera access for live scanning, or tap Scan Image to decode any QR/barcode photo.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ClipperRose,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }

                            if (state.isCameraActive) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(300.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color.Black),
                                ) {
                                    LiveBarcodeCameraPreview(
                                        torchEnabled = state.torchEnabled,
                                        onCodeDetected = viewModel::onLiveCameraCodeDetected,
                                        onCameraError = { viewModel.setCameraActive(false) },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    IconButton(
                                        onClick = viewModel::toggleTorch,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(10.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.55f)),
                                    ) {
                                        Icon(
                                            imageVector = if (state.torchEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                                            contentDescription = "Toggle flashlight",
                                            tint = StudioWhite,
                                        )
                                    }
                                }
                            }

                            if (state.isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ClipperCyan)
                            state.scannerError?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = ClipperRose)
                            }
                        }
                    }
                }

                // Decoded Result Card
                state.lastScanResult?.let { hit ->
                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = StudioWhite,
                            border = BorderStroke(1.dp, ClipperEmerald.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("scanner_decoded_result_card"),
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Decoded: ${hit.detectedKind}",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = ClipperEmerald,
                                    )
                                    Surface(shape = RoundedCornerShape(8.dp), color = ClipperIndigoSoft) {
                                        Text(
                                            text = hit.formatName,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = ClipperIndigo,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                                Surface(shape = RoundedCornerShape(10.dp), color = StudioSnow, modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = hit.rawText,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                                        color = InkObsidian,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(
                                        onClick = { clipboard.setText(AnnotatedString(hit.rawText)) },
                                        colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Copy")
                                    }
                                    if (hit.rawText.startsWith("http://", true) || hit.rawText.startsWith("https://", true)) {
                                        OutlinedButton(
                                            onClick = {
                                                runCatching {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(hit.rawText)))
                                                }
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Open")
                                        }
                                        if (onSendUrlToDownloader != null) {
                                            OutlinedButton(
                                                onClick = { onSendUrlToDownloader(hit.rawText) },
                                                shape = RoundedCornerShape(10.dp),
                                            ) {
                                                Text("Fetch")
                                            }
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = { viewModel.loadPayloadIntoGenerator(hit.rawText) },
                                        shape = RoundedCornerShape(10.dp),
                                    ) {
                                        Icon(Icons.Filled.Edit, contentDescription = "Re-encode", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Recent History (Shared across Create & Scan)
            if (state.history.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Recent Codes (${state.history.size})",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = InkObsidian,
                        )
                        IconButton(onClick = viewModel::clearHistory) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = "Clear history", tint = InkMuted)
                        }
                    }
                }
                items(state.history.take(8), key = { it.id }) { entry ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = StudioWhite,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.loadPayloadIntoGenerator(entry.payload) },
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (entry.mode == "SCANNED") ClipperEmeraldSoft else ClipperIndigoSoft,
                            ) {
                                Text(
                                    text = entry.formatName,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = if (entry.mode == "SCANNED") ClipperEmerald else ClipperIndigo,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.payload,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkObsidian,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${entry.mode} • ${entry.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = InkMuted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
