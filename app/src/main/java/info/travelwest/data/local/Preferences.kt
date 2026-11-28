package info.travelwest.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import info.travelwest.AppConstants
import info.travelwest.BrandColors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Concrete colours and bus-line HSV settings for one theme. */
data class ThemePalette(
    val primaryLight: Long,
    val primaryDark: Long,
    val secondaryLight: Long,
    val secondaryDark: Long,
    val backgroundLight: Long,
    val backgroundDark: Long,
    val lineSaturation: Float,
    val lineValue: Float,
)

/** Selectable colour theme for the app UI and the bus-line colour palette. */
enum class AppColorTheme(
    val key: String,
    val label: String,
    val palette: ThemePalette,
) {
    TRAVELWEST(
        "travelwest",
        "TravelWest",
        ThemePalette(
            BrandColors.PRIMARY,
            0xFF90CAF9,
            BrandColors.PRIMARY_DARK,
            0xFFC2D8FC,
            BrandColors.BACKGROUND_LIGHT,
            0xFF121826,
            0.72f,
            0.82f,
        ),
    ),
    FOREST(
        "forest",
        "Forest",
        ThemePalette(
            0xFF2E7D32,
            0xFF81C784,
            0xFF1B4332,
            0xFFC8E6C9,
            0xFFF1F8F2,
            0xFF122018,
            0.65f,
            0.80f,
        ),
    ),
    SUNSET(
        "sunset",
        "Sunset",
        ThemePalette(
            0xFFE65100,
            0xFFFFB74D,
            0xFF7A3B00,
            0xFFFFE0B2,
            0xFFFFF7F0,
            0xFF241810,
            0.70f,
            0.85f,
        ),
    ),
    VIOLET(
        "violet",
        "Violet",
        ThemePalette(
            0xFF6A1B9A,
            0xFFCE93D8,
            0xFF3D1A4D,
            0xFFE1BEE7,
            0xFFFAF5FF,
            0xFF1C1224,
            0.68f,
            0.84f,
        ),
    ),
    ;

    companion object {
        fun fromKey(key: String?): AppColorTheme = entries.firstOrNull { it.key == key } ?: TRAVELWEST
    }
}

/** How often the bundled NaPTAN stop list is checked for updates. */
enum class NaptanInterval(val key: String, val label: String, val days: Long) {
    DAILY("daily", "Daily", 1),
    WEEKLY("weekly", "Weekly", 7),
    MONTHLY("monthly", "Monthly", 30),
    YEARLY("yearly", "Yearly", 365),
    NEVER("never", "Never", 0),
    ;

    companion object {
        fun fromKey(key: String?): NaptanInterval = entries.firstOrNull { it.key == key } ?: MONTHLY
    }
}

private val Context.appDataStore: DataStore<Preferences> by preferencesDataStore(name = "app_prefs")

/** App-level settings: NaPTAN sync state. */
class AppPreferences(private val context: Context) {
    val naptanAreas: Flow<String> =
        context.appDataStore.data.map { prefs ->
            prefs[KEY_NAPTAN_AREAS] ?: info.travelwest.AppConstants.DEFAULT_NAPTAN_AREAS
        }

    suspend fun getNaptanAreasOnce(): String = naptanAreas.first()

    suspend fun setNaptanAreas(areas: String) {
        context.appDataStore.edit { it[KEY_NAPTAN_AREAS] = areas }
    }

    val pendingLargeDownloadBytes: Flow<Long?> =
        context.appDataStore.data.map { prefs ->
            prefs[KEY_PENDING_LARGE_DOWNLOAD]
        }

    suspend fun setPendingLargeDownload(bytes: Long) {
        context.appDataStore.edit { it[KEY_PENDING_LARGE_DOWNLOAD] = bytes }
    }

    suspend fun clearPendingLargeDownload() {
        context.appDataStore.edit { it.remove(KEY_PENDING_LARGE_DOWNLOAD) }
    }

    val naptanHash: Flow<String?> = context.appDataStore.data.map { it[KEY_NAPTAN_HASH] }
    val naptanImported: Flow<Boolean> = context.appDataStore.data.map { it[KEY_NAPTAN_IMPORTED] ?: false }
    val lastNaptanSyncEpoch: Flow<Long?> = context.appDataStore.data.map { it[KEY_LAST_SYNC] }

    suspend fun getNaptanHashOnce(): String? = naptanHash.first()

    suspend fun isNaptanImported(): Boolean = naptanImported.first()

    val lastWidgetDataRefreshEpoch: Flow<Long?> =
        context.appDataStore.data.map { prefs ->
            prefs[KEY_LAST_WIDGET_REFRESH]
        }

    suspend fun getLastWidgetDataRefreshOnce(): Long? = lastWidgetDataRefreshEpoch.first()

    suspend fun setLastWidgetDataRefresh(epochMs: Long) {
        context.appDataStore.edit { it[KEY_LAST_WIDGET_REFRESH] = epochMs }
    }

    private val widgetActionToken: Flow<String> =
        context.appDataStore.data.map { prefs ->
            prefs[KEY_WIDGET_ACTION_TOKEN].orEmpty()
        }

    val showCancelledBuses: Flow<Boolean> =
        context.appDataStore.data.map { prefs ->
            prefs[KEY_SHOW_CANCELLED] ?: true
        }

    suspend fun getShowCancelledBusesOnce(): Boolean = showCancelledBuses.first()

    suspend fun setShowCancelledBuses(show: Boolean) {
        context.appDataStore.edit { it[KEY_SHOW_CANCELLED] = show }
    }

    val showTerminatingBuses: Flow<Boolean> =
        context.appDataStore.data.map { prefs ->
            prefs[KEY_SHOW_TERMINATING] ?: false
        }

    suspend fun getShowTerminatingBusesOnce(): Boolean = showTerminatingBuses.first()

    suspend fun setShowTerminatingBuses(show: Boolean) {
        context.appDataStore.edit { it[KEY_SHOW_TERMINATING] = show }
    }

    /** Fraction of the stop screen given to the arrivals board (0.2..0.8), shared by all stops. */
    val stopPanelSplit: Flow<Float> =
        context.appDataStore.data.map { prefs ->
            (prefs[KEY_STOP_PANEL_SPLIT] ?: DEFAULT_STOP_PANEL_SPLIT).coerceIn(
                AppConstants.MIN_STOP_PANEL_SPLIT,
                AppConstants.MAX_STOP_PANEL_SPLIT,
            )
        }

    /** Secret included in our own widget broadcasts so other apps cannot spoof them. */
    suspend fun getOrCreateWidgetActionToken(): String =
        tokenMutex.withLock {
            val existing = widgetActionToken.first()
            if (existing.isNotBlank()) {
                existing
            } else {
                val token = java.util.UUID.randomUUID().toString()
                context.appDataStore.edit { it[KEY_WIDGET_ACTION_TOKEN] = token }
                token
            }
        }

    suspend fun setStopPanelSplit(value: Float) {
        context.appDataStore.edit {
            it[KEY_STOP_PANEL_SPLIT] =
                value.coerceIn(AppConstants.MIN_STOP_PANEL_SPLIT, AppConstants.MAX_STOP_PANEL_SPLIT)
        }
    }

    val appColorTheme: Flow<AppColorTheme> =
        context.appDataStore.data.map { prefs ->
            AppColorTheme.fromKey(prefs[KEY_APP_THEME])
        }

    suspend fun setAppColorTheme(theme: AppColorTheme) {
        context.appDataStore.edit { it[KEY_APP_THEME] = theme.key }
    }

    val naptanInterval: Flow<NaptanInterval> =
        context.appDataStore.data.map { prefs ->
            NaptanInterval.fromKey(prefs[KEY_NAPTAN_INTERVAL])
        }

    suspend fun getNaptanIntervalOnce(): NaptanInterval = naptanInterval.first()

    suspend fun setNaptanInterval(interval: NaptanInterval) {
        context.appDataStore.edit { it[KEY_NAPTAN_INTERVAL] = interval.key }
    }

    val maxStopsOnMap: Flow<Int> =
        context.appDataStore.data.map { prefs ->
            prefs[KEY_MAX_STOPS] ?: DEFAULT_MAX_STOPS
        }

    suspend fun getMaxStopsOnce(): Int = maxStopsOnMap.first()

    suspend fun setMaxStops(value: Int) {
        context.appDataStore.edit { it[KEY_MAX_STOPS] = value.coerceIn(MIN_MAX_STOPS, MAX_MAX_STOPS) }
    }

    /** 0 means never; otherwise minutes between automatic arrivals refreshes. */
    val arrivalRefreshMinutes: Flow<Int> =
        context.appDataStore.data.map { prefs ->
            prefs[KEY_ARRIVAL_REFRESH] ?: DEFAULT_ARRIVAL_REFRESH_MINUTES
        }

    suspend fun getArrivalRefreshMinutesOnce(): Int = arrivalRefreshMinutes.first()

    suspend fun setArrivalRefreshMinutes(minutes: Int) {
        context.appDataStore.edit {
            it[KEY_ARRIVAL_REFRESH] = minutes.coerceIn(0, AppConstants.MAX_ARRIVAL_REFRESH_MINUTES)
        }
    }

    suspend fun setNaptanState(
        hash: String,
        imported: Boolean,
        epochMs: Long,
    ) {
        context.appDataStore.edit {
            it[KEY_NAPTAN_HASH] = hash
            it[KEY_NAPTAN_IMPORTED] = imported
            it[KEY_LAST_SYNC] = epochMs
        }
    }

    private companion object {
        /** Shared across instances; a stale token would silently break widget alarms. */
        private val tokenMutex = Mutex()

        const val DEFAULT_STOP_PANEL_SPLIT = 0.5f
        const val DEFAULT_MAX_STOPS = AppConstants.DEFAULT_STOPS_ON_MAP
        const val MIN_MAX_STOPS = AppConstants.MIN_STOPS_ON_MAP
        const val MAX_MAX_STOPS = AppConstants.MAX_STOPS_ON_MAP
        const val DEFAULT_ARRIVAL_REFRESH_MINUTES = 5

        val KEY_NAPTAN_AREAS = stringPreferencesKey("naptan_areas")
        val KEY_PENDING_LARGE_DOWNLOAD = longPreferencesKey("pending_large_download_bytes")
        val KEY_NAPTAN_HASH = stringPreferencesKey("naptan_hash")
        val KEY_NAPTAN_IMPORTED = booleanPreferencesKey("naptan_imported")
        val KEY_LAST_SYNC = longPreferencesKey("last_naptan_sync")
        val KEY_LAST_WIDGET_REFRESH = longPreferencesKey("last_widget_data_refresh")
        val KEY_WIDGET_ACTION_TOKEN = stringPreferencesKey("widget_action_token")
        val KEY_SHOW_CANCELLED = booleanPreferencesKey("show_cancelled_buses")
        val KEY_SHOW_TERMINATING = booleanPreferencesKey("show_terminating_buses")
        val KEY_STOP_PANEL_SPLIT = floatPreferencesKey("stop_panel_split")
        val KEY_APP_THEME = stringPreferencesKey("app_color_theme")
        val KEY_NAPTAN_INTERVAL = stringPreferencesKey("naptan_interval")
        val KEY_MAX_STOPS = intPreferencesKey("max_stops_on_map")
        val KEY_ARRIVAL_REFRESH = intPreferencesKey("arrival_refresh_minutes")
    }
}

private val Context.widgetDataStore: DataStore<Preferences> by preferencesDataStore(name = "widget_prefs")

/** Styling and ordering written together when the user saves a widget. */
data class WidgetConfig(
    val stopIds: List<String>,
    val colorMode: String,
    val opacity: Int,
    val loop: Boolean = true,
    val index: Int = 0,
    val routeFilter: Set<String> = emptySet(),
)

/**
 * Per-widget configuration: the ordered list of favourite stop AtcoCodes to show,
 * the styling choices, and which stop is currently displayed.
 */
class WidgetPreferences(private val context: Context) {
    fun stopIds(appWidgetId: Int): Flow<List<String>> =
        context.widgetDataStore.data.map { prefs ->
            prefs[stringPreferencesKey(stopsKey(appWidgetId))]
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList()
        }

    suspend fun getStopIds(appWidgetId: Int): List<String> = stopIds(appWidgetId).first()

    suspend fun getColorMode(appWidgetId: Int): String =
        context.widgetDataStore.data.map { it[stringPreferencesKey(colorKey(appWidgetId))] ?: "system" }.first()

    suspend fun getOpacity(appWidgetId: Int): Int =
        context.widgetDataStore.data.map { it[intPreferencesKey(opacityKey(appWidgetId))] ?: 50 }.first()

    suspend fun getCurrentIndex(appWidgetId: Int): Int =
        context.widgetDataStore.data.map { it[intPreferencesKey(indexKey(appWidgetId))] ?: 0 }.first()

    suspend fun setCurrentIndex(
        appWidgetId: Int,
        index: Int,
    ) {
        context.widgetDataStore.edit { it[intPreferencesKey(indexKey(appWidgetId))] = index }
    }

    fun loopForWidget(appWidgetId: Int): Flow<Boolean> =
        context.widgetDataStore.data.map { prefs ->
            prefs[booleanPreferencesKey(loopKey(appWidgetId))] ?: true
        }

    suspend fun getLoopForWidget(appWidgetId: Int): Boolean = loopForWidget(appWidgetId).first()

    /** Empty means show every route; otherwise only these line numbers are displayed. */
    suspend fun getRouteFilter(appWidgetId: Int): Set<String> =
        context.widgetDataStore.data
            .map { prefs ->
                prefs[stringPreferencesKey(routeFilterKey(appWidgetId))]
                    ?.split(',')
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.toSet()
                    ?: emptySet()
            }.first()

    suspend fun saveWidgetConfig(
        appWidgetId: Int,
        config: WidgetConfig,
    ) {
        context.widgetDataStore.edit {
            it[stringPreferencesKey(stopsKey(appWidgetId))] = config.stopIds.joinToString(",")
            it[stringPreferencesKey(colorKey(appWidgetId))] = config.colorMode
            it[intPreferencesKey(opacityKey(appWidgetId))] = config.opacity
            it[booleanPreferencesKey(loopKey(appWidgetId))] = config.loop
            it[intPreferencesKey(indexKey(appWidgetId))] = config.index
            it[stringPreferencesKey(routeFilterKey(appWidgetId))] = config.routeFilter.joinToString(",")
        }
    }

    suspend fun clearWidget(appWidgetId: Int) {
        context.widgetDataStore.edit {
            it.remove(stringPreferencesKey(stopsKey(appWidgetId)))
            it.remove(stringPreferencesKey(colorKey(appWidgetId)))
            it.remove(intPreferencesKey(opacityKey(appWidgetId)))
            it.remove(booleanPreferencesKey(loopKey(appWidgetId)))
            it.remove(intPreferencesKey(indexKey(appWidgetId)))
            it.remove(stringPreferencesKey(routeFilterKey(appWidgetId)))
        }
    }

    private fun stopsKey(id: Int) = "widget_stops_$id"

    private fun colorKey(id: Int) = "widget_color_$id"

    private fun opacityKey(id: Int) = "widget_opacity_$id"

    private fun loopKey(id: Int) = "widget_loop_$id"

    private fun indexKey(id: Int) = "widget_index_$id"

    private fun routeFilterKey(id: Int) = "widget_route_filter_$id"
}
