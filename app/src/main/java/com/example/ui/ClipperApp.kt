package com.example.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hd
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Hd
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.deeplink.AppLinkPayload
import com.example.core.i18n.AppLocalization
import com.example.core.i18n.AppStrings
import com.example.core.i18n.LocalAppLanguage
import com.example.core.i18n.LocalAppStrings
import com.example.ui.components.ClipperTopBar
import com.example.ui.features.assistant.LocalAssistantViewModel
import com.example.ui.features.audio.AudioStemDenoiseViewModel
import com.example.ui.features.audio.SongDownloaderViewModel
import com.example.ui.features.audio.SoundExtractorViewModel
import com.example.ui.features.bypass.LinkBypassViewModel
import com.example.ui.features.captions.CaptionsViewModel
import com.example.ui.features.comic.ComicScraperViewModel
import com.example.ui.features.compress.CompressViewModel
import com.example.ui.features.cutout.CutoutScreen
import com.example.ui.features.cutout.CutoutViewModel
import com.example.ui.features.fetch.FetchScreen
import com.example.ui.features.fetch.FetchViewModel
import com.example.ui.features.gallerymemory.GalleryMemoryViewModel
import com.example.ui.features.image.ImageStudioViewModel
import com.example.ui.features.maps.MapsScreen
import com.example.ui.features.maps.MapsViewModel
import com.example.ui.features.music.MusicDetectorViewModel
import com.example.ui.features.notifications.NotificationInboxViewModel
import com.example.ui.features.onboarding.AppLaunchGate
import com.example.ui.features.onboarding.AppStartupViewModel
import com.example.ui.features.onboarding.LanguageSelectionScreen
import com.example.ui.features.onboarding.StartupLoadingScreen
import com.example.ui.features.pdfstudio.PdfStudioViewModel
import com.example.ui.features.seo.SeoTrendsViewModel
import com.example.ui.features.studio.StudioScreen
import com.example.ui.features.studio.StudioToolId
import com.example.ui.features.studio.StudioViewModel
import com.example.ui.features.upscale.UpscaleScreen
import com.example.ui.features.upscale.UpscaleViewModel
import com.example.ui.features.velocity.VelocityViewModel
import com.example.ui.features.videobg.VideoBgRemoverScreen
import com.example.ui.features.videobg.VideoBgRemoverViewModel
import com.example.ui.features.voice.VoiceScreen
import com.example.ui.features.voice.VoiceViewModel
import com.example.ui.features.webfetch.WebFetcherViewModel
import com.example.ui.features.scanner.ScannerStudioViewModel
import com.example.ui.features.watermark.WatermarkRemoverViewModel
import com.example.ui.theme.ClipperIndigo
import com.example.ui.theme.ClipperIndigoSoft
import com.example.ui.theme.InkObsidian
import com.example.ui.theme.InkSlate
import com.example.ui.theme.StudioBorder
import com.example.ui.theme.StudioSnow
import com.example.ui.theme.StudioWhite

enum class ClipperTab(
    val routeId: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
) {
    FETCH(
        routeId = "fetch",
        selectedIcon = Icons.Filled.Download,
        unselectedIcon = Icons.Outlined.Download,
        testTag = "nav_tab_fetch",
    ),
    UPSCALE(
        routeId = "upscale",
        selectedIcon = Icons.Filled.Hd,
        unselectedIcon = Icons.Outlined.Hd,
        testTag = "nav_tab_upscale",
    ),
    CUTOUT(
        routeId = "cutout",
        selectedIcon = Icons.Filled.AutoFixHigh,
        unselectedIcon = Icons.Outlined.AutoFixHigh,
        testTag = "nav_tab_cutout",
    ),
    VOICE(
        routeId = "voice",
        selectedIcon = Icons.Filled.GraphicEq,
        unselectedIcon = Icons.Outlined.GraphicEq,
        testTag = "nav_tab_voice",
    ),
    STUDIO(
        routeId = "studio",
        selectedIcon = Icons.Filled.Tune,
        unselectedIcon = Icons.Outlined.Tune,
        testTag = "nav_tab_studio",
    ),
}

private fun ClipperTab.localizedLabel(strings: AppStrings): String = when (this) {
    ClipperTab.FETCH -> strings.navDownload
    ClipperTab.UPSCALE -> strings.navUpscale
    ClipperTab.CUTOUT -> strings.navCutout
    ClipperTab.VOICE -> strings.navVoice
    ClipperTab.STUDIO -> strings.navProLab
}

private fun ClipperTab.localizedWorkspaceSubtitle(strings: AppStrings): String = when (this) {
    ClipperTab.FETCH -> strings.wsDownload
    ClipperTab.UPSCALE -> strings.wsUpscale
    ClipperTab.CUTOUT -> strings.wsCutout
    ClipperTab.VOICE -> strings.wsVoice
    ClipperTab.STUDIO -> strings.wsProLab
}

@Composable
fun ClipperApp(
    startupViewModel: AppStartupViewModel = viewModel(),
    fetchViewModel: FetchViewModel = viewModel(),
    upscaleViewModel: UpscaleViewModel = viewModel(),
    cutoutViewModel: CutoutViewModel = viewModel(),
    voiceViewModel: VoiceViewModel = viewModel(),
    studioViewModel: StudioViewModel = viewModel(),
    compressViewModel: CompressViewModel = viewModel(),
    captionsViewModel: CaptionsViewModel = viewModel(),
    velocityViewModel: VelocityViewModel = viewModel(),
    imageStudioViewModel: ImageStudioViewModel = viewModel(),
    mapsViewModel: MapsViewModel = viewModel(),
    musicDetectorViewModel: MusicDetectorViewModel = viewModel(),
    soundExtractorViewModel: SoundExtractorViewModel = viewModel(),
    songDownloaderViewModel: SongDownloaderViewModel = viewModel(),
    seoTrendsViewModel: SeoTrendsViewModel = viewModel(),
    comicScraperViewModel: ComicScraperViewModel = viewModel(),
    webFetcherViewModel: WebFetcherViewModel = viewModel(),
    linkBypassViewModel: LinkBypassViewModel = viewModel(),
    localAssistantViewModel: LocalAssistantViewModel = viewModel(),
    galleryMemoryViewModel: GalleryMemoryViewModel = viewModel(),
    notificationInboxViewModel: NotificationInboxViewModel = viewModel(),
    pdfStudioViewModel: PdfStudioViewModel = viewModel(),
    videoBgRemoverViewModel: VideoBgRemoverViewModel = viewModel(),
    audioStemDenoiseViewModel: AudioStemDenoiseViewModel = viewModel(),
    scannerStudioViewModel: ScannerStudioViewModel = viewModel(),
    watermarkRemoverViewModel: WatermarkRemoverViewModel = viewModel(),
    incomingDeepLink: AppLinkPayload? = null,
    onDeepLinkConsumed: () -> Unit = {},
) {
    val startupState by startupViewModel.uiState.collectAsStateWithLifecycle()
    val activeStrings = AppLocalization.stringsFor(startupState.activeLanguage)
    val activeDirection = if (startupState.activeLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(
        LocalAppLanguage provides startupState.activeLanguage,
        LocalAppStrings provides activeStrings,
        LocalLayoutDirection provides activeDirection,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = startupState.gate,
                transitionSpec = {
                    fadeIn(tween(320)).togetherWith(fadeOut(tween(240)))
                },
                label = "app_launch_gate_transition",
                modifier = Modifier.fillMaxSize(),
            ) { gate ->
                when (gate) {
                    AppLaunchGate.LOADING -> {
                        StartupLoadingScreen(
                            state = startupState,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    AppLaunchGate.LANGUAGE_SELECTION -> {
                        LanguageSelectionScreen(
                            state = startupState,
                            onSelectLanguage = startupViewModel::previewLanguage,
                            onSearchQueryChange = startupViewModel::updateSearchQuery,
                            onConfirm = startupViewModel::confirmLanguageSelection,
                            onCancelFromSettings = startupViewModel::closeLanguagePickerFromApp,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    AppLaunchGate.MAIN_APP -> {
                        ClipperMainWorkspace(
                            activeLanguageShortCode = startupState.activeLanguage.shortCode,
                            onOpenLanguagePicker = startupViewModel::openLanguagePickerFromApp,
                            fetchViewModel = fetchViewModel,
                            upscaleViewModel = upscaleViewModel,
                            cutoutViewModel = cutoutViewModel,
                            voiceViewModel = voiceViewModel,
                            studioViewModel = studioViewModel,
                            compressViewModel = compressViewModel,
                            captionsViewModel = captionsViewModel,
                            velocityViewModel = velocityViewModel,
                            imageStudioViewModel = imageStudioViewModel,
                            mapsViewModel = mapsViewModel,
                            musicDetectorViewModel = musicDetectorViewModel,
                            soundExtractorViewModel = soundExtractorViewModel,
                            songDownloaderViewModel = songDownloaderViewModel,
                            seoTrendsViewModel = seoTrendsViewModel,
                            comicScraperViewModel = comicScraperViewModel,
                            webFetcherViewModel = webFetcherViewModel,
                            linkBypassViewModel = linkBypassViewModel,
                            localAssistantViewModel = localAssistantViewModel,
                            galleryMemoryViewModel = galleryMemoryViewModel,
                            notificationInboxViewModel = notificationInboxViewModel,
                            pdfStudioViewModel = pdfStudioViewModel,
                            videoBgRemoverViewModel = videoBgRemoverViewModel,
                            audioStemDenoiseViewModel = audioStemDenoiseViewModel,
                            scannerStudioViewModel = scannerStudioViewModel,
                            watermarkRemoverViewModel = watermarkRemoverViewModel,
                            incomingDeepLink = incomingDeepLink,
                            onDeepLinkConsumed = onDeepLinkConsumed,
                        )
                    }
                }
            }

        }
    }
}

@Composable
private fun ClipperMainWorkspace(
    activeLanguageShortCode: String,
    onOpenLanguagePicker: () -> Unit,
    fetchViewModel: FetchViewModel,
    upscaleViewModel: UpscaleViewModel,
    cutoutViewModel: CutoutViewModel,
    voiceViewModel: VoiceViewModel,
    studioViewModel: StudioViewModel,
    compressViewModel: CompressViewModel,
    captionsViewModel: CaptionsViewModel,
    velocityViewModel: VelocityViewModel,
    imageStudioViewModel: ImageStudioViewModel,
    mapsViewModel: MapsViewModel,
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
    pdfStudioViewModel: PdfStudioViewModel,
    videoBgRemoverViewModel: VideoBgRemoverViewModel,
    audioStemDenoiseViewModel: AudioStemDenoiseViewModel,
    scannerStudioViewModel: ScannerStudioViewModel,
    watermarkRemoverViewModel: WatermarkRemoverViewModel,
    incomingDeepLink: AppLinkPayload? = null,
    onDeepLinkConsumed: () -> Unit = {},
) {
    val strings = LocalAppStrings.current
    var activeTab by rememberSaveable { mutableStateOf(ClipperTab.FETCH) }
    val studioState by studioViewModel.uiState.collectAsStateWithLifecycle()
    val isFullScreenMaps = activeTab == ClipperTab.STUDIO && studioState.activeTool == StudioToolId.MAPS

    LaunchedEffect(incomingDeepLink) {
        val payload = incomingDeepLink ?: return@LaunchedEffect
        studioViewModel.openTool(null)
        activeTab = ClipperTab.FETCH
        payload.prefillUrl?.let { safeUrl ->
            fetchViewModel.onUrlChanged(safeUrl)
        }
        onDeepLinkConsumed()
    }

    if (isFullScreenMaps) {
        BackHandler {
            studioViewModel.openTool(null)
        }
        MapsScreen(
            viewModel = mapsViewModel,
            onExitFullScreen = { studioViewModel.openTool(null) },
            modifier = Modifier.fillMaxSize(),
        )
        return
    }

    BackHandler(enabled = activeTab != ClipperTab.FETCH) {
        activeTab = ClipperTab.FETCH
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioSnow),
    ) {
        val useRail = maxWidth >= 600.dp

        if (useRail) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(StudioSnow)
                    .statusBarsPadding(),
            ) {
                NavigationRail(
                    containerColor = StudioWhite,
                    modifier = Modifier.fillMaxHeight(),
                ) {
                    ClipperTab.entries.forEach { tab ->
                        val selected = activeTab == tab
                        val tabLabel = tab.localizedLabel(strings)
                        NavigationRailItem(
                            selected = selected,
                            onClick = {
                                if (tab == ClipperTab.STUDIO && activeTab == ClipperTab.STUDIO) {
                                    studioViewModel.openTool(null)
                                }
                                activeTab = tab
                            },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tabLabel,
                                )
                            },
                            label = {
                                Text(
                                    text = tabLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = ClipperIndigo,
                                selectedTextColor = ClipperIndigo,
                                indicatorColor = ClipperIndigoSoft,
                                unselectedIconColor = InkSlate,
                                unselectedTextColor = InkSlate,
                            ),
                            modifier = Modifier.testTag(tab.testTag),
                        )
                    }
                }
                VerticalDivider(thickness = 0.75.dp, color = StudioBorder)
                Column(modifier = Modifier.weight(1f)) {
                    ClipperTopBar(
                        workspaceTitle = activeTab.localizedWorkspaceSubtitle(strings),
                        languageShortCode = activeLanguageShortCode,
                        onLanguageClick = onOpenLanguagePicker,
                    )
                    ClipperTabContent(
                        activeTab = activeTab,
                        fetchViewModel = fetchViewModel,
                        upscaleViewModel = upscaleViewModel,
                        cutoutViewModel = cutoutViewModel,
                        voiceViewModel = voiceViewModel,
                        studioViewModel = studioViewModel,
                        compressViewModel = compressViewModel,
                        captionsViewModel = captionsViewModel,
                        velocityViewModel = velocityViewModel,
                        imageStudioViewModel = imageStudioViewModel,
                        musicDetectorViewModel = musicDetectorViewModel,
                        soundExtractorViewModel = soundExtractorViewModel,
                        songDownloaderViewModel = songDownloaderViewModel,
                        seoTrendsViewModel = seoTrendsViewModel,
                        comicScraperViewModel = comicScraperViewModel,
                        webFetcherViewModel = webFetcherViewModel,
                        linkBypassViewModel = linkBypassViewModel,
                        localAssistantViewModel = localAssistantViewModel,
                        galleryMemoryViewModel = galleryMemoryViewModel,
                        notificationInboxViewModel = notificationInboxViewModel,
                        pdfStudioViewModel = pdfStudioViewModel,
                        videoBgRemoverViewModel = videoBgRemoverViewModel,
                        audioStemDenoiseViewModel = audioStemDenoiseViewModel,
                        scannerStudioViewModel = scannerStudioViewModel,
                        watermarkRemoverViewModel = watermarkRemoverViewModel,
                        onOpenSongLabWithUrl = { url ->
                            activeTab = ClipperTab.STUDIO
                            studioViewModel.openTool(StudioToolId.MUSIC_DETECTOR)
                            musicDetectorViewModel.preloadSocialUrlAndScan(url)
                        },
                        onSendUrlToDownloader = { cleanUrl ->
                            fetchViewModel.onUrlChanged(cleanUrl)
                            studioViewModel.openTool(null)
                            activeTab = ClipperTab.FETCH
                        },
                        onOpenLocalAssistant = {
                            activeTab = ClipperTab.STUDIO
                            studioViewModel.openTool(StudioToolId.LOCAL_ASSISTANT)
                        },
                        onOpenWatermarkRemover = {
                            activeTab = ClipperTab.STUDIO
                            studioViewModel.openTool(StudioToolId.WATERMARK_REMOVER)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = StudioSnow,
                contentWindowInsets = WindowInsets.safeDrawing,
                topBar = {
                    ClipperTopBar(
                        workspaceTitle = activeTab.localizedWorkspaceSubtitle(strings),
                        languageShortCode = activeLanguageShortCode,
                        onLanguageClick = onOpenLanguagePicker,
                        modifier = Modifier.statusBarsPadding(),
                    )
                },
                bottomBar = {
                    Column(modifier = Modifier.background(StudioWhite)) {
                        HorizontalDivider(thickness = 0.75.dp, color = StudioBorder)
                        NavigationBar(
                            containerColor = StudioWhite,
                            tonalElevation = 0.dp,
                        ) {
                            ClipperTab.entries.forEach { tab ->
                                val selected = activeTab == tab
                                val tabLabel = tab.localizedLabel(strings)
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        if (tab == ClipperTab.STUDIO && activeTab == ClipperTab.STUDIO) {
                                            studioViewModel.openTool(null)
                                        }
                                        activeTab = tab
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tabLabel,
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = tabLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = ClipperIndigo,
                                        selectedTextColor = ClipperIndigo,
                                        indicatorColor = ClipperIndigoSoft,
                                        unselectedIconColor = InkSlate,
                                        unselectedTextColor = InkSlate,
                                    ),
                                    modifier = Modifier.testTag(tab.testTag),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                ClipperTabContent(
                    activeTab = activeTab,
                    fetchViewModel = fetchViewModel,
                    upscaleViewModel = upscaleViewModel,
                    cutoutViewModel = cutoutViewModel,
                    voiceViewModel = voiceViewModel,
                    studioViewModel = studioViewModel,
                    compressViewModel = compressViewModel,
                    captionsViewModel = captionsViewModel,
                    velocityViewModel = velocityViewModel,
                    imageStudioViewModel = imageStudioViewModel,
                    musicDetectorViewModel = musicDetectorViewModel,
                    soundExtractorViewModel = soundExtractorViewModel,
                    songDownloaderViewModel = songDownloaderViewModel,
                    seoTrendsViewModel = seoTrendsViewModel,
                    comicScraperViewModel = comicScraperViewModel,
                    webFetcherViewModel = webFetcherViewModel,
                    linkBypassViewModel = linkBypassViewModel,
                    localAssistantViewModel = localAssistantViewModel,
                    galleryMemoryViewModel = galleryMemoryViewModel,
                    notificationInboxViewModel = notificationInboxViewModel,
                    pdfStudioViewModel = pdfStudioViewModel,
                    videoBgRemoverViewModel = videoBgRemoverViewModel,
                    audioStemDenoiseViewModel = audioStemDenoiseViewModel,
                    scannerStudioViewModel = scannerStudioViewModel,
                    watermarkRemoverViewModel = watermarkRemoverViewModel,
                    onOpenSongLabWithUrl = { url ->
                        activeTab = ClipperTab.STUDIO
                        studioViewModel.openTool(StudioToolId.MUSIC_DETECTOR)
                        musicDetectorViewModel.preloadSocialUrlAndScan(url)
                    },
                    onSendUrlToDownloader = { cleanUrl ->
                        fetchViewModel.onUrlChanged(cleanUrl)
                        studioViewModel.openTool(null)
                        activeTab = ClipperTab.FETCH
                    },
                    onOpenLocalAssistant = {
                        activeTab = ClipperTab.STUDIO
                        studioViewModel.openTool(StudioToolId.LOCAL_ASSISTANT)
                    },
                    onOpenWatermarkRemover = {
                        activeTab = ClipperTab.STUDIO
                        studioViewModel.openTool(StudioToolId.WATERMARK_REMOVER)
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                )
            }
        }
    }
}

@Composable
private fun ClipperTabContent(
    activeTab: ClipperTab,
    fetchViewModel: FetchViewModel,
    upscaleViewModel: UpscaleViewModel,
    cutoutViewModel: CutoutViewModel,
    voiceViewModel: VoiceViewModel,
    studioViewModel: StudioViewModel,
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
    pdfStudioViewModel: PdfStudioViewModel,
    videoBgRemoverViewModel: VideoBgRemoverViewModel,
    audioStemDenoiseViewModel: AudioStemDenoiseViewModel,
    scannerStudioViewModel: ScannerStudioViewModel,
    watermarkRemoverViewModel: WatermarkRemoverViewModel,
    onOpenSongLabWithUrl: (String) -> Unit,
    onSendUrlToDownloader: (String) -> Unit,
    onOpenLocalAssistant: () -> Unit,
    onOpenWatermarkRemover: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var cutoutVideoMode by rememberSaveable { mutableStateOf(false) }

    AnimatedContent(
        targetState = activeTab,
        transitionSpec = {
            (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 32 })
                .togetherWith(fadeOut(tween(150)))
        },
        label = "clipper_tab_transition",
        modifier = modifier,
    ) { tab ->
        when (tab) {
            ClipperTab.FETCH -> FetchScreen(
                viewModel = fetchViewModel,
                onOpenInSongDetector = onOpenSongLabWithUrl,
                onOpenLocalAssistant = onOpenLocalAssistant,
                onOpenWatermarkRemover = onOpenWatermarkRemover,
                modifier = Modifier.fillMaxSize(),
            )
            ClipperTab.UPSCALE -> UpscaleScreen(viewModel = upscaleViewModel, modifier = Modifier.fillMaxSize())
            ClipperTab.CUTOUT -> Column(modifier = Modifier.fillMaxSize().background(StudioSnow)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        color = if (!cutoutVideoMode) ClipperIndigo else StudioWhite,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (!cutoutVideoMode) ClipperIndigo else StudioBorder),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { cutoutVideoMode = false }
                            .testTag("cutout_mode_photo_button"),
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Photo Cutout",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = if (!cutoutVideoMode) StudioWhite else InkObsidian,
                            )
                        }
                    }
                    Surface(
                        color = if (cutoutVideoMode) ClipperIndigo else StudioWhite,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (cutoutVideoMode) ClipperIndigo else StudioBorder),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { cutoutVideoMode = true }
                            .testTag("cutout_mode_video_ben3_button"),
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Video BG (BEN3)",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = if (cutoutVideoMode) StudioWhite else InkObsidian,
                            )
                        }
                    }
                }
                if (cutoutVideoMode) {
                    VideoBgRemoverScreen(
                        viewModel = videoBgRemoverViewModel,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    CutoutScreen(
                        viewModel = cutoutViewModel,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            ClipperTab.VOICE -> VoiceScreen(viewModel = voiceViewModel, modifier = Modifier.fillMaxSize())
            ClipperTab.STUDIO -> StudioScreen(
                viewModel = studioViewModel,
                compressViewModel = compressViewModel,
                captionsViewModel = captionsViewModel,
                velocityViewModel = velocityViewModel,
                imageStudioViewModel = imageStudioViewModel,
                musicDetectorViewModel = musicDetectorViewModel,
                soundExtractorViewModel = soundExtractorViewModel,
                songDownloaderViewModel = songDownloaderViewModel,
                seoTrendsViewModel = seoTrendsViewModel,
                comicScraperViewModel = comicScraperViewModel,
                webFetcherViewModel = webFetcherViewModel,
                linkBypassViewModel = linkBypassViewModel,
                localAssistantViewModel = localAssistantViewModel,
                galleryMemoryViewModel = galleryMemoryViewModel,
                notificationInboxViewModel = notificationInboxViewModel,
                pdfStudioViewModel = pdfStudioViewModel,
                videoBgRemoverViewModel = videoBgRemoverViewModel,
                audioStemDenoiseViewModel = audioStemDenoiseViewModel,
                scannerStudioViewModel = scannerStudioViewModel,
                watermarkRemoverViewModel = watermarkRemoverViewModel,
                onSendUrlToDownloader = onSendUrlToDownloader,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
