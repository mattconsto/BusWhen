package uk.consto.buswhen

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.flow.MutableStateFlow
import uk.consto.buswhen.ui.MainViewModel
import uk.consto.buswhen.ui.screens.FavouritesScreen
import uk.consto.buswhen.ui.screens.MapScreen
import uk.consto.buswhen.ui.screens.NaptanAreasScreen
import uk.consto.buswhen.ui.screens.SettingsScreen
import uk.consto.buswhen.ui.screens.StopDetailScreen
import uk.consto.buswhen.ui.theme.AppTheme

class MainActivity : ComponentActivity() {
    /** Pair of stop code and a request id so repeated taps on the same stop still navigate. */
    private val incomingStop = MutableStateFlow<Pair<String, Long>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        acceptIntent(intent)
        setContent {
            AppTheme {
                val viewModel: MainViewModel = viewModel()
                val navController = rememberNavController()
                // Always start at the map so the stop screen has a destination to pop back to,
                // including when the app was opened from the widget.
                val stopRequest by incomingStop.collectAsState()
                NavHost(navController = navController, startDestination = "main") {
                    composable("main") {
                        MainScaffold(
                            viewModel = viewModel,
                            onOpenStop = { code -> navController.navigate("stop/$code") },
                            onOpenNaptanAreas = { navController.navigate("naptan_areas") },
                        )
                    }
                    composable("stop/{code}") { entry ->
                        val code = entry.arguments?.getString("code").orEmpty()
                        StopDetailScreen(
                            stopCode = code,
                            viewModel = viewModel,
                            onBack = { navController.popBackStack() },
                            onOpenStop = { code ->
                                navController.navigate("stop/$code") {
                                    popUpTo("main") { inclusive = false }
                                }
                            },
                        )
                    }
                    composable("naptan_areas") {
                        NaptanAreasScreen(
                            viewModel = viewModel,
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
                LaunchedEffect(stopRequest) {
                    stopRequest?.let { (code, _) ->
                        incomingStop.value = null
                        navController.navigate("stop/$code") {
                            popUpTo("main") { inclusive = false }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // singleTop reuses this activity when the widget is tapped while it is in the background.
        acceptIntent(intent)
    }

    private fun acceptIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_STOP_CODE)
            ?.takeIf { it.isNotBlank() }
            ?.let { incomingStop.value = it to System.currentTimeMillis() }
    }

    companion object {
        const val EXTRA_STOP_CODE = "extra_stop_code"
    }
}

@Composable
private fun MainScaffold(
    viewModel: MainViewModel,
    onOpenStop: (String) -> Unit,
    onOpenNaptanAreas: () -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Map, contentDescription = null) },
                    label = { Text("Map") },
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Star, contentDescription = null) },
                    label = { Text("Favourites") },
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("Settings") },
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        when (selectedTab) {
            0 -> MapScreen(viewModel, onOpenStop, Modifier.padding(padding))
            1 -> FavouritesScreen(viewModel, onOpenStop, Modifier.padding(padding))
            2 ->
                SettingsScreen(
                    viewModel = viewModel,
                    onOpenNaptanAreas = onOpenNaptanAreas,
                    modifier = Modifier.padding(padding),
                )
        }
    }
}
