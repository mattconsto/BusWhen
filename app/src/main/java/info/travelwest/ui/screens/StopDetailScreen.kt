package info.travelwest.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import info.travelwest.AppConstants
import info.travelwest.data.model.StopPointEntity
import info.travelwest.data.model.withNow
import info.travelwest.ui.MainViewModel
import info.travelwest.ui.components.ArrivalsBoard
import info.travelwest.ui.components.OsmMapView
import info.travelwest.ui.theme.rememberAppColorTheme
import org.osmdroid.util.GeoPoint

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StopDetailScreen(
    stopCode: String,
    viewModel: MainViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()
    val theme by rememberAppColorTheme()
    val split by viewModel.stopPanelSplit.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(stopCode) { viewModel.selectStop(stopCode) }

    val stop: StopPointEntity? = state.selectedStop
    val centre = remember(stop?.atcoCode) {
        GeoPoint(
            stop?.latitude ?: AppConstants.DEFAULT_LAT,
            stop?.longitude ?: AppConstants.DEFAULT_LON,
        )
    }
    val isFavourite = stopCode in state.favouriteCodes

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stop?.commonName ?: "Stop details") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refreshBoard() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh arrivals")
                    }
                    IconButton(
                        onClick = {
                            val lat = stop?.latitude ?: AppConstants.DEFAULT_LAT
                            val lon = stop?.longitude ?: AppConstants.DEFAULT_LON
                            val label = stop?.commonName ?: "Bus stop"
                            val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(label)})")
                            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            }
                            runCatching { context.startActivity(intent) }
                        },
                    ) {
                        Icon(Icons.Default.Navigation, contentDescription = "Navigate to stop")
                    }
                    IconButton(onClick = { viewModel.toggleFavourite(stopCode) }) {
                        Icon(
                            imageVector = if (isFavourite) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = if (isFavourite) "Remove favourite" else "Add favourite",
                            tint = if (isFavourite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                },
            )
        },
    ) { padding ->
        val availableHeight = remember { mutableFloatStateOf(0f) }
        var currentSplit by remember { mutableFloatStateOf(split) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .onSizeChanged { availableHeight.floatValue = it.height.toFloat() },
        ) {
            ArrivalsBoard(
                board = state.board?.let { raw ->
                    raw.copy(arrivals = raw.arrivals.map { it.withNow(state.now) })
                },
                isLoading = state.isLoadingBoard,
                error = state.error,
                modifier = Modifier.weight(currentSplit),
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragEnd = { viewModel.setStopPanelSplit(currentSplit) },
                        ) { change, dragAmount ->
                            change.consume()
                            val total = availableHeight.floatValue
                            if (total > 0f) {
                                currentSplit = (currentSplit + dragAmount.y / total).coerceIn(0.2f, 0.8f)
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                HorizontalDivider(thickness = 3.dp, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                Box(modifier = Modifier.size(40.dp, 4.dp)) // visual grip area
            }

            Text(
                text = "Live buses (${state.buses.size})",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            OsmMapView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f - currentSplit),
                stops = listOfNotNull(stop),
                favouriteCodes = state.favouriteCodes,
                buses = state.buses,
                appColorTheme = theme,
                center = centre,
                zoom = 14.0,
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}
