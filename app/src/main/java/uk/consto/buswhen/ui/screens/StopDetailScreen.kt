package uk.consto.buswhen.ui.screens

import android.app.DatePickerDialog
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.osmdroid.util.GeoPoint
import uk.consto.buswhen.AppConstants
import uk.consto.buswhen.data.model.RouteInfo
import uk.consto.buswhen.data.model.StopArrivals
import uk.consto.buswhen.data.model.StopPointEntity
import uk.consto.buswhen.data.model.withNow
import uk.consto.buswhen.data.repository.DayDirection
import uk.consto.buswhen.ui.MainViewModel
import uk.consto.buswhen.ui.components.ArrivalsBoard
import uk.consto.buswhen.ui.components.ArrivalsBoardActions
import uk.consto.buswhen.ui.components.ArrivalsBoardState
import uk.consto.buswhen.ui.components.LoadVisibleStopLines
import uk.consto.buswhen.ui.components.MapData
import uk.consto.buswhen.ui.components.MapInteractionCallbacks
import uk.consto.buswhen.ui.components.MapViewOptions
import uk.consto.buswhen.ui.components.OsmMapView
import uk.consto.buswhen.ui.components.StopRoutePills
import uk.consto.buswhen.ui.theme.rememberAppColorTheme
import uk.consto.buswhen.ui.util.LineColors
import uk.consto.buswhen.ui.util.naturalStopOrder
import uk.consto.buswhen.ui.util.routeChipIndices
import uk.consto.buswhen.ui.util.routeChipLabel
import uk.consto.buswhen.ui.util.stopDisplayName
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Arrivals and remaining route stops share space with a resizable map. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StopDetailScreen(
    stopCode: String,
    viewModel: MainViewModel,
    onBack: () -> Unit,
    onOpenStop: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()
    val theme by rememberAppColorTheme()
    val split by viewModel.stopPanelSplit.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(stopCode) { viewModel.selectStop(stopCode) }

    val stop: StopPointEntity? = state.selectedStop
    val centre =
        remember(stop?.atcoCode) {
            GeoPoint(
                stop?.latitude ?: AppConstants.DEFAULT_LAT,
                stop?.longitude ?: AppConstants.DEFAULT_LON,
            )
        }
    val isFavourite = stopCode in state.favouriteCodes
    val routes = state.routeData?.routes.orEmpty()
    val alternatives =
        state.equivalentStops
            .filter { it.atcoCode != stopCode }
            .sortedWith(naturalStopOrder)
    var showStopPicker by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { StopHeaderTitle(stop) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        modifier = Modifier.padding(start = 4.dp),
                        onClick = {
                            DatePickerDialog(
                                context,
                                { _, year, month, day ->
                                    viewModel.setTimetableDate(LocalDate.of(year, month + 1, day))
                                },
                                state.timetableDate.year,
                                state.timetableDate.monthValue - 1,
                                state.timetableDate.dayOfMonth,
                            ).show()
                        },
                    ) {
                        Icon(
                            painter =
                                androidx.compose.ui.res.painterResource(
                                    uk.consto.buswhen.R.drawable.ic_calendar_grid,
                                ),
                            contentDescription = "Choose date",
                        )
                    }
                    if (alternatives.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                if (alternatives.size == 1) {
                                    onOpenStop(alternatives.first().atcoCode)
                                } else {
                                    showStopPicker = true
                                }
                            },
                        ) {
                            Icon(
                                Icons.Default.SwapHoriz,
                                contentDescription = "Change direction or bay",
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            val lat = stop?.latitude ?: AppConstants.DEFAULT_LAT
                            val lon = stop?.longitude ?: AppConstants.DEFAULT_LON
                            val label = stop?.commonName ?: "Bus stop"
                            val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(label)})")
                            val intent =
                                Intent(Intent.ACTION_VIEW, uri).apply {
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
                            tint =
                                if (isFavourite) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                        )
                    }
                },
            )
        },
    ) { padding ->
        val availableHeight = remember { mutableFloatStateOf(0f) }
        var currentSplit by remember { mutableFloatStateOf(split) }
        var showRouteStops by remember { mutableStateOf(false) }
        var selectedRouteIndex by remember { mutableIntStateOf(0) }
        var autoSelectedRoute by remember { mutableStateOf(false) }

        fun selectRouteForLine(
            line: String,
            hint: String? = null,
        ) {
            val candidates =
                routes.withIndex().filter {
                    it.value.futureStops.isNotEmpty() &&
                        it.value.lineName.equals(line, ignoreCase = true)
                }
            if (candidates.isEmpty()) return
            val chosen =
                if (candidates.size == 1 || hint.isNullOrBlank()) {
                    candidates.first()
                } else {
                    candidates.firstOrNull { (_, route) ->
                        route.destination?.contains(hint, ignoreCase = true) == true ||
                            hint.contains(route.destination.orEmpty(), ignoreCase = true) ||
                            route.allStopCodes.contains(hint)
                    } ?: candidates.first()
                }
            selectedRouteIndex = chosen.index
        }

        LaunchedEffect(stopCode) {
            autoSelectedRoute = false
            showStopPicker = false
            showRouteStops = false
        }
        LaunchedEffect(routes, state.board, autoSelectedRoute) {
            if (autoSelectedRoute || routes.isEmpty()) return@LaunchedEffect
            val first =
                state.board?.arrivals
                    ?.minByOrNull { it.scheduledEpochMs ?: Long.MAX_VALUE }
                    ?.takeIf { it.lineName.isNotBlank() }
                    ?: return@LaunchedEffect
            if (routeChipIndices(
                    routes,
                    stopCode,
                ).any { routes[it].lineName.equals(first.lineName, ignoreCase = true) }
            ) {
                selectRouteForLine(first.lineName, first.headsign)
                autoSelectedRoute = true
            }
        }

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .onSizeChanged { availableHeight.floatValue = it.height.toFloat() },
        ) {
            PullToRefreshBox(
                isRefreshing = state.isLoadingBoard,
                onRefresh = { viewModel.refreshBoard(force = true) },
                modifier = Modifier.weight(currentSplit),
            ) {
                Column {
                    if (state.timetableDate != LocalDate.now()) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = state.timetableDate.format(DateTimeFormatter.ofPattern("EEE d MMM")),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { viewModel.setTimetableDate(LocalDate.now()) }) {
                                Icon(Icons.Default.Close, contentDescription = "Back to today")
                            }
                        }
                    }
                    ArrivalsBoard(
                        state =
                            ArrivalsBoardState(
                                board = state.board?.let { boardWithOperators(it, state.now, routes) },
                                isLoading = state.isLoadingBoard,
                                error = state.error,
                                showTimes = state.timetableDate >= LocalDate.now(),
                            ),
                        actions =
                            ArrivalsBoardActions(
                                onArrivalClick = { arrival ->
                                    if (arrival.lineName.isNotBlank()) {
                                        selectRouteForLine(arrival.lineName, arrival.headsign)
                                    }
                                },
                            ),
                        modifier = Modifier.weight(1f),
                        footer = { DayLinksRow(viewModel) },
                    )
                }
            }

            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(20.dp)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragEnd = { viewModel.setStopPanelSplit(currentSplit) },
                            ) { change, dragAmount ->
                                change.consume()
                                val total = availableHeight.floatValue
                                if (total > 0f) {
                                    currentSplit =
                                        (currentSplit + dragAmount.y / total).coerceIn(
                                            AppConstants.MIN_STOP_PANEL_SPLIT,
                                            AppConstants.MAX_STOP_PANEL_SPLIT,
                                        )
                                }
                            }
                        },
                contentAlignment = Alignment.Center,
            ) {
                HorizontalDivider(thickness = 3.dp, color = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                Box(modifier = Modifier.size(40.dp, 4.dp)) // visual grip area
            }

            Text(
                text = "Live bus${if (state.buses.size == 1) "" else "es"} (${state.buses.size})",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            val selectedRoute = routes.getOrNull(selectedRouteIndex)
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f - currentSplit),
            ) {
                OsmMapView(
                    modifier = Modifier.fillMaxSize(),
                    data =
                        MapData(
                            stops = listOfNotNull(stop) + (selectedRoute?.futureStops.orEmpty()),
                            favouriteCodes = state.favouriteCodes,
                            buses = state.buses,
                            routeGeometry = selectedRoute?.geometry.orEmpty(),
                            routeColor =
                                selectedRoute?.lineName?.takeIf { it.isNotBlank() }
                                    ?.let { LineColors.argb(it, theme) },
                            selectedStopCode = stopCode,
                        ),
                    options =
                        MapViewOptions(
                            alwaysFullStopIcons = true,
                            clusteringEnabled = false,
                            appColorTheme = theme,
                            center = centre,
                            zoom = AppConstants.DETAIL_MAP_ZOOM,
                        ),
                    callbacksConfig =
                        MapInteractionCallbacks(
                            onStopClick = onOpenStop,
                            onBusClick = { bus ->
                                if (bus.lineName.isNotBlank()) {
                                    selectRouteForLine(bus.lineName, bus.destinationAtcoCode)
                                }
                            },
                        ),
                )
                if (routeChipIndices(routes, stopCode).isNotEmpty()) {
                    androidx.compose.material3.Button(
                        onClick = { showRouteStops = true },
                        modifier =
                            Modifier
                                .align(Alignment.BottomStart)
                                .padding(8.dp),
                    ) {
                        Text("Route stops")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        if (showStopPicker) {
            ModalBottomSheet(onDismissRequest = { showStopPicker = false }) {
                Text(
                    text = "Change direction or bay (${alternatives.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                val pickerListState = androidx.compose.foundation.lazy.rememberLazyListState()
                LoadVisibleStopLines(pickerListState, alternatives.map { it.atcoCode }, viewModel)
                LazyColumn(
                    state = pickerListState,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
                ) {
                    items(alternatives) { option ->
                        Column(Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    showStopPicker = false
                                    onOpenStop(option.atcoCode)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (option.atcoCode in state.favouriteCodes) {
                                        Icon(
                                            imageVector = Icons.Default.Star,
                                            contentDescription = "Favourite stop",
                                            tint = androidx.compose.ui.graphics.Color(0xFFF9A825),
                                            modifier = Modifier.padding(end = 8.dp),
                                        )
                                    }
                                    Text(
                                        text = stopDisplayName(option),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                            StopRoutePills(
                                state.stopLines[option.atcoCode].orEmpty(),
                                startPadding = 16.dp,
                                topPadding = (-2).dp,
                            )
                        }
                    }
                }
            }
        }

        if (showRouteStops) {
            ModalBottomSheet(onDismissRequest = { showRouteStops = false }) {
                Text(
                    text = "Future stops on this route",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    val chipIndices = routeChipIndices(routes, stopCode)
                    val chipRoutes = chipIndices.map { routes[it] }
                    chipIndices.forEach { index ->
                        val route = routes[index]
                        FilterChip(
                            selected = index == selectedRouteIndex,
                            onClick = { selectedRouteIndex = index },
                            label = {
                                Text(
                                    routeChipLabel(
                                        route,
                                        chipRoutes.filter { it.lineName == route.lineName },
                                        stopCode,
                                    ),
                                )
                            },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
                val route = routes.getOrNull(selectedRouteIndex)
                Text(
                    text = route?.description ?: "No route information available",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                FutureStopsList(
                    stops = route?.futureStops.orEmpty(),
                    favouriteCodes = state.favouriteCodes,
                    stopLines = state.stopLines,
                    viewModel = viewModel,
                    onOpenStop = { code ->
                        showRouteStops = false
                        onOpenStop(code)
                    },
                )
            }
        }
    }
}

/** Links to the nearest days with service, hidden when there is nothing in that direction. */
@Composable
private fun DayLinksRow(viewModel: MainViewModel) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        val previous = viewModel.adjacentDate(DayDirection.PREVIOUS)
        val next = viewModel.adjacentDate(DayDirection.NEXT)
        if (previous != null) {
            androidx.compose.material3.TextButton(onClick = { viewModel.jumpDays(DayDirection.PREVIOUS) }) {
                Text("Previous day")
            }
        } else {
            Spacer(Modifier.width(1.dp))
        }
        if (next != null) {
            androidx.compose.material3.TextButton(onClick = { viewModel.jumpDays(DayDirection.NEXT) }) {
                Text("Next day")
            }
        } else {
            Spacer(Modifier.width(1.dp))
        }
    }
}

/** Remaining stops with lazy line pills and favourite markers. */
@Composable
private fun FutureStopsList(
    stops: List<StopPointEntity>,
    favouriteCodes: Set<String>,
    stopLines: Map<String, List<String>>,
    viewModel: MainViewModel,
    onOpenStop: (String) -> Unit,
) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LoadVisibleStopLines(listState, stops.map { it.atcoCode }, viewModel)
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
    ) {
        items(stops) { future ->
            Column(Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
                androidx.compose.material3.TextButton(
                    onClick = { onOpenStop(future.atcoCode) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (future.atcoCode in favouriteCodes) {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = "Favourite stop",
                                tint = androidx.compose.ui.graphics.Color(0xFFF9A825),
                                modifier = Modifier.padding(end = 8.dp),
                            )
                        }
                        Text(
                            text = stopDisplayName(future),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                StopRoutePills(
                    stopLines[future.atcoCode].orEmpty(),
                    startPadding = 16.dp,
                    topPadding = (-2).dp,
                )
            }
        }
    }
}

/** Direction sits under the name because the name alone is ambiguous at shared stops. */
@Composable
private fun StopHeaderTitle(stop: StopPointEntity?) {
    Column {
        Text(
            text = stop?.commonName?.takeIf { it.isNotBlank() } ?: "Stop details",
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        stop?.indicator?.trim()?.takeIf { it.isNotEmpty() }?.let { direction ->
            Text(
                text = direction,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Adds route operators and sorts the board by actual arrival time. */
private fun boardWithOperators(
    board: StopArrivals,
    now: Long,
    routes: List<RouteInfo>,
): StopArrivals =
    board.copy(
        arrivals =
            board.arrivals
                .map { arrival ->
                    arrival.withNow(now).copy(
                        operator =
                            arrival.operator
                                ?: routes.firstOrNull { it.lineName == arrival.lineName }?.operator,
                    )
                }
                .sortedBy { it.countdownTargetEpochMs ?: Long.MAX_VALUE },
    )
