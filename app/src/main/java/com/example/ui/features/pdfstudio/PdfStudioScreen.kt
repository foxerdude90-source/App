package com.example.ui.features.pdfstudio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Scanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.pdfstudio.PdfStudioMode
import com.example.core.pdfstudio.SignaturePoint
import com.example.core.storage.formatByteSize
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.ClipperEmerald
import com.example.ui.theme.ClipperRose
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite

@Composable
fun PdfStudioScreen(
    viewModel: PdfStudioViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val singlePdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.loadPrimaryPdf(uri)
    }

    val multiPdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.addPdfsToMerge(uris)
    }

    val imageScanPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(30),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.convertImagesToPdf(uris)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow)
            .testTag("pdf_studio_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Mode Selector Header
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = StudioWhite,
                border = BorderStroke(1.dp, StudioBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, tint = ClipperIndigo)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Offline Document & PDF Studio",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = InkObsidian,
                            )
                            Text(
                                text = state.activePdf?.let {
                                    "${it.displayName} • ${it.pageCount} pages • ${formatByteSize(it.sizeBytes)}"
                                } ?: "Zero subscriptions • 100% offline local processing",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSlate,
                            )
                        }
                    }

                    if (state.mode != PdfStudioMode.MERGE && state.mode != PdfStudioMode.SCAN_CONVERT) {
                        Button(
                            onClick = { singlePdfPicker.launch(arrayOf("application/pdf")) },
                            colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pdf_studio_open_pdf_button"),
                        ) {
                            Text(if (state.activePdf == null) "Open PDF Document" else "Switch Active PDF")
                        }
                    }

                    if (state.isBusy) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ClipperIndigo)
                    }
                    state.errorMessage?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodySmall, color = ClipperRose)
                    }
                    state.lastResult?.let { res ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFECFDF5),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = ClipperEmerald)
                                Column {
                                    Text(res.displayName, style = MaterialTheme.typography.labelLarge, color = InkObsidian)
                                    Text("${res.detail}\nSaved: ${res.savedLocation}", style = MaterialTheme.typography.labelSmall, color = InkSlate)
                                }
                            }
                        }
                    } ?: state.statusMessage?.let { msg ->
                        Text(msg, style = MaterialTheme.typography.labelSmall, color = ClipperIndigo)
                    }
                }
            }
        }

        // Studio Modes Horizontal Chips
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PdfStudioMode.entries.forEach { m ->
                    FilterChip(
                        selected = state.mode == m,
                        onClick = { viewModel.selectMode(m) },
                        label = { Text(m.label) },
                        modifier = Modifier.testTag("pdf_mode_${m.name.lowercase()}"),
                    )
                }
            }
        }

        when (state.mode) {
            PdfStudioMode.ORGANIZE_ROTATE -> {
                if (state.pages.isEmpty()) {
                    item { PdfHintCard("Open a PDF above to reorder, rotate 90°, or delete pages visually.") }
                } else {
                    itemsIndexed(state.pages, key = { _, p -> p.id }) { idx, page ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = StudioWhite,
                            border = BorderStroke(1.dp, StudioBorder),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                page.thumbnail?.let { bmp ->
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "Page ${page.originalIndex + 1}",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .size(56.dp, 72.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.White)
                                            .graphicsLayer { rotationZ = page.rotationDegrees.toFloat() },
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Slot #${idx + 1} (Source Pg ${page.originalIndex + 1})", style = MaterialTheme.typography.labelLarge)
                                    Text("Rotation: ${page.rotationDegrees}°", style = MaterialTheme.typography.labelSmall, color = InkMuted)
                                }
                                IconButton(onClick = { viewModel.movePage(idx, -1) }) {
                                    Icon(Icons.Filled.ArrowUpward, contentDescription = "Move up")
                                }
                                IconButton(onClick = { viewModel.movePage(idx, 1) }) {
                                    Icon(Icons.Filled.ArrowDownward, contentDescription = "Move down")
                                }
                                IconButton(onClick = { viewModel.rotatePage90(idx) }) {
                                    Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = "Rotate 90")
                                }
                                IconButton(onClick = { viewModel.removePage(idx) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Remove page", tint = ClipperRose)
                                }
                            }
                        }
                    }
                    item {
                        Button(
                            onClick = viewModel::exportOrganizedPdf,
                            colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Export Reordered & Rotated PDF (${state.pages.size} pages)")
                        }
                    }
                }
            }

            PdfStudioMode.MERGE -> {
                item {
                    Button(
                        onClick = { multiPdfPicker.launch(arrayOf("application/pdf")) },
                        colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Add PDFs to Merge Queue (${state.mergeQueue.size})")
                    }
                }
                itemsIndexed(state.mergeQueue) { idx, doc ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = StudioWhite,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${idx + 1}. ${doc.displayName}", style = MaterialTheme.typography.labelLarge)
                                Text("${doc.pageCount} pages · ${formatByteSize(doc.sizeBytes)}", style = MaterialTheme.typography.labelSmall, color = InkMuted)
                            }
                            IconButton(onClick = { viewModel.removeMergePdf(idx) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Remove", tint = ClipperRose)
                            }
                        }
                    }
                }
                if (state.mergeQueue.size >= 2) {
                    item {
                        Button(
                            onClick = viewModel::executeMergePdfs,
                            colors = ButtonDefaults.buttonColors(containerColor = ClipperEmerald),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Merge ${state.mergeQueue.size} PDFs Offline")
                        }
                    }
                }
            }

            PdfStudioMode.SPLIT -> {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = StudioWhite,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Split PDF by Page Range", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                            OutlinedTextField(
                                value = state.pageRangeInput,
                                onValueChange = viewModel::updatePageRangeInput,
                                label = { Text("Pages (e.g. 1-3, 5)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                onClick = viewModel::executeSplitPdf,
                                enabled = state.activePdf != null,
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Export Split PDF")
                            }
                        }
                    }
                }
            }

            PdfStudioMode.COMPRESS -> {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = StudioWhite,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Offline PDF Compressor", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                            Text("JPEG Quality: ${state.compressQuality}%", style = MaterialTheme.typography.labelMedium)
                            Slider(
                                value = state.compressQuality.toFloat(),
                                onValueChange = { viewModel.setCompressQuality(it.toInt()) },
                                valueRange = 30f..90f,
                            )
                            Text("Max Render Edge: ${state.compressMaxEdge} px", style = MaterialTheme.typography.labelMedium)
                            Slider(
                                value = state.compressMaxEdge.toFloat(),
                                onValueChange = { viewModel.setCompressMaxEdge(it.toInt()) },
                                valueRange = 600f..1400f,
                            )
                            Button(
                                onClick = viewModel::executeCompressPdf,
                                enabled = state.activePdf != null,
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Compress & Save PDF")
                            }
                        }
                    }
                }
            }

            PdfStudioMode.ANNOTATE_SIGN -> {
                item {
                    PdfAnnotateAndSignCard(
                        state = state,
                        onPageNumChange = viewModel::setAnnotatePageNumber,
                        onStampTextChange = viewModel::updateStampText,
                        onStrokeFinished = viewModel::addSignatureStroke,
                        onClearSignature = viewModel::clearSignature,
                        onExportSigned = viewModel::executeSignAndAnnotate,
                    )
                }
            }

            PdfStudioMode.EXTRACT_IMAGES -> {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = StudioWhite,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Extract PDF Pages as Lossless PNGs", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                            OutlinedTextField(
                                value = state.pageRangeInput,
                                onValueChange = viewModel::updatePageRangeInput,
                                label = { Text("Pages to extract (leave blank for all)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                onClick = viewModel::executeExtractImages,
                                enabled = state.activePdf != null,
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Extract Images to Gallery")
                            }
                        }
                    }
                }
            }

            PdfStudioMode.SCAN_CONVERT -> {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = StudioWhite,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Filled.Scanner, contentDescription = null, tint = ClipperIndigo)
                                Text("Images → Multi-Page A4 PDF", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                            }
                            Button(
                                onClick = {
                                    imageScanPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pdf_convert_images_button"),
                            ) {
                                Text("Pick Document Photos to Convert to PDF")
                            }
                        }
                    }
                }
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = StudioWhite,
                        border = BorderStroke(1.dp, StudioBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Text / Notes → Clean A4 PDF", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                            OutlinedTextField(
                                value = state.textDocTitle,
                                onValueChange = viewModel::updateTextDocTitle,
                                label = { Text("Document title") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = state.textDocBody,
                                onValueChange = viewModel::updateTextDocBody,
                                label = { Text("Paste or write content to convert into paginated PDF...") },
                                minLines = 4,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                onClick = viewModel::convertTextToPdf,
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperEmerald),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Convert Text to PDF Offline")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfAnnotateAndSignCard(
    state: PdfStudioUiState,
    onPageNumChange: (Int) -> Unit,
    onStampTextChange: (String) -> Unit,
    onStrokeFinished: (List<SignaturePoint>) -> Unit,
    onClearSignature: () -> Unit,
    onExportSigned: () -> Unit,
) {
    val activeStroke = remember { mutableStateListOf<SignaturePoint>() }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = StudioWhite,
        border = BorderStroke(1.dp, StudioBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Draw, contentDescription = null, tint = ClipperIndigo)
                Text("Add Annotation Stamp & Signature", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            }
            OutlinedTextField(
                value = state.annotatePageNumber.toString(),
                onValueChange = { it.toIntOrNull()?.let(onPageNumChange) },
                label = { Text("Target Page Number (1..${state.activePdf?.pageCount ?: 1})") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.stampText,
                onValueChange = onStampTextChange,
                label = { Text("Annotation / Stamp Text") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Draw Handwritten Signature Below", style = MaterialTheme.typography.labelMedium, color = InkSlate)
                OutlinedButton(onClick = onClearSignature) { Text("Clear Pad") }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White)
                    .padding(2.dp),
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFFF8FAFC), RoundedCornerShape(10.dp))
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    activeStroke.clear()
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    activeStroke.add(SignaturePoint(offset.x / w, offset.y / h))
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    activeStroke.add(SignaturePoint(change.position.x / w, change.position.y / h))
                                },
                                onDragEnd = {
                                    if (activeStroke.size >= 2) {
                                        onStrokeFinished(activeStroke.toList())
                                    }
                                    activeStroke.clear()
                                },
                            )
                        },
                ) {
                    val allStrokes = state.signatureStrokes + listOf(activeStroke.toList())
                    allStrokes.forEach { stroke ->
                        if (stroke.size >= 2) {
                            val path = Path()
                            stroke.forEachIndexed { idx, pt ->
                                val px = pt.xNorm * size.width
                                val py = pt.yNorm * size.height
                                if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                            }
                            drawPath(path, color = Color(0xFF0F172A), style = Stroke(width = 5f, cap = StrokeCap.Round))
                        }
                    }
                }
            }
            Button(
                onClick = onExportSigned,
                enabled = state.activePdf != null,
                colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Burn Annotation & Signature into PDF")
            }
        }
    }
}

@Composable
private fun PdfHintCard(text: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = StudioWhite,
        border = BorderStroke(1.dp, StudioBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = InkSlate, modifier = Modifier.padding(16.dp))
    }
}
