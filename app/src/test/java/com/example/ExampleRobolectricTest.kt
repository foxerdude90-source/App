package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.core.captions.CaptionBitmapRenderer
import com.example.core.captions.CaptionStyle
import com.example.ui.ClipperApp
import com.example.ui.theme.CaptionFontCatalog
import com.example.ui.theme.ClipperTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun appName_isClipper() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Clipper", context.getString(R.string.app_name))
    }

    @Test
    fun captionCatalog_hasTenBundledOfflineFontsThatRender() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(10, CaptionFontCatalog.size)

        CaptionFontCatalog.forEach { font ->
            val typeface = CaptionBitmapRenderer.loadCaptionTypeface(context, font.id)
            assertNotNull("Font ${font.displayName} failed to load", typeface)
        }

        val card = CaptionBitmapRenderer.renderStandaloneCardBitmap(
            context = context,
            text = "Clipper *Studio* Test",
            style = CaptionStyle(fontId = CaptionFontCatalog.first().id),
            cardWidthPx = 400,
            cardHeightPx = 500,
        )
        assertEquals(400, card.width)
        assertEquals(500, card.height)
        card.recycle()
    }

    @Test
    fun dashboard_rendersAndSwitchesAcrossAllFiveWorkspaces() {
        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()

        // Default Media Downloader workspace
        composeTestRule.onNodeWithTag("fetch_mode_single").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fetch_mode_batch").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fetch_url_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fetch_cookies_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fetch_lazy_column")
            .performScrollToNode(hasTestTag("fetch_inspect_button"))
        composeTestRule.onNodeWithTag("fetch_inspect_button").assertIsDisplayed()

        // Switch to GPU Upscale workspace
        composeTestRule.onNodeWithTag("nav_tab_upscale").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("upscale_pick_video_button").assertIsDisplayed()

        // Switch to Cutout workspace
        composeTestRule.onNodeWithTag("nav_tab_cutout").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cutout_pick_image_button").assertIsDisplayed()

        // Switch to Voice Studio workspace
        composeTestRule.onNodeWithTag("nav_tab_voice").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("voice_cat_all").assertIsDisplayed()

        // Switch to Pro Media Lab workspace (yt-dlp updater moved to Downloader top; Watermark Remover is featured here)
        composeTestRule.onNodeWithTag("nav_tab_studio").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("studio_open_watermark_remover_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("pro_lab_update_engine_button").assertDoesNotExist()
    }

    @Test
    fun batchQueue_addsMultipleUrlsAndDisplaysGlobalProgress() {
        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()

        // Switch downloader to Batch Queue mode
        composeTestRule.onNodeWithTag("fetch_mode_batch").performClick()
        composeTestRule.waitForIdle()

        // Enter multiple URLs and enqueue them
        composeTestRule.onNodeWithTag("batch_urls_input")
            .performTextInput("https://example.com/clip1.mp4\nhttps://example.com/clip2.mp4")
        composeTestRule.onNodeWithTag("fetch_lazy_column")
            .performScrollToNode(hasTestTag("batch_add_button"))
        composeTestRule.onNodeWithTag("batch_add_button").performClick()
        composeTestRule.waitForIdle()

        // Global progress card and queue controls should appear
        composeTestRule.onNodeWithTag("fetch_lazy_column")
            .performScrollToNode(hasTestTag("batch_global_progress_bar"))
        composeTestRule.onNodeWithTag("batch_global_progress_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fetch_lazy_column")
            .performScrollToNode(hasTestTag("batch_start_button"))
        composeTestRule.onNodeWithTag("batch_start_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fetch_lazy_column")
            .performScrollToNode(hasTestTag("batch_item_row_0"))
        composeTestRule.onNodeWithTag("batch_item_row_0").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fetch_lazy_column")
            .performScrollToNode(hasTestTag("batch_item_row_1"))
        composeTestRule.onNodeWithTag("batch_item_row_1").assertIsDisplayed()
    }

    @Test
    fun velocityStudio_opensFromProLabAndSwitchesAutoAndCustomCurveModes() {
        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()

        // Navigate to Pro Lab and open Velocity Studio
        composeTestRule.onNodeWithTag("nav_tab_studio").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_tool_velocity"))
        composeTestRule.onNodeWithTag("studio_tool_velocity").performClick()
        composeTestRule.waitForIdle()

        // Verify media attach controls and Auto Velocity mode
        composeTestRule.onNodeWithTag("velocity_pick_video_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("velocity_pick_music_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("velocity_mode_auto").assertIsDisplayed()
        composeTestRule.onNodeWithTag("velocity_mode_curve").assertIsDisplayed()
        composeTestRule.onNodeWithTag("velocity_lazy_column")
            .performScrollToNode(hasTestTag("velocity_curve_canvas"))
        composeTestRule.onNodeWithTag("velocity_curve_canvas").assertIsDisplayed()

        // Switch to Custom Curve (CapCut-style) mode and verify presets + add point control
        composeTestRule.onNodeWithTag("velocity_mode_curve").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("velocity_lazy_column")
            .performScrollToNode(hasTestTag("velocity_preset_hero"))
        composeTestRule.onNodeWithTag("velocity_preset_hero").performClick()
        composeTestRule.onNodeWithTag("velocity_lazy_column")
            .performScrollToNode(hasTestTag("velocity_add_point_button"))
        composeTestRule.onNodeWithTag("velocity_add_point_button").performClick()
        composeTestRule.onNodeWithTag("velocity_lazy_column")
            .performScrollToNode(hasTestTag("velocity_export_button"))
        composeTestRule.onNodeWithTag("velocity_export_button").assertIsDisplayed()
    }

    @Test
    fun imageStudio_rendersCustomRatioAndCollageCells() {
        val src = android.graphics.Bitmap.createBitmap(320, 200, android.graphics.Bitmap.Config.ARGB_8888)
        src.eraseColor(0xFF760107.toInt())
        try {
            val out = com.example.core.image.ImageStudioEngine.renderImageRatio(
                source = src,
                config = com.example.core.image.ImageRatioConfig(
                    preset = com.example.core.image.ImageRatioPreset.CUSTOM,
                    customRatioW = 5f,
                    customRatioH = 7f,
                    fitMode = com.example.core.image.RatioFitMode.FIT_BLUR,
                    paddingFraction = 0.05f,
                    cornerRadiusFraction = 0.1f,
                ),
                previewMaxEdge = 350,
            )
            assertEquals(250, out.width)
            assertEquals(350, out.height)
            out.recycle()
        } finally {
            src.recycle()
        }

        val bounds = android.graphics.RectF(20f, 20f, 1020f, 1020f)
        com.example.core.image.CollageLayout.entries.forEach { layout ->
            val cells = com.example.core.image.ImageStudioEngine.computeCollageCells(bounds, layout, gap = 16f)
            assertEquals(layout.slotCount, cells.size)
            cells.forEach { c ->
                org.junit.Assert.assertTrue(c.width() > 50f && c.height() > 50f)
                org.junit.Assert.assertTrue(c.left >= bounds.left - 0.5f && c.right <= bounds.right + 0.5f)
                org.junit.Assert.assertTrue(c.top >= bounds.top - 0.5f && c.bottom <= bounds.bottom + 0.5f)
            }
        }
    }

    @Test
    fun imageStudio_opensFromProLabAndSwitchesModes() {
        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()

        // Navigate to Pro Lab and open Image Ratio & Studio
        composeTestRule.onNodeWithTag("nav_tab_studio").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_tool_image_studio"))
        composeTestRule.onNodeWithTag("studio_tool_image_studio").performClick()
        composeTestRule.waitForIdle()

        // Ratio Studio default mode + Custom W:H input fields
        composeTestRule.onNodeWithTag("ratio_pick_image_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("image_studio_lazy_column")
            .performScrollToNode(hasTestTag("ratio_preset_custom"))
        composeTestRule.onNodeWithTag("ratio_preset_custom").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("ratio_custom_w_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("ratio_custom_h_input").assertIsDisplayed()

        // Switch across Collage, Film Filters, and Palette & EXIF modes
        composeTestRule.onNodeWithTag("image_studio_lazy_column")
            .performScrollToNode(hasTestTag("img_mode_collage"))
        composeTestRule.onNodeWithTag("img_mode_collage").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("collage_pick_photos_button").assertIsDisplayed()

        composeTestRule.onNodeWithTag("img_mode_filters").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("img_mode_palette").performClick()
        composeTestRule.waitForIdle()
    }

    @Test
    fun mapsGeoMath_parsesNominatimOsrmOverpassAndWeatherJson() {
        val nominatimJson = """
            [{"place_id":"101","lat":"37.8199","lon":"-122.4783","name":"Golden Gate Bridge","display_name":"Golden Gate Bridge, San Francisco, California, USA","type":"bridge"}]
        """.trimIndent()
        val places = com.example.core.maps.MapsGeoMath.parseNominatimSearchJson(nominatimJson)
        assertEquals(1, places.size)
        assertEquals("Golden Gate Bridge", places[0].name)
        assertEquals(37.8199, places[0].point.lat, 0.0001)

        val osrmJson = """
            {"code":"Ok","routes":[{"distance":4250.5,"duration":390.0,"geometry":{"coordinates":[[-122.4194,37.7749],[-122.4500,37.8000],[-122.4783,37.8199]]},"legs":[{"summary":"US-101 N","steps":[{"name":"Market St","distance":800.0,"duration":90.0,"maneuver":{"type":"depart","modifier":"right","location":[-122.4194,37.7749]}},{"name":"US-101 N","distance":3450.5,"duration":300.0,"maneuver":{"type":"turn","modifier":"left","location":[-122.4500,37.8000]}}]}]}]}
        """.trimIndent()
        val routes = com.example.core.maps.MapsGeoMath.parseOsrmRoutesJson(osrmJson)
        assertEquals(1, routes.size)
        assertEquals(3, routes[0].geometry.size)
        assertEquals(2, routes[0].steps.size)
        assertEquals("Turn left onto US-101 N", routes[0].steps[1].instruction)

        val overpassJson = """
            {"elements":[{"id":55,"lat":37.7760,"lon":-122.4180,"tags":{"name":"Tesla Supercharger Civic"}}]}
        """.trimIndent()
        val pois = com.example.core.maps.MapsGeoMath.parseOverpassPoisJson(
            jsonText = overpassJson,
            center = com.example.core.maps.GeoPoint(37.7749, -122.4194),
            category = com.example.core.maps.PoiCategory.EV_CHARGER,
        )
        assertEquals(1, pois.size)
        assertEquals("Tesla Supercharger Civic", pois[0].name)

        val weatherJson = """
            {"current":{"temperature_2m":19.4,"wind_speed_10m":12.5,"weather_code":1}}
        """.trimIndent()
        val weather = com.example.core.maps.MapsGeoMath.parseOpenMeteoCurrentJson(weatherJson)
        assertNotNull(weather)
        assertEquals(19.4, weather!!.temperatureC, 0.01)
        assertEquals("Partly Cloudy", weather.conditionLabel)
    }

    @Test
    fun osm3dSceneEngine_parsesColonyLanesPitchedRoofsAnd3dTrees() {
        val overpassSceneJson = """
            {
              "elements": [
                {"type":"node","id":1,"lat":19.1297,"lon":72.8707},
                {"type":"node","id":2,"lat":19.1299,"lon":72.8709},
                {"type":"node","id":3,"lat":19.1299,"lon":72.8712},
                {"type":"node","id":4,"lat":19.1297,"lon":72.8712},
                {"type":"node","id":5,"lat":19.1296,"lon":72.8705,"tags":{"natural":"tree","height":"9","diameter_crown":"5.0","leaf_type":"broadleaved"}},
                {"type":"node","id":6,"lat":19.1295,"lon":72.8704,"tags":{"natural":"tree","height":"11","leaf_type":"needleleaved"}},
                {"type":"way","id":100,"nodes":[1,2],"tags":{"highway":"service","name":"Takshila Colony Lane"}},
                {"type":"way","id":101,"nodes":[2,3],"tags":{"highway":"footway"}},
                {"type":"way","id":102,"nodes":[3,4],"tags":{"highway":"steps"}},
                {"type":"way","id":200,"nodes":[1,2,3,4,1],"tags":{"building":"residential","building:levels":"3","roof:shape":"gabled","roof:height":"3.5","roof:colour":"terracotta"}}
              ]
            }
        """.trimIndent()

        val bundle = com.example.core.maps.Osm3dSceneEngine.parseOverpassLocalSceneJson(
            jsonText = overpassSceneJson,
            center = com.example.core.maps.GeoPoint(19.1297, 72.8707),
        )
        assertEquals(3, bundle.pathwaysCount)
        assertEquals(1, bundle.roofsCount)
        assertEquals(2, bundle.treesCount)

        val pathsFc = org.json.JSONObject(bundle.pathwaysGeoJson).getJSONArray("features")
        assertEquals(3, pathsFc.length())
        assertEquals("service", pathsFc.getJSONObject(0).getJSONObject("properties").getString("kind"))
        assertEquals("footpath", pathsFc.getJSONObject(1).getJSONObject("properties").getString("kind"))
        assertEquals("steps", pathsFc.getJSONObject(2).getJSONObject("properties").getString("kind"))

        // 1 gabled roof -> 5 ascending 3D stepped extrusion tiers
        val roofsFc = org.json.JSONObject(bundle.roofsGeoJson).getJSONArray("features")
        assertEquals(5, roofsFc.length())
        val tier0 = roofsFc.getJSONObject(0).getJSONObject("properties")
        val tier4 = roofsFc.getJSONObject(4).getJSONObject("properties")
        org.junit.Assert.assertTrue(tier0.getDouble("height") > tier0.getDouble("base"))
        org.junit.Assert.assertTrue(tier4.getDouble("base") > tier0.getDouble("base"))

        // 1 broadleaf tree (1 trunk + 3 canopy tiers = 4) + 1 conifer tree (1 trunk + 4 cone tiers = 5) = 9 features
        val treesFc = org.json.JSONObject(bundle.treesGeoJson).getJSONArray("features")
        assertEquals(9, treesFc.length())
    }

    @Test
    fun maps3D_opensFullScreenFromProLabAndTogglesLayersAndMeasureTool() {
        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()

        // Navigate to Pro Lab and open full-screen Maps 3D
        composeTestRule.onNodeWithTag("nav_tab_studio").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_tool_maps"))
        composeTestRule.onNodeWithTag("studio_tool_maps").performClick()
        composeTestRule.waitForIdle()

        // Verify full-screen Maps root, MapViewWrapper, search bar, top live compass bar, scale bar, and live GPS prompt are shown
        composeTestRule.onNodeWithTag("maps_fullscreen_root").assertIsDisplayed()
        composeTestRule.onNodeWithTag("map_view_wrapper").assertIsDisplayed()
        composeTestRule.onNodeWithTag("maps_search_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("maps_top_compass_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("maps_top_compass_bar").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("maps_top_right_compass").assertIsDisplayed()
        composeTestRule.onNodeWithTag("maps_top_right_compass").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("maps_north_lock_toggle").assertIsDisplayed()
        composeTestRule.onNodeWithTag("maps_north_lock_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("maps_north_lock_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("maps_scale_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("maps_allow_location_banner").assertIsDisplayed()

        // Open Left Sidebar Saved Routes Inbox and toggle Double-Tap Map to Favorite
        composeTestRule.onNodeWithTag("maps_sidebar_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("maps_left_sidebar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("maps_double_tap_save_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("maps_sidebar_close").performClick()
        composeTestRule.waitForIdle()

        // Open Full "More Categories" Directory overlay and close it
        composeTestRule.onNodeWithTag("maps_more_categories_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("maps_more_categories_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("maps_more_categories_close").performClick()
        composeTestRule.waitForIdle()

        // Tap the bigger speed/heading telemetry strip to open Detailed Telemetry Sheet
        composeTestRule.onNodeWithTag("maps_telemetry_detail_trigger").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("maps_telemetry_detail_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("maps_telemetry_detail_close").performClick()
        composeTestRule.waitForIdle()

        // Open Map Layers sheet and select OSM Streets & Tesla Night styles
        composeTestRule.onNodeWithTag("maps_layers_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("maps_layers_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("maps_style_osm_streets").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("maps_style_tesla_dark").performClick()
        composeTestRule.waitForIdle()

        // Activate Geodesic Measure tool
        composeTestRule.onNodeWithTag("maps_measure_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("maps_measure_hud_card").assertIsDisplayed()

        // Exit full-screen Maps back to Pro Lab hub
        composeTestRule.onNodeWithTag("maps_exit_fullscreen_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("studio_open_watermark_remover_button").assertIsDisplayed()
    }

    @Test
    fun proLab_songAndMusicDetectorToolLaunchesAndSwitchesModesAndDspFilters() {
        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("nav_tab_studio").performClick()
        composeTestRule.waitForIdle()

        // Featured Song & Music Detector hero card and Open CTA button are immediately visible above the fold (no scroll needed)
        composeTestRule.onNodeWithTag("studio_tool_music_detector").assertIsDisplayed()
        composeTestRule.onNodeWithTag("studio_open_music_detector_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("studio_open_music_detector_button").performClick()
        composeTestRule.waitForIdle()

        // Default Live Mic mode + DSP Lab controls are visible
        composeTestRule.onNodeWithTag("music_live_mic_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("music_detector_lazy_column")
            .performScrollToNode(hasTestTag("music_dsp_clean_denoise"))
        composeTestRule.onNodeWithTag("music_dsp_clean_denoise").assertIsDisplayed()
        composeTestRule.onNodeWithTag("music_dsp_vocals_mid").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("music_dsp_instrumental_side").performClick()
        composeTestRule.waitForIdle()

        // Scroll back to top mode tabs, switch to Social URL mode and verify URL input + scan button
        composeTestRule.onNodeWithTag("music_detector_lazy_column")
            .performScrollToNode(hasTestTag("music_mode_social_url"))
        composeTestRule.onNodeWithTag("music_mode_social_url").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("music_url_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("music_scan_url_button").assertIsDisplayed()

        // Switch to Local File / 2-4s Clip mode
        composeTestRule.onNodeWithTag("music_mode_local_file").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("music_pick_local_file_button").assertIsDisplayed()

        // Return cleanly to Pro Lab hub
        composeTestRule.onNodeWithTag("studio_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_tool_music_detector"))
        composeTestRule.onNodeWithTag("studio_tool_music_detector").assertIsDisplayed()
    }

    @Test
    fun proLab_soundExtractorAndSongDownloaderRenderFormatsAndNavigateCleanly() {
        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("nav_tab_studio").performClick()
        composeTestRule.waitForIdle()

        // Open Sound Extractor
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_tool_sound_extractor"))
        composeTestRule.onNodeWithTag("studio_tool_sound_extractor").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("sound_extractor_url_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sound_extractor_inspect_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sound_extractor_extract_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sound_extractor_lazy_column")
            .performScrollToNode(hasTestTag("sound_extractor_format_flac"))
        composeTestRule.onNodeWithTag("sound_extractor_format_flac").performClick()
        composeTestRule.waitForIdle()

        // Return to Pro Lab and open Song Downloader
        composeTestRule.onNodeWithTag("studio_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_tool_song_downloader"))
        composeTestRule.onNodeWithTag("studio_tool_song_downloader").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("song_downloader_url_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("song_downloader_fetch_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("song_downloader_download_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("song_downloader_lazy_column")
            .performScrollToNode(hasTestTag("song_downloader_format_mp3"))
        composeTestRule.onNodeWithTag("song_downloader_format_mp3").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("studio_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("studio_hub_lazy_column").assertIsDisplayed()
    }

    @Test
    fun imageStudioUiState_predictedRatioDimensionsRespectSmallImagesAndDefaultFallback() {
        val smallState = com.example.ui.features.image.ImageStudioUiState(
            sourceWidth = 600,
            sourceHeight = 800,
            ratioConfig = com.example.core.image.ImageRatioConfig(
                preset = com.example.core.image.ImageRatioPreset.IG_PORTRAIT_4_5,
                resolution = com.example.core.image.RatioOutputResolution.MATCH_SOURCE,
            ),
        )
        assertEquals(640 to 800, smallState.predictedRatioDimensions)

        val unloadedState = com.example.ui.features.image.ImageStudioUiState(
            sourceWidth = 0,
            sourceHeight = 0,
            ratioConfig = com.example.core.image.ImageRatioConfig(
                preset = com.example.core.image.ImageRatioPreset.SQUARE_1_1,
                resolution = com.example.core.image.RatioOutputResolution.MATCH_SOURCE,
            ),
        )
        assertEquals(1080 to 1080, unloadedState.predictedRatioDimensions)
    }

    @Test
    fun audioViewModels_handleBlankValidationFormatSelectionAndUrlChanges() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()

        val extractorVm = com.example.ui.features.audio.SoundExtractorViewModel(app)
        extractorVm.inspectVideoAudio()
        assertNotNull(extractorVm.uiState.value.errorMessage)
        extractorVm.onUrlChanged("https://youtube.com/watch?v=test123")
        assertEquals(null, extractorVm.uiState.value.errorMessage)
        extractorVm.selectFormat(com.example.core.media.AudioExportFormat.FLAC)
        assertEquals(com.example.core.media.AudioExportFormat.FLAC, extractorVm.uiState.value.selectedFormat)

        val downloaderVm = com.example.ui.features.audio.SongDownloaderViewModel(app)
        downloaderVm.fetchSongInfo()
        assertNotNull(downloaderVm.uiState.value.errorMessage)
        downloaderVm.onUrlChanged("https://open.spotify.com/track/test")
        assertEquals(null, downloaderVm.uiState.value.errorMessage)
        downloaderVm.selectFormat(com.example.core.media.AudioExportFormat.OPUS)
        assertEquals(com.example.core.media.AudioExportFormat.OPUS, downloaderVm.uiState.value.selectedFormat)
    }

    @Test
    fun neuralVoiceStudio_switchesEnginesShowsGithubModelsAndUncompressedOptions() {
        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("nav_tab_voice").performClick()
        composeTestRule.waitForIdle()

        // Verify engine filters for Kokoro-82M, Piper VITS, Edge-TTS, and XTTS/Chatterbox
        composeTestRule.onNodeWithTag("voice_engine_kokoro").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("voice_card_kokoro_adam").assertIsDisplayed()

        composeTestRule.onNodeWithTag("voice_engine_piper").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("voice_card_piper_ryan").assertIsDisplayed()

        composeTestRule.onNodeWithTag("voice_engine_edge").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("voice_card_edge_andrew").assertIsDisplayed()

        // Verify Tuning & PCM section via Voice Studio Sidebar
        composeTestRule.onNodeWithTag("voice_sidebar_tuning").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("voice_bitdepth_24").assertIsDisplayed()
        composeTestRule.onNodeWithTag("voice_bitdepth_16").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("voice_pure_uncompressed_switch").assertIsDisplayed()

        // Verify Self-Hosted Clone Servers section via Voice Studio Sidebar
        composeTestRule.onNodeWithTag("voice_sidebar_servers").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("voice_lazy_column")
            .performScrollToNode(hasTestTag("voice_xtts_server_url_input"))
        composeTestRule.onNodeWithTag("voice_xtts_server_url_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("voice_lazy_column")
            .performScrollToNode(hasTestTag("voice_chatterbox_server_url_input"))
        composeTestRule.onNodeWithTag("voice_chatterbox_server_url_input").assertIsDisplayed()
    }

    @Test
    fun wholeAppTranslator_translatesMainScreensAcrossLanguages() {
        val hi = com.example.core.i18n.AppLanguageCatalog.findByTag("hi")
        val ja = com.example.core.i18n.AppLanguageCatalog.findByTag("ja")
        val pl = com.example.core.i18n.AppLanguageCatalog.findByTag("pl")

        assertEquals("मीडिया डाउनलोडर", com.example.core.i18n.WholeAppTranslator.translate(hi, "Media Downloader"))
        assertEquals("メディアダウンローダー", com.example.core.i18n.WholeAppTranslator.translate(ja, "Media Downloader"))
        assertEquals("Pobieranie mediów", com.example.core.i18n.WholeAppTranslator.translate(pl, "Media Downloader"))
        assertEquals("स्टूडियो डेस्क", com.example.core.i18n.WholeAppTranslator.translate(hi, "Studio Desk"))
    }

    @Test
    fun linkBypassEngine_extractsBase64MetaRefreshBlocksAdsAndStripsTrackers() {
        org.junit.Assert.assertTrue(com.example.core.bypass.AdTrackerBlocklist.isBlockedUrl("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"))
        org.junit.Assert.assertTrue(com.example.core.bypass.AdTrackerBlocklist.isBlockedUrl("https://cdn.popads.net/pop.js"))
        org.junit.Assert.assertFalse(com.example.core.bypass.AdTrackerBlocklist.isBlockedUrl("https://github.com/openai/whisper"))

        val (cleanUrl, stripped) = com.example.core.bypass.AdTrackerBlocklist.stripTrackingParams(
            "https://example.org/watch?v=abc123&utm_source=twitter&fbclid=999"
        )
        assertEquals("https://example.org/watch?v=abc123", cleanUrl)
        assertEquals(2, stripped.size)

        // Base64 of "https://cdn.example.org/video.mp4"
        val b64 = java.util.Base64.getEncoder().encodeToString("https://cdn.example.org/video.mp4".toByteArray())
        val sampleHtml = """
            <html><head><title>Please wait 5 seconds</title></head>
            <body><script>var target = atob("$b64");</script></body></html>
        """.trimIndent()
        val analysis = com.example.core.bypass.LinkBypassEngine.analyzeRawHtmlForTargets("https://short.link/xyz", sampleHtml)
        org.junit.Assert.assertTrue(analysis.looksLikeJsChallenge)
        org.junit.Assert.assertTrue(analysis.signals.any { it.extractedUrl == "https://cdn.example.org/video.mp4" })
    }

    @Test
    fun proLab_linkBypassToolOpensAndSwitchesStacksAndCodeExporter() {
        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("nav_tab_studio").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_open_link_bypass_button"))
        composeTestRule.onNodeWithTag("studio_open_link_bypass_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("link_bypass_url_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("link_bypass_mode_headless_browser").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("link_bypass_adblock_switch").assertIsDisplayed()
        composeTestRule.onNodeWithTag("link_bypass_lazy_column")
            .performScrollToNode(hasTestTag("link_bypass_code_exporter_header"))
        composeTestRule.onNodeWithTag("link_bypass_code_exporter_header").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("link_bypass_export_playwright_js").assertIsDisplayed()
    }

    @Test
    fun proLab_keptIntelligencePagesOpenCleanlyAndRemovedPagesDoNotExist() {
        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("nav_tab_studio").performClick()
        composeTestRule.waitForIdle()

        val keptPages = listOf(
            "studio_open_local_assistant_button" to "local_assistant_screen",
            "studio_open_gallery_memory_button" to "gallery_memory_screen",
            "studio_open_notification_inbox_button" to "notification_inbox_screen",
            "studio_open_pdf_studio_button" to "pdf_studio_screen",
            "studio_open_scanner_studio_button" to "scanner_studio_screen",
        )

        keptPages.forEach { (openTag, screenTag) ->
            composeTestRule.onNodeWithTag("studio_hub_lazy_column")
                .performScrollToNode(hasTestTag(openTag))
            composeTestRule.onNodeWithTag(openTag).performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag(screenTag).assertIsDisplayed()
            composeTestRule.onNodeWithTag("studio_back_button").performClick()
            composeTestRule.waitForIdle()
        }

        // Verify removed bloated dedicated pages are gone from Pro Lab
        val removedTags = listOf(
            "studio_open_json_lab_button",
            "studio_open_workflow_engine_button",
            "studio_open_storage_forensics_button",
            "studio_open_personal_vault_button",
            "studio_open_file_workspace_button",
        )
        removedTags.forEach { tag ->
            assertEquals(0, composeTestRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size)
        }
    }

    @Test
    fun proLab_autoStepWallAutomationOpensInWebFetcherAndLinkBypass() {
        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("nav_tab_studio").performClick()
        composeTestRule.waitForIdle()

        // 1. Open Universal Web Fetcher and switch to Auto-Step Wall Automation mode
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_open_web_fetcher_button"))
        composeTestRule.onNodeWithTag("studio_open_web_fetcher_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("webfetch_mode_auto_step").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("web_fetcher_screen_list")
            .performScrollToNode(hasTestTag("webfetch_auto_step_start_button"))
        composeTestRule.onNodeWithTag("webfetch_auto_step_start_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("webfetch_auto_step_toggle_adblock").assertIsDisplayed()

        // Navigate back to Pro Lab hub
        composeTestRule.onNodeWithTag("studio_back_button").performClick()
        composeTestRule.waitForIdle()

        // 2. Open Link Unshortener & Bypass and switch to Auto-Step Crawler mode
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_open_link_bypass_button"))
        composeTestRule.onNodeWithTag("studio_open_link_bypass_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("link_bypass_mode_auto_step_crawler").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("link_bypass_lazy_column")
            .performScrollToNode(hasTestTag("bypass_auto_step_start_button"))
        composeTestRule.onNodeWithTag("bypass_auto_step_start_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("bypass_auto_step_toggle_autoscroll").assertIsDisplayed()

        // Expand Custom Keyword Weights editor and verify input + add button
        composeTestRule.onNodeWithTag("bypass_auto_step_keyword_weights_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bypass_auto_step_keyword_input").assertExists()
        composeTestRule.onNodeWithTag("bypass_auto_step_keyword_add_button").assertExists()

        // Collapse weights editor, then expand Local Ollama Server Manager and verify controls exist
        composeTestRule.onNodeWithTag("bypass_auto_step_keyword_weights_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bypass_auto_step_ollama_manager_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bypass_auto_step_ollama_start_server_button").assertExists()
        composeTestRule.onNodeWithTag("bypass_auto_step_ollama_check_server_button").assertExists()
        composeTestRule.onNodeWithTag("bypass_auto_step_ollama_pull_model_button").assertExists()
    }

    @Test
    fun proLab_realOnnxLocalAssistantCatalogAndGalleryVerificationDisplay() {
        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()

        // 0. Media Downloader shows right-hand Local AI Assistant card
        composeTestRule.onNodeWithTag("fetch_lazy_column")
            .performScrollToNode(hasTestTag("assistant_right_hand_inactive_fetcher"))
        composeTestRule.onNodeWithTag("assistant_right_hand_inactive_fetcher").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_tab_studio").performClick()
        composeTestRule.waitForIdle()

        // 1. Real Local AI Assistant (ONNX) displays downloadable model catalog & workflow automation controls
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_open_local_assistant_button"))
        composeTestRule.onNodeWithTag("studio_open_local_assistant_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("local_assistant_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("local_assistant_lazy_column")
            .performScrollToNode(hasTestTag("assistant_download_assistant_qwen25_05b_onnx"))
        composeTestRule.onNodeWithTag("assistant_download_assistant_qwen25_05b_onnx").assertIsDisplayed()
        composeTestRule.onNodeWithTag("local_assistant_lazy_column")
            .performScrollToNode(hasTestTag("assistant_download_assistant_deepseek_r1_15b_onnx"))
        composeTestRule.onNodeWithTag("assistant_download_assistant_deepseek_r1_15b_onnx").assertIsDisplayed()
        composeTestRule.onNodeWithTag("local_assistant_lazy_column")
            .performScrollToNode(hasTestTag("assistant_download_assistant_distilbart_cnn_onnx"))
        composeTestRule.onNodeWithTag("assistant_download_assistant_distilbart_cnn_onnx").assertIsDisplayed()

        composeTestRule.onNodeWithTag("studio_back_button").performClick()
        composeTestRule.waitForIdle()

        // 2. Gallery Memory (Photos): shows Photos & Gallery Access Verification Card
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_open_gallery_memory_button"))
        composeTestRule.onNodeWithTag("studio_open_gallery_memory_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("gallery_verification_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("gallery_verify_access_button").assertIsDisplayed()
    }

    @Test
    fun cutoutCanvasComposer_computesDimensionsRendersAllBackdropsAndEncodesAllFormats() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // 1. Dimension calculations across ratios, presets, and custom WxH
        assertEquals(
            1080 to 1080,
            com.example.core.cutout.CutoutCanvasComposer.computeOutputDimensions(
                sourceW = 1600,
                sourceH = 1200,
                config = com.example.core.cutout.CutoutExportConfig(
                    aspectRatio = com.example.core.cutout.CutoutAspectRatio.SQUARE_1_1,
                    resolutionPreset = com.example.core.cutout.CutoutResolutionPreset.HD_1080,
                ),
            ),
        )
        assertEquals(
            3072 to 3840,
            com.example.core.cutout.CutoutCanvasComposer.computeOutputDimensions(
                sourceW = 1200,
                sourceH = 1600,
                config = com.example.core.cutout.CutoutExportConfig(
                    aspectRatio = com.example.core.cutout.CutoutAspectRatio.PORTRAIT_4_5,
                    resolutionPreset = com.example.core.cutout.CutoutResolutionPreset.UHD_4K,
                ),
            ),
        )
        assertEquals(
            1200 to 630,
            com.example.core.cutout.CutoutCanvasComposer.computeOutputDimensions(
                sourceW = 800,
                sourceH = 800,
                config = com.example.core.cutout.CutoutExportConfig(
                    aspectRatio = com.example.core.cutout.CutoutAspectRatio.CUSTOM_WH,
                    resolutionPreset = com.example.core.cutout.CutoutResolutionPreset.CUSTOM_PX,
                    customWidthPx = 1200,
                    customHeightPx = 630,
                ),
            ),
        )
        assertEquals(0xFFFF5733.toInt(), com.example.core.cutout.CutoutCanvasComposer.parseHexColor("#FF5733"))
        assertEquals("#FF5733", com.example.core.cutout.CutoutCanvasComposer.formatHexColor(0xFFFF5733.toInt()))

        // 2. Render framed cutout across studio solid, gradient, blurred original, and custom hex color
        val src = android.graphics.Bitmap.createBitmap(120, 120, android.graphics.Bitmap.Config.ARGB_8888)
        src.eraseColor(0xFF1D4ED8.toInt())
        val mask = ByteArray(120 * 120) { idx ->
            val x = idx % 120
            val y = idx / 120
            if (x in 30..90 && y in 30..90) 255.toByte() else 0.toByte()
        }
        try {
            val styles = listOf(
                com.example.core.cutout.CutoutBackgroundStyle.CHROMA_GREEN,
                com.example.core.cutout.CutoutBackgroundStyle.SUNSET_GLOW,
                com.example.core.cutout.CutoutBackgroundStyle.BLURRED_ORIGINAL,
                com.example.core.cutout.CutoutBackgroundStyle.CUSTOM_COLOR,
            )
            val cfg = com.example.core.cutout.CutoutExportConfig(
                aspectRatio = com.example.core.cutout.CutoutAspectRatio.CUSTOM_WH,
                resolutionPreset = com.example.core.cutout.CutoutResolutionPreset.CUSTOM_PX,
                customWidthPx = 160,
                customHeightPx = 200,
                fitMode = com.example.core.cutout.CutoutFitMode.PADDED,
                customColorArgb = 0xFF10B981.toInt(),
            )
            styles.forEach { style ->
                val out = com.example.core.cutout.CutoutCanvasComposer.renderFramedCutout(
                    source = src,
                    cleanForegroundSource = src,
                    alphaMask = mask,
                    backgroundStyle = style,
                    config = cfg,
                )
                assertEquals(160, out.width)
                assertEquals(200, out.height)
                out.recycle()
            }

            // 3. Encode raster formats (PNG, JPG, WEBP, WEBP_LOSSLESS) and verify PDF format contract
            // (Android's native PdfDocument JNI is unimplemented in Robolectric JVM)
            listOf(
                com.example.core.cutout.CutoutExportFormat.PNG,
                com.example.core.cutout.CutoutExportFormat.JPG,
                com.example.core.cutout.CutoutExportFormat.WEBP,
                com.example.core.cutout.CutoutExportFormat.WEBP_LOSSLESS,
            ).forEach { fmt ->
                val file = com.example.core.cutout.CutoutCanvasComposer.encodeToTempFile(context, src, fmt, quality = 90)
                org.junit.Assert.assertTrue("Exported ${fmt.label} should exist and be non-empty", file.exists() && file.length() > 0L)
                file.delete()
            }
            assertEquals("application/pdf", com.example.core.cutout.CutoutExportFormat.PDF.mimeType)
            assertEquals("pdf", com.example.core.cutout.CutoutExportFormat.PDF.extension)
            org.junit.Assert.assertFalse(com.example.core.cutout.CutoutExportFormat.PDF.supportsAlpha)
        } finally {
            src.recycle()
        }
    }

    @Test
    fun storageForensics_computesPerceptualDHashForSimilarAndDifferentBitmaps() {
        val leftLight = android.graphics.Bitmap.createBitmap(128, 128, android.graphics.Bitmap.Config.ARGB_8888)
        val rightLight = android.graphics.Bitmap.createBitmap(128, 128, android.graphics.Bitmap.Config.ARGB_8888)
        for (y in 0 until 128) {
            for (x in 0 until 128) {
                val g1 = (255 - (x * 2).coerceAtMost(255))
                val g2 = (x * 2).coerceAtMost(255)
                leftLight.setPixel(x, y, android.graphics.Color.rgb(g1, g1, g1))
                rightLight.setPixel(x, y, android.graphics.Color.rgb(g2, g2, g2))
            }
        }
        val resizedCopy = android.graphics.Bitmap.createScaledBitmap(leftLight, 64, 64, true)
        try {
            val hOrig = com.example.core.storage.StorageForensicsEngine.computePhotoDHash(leftLight)
            val hResized = com.example.core.storage.StorageForensicsEngine.computePhotoDHash(resizedCopy)
            val hOpposite = com.example.core.storage.StorageForensicsEngine.computePhotoDHash(rightLight)

            val distSame = com.example.core.storage.StorageForensicsEngine.hammingDistance(hOrig, hResized)
            val distDiff = com.example.core.storage.StorageForensicsEngine.hammingDistance(hOrig, hOpposite)
            org.junit.Assert.assertTrue("Resized copy should match closely (dist=$distSame)", distSame <= 4)
            org.junit.Assert.assertTrue("Opposite gradient should be far apart (dist=$distDiff)", distDiff >= 24)
        } finally {
            leftLight.recycle()
            rightLight.recycle()
            resizedCopy.recycle()
        }
    }

    @Test
    fun cutoutAndAssistantAndGalleryUpgrades_renderAllNewControls() {
        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()

        // 1. Cutout Studio: expanded backdrop categories, ratio, custom WxH, and extra formats
        composeTestRule.onNodeWithTag("nav_tab_cutout").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cutout_lazy_column")
            .performScrollToNode(hasTestTag("cutout_bg_cat_gradients"))
        composeTestRule.onNodeWithTag("cutout_bg_cat_gradients").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cutout_lazy_column")
            .performScrollToNode(hasTestTag("cutout_custom_w_input"))
        composeTestRule.onNodeWithTag("cutout_custom_w_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cutout_custom_h_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cutout_swap_wh_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cutout_lazy_column")
            .performScrollToNode(hasTestTag("cutout_format_pdf"))
        composeTestRule.onNodeWithTag("cutout_format_jpg").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cutout_format_webp").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cutout_format_pdf").assertIsDisplayed()

        // 2. Local AI Assistant: clean ONNX model hub with zero old fake suggestions
        composeTestRule.onNodeWithTag("nav_tab_studio").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_open_local_assistant_button"))
        composeTestRule.onNodeWithTag("studio_open_local_assistant_button").performClick()
        composeTestRule.waitForIdle()
        org.junit.Assert.assertEquals(
            0,
            composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("15% of 2480", substring = true))
                .fetchSemanticsNodes().size,
        )
        org.junit.Assert.assertEquals(
            0,
            composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("Private Local Assistant ready", substring = true))
                .fetchSemanticsNodes().size,
        )
        composeTestRule.onNodeWithTag("local_assistant_lazy_column")
            .performScrollToNode(hasTestTag("assistant_prompt_input"))
        composeTestRule.onNodeWithTag("assistant_prompt_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("studio_back_button").performClick()
        composeTestRule.waitForIdle()

        // 3. Gallery Memory: Quick OCR & Permission auto-fetch controls
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_open_gallery_memory_button"))
        composeTestRule.onNodeWithTag("studio_open_gallery_memory_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("gallery_verify_access_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("gallery_quick_ocr_button").assertIsDisplayed()
    }

    @Test
    fun temporalWorkflowEngine_persistsAndResumesFromCrashCheckpoint() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val wf = com.example.core.workflow.TemporalFirecrawlEngine.createDefaultWorkflow("https://example.com/test")
        val sampleHtml = "<html><head><title>Durable Test</title></head><body><main><p>Temporal checkpoint verified.</p></main></body></html>"

        val completed = kotlinx.coroutines.runBlocking {
            com.example.core.workflow.TemporalFirecrawlEngine.executeOrResumeWorkflow(
                context = context,
                initialWorkflow = wf,
                offlineHtmlOverride = sampleHtml,
            )
        }
        org.junit.Assert.assertTrue(completed.isComplete)
        assertEquals(4, completed.completedCount)
        org.junit.Assert.assertTrue(completed.markdownOutput.contains("Temporal checkpoint verified."))

        val reloaded = com.example.core.workflow.TemporalFirecrawlEngine.loadAllWorkflows(context)
        org.junit.Assert.assertTrue(reloaded.any { it.workflowId == wf.workflowId && it.isComplete })
        com.example.core.workflow.TemporalFirecrawlEngine.deleteWorkflow(context, wf.workflowId)
    }

    @Test
    fun jsonLab_repairsBrokenJsonEvaluatesJqPipesAndRoundTripsGron() {
        val broken = """
            ```json
            {
              // broken LLM output
              name: 'Clipper',
              active: True,
              items: [
                { id: 1, label: 'Alpha', ok: True, },
                { id: 2, label: 'Beta', ok: False }
              ],
              meta: None,
            ```
        """.trimIndent()
        val repaired = com.example.core.jsonlab.JsonLabEngine.repairJson(broken)
        org.junit.Assert.assertTrue("Repaired JSON should be valid", repaired.isValidAfterRepair)
        org.junit.Assert.assertTrue(repaired.fixesApplied.size >= 4)

        val jqRes = com.example.core.jsonlab.JsonLabEngine.evaluateJq(
            repaired.repairedJson,
            ".items[] | select(.ok == true) | .label",
        )
        assertEquals(null, jqRes.error)
        assertEquals(1, jqRes.matchedCount)
        assertEquals("\"Alpha\"", jqRes.output.trim())

        val gron = com.example.core.jsonlab.JsonLabEngine.toGron(repaired.repairedJson)
        org.junit.Assert.assertTrue(gron.lines.any { it.contains("json.items[0].label = \"Alpha\";") })
        val rebuilt = com.example.core.jsonlab.JsonLabEngine.fromGron(gron.lines.joinToString("\n"))
        org.junit.Assert.assertTrue(rebuilt.contains("\"Alpha\"") && rebuilt.contains("\"Clipper\""))
    }

    @Test
    fun openSourceUpgrades_captionsSyncBen3VideoBgDemucsUpscaleStealthAndOnnxAssistantRenderCleanly() {
        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()

        // 1. Upscale tab: Real-ESRGAN / Upscayl ONNX section
        composeTestRule.onNodeWithTag("nav_tab_upscale").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("upscale_lazy_column")
            .performScrollToNode(hasTestTag("upscale_realesrgan_pick_photo_button"))
        composeTestRule.onNodeWithTag("upscale_realesrgan_pick_photo_button").assertIsDisplayed()

        // 2. Cutout tab: switch seamlessly to Video BG Remover (BEN3) and confirm Copy CLI card is removed
        composeTestRule.onNodeWithTag("nav_tab_cutout").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("cutout_mode_video_ben3_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("video_bg_remover_screen").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodes(hasTestTag("video_bg_copy_cli_button")).fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag("cutout_mode_photo_button").performClick()
        composeTestRule.waitForIdle()

        // 3. Pro Lab: Demucs & DeepFilterNet, Captions Sync, Link Bypass Stealth, and ONNX Local AI Assistant
        composeTestRule.onNodeWithTag("nav_tab_studio").performClick()
        composeTestRule.waitForIdle()

        // Demucs & DeepFilterNet
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_open_audio_stem_denoise_button"))
        composeTestRule.onNodeWithTag("studio_open_audio_stem_denoise_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("audio_stem_denoise_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("studio_back_button").performClick()
        composeTestRule.waitForIdle()

        // Captions Studio: Whisper ASR + VAD Voice Sync controls
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_tool_captions"))
        composeTestRule.onNodeWithTag("studio_tool_captions").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("captions_whisper_transcribe_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("captions_vad_sync_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("studio_back_button").performClick()
        composeTestRule.waitForIdle()

        // Link Bypass: Scrapling + Camoufox + Crawlee stealth card + Right-Hand Assistant shortcut
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_open_link_bypass_button"))
        composeTestRule.onNodeWithTag("studio_open_link_bypass_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("link_bypass_lazy_column")
            .performScrollToNode(hasTestTag("assistant_right_hand_inactive_link_bypass"))
        composeTestRule.onNodeWithTag("assistant_right_hand_inactive_link_bypass").assertIsDisplayed()
        composeTestRule.onNodeWithTag("link_bypass_lazy_column")
            .performScrollToNode(hasTestTag("link_bypass_stealth_lab_header"))
        composeTestRule.onNodeWithTag("link_bypass_stealth_lab_header").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("link_bypass_lazy_column")
            .performScrollToNode(hasTestTag("link_bypass_scrapling_test_button"))
        composeTestRule.onNodeWithTag("link_bypass_scrapling_test_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("studio_back_button").performClick()
        composeTestRule.waitForIdle()

        // Local AI Assistant (ONNX): real downloadable models + direct/crawl runner
        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_open_local_assistant_button"))
        composeTestRule.onNodeWithTag("studio_open_local_assistant_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("local_assistant_lazy_column")
            .performScrollToNode(hasTestTag("assistant_run_crawl_button"))
        composeTestRule.onNodeWithTag("assistant_run_crawl_button").assertIsDisplayed()
    }

    @Test
    fun vault_realVsFakeDecoyPinIsolationAndRekeyToPatternLock() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val vaultDir = java.io.File(ctx.filesDir, "personal_vault")
        vaultDir.deleteRecursively()
        try {
            val realKey = com.example.core.vault.VaultCryptoEngine.initializeVaultWithFormat(
                context = ctx,
                secret = "4829",
                lockFormat = com.example.core.vault.VaultLockFormat.PIN_NUMERIC,
                decoySecret = "1357",
            )
            com.example.core.vault.VaultCryptoEngine.saveEncryptedRecords(
                context = ctx,
                records = listOf(
                    com.example.core.vault.VaultRecord(
                        category = com.example.core.vault.VaultCategory.PHOTO,
                        title = "Private_Passport.jpg",
                    ),
                ),
                key = realKey,
                space = com.example.core.vault.VaultSpace.REAL,
            )

            // Wrong PIN MUST be rejected (impossible to unlock)
            assertNull(com.example.core.vault.VaultCryptoEngine.unlockVaultSession(ctx, "0000"))

            // Real PIN unlocks REAL space with real hidden items
            val realSession = com.example.core.vault.VaultCryptoEngine.unlockVaultSession(ctx, "4829")
            assertNotNull(realSession)
            assertEquals(com.example.core.vault.VaultSpace.REAL, realSession!!.space)
            assertEquals(1, realSession.records.size)
            assertEquals("Private_Passport.jpg", realSession.records.first().title)

            // Fake / Decoy PIN unlocks isolated DECOY space with ZERO real items exposed!
            val decoySession = com.example.core.vault.VaultCryptoEngine.unlockVaultSession(ctx, "1357")
            assertNotNull(decoySession)
            assertEquals(com.example.core.vault.VaultSpace.DECOY, decoySession!!.space)
            assertEquals(0, decoySession.records.size)

            // Switch Real Vault lock format to 3x3 Pattern and re-encrypt
            val patToken = com.example.core.vault.VaultCryptoEngine.encodePatternSecret(listOf(0, 3, 6, 7, 8))
            com.example.core.vault.VaultCryptoEngine.rekeyRealVault(
                context = ctx,
                newSecret = patToken,
                newFormat = com.example.core.vault.VaultLockFormat.PATTERN_3X3,
                oldKey = realKey,
                records = realSession.records,
            )
            // Old PIN no longer works; new Pattern unlocks all real records!
            assertNull(com.example.core.vault.VaultCryptoEngine.unlockVaultSession(ctx, "4829"))
            val patSession = com.example.core.vault.VaultCryptoEngine.unlockVaultSession(ctx, patToken)
            assertNotNull(patSession)
            assertEquals(com.example.core.vault.VaultLockFormat.PATTERN_3X3, patSession!!.lockFormat)
            assertEquals("Private_Passport.jpg", patSession.records.first().title)
        } finally {
            vaultDir.deleteRecursively()
        }
    }

    @Test
    fun proLab_scannerStudioOpensAndGeneratesVerifiedScannableCode() {
        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("nav_tab_studio").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("studio_hub_lazy_column")
            .performScrollToNode(hasTestTag("studio_open_scanner_studio_button"))
        composeTestRule.onNodeWithTag("studio_open_scanner_studio_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("scanner_studio_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("scanner_tab_create").assertIsDisplayed()
        composeTestRule.onNodeWithTag("scanner_tab_scan").assertIsDisplayed()
        composeTestRule.onNodeWithTag("scanner_save_png_button").assertIsDisplayed()

        // Switch to Live Scanner tab and confirm camera + gallery scan controls render
        composeTestRule.onNodeWithTag("scanner_tab_scan").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("scanner_toggle_camera_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("scanner_scan_image_button").assertIsDisplayed()
    }

    @Test
    fun jsonAutoRepair_silentlyHealsMalformedJsonAndTracksRepairs() {
        val before = com.example.core.jsonlab.JsonAutoRepair.totalRepairsApplied
        val brokenObj = """
            ```json
            {
              // malformed payload from remote API
              title: 'Clipper Stream',
              ok: True,
              formats: [ { ext: 'mp4', height: 1080, }, ],
            ```
        """.trimIndent()
        val parsedObj = com.example.core.jsonlab.JsonAutoRepair.parseObjectSafe(brokenObj)
        assertNotNull(parsedObj)
        assertEquals("Clipper Stream", parsedObj!!.getString("title"))
        org.junit.Assert.assertTrue(parsedObj.getBoolean("ok"))
        assertEquals(1080, parsedObj.getJSONArray("formats").getJSONObject(0).getInt("height"))
        org.junit.Assert.assertTrue(com.example.core.jsonlab.JsonAutoRepair.totalRepairsApplied > before)

        val brokenArr = "[ { path: 'model.onnx', type: 'file', }, ]"
        val parsedArr = com.example.core.jsonlab.JsonAutoRepair.parseArraySafe(brokenArr)
        assertNotNull(parsedArr)
        assertEquals("model.onnx", parsedArr!!.getJSONObject(0).getString("path"))
    }

    @Test
    fun openSourceModelHub_fixesDemucs401UrlAndExposesFiveStrongLocalOnnxAssistantModels() {
        val demucs = com.example.core.models.OpenSourceModelHub.getSpec(com.example.core.models.OpenSourceModelHub.ID_DEMUCS_HT)
        assertNotNull(demucs)
        org.junit.Assert.assertFalse(
            "Demucs must NOT use dead 401 onnx-community/htdemucs-onnx URL",
            demucs!!.downloadUrl.contains("onnx-community/htdemucs-onnx"),
        )
        org.junit.Assert.assertTrue(
            "Demucs should point to public StemSplitio/htdemucs-onnx repo",
            demucs.downloadUrl.contains("StemSplitio/htdemucs-onnx"),
        )

        val assistantModels = com.example.core.models.OpenSourceModelHub.catalog.filter {
            it.category == com.example.core.models.OpenSourceModelCategory.LOCAL_AI_ASSISTANT
        }
        assertEquals(5, assistantModels.size)
        assistantModels.forEach { spec ->
            assertEquals(com.example.core.models.ModelArchiveType.MULTI_FILE_BUNDLE, spec.archiveType)
            org.junit.Assert.assertNotEquals(
                com.example.core.models.LocalAssistantTaskRole.NONE,
                spec.taskRole,
            )
            org.junit.Assert.assertTrue(
                "${spec.id} must include tokenizer.json",
                spec.bundleFiles.any { it.relativePath == "tokenizer.json" },
            )
            org.junit.Assert.assertTrue(
                "${spec.id} must include config.json",
                spec.bundleFiles.any { it.relativePath == "config.json" },
            )
            org.junit.Assert.assertTrue(
                "${spec.id} must include real .onnx weight file",
                spec.bundleFiles.any { it.relativePath.endsWith(".onnx") },
            )
        }
    }

    @Test
    fun huggingFaceTokenizer_roundTripsBothUnigramSentencePieceAndByteLevelBpe() {
        // 1. Unigram / SentencePiece tokenizer.json (Flan-T5 format)
        val unigramJson = """
            {
              "model": {
                "type": "Unigram",
                "unk_id": 2,
                "vocab": [
                  ["<pad>", 0.0],
                  ["</s>", 0.0],
                  ["<unk>", 0.0],
                  ["\u2581hello", -1.5],
                  ["\u2581world", -1.8],
                  ["\u2581", -2.5],
                  ["h", -5.0], ["e", -5.0], ["l", -5.0], ["o", -5.0]
                ]
              },
              "added_tokens": [
                {"id": 1, "content": "</s>", "special": true}
              ]
            }
        """.trimIndent()
        val spTok = com.example.core.assistant.HuggingFaceTokenizer.loadFromJsonString(unigramJson)
        val spIds = spTok.encode("hello world", addEos = true)
        assertEquals(3, spIds.size)
        assertEquals(3L, spIds[0])
        assertEquals(4L, spIds[1])
        assertEquals(1L, spIds[2])
        assertEquals("hello world", spTok.decode(spIds, skipSpecialTokens = true))

        // 2. Byte-Level BPE tokenizer.json (SmolLM2 / Qwen2.5 format)
        val bpeJson = """
            {
              "model": {
                "type": "BPE",
                "vocab": {
                  "<|im_start|>": 0,
                  "<|im_end|>": 1,
                  "h": 2, "i": 3, "hi": 4,
                  "\u0120": 5, "a": 6, "i": 3, "\u0120a": 7, "\u0120ai": 8
                },
                "merges": ["h i", "\u0120 a", "\u0120a i"]
              },
              "added_tokens": [
                {"id": 0, "content": "<|im_start|>", "special": true},
                {"id": 1, "content": "<|im_end|>", "special": true}
              ],
              "decoder": {"type": "ByteLevel"}
            }
        """.trimIndent()
        val bpeTok = com.example.core.assistant.HuggingFaceTokenizer.loadFromJsonString(bpeJson)
        val bpeIds = bpeTok.encode("<|im_start|>hi ai<|im_end|>")
        org.junit.Assert.assertTrue(bpeIds.contains(0L))
        org.junit.Assert.assertTrue(bpeIds.contains(4L))
        org.junit.Assert.assertTrue(bpeIds.contains(8L))
        org.junit.Assert.assertTrue(bpeIds.contains(1L))
        assertEquals("hi ai", bpeTok.decode(bpeIds, skipSpecialTokens = true))
    }

    @Test
    fun assistantWorkflowHub_rejectsUndownloadedActivationAndDisablesRiskyAllFilesSettings() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()

        // Must never open risky MANAGE_EXTERNAL_STORAGE Settings that caused ColorOS crashes
        org.junit.Assert.assertFalse(com.example.core.storage.DevicePermissionsHelper.supportsAllFilesAccessSettings())
        org.junit.Assert.assertFalse(com.example.core.storage.DevicePermissionsHelper.hasAllFilesAccess())

        // Cannot activate an ONNX model that has not been downloaded (zero fake simulation!)
        val res = kotlinx.coroutines.runBlocking {
            com.example.core.assistant.AssistantWorkflowHub.activateModel(
                ctx,
                com.example.core.models.OpenSourceModelHub.ID_ASSISTANT_QWEN25_05B,
            )
        }
        org.junit.Assert.assertTrue("Activating undownloaded model must fail", res.isFailure)
        org.junit.Assert.assertFalse(com.example.core.assistant.AssistantWorkflowHub.state.value.isActivated)

        // Toggle persistence works cleanly without crashing
        com.example.core.assistant.AssistantWorkflowHub.setAutomationToggles(
            context = ctx,
            onDownload = true,
            onUnshorten = false,
            onWebCrawl = true,
        )
        org.junit.Assert.assertFalse(com.example.core.assistant.AssistantWorkflowHub.state.value.autoTriggerOnUnshorten)
        com.example.core.assistant.AssistantWorkflowHub.setAutomationToggles(
            context = ctx,
            onDownload = true,
            onUnshorten = true,
            onWebCrawl = true,
        )
    }

    @Test
    fun startupUi_hasNoBottomPrivacyPopup() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        com.example.core.media.BackgroundDownloadCoordinator.resetForTests(ctx)

        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(
            0,
            composeTestRule.onAllNodes(hasTestTag("bottom_privacy_consent_sheet")).fetchSemanticsNodes().size,
        )
        org.junit.Assert.assertFalse(com.example.core.ads.AdMobManager.showPrivacyConsentPopup.value)
    }

    @Test
    fun backgroundDownloadCoordinator_triggersSmartLinkEveryThreeDownloadsAndPersistsQueue() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        com.example.core.media.BackgroundDownloadCoordinator.resetForTests(ctx)

        assertEquals("210676642", com.example.core.ads.AdMobConfig.STARTIO_APP_ID)
        assertEquals(
            "https://auctionr.org/4/24bd977b76d20b881f5e7a4470213c59",
            com.example.core.ads.AdMobConfig.SMART_LINK_AD_URL,
        )
        assertEquals(3, com.example.core.ads.AdMobConfig.DOWNLOADS_PER_REWARDED_AD)

        // Downloads #1 and #2 do not trigger the Smart Link break
        org.junit.Assert.assertFalse(com.example.core.media.BackgroundDownloadCoordinator.recordCompletedDownload(ctx))
        org.junit.Assert.assertFalse(com.example.core.media.BackgroundDownloadCoordinator.batchState.value.pendingSmartLinkAdBreak)
        org.junit.Assert.assertFalse(com.example.core.media.BackgroundDownloadCoordinator.recordCompletedDownload(ctx))
        org.junit.Assert.assertFalse(com.example.core.media.BackgroundDownloadCoordinator.batchState.value.pendingSmartLinkAdBreak)

        // Download #3 triggers the Smart Link ad break!
        org.junit.Assert.assertTrue(com.example.core.media.BackgroundDownloadCoordinator.recordCompletedDownload(ctx))
        org.junit.Assert.assertTrue(com.example.core.media.BackgroundDownloadCoordinator.batchState.value.pendingSmartLinkAdBreak)

        // Completing the Smart Link ad clears the pending break cleanly
        com.example.core.media.BackgroundDownloadCoordinator.onSmartLinkAdCompleted(ctx)
        org.junit.Assert.assertFalse(com.example.core.media.BackgroundDownloadCoordinator.batchState.value.pendingSmartLinkAdBreak)

        // Downloads #4 and #5 don't trigger; #6 triggers again!
        org.junit.Assert.assertFalse(com.example.core.media.BackgroundDownloadCoordinator.recordCompletedDownload(ctx))
        org.junit.Assert.assertFalse(com.example.core.media.BackgroundDownloadCoordinator.recordCompletedDownload(ctx))
        org.junit.Assert.assertTrue(com.example.core.media.BackgroundDownloadCoordinator.recordCompletedDownload(ctx))
        com.example.core.media.BackgroundDownloadCoordinator.onSmartLinkAdCompleted(ctx)

        // Verify disk persistence & queue recovery
        val added = com.example.core.media.BackgroundDownloadCoordinator.addUrlsToBatchQueue(
            context = ctx,
            urls = listOf("https://youtu.be/_c2e1Ncl3Sc", "https://example.com/clip2.mp4"),
            preset = com.example.core.media.BatchQualityPreset.BEST_MP4,
        )
        assertEquals(2, added)
        val persisted = com.example.core.media.BackgroundDownloadCoordinator.loadQueueFromDisk(ctx)
        assertEquals(2, persisted.size)
        assertEquals("https://youtu.be/_c2e1Ncl3Sc", persisted[0].sanitizedUrl)

        com.example.core.media.BackgroundDownloadCoordinator.resetForTests(ctx)
    }

    @Test
    fun watermarkProStudio_supportsAllFontsStylesAndTransparentLogoKnockout() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()

        // 16 bundled fonts & 8 transparent/non-transparent styles & 9 positions
        org.junit.Assert.assertTrue(com.example.core.studio.WatermarkFont.entries.size >= 16)
        assertEquals(8, com.example.core.studio.WatermarkStyle.entries.size)
        assertEquals(9, com.example.core.studio.WatermarkPosition.entries.size)

        // Create a synthetic 32x32 opaque logo with pure white border and red center square
        val rawLogo = android.graphics.Bitmap.createBitmap(32, 32, android.graphics.Bitmap.Config.ARGB_8888)
        rawLogo.eraseColor(android.graphics.Color.WHITE)
        for (y in 10..21) {
            for (x in 10..21) {
                rawLogo.setPixel(x, y, android.graphics.Color.RED)
            }
        }

        // Corner-seeded auto background knock-out turns white corners transparent while keeping center red
        val transparentLogo = com.example.core.studio.ProStudioEngine.processLogoTransparencyAndShape(
            source = rawLogo,
            autoTransparentBg = true,
            monochromeWhite = false,
            shape = com.example.core.studio.WatermarkLogoShape.ORIGINAL,
        )
        assertEquals(0, android.graphics.Color.alpha(transparentLogo.getPixel(0, 0)))
        assertEquals(0, android.graphics.Color.alpha(transparentLogo.getPixel(31, 31)))
        assertEquals(255, android.graphics.Color.alpha(transparentLogo.getPixel(16, 16)))

        // Render every style cleanly with Logo + Text and custom bundled fonts
        for (style in com.example.core.studio.WatermarkStyle.entries) {
            val bmp = com.example.core.studio.ProStudioEngine.renderWatermarkBitmap(
                width = 320,
                height = 180,
                config = com.example.core.studio.WatermarkConfig(
                    text = "@ClipperStudio",
                    mode = com.example.core.studio.WatermarkMode.LOGO_AND_TEXT,
                    style = style,
                    font = com.example.core.studio.WatermarkFont.CINZEL,
                    position = com.example.core.studio.WatermarkPosition.BOTTOM_RIGHT,
                    opacity = 0.85f,
                    rotationDegrees = if (style == com.example.core.studio.WatermarkStyle.DIAGONAL_TILED) -25f else 0f,
                ),
                context = ctx,
                logoBitmap = transparentLogo,
            )
            assertEquals(320, bmp.width)
            assertEquals(180, bmp.height)
            bmp.recycle()
        }
        rawLogo.recycle()
        transparentLogo.recycle()
    }

    @Test
    fun localAssistantSpecialists_removeWeakModelsAndEnforceAntiLoopAndExactMath() {
        val assistantModels = com.example.core.models.OpenSourceModelHub.getSpecsByCategory(
            com.example.core.models.OpenSourceModelCategory.LOCAL_AI_ASSISTANT,
        )
        assertEquals(5, assistantModels.size)
        val ids = assistantModels.map { it.id }.toSet()
        org.junit.Assert.assertFalse(ids.any { it.contains("flan_t5") || it.contains("smollm2") })
        org.junit.Assert.assertTrue(com.example.core.models.OpenSourceModelHub.ID_ASSISTANT_QWEN25_05B in ids)
        org.junit.Assert.assertTrue(com.example.core.models.OpenSourceModelHub.ID_ASSISTANT_QWEN25_15B in ids)
        org.junit.Assert.assertTrue(com.example.core.models.OpenSourceModelHub.ID_ASSISTANT_DEEPSEEK_R1_15B in ids)
        org.junit.Assert.assertTrue(com.example.core.models.OpenSourceModelHub.ID_ASSISTANT_QWEN25_CODER_05B in ids)
        org.junit.Assert.assertTrue(com.example.core.models.OpenSourceModelHub.ID_ASSISTANT_DISTILBART_SUMMARIZER in ids)

        // Exact BigDecimal math verifier solves the exact prompt that broke Flan-T5
        val math = com.example.core.assistant.LocalMathVerifier.evaluateFromPrompt("what is 9999+7766775")
        org.junit.Assert.assertNotNull(math)
        assertEquals("7776774", math!!.exactResult)

        // Hard No-Repeat 3-Gram blocker stops infinite loops like "Global Voices: # Global Voices: #"
        val blocked = com.example.core.assistant.OnnxLocalModelRuntime.computeNoRepeatNgramBlockedTokens(
            history = listOf(10L, 20L, 30L, 40L, 10L, 20L),
            ngramSize = 3,
        )
        org.junit.Assert.assertTrue(30 in blocked)
        org.junit.Assert.assertFalse(40 in blocked)

        // DeepSeek R1 output formatter extracts clean final answer after </think>
        assertEquals(
            "7776774",
            com.example.core.assistant.OnnxLocalModelRuntime.formatDeepSeekOutput("<think>9999 + 7766775 = 7776774</think>\n7776774"),
        )

        // Web boilerplate cleaner removes nav noise & duplicate headers
        val cleaned = com.example.core.assistant.AssistantWorkflowHub.cleanWebContentForInference(
            """
            # Global Voices
            Skip to content
            Menu
            # Global Voices
            Global Voices reports independent citizen media stories from over 160 countries worldwide.
            Global Voices reports independent citizen media stories from over 160 countries worldwide.
            """.trimIndent()
        )
        org.junit.Assert.assertTrue(cleaned.contains("independent citizen media stories"))
        org.junit.Assert.assertFalse(cleaned.contains("Skip to content"))
    }

    @Test
    fun downloaderTopYtDlpUpdater_displaysRecommendationAndNotInProLab_andWatermarkRemoverLaunches() {
        composeTestRule.setContent {
            ClipperTheme {
                ClipperApp()
            }
        }
        composeTestRule.waitForIdle()

        // 1. yt-dlp Update card with Recommendation badge is displayed at the top of Downloader
        composeTestRule.onNodeWithTag("fetch_ytdlp_updater_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fetch_ytdlp_recommendation_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fetch_update_engine_button").assertIsDisplayed()

        // 2. Quick-launch Watermark Remover directly from Downloader opens full Watermark Remover workspace
        composeTestRule.onNodeWithTag("fetch_open_watermark_remover_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("watermark_remover_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wm_remover_pick_video_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wm_remover_pick_image_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("watermark_remover_lazy_column")
            .performScrollToNode(hasTestTag("wm_preset_gemini_sparkle"))
        composeTestRule.onNodeWithTag("wm_preset_gemini_sparkle").assertIsDisplayed()
        composeTestRule.onNodeWithTag("wm_preset_google_flow_veo").assertIsDisplayed()
        composeTestRule.onNodeWithTag("watermark_remover_lazy_column")
            .performScrollToNode(hasTestTag("wm_remover_export_button"))
        composeTestRule.onNodeWithTag("wm_remover_export_button").assertIsDisplayed()

        // Back returns to Pro Lab hub where yt-dlp updater is NOT shown
        composeTestRule.onNodeWithTag("studio_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("pro_lab_update_engine_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("studio_open_watermark_remover_button").assertIsDisplayed()
    }

    @Test
    fun watermarkRemoverEngine_erasesCornerWatermarkBitExactOutsideMaskAndPreservesBitrate() {
        // 1. Create a 200x200 clean sky-blue image with a bright white AI watermark in the bottom-right corner
        val w = 200
        val h = 200
        val src = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val bgColor = android.graphics.Color.rgb(34, 110, 185)
        for (y in 0 until h) {
            for (x in 0 until w) {
                src.setPixel(x, y, bgColor)
            }
        }
        // Stamp bright white watermark in [165..195, 165..195]
        for (y in 168 until 192) {
            for (x in 168 until 192) {
                src.setPixel(x, y, android.graphics.Color.WHITE)
            }
        }

        val region = com.example.core.watermark.WatermarkRegion(
            left = 0.80f,
            top = 0.80f,
            right = 0.99f,
            bottom = 0.99f,
            label = "Gemini Corner",
        )
        val cleaned = com.example.core.watermark.WatermarkRemoverEngine.removeWatermarkFromBitmap(
            source = src,
            regions = listOf(region),
            mode = com.example.core.watermark.WatermarkRemovalMode.SMART_INPAINT,
            featherStrength = 0.01f,
        )

        // Exact 1:1 resolution preserved
        assertEquals(w, cleaned.width)
        assertEquals(h, cleaned.height)

        // Every pixel strictly outside mask must be 100% bit-for-bit identical
        assertEquals(bgColor, cleaned.getPixel(10, 10))
        assertEquals(bgColor, cleaned.getPixel(100, 100))
        assertEquals(bgColor, cleaned.getPixel(150, 150))

        // Inside the erased watermark center (180, 180), bright white (255,255,255) must be cleanly restored back to bgColor
        val centerPixel = cleaned.getPixel(180, 180)
        org.junit.Assert.assertTrue(
            "Expected R near 34 after watermark removal, got ${android.graphics.Color.red(centerPixel)}",
            kotlin.math.abs(android.graphics.Color.red(centerPixel) - 34) <= 12,
        )
        org.junit.Assert.assertTrue(
            "Expected G near 110 after watermark removal, got ${android.graphics.Color.green(centerPixel)}",
            kotlin.math.abs(android.graphics.Color.green(centerPixel) - 110) <= 12,
        )
        org.junit.Assert.assertTrue(
            "Expected B near 185 after watermark removal, got ${android.graphics.Color.blue(centerPixel)}",
            kotlin.math.abs(android.graphics.Color.blue(centerPixel) - 185) <= 12,
        )

        // 2. Semi-transparent de-blend mode recovers translucent white overlay cleanly
        val semiCleaned = com.example.core.watermark.WatermarkRemoverEngine.removeWatermarkFromBitmap(
            source = src,
            regions = listOf(region),
            mode = com.example.core.watermark.WatermarkRemovalMode.SEMI_TRANSPARENT,
        )
        val semiCenter = semiCleaned.getPixel(180, 180)
        org.junit.Assert.assertTrue(kotlin.math.abs(android.graphics.Color.red(semiCenter) - 34) <= 18)

        // 3. Auto-detector locates the bottom-right watermark region
        val detected = com.example.core.watermark.WatermarkRemoverEngine.detectWatermarkRegions(listOf(src))
        org.junit.Assert.assertTrue(detected.isNotEmpty())
        org.junit.Assert.assertTrue(
            "Auto-detect should pick bottom-right corner region, got ${detected.first()}",
            detected.first().right > 0.85f && detected.first().bottom > 0.85f,
        )

        // 4. Lossless bitrate target preserves >= 1.25x source bitrate & 1080p/4K quality floors
        val target1080 = com.example.core.watermark.WatermarkRemoverEngine.computeLosslessTargetBitrate(
            width = 1920,
            height = 1080,
            sourceBitrateBps = 16_000_000,
            frameRate = 30,
        )
        org.junit.Assert.assertTrue(target1080 >= 20_000_000)

        val target4k = com.example.core.watermark.WatermarkRemoverEngine.computeLosslessTargetBitrate(
            width = 3840,
            height = 2160,
            sourceBitrateBps = 25_000_000,
            frameRate = 60,
        )
        org.junit.Assert.assertTrue(target4k >= 38_000_000)

        src.recycle()
        cleaned.recycle()
        semiCleaned.recycle()
    }
}




