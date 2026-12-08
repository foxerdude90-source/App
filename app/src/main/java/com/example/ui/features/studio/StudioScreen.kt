package com.example.ui.features.studio

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.BrandingWatermark
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MergeType
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.EnhancedEncryption
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Workspaces
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.i18n.tr
import com.example.core.media.EngineUpdateOutcome
import com.example.core.media.EngineUpdateResult
import com.example.core.media.MediaStoreSaver
import com.example.ui.components.AdaptiveBannerAdSlot
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioProgressBanner
import com.example.ui.features.assistant.LocalAssistantScreen
import com.example.ui.features.assistant.LocalAssistantViewModel
import com.example.ui.features.audio.SongDownloaderScreen
import com.example.ui.features.audio.SongDownloaderViewModel
import com.example.ui.features.audio.SoundExtractorScreen
import com.example.ui.features.audio.SoundExtractorViewModel
import com.example.ui.features.bypass.LinkBypassScreen
import com.example.ui.features.bypass.LinkBypassViewModel
import com.example.ui.features.captions.CaptionsScreen
import com.example.ui.features.captions.CaptionsViewModel
import com.example.ui.features.comic.ComicScraperScreen
import com.example.ui.features.comic.ComicScraperViewModel
import com.example.ui.features.compress.CompressScreen
import com.example.ui.features.compress.CompressViewModel
import com.example.ui.features.gallerymemory.GalleryMemoryScreen
import com.example.ui.features.gallerymemory.GalleryMemoryViewModel
import com.example.ui.features.image.ImageStudioScreen
import com.example.ui.features.image.ImageStudioViewModel
import com.example.ui.features.music.MusicDetectorScreen
import com.example.ui.features.music.MusicDetectorViewModel
import com.example.ui.features.notifications.NotificationInboxScreen
import com.example.ui.features.notifications.NotificationInboxViewModel
import com.example.ui.features.pdfstudio.PdfStudioScreen
import com.example.ui.features.pdfstudio.PdfStudioViewModel
import com.example.ui.features.seo.SeoTrendsScreen
import com.example.ui.features.seo.SeoTrendsViewModel
import com.example.ui.features.storage.StorageForensicsScreen
import com.example.ui.features.storage.StorageForensicsViewModel
import com.example.ui.features.vault.PersonalVaultScreen
import com.example.ui.features.vault.PersonalVaultViewModel
import com.example.ui.features.velocity.VelocityScreen
import com.example.ui.features.velocity.VelocityViewModel
import com.example.ui.features.audio.AudioStemDenoiseScreen
import com.example.ui.features.audio.AudioStemDenoiseViewModel
import com.example.ui.features.jsonlab.JsonLabScreen
import com.example.ui.features.jsonlab.JsonLabViewModel
import com.example.ui.features.videobg.VideoBgRemoverScreen
import com.example.ui.features.videobg.VideoBgRemoverViewModel
import com.example.ui.features.webfetch.WebFetcherScreen
import com.example.ui.features.webfetch.WebFetcherViewModel
import com.example.ui.features.workflow.WorkflowEngineScreen
import com.example.ui.features.workflow.WorkflowEngineViewModel
import com.example.ui.features.workspace.FileWorkspaceScreen
import com.example.ui.features.workspace.FileWorkspaceViewModel
import com.example.ui.theme.ClipperAmber
import com.example.ui.theme.ClipperAmberSoft
import com.example.ui.theme.ClipperCyan
import com.example.ui.theme.ClipperCyanSoft
import com.example.ui.theme.ClipperEmerald
import com.example.ui.theme.ClipperEmeraldSoft
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.ClipperMagenta
import com.example.ui.theme.ClipperMagentaSoft
import com.example.ui.theme.ClipperRose
import com.example.ui.theme.ClipperRoseSoft
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite

@Composable
fun StudioScreen(
    viewModel: StudioViewModel,
    compressViewModel: CompressViewModel,
    captionsViewModel: CaptionsViewModel,
    velocityViewModel: VelocityViewModel,
    imageStudioViewModel: ImageStudioViewModel,
    musicDetectorViewModel: MusicDetectorViewModel,
    soundExtractorViewModel: SoundExtractorViewModel,
    songDownloaderViewModel: SongDownloaderViewModel,
    seoTrendsViewModel: SeoTrendsViewModel,
    comicScraperViewModel: ComicScraperViewModel,
    webFetcherViewModel: WebFetcherViewModel,
    linkBypassViewModel: LinkBypassViewModel,
    localAssistantViewModel: LocalAssistantViewModel,
    galleryMemoryViewModel: GalleryMemoryViewModel,
    notificationInboxViewModel: NotificationInboxViewModel,
    storageForensicsViewModel: StorageForensicsViewModel,
    pdfStudioViewModel: PdfStudioViewModel,
    personalVaultViewModel: PersonalVaultViewModel,
    fileWorkspaceViewModel: FileWorkspaceViewModel,
    videoBgRemoverViewModel: VideoBgRemoverViewModel,
    audioStemDenoiseViewModel: AudioStemDenoiseViewModel,
    jsonLabViewModel: JsonLabViewModel,
    workflowEngineViewModel: WorkflowEngineViewModel,
    onSendUrlToDownloader: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    BackHandler(enabled = state.activeTool != null) {
        viewModel.openTool(null)
    }

    val singleVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.loadSingleVideo(uri)
    }

    val multiVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 8),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.addMergeClips(uris)
    }

    AnimatedContent(
        targetState = state.activeTool,
        transitionSpec = {
            (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 28 })
                .togetherWith(fadeOut(tween(150)))
        },
        label = "pro_lab_tool_transition",
        modifier = modifier
            .fillMaxSize()
            .background(StudioSnow),
    ) { activeTool ->
        if (activeTool == StudioToolId.LOCAL_ASSISTANT) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = tr(activeTool.title),
                        subtitle = tr(activeTool.subtitle),
                        onBack = { viewModel.openTool(null) },
                    )
                }
                LocalAssistantScreen(viewModel = localAssistantViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.GALLERY_MEMORY) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = tr(activeTool.title),
                        subtitle = tr(activeTool.subtitle),
                        onBack = { viewModel.openTool(null) },
                    )
                }
                GalleryMemoryScreen(viewModel = galleryMemoryViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.NOTIFICATION_INBOX) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = tr(activeTool.title),
                        subtitle = tr(activeTool.subtitle),
                        onBack = { viewModel.openTool(null) },
                    )
                }
                NotificationInboxScreen(viewModel = notificationInboxViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.STORAGE_FORENSICS) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = tr(activeTool.title),
                        subtitle = tr(activeTool.subtitle),
                        onBack = { viewModel.openTool(null) },
                    )
                }
                StorageForensicsScreen(viewModel = storageForensicsViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.PDF_STUDIO) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = tr(activeTool.title),
                        subtitle = tr(activeTool.subtitle),
                        onBack = { viewModel.openTool(null) },
                    )
                }
                PdfStudioScreen(viewModel = pdfStudioViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.PERSONAL_VAULT) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = tr(activeTool.title),
                        subtitle = tr(activeTool.subtitle),
                        onBack = { viewModel.openTool(null) },
                    )
                }
                PersonalVaultScreen(viewModel = personalVaultViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.FILE_WORKSPACE) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = tr(activeTool.title),
                        subtitle = tr(activeTool.subtitle),
                        onBack = { viewModel.openTool(null) },
                    )
                }
                FileWorkspaceScreen(viewModel = fileWorkspaceViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.LINK_BYPASS) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = tr(activeTool.title),
                        subtitle = tr(activeTool.subtitle),
                        onBack = { viewModel.openTool(null) },
                    )
                }
                LinkBypassScreen(
                    viewModel = linkBypassViewModel,
                    onSendToDownloader = onSendUrlToDownloader,
                    modifier = Modifier.weight(1f),
                )
            }
        } else if (activeTool == StudioToolId.SEO_TRENDS) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = tr(activeTool.title),
                        subtitle = tr(activeTool.subtitle),
                        onBack = { viewModel.openTool(null) },
                    )
                }
                SeoTrendsScreen(viewModel = seoTrendsViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.COMIC_SCRAPER) {
            val comicState by comicScraperViewModel.uiState.collectAsStateWithLifecycle()
            if (comicState.activeReaderSession != null) {
                ComicScraperScreen(viewModel = comicScraperViewModel, modifier = Modifier.fillMaxSize())
            } else {
                Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                    Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                        ToolWorkspaceHeader(
                            title = activeTool.title,
                            subtitle = activeTool.subtitle,
                            onBack = { viewModel.openTool(null) },
                        )
                    }
                    ComicScraperScreen(viewModel = comicScraperViewModel, modifier = Modifier.weight(1f))
                }
            }
        } else if (activeTool == StudioToolId.WEB_FETCHER) {
            val webState by webFetcherViewModel.uiState.collectAsStateWithLifecycle()
            if (webState.viewingSnapshot != null) {
                WebFetcherScreen(
                    viewModel = webFetcherViewModel,
                    onSendToDownloader = onSendUrlToDownloader,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                    Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                        ToolWorkspaceHeader(
                            title = activeTool.title,
                            subtitle = activeTool.subtitle,
                            onBack = { viewModel.openTool(null) },
                        )
                    }
                    WebFetcherScreen(
                        viewModel = webFetcherViewModel,
                        onSendToDownloader = onSendUrlToDownloader,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else if (activeTool == StudioToolId.MUSIC_DETECTOR) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = activeTool.title,
                        subtitle = activeTool.subtitle,
                        onBack = { viewModel.openTool(null) },
                    )
                }
                MusicDetectorScreen(viewModel = musicDetectorViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.VELOCITY_STUDIO) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = activeTool.title,
                        subtitle = activeTool.subtitle,
                        onBack = { viewModel.openTool(null) },
                    )
                }
                VelocityScreen(viewModel = velocityViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.IMAGE_STUDIO) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = activeTool.title,
                        subtitle = activeTool.subtitle,
                        onBack = { viewModel.openTool(null) },
                    )
                }
                ImageStudioScreen(viewModel = imageStudioViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.COMPRESSOR) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = activeTool.title,
                        subtitle = activeTool.subtitle,
                        onBack = { viewModel.openTool(null) },
                    )
                }
                CompressScreen(viewModel = compressViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.CAPTIONS_STUDIO) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = activeTool.title,
                        subtitle = activeTool.subtitle,
                        onBack = { viewModel.openTool(null) },
                    )
                }
                CaptionsScreen(viewModel = captionsViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.SOUND_EXTRACTOR) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = activeTool.title,
                        subtitle = activeTool.subtitle,
                        onBack = { viewModel.openTool(null) },
                    )
                }
                SoundExtractorScreen(viewModel = soundExtractorViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.SONG_DOWNLOADER) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = activeTool.title,
                        subtitle = activeTool.subtitle,
                        onBack = { viewModel.openTool(null) },
                    )
                }
                SongDownloaderScreen(viewModel = songDownloaderViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.VIDEO_BG_REMOVER) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = activeTool.title,
                        subtitle = activeTool.subtitle,
                        onBack = { viewModel.openTool(null) },
                    )
                }
                VideoBgRemoverScreen(viewModel = videoBgRemoverViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.AUDIO_STEM_DENOISE) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = activeTool.title,
                        subtitle = activeTool.subtitle,
                        onBack = { viewModel.openTool(null) },
                    )
                }
                AudioStemDenoiseScreen(viewModel = audioStemDenoiseViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.JSON_LAB) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = activeTool.title,
                        subtitle = activeTool.subtitle,
                        onBack = { viewModel.openTool(null) },
                    )
                }
                JsonLabScreen(viewModel = jsonLabViewModel, modifier = Modifier.weight(1f))
            }
        } else if (activeTool == StudioToolId.WORKFLOW_ENGINE) {
            Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                    ToolWorkspaceHeader(
                        title = activeTool.title,
                        subtitle = activeTool.subtitle,
                        onBack = { viewModel.openTool(null) },
                    )
                }
                WorkflowEngineScreen(viewModel = workflowEngineViewModel, modifier = Modifier.weight(1f))
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(StudioSnow),
                contentAlignment = Alignment.TopCenter,
            ) {
                if (activeTool == null) {
                    ProLabHubGrid(
                        isUpdatingEngine = state.isUpdatingEngine,
                        engineUpdateResult = state.engineUpdateResult,
                        onUpdateEngine = viewModel::updateDownloadEngine,
                        onSelectTool = viewModel::openTool,
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 760.dp),
                    )
                } else {
                    LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    ToolWorkspaceHeader(
                        title = activeTool.title,
                        subtitle = activeTool.subtitle,
                        onBack = { viewModel.openTool(null) },
                    )
                }

                // Shared Video Picker for single-video tools
                if (activeTool != StudioToolId.MERGER) {
                    item {
                        StudioCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        singleVideoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                        )
                                    },
                                    enabled = !state.isProcessing,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, StudioBorder),
                                    modifier = Modifier.testTag("studio_pick_video_button"),
                                ) {
                                    Icon(Icons.Outlined.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(tr("Pick Video"))
                                }

                                state.selectedVideo?.let { vid ->
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "${vid.width}×${vid.height}",
                                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                                            color = ClipperIndigo,
                                        )
                                        Text(
                                            text = "${MediaStoreSaver.formatDurationMs(vid.durationMs)} • ${MediaStoreSaver.formatByteSize(vid.sizeBytes)}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                            color = InkSlate,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (state.isProcessing) {
                    item {
                        StudioProgressBanner(
                            label = state.progressLabel.ifBlank { "Processing..." },
                            progress = state.progress,
                        )
                    }
                }

                state.errorMessage?.let { err ->
                    item {
                        StudioCard(
                            containerColor = ClipperRoseSoft,
                            borderColor = ClipperRose.copy(alpha = 0.35f),
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = ClipperRose)
                                Text(err, style = MaterialTheme.typography.bodyMedium, color = InkObsidian)
                            }
                        }
                    }
                }

                state.savedResult?.let { saved ->
                    item {
                        StudioCard(
                            containerColor = ClipperEmeraldSoft,
                            borderColor = ClipperEmerald.copy(alpha = 0.35f),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = ClipperEmerald)
                                Column {
                                    Text("Saved ${saved.displayName}", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "${saved.locationLabel} • ${MediaStoreSaver.formatByteSize(saved.sizeBytes)}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                                        color = ClipperEmerald,
                                    )
                                }
                            }
                        }
                    }
                }

                // Render the selected tool workspace
                item {
                    when (activeTool) {
                        StudioToolId.TRIMMER -> TrimmerWorkspace(state, viewModel)
                        StudioToolId.SPEED_RAMP -> SpeedRampWorkspace(state, viewModel)
                        StudioToolId.COLOR_GRADE -> ColorGradeWorkspace(state, viewModel)
                        StudioToolId.MERGER -> MergerWorkspace(
                            state = state,
                            viewModel = viewModel,
                            onAddClips = {
                                multiVideoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                        )
                        StudioToolId.REFRAME -> ReframeWorkspace(state, viewModel)
                        StudioToolId.WATERMARK -> WatermarkWorkspace(state, viewModel)
                        StudioToolId.AUDIO_DSP -> AudioDspWorkspace(state, viewModel)
                        StudioToolId.FRAME_GRABBER -> FrameGrabberWorkspace(state, viewModel)
                        StudioToolId.VIDEO_LOOPER -> VideoLooperWorkspace(state, viewModel)
                        StudioToolId.FORENSICS -> ForensicsWorkspace(state, viewModel)
                        StudioToolId.LOCAL_ASSISTANT,
                        StudioToolId.GALLERY_MEMORY,
                        StudioToolId.NOTIFICATION_INBOX,
                        StudioToolId.STORAGE_FORENSICS,
                        StudioToolId.PDF_STUDIO,
                        StudioToolId.PERSONAL_VAULT,
                        StudioToolId.FILE_WORKSPACE,
                        StudioToolId.LINK_BYPASS,
                        StudioToolId.SEO_TRENDS,
                        StudioToolId.COMIC_SCRAPER,
                        StudioToolId.WEB_FETCHER,
                        StudioToolId.MAPS,
                        StudioToolId.MUSIC_DETECTOR,
                        StudioToolId.VELOCITY_STUDIO,
                        StudioToolId.IMAGE_STUDIO,
                        StudioToolId.SOUND_EXTRACTOR,
                        StudioToolId.SONG_DOWNLOADER,
                        StudioToolId.COMPRESSOR,
                        StudioToolId.CAPTIONS_STUDIO,
                        StudioToolId.VIDEO_BG_REMOVER,
                        StudioToolId.AUDIO_STEM_DENOISE,
                        StudioToolId.JSON_LAB,
                        StudioToolId.WORKFLOW_ENGINE -> Unit
                    }
                }
            }
        }
        }
        }
    }
}

@Composable
private fun ProLabHubGrid(
    isUpdatingEngine: Boolean,
    engineUpdateResult: EngineUpdateResult?,
    onUpdateEngine: () -> Unit,
    onSelectTool: (StudioToolId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tools = StudioToolId.entries.filterNot {
        it == StudioToolId.LOCAL_ASSISTANT ||
            it == StudioToolId.GALLERY_MEMORY ||
            it == StudioToolId.NOTIFICATION_INBOX ||
            it == StudioToolId.STORAGE_FORENSICS ||
            it == StudioToolId.PDF_STUDIO ||
            it == StudioToolId.PERSONAL_VAULT ||
            it == StudioToolId.FILE_WORKSPACE ||
            it == StudioToolId.LINK_BYPASS ||
            it == StudioToolId.SEO_TRENDS ||
            it == StudioToolId.COMIC_SCRAPER ||
            it == StudioToolId.WEB_FETCHER ||
            it == StudioToolId.MAPS ||
            it == StudioToolId.MUSIC_DETECTOR ||
            it == StudioToolId.VELOCITY_STUDIO ||
            it == StudioToolId.IMAGE_STUDIO ||
            it == StudioToolId.VIDEO_BG_REMOVER ||
            it == StudioToolId.AUDIO_STEM_DENOISE ||
            it == StudioToolId.JSON_LAB ||
            it == StudioToolId.WORKFLOW_ENGINE
    }
    val rows = tools.chunked(2)

    LazyColumn(
        modifier = modifier.testTag("studio_hub_lazy_column"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionHeader(
                title = tr("Pro Media Lab"),
                subtitle = tr("33 offline & open-source pro tools: BEN3 Video BG Remover, Demucs/DeepFilterNet, JSON Lab, Temporal/Firecrawl & Media Lab."),
                accentColor = ClipperCyan,
            )
            Spacer(modifier = Modifier.height(4.dp))
        }

        // Featured Hero Tool: SEO Keywords & Live Trending Topics Finder
        item {
            FeaturedProToolBanner(
                tool = StudioToolId.SEO_TRENDS,
                icon = Icons.AutoMirrored.Outlined.TrendingUp,
                badge = "SEO + TRENDS",
                description = "Live Google Trends RSS, Wikipedia views, multi-engine keyword opportunity scores, clusters & URL on-page SEO audit.",
                accent = ClipperIndigo,
                softBg = ClipperIndigoSoft,
                buttonTag = "studio_open_seo_trends_button",
                onClick = { onSelectTool(StudioToolId.SEO_TRENDS) },
            )
        }

        // Featured Hero Tool: Comic / Manhwa & Site Ordered Bot Crawler + Zero-Gap Reader
        item {
            FeaturedProToolBanner(
                tool = StudioToolId.COMIC_SCRAPER,
                icon = Icons.Outlined.AutoStories,
                badge = "BOT + READER",
                description = "Reverse-sorted chapter crawler (Ch.1→N), anti-block smart pauses, downloaded.txt resume, CBZ export & seamless vertical reader.",
                accent = ClipperMagenta,
                softBg = ClipperMagentaSoft,
                buttonTag = "studio_open_comic_scraper_button",
                onClick = { onSelectTool(StudioToolId.COMIC_SCRAPER) },
            )
        }

        // Featured Hero Tool: Universal Web & Asset Fetcher (Assets, Whole Page Offline, Code)
        item {
            FeaturedProToolBanner(
                tool = StudioToolId.WEB_FETCHER,
                icon = Icons.Outlined.Language,
                badge = "3 MODES",
                description = "Fetch URL assets (3D .glb/.obj/.fbx, media, archives), save whole rendered pages offline to Vault, or inspect HTML/CSS/JS code.",
                accent = ClipperCyan,
                softBg = ClipperCyanSoft,
                buttonTag = "studio_open_web_fetcher_button",
                onClick = { onSelectTool(StudioToolId.WEB_FETCHER) },
            )
        }

        // Featured Hero Tool: Song & Music Detector
        item {
            FeaturedMusicDetectorCard(
                onClick = { onSelectTool(StudioToolId.MUSIC_DETECTOR) },
            )
        }

        // Media Engine Updater Card (yt-dlp Nightly Channel)
        item {
            EngineUpdaterCard(
                isUpdating = isUpdatingEngine,
                result = engineUpdateResult,
                onUpdateClick = onUpdateEngine,
            )
        }

        // Featured Open-Source Pro Tools: BEN3 Video BG Remover, Demucs/DeepFilterNet, JSON Lab, Temporal/Firecrawl
        item {
            FeaturedProToolBanner(
                tool = StudioToolId.VIDEO_BG_REMOVER,
                icon = Icons.Outlined.AutoFixHigh,
                badge = "BEN3 + CLI",
                description = "Temporal ONNX video matting (BEN3/BEN2 & MODNet), green screen/bokeh backdrops, H.264 render & CLI exporter.",
                accent = ClipperMagenta,
                softBg = ClipperMagentaSoft,
                buttonTag = "studio_open_video_bg_remover_button",
                onClick = { onSelectTool(StudioToolId.VIDEO_BG_REMOVER) },
            )
        }
        item {
            FeaturedProToolBanner(
                tool = StudioToolId.AUDIO_STEM_DENOISE,
                icon = Icons.Outlined.Equalizer,
                badge = "DEMUCS + DFN",
                description = "4-stem audio separation (Vocals, Drums, Bass, Other) & real-time DeepFilterNet spectral voice denoiser.",
                accent = ClipperEmerald,
                softBg = ClipperEmeraldSoft,
                buttonTag = "studio_open_audio_stem_denoise_button",
                onClick = { onSelectTool(StudioToolId.AUDIO_STEM_DENOISE) },
            )
        }
        item {
            FeaturedProToolBanner(
                tool = StudioToolId.JSON_LAB,
                icon = Icons.Outlined.DataObject,
                badge = "JQ + GRON",
                description = "simdjson/orjson tape scanner, jq pipe filters, gron/--ungron flattener & json_repair for broken LLM JSON.",
                accent = ClipperIndigo,
                softBg = ClipperIndigoSoft,
                buttonTag = "studio_open_json_lab_button",
                onClick = { onSelectTool(StudioToolId.JSON_LAB) },
            )
        }
        item {
            FeaturedProToolBanner(
                tool = StudioToolId.WORKFLOW_ENGINE,
                icon = Icons.Outlined.AccountTree,
                badge = "TEMPORAL",
                description = "Firecrawl web-to-Markdown extractor + crash-safe Temporal durable checkpointed pipelines with retries.",
                accent = ClipperAmber,
                softBg = ClipperAmberSoft,
                buttonTag = "studio_open_workflow_engine_button",
                onClick = { onSelectTool(StudioToolId.WORKFLOW_ENGINE) },
            )
        }

        // === NEW 7-TOOL PERSONAL INTELLIGENCE & PRIVACY SUITE ===
        item {
            FeaturedProToolBanner(
                tool = StudioToolId.LOCAL_ASSISTANT,
                icon = Icons.Outlined.Psychology,
                badge = "ZERO-CLOUD",
                description = "Search selected files, extractive TF-IDF summaries, organize notes, exact math/units & user-approved actions.",
                accent = ClipperIndigo,
                softBg = ClipperIndigoSoft,
                buttonTag = "studio_open_local_assistant_button",
                onClick = { onSelectTool(StudioToolId.LOCAL_ASSISTANT) },
            )
        }
        item {
            FeaturedProToolBanner(
                tool = StudioToolId.GALLERY_MEMORY,
                icon = Icons.Outlined.DocumentScanner,
                badge = "ON-DEVICE OCR",
                description = "Scan gallery folders & screenshots into a searchable memory for receipts, addresses, products, messages & dates.",
                accent = ClipperEmerald,
                softBg = ClipperEmeraldSoft,
                buttonTag = "studio_open_gallery_memory_button",
                onClick = { onSelectTool(StudioToolId.GALLERY_MEMORY) },
            )
        }
        item {
            FeaturedProToolBanner(
                tool = StudioToolId.NOTIFICATION_INBOX,
                icon = Icons.Outlined.NotificationsActive,
                badge = "SMART INBOX",
                description = "Search notification history, group by person or app, create custom rules, save alerts & remind ignored notifications.",
                accent = ClipperCyan,
                softBg = ClipperCyanSoft,
                buttonTag = "studio_open_notification_inbox_button",
                onClick = { onSelectTool(StudioToolId.NOTIFICATION_INBOX) },
            )
        }
        item {
            FeaturedProToolBanner(
                tool = StudioToolId.STORAGE_FORENSICS,
                icon = Icons.Outlined.Storage,
                badge = "FORENSICS",
                description = "Find hidden large files, exact SHA-256 duplicates, old unused files, live storage trends & confirmed safe cleanup.",
                accent = ClipperAmber,
                softBg = ClipperAmberSoft,
                buttonTag = "studio_open_storage_forensics_button",
                onClick = { onSelectTool(StudioToolId.STORAGE_FORENSICS) },
            )
        }
        item {
            FeaturedProToolBanner(
                tool = StudioToolId.PDF_STUDIO,
                icon = Icons.Outlined.PictureAsPdf,
                badge = "OFFLINE PDF",
                description = "Merge, split, compress, reorder, rotate, extract PNGs, annotate, handwritten sign & scan images/text to PDF.",
                accent = ClipperRose,
                softBg = ClipperRoseSoft,
                buttonTag = "studio_open_pdf_studio_button",
                onClick = { onSelectTool(StudioToolId.PDF_STUDIO) },
            )
        }
        item {
            FeaturedProToolBanner(
                tool = StudioToolId.PERSONAL_VAULT,
                icon = Icons.Outlined.EnhancedEncryption,
                badge = "AES-256-GCM",
                description = "Encrypted offline vault combining notes, private files, IDs, warranties, receipts, passwords & important records.",
                accent = ClipperMagenta,
                softBg = ClipperMagentaSoft,
                buttonTag = "studio_open_personal_vault_button",
                onClick = { onSelectTool(StudioToolId.PERSONAL_VAULT) },
            )
        }
        item {
            FeaturedProToolBanner(
                tool = StudioToolId.FILE_WORKSPACE,
                icon = Icons.Outlined.Workspaces,
                badge = "WORKSPACE",
                description = "Unified Downloads, APKs, PDFs, Media & Archives with advanced filters, SHA-256 duplicates, bulk rename & metadata.",
                accent = ClipperIndigo,
                softBg = ClipperIndigoSoft,
                buttonTag = "studio_open_file_workspace_button",
                onClick = { onSelectTool(StudioToolId.FILE_WORKSPACE) },
            )
        }

        // Featured Hero Tool: Smart Link Unshortener & Headless Chromium Bypass Lab
        item {
            FeaturedProToolBanner(
                tool = StudioToolId.LINK_BYPASS,
                icon = Icons.Outlined.LinkOff,
                badge = "HEADLESS + FAST",
                description = tr("Headless Chromium JS bypass, ad-tracker blocker, XHR/Fetch sniffer, Base64 & redirect tracer"),
                accent = ClipperEmerald,
                softBg = ClipperEmeraldSoft,
                buttonTag = "studio_open_link_bypass_button",
                onClick = { onSelectTool(StudioToolId.LINK_BYPASS) },
            )
        }

        // Featured Full-Screen Maps 3D Launcher Card
        item {
            FeaturedMapsToolCard(
                onClick = { onSelectTool(StudioToolId.MAPS) },
            )
        }

        // Featured Velocity Studio Launcher Card
        item {
            FeaturedVelocityToolCard(
                onClick = { onSelectTool(StudioToolId.VELOCITY_STUDIO) },
            )
        }

        // Featured Image Ratio & Studio Launcher Card
        item {
            FeaturedImageStudioCard(
                onClick = { onSelectTool(StudioToolId.IMAGE_STUDIO) },
            )
        }

        items(rows.size) { rowIndex ->
            val pair = rows[rowIndex]
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                pair.forEach { tool ->
                    StudioToolCard(
                        tool = tool,
                        onClick = { onSelectTool(tool) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (pair.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

        // Quiet Bottom Footer Banner Space (collapses to 0dp when unavailable)
        item {
            AdaptiveBannerAdSlot(
                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
            )
        }
    }
}

@Composable
private fun StudioToolCard(
    tool: StudioToolId,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (icon, accent, softBg) = toolVisualMeta(tool)
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .testTag(tool.tag)
            .clickable(onClick = onClick),
        color = StudioWhite,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, StudioBorder),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(softBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = tool.title,
                    tint = accent,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = tr(tool.title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = InkObsidian,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = tr(tool.subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSlate,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ToolWorkspaceHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            color = StudioSnow,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, StudioBorder),
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("studio_back_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back to Pro Lab",
                    tint = InkObsidian,
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = InkObsidian)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = InkSlate)
        }
    }
}

@Composable
private fun FeaturedVelocityToolCard(
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .testTag(StudioToolId.VELOCITY_STUDIO.tag)
            .clickable(onClick = onClick),
        color = StudioWhite,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.25.dp, ClipperIndigo.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(ClipperIndigoSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.ShowChart,
                    contentDescription = StudioToolId.VELOCITY_STUDIO.title,
                    tint = ClipperIndigo,
                    modifier = Modifier.size(26.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = StudioToolId.VELOCITY_STUDIO.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = InkObsidian,
                    )
                    Surface(
                        color = ClipperCyanSoft,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = "BEAT + CURVE",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = ClipperCyan,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = "Attach music, trim & crop video, auto-sync silky slow-mo to beats, or sculpt custom CapCut-style speed curves.",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSlate,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun FeaturedImageStudioCard(
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .testTag(StudioToolId.IMAGE_STUDIO.tag)
            .clickable(onClick = onClick),
        color = StudioWhite,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.25.dp, ClipperMagenta.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(ClipperMagentaSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.AspectRatio,
                    contentDescription = StudioToolId.IMAGE_STUDIO.title,
                    tint = ClipperMagenta,
                    modifier = Modifier.size(26.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = StudioToolId.IMAGE_STUDIO.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = InkObsidian,
                    )
                    Surface(
                        color = ClipperMagentaSoft,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = "4 TOOLS",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = ClipperMagenta,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = "Convert any image to any custom aspect ratio (blur/crop/solid/gradient fit), build photo collages, apply film looks, extract palettes & strip EXIF.",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSlate,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun FeaturedMapsToolCard(
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .testTag(StudioToolId.MAPS.tag)
            .clickable(onClick = onClick),
        color = StudioWhite,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.25.dp, ClipperCyan.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(ClipperCyanSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Map,
                    contentDescription = StudioToolId.MAPS.title,
                    tint = ClipperCyan,
                    modifier = Modifier.size(26.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = StudioToolId.MAPS.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = InkObsidian,
                    )
                    Surface(
                        color = ClipperCyanSoft,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = "FULL SCREEN 3D",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = ClipperCyan,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = "OpenFreeMap 3D buildings, ESRI satellite, live GPS & Three.js 3D EV car drive mode, OSRM turn-by-turn nav, Overpass POIs & geodesic measure.",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSlate,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun FeaturedMusicDetectorCard(
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .testTag(StudioToolId.MUSIC_DETECTOR.tag)
            .clickable(onClick = onClick),
        color = StudioWhite,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.5.dp, ClipperEmerald.copy(alpha = 0.55f)),
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(ClipperEmeraldSoft.copy(alpha = 0.35f))
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(ClipperEmerald),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.MusicNote,
                    contentDescription = StudioToolId.MUSIC_DETECTOR.title,
                    tint = StudioWhite,
                    modifier = Modifier.size(26.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = StudioToolId.MUSIC_DETECTOR.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Surface(
                        color = ClipperEmerald.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = "MUSIC ID",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = ClipperEmerald,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = "Offline Chromaprint, live mic, social links & 2–4s noisy clips with album art, lyrics & BPM.",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSlate,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = onClick,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ClipperEmerald,
                    contentColor = StudioWhite,
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag("studio_open_music_detector_button"),
            ) {
                Text(
                    text = "Open",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                )
            }
        }
    }
}

@Composable
private fun FeaturedProToolBanner(
    tool: StudioToolId,
    icon: ImageVector,
    badge: String,
    description: String,
    accent: Color,
    softBg: Color,
    buttonTag: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .testTag(tool.tag)
            .clickable(onClick = onClick),
        color = StudioWhite,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.5.dp, accent.copy(alpha = 0.50f)),
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(softBg.copy(alpha = 0.35f))
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = tool.title,
                    tint = StudioWhite,
                    modifier = Modifier.size(26.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = tool.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = InkObsidian,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Surface(
                        color = accent.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = accent,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSlate,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = onClick,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = accent,
                    contentColor = StudioWhite,
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag(buttonTag),
            ) {
                Text(
                    text = "Open",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                )
            }
        }
    }
}

private fun toolVisualMeta(tool: StudioToolId): Triple<ImageVector, Color, Color> = when (tool) {
    StudioToolId.LOCAL_ASSISTANT -> Triple(Icons.Outlined.Psychology, ClipperIndigo, ClipperIndigoSoft)
    StudioToolId.GALLERY_MEMORY -> Triple(Icons.Outlined.DocumentScanner, ClipperEmerald, ClipperEmeraldSoft)
    StudioToolId.NOTIFICATION_INBOX -> Triple(Icons.Outlined.NotificationsActive, ClipperCyan, ClipperCyanSoft)
    StudioToolId.STORAGE_FORENSICS -> Triple(Icons.Outlined.Storage, ClipperAmber, ClipperAmberSoft)
    StudioToolId.PDF_STUDIO -> Triple(Icons.Outlined.PictureAsPdf, ClipperRose, ClipperRoseSoft)
    StudioToolId.PERSONAL_VAULT -> Triple(Icons.Outlined.EnhancedEncryption, ClipperMagenta, ClipperMagentaSoft)
    StudioToolId.FILE_WORKSPACE -> Triple(Icons.Outlined.Workspaces, ClipperIndigo, ClipperIndigoSoft)
    StudioToolId.LINK_BYPASS -> Triple(Icons.Outlined.LinkOff, ClipperEmerald, ClipperEmeraldSoft)
    StudioToolId.SEO_TRENDS -> Triple(Icons.AutoMirrored.Outlined.TrendingUp, ClipperIndigo, ClipperIndigoSoft)
    StudioToolId.COMIC_SCRAPER -> Triple(Icons.Outlined.AutoStories, ClipperMagenta, ClipperMagentaSoft)
    StudioToolId.WEB_FETCHER -> Triple(Icons.Outlined.Language, ClipperCyan, ClipperCyanSoft)
    StudioToolId.MAPS -> Triple(Icons.Outlined.Map, ClipperCyan, ClipperCyanSoft)
    StudioToolId.MUSIC_DETECTOR -> Triple(Icons.Outlined.MusicNote, ClipperEmerald, ClipperEmeraldSoft)
    StudioToolId.VELOCITY_STUDIO -> Triple(Icons.Outlined.ShowChart, ClipperIndigo, ClipperIndigoSoft)
    StudioToolId.IMAGE_STUDIO -> Triple(Icons.Outlined.AspectRatio, ClipperMagenta, ClipperMagentaSoft)
    StudioToolId.SOUND_EXTRACTOR -> Triple(Icons.Outlined.AudioFile, ClipperEmerald, ClipperEmeraldSoft)
    StudioToolId.SONG_DOWNLOADER -> Triple(Icons.Outlined.LibraryMusic, ClipperIndigo, ClipperIndigoSoft)
    StudioToolId.TRIMMER -> Triple(Icons.Outlined.ContentCut, ClipperIndigo, ClipperIndigoSoft)
    StudioToolId.SPEED_RAMP -> Triple(Icons.Outlined.Speed, ClipperCyan, ClipperCyanSoft)
    StudioToolId.COLOR_GRADE -> Triple(Icons.Outlined.ColorLens, ClipperMagenta, ClipperMagentaSoft)
    StudioToolId.MERGER -> Triple(Icons.Outlined.MergeType, ClipperEmerald, ClipperEmeraldSoft)
    StudioToolId.REFRAME -> Triple(Icons.Outlined.AspectRatio, ClipperAmber, ClipperAmberSoft)
    StudioToolId.WATERMARK -> Triple(Icons.Outlined.BrandingWatermark, ClipperIndigo, ClipperIndigoSoft)
    StudioToolId.AUDIO_DSP -> Triple(Icons.Outlined.GraphicEq, ClipperRose, ClipperRoseSoft)
    StudioToolId.FRAME_GRABBER -> Triple(Icons.Outlined.GridView, ClipperCyan, ClipperCyanSoft)
    StudioToolId.VIDEO_LOOPER -> Triple(Icons.Outlined.Repeat, ClipperMagenta, ClipperMagentaSoft)
    StudioToolId.FORENSICS -> Triple(Icons.Outlined.Security, ClipperEmerald, ClipperEmeraldSoft)
    StudioToolId.COMPRESSOR -> Triple(Icons.Outlined.Compress, ClipperAmber, ClipperAmberSoft)
    StudioToolId.CAPTIONS_STUDIO -> Triple(Icons.Outlined.Subtitles, ClipperIndigo, ClipperIndigoSoft)
    StudioToolId.VIDEO_BG_REMOVER -> Triple(Icons.Outlined.AutoFixHigh, ClipperMagenta, ClipperMagentaSoft)
    StudioToolId.AUDIO_STEM_DENOISE -> Triple(Icons.Outlined.Equalizer, ClipperEmerald, ClipperEmeraldSoft)
    StudioToolId.JSON_LAB -> Triple(Icons.Outlined.DataObject, ClipperIndigo, ClipperIndigoSoft)
    StudioToolId.WORKFLOW_ENGINE -> Triple(Icons.Outlined.AccountTree, ClipperAmber, ClipperAmberSoft)
}

@Composable
private fun EngineUpdaterCard(
    isUpdating: Boolean,
    result: EngineUpdateResult?,
    onUpdateClick: () -> Unit,
) {
    StudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ClipperIndigoSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SystemUpdateAlt,
                        contentDescription = null,
                        tint = ClipperIndigo,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Media Engine Updater",
                        style = MaterialTheme.typography.titleSmall,
                        color = InkObsidian,
                    )
                    Text(
                        text = "yt-dlp Nightly Channel • Fixes extractor changes",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSlate,
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Button(
                onClick = onUpdateClick,
                enabled = !isUpdating,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ClipperIndigo,
                    contentColor = StudioWhite,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier.testTag("pro_lab_update_engine_button"),
            ) {
                if (isUpdating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = StudioWhite,
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Updating...")
                } else {
                    Text("Update Engine")
                }
            }
        }

        result?.let { res ->
            val (bg, fg, icon) = when (res.outcome) {
                EngineUpdateOutcome.DONE -> Triple(ClipperEmeraldSoft, ClipperEmerald, Icons.Outlined.CheckCircle)
                EngineUpdateOutcome.ALREADY_UP_TO_DATE -> Triple(ClipperCyanSoft, ClipperCyan, Icons.Outlined.CheckCircle)
                EngineUpdateOutcome.ERROR -> Triple(ClipperRoseSoft, ClipperRose, Icons.Outlined.ErrorOutline)
            }
            Surface(
                color = bg,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(0.75.dp, fg.copy(alpha = 0.25f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pro_lab_engine_status_banner"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = res.message,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMono),
                        color = InkObsidian,
                    )
                }
            }
        }
    }
}

