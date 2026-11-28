package info.travelwest.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import info.travelwest.data.local.WidgetConfig
import info.travelwest.data.model.StopArrivals
import info.travelwest.data.model.StopPointEntity
import info.travelwest.data.repository.AppGraph
import info.travelwest.ui.components.StopRoutePills
import info.travelwest.ui.theme.TravelWestTheme
import info.travelwest.ui.util.naturalStopOrder
import info.travelwest.ui.util.stopDisplayName
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableColumn
import kotlin.math.roundToInt

class WidgetConfigActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appWidgetId =
            intent?.extras?.getInt(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID,
            ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        setResult(RESULT_CANCELED)

        setContent {
            TravelWestTheme {
                ConfigScreen(
                    appWidgetId = appWidgetId,
                    onCancel = { finish() },
                    onSave = { stopIds, colorMode, opacity, loop, routeFilter, linesByStop ->
                        // Saving must survive the screen leaving composition, so use Activity scope.
                        lifecycleScopeLaunch {
                            val preferences = AppGraph.widgetPreferences(this@WidgetConfigActivity)
                            preferences.saveWidgetConfig(
                                appWidgetId,
                                WidgetConfig(
                                    stopIds,
                                    colorMode,
                                    opacity,
                                    loop,
                                    routeFilter = reconcileRouteFilter(routeFilter, stopIds, linesByStop),
                                ),
                            )
                            TravelWestWidgetUpdater.update(this@WidgetConfigActivity, appWidgetId)
                            setResult(
                                RESULT_OK,
                                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
                            )
                            finish()
                        }
                    },
                )
            }
        }
    }

    private fun lifecycleScopeLaunch(block: suspend () -> Unit) {
        lifecycleScope.launch { block() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfigScreen(
    appWidgetId: Int,
    onCancel: () -> Unit,
    onSave: (List<String>, String, Int, Boolean, Set<String>, Map<String, List<String>>) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var favourites by remember { mutableStateOf<List<StopPointEntity>>(emptyList()) }
    var knownStops by remember { mutableStateOf<Map<String, StopPointEntity>>(emptyMap()) }
    var selected by remember { mutableStateOf<List<String>>(emptyList()) }
    var colorMode by remember { mutableStateOf("system") }
    var opacity by remember { mutableIntStateOf(50) }
    var loop by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<StopPointEntity>>(emptyList()) }
    var previewBoard by remember { mutableStateOf<StopArrivals?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var batteryRestricted by remember { mutableStateOf(false) }
    var routeFilter by remember { mutableStateOf<Set<String>>(emptySet()) }
    var stopLines by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    var previewIndex by remember { mutableIntStateOf(0) }
    var refreshPreview by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        batteryRestricted = !PowerSettingsLauncher.isExempt(context)
        val repository = AppGraph.repository(context)
        repository.initialize()
        favourites = repository.favouriteStops()
        knownStops = favourites.associateBy { it.atcoCode }
        val preferences = AppGraph.widgetPreferences(context)
        val saved = preferences.getStopIds(appWidgetId)
        selected = if (saved.isNotEmpty()) saved else favourites.map { it.atcoCode }
        // Saved stops need not be favourites, so resolve any not in the favourites map.
        val missing = selected.filterNot { knownStops.containsKey(it) }
        if (missing.isNotEmpty()) {
            val extra =
                missing.mapNotNull { code ->
                    runCatching { repository.stop(code) }.getOrNull()
                }
            knownStops = knownStops + extra.associateBy { it.atcoCode }
        }
        colorMode =
            preferences.getColorMode(appWidgetId).let {
                if (it in setOf("light", "dark", "system")) it else "system"
            }
        opacity = preferences.getOpacity(appWidgetId).coerceIn(0, 100)
        loop = preferences.getLoopForWidget(appWidgetId)
        routeFilter = preferences.getRouteFilter(appWidgetId)
        isLoading = false
    }

    LaunchedEffect(selected, previewIndex, refreshPreview) {
        val code = selected.getOrNull(previewIndex)
        previewBoard =
            code?.let { stopCode ->
                runCatching {
                    if (refreshPreview > 0) {
                        AppGraph.repository(context).refreshArrivals(stopCode, force = true)
                    }
                    AppGraph.repository(context).cachedBoard(stopCode, todayOnly = true)
                }.getOrNull()
            }
    }

    LaunchedEffect(selected, stopLines) {
        routeFilter = reconcileRouteFilter(routeFilter, selected, stopLines)
    }

    LaunchedEffect(selected) {
        val repository = AppGraph.repository(context)
        stopLines =
            selected.distinct().associateWith { code ->
                runCatching { repository.getStopLines(code) }.getOrDefault(emptyList())
            }
    }

    LaunchedEffect(query) {
        if (query.isBlank()) {
            searchResults = emptyList()
        } else {
            searchResults =
                runCatching { AppGraph.repository(context).searchStops(query) }
                    .getOrDefault(emptyList())
            knownStops = knownStops + searchResults.associateBy { it.atcoCode }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Widget settings") },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = CircleShape,
                    ) { Text("Cancel") }
                    Button(
                        onClick = { onSave(selected, colorMode, opacity, loop, routeFilter, stopLines) },
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = CircleShape,
                    ) { Text("Save") }
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                PreviewCard(
                    WidgetPreviewState(
                        stop = knownStops[selected.getOrNull(previewIndex)],
                        board =
                            previewBoard?.let { raw ->
                                raw.copy(
                                    arrivals =
                                        raw.arrivals.filter {
                                            routeFilter.isEmpty() || it.lineName in routeFilter
                                        },
                                )
                            },
                        colorMode = colorMode,
                        opacity = opacity,
                        canGoPrev = selected.size > 1 && (loop || previewIndex > 0),
                        canGoNext = selected.size > 1 && (loop || previewIndex < selected.lastIndex),
                        onPrev = {
                            previewIndex =
                                if (loop) {
                                    (previewIndex - 1 + selected.size) % selected.size
                                } else {
                                    (previewIndex - 1).coerceAtLeast(0)
                                }
                        },
                        onNext = {
                            previewIndex =
                                if (loop) {
                                    (previewIndex + 1) % selected.size
                                } else {
                                    (previewIndex + 1).coerceAtMost(selected.lastIndex)
                                }
                        },
                        onRefresh = { refreshPreview++ },
                    ),
                )
            }
            if (batteryRestricted) {
                item {
                    Card(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { PowerSettingsLauncher.open(context) },
                        colors =
                            androidx.compose.material3.CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            ),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Default.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "Keep the widget updating",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                                Text(
                                    text = "Power saving can stop updates. Tap to set this app to Unrestricted.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                            }
                        }
                    }
                }
            }
            item {
                SettingsCard("Colour") {
                    SegmentedSelector(
                        options = listOf("light" to "Light", "dark" to "Dark", "system" to "System"),
                        selected = colorMode,
                        onSelect = { colorMode = it },
                    )
                }
            }
            item {
                SettingsCard("Opacity: $opacity%") {
                    androidx.compose.material3.Slider(
                        value = opacity.toFloat(),
                        onValueChange = { opacity = (it / 10f).roundToInt() * 10 },
                        valueRange = 0f..100f,
                        steps = 9,
                    )
                }
            }
            item {
                SettingsCard("Selected stops") {
                    if (selected.isEmpty()) {
                        Text("No stops selected.", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        ReorderableColumn(
                            selected,
                            { from: Int, to: Int ->
                                selected = selected.toMutableList().apply { add(to, removeAt(from)) }
                            },
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) { _, code, isDragging ->
                            val stop = knownStops[code]
                            ReorderableItem(Modifier) {
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    elevation =
                                        androidx.compose.material3.CardDefaults.cardElevation(
                                            defaultElevation = if (isDragging) 8.dp else 0.dp,
                                        ),
                                ) {
                                    Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Default.DragIndicator,
                                                contentDescription = "Drag to reorder",
                                                modifier = Modifier.draggableHandle(),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = stop?.let { stopDisplayName(it) } ?: code,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            IconButton(onClick = { selected = selected.filterNot { it == code } }) {
                                                Icon(Icons.Default.Delete, contentDescription = "Remove stop")
                                            }
                                        }
                                        StopRoutePills(
                                            lines = stopLines[code].orEmpty(),
                                            selected = routeFilter,
                                            onClick = { line ->
                                                routeFilter =
                                                    if (line in routeFilter) routeFilter - line else routeFilter + line
                                            },
                                            topPadding = (-2).dp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item {
                SettingsCard("Add a stop") {
                    androidx.compose.material3.OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Search bus stop") },
                        singleLine = true,
                    )
                    Spacer(Modifier.height(8.dp))
                    val candidates =
                        (if (query.isBlank()) favourites else searchResults)
                            .filterNot { it.atcoCode in selected }
                            .let { if (query.isBlank()) it else it.sortedWith(naturalStopOrder) }
                    if (candidates.isEmpty() && query.isNotBlank()) {
                        Text("No stops found.", style = MaterialTheme.typography.bodySmall)
                    } else if (candidates.isNotEmpty()) {
                        val candidateCodes = candidates.map { it.atcoCode }
                        val candidateListState = rememberLazyListState()
                        val visibleCodes by remember(candidateCodes) {
                            derivedStateOf {
                                val first = candidateListState.firstVisibleItemIndex
                                val end = (first + 8).coerceAtMost(candidateCodes.lastIndex)
                                (first..end).mapNotNull { candidateCodes.getOrNull(it) }
                            }
                        }
                        LaunchedEffect(visibleCodes.joinToString(",")) {
                            val missing = visibleCodes.distinct().filterNot { stopLines.containsKey(it) }
                            if (missing.isNotEmpty()) {
                                val repository = AppGraph.repository(context)
                                stopLines =
                                    stopLines +
                                    missing.associateWith { code ->
                                        runCatching { repository.getStopLines(code) }.getOrDefault(emptyList())
                                    }
                            }
                        }
                        LazyColumn(
                            state = candidateListState,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 240.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(candidates) { stop ->
                                Column {
                                    Row(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable {
                                                    selected = selected + stop.atcoCode
                                                    query = ""
                                                }
                                                .padding(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = stopDisplayName(stop),
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Icon(Icons.Default.Add, contentDescription = "Add stop")
                                    }
                                    StopRoutePills(
                                        lines = stopLines[stop.atcoCode].orEmpty(),
                                        startPadding = 8.dp,
                                        topPadding = (-2).dp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item {
                SettingsCard("Looping") {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { loop = !loop },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = loop, onCheckedChange = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Loop through stops with the arrows")
                    }
                }
            }
        }
    }
}

/** Inputs for the preview card shown above the widget settings. */
internal data class WidgetPreviewState(
    val stop: StopPointEntity?,
    val board: StopArrivals?,
    val colorMode: String,
    val opacity: Int,
    val canGoPrev: Boolean,
    val canGoNext: Boolean,
    val onPrev: () -> Unit,
    val onNext: () -> Unit,
    val onRefresh: () -> Unit,
)
