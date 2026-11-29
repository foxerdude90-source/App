package com.example.ui.features.maps

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.maps.GeoPoint
import com.example.core.maps.MapCameraMode
import com.example.core.maps.MapGestureArbitrator
import com.example.core.maps.MapGesturePolicy
import com.example.core.maps.MapStylePreset
import com.example.core.maps.MapsGeoMath
import com.example.core.maps.NavigationRoute
import com.example.core.maps.NearbyPoi
import com.example.core.maps.PlaceResult
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.light.Position
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.android.style.sources.VectorSource

private const val SRC_ROUTES = "clipper-routes-src"
private const val SRC_BREADCRUMB = "clipper-breadcrumb-src"
private const val SRC_MEASURE = "clipper-measure-src"
private const val SRC_POIS = "clipper-pois-src"
private const val SRC_PIN = "clipper-pin-src"
private const val SRC_VEHICLE = "clipper-vehicle-src"
private const val SRC_TRANSIT_OVERLAY = "clipper-transit-rail-src"
private const val SRC_OSM_MICRO_PATHS = "clipper-osm-micro-paths-src"
private const val SRC_OSM_3D_ROOFS = "clipper-osm-3d-roofs-src"
private const val SRC_OSM_3D_TREES = "clipper-osm-3d-trees-src"
private const val SRC_OSM_3D_SHADOWS = "clipper-osm-3d-shadows-src"

private const val LAYER_VEC_HIGHWAY_HIGHLIGHT = "clipper-vec-highway-specular"
private const val LAYER_VEC_SERVICE_CASING = "clipper-vec-colony-service-casing"
private const val LAYER_VEC_SERVICE_FILL = "clipper-vec-colony-service-fill"
private const val LAYER_VEC_FOOTPATH_CASING = "clipper-vec-colony-footpath-casing"
private const val LAYER_VEC_FOOTPATH_DASH = "clipper-vec-colony-footpath-dash"
private const val LAYER_VEC_BUILDING_SHADOW_LOW = "clipper-vec-building-shadow-low"
private const val LAYER_VEC_BUILDING_SHADOW_MID = "clipper-vec-building-shadow-mid"
private const val LAYER_VEC_BUILDING_SHADOW_TALL = "clipper-vec-building-shadow-tall"
private const val LAYER_VEC_BUILDING_AO_OUTLINE = "clipper-vec-building-ao-outline"
private const val LAYER_VEC_BUILDING_3D_FALLBACK = "clipper-vec-building-3d-fallback"
private const val LAYER_VEC_BUILDING_ROOF_REFLECTION = "clipper-vec-building-roof-reflection"
private const val LAYER_VEC_WOOD_CANOPY_3D = "clipper-vec-wood-canopy-3d"
private const val LAYER_OSM_MICRO_SERVICE_CASING = "clipper-osm-micro-service-casing"
private const val LAYER_OSM_MICRO_SERVICE_FILL = "clipper-osm-micro-service-fill"
private const val LAYER_OSM_MICRO_FOOTPATH = "clipper-osm-micro-footpath"
private const val LAYER_OSM_MICRO_STEPS = "clipper-osm-micro-steps"
private const val LAYER_OSM_3D_SHADOWS = "clipper-osm-3d-shadows"
private const val LAYER_OSM_3D_ROOFS = "clipper-osm-3d-roofs"
private const val LAYER_OSM_3D_TREES = "clipper-osm-3d-trees"

private const val LAYER_TRANSIT_OVERLAY = "clipper-transit-rail-layer"
private const val LAYER_ROUTE_ALT = "clipper-route-alt"
private const val LAYER_ROUTE_GLOW = "clipper-route-glow"
private const val LAYER_ROUTE_CASING = "clipper-route-casing"
private const val LAYER_ROUTE_CORE = "clipper-route-core"
private const val LAYER_BREADCRUMB = "clipper-breadcrumb-line"
private const val LAYER_MEASURE_FILL = "clipper-measure-fill"
private const val LAYER_MEASURE_LINE = "clipper-measure-line"
private const val LAYER_MEASURE_PTS = "clipper-measure-pts"
private const val LAYER_POI_CIRCLES = "clipper-poi-circles"
private const val LAYER_POI_LABELS = "clipper-poi-labels"
private const val LAYER_SEARCH_PIN = "clipper-search-pin"
private const val LAYER_VEHICLE_HALO = "clipper-vehicle-halo"
private const val LAYER_VEHICLE_ICON = "clipper-vehicle-icon"

private const val IMG_USER_BLUE_ARROW = "clipper-user-blue-puck-arrow"
private const val IMG_VEHICLE_EV = "clipper-ev-vehicle-icon"
private const val IMG_SEARCH_PIN = "clipper-red-3d-pin-icon"

/**
 * Full-screen hardware-accelerated MapLibre GL Native Compose wrapper.
 * - Rock-solid multi-touch pinch-zoom & pan gesture handling (prevents Compose parent interception,
 *   disables quick-zoom & scale-velocity bounce, locks rotation while pinching, and never overrides
 *   user zoom gestures with compass/GPS ticks).
 * - High-contrast enhancement of OpenFreeMap minor streets, pathways, alleys & footways plus full
 *   OSM Standard Streets mode and toggleable OpenRailwayMap transit overlay.
 * - Genuine MapLibre tile & frame rendering callbacks so the HUD accurately indicates when a region
 *   is still streaming or rendering.
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun MapViewWrapper(
    state: MapsUiState,
    onMapReady: () -> Unit,
    onMapTap: (GeoPoint) -> Unit,
    onMapDoubleTapSave: (GeoPoint) -> Unit,
    onCameraIdle: (Double, Double, Double, Double, Double) -> Unit,
    onUserDetachedCamera: () -> Unit,
    onPoiClick: (String) -> Unit,
    onMeasurePointAdded: (GeoPoint) -> Unit,
    onRenderStateChanged: (isRendering: Boolean, errorText: String?) -> Unit,
    onLiveBearingChanged: (Double) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val latestReady by rememberUpdatedState(onMapReady)
    val latestTap by rememberUpdatedState(onMapTap)
    val latestDoubleTapSave by rememberUpdatedState(onMapDoubleTapSave)
    val latestIdle by rememberUpdatedState(onCameraIdle)
    val latestDetach by rememberUpdatedState(onUserDetachedCamera)
    val latestPoi by rememberUpdatedState(onPoiClick)
    val latestMeasure by rememberUpdatedState(onMeasurePointAdded)
    val latestRenderState by rememberUpdatedState(onRenderStateChanged)
    val latestLiveBearing by rememberUpdatedState(onLiveBearingChanged)
    val latestIsMeasuring by rememberUpdatedState(state.isMeasuring)
    val latestDoubleTapSaveEnabled by rememberUpdatedState(state.doubleTapToSaveEnabled)
    val latestNorthLocked by rememberUpdatedState(state.isNorthLocked)
    val latestCameraMode by rememberUpdatedState(state.cameraMode)
    val latestState by rememberUpdatedState(state)

    val nativeInitialized = remember(context) {
        runCatching {
            MapLibre.getInstance(context.applicationContext)
            true
        }.getOrDefault(false)
    }

    if (!nativeInitialized) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color(0xFF0B1120))
                .testTag("map_view_wrapper"),
        )
        return
    }

    val mapView = remember(context) {
        MapView(context).apply {
            onCreate(null)
        }
    }

    var mapLibreMap by remember { mutableStateOf<MapLibreMap?>(null) }
    var loadedStyle by remember { mutableStateOf<Style?>(null) }
    var appliedStylePreset by remember { mutableStateOf<MapStylePreset?>(null) }
    var appliedTerrain3d by remember { mutableStateOf<Boolean?>(null) }
    var isUserTouchingMap by remember { mutableStateOf(false) }
    var lastTouchEndMs by remember { mutableLongStateOf(0L) }
    var lastCameraEaseMs by remember { mutableLongStateOf(0L) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    // Bind MapView lifecycle strictly to the hosting Compose LifecycleOwner
    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            mapView.onStart()
        }
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            mapView.onResume()
        }
        onDispose {
            mainHandler.removeCallbacksAndMessages(null)
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching {
                mapView.onPause()
                mapView.onStop()
                mapView.onDestroy()
            }
        }
    }

    // Load or switch free MapLibre style whenever stylePreset or terrain3d toggles
    LaunchedEffect(mapLibreMap, state.stylePreset, state.terrain3dEnabled) {
        val map = mapLibreMap ?: return@LaunchedEffect
        if (appliedStylePreset == state.stylePreset && appliedTerrain3d == state.terrain3dEnabled && loadedStyle != null) {
            return@LaunchedEffect
        }
        appliedStylePreset = state.stylePreset
        appliedTerrain3d = state.terrain3dEnabled
        latestRenderState(true, null)
        val builder = buildFreeStyleBuilder(state.stylePreset, state.terrain3dEnabled)
        map.setStyle(builder) { style ->
            val current = latestState
            if (current.stylePreset == MapStylePreset.LIBERTY || current.stylePreset == MapStylePreset.BRIGHT) {
                enhanceVectorRoadAndPathwayVisibility(
                    style = style,
                    isDarkStyle = current.stylePreset.isDark,
                    buildings3dEnabled = current.buildings3dEnabled,
                    scene3dEnabled = current.scene3dEnabled,
                )
            }
            ensureOverlaySourcesAndLayers(
                style = style,
                isDarkStyle = current.stylePreset.isDark,
                buildings3dEnabled = current.buildings3dEnabled,
                scene3dEnabled = current.scene3dEnabled,
                transitOverlayEnabled = current.transitOverlayEnabled,
            )
            loadedStyle = style
            syncAllOverlaysToStyle(style, latestState)
        }
    }

    // Sync 3D Buildings extrusion layer visibility without reloading the style
    LaunchedEffect(loadedStyle, state.buildings3dEnabled) {
        val style = loadedStyle ?: return@LaunchedEffect
        apply3dBuildingsVisibility(style, state.buildings3dEnabled)
    }

    // Sync 3D Roofs, 3D Trees, Cast Shadows & Live Colony Micro-Pathways visibility without reloading the style
    LaunchedEffect(loadedStyle, state.scene3dEnabled) {
        val style = loadedStyle ?: return@LaunchedEffect
        applyScene3dVisibility(style, state.scene3dEnabled)
    }

    // Sync live Overpass OSM Colony Micro-Pathways, Pitched 3D Roofs, 3D Trees & Cast Shadows GeoJSON
    LaunchedEffect(
        loadedStyle,
        state.osmMicroPathwaysGeoJson,
        state.osm3dRoofsGeoJson,
        state.osm3dTreesGeoJson,
        state.osm3dShadowsGeoJson,
    ) {
        val style = loadedStyle ?: return@LaunchedEffect
        updateSourceGeoJson(style, SRC_OSM_MICRO_PATHS, state.osmMicroPathwaysGeoJson)
        updateSourceGeoJson(style, SRC_OSM_3D_ROOFS, state.osm3dRoofsGeoJson)
        updateSourceGeoJson(style, SRC_OSM_3D_TREES, state.osm3dTreesGeoJson)
        updateSourceGeoJson(style, SRC_OSM_3D_SHADOWS, state.osm3dShadowsGeoJson)
    }

    // Sync Double-Tap-to-Save mode cleanly with MapLibre double-tap zoom gesture
    LaunchedEffect(mapLibreMap, state.doubleTapToSaveEnabled) {
        mapLibreMap?.uiSettings?.isDoubleTapGesturesEnabled = !state.doubleTapToSaveEnabled
    }

    // Sync North-Locked orientation toggle cleanly with MapLibre rotate gestures & snap bearing to 0°
    LaunchedEffect(mapLibreMap, state.isNorthLocked) {
        val map = mapLibreMap ?: return@LaunchedEffect
        map.uiSettings.isRotateGesturesEnabled = !state.isNorthLocked
        if (state.isNorthLocked && kotlin.math.abs(map.cameraPosition.bearing) > 0.25) {
            val cur = map.cameraPosition
            val lockedCam = CameraPosition.Builder(cur)
                .bearing(0.0)
                .build()
            map.animateCamera(CameraUpdateFactory.newCameraPosition(lockedCam), 360)
        }
    }

    // Sync Transit & Rail overlay layer visibility without reloading the style
    LaunchedEffect(loadedStyle, state.transitOverlayEnabled) {
        val style = loadedStyle ?: return@LaunchedEffect
        applyTransitOverlayVisibility(style, state.transitOverlayEnabled)
    }

    // 1) Lightweight Blue Location Dot + Attached Live Arrow Update (NEVER fights camera gestures!)
    LaunchedEffect(loadedStyle, state.liveLocation, state.compassHeadingDeg, state.cameraMode) {
        val style = loadedStyle ?: return@LaunchedEffect
        val loc = state.liveLocation ?: return@LaunchedEffect
        val iconName = if (state.cameraMode == MapCameraMode.TESLA_3D) IMG_VEHICLE_EV else IMG_USER_BLUE_ARROW
        updateSourceGeoJson(
            style = style,
            sourceId = SRC_VEHICLE,
            geoJson = buildVehicleGeoJson(loc.point, state.effectiveHeadingDeg, loc.accuracyMeters, iconName),
        )
    }

    // 2) Camera Tracking (strictly skips while user is touching/pinching, preserves user zoom in FOLLOW!)
    LaunchedEffect(mapLibreMap, state.liveLocation, state.cameraMode) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val loc = state.liveLocation ?: return@LaunchedEffect
        val now = SystemClock.uptimeMillis()
        // Never fight active finger gestures or right after a pinch/pan gesture finishes
        if (isUserTouchingMap || (now - lastTouchEndMs) < 900L) return@LaunchedEffect
        if ((now - lastCameraEaseMs) < 550L) return@LaunchedEffect

        if (state.cameraMode == MapCameraMode.TESLA_3D) {
            val speedKmh = loc.speedMps * 3.6f
            val dynamicZoom = when {
                speedKmh > 80f -> 15.6
                speedKmh > 40f -> 16.5
                else -> 17.4
            }
            val cam = CameraPosition.Builder()
                .target(LatLng(loc.point.lat, loc.point.lng))
                .zoom(dynamicZoom)
                .tilt(60.0)
                .bearing(if (state.isNorthLocked) 0.0 else state.effectiveHeadingDeg.toDouble())
                .build()
            lastCameraEaseMs = now
            map.easeCamera(CameraUpdateFactory.newCameraPosition(cam), 500)
        } else if (state.cameraMode == MapCameraMode.FOLLOW) {
            // Preserve the user's exact zoom, tilt, and bearing — only smoothly recenter when meaningfully displaced!
            val currentPos = map.cameraPosition
            val currentTarget = currentPos.target
            val displacementM = if (currentTarget != null) {
                MapsGeoMath.haversineMeters(
                    GeoPoint(currentTarget.latitude, currentTarget.longitude),
                    loc.point,
                )
            } else {
                Double.MAX_VALUE
            }
            if (displacementM > 1.8) {
                val cam = CameraPosition.Builder(currentPos)
                    .target(LatLng(loc.point.lat, loc.point.lng))
                    .build()
                lastCameraEaseMs = now
                map.easeCamera(CameraUpdateFactory.newCameraPosition(cam), 450)
            }
        }
    }

    // Sync OSRM & Transit Routes
    LaunchedEffect(loadedStyle, state.routes, state.activeRouteIndex) {
        val style = loadedStyle ?: return@LaunchedEffect
        updateSourceGeoJson(style, SRC_ROUTES, buildRoutesGeoJson(state.routes, state.activeRouteIndex))
    }

    // Sync Selected Pin
    LaunchedEffect(loadedStyle, state.selectedPlace) {
        val style = loadedStyle ?: return@LaunchedEffect
        updateSourceGeoJson(style, SRC_PIN, buildSearchPinGeoJson(state.selectedPlace))
    }

    // Sync Nearby OSM POIs
    LaunchedEffect(loadedStyle, state.nearbyPois) {
        val style = loadedStyle ?: return@LaunchedEffect
        updateSourceGeoJson(style, SRC_POIS, buildPoisGeoJson(state.nearbyPois))
    }

    // Sync Live GPS Breadcrumb Trail
    LaunchedEffect(loadedStyle, state.tripBreadcrumb) {
        val style = loadedStyle ?: return@LaunchedEffect
        updateSourceGeoJson(style, SRC_BREADCRUMB, buildBreadcrumbGeoJson(state.tripBreadcrumb))
    }

    // Sync Geodesic Measure Overlay
    LaunchedEffect(loadedStyle, state.measurePoints, state.measureClosedPolygon) {
        val style = loadedStyle ?: return@LaunchedEffect
        updateSourceGeoJson(style, SRC_MEASURE, buildMeasureGeoJson(state.measurePoints, state.measureClosedPolygon))
    }

    // Dispatch One-Shot Camera Commands (FlyTo, FitRoutes, ZoomBy, ResetNorth, TogglePitch3d)
    LaunchedEffect(mapLibreMap, state.cameraCommandSeq) {
        val map = mapLibreMap ?: return@LaunchedEffect
        val cmd = state.pendingCameraCommand ?: return@LaunchedEffect
        when (cmd) {
            is MapCameraCommand.FlyTo -> {
                val cam = CameraPosition.Builder()
                    .target(LatLng(cmd.point.lat, cmd.point.lng))
                    .zoom(cmd.zoom.coerceIn(2.0, 20.5))
                    .tilt(cmd.pitch.coerceIn(0.0, 60.0))
                    .bearing(if (state.isNorthLocked) 0.0 else cmd.bearing)
                    .build()
                map.animateCamera(CameraUpdateFactory.newCameraPosition(cam), 750)
            }
            is MapCameraCommand.FitRoutes -> {
                val allPoints = state.routes.flatMap { it.geometry }
                if (allPoints.size >= 2) {
                    val boundsBuilder = LatLngBounds.Builder()
                    allPoints.forEach { boundsBuilder.include(LatLng(it.lat, it.lng)) }
                    runCatching {
                        val bounds = boundsBuilder.build()
                        val fitCam = map.getCameraForLatLngBounds(bounds, intArrayOf(96, 220, 96, 390))
                        if (fitCam != null) {
                            // Always level North-Up (bearing=0, tilt=0) when previewing Directions!
                            val uprightCam = CameraPosition.Builder(fitCam)
                                .bearing(0.0)
                                .tilt(0.0)
                                .build()
                            map.animateCamera(CameraUpdateFactory.newCameraPosition(uprightCam), 750)
                        } else {
                            map.animateCamera(
                                CameraUpdateFactory.newLatLngBounds(bounds, 96, 220, 96, 390),
                                750,
                            )
                        }
                    }
                }
            }
            is MapCameraCommand.ZoomBy -> {
                val cur = map.cameraPosition
                val nextZoom = (cur.zoom + cmd.delta).coerceIn(2.0, 20.5)
                val cam = CameraPosition.Builder(cur).zoom(nextZoom).build()
                map.animateCamera(CameraUpdateFactory.newCameraPosition(cam), 240)
            }
            MapCameraCommand.ResetNorth -> {
                val cur = map.cameraPosition
                val cam = CameraPosition.Builder(cur)
                    .bearing(0.0)
                    .tilt(0.0)
                    .build()
                map.animateCamera(CameraUpdateFactory.newCameraPosition(cam), 450)
            }
            MapCameraCommand.TogglePitch3d -> {
                val cur = map.cameraPosition
                val nextTilt = if (cur.tilt > 25.0) 0.0 else 58.0
                val cam = CameraPosition.Builder(cur)
                    .tilt(nextTilt)
                    .build()
                map.animateCamera(CameraUpdateFactory.newCameraPosition(cam), 420)
            }
        }
    }

    AndroidView(
        factory = {
            mapView.apply {
                val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat().coerceAtLeast(14f)
                val arbitrator = MapGestureArbitrator(
                    panSlopPx = touchSlop,
                    pinchActivationSlopPx = touchSlop * 1.35f,
                    pinchBreakoutSlopPx = touchSlop * 2.4f,
                )

                fun applyGesturePolicy(policy: MapGesturePolicy) {
                    val map = mapLibreMap ?: return
                    map.uiSettings.apply {
                        isScrollGesturesEnabled = policy.scrollEnabled
                        isZoomGesturesEnabled = policy.zoomEnabled
                        isDoubleTapGesturesEnabled = policy.doubleTapZoomEnabled
                        isRotateGesturesEnabled = policy.rotateEnabled
                        isTiltGesturesEnabled = policy.tiltEnabled
                    }
                }

                // Android GestureDetector + ScaleGestureDetector paired with MapGestureArbitrator
                // strictly eliminates accidental zoom-interference while panning with one finger.
                val panGestureDetector = GestureDetector(
                    context,
                    object : GestureDetector.SimpleOnGestureListener() {
                        override fun onScroll(
                            e1: MotionEvent?,
                            e2: MotionEvent,
                            distanceX: Float,
                            distanceY: Float,
                        ): Boolean {
                            if (e2.pointerCount == 1) {
                                val policy = arbitrator.onSingleFingerMove(
                                    x = e2.x,
                                    y = e2.y,
                                    isNorthLocked = latestNorthLocked,
                                    doubleTapSaveEnabled = latestDoubleTapSaveEnabled,
                                )
                                applyGesturePolicy(policy)
                            }
                            return false
                        }
                    },
                )
                val scaleGestureDetector = ScaleGestureDetector(
                    context,
                    object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                            val policy = arbitrator.onAdditionalPointerDown(
                                spanPx = detector.currentSpan,
                                activePointerCount = 2,
                                isNorthLocked = latestNorthLocked,
                                doubleTapSaveEnabled = latestDoubleTapSaveEnabled,
                            )
                            applyGesturePolicy(policy)
                            return true
                        }

                        override fun onScale(detector: ScaleGestureDetector): Boolean {
                            val policy = arbitrator.onMultiPointerMove(
                                spanPx = detector.currentSpan,
                                activePointerCount = 2,
                                isNorthLocked = latestNorthLocked,
                                doubleTapSaveEnabled = latestDoubleTapSaveEnabled,
                            )
                            applyGesturePolicy(policy)
                            return true
                        }
                    },
                )

                fun computePointerSpan(ev: MotionEvent): Float {
                    if (ev.pointerCount < 2) return 0f
                    return kotlin.math.hypot(
                        (ev.getX(0) - ev.getX(1)).toDouble(),
                        (ev.getY(0) - ev.getY(1)).toDouble(),
                    ).toFloat()
                }

                // Prevent Compose parent containers from stealing multi-touch pinch fingers,
                // arbitrate pan vs pinch-zoom cleanly, and immediately detach follow lock on 2+ fingers.
                setOnTouchListener { v, event ->
                    panGestureDetector.onTouchEvent(event)
                    scaleGestureDetector.onTouchEvent(event)
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            isUserTouchingMap = true
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                            applyGesturePolicy(
                                arbitrator.onFirstPointerDown(
                                    x = event.x,
                                    y = event.y,
                                    isNorthLocked = latestNorthLocked,
                                    doubleTapSaveEnabled = latestDoubleTapSaveEnabled,
                                ),
                            )
                        }
                        MotionEvent.ACTION_POINTER_DOWN -> {
                            isUserTouchingMap = true
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                            if (latestCameraMode != MapCameraMode.FREE) {
                                latestDetach()
                            }
                            applyGesturePolicy(
                                arbitrator.onAdditionalPointerDown(
                                    spanPx = computePointerSpan(event),
                                    activePointerCount = event.pointerCount,
                                    isNorthLocked = latestNorthLocked,
                                    doubleTapSaveEnabled = latestDoubleTapSaveEnabled,
                                ),
                            )
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (event.pointerCount == 1) {
                                applyGesturePolicy(
                                    arbitrator.onSingleFingerMove(
                                        x = event.x,
                                        y = event.y,
                                        isNorthLocked = latestNorthLocked,
                                        doubleTapSaveEnabled = latestDoubleTapSaveEnabled,
                                    ),
                                )
                            } else if (event.pointerCount >= 2) {
                                applyGesturePolicy(
                                    arbitrator.onMultiPointerMove(
                                        spanPx = computePointerSpan(event),
                                        activePointerCount = event.pointerCount,
                                        isNorthLocked = latestNorthLocked,
                                        doubleTapSaveEnabled = latestDoubleTapSaveEnabled,
                                    ),
                                )
                            }
                        }
                        MotionEvent.ACTION_POINTER_UP -> {
                            val remaining = (event.pointerCount - 1).coerceAtLeast(0)
                            applyGesturePolicy(
                                arbitrator.onPointerUp(
                                    remainingPointers = remaining,
                                    isNorthLocked = latestNorthLocked,
                                    doubleTapSaveEnabled = latestDoubleTapSaveEnabled,
                                ),
                            )
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            isUserTouchingMap = false
                            lastTouchEndMs = SystemClock.uptimeMillis()
                            v.parent?.requestDisallowInterceptTouchEvent(false)
                            applyGesturePolicy(
                                arbitrator.onGestureEnded(
                                    isNorthLocked = latestNorthLocked,
                                    doubleTapSaveEnabled = latestDoubleTapSaveEnabled,
                                ),
                            )
                        }
                    }
                    false
                }

                // Genuine MapLibre tile & frame rendering listeners (debounced cleanly to avoid 60Hz flicker)
                var pendingShowRenderBadge: Runnable? = null
                fun scheduleRenderBadge(show: Boolean, err: String? = null) {
                    pendingShowRenderBadge?.let { mainHandler.removeCallbacks(it) }
                    if (!show) {
                        mainHandler.post { latestRenderState(false, err) }
                    } else {
                        val r = Runnable { latestRenderState(true, err) }
                        pendingShowRenderBadge = r
                        mainHandler.postDelayed(r, 180L)
                    }
                }

                addOnWillStartLoadingMapListener {
                    scheduleRenderBadge(true, null)
                }
                addOnDidFinishLoadingMapListener {
                    scheduleRenderBadge(false, null)
                }
                addOnDidFailLoadingMapListener { err ->
                    mainHandler.post {
                        latestRenderState(false, if (err.isNullOrBlank()) "Slow network — retrying tiles" else "Network slow — retrying map tiles")
                    }
                }
                addOnDidFinishRenderingFrameListener(
                    MapView.OnDidFinishRenderingFrameListener { fullyRendered, _, _ ->
                        if (fullyRendered) {
                            scheduleRenderBadge(false, null)
                        } else {
                            scheduleRenderBadge(true, null)
                        }
                    },
                )

                getMapAsync { map ->
                    map.setMinZoomPreference(2.0)
                    map.setMaxZoomPreference(20.5)
                    map.uiSettings.apply {
                        isCompassEnabled = false
                        isAttributionEnabled = false
                        isLogoEnabled = false
                        isScrollGesturesEnabled = true
                        isHorizontalScrollGesturesEnabled = true
                        isZoomGesturesEnabled = true
                        isDoubleTapGesturesEnabled = !latestDoubleTapSaveEnabled
                        isTiltGesturesEnabled = true
                        isRotateGesturesEnabled = !latestNorthLocked
                        // Critical fixes for clean, predictable pinch-to-zoom without accidental zoom-in/bounce:
                        isQuickZoomGesturesEnabled = false
                        isDisableRotateWhenScaling = true
                        isIncreaseScaleThresholdWhenRotating = true
                        isScaleVelocityAnimationEnabled = false
                        isFlingVelocityAnimationEnabled = true
                    }
                    map.cameraPosition = CameraPosition.Builder()
                        .target(LatLng(state.mapCenter.lat, state.mapCenter.lng))
                        .zoom(state.mapZoom)
                        .tilt(state.mapPitch.coerceIn(0.0, 60.0))
                        .bearing(if (latestNorthLocked) 0.0 else state.mapBearing)
                        .build()

                    map.addOnCameraMoveStartedListener { reason ->
                        if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                            latestDetach()
                        }
                    }

                    map.addOnCameraMoveListener {
                        latestLiveBearing(map.cameraPosition.bearing)
                    }

                    map.addOnCameraIdleListener {
                        val pos = map.cameraPosition
                        val target = pos.target ?: return@addOnCameraIdleListener
                        latestIdle(target.latitude, target.longitude, pos.zoom, pos.tilt, pos.bearing)
                    }

                    var lastTapTimeMs = 0L
                    var lastTapX = 0f
                    var lastTapY = 0f
                    map.addOnMapClickListener { latLng ->
                        if (latestIsMeasuring) {
                            latestMeasure(GeoPoint(latLng.latitude, latLng.longitude))
                            return@addOnMapClickListener true
                        }
                        val screenPt = map.projection.toScreenLocation(latLng)
                        val now = SystemClock.uptimeMillis()
                        val isDoubleTap = latestDoubleTapSaveEnabled &&
                            (now - lastTapTimeMs) <= 340L &&
                            kotlin.math.hypot((screenPt.x - lastTapX).toDouble(), (screenPt.y - lastTapY).toDouble()) < 84.0
                        lastTapTimeMs = now
                        lastTapX = screenPt.x
                        lastTapY = screenPt.y

                        if (isDoubleTap) {
                            lastTapTimeMs = 0L
                            latestDoubleTapSave(GeoPoint(latLng.latitude, latLng.longitude))
                            return@addOnMapClickListener true
                        }

                        val hitPois = map.queryRenderedFeatures(screenPt, LAYER_POI_CIRCLES, LAYER_POI_LABELS)
                        val tappedPoiId = hitPois.firstOrNull()?.getStringProperty("id")
                        if (!tappedPoiId.isNullOrBlank()) {
                            latestPoi(tappedPoiId)
                        } else {
                            latestTap(GeoPoint(latLng.latitude, latLng.longitude))
                        }
                        true
                    }

                    map.addOnMapLongClickListener { latLng ->
                        if (latestIsMeasuring) {
                            latestMeasure(GeoPoint(latLng.latitude, latLng.longitude))
                        } else {
                            latestTap(GeoPoint(latLng.latitude, latLng.longitude))
                        }
                        true
                    }

                    mapLibreMap = map
                    latestReady()
                }
            }
        },
        modifier = modifier
            .fillMaxSize()
            .testTag("map_view_wrapper"),
    )
}

private fun buildFreeStyleBuilder(preset: MapStylePreset, terrain3d: Boolean): Style.Builder {
    return when (preset) {
        MapStylePreset.LIBERTY -> Style.Builder().fromUri("https://tiles.openfreemap.org/styles/liberty")
        MapStylePreset.OSM_STREETS -> Style.Builder().fromJson(buildOsmStandardStreetsStyleJson())
        MapStylePreset.BRIGHT -> Style.Builder().fromUri("https://tiles.openfreemap.org/styles/bright")
        MapStylePreset.TESLA_DARK -> Style.Builder().fromJson(buildTeslaDarkStyleJson())
        MapStylePreset.SATELLITE -> Style.Builder().fromJson(buildEsriSatelliteHybridStyleJson())
        MapStylePreset.TOPO_3D -> Style.Builder().fromJson(buildTopoReliefStyleJson(terrain3d))
    }
}

private fun buildOsmStandardStreetsStyleJson(): String = """
{
  "version": 8,
  "name": "Clipper OSM Full Street Detail",
  "sources": {
    "osm-carto": {
      "type": "raster",
      "tiles": [
        "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
      ],
      "tileSize": 256,
      "maxzoom": 19
    }
  },
  "layers": [
    { "id": "bg", "type": "background", "paint": { "background-color": "#F1F5F9" } },
    { "id": "osm-carto-layer", "type": "raster", "source": "osm-carto" }
  ]
}
""".trimIndent()

private fun buildTeslaDarkStyleJson(): String = """
{
  "version": 8,
  "name": "Clipper Tesla Night",
  "sources": {
    "carto-dark": {
      "type": "raster",
      "tiles": [
        "https://a.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}@2x.png",
        "https://b.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}@2x.png",
        "https://c.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}@2x.png"
      ],
      "tileSize": 256,
      "maxzoom": 19
    }
  },
  "layers": [
    { "id": "bg", "type": "background", "paint": { "background-color": "#090D18" } },
    { "id": "carto-dark-layer", "type": "raster", "source": "carto-dark", "paint": { "raster-contrast": 0.14, "raster-saturation": -0.05 } }
  ]
}
""".trimIndent()

private fun buildEsriSatelliteHybridStyleJson(): String = """
{
  "version": 8,
  "name": "Clipper ESRI Satellite Hybrid",
  "sources": {
    "esri-world-imagery": {
      "type": "raster",
      "tiles": [
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
      ],
      "tileSize": 256,
      "maxzoom": 19
    },
    "carto-labels": {
      "type": "raster",
      "tiles": [
        "https://a.basemaps.cartocdn.com/dark_only_labels/{z}/{x}/{y}@2x.png",
        "https://b.basemaps.cartocdn.com/dark_only_labels/{z}/{x}/{y}@2x.png"
      ],
      "tileSize": 256,
      "maxzoom": 19
    }
  },
  "layers": [
    { "id": "bg", "type": "background", "paint": { "background-color": "#060B14" } },
    { "id": "esri-sat", "type": "raster", "source": "esri-world-imagery" },
    { "id": "hybrid-labels", "type": "raster", "source": "carto-labels", "paint": { "raster-opacity": 0.92 } }
  ]
}
""".trimIndent()

private fun buildTopoReliefStyleJson(withHillshade: Boolean): String {
    val hillshadeSource = if (withHillshade) {
        """
        ,"aws-terrarium-dem": {
          "type": "raster-dem",
          "tiles": ["https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png"],
          "encoding": "terrarium",
          "tileSize": 256,
          "maxzoom": 14
        }
        """.trimIndent()
    } else {
        ""
    }
    val hillshadeLayer = if (withHillshade) {
        """
        ,{
          "id": "clipper-hillshade",
          "type": "hillshade",
          "source": "aws-terrarium-dem",
          "paint": {
            "hillshade-exaggeration": 0.65,
            "hillshade-shadow-color": "#1E293B",
            "hillshade-highlight-color": "#F8FAFC"
          }
        }
        """.trimIndent()
    } else {
        ""
    }
    return """
    {
      "version": 8,
      "name": "Clipper Topo Relief",
      "sources": {
        "opentopo": {
          "type": "raster",
          "tiles": [
            "https://a.tile.opentopomap.org/{z}/{x}/{y}.png",
            "https://b.tile.opentopomap.org/{z}/{x}/{y}.png",
            "https://c.tile.opentopomap.org/{z}/{x}/{y}.png"
          ],
          "tileSize": 256,
          "maxzoom": 17
        }
        $hillshadeSource
      },
      "layers": [
        { "id": "bg", "type": "background", "paint": { "background-color": "#E2E8F0" } },
        { "id": "opentopo-layer", "type": "raster", "source": "opentopo" }
        $hillshadeLayer
      ]
    }
    """.trimIndent()
}

/**
 * High-contrast architectural 3D city renderer for OpenFreeMap / OpenMapTiles vector styles:
 * - Configures MapLibre 3D directional sunlight from NW (315°, polar 46°) casting sharp SE facade contrast.
 * - Restyles terrain, water, parks, vivid golden-amber expressways (`101`-style overpasses with sunlit
 *   specular highlights & burnt-umber casings), and crisp dark-cased residential/colony street grids.
 * - Injects height-proportional SE directional ground cast shadows, ground-contact ambient-occlusion
 *   outlines, height-graded metallic steel-silver 3D buildings, and NW specular rooftop reflections.
 */
private fun enhanceVectorRoadAndPathwayVisibility(
    style: Style,
    isDarkStyle: Boolean,
    buildings3dEnabled: Boolean,
    scene3dEnabled: Boolean,
) {
    // 0. Crisp NW directional 3D sunlight so NW facades gleam silver-white & SE walls drop into deep slate shadow
    runCatching {
        style.light?.apply {
            anchor = Property.ANCHOR_MAP
            position = Position(1.38f, 315f, 46f)
            setColor(if (isDarkStyle) "#BAE6FD" else "#FFFFFF")
            intensity = if (isDarkStyle) 0.56f else 0.78f
        }
    }

    // 1. Harsh high-contrast architectural color grading across base vector layers
    style.layers.forEach { layer ->
        val id = layer.id.lowercase()
        when (layer) {
            is BackgroundLayer -> {
                layer.setProperties(
                    PropertyFactory.backgroundColor(if (isDarkStyle) "#0B1220" else "#CFD9E6"),
                )
            }
            is FillLayer -> {
                when {
                    id.contains("water") -> {
                        layer.setProperties(
                            PropertyFactory.fillColor(if (isDarkStyle) "#0B2545" else "#79B0DC"),
                            PropertyFactory.fillOutlineColor(if (isDarkStyle) "#1E3A5F" else "#4C83B3"),
                        )
                    }
                    id.contains("park") || id.contains("grass") || id.contains("wood") || id.contains("forest") || id.contains("garden") -> {
                        layer.setProperties(
                            PropertyFactory.fillColor(if (isDarkStyle) "#102C24" else "#A6D4B8"),
                        )
                    }
                    id.contains("building") -> {
                        layer.setProperties(
                            PropertyFactory.fillColor(if (isDarkStyle) "#1E293B" else "#96A8BE"),
                            PropertyFactory.fillOutlineColor(if (isDarkStyle) "#0F172A" else "#263549"),
                        )
                    }
                    id.contains("residential") || id.contains("landuse") || id.contains("commercial") || id.contains("industrial") || id.contains("built") -> {
                        layer.setProperties(
                            PropertyFactory.fillColor(if (isDarkStyle) "#111C2E" else "#C6D2E0"),
                        )
                    }
                }
            }
            is LineLayer -> {
                when {
                    // Motorways, Freeways & Expressways -> Bold golden-orange with harsh dark casing
                    id.contains("motorway") || id.contains("trunk") || id.contains("expressway") -> {
                        if (id.contains("casing")) {
                            layer.setProperties(
                                PropertyFactory.visibility(Property.VISIBLE),
                                PropertyFactory.lineColor(if (isDarkStyle) "#431407" else "#7C2D12"),
                                PropertyFactory.lineOpacity(0.98f),
                            )
                        } else {
                            layer.setProperties(
                                PropertyFactory.visibility(Property.VISIBLE),
                                PropertyFactory.lineColor(
                                    if (id.contains("link") || id.contains("ramp")) "#FB923C" else "#F59E0B",
                                ),
                                PropertyFactory.lineOpacity(1.0f),
                            )
                        }
                    }
                    // Primary Arterials -> Crisp sunlit gold-amber with dark amber casing
                    id.contains("primary") -> {
                        if (id.contains("casing")) {
                            layer.setProperties(
                                PropertyFactory.visibility(Property.VISIBLE),
                                PropertyFactory.lineColor(if (isDarkStyle) "#451A03" else "#92400E"),
                                PropertyFactory.lineOpacity(0.96f),
                            )
                        } else {
                            layer.setProperties(
                                PropertyFactory.visibility(Property.VISIBLE),
                                PropertyFactory.lineColor("#FBBF24"),
                                PropertyFactory.lineOpacity(1.0f),
                            )
                        }
                    }
                    // Secondary & Tertiary Roads -> High-contrast dark slate casing + bright silver-white deck
                    id.contains("secondary") || id.contains("tertiary") -> {
                        if (id.contains("casing")) {
                            layer.setProperties(
                                PropertyFactory.visibility(Property.VISIBLE),
                                PropertyFactory.lineColor(if (isDarkStyle) "#0F172A" else "#334155"),
                                PropertyFactory.lineOpacity(0.96f),
                            )
                        } else {
                            layer.setProperties(
                                PropertyFactory.visibility(Property.VISIBLE),
                                PropertyFactory.lineColor(if (isDarkStyle) "#2A394F" else "#F8FAFC"),
                                PropertyFactory.lineOpacity(1.0f),
                            )
                        }
                    }
                    id.contains("path") || id.contains("foot") || id.contains("pedestrian") || id.contains("step") -> {
                        layer.minZoom = 12.0f
                        layer.setProperties(
                            PropertyFactory.visibility(Property.VISIBLE),
                            PropertyFactory.lineColor(if (isDarkStyle) "#94A3B8" else "#334155"),
                            PropertyFactory.lineOpacity(0.95f),
                        )
                    }
                    id.contains("service") || id.contains("track") || id.contains("alley") || id.contains("living") -> {
                        layer.minZoom = 12.0f
                        if (id.contains("casing")) {
                            layer.setProperties(
                                PropertyFactory.visibility(Property.VISIBLE),
                                PropertyFactory.lineColor(if (isDarkStyle) "#334155" else "#475569"),
                                PropertyFactory.lineOpacity(0.96f),
                            )
                        } else {
                            layer.setProperties(
                                PropertyFactory.visibility(Property.VISIBLE),
                                PropertyFactory.lineColor(if (isDarkStyle) "#243247" else "#F1F5F9"),
                                PropertyFactory.lineOpacity(1.0f),
                            )
                        }
                    }
                    (id.contains("minor") || id.contains("residential") || id.contains("street")) -> {
                        layer.minZoom = 11.5f
                        if (id.contains("casing")) {
                            layer.setProperties(
                                PropertyFactory.visibility(Property.VISIBLE),
                                PropertyFactory.lineColor(if (isDarkStyle) "#1E293B" else "#475569"),
                                PropertyFactory.lineOpacity(0.96f),
                            )
                        } else {
                            layer.setProperties(
                                PropertyFactory.visibility(Property.VISIBLE),
                                PropertyFactory.lineColor(if (isDarkStyle) "#243247" else "#F1F5F9"),
                                PropertyFactory.lineOpacity(1.0f),
                            )
                        }
                    }
                }
            }
            is SymbolLayer -> {
                if (id.contains("road") || id.contains("street") || id.contains("label") || id.contains("place") || id.contains("highway")) {
                    layer.setProperties(
                        PropertyFactory.textColor(if (isDarkStyle) "#F1F5F9" else "#0F172A"),
                        PropertyFactory.textHaloColor(if (isDarkStyle) "#090F1D" else "#F8FAFC"),
                        PropertyFactory.textHaloWidth(2.0f),
                    )
                }
            }
        }
    }

    // 2. Inject dedicated unfiltered OpenMapTiles layers for colony streets, highway highlights,
    //    height-proportional 3D cast shadows, specular rooftop reflections & 3D wood canopy!
    val vecSourceId = style.sources.firstOrNull { it.id == "openmaptiles" || it is VectorSource }?.id ?: return
    val existingBuilding3dLayer = style.layers.firstOrNull {
        it is FillExtrusionLayer && it.id !in setOf(
            LAYER_OSM_3D_ROOFS,
            LAYER_OSM_3D_TREES,
            LAYER_VEC_WOOD_CANOPY_3D,
            LAYER_VEC_BUILDING_ROOF_REFLECTION,
        )
    } as? FillExtrusionLayer

    val belowBuildingsAnchor = existingBuilding3dLayer?.id
        ?: style.layers.firstOrNull { it.id.contains("building", ignoreCase = true) || it is SymbolLayer }?.id

    val serviceMinorFilter = Expression.any(
        Expression.eq(Expression.get("class"), Expression.literal("service")),
        Expression.eq(Expression.get("class"), Expression.literal("minor")),
        Expression.eq(Expression.get("class"), Expression.literal("track")),
    )
    val pathFilter = Expression.eq(Expression.get("class"), Expression.literal("path"))
    val motorwayHighlightFilter = Expression.any(
        Expression.eq(Expression.get("class"), Expression.literal("motorway")),
        Expression.eq(Expression.get("class"), Expression.literal("trunk")),
    )

    if (style.getLayer(LAYER_VEC_SERVICE_CASING) == null) {
        val layer = LineLayer(LAYER_VEC_SERVICE_CASING, vecSourceId).apply {
            sourceLayer = "transportation"
            minZoom = 12.0f
            setFilter(serviceMinorFilter)
            setProperties(
                PropertyFactory.lineColor(if (isDarkStyle) "#334155" else "#475569"),
                PropertyFactory.lineWidth(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.zoom(),
                        Expression.stop(12, 2.0f),
                        Expression.stop(14, 4.2f),
                        Expression.stop(16, 7.6f),
                        Expression.stop(18, 13.0f),
                    ),
                ),
                PropertyFactory.lineOpacity(0.95f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            )
        }
        addLayerSafelyBelow(style, layer, belowBuildingsAnchor)
    }

    if (style.getLayer(LAYER_VEC_SERVICE_FILL) == null) {
        val layer = LineLayer(LAYER_VEC_SERVICE_FILL, vecSourceId).apply {
            sourceLayer = "transportation"
            minZoom = 12.0f
            setFilter(serviceMinorFilter)
            setProperties(
                PropertyFactory.lineColor(if (isDarkStyle) "#1E293B" else "#F8FAFC"),
                PropertyFactory.lineWidth(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.zoom(),
                        Expression.stop(12, 1.0f),
                        Expression.stop(14, 2.4f),
                        Expression.stop(16, 5.2f),
                        Expression.stop(18, 9.8f),
                    ),
                ),
                PropertyFactory.lineOpacity(0.98f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            )
        }
        addLayerSafelyBelow(style, layer, belowBuildingsAnchor)
    }

    // Specular sunlit sheen along major golden-orange motorways & expressways
    if (style.getLayer(LAYER_VEC_HIGHWAY_HIGHLIGHT) == null) {
        val layer = LineLayer(LAYER_VEC_HIGHWAY_HIGHLIGHT, vecSourceId).apply {
            sourceLayer = "transportation"
            minZoom = 10.0f
            setFilter(motorwayHighlightFilter)
            setProperties(
                PropertyFactory.lineColor("#FDE68A"),
                PropertyFactory.lineWidth(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.zoom(),
                        Expression.stop(10, 0.7f),
                        Expression.stop(13, 1.4f),
                        Expression.stop(16, 2.4f),
                        Expression.stop(18, 3.6f),
                    ),
                ),
                PropertyFactory.lineOpacity(0.72f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            )
        }
        addLayerSafelyBelow(style, layer, belowBuildingsAnchor)
    }

    if (style.getLayer(LAYER_VEC_FOOTPATH_CASING) == null) {
        val layer = LineLayer(LAYER_VEC_FOOTPATH_CASING, vecSourceId).apply {
            sourceLayer = "transportation"
            minZoom = 12.5f
            setFilter(pathFilter)
            setProperties(
                PropertyFactory.lineColor(if (isDarkStyle) "#0F172A" else "#FFFFFF"),
                PropertyFactory.lineWidth(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.zoom(),
                        Expression.stop(13, 2.2f),
                        Expression.stop(16, 4.2f),
                        Expression.stop(18, 6.2f),
                    ),
                ),
                PropertyFactory.lineOpacity(0.88f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            )
        }
        addLayerSafelyBelow(style, layer, belowBuildingsAnchor)
    }

    if (style.getLayer(LAYER_VEC_FOOTPATH_DASH) == null) {
        val layer = LineLayer(LAYER_VEC_FOOTPATH_DASH, vecSourceId).apply {
            sourceLayer = "transportation"
            minZoom = 12.5f
            setFilter(pathFilter)
            setProperties(
                PropertyFactory.lineColor(if (isDarkStyle) "#94A3B8" else "#334155"),
                PropertyFactory.lineWidth(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.zoom(),
                        Expression.stop(13, 1.2f),
                        Expression.stop(16, 2.3f),
                        Expression.stop(18, 3.4f),
                    ),
                ),
                PropertyFactory.lineDasharray(arrayOf(2.0f, 1.3f)),
                PropertyFactory.lineOpacity(0.95f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            )
        }
        addLayerSafelyBelow(style, layer, belowBuildingsAnchor)
    }

    // 3. Height-Proportional Directional SE Cast Shadows + Ambient Occlusion Base Outline
    val bldVis = if (buildings3dEnabled) Property.VISIBLE else Property.NONE
    val renderHeightExpr = Expression.coalesce(Expression.get("render_height"), Expression.literal(9))
    val renderMinHeightExpr = Expression.coalesce(Expression.get("render_min_height"), Expression.literal(0))
    val symbolAnchor = style.layers.firstOrNull { it is SymbolLayer }?.id

    // Ensure a 3D building extrusion layer exists (BRIGHT style lacks one by default)
    val building3dId = existingBuilding3dLayer?.id ?: run {
        if (style.getLayer(LAYER_VEC_BUILDING_3D_FALLBACK) == null) {
            val fallback3d = FillExtrusionLayer(LAYER_VEC_BUILDING_3D_FALLBACK, vecSourceId).apply {
                sourceLayer = "building"
                minZoom = 13.5f
                setProperties(
                    PropertyFactory.fillExtrusionBase(renderMinHeightExpr),
                    PropertyFactory.fillExtrusionHeight(renderHeightExpr),
                    PropertyFactory.visibility(bldVis),
                )
            }
            addLayerSafelyBelow(style, fallback3d, symbolAnchor)
        }
        LAYER_VEC_BUILDING_3D_FALLBACK
    }

    // Style the active 3D building extrusion layer with cool architectural metallic steel-silver contrast
    (style.getLayer(building3dId) as? FillExtrusionLayer)?.setProperties(
        PropertyFactory.fillExtrusionVerticalGradient(true),
        PropertyFactory.fillExtrusionOpacity(0.96f),
        PropertyFactory.fillExtrusionColor(
            if (isDarkStyle) {
                Expression.interpolate(
                    Expression.linear(),
                    renderHeightExpr,
                    Expression.stop(0, "#1E293B"),
                    Expression.stop(25, "#334155"),
                    Expression.stop(65, "#475569"),
                )
            } else {
                Expression.interpolate(
                    Expression.linear(),
                    renderHeightExpr,
                    Expression.stop(0, "#7E93AB"),
                    Expression.stop(14, "#97ABC2"),
                    Expression.stop(30, "#B4C5D9"),
                    Expression.stop(58, "#CFDCEB"),
                    Expression.stop(110, "#E6EFF9"),
                )
            },
        ),
        PropertyFactory.visibility(bldVis),
    )

    // Inject 3 height-stepped SE cast-shadow tiers directly beneath the 3D buildings (compass-locked to MAP!)
    if (style.getLayer(LAYER_VEC_BUILDING_SHADOW_LOW) == null) {
        val shadowLow = FillLayer(LAYER_VEC_BUILDING_SHADOW_LOW, vecSourceId).apply {
            sourceLayer = "building"
            minZoom = 13.5f
            setFilter(Expression.lt(renderHeightExpr, Expression.literal(18)))
            setProperties(
                PropertyFactory.fillColor(if (isDarkStyle) "#020617" else "#0F1B2D"),
                PropertyFactory.fillOpacity(if (isDarkStyle) 0.42f else 0.28f),
                PropertyFactory.fillTranslate(arrayOf(5.5f, 7.0f)),
                PropertyFactory.fillTranslateAnchor(Property.FILL_TRANSLATE_ANCHOR_MAP),
                PropertyFactory.visibility(bldVis),
            )
        }
        addLayerSafelyBelow(style, shadowLow, building3dId)
    }

    if (style.getLayer(LAYER_VEC_BUILDING_SHADOW_MID) == null) {
        val shadowMid = FillLayer(LAYER_VEC_BUILDING_SHADOW_MID, vecSourceId).apply {
            sourceLayer = "building"
            minZoom = 13.5f
            setFilter(
                Expression.all(
                    Expression.gte(renderHeightExpr, Expression.literal(18)),
                    Expression.lt(renderHeightExpr, Expression.literal(42)),
                ),
            )
            setProperties(
                PropertyFactory.fillColor(if (isDarkStyle) "#020617" else "#0B1526"),
                PropertyFactory.fillOpacity(if (isDarkStyle) 0.48f else 0.35f),
                PropertyFactory.fillTranslate(arrayOf(12.0f, 15.0f)),
                PropertyFactory.fillTranslateAnchor(Property.FILL_TRANSLATE_ANCHOR_MAP),
                PropertyFactory.visibility(bldVis),
            )
        }
        addLayerSafelyBelow(style, shadowMid, building3dId)
    }

    if (style.getLayer(LAYER_VEC_BUILDING_SHADOW_TALL) == null) {
        val shadowTall = FillLayer(LAYER_VEC_BUILDING_SHADOW_TALL, vecSourceId).apply {
            sourceLayer = "building"
            minZoom = 13.5f
            setFilter(Expression.gte(renderHeightExpr, Expression.literal(42)))
            setProperties(
                PropertyFactory.fillColor(if (isDarkStyle) "#020617" else "#07101E"),
                PropertyFactory.fillOpacity(if (isDarkStyle) 0.54f else 0.40f),
                PropertyFactory.fillTranslate(arrayOf(21.0f, 26.0f)),
                PropertyFactory.fillTranslateAnchor(Property.FILL_TRANSLATE_ANCHOR_MAP),
                PropertyFactory.visibility(bldVis),
            )
        }
        addLayerSafelyBelow(style, shadowTall, building3dId)
    }

    // Crisp ground-contact ambient-occlusion outline anchoring every building cleanly to the pavement
    if (style.getLayer(LAYER_VEC_BUILDING_AO_OUTLINE) == null) {
        val aoOutline = LineLayer(LAYER_VEC_BUILDING_AO_OUTLINE, vecSourceId).apply {
            sourceLayer = "building"
            minZoom = 14.0f
            setProperties(
                PropertyFactory.lineColor(if (isDarkStyle) "#020617" else "#1E293B"),
                PropertyFactory.lineWidth(1.15f),
                PropertyFactory.lineOpacity(0.58f),
                PropertyFactory.visibility(bldVis),
            )
        }
        addLayerSafelyBelow(style, aoOutline, building3dId)
    }

    // 4. Specular Rooftop Sky-Reflection Layer (crisp NW-lit glass/metallic cornice sheen on 3D roofs!)
    if (style.getLayer(LAYER_VEC_BUILDING_ROOF_REFLECTION) == null) {
        val roofReflection = FillExtrusionLayer(LAYER_VEC_BUILDING_ROOF_REFLECTION, vecSourceId).apply {
            sourceLayer = "building"
            minZoom = 14.2f
            setFilter(Expression.gte(renderHeightExpr, Expression.literal(6)))
            setProperties(
                PropertyFactory.fillExtrusionBase(renderHeightExpr),
                PropertyFactory.fillExtrusionHeight(Expression.sum(renderHeightExpr, Expression.literal(0.65))),
                PropertyFactory.fillExtrusionTranslate(arrayOf(-1.2f, -1.5f)),
                PropertyFactory.fillExtrusionTranslateAnchor(Property.FILL_EXTRUSION_TRANSLATE_ANCHOR_MAP),
                PropertyFactory.fillExtrusionColor(
                    if (isDarkStyle) {
                        Expression.interpolate(
                            Expression.linear(),
                            renderHeightExpr,
                            Expression.stop(6, "#475569"),
                            Expression.stop(35, "#38BDF8"),
                        )
                    } else {
                        Expression.interpolate(
                            Expression.linear(),
                            renderHeightExpr,
                            Expression.stop(6, "#E4EEF9"),
                            Expression.stop(26, "#F1F7FF"),
                            Expression.stop(58, "#CCF0FF"),
                        )
                    },
                ),
                PropertyFactory.fillExtrusionOpacity(if (isDarkStyle) 0.42f else 0.58f),
                PropertyFactory.fillExtrusionVerticalGradient(false),
                PropertyFactory.visibility(bldVis),
            )
        }
        if (style.getLayer(building3dId) != null) {
            style.addLayerAbove(roofReflection, building3dId)
        } else {
            addLayerSafelyBelow(style, roofReflection, symbolAnchor)
        }
    }

    // 5. Instant 3D Park/Wood Canopy Extrusion directly from OpenMapTiles landcover tiles
    if (style.getLayer(LAYER_VEC_WOOD_CANOPY_3D) == null) {
        val woodLayer = FillExtrusionLayer(LAYER_VEC_WOOD_CANOPY_3D, vecSourceId).apply {
            sourceLayer = "landcover"
            minZoom = 13.5f
            setFilter(Expression.eq(Expression.get("class"), Expression.literal("wood")))
            setProperties(
                PropertyFactory.fillExtrusionColor("#15803D"),
                PropertyFactory.fillExtrusionHeight(5.2f),
                PropertyFactory.fillExtrusionBase(0.0f),
                PropertyFactory.fillExtrusionOpacity(0.45f),
                PropertyFactory.fillExtrusionVerticalGradient(true),
                PropertyFactory.visibility(if (scene3dEnabled) Property.VISIBLE else Property.NONE),
            )
        }
        addLayerSafelyBelow(style, woodLayer, symbolAnchor)
    }
}

private fun addLayerSafelyBelow(style: Style, layer: Layer, belowId: String?) {
    if (belowId != null && style.getLayer(belowId) != null) {
        style.addLayerBelow(layer, belowId)
    } else {
        style.addLayer(layer)
    }
}

private fun ensureOverlaySourcesAndLayers(
    style: Style,
    isDarkStyle: Boolean,
    buildings3dEnabled: Boolean,
    scene3dEnabled: Boolean,
    transitOverlayEnabled: Boolean,
) {
    apply3dBuildingsVisibility(style, buildings3dEnabled)

    // Free OpenRailwayMap transparent rail & metro transit lines overlay
    if (style.getSource(SRC_TRANSIT_OVERLAY) == null) {
        val tileSet = TileSet(
            "2.2.0",
            "https://a.tiles.openrailwaymap.org/standard/{z}/{x}/{y}.png",
            "https://b.tiles.openrailwaymap.org/standard/{z}/{x}/{y}.png",
            "https://c.tiles.openrailwaymap.org/standard/{z}/{x}/{y}.png",
        ).apply {
            minZoom = 2f
            maxZoom = 18f
        }
        style.addSource(RasterSource(SRC_TRANSIT_OVERLAY, tileSet, 256))
    }
    if (style.getLayer(LAYER_TRANSIT_OVERLAY) == null) {
        style.addLayer(
            RasterLayer(LAYER_TRANSIT_OVERLAY, SRC_TRANSIT_OVERLAY).withProperties(
                PropertyFactory.rasterOpacity(0.85f),
                PropertyFactory.visibility(if (transitOverlayEnabled) Property.VISIBLE else Property.NONE),
            ),
        )
    }

    if (style.getImage(IMG_USER_BLUE_ARROW) == null) {
        style.addImage(IMG_USER_BLUE_ARROW, createUserBluePuckArrowBitmap())
    }
    if (style.getImage(IMG_VEHICLE_EV) == null) {
        style.addImage(IMG_VEHICLE_EV, createTeslaEvMarkerBitmap())
    }
    if (style.getImage(IMG_SEARCH_PIN) == null) {
        style.addImage(IMG_SEARCH_PIN, createRed3dPinBitmap())
    }
    Poi3dPinFactory.registerAllCategoryPins(style)

    val emptyFc = """{"type":"FeatureCollection","features":[]}"""
    listOf(
        SRC_OSM_MICRO_PATHS,
        SRC_OSM_3D_SHADOWS,
        SRC_OSM_3D_ROOFS,
        SRC_OSM_3D_TREES,
        SRC_ROUTES,
        SRC_BREADCRUMB,
        SRC_MEASURE,
        SRC_POIS,
        SRC_PIN,
        SRC_VEHICLE,
    ).forEach { id ->
        if (style.getSource(id) == null) {
            style.addSource(GeoJsonSource(id, emptyFc))
        }
    }

    val sceneVis = if (scene3dEnabled) Property.VISIBLE else Property.NONE
    val belowBuildingsAnchor = style.layers.firstOrNull {
        it is FillExtrusionLayer || it.id.contains("building", ignoreCase = true) || it is SymbolLayer
    }?.id

    // Live Overpass Colony Service Roads & Living Streets (unfiltered OSM ground-truth!)
    if (style.getLayer(LAYER_OSM_MICRO_SERVICE_CASING) == null) {
        val layer = LineLayer(LAYER_OSM_MICRO_SERVICE_CASING, SRC_OSM_MICRO_PATHS).apply {
            minZoom = 14.2f
            setFilter(
                Expression.any(
                    Expression.eq(Expression.get("kind"), Expression.literal("service")),
                    Expression.eq(Expression.get("kind"), Expression.literal("living_street")),
                ),
            )
            setProperties(
                PropertyFactory.visibility(sceneVis),
                PropertyFactory.lineColor(if (isDarkStyle) "#64748B" else "#94A3B8"),
                PropertyFactory.lineWidth(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.zoom(),
                        Expression.stop(14, 3.6f),
                        Expression.stop(16, 6.8f),
                        Expression.stop(18, 11.5f),
                    ),
                ),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            )
        }
        addLayerSafelyBelow(style, layer, belowBuildingsAnchor)
    }

    if (style.getLayer(LAYER_OSM_MICRO_SERVICE_FILL) == null) {
        val layer = LineLayer(LAYER_OSM_MICRO_SERVICE_FILL, SRC_OSM_MICRO_PATHS).apply {
            minZoom = 14.2f
            setFilter(
                Expression.any(
                    Expression.eq(Expression.get("kind"), Expression.literal("service")),
                    Expression.eq(Expression.get("kind"), Expression.literal("living_street")),
                ),
            )
            setProperties(
                PropertyFactory.visibility(sceneVis),
                PropertyFactory.lineColor(if (isDarkStyle) "#283548" else "#FFFFFF"),
                PropertyFactory.lineWidth(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.zoom(),
                        Expression.stop(14, 2.2f),
                        Expression.stop(16, 4.8f),
                        Expression.stop(18, 8.8f),
                    ),
                ),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            )
        }
        addLayerSafelyBelow(style, layer, belowBuildingsAnchor)
    }

    if (style.getLayer(LAYER_OSM_MICRO_FOOTPATH) == null) {
        val layer = LineLayer(LAYER_OSM_MICRO_FOOTPATH, SRC_OSM_MICRO_PATHS).apply {
            minZoom = 14.4f
            setFilter(Expression.eq(Expression.get("kind"), Expression.literal("footpath")))
            setProperties(
                PropertyFactory.visibility(sceneVis),
                PropertyFactory.lineColor(if (isDarkStyle) "#CBD5E1" else "#475569"),
                PropertyFactory.lineWidth(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.zoom(),
                        Expression.stop(14, 1.5f),
                        Expression.stop(16, 2.6f),
                        Expression.stop(18, 3.8f),
                    ),
                ),
                PropertyFactory.lineDasharray(arrayOf(2.0f, 1.2f)),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            )
        }
        addLayerSafelyBelow(style, layer, belowBuildingsAnchor)
    }

    if (style.getLayer(LAYER_OSM_MICRO_STEPS) == null) {
        val layer = LineLayer(LAYER_OSM_MICRO_STEPS, SRC_OSM_MICRO_PATHS).apply {
            minZoom = 14.5f
            setFilter(Expression.eq(Expression.get("kind"), Expression.literal("steps")))
            setProperties(
                PropertyFactory.visibility(sceneVis),
                PropertyFactory.lineColor("#D97706"),
                PropertyFactory.lineWidth(3.0f),
                PropertyFactory.lineDasharray(arrayOf(0.8f, 0.8f)),
            )
        }
        addLayerSafelyBelow(style, layer, belowBuildingsAnchor)
    }

    // Live OSM Geodesic Cast Shadows on the ground for 3D pitched roofs & 3D trees
    if (style.getLayer(LAYER_OSM_3D_SHADOWS) == null) {
        val shadowLayer = FillLayer(LAYER_OSM_3D_SHADOWS, SRC_OSM_3D_SHADOWS).apply {
            minZoom = 14.5f
            setProperties(
                PropertyFactory.visibility(sceneVis),
                PropertyFactory.fillColor(if (isDarkStyle) "#020617" else "#0C1729"),
                PropertyFactory.fillOpacity(if (isDarkStyle) 0.42f else 0.30f),
            )
        }
        addLayerSafelyBelow(style, shadowLayer, belowBuildingsAnchor)
    }

    // Live OSM 3D Pitched / Gabled / Hipped / Pyramidal / Dome Roofs (`roof:shape`)
    if (style.getLayer(LAYER_OSM_3D_ROOFS) == null) {
        val roofLayer = FillExtrusionLayer(LAYER_OSM_3D_ROOFS, SRC_OSM_3D_ROOFS).apply {
            minZoom = 14.5f
            setProperties(
                PropertyFactory.visibility(sceneVis),
                PropertyFactory.fillExtrusionColor(Expression.get("color")),
                PropertyFactory.fillExtrusionBase(Expression.get("base")),
                PropertyFactory.fillExtrusionHeight(Expression.get("height")),
                PropertyFactory.fillExtrusionOpacity(0.95f),
                PropertyFactory.fillExtrusionVerticalGradient(true),
            )
        }
        style.addLayer(roofLayer)
    }

    // Live OSM 3D Trees (Bark Trunk + Multi-Tier Conifer / Broadleaf Canopy from `natural=tree`)
    if (style.getLayer(LAYER_OSM_3D_TREES) == null) {
        val treeLayer = FillExtrusionLayer(LAYER_OSM_3D_TREES, SRC_OSM_3D_TREES).apply {
            minZoom = 14.5f
            setProperties(
                PropertyFactory.visibility(sceneVis),
                PropertyFactory.fillExtrusionColor(Expression.get("color")),
                PropertyFactory.fillExtrusionBase(Expression.get("base")),
                PropertyFactory.fillExtrusionHeight(Expression.get("height")),
                PropertyFactory.fillExtrusionOpacity(0.92f),
                PropertyFactory.fillExtrusionVerticalGradient(true),
            )
        }
        style.addLayer(treeLayer)
    }

    if (style.getLayer(LAYER_ROUTE_ALT) == null) {
        style.addLayer(
            LineLayer(LAYER_ROUTE_ALT, SRC_ROUTES)
                .withFilter(Expression.eq(Expression.get("active"), Expression.literal(false)))
                .withProperties(
                    PropertyFactory.lineColor("#64748B"),
                    PropertyFactory.lineWidth(5.5f),
                    PropertyFactory.lineOpacity(0.75f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
        )
    }

    // Electric-Cyan 3D Street Reflection Bloom + Luminous Neon Edge + Radiant Core
    if (style.getLayer(LAYER_ROUTE_GLOW) == null) {
        style.addLayer(
            LineLayer(LAYER_ROUTE_GLOW, SRC_ROUTES)
                .withFilter(Expression.eq(Expression.get("active"), Expression.literal(true)))
                .withProperties(
                    PropertyFactory.lineColor("#06B6D4"),
                    PropertyFactory.lineWidth(22f),
                    PropertyFactory.lineBlur(7.0f),
                    PropertyFactory.lineOpacity(0.32f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
        )
    }

    if (style.getLayer(LAYER_ROUTE_CASING) == null) {
        style.addLayer(
            LineLayer(LAYER_ROUTE_CASING, SRC_ROUTES)
                .withFilter(Expression.eq(Expression.get("active"), Expression.literal(true)))
                .withProperties(
                    PropertyFactory.lineColor("#22D3EE"),
                    PropertyFactory.lineWidth(10.5f),
                    PropertyFactory.lineBlur(1.2f),
                    PropertyFactory.lineOpacity(0.84f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
        )
    }

    if (style.getLayer(LAYER_ROUTE_CORE) == null) {
        style.addLayer(
            LineLayer(LAYER_ROUTE_CORE, SRC_ROUTES)
                .withFilter(Expression.eq(Expression.get("active"), Expression.literal(true)))
                .withProperties(
                    PropertyFactory.lineColor("#E0FAFF"),
                    PropertyFactory.lineWidth(4.8f),
                    PropertyFactory.lineOpacity(0.98f),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
        )
    }

    if (style.getLayer(LAYER_BREADCRUMB) == null) {
        style.addLayer(
            LineLayer(LAYER_BREADCRUMB, SRC_BREADCRUMB).withProperties(
                PropertyFactory.lineColor("#10B981"),
                PropertyFactory.lineWidth(4.5f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
    }

    if (style.getLayer(LAYER_MEASURE_FILL) == null) {
        style.addLayer(
            FillLayer(LAYER_MEASURE_FILL, SRC_MEASURE)
                .withFilter(Expression.eq(Expression.geometryType(), Expression.literal("Polygon")))
                .withProperties(
                    PropertyFactory.fillColor("#F59E0B"),
                    PropertyFactory.fillOpacity(0.22f),
                ),
        )
    }

    if (style.getLayer(LAYER_MEASURE_LINE) == null) {
        style.addLayer(
            LineLayer(LAYER_MEASURE_LINE, SRC_MEASURE)
                .withFilter(Expression.eq(Expression.geometryType(), Expression.literal("LineString")))
                .withProperties(
                    PropertyFactory.lineColor("#F59E0B"),
                    PropertyFactory.lineWidth(3.5f),
                    PropertyFactory.lineDasharray(arrayOf(2f, 1.5f)),
                ),
        )
    }

    if (style.getLayer(LAYER_MEASURE_PTS) == null) {
        style.addLayer(
            CircleLayer(LAYER_MEASURE_PTS, SRC_MEASURE)
                .withFilter(Expression.eq(Expression.geometryType(), Expression.literal("Point")))
                .withProperties(
                    PropertyFactory.circleRadius(6.5f),
                    PropertyFactory.circleColor("#F59E0B"),
                    PropertyFactory.circleStrokeWidth(2.5f),
                    PropertyFactory.circleStrokeColor("#FFFFFF"),
                ),
        )
    }

    // Specific 3D-Sculpted Pointed Category Pins (Coffee cup, ATM, Hospital, Fuel, Metro, Shopping, etc.)
    if (style.getLayer(LAYER_POI_CIRCLES) == null) {
        style.addLayer(
            SymbolLayer(LAYER_POI_CIRCLES, SRC_POIS).withProperties(
                PropertyFactory.iconImage(Expression.get("pinIcon")),
                PropertyFactory.iconSize(0.86f),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
            ),
        )
    }

    // Crisp Place Name Labels right alongside each 3D Pointed Category Marker
    if (style.getLayer(LAYER_POI_LABELS) == null) {
        style.addLayer(
            SymbolLayer(LAYER_POI_LABELS, SRC_POIS).withProperties(
                PropertyFactory.textField(Expression.get("name")),
                PropertyFactory.textSize(11.8f),
                PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                PropertyFactory.textOffset(arrayOf(0f, 0.35f)),
                PropertyFactory.textMaxWidth(9.5f),
                PropertyFactory.textColor(if (isDarkStyle) "#F8FAFC" else "#0F172A"),
                PropertyFactory.textHaloColor(if (isDarkStyle) "#0F172A" else "#FFFFFF"),
                PropertyFactory.textHaloWidth(1.8f),
                PropertyFactory.textOptional(true),
            ),
        )
    }

    // Upright 3D Red Location Pin — viewport-aligned pitch & rotation so it NEVER tilts or skews sideways!
    if (style.getLayer(LAYER_SEARCH_PIN) == null) {
        style.addLayer(
            SymbolLayer(LAYER_SEARCH_PIN, SRC_PIN).withProperties(
                PropertyFactory.iconImage(IMG_SEARCH_PIN),
                PropertyFactory.iconSize(0.95f),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
            ),
        )
    }

    if (style.getLayer(LAYER_VEHICLE_HALO) == null) {
        style.addLayer(
            CircleLayer(LAYER_VEHICLE_HALO, SRC_VEHICLE).withProperties(
                PropertyFactory.circleRadius(28f),
                PropertyFactory.circleColor("#06B6D4"),
                PropertyFactory.circleOpacity(0.16f),
                PropertyFactory.circleStrokeWidth(1.5f),
                PropertyFactory.circleStrokeColor("#38BDF8"),
            ),
        )
    }

    // Live User 3D Chrome Navigation Arrow (rotates smoothly with stabilized phone compass / GPS course!)
    if (style.getLayer(LAYER_VEHICLE_ICON) == null) {
        style.addLayer(
            SymbolLayer(LAYER_VEHICLE_ICON, SRC_VEHICLE).withProperties(
                PropertyFactory.iconImage(Expression.get("icon")),
                PropertyFactory.iconSize(0.95f),
                PropertyFactory.iconRotate(Expression.get("bearing")),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_CENTER),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
            ),
        )
    }
}

private fun apply3dBuildingsVisibility(style: Style, enabled: Boolean) {
    val vis = if (enabled) Property.VISIBLE else Property.NONE
    val nonBuildingExtrusions = setOf(LAYER_OSM_3D_ROOFS, LAYER_OSM_3D_TREES, LAYER_VEC_WOOD_CANOPY_3D)
    val buildingCompanionLayers = setOf(
        LAYER_VEC_BUILDING_SHADOW_LOW,
        LAYER_VEC_BUILDING_SHADOW_MID,
        LAYER_VEC_BUILDING_SHADOW_TALL,
        LAYER_VEC_BUILDING_AO_OUTLINE,
        LAYER_VEC_BUILDING_3D_FALLBACK,
        LAYER_VEC_BUILDING_ROOF_REFLECTION,
    )
    style.layers.forEach { layer ->
        if (layer.id in nonBuildingExtrusions) return@forEach
        if (layer is FillExtrusionLayer || layer.id in buildingCompanionLayers || layer.id.contains("building-3d", ignoreCase = true)) {
            layer.setProperties(PropertyFactory.visibility(vis))
        }
    }
}

private fun applyScene3dVisibility(style: Style, enabled: Boolean) {
    val vis = if (enabled) Property.VISIBLE else Property.NONE
    listOf(
        LAYER_VEC_WOOD_CANOPY_3D,
        LAYER_OSM_MICRO_SERVICE_CASING,
        LAYER_OSM_MICRO_SERVICE_FILL,
        LAYER_OSM_MICRO_FOOTPATH,
        LAYER_OSM_MICRO_STEPS,
        LAYER_OSM_3D_SHADOWS,
        LAYER_OSM_3D_ROOFS,
        LAYER_OSM_3D_TREES,
    ).forEach { id ->
        style.getLayer(id)?.setProperties(PropertyFactory.visibility(vis))
    }
}

private fun applyTransitOverlayVisibility(style: Style, enabled: Boolean) {
    style.getLayer(LAYER_TRANSIT_OVERLAY)?.setProperties(
        PropertyFactory.visibility(if (enabled) Property.VISIBLE else Property.NONE),
    )
}

private fun syncAllOverlaysToStyle(style: Style, state: MapsUiState) {
    state.liveLocation?.let { loc ->
        val iconName = if (state.cameraMode == MapCameraMode.TESLA_3D) IMG_VEHICLE_EV else IMG_USER_BLUE_ARROW
        updateSourceGeoJson(style, SRC_VEHICLE, buildVehicleGeoJson(loc.point, state.effectiveHeadingDeg, loc.accuracyMeters, iconName))
    }
    updateSourceGeoJson(style, SRC_OSM_MICRO_PATHS, state.osmMicroPathwaysGeoJson)
    updateSourceGeoJson(style, SRC_OSM_3D_SHADOWS, state.osm3dShadowsGeoJson)
    updateSourceGeoJson(style, SRC_OSM_3D_ROOFS, state.osm3dRoofsGeoJson)
    updateSourceGeoJson(style, SRC_OSM_3D_TREES, state.osm3dTreesGeoJson)
    updateSourceGeoJson(style, SRC_ROUTES, buildRoutesGeoJson(state.routes, state.activeRouteIndex))
    updateSourceGeoJson(style, SRC_PIN, buildSearchPinGeoJson(state.selectedPlace))
    updateSourceGeoJson(style, SRC_POIS, buildPoisGeoJson(state.nearbyPois))
    updateSourceGeoJson(style, SRC_BREADCRUMB, buildBreadcrumbGeoJson(state.tripBreadcrumb))
    updateSourceGeoJson(style, SRC_MEASURE, buildMeasureGeoJson(state.measurePoints, state.measureClosedPolygon))
}

private fun updateSourceGeoJson(style: Style, sourceId: String, geoJson: String) {
    val source = style.getSourceAs<GeoJsonSource>(sourceId) ?: return
    source.setGeoJson(geoJson)
}

private fun buildVehicleGeoJson(
    point: GeoPoint,
    bearingDeg: Float,
    accuracyMeters: Float,
    iconName: String = IMG_USER_BLUE_ARROW,
): String {
    val props = JSONObject()
        .put("bearing", bearingDeg.toDouble())
        .put("accuracy", accuracyMeters.toDouble())
        .put("icon", iconName)
    val geom = JSONObject()
        .put("type", "Point")
        .put("coordinates", JSONArray().put(point.lng).put(point.lat))
    val feat = JSONObject()
        .put("type", "Feature")
        .put("properties", props)
        .put("geometry", geom)
    return JSONObject()
        .put("type", "FeatureCollection")
        .put("features", JSONArray().put(feat))
        .toString()
}

private fun buildSearchPinGeoJson(place: PlaceResult?): String {
    val features = JSONArray()
    if (place != null) {
        val geom = JSONObject()
            .put("type", "Point")
            .put("coordinates", JSONArray().put(place.point.lng).put(place.point.lat))
        features.put(
            JSONObject()
                .put("type", "Feature")
                .put("properties", JSONObject().put("name", place.name))
                .put("geometry", geom),
        )
    }
    return JSONObject().put("type", "FeatureCollection").put("features", features).toString()
}

private fun buildRoutesGeoJson(routes: List<NavigationRoute>, activeIndex: Int): String {
    val features = JSONArray()
    routes.forEachIndexed { idx, route ->
        if (route.geometry.size >= 2) {
            val coords = JSONArray()
            route.geometry.forEach { pt ->
                coords.put(JSONArray().put(pt.lng).put(pt.lat))
            }
            features.put(
                JSONObject()
                    .put("type", "Feature")
                    .put("properties", JSONObject().put("active", idx == activeIndex))
                    .put("geometry", JSONObject().put("type", "LineString").put("coordinates", coords)),
            )
        }
    }
    return JSONObject().put("type", "FeatureCollection").put("features", features).toString()
}

private fun buildPoisGeoJson(pois: List<NearbyPoi>): String {
    val features = JSONArray()
    pois.forEach { poi ->
        val props = JSONObject()
            .put("id", poi.id)
            .put("name", poi.name)
            .put("badge", poi.category.badge)
            .put("pinIcon", poi.category.pinType.pinImageId)
        val geom = JSONObject()
            .put("type", "Point")
            .put("coordinates", JSONArray().put(poi.point.lng).put(poi.point.lat))
        features.put(
            JSONObject()
                .put("type", "Feature")
                .put("properties", props)
                .put("geometry", geom),
        )
    }
    return JSONObject().put("type", "FeatureCollection").put("features", features).toString()
}

private fun buildBreadcrumbGeoJson(points: List<GeoPoint>): String {
    val features = JSONArray()
    if (points.size >= 2) {
        val coords = JSONArray()
        points.forEach { pt -> coords.put(JSONArray().put(pt.lng).put(pt.lat)) }
        features.put(
            JSONObject()
                .put("type", "Feature")
                .put("properties", JSONObject())
                .put("geometry", JSONObject().put("type", "LineString").put("coordinates", coords)),
        )
    }
    return JSONObject().put("type", "FeatureCollection").put("features", features).toString()
}

private fun buildMeasureGeoJson(points: List<GeoPoint>, closedPolygon: Boolean): String {
    val features = JSONArray()
    points.forEach { pt ->
        features.put(
            JSONObject()
                .put("type", "Feature")
                .put("properties", JSONObject())
                .put("geometry", JSONObject().put("type", "Point").put("coordinates", JSONArray().put(pt.lng).put(pt.lat))),
        )
    }
    if (points.size >= 2) {
        val lineCoords = JSONArray()
        points.forEach { pt -> lineCoords.put(JSONArray().put(pt.lng).put(pt.lat)) }
        if (closedPolygon && points.size >= 3) {
            lineCoords.put(JSONArray().put(points.first().lng).put(points.first().lat))
        }
        features.put(
            JSONObject()
                .put("type", "Feature")
                .put("properties", JSONObject())
                .put("geometry", JSONObject().put("type", "LineString").put("coordinates", lineCoords)),
        )
    }
    if (closedPolygon && points.size >= 3) {
        val ring = JSONArray()
        points.forEach { pt -> ring.put(JSONArray().put(pt.lng).put(pt.lat)) }
        ring.put(JSONArray().put(points.first().lng).put(points.first().lat))
        features.put(
            JSONObject()
                .put("type", "Feature")
                .put("properties", JSONObject())
                .put("geometry", JSONObject().put("type", "Polygon").put("coordinates", JSONArray().put(ring))),
        )
    }
    return JSONObject().put("type", "FeatureCollection").put("features", features).toString()
}

private fun createTeslaEvMarkerBitmap(): Bitmap {
    val size = 128
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    paint.shader = LinearGradient(
        64f, 6f, 64f, 44f,
        AndroidColor.argb(120, 56, 189, 248),
        AndroidColor.argb(0, 56, 189, 248),
        Shader.TileMode.CLAMP,
    )
    val cone = Path().apply {
        moveTo(46f, 36f)
        lineTo(30f, 6f)
        lineTo(98f, 6f)
        lineTo(82f, 36f)
        close()
    }
    canvas.drawPath(cone, paint)
    paint.shader = null

    paint.color = AndroidColor.argb(110, 15, 23, 42)
    canvas.drawRoundRect(RectF(40f, 30f, 88f, 108f), 18f, 18f, paint)

    paint.shader = LinearGradient(
        42f, 26f, 86f, 104f,
        AndroidColor.parseColor("#FFFFFF"),
        AndroidColor.parseColor("#CBD5E1"),
        Shader.TileMode.CLAMP,
    )
    canvas.drawRoundRect(RectF(42f, 26f, 86f, 104f), 16f, 16f, paint)
    paint.shader = null

    paint.color = AndroidColor.parseColor("#0F172A")
    canvas.drawRoundRect(RectF(47f, 44f, 81f, 88f), 10f, 10f, paint)

    paint.color = AndroidColor.parseColor("#38BDF8")
    canvas.drawRoundRect(RectF(47f, 27f, 81f, 32f), 3f, 3f, paint)

    paint.color = AndroidColor.parseColor("#F43F5E")
    canvas.drawRoundRect(RectF(47f, 99f, 81f, 103f), 2f, 2f, paint)

    return bmp
}

/**
 * 3D Sculpted Metallic Chrome Navigation Arrow with directional SE cast shadow, sunlit
 * bright-silver left facet, shaded steel-slate right facet, specular center crease, and
 * translucent electric-cyan forward vision aura.
 * Centered at (size/2, size/2) pointing straight UP (0° North) so MapLibre `iconRotate(bearing)`
 * smoothly pivots with the phone compass / GPS course.
 */
private fun createUserBluePuckArrowBitmap(): Bitmap {
    val size = 176
    val cx = size / 2f
    val cy = size / 2f
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    // 1. Translucent electric-cyan directional vision cone fanning forward
    paint.shader = RadialGradient(
        cx, cy - 6f, 76f,
        intArrayOf(
            AndroidColor.argb(135, 34, 211, 238),
            AndroidColor.argb(62, 6, 182, 212),
            AndroidColor.argb(0, 6, 182, 212),
        ),
        floatArrayOf(0f, 0.50f, 1f),
        Shader.TileMode.CLAMP,
    )
    val cone = Path().apply {
        moveTo(cx, cy + 4f)
        lineTo(cx - 46f, 12f)
        quadTo(cx, 0f, cx + 46f, 12f)
        close()
    }
    canvas.drawPath(cone, paint)
    paint.shader = null

    val tipY = 30f
    val tailY = 136f
    val notchY = 110f
    val wingHalfW = 42f

    val fullArrow = Path().apply {
        moveTo(cx, tipY)
        lineTo(cx + wingHalfW, tailY)
        lineTo(cx, notchY)
        lineTo(cx - wingHalfW, tailY)
        close()
    }
    val leftFacet = Path().apply {
        moveTo(cx, tipY)
        lineTo(cx, notchY)
        lineTo(cx - wingHalfW, tailY)
        close()
    }
    val rightFacet = Path().apply {
        moveTo(cx, tipY)
        lineTo(cx + wingHalfW, tailY)
        lineTo(cx, notchY)
        close()
    }

    // 2. Grounded directional SE cast shadow underneath the floating 3D chrome arrow
    canvas.save()
    canvas.translate(8f, 11f)
    paint.style = Paint.Style.FILL
    paint.color = AndroidColor.argb(96, 9, 17, 32)
    canvas.drawPath(fullArrow, paint)
    canvas.restore()

    // Soft contact shadow directly under base
    canvas.save()
    canvas.translate(3f, 5f)
    paint.color = AndroidColor.argb(115, 15, 23, 42)
    canvas.drawPath(fullArrow, paint)
    canvas.restore()

    // 3. Left sunlit metallic silver-chrome facet (NW light source)
    paint.style = Paint.Style.FILL
    paint.shader = LinearGradient(
        cx - wingHalfW, tipY, cx, tailY,
        intArrayOf(
            AndroidColor.parseColor("#FFFFFF"),
            AndroidColor.parseColor("#E6EFF9"),
            AndroidColor.parseColor("#CBD5E1"),
        ),
        floatArrayOf(0f, 0.55f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawPath(leftFacet, paint)

    // 4. Right shaded brushed-steel facet (SE shadow side)
    paint.shader = LinearGradient(
        cx, tipY, cx + wingHalfW, tailY,
        intArrayOf(
            AndroidColor.parseColor("#CBD5E1"),
            AndroidColor.parseColor("#94A3B8"),
            AndroidColor.parseColor("#475569"),
        ),
        floatArrayOf(0f, 0.48f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawPath(rightFacet, paint)
    paint.shader = null

    // 5. Crisp dark-slate metallic bevel rim around outer arrow silhouette
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2.6f
    paint.strokeJoin = Paint.Join.MITER
    paint.color = AndroidColor.parseColor("#334155")
    canvas.drawPath(fullArrow, paint)

    // 6. Specular bright-white central ridge crease + sunlit NW leading edge highlight
    paint.strokeWidth = 2.2f
    paint.color = AndroidColor.argb(235, 255, 255, 255)
    canvas.drawLine(cx, tipY + 3f, cx, notchY - 2f, paint)
    paint.strokeWidth = 1.8f
    paint.color = AndroidColor.argb(210, 224, 247, 255)
    canvas.drawLine(cx - 1f, tipY + 3f, cx - wingHalfW + 3f, tailY - 3f, paint)

    return bmp
}

/**
 * Upright, 3D-Sculpted Translucent Chrome/Glass Teardrop Location Pin with directional SE
 * grounded shadow, icy-cyan glass refraction core, brushed-silver metallic rim, and crisp
 * top-left specular sky reflection.
 * Anchored at ICON_ANCHOR_BOTTOM with VIEWPORT alignment so it never tilts sideways.
 */
private fun createRed3dPinBitmap(): Bitmap {
    val w = 120
    val h = 148
    val cx = w / 2f
    val headCy = 46f
    val headR = 34f
    val tipY = 136f

    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    // 1. Directional SE grounded cast shadow + soft contact shadow beneath the pin tip
    paint.shader = RadialGradient(
        cx + 9f, tipY + 1f, 28f,
        intArrayOf(
            AndroidColor.argb(115, 9, 18, 34),
            AndroidColor.argb(45, 9, 18, 34),
            AndroidColor.argb(0, 9, 18, 34),
        ),
        floatArrayOf(0f, 0.55f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawOval(RectF(cx - 16f, tipY - 5f, cx + 34f, tipY + 9f), paint)
    paint.shader = null

    // Subtle cyan light reflection pool beneath the translucent glass tip
    paint.shader = RadialGradient(
        cx, tipY, 16f,
        intArrayOf(
            AndroidColor.argb(95, 34, 211, 238),
            AndroidColor.argb(0, 34, 211, 238),
        ),
        floatArrayOf(0f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawOval(RectF(cx - 16f, tipY - 4f, cx + 16f, tipY + 5f), paint)
    paint.shader = null

    // 2. Smooth vertical 3D teardrop contour
    val pinPath = Path().apply {
        moveTo(cx, tipY)
        cubicTo(
            cx - 6f, tipY - 28f,
            cx - headR, headCy + 26f,
            cx - headR, headCy,
        )
        arcTo(
            RectF(cx - headR, headCy - headR, cx + headR, headCy + headR),
            180f,
            180f,
            false,
        )
        cubicTo(
            cx + headR, headCy + 26f,
            cx + 6f, tipY - 28f,
            cx, tipY,
        )
        close()
    }

    // Translucent brushed chrome + cool sky-cyan glass body
    paint.style = Paint.Style.FILL
    paint.shader = RadialGradient(
        cx - 12f, headCy - 16f, 76f,
        intArrayOf(
            AndroidColor.argb(242, 248, 252, 255),
            AndroidColor.argb(228, 186, 230, 253),
            AndroidColor.argb(215, 100, 145, 185),
            AndroidColor.argb(238, 45, 68, 96),
        ),
        floatArrayOf(0f, 0.28f, 0.65f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawPath(pinPath, paint)
    paint.shader = null

    // Metallic chrome outer bezel + dark steel contour for crisp contrast on all maps
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 4.2f
    paint.strokeJoin = Paint.Join.ROUND
    paint.shader = LinearGradient(
        cx - headR, headCy - headR, cx + headR, tipY,
        AndroidColor.parseColor("#FFFFFF"),
        AndroidColor.parseColor("#475569"),
        Shader.TileMode.CLAMP,
    )
    canvas.drawPath(pinPath, paint)
    paint.shader = null

    paint.strokeWidth = 1.4f
    paint.color = AndroidColor.parseColor("#1E293B")
    canvas.drawPath(pinPath, paint)

    // 3. Upper-left curved specular sky-glass reflection arc
    paint.style = Paint.Style.FILL
    paint.shader = LinearGradient(
        cx - 24f, headCy - 28f, cx + 2f, headCy - 6f,
        AndroidColor.argb(210, 255, 255, 255),
        AndroidColor.argb(0, 255, 255, 255),
        Shader.TileMode.CLAMP,
    )
    canvas.drawOval(RectF(cx - 25f, headCy - 28f, cx + 3f, headCy - 10f), paint)
    paint.shader = null

    // 4. Recessed glass-chrome inner ring + luminous cyan core
    paint.color = AndroidColor.argb(170, 30, 41, 59)
    canvas.drawCircle(cx, headCy + 1.5f, 16f, paint)

    paint.shader = LinearGradient(
        cx, headCy - 14f, cx, headCy + 14f,
        AndroidColor.parseColor("#FFFFFF"),
        AndroidColor.parseColor("#CBD5E1"),
        Shader.TileMode.CLAMP,
    )
    canvas.drawCircle(cx, headCy, 14f, paint)
    paint.shader = null

    paint.shader = RadialGradient(
        cx - 2f, headCy - 2f, 9f,
        intArrayOf(
            AndroidColor.parseColor("#67E8F9"),
            AndroidColor.parseColor("#0284C7"),
        ),
        floatArrayOf(0f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawCircle(cx, headCy, 7.5f, paint)
    paint.shader = null

    return bmp
}
