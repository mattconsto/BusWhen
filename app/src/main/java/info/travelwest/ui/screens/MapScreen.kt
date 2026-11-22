package info.travelwest.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import info.travelwest.AppConstants
import info.travelwest.ui.MainViewModel
import info.travelwest.ui.components.OsmMapView
import info.travelwest.ui.theme.rememberAppColorTheme
import info.travelwest.ui.util.LocationHelper
import info.travelwest.ui.util.LocationTracker
import org.osmdroid.util.GeoPoint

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

    val permissionLauncher = rememberLauncherForActivityResult(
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

    Box(modifier = modifier.fillMaxSize()) {
        OsmMapView(
            modifier = Modifier.fillMaxSize(),
            stops = state.stops,
            favouriteCodes = state.favouriteCodes,
            appColorTheme = theme,
            userLocation = userLocation,
            center = center,
            zoom = initialZoom,
            recenterToken = state.recenterToken,
            followUser = followingUser,
            onBoundsChanged = { south, north, west, east ->
                viewModel.loadStopsInBounds(south, north, west, east)
            },
            onStopClick = onOpenStop,
            onCameraChanged = { geo, zoom ->
                viewModel.saveMainMapCamera(geo.latitude, geo.longitude, zoom)
            },
            onUserPan = { geo, zoom ->
                followingUser = false
                center = geo
                viewModel.saveMainMapCamera(geo.latitude, geo.longitude, zoom)
            },
        )

        Column(
            modifier = Modifier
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
                placeholder = { Text("Search stop name or code") },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(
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
                    Column {
                        state.searchResults.take(6).forEach { stop ->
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
                                    text = "${stop.commonName}  ·  ${stop.atcoCode}",
                                    modifier = Modifier.fillMaxWidth(),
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
                    viewModel.saveMainMapCamera(center.latitude, center.longitude, 17.0)
                    viewModel.recenter()
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = "Follow my location")
            }
        }
    }
}
