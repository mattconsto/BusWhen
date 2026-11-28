package uk.consto.buswhen.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import uk.consto.buswhen.AppConstants
import uk.consto.buswhen.data.api.formatRelativeTime
import uk.consto.buswhen.data.local.AppColorTheme
import uk.consto.buswhen.data.local.NaptanInterval
import uk.consto.buswhen.ui.MainViewModel
import kotlin.math.roundToInt

/** Writes through the ViewModel so widgets see setting changes too. */
@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onOpenNaptanAreas: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()
    val lastSync by viewModel.lastNaptanSyncEpoch.collectAsState(initial = null)
    val appColorTheme by viewModel.appColorTheme.collectAsState()
    val naptanInterval by viewModel.naptanInterval.collectAsState()
    val maxStops by viewModel.maxStopsOnMap.collectAsState()
    val refreshMinutes by viewModel.arrivalRefreshMinutes.collectAsState()
    val showTerminatingBuses by viewModel.showTerminatingBuses.collectAsState()
    val showCancelledBuses by viewModel.showCancelledBuses.collectAsState()
    val pendingBytes by viewModel.pendingLargeDownloadBytes.collectAsState()

    var intervalSlider by remember { mutableFloatStateOf(naptanInterval.ordinal.toFloat()) }
    LaunchedEffect(naptanInterval) { intervalSlider = naptanInterval.ordinal.toFloat() }

    var maxStopsSlider by remember { mutableFloatStateOf(maxStops.toFloat()) }
    LaunchedEffect(maxStops) { maxStopsSlider = maxStops.toFloat() }

    var refreshSlider by remember { mutableFloatStateOf(refreshMinutes.toFloat()) }
    LaunchedEffect(refreshMinutes) { refreshSlider = refreshMinutes.toFloat() }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Colour theme", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "App colours and the bus line colour palette.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppColorTheme.entries.forEach { option ->
                        val isSelected = appColorTheme == option
                        Surface(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .height(64.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { viewModel.setAppColorTheme(option) },
                            shape = RoundedCornerShape(12.dp),
                            color =
                                if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                            border =
                                if (isSelected) {
                                    BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                } else {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                },
                        ) {
                            Column(
                                modifier = Modifier.padding(4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Surface(
                                    modifier =
                                        Modifier
                                            .size(16.dp)
                                            .clip(RoundedCornerShape(50)),
                                    color = Color(option.palette.primaryLight),
                                ) {}
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color =
                                        if (isSelected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                )
                            }
                        }
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Stop data", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "The stop list is bundled with the app and can be checked for updates.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Last checked: ${formatRelativeTime(lastSync)}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = { viewModel.syncNaptanNow() },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Check for updates")
                    }
                    Spacer(Modifier.width(8.dp))
                    androidx.compose.material3.IconButton(onClick = onOpenNaptanAreas) {
                        androidx.compose.material3.Icon(
                            imageVector = androidx.compose.material.icons.Icons.Default.Place,
                            contentDescription = "Choose stop data regions",
                        )
                    }
                }
                state.statusMessage?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(text = it, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Check frequency: ${naptanInterval.label}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = intervalSlider,
                    onValueChange = { intervalSlider = it },
                    onValueChangeFinished = {
                        viewModel.setNaptanInterval(NaptanInterval.entries[intervalSlider.roundToInt().coerceIn(0, 4)])
                    },
                    valueRange = 0f..4f,
                    steps = 3,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    NaptanInterval.entries.forEach {
                        Text(it.label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Map", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Maximum bus stops on screen: ${maxStopsSlider.roundToInt()}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Favourites always show; other stops are sampled.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Slider(
                    value = maxStopsSlider,
                    onValueChange = { maxStopsSlider = it },
                    onValueChangeFinished = { viewModel.setMaxStopsOnMap(maxStopsSlider.roundToInt()) },
                    valueRange = AppConstants.MIN_STOPS_ON_MAP.toFloat()..AppConstants.MAX_STOPS_ON_MAP.toFloat(),
                    steps = 18,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(AppConstants.MIN_STOPS_ON_MAP.toString(), style = MaterialTheme.typography.labelSmall)
                    Text(AppConstants.MAX_STOPS_ON_MAP.toString(), style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Arrivals", fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text(
                    text =
                        "Refresh arrivals: " +
                            "${if (refreshSlider.roundToInt() == 0) "Never" else "${refreshSlider.roundToInt()} min"}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = refreshSlider,
                    onValueChange = { refreshSlider = it },
                    onValueChangeFinished = { viewModel.setArrivalRefreshMinutes(refreshSlider.roundToInt()) },
                    valueRange = 0f..60f,
                    steps = 59,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Never", style = MaterialTheme.typography.labelSmall)
                    Text("${AppConstants.MAX_ARRIVAL_REFRESH_MINUTES} min", style = MaterialTheme.typography.labelSmall)
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setShowCancelledBuses(!showCancelledBuses) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.Checkbox(
                        checked = showCancelledBuses,
                        onCheckedChange = null,
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(text = "Show cancelled buses", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Buses missing from the live feed before departure.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setShowTerminatingBuses(!showTerminatingBuses) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.Checkbox(
                        checked = showTerminatingBuses,
                        onCheckedChange = null,
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(text = "Show terminating buses", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Buses ending their route here.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        Text(
            text = "Map tiles © OpenStreetMap contributors. Centres on your location.",
            style = MaterialTheme.typography.bodySmall,
        )

        pendingBytes?.let { bytes ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { viewModel.dismissLargeNaptanDownload() },
                title = { Text("Large stop data download") },
                text = {
                    Text(
                        "Selected regions need about ${"%.1f".format(bytes / (1024f * 1024f))} MB. Download anyway?",
                    )
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = { viewModel.confirmLargeNaptanDownload() }) {
                        Text("Download")
                    }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { viewModel.dismissLargeNaptanDownload() }) {
                        Text("Cancel")
                    }
                },
            )
        }
    }
}
