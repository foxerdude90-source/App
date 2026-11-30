package com.example.ui.features.comic

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.NavigateBefore
import androidx.compose.material.icons.automirrored.outlined.NavigateNext
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Size
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StudioWhite

/**
 * Zero-OOM Seamless Vertical Strip Manhwa / Comic Reader.
 *
 * Renders separate zero-padded numbered files (`001.webp`, `002.jpg`, ...) directly inside a
 * Jetpack Compose `LazyColumn` with `Arrangement.spacedBy(0.dp)` so off-screen panels are
 * recycled automatically without ever stitching massive bitmaps into RAM.
 */
@Composable
fun SeamlessComicReader(
    session: ReaderSession,
    onJumpChapter: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler { onClose() }

    val chapter = session.currentChapter ?: return
    val listState = rememberLazyListState()
    var showHud by remember { mutableStateOf(true) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(session.chapterIndex) {
        listState.scrollToItem(0)
        zoomScale = 1f
        panX = 0f
    }

    val currentPageIndex by remember(chapter.pageFiles.size) {
        derivedStateOf {
            (listState.firstVisibleItemIndex + 1).coerceIn(1, chapter.pageFiles.size.coerceAtLeast(1))
        }
    }

    val transformState = rememberTransformableState { zoomChange, offsetChange, _ ->
        val nextScale = (zoomScale * zoomChange).coerceIn(1f, 3f)
        zoomScale = nextScale
        panX = if (nextScale > 1.02f) {
            (panX + offsetChange.x).coerceIn(-600f * (nextScale - 1f), 600f * (nextScale - 1f))
        } else {
            0f
        }
    }

    val hasPrev = session.chapterIndex > 0
    val hasNext = session.chapterIndex < session.series.chapters.lastIndex
    val context = LocalContext.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A0B0F))
            .testTag("comic_seamless_reader_root"),
    ) {
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(0.dp),
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier
                .fillMaxSize()
                .transformable(state = transformState, lockRotationOnZoomPan = true)
                .graphicsLayer(
                    scaleX = zoomScale,
                    scaleY = zoomScale,
                    translationX = panX,
                )
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { showHud = !showHud },
                        onDoubleTap = {
                            if (zoomScale > 1.2f) {
                                zoomScale = 1f
                                panX = 0f
                            } else {
                                zoomScale = 2f
                            }
                        },
                    )
                },
        ) {
            itemsIndexed(
                items = chapter.pageFiles,
                key = { _, file -> file.absolutePath },
            ) { idx, pageFile ->
                AsyncImage(
                    model = remember(pageFile.absolutePath) {
                        ImageRequest.Builder(context)
                            .data(pageFile)
                            .size(Size.ORIGINAL)
                            .crossfade(false)
                            .build()
                    },
                    contentDescription = "Panel ${idx + 1} of ${chapter.pageFiles.size}",
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Bottom Chapter Finish Footer
            item(key = "chapter_end_footer") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF141720))
                        .padding(horizontal = 24.dp, vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "End of ${chapter.displayTitle}",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = StudioWhite,
                    )
                    Text(
                        text = "${chapter.pageFiles.size} seamless panels • Stored offline",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFB0B7C6),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (hasPrev) {
                            Button(
                                onClick = { onJumpChapter(session.chapterIndex - 1) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF283044), contentColor = StudioWhite),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.NavigateBefore, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("Prev Chapter")
                            }
                        }
                        if (hasNext) {
                            Button(
                                onClick = { onJumpChapter(session.chapterIndex + 1) },
                                colors = ButtonDefaults.buttonColors(containerColor = ClipperIndigo, contentColor = StudioWhite),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("comic_reader_next_chapter_button"),
                            ) {
                                Text("Next Chapter")
                                Spacer(Modifier.width(4.dp))
                                Icon(Icons.AutoMirrored.Outlined.NavigateNext, contentDescription = null)
                            }
                        }
                    }
                    Spacer(Modifier.height(48.dp))
                }
            }
        }

        // Top Floating HUD
        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Surface(
                color = Color(0xD90E1118),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("comic_reader_close_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Exit Reader",
                            tint = StudioWhite,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = session.series.seriesTitle,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = StudioWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${chapter.displayTitle} • Ch ${session.chapterIndex + 1}/${session.series.chapters.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFAEB6C8),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Surface(
                        color = ClipperIndigo,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = "$currentPageIndex / ${chapter.pageFiles.size}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                            color = StudioWhite,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }

        // Bottom Floating HUD (Prev/Next + Zoom)
        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                color = Color(0xD90E1118),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { onJumpChapter(session.chapterIndex - 1) },
                        enabled = hasPrev,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.NavigateBefore,
                            contentDescription = "Previous chapter",
                            tint = if (hasPrev) StudioWhite else Color(0xFF555D70),
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconButton(
                            onClick = {
                                zoomScale = (zoomScale - 0.35f).coerceAtLeast(1f)
                                if (zoomScale <= 1.02f) panX = 0f
                            },
                        ) {
                            Icon(Icons.Outlined.ZoomOut, contentDescription = "Zoom out", tint = StudioWhite)
                        }
                        Text(
                            text = "${(zoomScale * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono),
                            color = StudioWhite,
                            modifier = Modifier.clickable {
                                zoomScale = 1f
                                panX = 0f
                            },
                        )
                        IconButton(
                            onClick = { zoomScale = (zoomScale + 0.35f).coerceAtMost(3f) },
                        ) {
                            Icon(Icons.Outlined.ZoomIn, contentDescription = "Zoom in", tint = StudioWhite)
                        }
                    }

                    IconButton(
                        onClick = { onJumpChapter(session.chapterIndex + 1) },
                        enabled = hasNext,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.NavigateNext,
                            contentDescription = "Next chapter",
                            tint = if (hasNext) StudioWhite else Color(0xFF555D70),
                        )
                    }
                }
            }
        }
    }
}
