package com.example.ui.features.scanner

import android.view.ViewGroup
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.scanner.DecodedScanResult
import com.example.core.scanner.ScannableCodeEngine
import com.example.ui.theme.ClipperCyan
import java.util.concurrent.Executors

/**
 * Real CameraX live viewfinder + ImageAnalysis frame decoder for QR codes and 1D/2D barcodes.
 */
@Composable
fun LiveBarcodeCameraPreview(
    torchEnabled: Boolean,
    onCodeDetected: (DecodedScanResult) -> Unit,
    onCameraError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnDetected by rememberUpdatedState(onCodeDetected)
    val latestOnError by rememberUpdatedState(onCameraError)
    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }

    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    LaunchedEffect(torchEnabled, boundCamera) {
        runCatching { boundCamera?.cameraControl?.enableTorch(torchEnabled) }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { cameraProvider?.unbindAll() }
            analyzerExecutor.shutdown()
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
                val providerFuture = ProcessCameraProvider.getInstance(ctx)
                providerFuture.addListener(
                    {
                        try {
                            val provider = providerFuture.get()
                            cameraProvider = provider
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val analysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                            analysis.setAnalyzer(analyzerExecutor) { imageProxy ->
                                try {
                                    val plane = imageProxy.planes.firstOrNull()
                                    if (plane != null) {
                                        val buf = plane.buffer
                                        val bytes = ByteArray(buf.remaining())
                                        buf.get(bytes)
                                        val rowStride = plane.rowStride
                                        val w = imageProxy.width
                                        val h = imageProxy.height
                                        val luma = if (rowStride == w) {
                                            bytes
                                        } else {
                                            ByteArray(w * h).also { compact ->
                                                for (y in 0 until h) {
                                                    System.arraycopy(bytes, y * rowStride, compact, y * w, w)
                                                }
                                            }
                                        }
                                        val hit = ScannableCodeEngine.decodeYuvLumaPlane(luma, w, h)
                                        if (hit != null) {
                                            ContextCompat.getMainExecutor(ctx).execute {
                                                latestOnDetected(hit)
                                            }
                                        }
                                    }
                                } catch (_: Throwable) {
                                    // Skip noisy frame
                                } finally {
                                    imageProxy.close()
                                }
                            }
                            provider.unbindAll()
                            boundCamera = provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis,
                            )
                        } catch (e: Exception) {
                            latestOnError(e.message ?: "Unable to start camera preview.")
                        }
                    },
                    ContextCompat.getMainExecutor(ctx),
                )
                previewView
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Crisp Scanner Reticle Corner Brackets Overlay
        Canvas(modifier = Modifier.fillMaxSize()) {
            val boxSize = minOf(size.width, size.height) * 0.62f
            val left = (size.width - boxSize) / 2f
            val top = (size.height - boxSize) / 2f
            val right = left + boxSize
            val bottom = top + boxSize
            val corner = 26.dp.toPx()
            val stroke = 3.5.dp.toPx()

            fun drawCorner(cx: Float, cy: Float, dx: Float, dy: Float) {
                drawLine(ClipperCyan, Offset(cx, cy), Offset(cx + dx * corner, cy), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(ClipperCyan, Offset(cx, cy), Offset(cx, cy + dy * corner), strokeWidth = stroke, cap = StrokeCap.Round)
            }
            drawCorner(left, top, 1f, 1f)
            drawCorner(right, top, -1f, 1f)
            drawCorner(left, bottom, 1f, -1f)
            drawCorner(right, bottom, -1f, -1f)
        }
    }
}
