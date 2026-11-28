package uk.consto.buswhen.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.osmdroid.util.GeoPoint
import uk.consto.buswhen.AppConstants
import uk.consto.buswhen.data.model.StopPointEntity
import uk.consto.buswhen.ui.MainViewModel
import uk.consto.buswhen.ui.components.LoadVisibleStopLines
import uk.consto.buswhen.ui.components.MapData
import uk.consto.buswhen.ui.components.MapInteractionCallbacks
import uk.consto.buswhen.ui.components.MapViewOptions
import uk.consto.buswhen.ui.components.OsmMapView
import uk.consto.buswhen.ui.components.StopRoutePills
import uk.consto.buswhen.ui.theme.rememberAppColorTheme
import uk.consto.buswhen.ui.util.LocationHelper
import uk.consto.buswhen.ui.util.LocationTracker
import uk.consto.buswhen.ui.util.naturalStopOrder
import uk.consto.buswhen.ui.util.stopDisplayName

/** Bounds changes drive stop queries to keep the in-memory set small. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    viewModel: MainViewModel,
    onOpenStop: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()
    val theme by rememberAppColorTheme()
    val context = LocalContext.current
    var permissionGranted by remember { mutableStateOf(LocationHelper.hasPermission(context)) }
    val savedCamera = remember { viewModel.mainMapCamera }
    var center by remember {
        mutableStateOf(
            if (savedCamera != null) {
                GeoPoint(savedCamera.latitude, savedCamera.longitude)
            } else {
                LocationHelper.lastKnown(context)?.let { GeoPoint(it.latitude, it.longitude) }
                    ?: GeoPoint(AppConstants.DEFAULT_LAT, AppConstants.DEFAULT_LON)
            },
        )
    }
    val initialZoom = savedCamera?.zoom ?: AppConstants.DEFAULT_ZOOM

    val permissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            permissionGranted = granted
            if (granted) {
                LocationHelper.lastKnown(context)?.let { location ->
                    center = GeoPoint(location.latitude, location.longitude)
                }
            }
        }

    LaunchedEffect(Unit) {
        if (!permissionGranted) permissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    val locationTracker = remember { LocationTracker(context) }
    val userLocation by locationTracker.location.collectAsState()
    DisposableEffect(permissionGranted, locationTracker) {
        if (permissionGranted) locationTracker.start()
        onDispose { locationTracker.stop() }
    }

    var searchText by remember { mutableStateOf("") }
    var followingUser by remember { mutableStateOf(false) }
    var clusterStops by remember { mutableStateOf<List<StopPointEntity>?>(null) }

    // Opening a stop by any route (marker, cluster or search result) must not leave
    // stale results behind when the user returns to the map.
    DisposableEffect(Unit) {
        onDispose { viewModel.clearSearch() }
    }

    Box(modifier = modifier.fillMaxSize()) {
        OsmMapView(
            modifier = Modifier.fillMaxSize(),
            data =
                MapData(
                    stops = state.stops,
                    favouriteCodes = state.favouriteCodes,
                ),
            options =
                MapViewOptions(
                    appColorTheme = theme,
                    userLocation = userLocation,
                    center = center,
                    zoom = initialZoom,
                    recenterToken = state.recenterToken,
                    followUser = followingUser,
                ),
            callbacksConfig =
                MapInteractionCallbacks(
                    onBoundsChanged = { south, north, west, east ->
                        viewModel.loadStopsInBounds(south, north, west, east)
                    },
                    onStopClick = onOpenStop,
                    onClusterClick = { stops -> clusterStops = stops },
                    onCameraChanged = { geo, zoom ->
                        viewModel.saveMainMapCamera(geo.latitude, geo.longitude, zoom)
                    },
                    onUserPan = { geo, zoom ->
                        followingUser = false
                        center = geo
                        viewModel.saveMainMapCamera(geo.latitude, geo.longitude, zoom)
                    },
                ),
        )

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(12.dp)
                    .align(Alignment.TopStart),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = searchText,
                onValueChange = { query ->
                    searchText = query
                    viewModel.search(query)
                },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search bus stop") },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                colors =
                    OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        disabledContainerColor = MaterialTheme.colorScheme.surface,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    ),
            )
            if (state.searchResults.isNotEmpty()) {
                androidx.compose.material3.Card(modifier = Modifier.fillMaxWidth()) {
                    val searchListState = androidx.compose.foundation.lazy.rememberLazyListState()
                    LoadVisibleStopLines(searchListState, state.searchResults.map { it.atcoCode }, viewModel)
                    LazyColumn(
                        state = searchListState,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 280.dp),
                    ) {
                        items(state.searchResults) { stop ->
                            Column(Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
                                androidx.compose.material3.TextButton(
                                    onClick = {
                                        center = GeoPoint(stop.latitude, stop.longitude)
                                        viewModel.saveMainMapCamera(stop.latitude, stop.longitude, initialZoom)
                                        viewModel.clearSearch()
                                        searchText = ""
                                        onOpenStop(stop.atcoCode)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = stopDisplayName(stop),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                StopRoutePills(
                                    state.stopLines[stop.atcoCode].orEmpty(),
                                    startPadding = 16.dp,
                                    topPadding = (-2).dp,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!followingUser) {
            FloatingActionButton(
                onClick = {
                    val fix = userLocation
                    if (fix != null) {
                        center = GeoPoint(fix.latitude, fix.longitude)
                    } else {
                        LocationHelper.lastKnown(context)?.let { location ->
                            center = GeoPoint(location.latitude, location.longitude)
                        }
                    }
                    followingUser = true
                    viewModel.saveMainMapCamera(center.latitude, center.longitude, AppConstants.LOCATION_ZOOM)
                    viewModel.recenter()
                },
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(16.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = "Follow my location")
            }
        }

        clusterStops?.let { stopsInCluster ->
            ModalBottomSheet(onDismissRequest = { clusterStops = null }) {
                Text(
                    text = "Stop${if (stopsInCluster.size == 1) "" else "s"} in this area (${stopsInCluster.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                val clusterList =
                    stopsInCluster.sortedWith(
                        compareByDescending<uk.consto.buswhen.data.model.StopPointEntity> {
                            it.atcoCode in state.favouriteCodes
                        }.then(naturalStopOrder),
                    )
                val clusterListState = androidx.compose.foundation.lazy.rememberLazyListState()
                LoadVisibleStopLines(clusterListState, clusterList.map { it.atcoCode }, viewModel)
                LazyColumn(
                    state = clusterListState,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
                ) {
                    items(clusterList) { stop ->
                        val isFavourite = stop.atcoCode in state.favouriteCodes
                        Column(Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    clusterStops = null
                                    onOpenStop(stop.atcoCode)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (isFavourite) {
                                        Icon(
                                            imageVector = Icons.Default.Star,
                                            contentDescription = "Favourite stop",
                                            tint = androidx.compose.ui.graphics.Color(0xFFF9A825),
                                            modifier = Modifier.padding(end = 8.dp),
                                        )
                                    }
                                    Text(
                                        text = stopDisplayName(stop),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                            StopRoutePills(
                                state.stopLines[stop.atcoCode].orEmpty(),
                                startPadding = 16.dp,
                                topPadding = (-2).dp,
                            )
                        }
                    }
                }
            }
        }
    }
}
