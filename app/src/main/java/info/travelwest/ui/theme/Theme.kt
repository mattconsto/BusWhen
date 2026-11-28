package info.travelwest.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import info.travelwest.data.local.AppColorTheme
import info.travelwest.data.repository.AppGraph

/** Reads the user's chosen colour theme from DataStore. */
@Composable
fun rememberAppColorTheme(): State<AppColorTheme> {
    val context = LocalContext.current
    val preferences = remember(context) { AppGraph.appPreferences(context) }
    return preferences.appColorTheme.collectAsState(initial = AppColorTheme.TRAVELWEST)
}

@Composable
fun TravelWestTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val theme by rememberAppColorTheme()
    val colorScheme =
        if (darkTheme) {
            darkColorScheme(
                primary = Color(theme.palette.primaryDark),
                secondary = Color(theme.palette.secondaryDark),
                background = Color(theme.palette.backgroundDark),
                surface = Color(theme.palette.backgroundDark),
                error = Color(0xFFEF9A9A),
            )
        } else {
            lightColorScheme(
                primary = Color(theme.palette.primaryLight),
                secondary = Color(theme.palette.secondaryLight),
                background = Color(theme.palette.backgroundLight),
                surface = Color(theme.palette.backgroundLight),
                error = Color(0xFFD32F2F),
            )
        }
    MaterialTheme(colorScheme = colorScheme, content = content)
}
