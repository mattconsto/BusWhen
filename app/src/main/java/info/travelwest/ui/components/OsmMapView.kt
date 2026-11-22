package info.travelwest.ui.components

import android.content.Context
import android.os.SystemClock
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RotateDrawable
import android.view.Gravity
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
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
import info.travelwest.AppConstants
import info.travelwest.R
import info.travelwest.data.local.AppColorTheme
import info.travelwest.data.model.BusOnMap
import info.travelwest.data.model.StopPointEntity
import info.travelwest.ui.util.LineColors
import info.travelwest.ui.util.UserLocation
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

private class MapCallbacks {
    var onBoundsChanged: ((Double, Double, Double, Double) -> Unit)? = null
    var onStopClick: ((String) -> Unit)? = null
    var onUserPan: ((GeoPoint, Double) -> Unit)? = null
    var onCameraChanged: ((GeoPoint, Double) -> Unit)? = null
}

/**
 * Reusable osmdroid map. Stops, favourites and live buses are rendered as markers.
 * The map is fully pannable/zoomable; bounds changes are reported so the caller can
 * query only the stops currently visible.
 */
@Composable
fun OsmMapView(
    modifier: Modifier = Modifier,
    stops: List<StopPointEntity> = emptyList(),
    favouriteCodes: Set<String> = emptySet(),
    buses: List<BusOnMap> = emptyList(),
    appColorTheme: AppColorTheme = AppColorTheme.TRAVELWEST,
    userLocation: UserLocation? = null,
    center: GeoPoint = GeoPoint(AppConstants.DEFAULT_LAT, AppConstants.DEFAULT_LON),
    zoom: Double = AppConstants.DEFAULT_ZOOM,
    recenterToken: Int = 0,
    followUser: Boolean = false,
    onBoundsChanged: (Double, Double, Double, Double) -> Unit = { _, _, _, _ -> },
    onStopClick: (String) -> Unit = {},
    onUserPan: (GeoPoint, Double) -> Unit = { _, _ -> },
    onCameraChanged: (GeoPoint, Double) -> Unit = { _, _ -> },
) {
    val currentBounds by rememberUpdatedState(onBoundsChanged)
    val currentStopClick by rememberUpdatedState(onStopClick)
    val currentUserPan by rememberUpdatedState(onUserPan)
    val currentCameraChanged by rememberUpdatedState(onCameraChanged)
    val callbacks = remember { MapCallbacks() }
    callbacks.onBoundsChanged = currentBounds
    callbacks.onStopClick = currentStopClick
    callbacks.onUserPan = currentUserPan
    callbacks.onCameraChanged = currentCameraChanged

    val mapViewState = remember { mutableStateOf<MapView?>(null) }
    // Start equal to the token so the factory's initial centre/zoom is not overridden.
    val lastRecenter = remember { mutableStateOf(recenterToken) }
    val lastFollowedLocation = remember { mutableStateOf<UserLocation?>(null) }
    val lastAppliedCenter = remember { mutableStateOf<GeoPoint?>(null) }
    val ignoreFollowUntil = remember { mutableLongStateOf(0L) }

    AndroidView(
        // osmdroid draws a margin of tiles beyond the view bounds while panning.
        // Without clipping, those tile chunks render over Compose content above the map.
        modifier = modifier.clipToBounds(),
        factory = { context: Context ->
            MapView(context).apply {
                clipChildren = true
                clipToPadding = true
                setMultiTouchControls(true)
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
                controller.setZoom(zoom)
                controller.setCenter(center)
                addMapListener(object : MapListener {
                    override fun onScroll(event: ScrollEvent?): Boolean {
                        reportBounds(this@apply, callbacks)
                        return false
                    }
                    override fun onZoom(event: ZoomEvent?): Boolean {
                        reportBounds(this@apply, callbacks)
                        return false
                    }
                })
                mapViewState.value = this
                // Report the initial viewport once laid out.
                post { reportBounds(this, callbacks) }
            }
        },
        update = { mapView ->
            when {
                lastRecenter.value != recenterToken -> {
                    lastRecenter.value = recenterToken
                    val target = userLocation?.let { GeoPoint(it.latitude, it.longitude) } ?: center
                    lastAppliedCenter.value = target
                    // One combined animation avoids two controllers fighting each other.
                    mapView.controller.animateTo(target, LOCATION_ZOOM, 700L)
                    // Follow mode must not call setCenter while the animation is running.
                    ignoreFollowUntil.longValue = SystemClock.elapsedRealtime() + 800L
                }
                followUser -> {
                    if (SystemClock.elapsedRealtime() >= ignoreFollowUntil.longValue) {
                        val fix = userLocation
                        if (fix != null && lastFollowedLocation.value != fix) {
                            lastFollowedLocation.value = fix
                            val target = GeoPoint(fix.latitude, fix.longitude)
                            lastAppliedCenter.value = target
                            mapView.controller.setCenter(target)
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
                    }
                }
            }
            renderMarkers(mapView, stops, favouriteCodes, buses, appColorTheme, callbacks)
            renderUserLocation(mapView, userLocation)
        },
    )

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) { mapViewState.value?.onResume() }
            override fun onPause(owner: LifecycleOwner) { mapViewState.value?.onPause() }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

private fun reportBounds(mapView: MapView, callbacks: MapCallbacks) {
    val box = mapView.boundingBox ?: return
    callbacks.onBoundsChanged?.invoke(box.latSouth, box.latNorth, box.lonWest, box.lonEast)
    val c = mapView.mapCenter
    callbacks.onCameraChanged?.invoke(GeoPoint(c.latitude, c.longitude), mapView.zoomLevelDouble)
}

private const val LOCATION_ZOOM = 17.5

/** Non-favourite stops become dots once the map is zoomed in beyond this level. */
private const val SIMPLE_STOP_ZOOM = 15.0

private val userMarkerByMap = java.util.WeakHashMap<MapView, Marker>()
private val lastUserLocationByMap = java.util.WeakHashMap<MapView, UserLocation?>()

/** Keeps a single rotating "my location" pin up to date without touching stop markers. */
private fun renderUserLocation(mapView: MapView, location: UserLocation?) {
    if (lastUserLocationByMap[mapView] == location) return
    lastUserLocationByMap[mapView] = location

    userMarkerByMap[mapView]?.let { mapView.overlays.remove(it) }
    if (location == null) {
        userMarkerByMap.remove(mapView)
        mapView.invalidate()
        return
    }
    val marker = Marker(mapView).apply {
        position = GeoPoint(location.latitude, location.longitude)
        title = null
        infoWindow = null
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

/** Last rendered inputs, to avoid invalidating the map on unrelated recompositions. */
private data class RenderInputs(
    val stops: List<StopPointEntity>,
    val favourites: Set<String>,
    val buses: List<BusOnMap>,
    val theme: AppColorTheme,
    val zoomLevel: Int,
)
private val inputsByMap = java.util.WeakHashMap<MapView, RenderInputs>()

private fun renderMarkers(
    mapView: MapView,
    stops: List<StopPointEntity>,
    favouriteCodes: Set<String>,
    buses: List<BusOnMap>,
    appColorTheme: AppColorTheme,
    callbacks: MapCallbacks,
) {
    val inputs = RenderInputs(stops, favouriteCodes, buses, appColorTheme, mapView.zoomLevelDouble.toInt())
    if (inputsByMap[mapView] == inputs) return
    inputsByMap[mapView] = inputs

    val overlays = mapView.overlays
    markersByMap[mapView]?.let { overlays.removeAll(it) }
    val added = mutableListOf<Marker>()

    val zoomedOut = mapView.zoomLevelDouble < SIMPLE_STOP_ZOOM
    stops.forEach { stop ->
        val isFavourite = stop.atcoCode in favouriteCodes
        val marker = Marker(mapView).apply {
            position = GeoPoint(stop.latitude, stop.longitude)
            title = stop.commonName
            snippet = listOfNotNull(stop.street, stop.indicator, stop.atcoCode).joinToString(" · ")
            val useDot = zoomedOut && !isFavourite
            icon = ContextCompat.getDrawable(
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
            setOnMarkerClickListener { _, _ ->
                callbacks.onStopClick?.invoke(stop.atcoCode)
                true
            }
        }
        overlays.add(marker)
        added.add(marker)
    }

    buses.forEach { bus ->
        val busBody = ContextCompat.getDrawable(mapView.context, R.drawable.ic_bus)?.mutate()?.let {
            DrawableCompat.wrap(it).apply {
                DrawableCompat.setTint(this, LineColors.argb(bus.lineName, appColorTheme))
            }
        }
        val busDetails = ContextCompat.getDrawable(mapView.context, R.drawable.ic_bus_details)?.mutate()
        val lineColor = LineColors.argb(bus.lineName, appColorTheme)
        val layers = mutableListOf<android.graphics.drawable.Drawable>().apply {
            busBody?.let(::add)
            busDetails?.let(::add)
        }
        var outerArrowIndex = -1
        var innerArrowIndex = -1
        bus.headingDegrees?.let { heading ->
            val level = ((heading / 360f) * 10_000).toInt()
            fun arrow(resId: Int, tint: Boolean): Drawable? =
                ContextCompat.getDrawable(mapView.context, resId)?.mutate()?.let { base ->
                    val drawable = if (tint) DrawableCompat.wrap(base).apply {
                        DrawableCompat.setTint(this, lineColor)
                    } else base
                    RotateDrawable().apply {
                        this.drawable = drawable
                        this.level = level
                    }
                }
            arrow(R.drawable.ic_arrow_outer, tint = true)?.let {
                outerArrowIndex = layers.size
                layers.add(it)
            }
            arrow(R.drawable.ic_arrow_inner, tint = false)?.let {
                innerArrowIndex = layers.size
                layers.add(it)
            }
        }
        val density = mapView.context.resources.displayMetrics.density
        val busIcon = if (layers.isEmpty()) null else LayerDrawable(layers.toTypedArray()).apply {
            setLayerSize(0, (36 * density).toInt(), (44 * density).toInt())
            if (layers.size > 1) {
                setLayerSize(1, (36 * density).toInt(), (44 * density).toInt())
            }
            if (outerArrowIndex >= 0) {
                val outer = (14 * density).toInt()
                setLayerSize(outerArrowIndex, outer, outer)
                setLayerGravity(outerArrowIndex, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            }
            if (innerArrowIndex >= 0) {
                val inner = (10 * density).toInt()
                setLayerSize(innerArrowIndex, inner, inner)
                setLayerGravity(innerArrowIndex, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            }
        }
        val marker = Marker(mapView).apply {
            position = GeoPoint(bus.latitude, bus.longitude)
            title = "Bus ${bus.vehicleId} (${bus.lineName})"
            icon = busIcon
            // Bus body ends around 29/44 of the icon height, so anchor there.
            setAnchor(Marker.ANCHOR_CENTER, 29f / 44f)
        }
        overlays.add(marker)
        added.add(marker)
    }

    markersByMap[mapView] = added
    mapView.invalidate()
}
