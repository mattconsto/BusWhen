package info.travelwest.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import info.travelwest.data.model.StopPointEntity
import info.travelwest.data.repository.AppGraph
import info.travelwest.ui.theme.TravelWestTheme
import kotlinx.coroutines.launch

class WidgetConfigActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appWidgetId = intent?.extras?.getInt(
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
                    onSave = { stopIds, colorMode, opacity ->
                        // Saving must survive the screen leaving composition, so use Activity scope.
                        lifecycleScopeLaunch {
                            val preferences = AppGraph.widgetPreferences(this@WidgetConfigActivity)
                            preferences.saveWidgetConfig(appWidgetId, stopIds, colorMode, opacity, 0)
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
    onSave: (List<String>, String, Int) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var favourites by remember { mutableStateOf<List<StopPointEntity>>(emptyList()) }
    var selected by remember { mutableStateOf<List<String>>(emptyList()) }
    var colorMode by remember { mutableStateOf("system") }
    var opacity by remember { mutableIntStateOf(50) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        val repository = AppGraph.repository(context)
        repository.initialize()
        favourites = repository.favouriteStops()
        val preferences = AppGraph.widgetPreferences(context)
        val saved = preferences.getStopIds(appWidgetId)
        val validFavouriteCodes = favourites.map { it.atcoCode }.toSet()
        selected = if (saved.isNotEmpty()) {
            saved.filter { it in validFavouriteCodes }
        } else {
            favourites.map { it.atcoCode }
        }
        colorMode = preferences.getColorMode(appWidgetId).let {
            if (it in setOf("light", "dark", "system")) it else "system"
        }
        opacity = preferences.getOpacity(appWidgetId).let { if (it in setOf(0, 50, 100)) it else 50 }
        isLoading = false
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
                        onClick = { onSave(selected, colorMode, opacity) },
                        enabled = selected.isNotEmpty(),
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
                PreviewCard(favourites.firstOrNull { it.atcoCode == selected.firstOrNull() }, colorMode, opacity)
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
                SettingsCard("Opacity") {
                    SegmentedSelector(
                        options = listOf("0" to "0%", "50" to "50%", "100" to "100%"),
                        selected = opacity.toString(),
                        onSelect = { opacity = it.toInt() },
                    )
                }
            }
            item {
                SettingsCard("Stops (in widget order)") {
                    if (favourites.isEmpty()) {
                        Text(
                            text = "You have no favourite stops yet. Add some from the app first.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        favourites.forEach { stop ->
                            val isSelected = stop.atcoCode in selected
                            val selectedIndex = selected.indexOf(stop.atcoCode)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        selected = if (isSelected) {
                                            selected - stop.atcoCode
                                        } else {
                                            selected + stop.atcoCode
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = isSelected, onCheckedChange = null)
                                Spacer(Modifier.width(4.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stop.commonName,
                                        fontWeight = if (isSelected) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(text = stop.atcoCode, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (isSelected) {
                                    IconButton(
                                        onClick = {
                                            if (selectedIndex > 0) {
                                                val copy = selected.toMutableList()
                                                val tmp = copy[selectedIndex]
                                                copy[selectedIndex] = copy[selectedIndex - 1]
                                                copy[selectedIndex - 1] = tmp
                                                selected = copy
                                            }
                                        },
                                        enabled = selectedIndex > 0,
                                    ) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move up") }
                                    IconButton(
                                        onClick = {
                                            if (selectedIndex < selected.lastIndex) {
                                                val copy = selected.toMutableList()
                                                val tmp = copy[selectedIndex]
                                                copy[selectedIndex] = copy[selectedIndex + 1]
                                                copy[selectedIndex + 1] = tmp
                                                selected = copy
                                            }
                                        },
                                        enabled = selectedIndex < selected.lastIndex,
                                    ) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move down") }
                                }
                            }
                        }
                    }
                }
            }
            item {
                Text(
                    text = "Tip: the widget shows live arrival times. Use the ‹ and › arrows on the widget to move between the stops in the order above.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PreviewCard(stop: StopPointEntity?, colorMode: String, opacity: Int) {
    val dark = when (colorMode) {
        "dark" -> true
        "light" -> false
        else -> androidx.compose.foundation.isSystemInDarkTheme()
    }
    val bg = if (dark) Color(0xFF0B1F52) else Color(0xFFF0F5FC)
    val fg = if (dark) Color.White else Color(0xFF0B1F52)
    Column {
        Text("Preview", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp, bottom = 8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(bg.copy(alpha = if (opacity == 0) 0.05f else opacity / 100f))
                .padding(20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column {
                Text(text = stop?.commonName ?: "TravelWest Live", color = fg, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Text(text = "39  Keynsham & Bristol  3 min", color = fg.copy(alpha = 0.75f), fontSize = 12.sp)
                Text(text = "U3  Bath Spa University  8 min", color = fg.copy(alpha = 0.75f), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(text = title, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun SegmentedSelector(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            val isSelected = selected == value
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelect(value) },
                shape = RoundedCornerShape(12.dp),
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                border = if (isSelected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
