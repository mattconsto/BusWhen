package info.travelwest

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import info.travelwest.ui.MainViewModel
import info.travelwest.ui.screens.FavouritesScreen
import info.travelwest.ui.screens.MapScreen
import info.travelwest.ui.screens.SettingsScreen
import info.travelwest.ui.screens.StopDetailScreen
import info.travelwest.ui.theme.TravelWestTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val initialStopCode = intent?.getStringExtra(EXTRA_STOP_CODE)
        setContent {
            TravelWestTheme {
                val viewModel: MainViewModel = viewModel()
                val navController = rememberNavController()
                // Always start at the map so the stop screen has a destination to pop back to,
                // including when the app was opened from the widget.
                var consumedInitialStop by remember { mutableStateOf(false) }
                NavHost(navController = navController, startDestination = "main") {
                    composable("main") {
                        MainScaffold(viewModel) { code -> navController.navigate("stop/$code") }
                    }
                    composable("stop/{code}") { entry ->
                        val code = entry.arguments?.getString("code").orEmpty()
                        StopDetailScreen(
                            stopCode = code,
                            viewModel = viewModel,
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
                LaunchedEffect(initialStopCode) {
                    if (!consumedInitialStop && !initialStopCode.isNullOrBlank()) {
                        consumedInitialStop = true
                        navController.navigate("stop/$initialStopCode")
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_STOP_CODE = "extra_stop_code"
    }
}

@Composable
private fun MainScaffold(
    viewModel: MainViewModel,
    onOpenStop: (String) -> Unit,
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
            2 -> SettingsScreen(viewModel, Modifier.padding(padding))
        }
    }
}
