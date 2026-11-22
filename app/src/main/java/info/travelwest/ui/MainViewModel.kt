package info.travelwest.ui

import android.app.Application
import android.location.Location
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import info.travelwest.data.local.AppColorTheme
import info.travelwest.data.local.NaptanInterval
import info.travelwest.data.model.BusOnMap
import info.travelwest.data.model.StopArrivals
import info.travelwest.data.model.StopPointEntity
import info.travelwest.data.model.vehiclesByLine
import info.travelwest.data.repository.AppGraph
import info.travelwest.data.repository.NaptanSyncResult
import info.travelwest.data.repository.TravelRepository
import info.travelwest.worker.NaptanSyncWorker
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Persisted for the lifetime of the app so opening a stop does not reset the main map. */
data class MapCamera(val latitude: Double, val longitude: Double, val zoom: Double)

data class MainUiState(
    val isInitializing: Boolean = true,
    val stops: List<StopPointEntity> = emptyList(),
    val searchResults: List<StopPointEntity> = emptyList(),
    val selectedStop: StopPointEntity? = null,
    val board: StopArrivals? = null,
    val buses: List<BusOnMap> = emptyList(),
    val favouriteCodes: Set<String> = emptySet(),
    val favouriteStops: List<StopPointEntity> = emptyList(),
    val isLoadingBoard: Boolean = false,
    val error: String? = null,
    val statusMessage: String? = null,
    val recenterToken: Int = 0,
    val now: Long = System.currentTimeMillis(),
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository: TravelRepository = AppGraph.repository(application)
    private val appPreferences = AppGraph.appPreferences(application)
    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    val lastNaptanSyncEpoch: StateFlow<Long?> = repository.lastNaptanSyncEpoch.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        null,
    )

    val showCancelledBuses: StateFlow<Boolean> = appPreferences.showCancelledBuses.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        true,
    )

    val showTerminatingBuses: StateFlow<Boolean> = appPreferences.showTerminatingBuses.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        false,
    )

    val stopPanelSplit: StateFlow<Float> = appPreferences.stopPanelSplit.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        0.5f,
    )

    val appColorTheme: StateFlow<AppColorTheme> = appPreferences.appColorTheme.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        AppColorTheme.TRAVELWEST,
    )

    val naptanInterval: StateFlow<NaptanInterval> = appPreferences.naptanInterval.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        NaptanInterval.MONTHLY,
    )

    val maxStopsOnMap: StateFlow<Int> = appPreferences.maxStopsOnMap.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        1000,
    )

    val arrivalRefreshMinutes: StateFlow<Int> = appPreferences.arrivalRefreshMinutes.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        5,
    )

    private var pollingJob: Job? = null
    private var currentStopCode: String? = null

    init {
        // Tick the clock so countdowns keep moving between data refreshes.
        viewModelScope.launch {
            while (isActive) {
                delay(10_000L)
                _uiState.update { it.copy(now = System.currentTimeMillis()) }
            }
        }
        viewModelScope.launch {
            val result = runCatching { repository.initialize() }
            _uiState.update {
                it.copy(
                    isInitializing = false,
                    error = result.exceptionOrNull()?.message,
                )
            }
            // The map usually reported its bounds before the first-run import finished.
            // Reload them now so stops appear without a manual refresh.
            lastBounds?.let { loadStopsInBounds(it[0], it[1], it[2], it[3]) }
        }
        viewModelScope.launch {
            repository.favourites.collect { favourites ->
                val stops = repository.favouriteStops()
                _uiState.update {
                    it.copy(
                        favouriteCodes = favourites.map { f -> f.atcoCode }.toSet(),
                        favouriteStops = stops,
                    )
                }
            }
        }
    }

    private var boundsRequestId = 0
    private var lastBounds: DoubleArray? = null

    fun loadStopsInBounds(minLat: Double, maxLat: Double, minLon: Double, maxLon: Double) {
        lastBounds = doubleArrayOf(minLat, maxLat, minLon, maxLon)
        val requestId = ++boundsRequestId
        viewModelScope.launch {
            val stops = runCatching { repository.stopsInBounds(minLat, maxLat, minLon, maxLon) }
                .getOrDefault(emptyList())
            // Ignore a slower response for an older viewport.
            if (requestId == boundsRequestId) {
                _uiState.update { it.copy(stops = stops) }
            }
        }
    }

    fun search(query: String) {
        viewModelScope.launch {
            val results = if (query.isBlank()) emptyList() else repository.searchStops(query)
            _uiState.update { it.copy(searchResults = results) }
        }
    }

    fun clearSearch() = _uiState.update { it.copy(searchResults = emptyList()) }

    /** Opens a stop: shows cached data immediately, then refreshes and starts polling. */
    fun selectStop(stopCode: String) = viewModelScope.launch {
        pollingJob?.cancel()
        currentStopCode = stopCode
        val stop = repository.stop(stopCode)
        _uiState.update { it.copy(selectedStop = stop, isLoadingBoard = true, error = null) }
        runCatching { repository.cachedBoard(stopCode) }
            .getOrNull()
            ?.let { cached -> _uiState.update { it.copy(board = filterBoard(cached)) } }
        refreshBoard()
        startPolling(stopCode)
    }

    fun closeStop() {
        pollingJob?.cancel()
        currentStopCode = null
        _uiState.update { it.copy(selectedStop = null, board = null, buses = emptyList()) }
    }

    private fun startPolling(stopCode: String) {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            val minutes = appPreferences.getArrivalRefreshMinutesOnce()
            if (minutes == 0) return@launch // Never
            while (isActive && currentStopCode == stopCode) {
                delay(minutes * 60_000L)
                refreshBoard()
            }
        }
    }

    fun setShowCancelledBuses(show: Boolean) = viewModelScope.launch {
        appPreferences.setShowCancelledBuses(show)
    }

    fun setShowTerminatingBuses(show: Boolean) = viewModelScope.launch {
        appPreferences.setShowTerminatingBuses(show)
    }

    fun setStopPanelSplit(split: Float) = viewModelScope.launch {
        appPreferences.setStopPanelSplit(split)
    }

    fun setAppColorTheme(theme: AppColorTheme) = viewModelScope.launch {
        appPreferences.setAppColorTheme(theme)
    }

    fun setArrivalRefreshMinutes(minutes: Int) = viewModelScope.launch {
        appPreferences.setArrivalRefreshMinutes(minutes)
        currentStopCode?.let { startPolling(it) }
    }

    fun setMaxStopsOnMap(value: Int) = viewModelScope.launch {
        appPreferences.setMaxStops(value)
        lastBounds?.let { loadStopsInBounds(it[0], it[1], it[2], it[3]) }
    }

    fun setNaptanInterval(interval: NaptanInterval) = viewModelScope.launch {
        appPreferences.setNaptanInterval(interval)
        NaptanSyncWorker.ensureScheduled(getApplication())
    }

    fun refreshBoard() = viewModelScope.launch {
        val stopCode = currentStopCode ?: return@launch
        _uiState.update { it.copy(isLoadingBoard = true) }
        val result = repository.refreshArrivals(stopCode)
        result.onSuccess { rawBoard ->
            val board = filterBoard(rawBoard)
            _uiState.update { it.copy(board = board, isLoadingBoard = false, error = null) }
            refreshBuses(board, stopCode)
        }.onFailure { error ->
            _uiState.update { it.copy(isLoadingBoard = false, error = error.message) }
        }
    }

    private suspend fun filterBoard(board: StopArrivals): StopArrivals {
        val showTerminating = appPreferences.showTerminatingBuses.first()
        val showCancelled = appPreferences.showCancelledBuses.first()
        return board.copy(
            arrivals = board.arrivals.filter { arrival ->
                (showTerminating || !arrival.terminatesHere) &&
                    (showCancelled || !arrival.isCancelled)
            },
        )
    }

    private suspend fun refreshBuses(board: StopArrivals, stopCode: String) {
        // Only request buses whose vehicle IDs appear in this stop's RTI predictions.
        val vehicleIdsByLine = vehiclesByLine(board.arrivals)
        if (vehicleIdsByLine.isEmpty()) {
            _uiState.update { it.copy(buses = emptyList()) }
            return
        }
        val buses = runCatching { repository.busLocations(stopCode, vehicleIdsByLine) }.getOrDefault(emptyList())
        _uiState.update { it.copy(buses = buses) }
    }

    fun toggleFavourite(stopCode: String) = viewModelScope.launch {
        repository.toggleFavourite(stopCode)
    }

    fun reorderFavourites(orderedCodes: List<String>) = viewModelScope.launch {
        repository.reorderFavourites(orderedCodes)
    }

    fun syncNaptanNow() = viewModelScope.launch {
        _uiState.update { it.copy(statusMessage = "Checking for stop data updates…") }
        val result = runCatching { repository.syncNaptanFromNetwork() }
        val message = result.getOrNull().let { syncResult ->
            when (syncResult) {
                NaptanSyncResult.UPDATED -> "Stop data updated."
                NaptanSyncResult.UNCHANGED -> "Stop data is already up to date."
                null -> "Update failed: ${result.exceptionOrNull()?.message ?: "unknown error"}"
            }
        }
        _uiState.update { it.copy(statusMessage = message, isInitializing = false) }
        if (result.getOrNull() == NaptanSyncResult.UPDATED) {
            lastBounds?.let { loadStopsInBounds(it[0], it[1], it[2], it[3]) }
        }
    }

    fun useLocation(location: Location?) {
        location?.let {
            _uiState.update { state -> state.copy(recenterToken = state.recenterToken + 1) }
        }
    }

    fun recenter() = _uiState.update { it.copy(recenterToken = it.recenterToken + 1) }

    var mainMapCamera: MapCamera? = null
        private set

    fun saveMainMapCamera(latitude: Double, longitude: Double, zoom: Double) {
        mainMapCamera = MapCamera(latitude, longitude, zoom)
    }
}
