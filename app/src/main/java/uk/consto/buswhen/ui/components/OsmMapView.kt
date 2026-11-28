package uk.consto.buswhen.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RotateDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import uk.consto.buswhen.AppConstants
import uk.consto.buswhen.BrandColors
import uk.consto.buswhen.R
import uk.consto.buswhen.data.local.AppColorTheme
import uk.consto.buswhen.data.model.BusOnMap
import uk.consto.buswhen.data.model.MapPoint
import uk.consto.buswhen.data.model.StopPointEntity
import uk.consto.buswhen.ui.util.LineColors
import uk.consto.buswhen.ui.util.UserLocation
import kotlin.math.abs

private const val BOUNDS_REPORT_MIN_MS = 200L
private const val BOUNDS_MOVE_FRACTION = 0.2
private const val ZOOM_TICK_MIN_MS = 100L

private class BoundsReportState {
    var lastAt = 0L
    var south = Double.NaN
    var north = Double.NaN
    var west = Double.NaN
    var east = Double.NaN
}

private class MapCallbacks {
    var onBoundsChanged: ((Double, Double, Double, Double) -> Unit)? = null
    var onStopClick: ((String) -> Unit)? = null
    var onClusterClick: ((List<StopPointEntity>) -> Unit)? = null
    var onBusClick: ((BusOnMap) -> Unit)? = null
    var onUserPan: ((GeoPoint, Double) -> Unit)? = null
    var onCameraChanged: ((GeoPoint, Double) -> Unit)? = null
}

/** Overlays to draw on the map. */
data class MapData(
    val stops: List<StopPointEntity> = emptyList(),
    val favouriteCodes: Set<String> = emptySet(),
    val buses: List<BusOnMap> = emptyList(),
    val routeGeometry: List<List<MapPoint>> = emptyList(),
    val routeColor: Int? = null,
    val selectedStopCode: String? = null,
)

/** Initial camera state and rendering options. */
data class MapViewOptions(
    val alwaysFullStopIcons: Boolean = false,
    val clusteringEnabled: Boolean = true,
    val appColorTheme: AppColorTheme = AppColorTheme.BLUE,
    val userLocation: UserLocation? = null,
    val center: GeoPoint = GeoPoint(AppConstants.DEFAULT_LAT, AppConstants.DEFAULT_LON),
    val zoom: Double = AppConstants.DEFAULT_ZOOM,
    val recenterToken: Int = 0,
    val followUser: Boolean = false,
)

/** Callbacks for map interactions. */
data class MapInteractionCallbacks(
    val onBoundsChanged: (Double, Double, Double, Double) -> Unit = { _, _, _, _ -> },
    val onStopClick: (String) -> Unit = {},
    val onClusterClick: (List<StopPointEntity>) -> Unit = {},
    val onBusClick: (BusOnMap) -> Unit = {},
    val onUserPan: (GeoPoint, Double) -> Unit = { _, _ -> },
    val onCameraChanged: (GeoPoint, Double) -> Unit = { _, _ -> },
)

/** Reusable map; overlays rebuild only when inputs change, so panning stays cheap. */
@Composable
fun OsmMapView(
    modifier: Modifier = Modifier,
    data: MapData = MapData(),
    options: MapViewOptions = MapViewOptions(),
    callbacksConfig: MapInteractionCallbacks = MapInteractionCallbacks(),
) {
    val stops = data.stops
    val favouriteCodes = data.favouriteCodes
    val buses = data.buses
    val routeGeometry = data.routeGeometry
    val routeColor = data.routeColor
    val selectedStopCode = data.selectedStopCode
    val alwaysFullStopIcons = options.alwaysFullStopIcons
    val clusteringEnabled = options.clusteringEnabled
    val appColorTheme = options.appColorTheme
    val userLocation = options.userLocation
    val center = options.center
    val zoom = options.zoom
    val recenterToken = options.recenterToken
    val followUser = options.followUser
    val onBoundsChanged = callbacksConfig.onBoundsChanged
    val onStopClick = callbacksConfig.onStopClick
    val onClusterClick = callbacksConfig.onClusterClick
    val onBusClick = callbacksConfig.onBusClick
    val onUserPan = callbacksConfig.onUserPan
    val onCameraChanged = callbacksConfig.onCameraChanged
    val currentBounds by rememberUpdatedState(onBoundsChanged)
    val currentStopClick by rememberUpdatedState(onStopClick)
    val currentClusterClick by rememberUpdatedState(onClusterClick)
    val currentBusClick by rememberUpdatedState(onBusClick)
    val currentUserPan by rememberUpdatedState(onUserPan)
    val currentCameraChanged by rememberUpdatedState(onCameraChanged)
    val callbacks = remember { MapCallbacks() }
    callbacks.onBoundsChanged = currentBounds
    callbacks.onStopClick = currentStopClick
    callbacks.onClusterClick = currentClusterClick
    callbacks.onBusClick = currentBusClick
    callbacks.onUserPan = currentUserPan
    callbacks.onCameraChanged = currentCameraChanged

    val mapViewState = remember { mutableStateOf<MapView?>(null) }
    // Start equal to the token so the factory's initial centre/zoom is not overridden.
    val lastRecenter = remember { mutableStateOf(recenterToken) }
    val lastFollowedLocation = remember { mutableStateOf<UserLocation?>(null) }
    val lastAppliedCenter = remember { mutableStateOf<GeoPoint?>(null) }
    val ignoreFollowUntil = remember { mutableLongStateOf(0L) }
    // Camera movement (pan/zoom) must re-run the AndroidView update block so marker
    // clustering is recalculated. Main map gets this via ViewModel state; detail map
    // has no such observer, so trigger it locally.
    val cameraTick = remember { mutableIntStateOf(0) }
    val boundsReport = remember { BoundsReportState() }
    val lastZoomTickAt = remember { mutableLongStateOf(0L) }

    // Subscribe this composable to camera events.
    val cameraTickValue = cameraTick.intValue

    AndroidView(
        // osmdroid draws a margin of tiles beyond the view bounds while panning.
        // Without clipping, those tile chunks render over Compose content above the map.
        modifier = modifier.clipToBounds(),
        factory = { context: Context ->
            MapView(context).apply {
                clipChildren = true
                clipToPadding = true
                setMultiTouchControls(true)
                setMinZoomLevel(AppConstants.MIN_MAP_ZOOM)
                setMaxZoomLevel(AppConstants.MAX_MAP_ZOOM)
                // Horizontal wrapping is fine, but repeating tiles past the poles
                // is not. Stop panning at the tile source's latitude edge so you
                // still see the Arctic/Antarctic without scrolling off the map.
                setVerticalMapRepetitionEnabled(false)
                setScrollableAreaLimitLatitude(
                    MapView.getTileSystem().maxLatitude,
                    MapView.getTileSystem().minLatitude,
                    0,
                )
                zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                setOnTouchListener { _, event ->
                    // A physical touch means the user has taken control of the camera.
                    if (event.action == MotionEvent.ACTION_DOWN) {
                        val c = mapCenter
                        callbacks.onUserPan?.invoke(
                            GeoPoint(c.latitude, c.longitude),
                            zoomLevelDouble,
                        )
                    }
                    false
                }
                controller.setZoom(
                    zoom.coerceIn(AppConstants.MIN_MAP_ZOOM, AppConstants.MAX_MAP_ZOOM),
                )
                controller.setCenter(center)
                addMapListener(
                    object : MapListener {
                        override fun onScroll(event: ScrollEvent?): Boolean {
                            // Panning moves every marker by the same screen offset, so the
                            // clustering result is unchanged. Rebuilding markers here was
                            // the cause of lag during gesture-driven panning.
                            reportBounds(this@apply, callbacks, boundsReport)
                            return false
                        }

                        override fun onZoom(event: ZoomEvent?): Boolean {
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastZoomTickAt.longValue >= ZOOM_TICK_MIN_MS) {
                                lastZoomTickAt.longValue = now
                                cameraTick.intValue++
                            }
                            reportBounds(this@apply, callbacks, boundsReport)
                            return false
                        }
                    },
                )
                mapViewState.value = this
                // The first render can happen before layout, in which case clustering
                // skips projection and leaves every stop unclustered. Re-render once
                // laid out so the initial board is correct without any user gestures.
                post {
                    reportBounds(this, callbacks, boundsReport, force = true)
                    cameraTick.intValue++
                }
            }
        },
        update = { mapView ->
            when {
                lastRecenter.value != recenterToken -> {
                    lastRecenter.value = recenterToken
                    val target = userLocation?.let { GeoPoint(it.latitude, it.longitude) } ?: center
                    lastAppliedCenter.value = target
                    // One combined animation avoids two controllers fighting each other.
                    mapView.controller.animateTo(target, AppConstants.LOCATION_ZOOM, AppConstants.MAP_ANIMATION_MS)
                    // Animation events can finish inside the bounds throttle window, so
                    // report once at the end to load stops and cluster around the new centre.
                    mapView.postDelayed({
                        reportBounds(mapView, callbacks, boundsReport, force = true)
                        cameraTick.intValue++
                    }, AppConstants.MAP_ANIMATION_MS.toLong())
                    // Follow mode must not call setCenter while the animation is running.
                    ignoreFollowUntil.longValue = SystemClock.elapsedRealtime() + AppConstants.FOLLOW_SUPPRESS_MS
                }
                followUser -> {
                    if (SystemClock.elapsedRealtime() >= ignoreFollowUntil.longValue) {
                        val fix = userLocation
                        if (fix != null && lastFollowedLocation.value != fix) {
                            lastFollowedLocation.value = fix
                            val target = GeoPoint(fix.latitude, fix.longitude)
                            lastAppliedCenter.value = target
                            mapView.controller.setCenter(target)
                            reportBounds(mapView, callbacks, boundsReport, force = true)
                            cameraTick.intValue++
                        }
                    }
                }
                else -> {
                    lastFollowedLocation.value = null
                    // Only recentre when the caller explicitly changes the requested centre
                    // (e.g. the stop loads or the user picks a search result).
                    if (lastAppliedCenter.value != center) {
                        lastAppliedCenter.value = center
                        mapView.controller.setCenter(center)
                        reportBounds(mapView, callbacks, boundsReport, force = true)
                        cameraTick.intValue++
                    }
                }
            }
            val clusterDistancePx =
                (
                    AppConstants.CLUSTER_DISTANCE_DP * mapView.context.resources.displayMetrics.density
                ).toInt()
            renderMarkers(
                mapView,
                RenderInputs(
                    stops = stops,
                    favourites = favouriteCodes,
                    buses = buses,
                    routeGeometry = routeGeometry,
                    routeColor = routeColor,
                    selectedStopCode = selectedStopCode,
                    theme = appColorTheme,
                    zoomLevel = (mapView.zoomLevelDouble * 2).toInt(),
                    clusterThresholdPx = clusterDistancePx,
                    alwaysFullStopIcons = alwaysFullStopIcons,
                    clusteringEnabled = clusteringEnabled,
                    cameraTick = cameraTickValue,
                ),
                callbacks,
            )
            renderUserLocation(mapView, userLocation)
        },
    )

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer =
            object : DefaultLifecycleObserver {
                override fun onResume(owner: LifecycleOwner) {
                    mapViewState.value?.onResume()
                }

                override fun onPause(owner: LifecycleOwner) {
                    mapViewState.value?.onPause()
                }
            }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

/** Reports the viewport only after a meaningful move, avoiding a DB query per frame. */
private fun reportBounds(
    mapView: MapView,
    callbacks: MapCallbacks,
    state: BoundsReportState,
    force: Boolean = false,
) {
    val box = mapView.boundingBox ?: return
    val now = SystemClock.elapsedRealtime()
    val latSpan = (box.latNorth - box.latSouth).coerceAtLeast(1e-6)
    val lonSpan = (box.lonEast - box.lonWest).coerceAtLeast(1e-6)
    val moved =
        state.south.isNaN() ||
            abs(box.latSouth - state.south) > latSpan * BOUNDS_MOVE_FRACTION ||
            abs(box.latNorth - state.north) > latSpan * BOUNDS_MOVE_FRACTION ||
            abs(box.lonWest - state.west) > lonSpan * BOUNDS_MOVE_FRACTION ||
            abs(box.lonEast - state.east) > lonSpan * BOUNDS_MOVE_FRACTION
    if (!force && (!moved || now - state.lastAt < BOUNDS_REPORT_MIN_MS)) return
    state.lastAt = now
    state.south = box.latSouth
    state.north = box.latNorth
    state.west = box.lonWest
    state.east = box.lonEast
    callbacks.onBoundsChanged?.invoke(box.latSouth, box.latNorth, box.lonWest, box.lonEast)
    val c = mapView.mapCenter
    callbacks.onCameraChanged?.invoke(GeoPoint(c.latitude, c.longitude), mapView.zoomLevelDouble)
}

private data class ProjectedStop(val stop: StopPointEntity, val x: Double, val y: Double)

/** Keeps running sums so the centre is O(1) instead of recomputing an average per stop. */
private class ProjectedCluster(first: ProjectedStop) {
    val items = mutableListOf(first)
    private var sumX = first.x
    private var sumY = first.y

    val centreX get() = sumX / items.size
    val centreY get() = sumY / items.size

    fun add(stop: ProjectedStop) {
        items.add(stop)
        sumX += stop.x
        sumY += stop.y
    }
}

/** Groups stops by screen-space proximity so overlapping markers become clusters. */
private fun clusterStops(
    mapView: MapView,
    stops: List<StopPointEntity>,
    thresholdPx: Int,
): List<List<StopPointEntity>> {
    if (!mapView.isLayoutOccurred || mapView.height < 48) return stops.map { listOf(it) }
    val projected =
        stops.map { stop ->
            val point = Point()
            mapView.projection.toPixels(GeoPoint(stop.latitude, stop.longitude), point)
            ProjectedStop(stop, point.x.toDouble(), point.y.toDouble())
        }
    val thresholdSq = thresholdPx.toDouble() * thresholdPx
    val clusters = mutableListOf<ProjectedCluster>()
    projected.forEach { item ->
        val target =
            clusters.firstOrNull { cluster ->
                val dx = item.x - cluster.centreX
                val dy = item.y - cluster.centreY
                dx * dx + dy * dy < thresholdSq
            }
        if (target != null) target.add(item) else clusters.add(ProjectedCluster(item))
    }
    return clusters.map { cluster -> cluster.items.map { it.stop } }
}

private val clusterIconCache = mutableMapOf<Triple<Int, Boolean, Float>, BitmapDrawable>()

/** Draws a numbered circle; gold when the cluster contains a favourite stop. */
private fun clusterIcon(
    context: Context,
    count: Int,
    hasFavourite: Boolean,
): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val key = Triple(count, hasFavourite, density)
    clusterIconCache[key]?.let { return it }
    val size = (46 * density).toInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val radius = size / 2f - 2 * density
    paint.color =
        if (hasFavourite) {
            android.graphics.Color.parseColor("#F9A825")
        } else {
            BrandColors.PRIMARY.toInt()
        }
    canvas.drawCircle(size / 2f, size / 2f, radius, paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2 * density
    paint.color = android.graphics.Color.WHITE
    canvas.drawCircle(size / 2f, size / 2f, radius, paint)
    paint.style = Paint.Style.FILL
    paint.color = android.graphics.Color.WHITE
    paint.textAlign = Paint.Align.CENTER
    paint.textSize = 17 * density
    val text = count.toString()
    val metrics = paint.fontMetrics
    canvas.drawText(text, size / 2f, size / 2f - (metrics.ascent + metrics.descent) / 2f, paint)
    return BitmapDrawable(context.resources, bitmap).also { clusterIconCache[key] = it }
}

private val userMarkerByMap = java.util.WeakHashMap<MapView, Marker>()
private val lastUserLocationByMap = java.util.WeakHashMap<MapView, UserLocation?>()

/** Keeps a single rotating "my location" pin up to date without touching stop markers. */
private fun renderUserLocation(
    mapView: MapView,
    location: UserLocation?,
) {
    if (lastUserLocationByMap[mapView] == location) return
    lastUserLocationByMap[mapView] = location

    userMarkerByMap[mapView]?.let { mapView.overlays.remove(it) }
    if (location == null) {
        userMarkerByMap.remove(mapView)
        mapView.invalidate()
        return
    }
    val marker =
        Marker(mapView).apply {
            position = GeoPoint(location.latitude, location.longitude)
            title = null
            infoWindow = null
            setPanToView(false)
            // Let taps pass through to any stop marker underneath this pin.
            setOnMarkerClickListener { _, _ -> false }
            icon = ContextCompat.getDrawable(mapView.context, R.drawable.ic_my_location)
            rotation = location.heading
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        }
    mapView.overlays.add(marker)
    userMarkerByMap[mapView] = marker
    mapView.invalidate()
}

/** Markers we added ourselves, so we never touch osmdroid's internal tile overlay. */
private val markersByMap = java.util.WeakHashMap<MapView, MutableList<Marker>>()
private val routeLinesByMap = java.util.WeakHashMap<MapView, List<Polyline>>()

/** Last rendered inputs, to avoid invalidating the map on unrelated recompositions. */
private data class RenderInputs(
    val stops: List<StopPointEntity>,
    val favourites: Set<String>,
    val buses: List<BusOnMap>,
    val routeGeometry: List<List<MapPoint>>,
    val routeColor: Int?,
    val selectedStopCode: String?,
    val theme: AppColorTheme,
    val zoomLevel: Int,
    val clusterThresholdPx: Int,
    val alwaysFullStopIcons: Boolean,
    val clusteringEnabled: Boolean,
    val cameraTick: Int,
)

private val inputsByMap = java.util.WeakHashMap<MapView, RenderInputs>()

private fun renderMarkers(
    mapView: MapView,
    inputs: RenderInputs,
    callbacks: MapCallbacks,
) {
    if (inputsByMap[mapView] == inputs) return
    inputsByMap[mapView] = inputs
    MarkerRenderer(mapView, inputs, callbacks).render()
}

/** Builds and installs all custom overlays for one render pass. */
private class MarkerRenderer(
    private val mapView: MapView,
    private val inputs: RenderInputs,
    private val callbacks: MapCallbacks,
) {
    private val overlays get() = mapView.overlays
    private val added = mutableListOf<Marker>()

    fun render() {
        overlays.removeAll(markersByMap[mapView].orEmpty())
        // Route lines are added first so buses and stop markers draw above them.
        addRouteLines()
        val zoomedOut =
            !inputs.alwaysFullStopIcons && mapView.zoomLevelDouble < AppConstants.SIMPLE_STOP_ZOOM
        val clusters =
            if (inputs.clusteringEnabled) {
                clusterStops(mapView, inputs.stops, inputs.clusterThresholdPx)
            } else {
                inputs.stops.map { listOf(it) }
            }
        clusters.forEach { cluster ->
            val marker =
                if (cluster.size == 1) {
                    singleStopMarker(cluster.first(), zoomedOut)
                } else {
                    clusterMarker(cluster)
                }
            overlays.add(marker)
            added.add(marker)
        }
        addBusMarkers()
        markersByMap[mapView] = added
        mapView.invalidate()
    }

    private fun singleStopMarker(
        stop: StopPointEntity,
        zoomedOut: Boolean,
    ): Marker {
        val isFavourite = stop.atcoCode in inputs.favourites
        val isSelected = stop.atcoCode == inputs.selectedStopCode
        return Marker(mapView).apply {
            position = GeoPoint(stop.latitude, stop.longitude)
            if (isSelected) {
                // The current stop is the only stop marker that shows its code.
                title = stop.atcoCode
                snippet = stop.commonName
            } else {
                title = stop.commonName
                snippet = listOfNotNull(stop.street, stop.indicator).joinToString(" · ")
                infoWindow = null
            }
            val useDot = zoomedOut && !isFavourite
            icon =
                ContextCompat.getDrawable(
                    mapView.context,
                    when {
                        isFavourite -> R.drawable.ic_bus_stop_favourite
                        useDot -> R.drawable.ic_stop_dot
                        else -> R.drawable.ic_bus_stop
                    },
                )
            if (useDot) {
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            } else {
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            }
            if (!isSelected) {
                setOnMarkerClickListener { _, _ ->
                    callbacks.onStopClick?.invoke(stop.atcoCode)
                    true
                }
            }
        }
    }

    private fun clusterMarker(cluster: List<StopPointEntity>): Marker {
        val hasFavourite = cluster.any { it.atcoCode in inputs.favourites }
        val lat = cluster.map { it.latitude }.average()
        val lon = cluster.map { it.longitude }.average()
        return Marker(mapView).apply {
            position = GeoPoint(lat, lon)
            title = "${cluster.size} stop${if (cluster.size == 1) "" else "s"} in this area"
            infoWindow = null
            icon = clusterIcon(mapView.context, cluster.size, hasFavourite)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            setOnMarkerClickListener { _, _ ->
                callbacks.onClusterClick?.invoke(cluster)
                true
            }
        }
    }

    private fun addBusMarkers() {
        inputs.buses.forEach { bus ->
            val marker =
                Marker(mapView).apply {
                    position = GeoPoint(bus.latitude, bus.longitude)
                    // The vehicle code appears only in this tooltip.
                    title = bus.vehicleId.ifBlank { "Bus" }
                    snippet = "Line ${bus.lineName}"
                    icon = busIcon(bus)
                    // Bus body ends around 29/44 of the icon height, so anchor there.
                    setAnchor(Marker.ANCHOR_CENTER, 29f / 44f)
                    setOnMarkerClickListener { _, _ ->
                        callbacks.onBusClick?.invoke(bus)
                        showInfoWindow()
                        true
                    }
                }
            overlays.add(marker)
            added.add(marker)
        }
    }

    private fun busIcon(bus: BusOnMap): Drawable? {
        val lineColor = LineColors.argb(bus.lineName, inputs.theme)
        val busBody =
            ContextCompat.getDrawable(mapView.context, R.drawable.ic_bus)?.mutate()?.let {
                DrawableCompat.wrap(it).apply { DrawableCompat.setTint(this, lineColor) }
            }
        val busDetails = ContextCompat.getDrawable(mapView.context, R.drawable.ic_bus_details)?.mutate()
        val layers =
            mutableListOf<Drawable>().apply {
                busBody?.let(::add)
                busDetails?.let(::add)
            }
        var outerArrowIndex = -1
        var innerArrowIndex = -1
        bus.headingDegrees?.let { heading ->
            // Same bounds and rotation for both layers keeps the border concentric.
            arrowDrawable(R.drawable.ic_arrow_inner, lineColor, heading)?.let {
                innerArrowIndex = layers.size
                layers.add(it)
            }
            arrowDrawable(R.drawable.ic_arrow_outline, lineColor, heading)?.let {
                outerArrowIndex = layers.size
                layers.add(it)
            }
        }
        if (layers.isEmpty()) return null
        val density = mapView.context.resources.displayMetrics.density
        return LayerDrawable(layers.toTypedArray()).apply {
            setLayerSize(0, (36 * density).toInt(), (44 * density).toInt())
            if (layers.size > 1) {
                setLayerSize(1, (36 * density).toInt(), (44 * density).toInt())
            }
            val arrowSize = (14 * density).toInt()
            if (innerArrowIndex >= 0) {
                setLayerSize(innerArrowIndex, arrowSize, arrowSize)
                setLayerGravity(innerArrowIndex, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            }
            if (outerArrowIndex >= 0) {
                setLayerSize(outerArrowIndex, arrowSize, arrowSize)
                setLayerGravity(outerArrowIndex, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            }
        }
    }

    private fun arrowDrawable(
        resId: Int,
        lineColor: Int,
        heading: Float,
    ): Drawable? =
        ContextCompat.getDrawable(mapView.context, resId)?.mutate()?.let { base ->
            val drawable =
                if (resId == R.drawable.ic_arrow_outline) {
                    DrawableCompat.wrap(base).apply { DrawableCompat.setTint(this, lineColor) }
                } else {
                    base
                }
            RotateDrawable().apply {
                this.drawable = drawable
                level = ((heading / 360f) * 10_000).toInt()
            }
        }

    private fun addRouteLines() {
        overlays.removeAll(routeLinesByMap[mapView].orEmpty())
        val lines =
            inputs.routeGeometry.filter { it.size > 1 }.map { segment ->
                Polyline(mapView).apply {
                    outlinePaint.color =
                        inputs.routeColor ?: BrandColors.PRIMARY.toInt()
                    outlinePaint.strokeWidth = 5f
                    setPoints(segment.map { GeoPoint(it.latitude, it.longitude) })
                    // Tapping the line should not open an empty info window.
                    infoWindow = null
                    setOnClickListener { _, _, _ -> true }
                }
            }
        overlays.addAll(lines)
        routeLinesByMap[mapView] = lines
    }
}
