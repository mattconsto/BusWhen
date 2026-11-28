package info.travelwest.ui

import android.app.Application
import android.location.Location
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import info.travelwest.AppConstants
import info.travelwest.data.local.AppColorTheme
import info.travelwest.data.local.NaptanInterval
import info.travelwest.data.model.ArrivalInfo
import info.travelwest.data.model.BusOnMap
import info.travelwest.data.model.RouteData
import info.travelwest.data.model.StopArrivals
import info.travelwest.data.model.StopPointEntity
import info.travelwest.data.model.latestLiveEpochByLine
import info.travelwest.data.model.liveServiceDates
import info.travelwest.data.model.occursOn
import info.travelwest.data.model.vehiclesByLine
import info.travelwest.data.model.withTimetableDestination
import info.travelwest.data.repository.AppGraph
import info.travelwest.data.repository.DayDirection
import info.travelwest.data.repository.NaptanSyncResult
import info.travelwest.data.repository.TravelRepository
import info.travelwest.data.repository.adjacentServiceDate
import info.travelwest.ui.util.naturalStopOrder
import info.travelwest.widget.TravelWestWidgetUpdater
import info.travelwest.worker.NaptanSyncWorker
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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
    val equivalentStops: List<StopPointEntity> = emptyList(),
    val board: StopArrivals? = null,
    val buses: List<BusOnMap> = emptyList(),
    val routeData: RouteData? = null,
    val timetabledArrivals: List<ArrivalInfo> = emptyList(),
    val timetableDate: java.time.LocalDate = java.time.LocalDate.now(),
    val lastLiveEpochByLine: Map<String, Long> = emptyMap(),
    val liveServiceDates: Set<java.time.LocalDate> = emptySet(),
    val favouriteCodes: Set<String> = emptySet(),
    val favouriteStops: List<StopPointEntity> = emptyList(),
    val stopLines: Map<String, List<String>> = emptyMap(),
    val isLoadingBoard: Boolean = false,
    val error: String? = null,
    val statusMessage: String? = null,
    val recenterToken: Int = 0,
    val now: Long = System.currentTimeMillis(),
)

/** Owns screen state so rotation does not refetch the feeds. */
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val repository: TravelRepository = AppGraph.repository(application)
    private val appPreferences = AppGraph.appPreferences(application)
    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()
    private val lineJobs = mutableMapOf<String, Job>()

    /** Loads line numbers only for stops a screen is about to show. */
    val ensureStopLines: (List<String>) -> Unit = { codes ->
        codes
            .distinct()
            .filterNot { _uiState.value.stopLines.containsKey(it) }
            .filterNot { lineJobs[it]?.isActive == true }
            .forEach { code ->
                lineJobs[code] =
                    viewModelScope.launch {
                        val lines = runCatching { repository.getStopLines(code) }.getOrDefault(emptyList())
                        _uiState.update { it.copy(stopLines = it.stopLines + (code to lines)) }
                        lineJobs.remove(code)
                    }
            }
    }

    val pendingLargeDownloadBytes: StateFlow<Long?> =
        appPreferences.pendingLargeDownloadBytes.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(AppConstants.FLOW_SUBSCRIPTION_TIMEOUT_MS),
            null,
        )

    val naptanAreas: StateFlow<String> =
        appPreferences.naptanAreas.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(AppConstants.FLOW_SUBSCRIPTION_TIMEOUT_MS),
            AppConstants.DEFAULT_NAPTAN_AREAS,
        )

    fun setNaptanAreas(areas: String) =
        viewModelScope.launch {
            appPreferences.setNaptanAreas(areas)
        }

    fun dismissLargeNaptanDownload() =
        viewModelScope.launch {
            appPreferences.clearPendingLargeDownload()
        }

    fun confirmLargeNaptanDownload() =
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "Downloading stop data…") }
            val result = runCatching { repository.syncNaptanFromNetwork(allowLarge = true) }
            val message =
                when (result.getOrNull()) {
                    NaptanSyncResult.UPDATED -> "Stop data updated."
                    NaptanSyncResult.UNCHANGED -> "Stop data is already up to date."
                    NaptanSyncResult.NEEDS_CONFIRMATION, null ->
                        "Update failed: ${result.exceptionOrNull()?.message ?: "unknown error"}"
                }
            _uiState.update { it.copy(statusMessage = message) }
            if (result.getOrNull() == NaptanSyncResult.UPDATED) {
                lastBounds?.let { loadStopsInBounds(it[0], it[1], it[2], it[3]) }
            }
        }

    val lastNaptanSyncEpoch: StateFlow<Long?> =
        repository.lastNaptanSyncEpoch.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(AppConstants.FLOW_SUBSCRIPTION_TIMEOUT_MS),
            null,
        )

    val showCancelledBuses: StateFlow<Boolean> =
        appPreferences.showCancelledBuses.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(AppConstants.FLOW_SUBSCRIPTION_TIMEOUT_MS),
            true,
        )

    val showTerminatingBuses: StateFlow<Boolean> =
        appPreferences.showTerminatingBuses.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(AppConstants.FLOW_SUBSCRIPTION_TIMEOUT_MS),
            false,
        )

    val stopPanelSplit: StateFlow<Float> =
        appPreferences.stopPanelSplit.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(AppConstants.FLOW_SUBSCRIPTION_TIMEOUT_MS),
            0.5f,
        )

    val appColorTheme: StateFlow<AppColorTheme> =
        appPreferences.appColorTheme.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(AppConstants.FLOW_SUBSCRIPTION_TIMEOUT_MS),
            AppColorTheme.TRAVELWEST,
        )

    val naptanInterval: StateFlow<NaptanInterval> =
        appPreferences.naptanInterval.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(AppConstants.FLOW_SUBSCRIPTION_TIMEOUT_MS),
            NaptanInterval.MONTHLY,
        )

    val maxStopsOnMap: StateFlow<Int> =
        appPreferences.maxStopsOnMap.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(AppConstants.FLOW_SUBSCRIPTION_TIMEOUT_MS),
            AppConstants.DEFAULT_STOPS_ON_MAP,
        )

    val arrivalRefreshMinutes: StateFlow<Int> =
        appPreferences.arrivalRefreshMinutes.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(AppConstants.FLOW_SUBSCRIPTION_TIMEOUT_MS),
            5,
        )

    private var pollingJob: Job? = null
    private var currentStopCode: String? = null

    /** Tracks calendar-day changes so the timetable rolls over promptly at midnight. */
    private var lastHandledDate: java.time.LocalDate = java.time.LocalDate.now()

    /** An explicit date choice from the date picker is never auto-advanced. */
    private var timetableDateManuallySet = false

    init {
        // Tick the clock so countdowns keep moving between data refreshes.
        viewModelScope.launch {
            while (isActive) {
                delay(AppConstants.CLOCK_TICK_MS)
                val today = java.time.LocalDate.now()
                if (today != lastHandledDate) {
                    lastHandledDate = today
                    timetableDateManuallySet = false
                    _uiState.update { it.copy(timetableDate = today) }
                    if (currentStopCode != null) refreshBoard()
                }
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
    private var searchRequestId = 0
    private var lastBounds: DoubleArray? = null

    fun loadStopsInBounds(
        minLat: Double,
        maxLat: Double,
        minLon: Double,
        maxLon: Double,
    ) {
        lastBounds = doubleArrayOf(minLat, maxLat, minLon, maxLon)
        val requestId = ++boundsRequestId
        viewModelScope.launch {
            val stops =
                runCatching { repository.stopsInBounds(minLat, maxLat, minLon, maxLon) }
                    .getOrDefault(emptyList())
            // Ignore a slower response for an older viewport.
            if (requestId == boundsRequestId) {
                _uiState.update { it.copy(stops = stops) }
            }
        }
    }

    fun search(query: String) {
        val requestId = ++searchRequestId
        val bounds = lastBounds
        viewModelScope.launch {
            val results = if (query.isBlank()) emptyList() else repository.searchStops(query)
            // Stops already on screen are the most likely target, so show them first.
            val ordered =
                if (bounds == null) {
                    results.sortedWith(naturalStopOrder)
                } else {
                    results.sortedWith(
                        compareByDescending<StopPointEntity> { stop ->
                            stop.latitude in bounds[0]..bounds[1] &&
                                stop.longitude in bounds[2]..bounds[3]
                        }.then(naturalStopOrder),
                    )
                }
            if (requestId == searchRequestId) _uiState.update { it.copy(searchResults = ordered) }
        }
    }

    fun clearSearch() = _uiState.update { it.copy(searchResults = emptyList()) }

    /** Opens a stop: shows cached data immediately, then refreshes and starts polling. */
    fun selectStop(stopCode: String) =
        viewModelScope.launch {
            pollingJob?.cancel()
            currentStopCode = stopCode
            timetableDateManuallySet = false
            val stop = repository.stop(stopCode)
            _uiState.update {
                it.copy(
                    selectedStop = stop,
                    equivalentStops = emptyList(),
                    isLoadingBoard = true,
                    error = null,
                    timetableDate = java.time.LocalDate.now(),
                    timetabledArrivals = emptyList(),
                    lastLiveEpochByLine = emptyMap(),
                    liveServiceDates = emptySet(),
                )
            }
            runCatching { repository.cachedBoard(stopCode, selectedDate = _uiState.value.timetableDate) }
                .getOrNull()
                ?.let { cached ->
                    if (currentStopCode == stopCode) {
                        _uiState.update { it.copy(board = filterBoard(cached, _uiState.value.timetableDate)) }
                    }
                }
            val refreshJob = refreshBoard()
            startPolling(stopCode)
            loadOptionalStopExtras(stopCode, refreshJob)
            loadEquivalentStops(stopCode)
        }

    /** Finds the nearby direction/bay variants offered by the stop screen's switch action. */
    private suspend fun loadEquivalentStops(stopCode: String) {
        val stops =
            runCatching { repository.nearbyEquivalentStops(stopCode) }
                .getOrDefault(emptyList())
        if (currentStopCode == stopCode) _uiState.update { it.copy(equivalentStops = stops) }
    }

    /** Route data is optional: failures leave the board and map working normally. */
    private fun loadOptionalStopExtras(
        stopCode: String,
        refreshJob: Job? = null,
    ) = viewModelScope.launch {
        // The live refresh sets the per-line cutoffs used by the timetable.
        refreshJob?.join()
        val routes =
            runCatching { repository.getRouteData(stopCode) }
                .getOrDefault(RouteData(emptyList()))
        if (currentStopCode == stopCode) {
            _uiState.update { it.copy(routeData = routes) }
            // Routes arrive after the first timetable load; persist the destination-backed
            // headsigns now so the widget picks them up too.
            val state = _uiState.value
            loadTimetable(stopCode, state.timetableDate, state.lastLiveEpochByLine)
            // The persisted rows may have changed; show them without another fetch.
            runCatching { repository.cachedBoard(stopCode, selectedDate = _uiState.value.timetableDate) }
                .getOrNull()
                ?.let { board -> _uiState.update { it.copy(board = filterBoard(board, state.timetableDate)) } }
        }
    }

    /** Loads the selected day's timetable after each line's last live prediction. */
    private suspend fun loadTimetable(
        stopCode: String,
        date: java.time.LocalDate,
        afterByLine: Map<String, Long>,
    ): List<ArrivalInfo> {
        // For today, no route may show departures that have already left, even when
        // that route has no live prediction at all.
        val now = System.currentTimeMillis()
        val isToday = date == java.time.LocalDate.now()
        val effectiveAfter =
            if (isToday) {
                afterByLine.mapValues { (_, epoch) -> maxOf(epoch, now) }
            } else {
                emptyMap()
            }
        val timetabled =
            runCatching {
                repository.getTimetabledArrivals(stopCode, date, effectiveAfter)
            }.getOrDefault(emptyList())
                .let { rows ->
                    if (isToday) rows.filter { (it.scheduledEpochMs ?: 0L) >= now } else rows
                }
        val routes = _uiState.value.routeData?.routes.orEmpty()
        val enriched = timetabled.map { it.withTimetableDestination(routes, stopCode) }
        if (currentStopCode == stopCode && _uiState.value.timetableDate == date) {
            runCatching { repository.saveTimetabledArrivals(stopCode, enriched) }
            _uiState.update { it.copy(timetabledArrivals = enriched) }
        }
        return enriched
    }

    /** Date the day link would open, or null when there is nothing in either direction. */
    val adjacentDate: (DayDirection) -> java.time.LocalDate? = { direction ->
        val state = _uiState.value
        adjacentServiceDate(state.timetableDate, direction, state.liveServiceDates, repository.timetableEntries)
    }

    val jumpDays: (DayDirection) -> Unit = { direction ->
        adjacentDate(direction)?.let { setTimetableDate(it) }
    }

    fun setTimetableDate(date: java.time.LocalDate) =
        viewModelScope.launch {
            val stopCode = currentStopCode ?: return@launch
            timetableDateManuallySet = true
            _uiState.update { it.copy(timetableDate = date) }
            loadTimetable(stopCode, date, _uiState.value.lastLiveEpochByLine)
            // Changing the date never needs a fresh RTI fetch; countdowns come from cache.
            val cached =
                runCatching { repository.cachedBoard(stopCode, selectedDate = _uiState.value.timetableDate) }
                    .getOrNull()
                    ?.let { filterBoard(it, date) }
            if (cached != null) {
                _uiState.update { it.copy(board = cached) }
            }
        }

    fun closeStop() {
        pollingJob?.cancel()
        currentStopCode = null
        _uiState.update {
            it.copy(
                selectedStop = null,
                equivalentStops = emptyList(),
                board = null,
                buses = emptyList(),
                routeData = null,
                timetabledArrivals = emptyList(),
                isLoadingBoard = false,
            )
        }
    }

    private fun startPolling(stopCode: String) {
        pollingJob?.cancel()
        pollingJob =
            viewModelScope.launch {
                val minutes = appPreferences.getArrivalRefreshMinutesOnce()
                if (minutes == 0) return@launch // Never
                while (isActive && currentStopCode == stopCode) {
                    delay(minutes * AppConstants.MINUTE_MS)
                    refreshBoard()
                }
            }
    }

    fun setShowCancelledBuses(show: Boolean) =
        viewModelScope.launch {
            appPreferences.setShowCancelledBuses(show)
            TravelWestWidgetUpdater.updateAll(getApplication())
        }

    fun setShowTerminatingBuses(show: Boolean) =
        viewModelScope.launch {
            appPreferences.setShowTerminatingBuses(show)
            TravelWestWidgetUpdater.updateAll(getApplication())
        }

    fun setStopPanelSplit(split: Float) =
        viewModelScope.launch {
            appPreferences.setStopPanelSplit(split)
        }

    fun setAppColorTheme(theme: AppColorTheme) =
        viewModelScope.launch {
            appPreferences.setAppColorTheme(theme)
        }

    fun setArrivalRefreshMinutes(minutes: Int) =
        viewModelScope.launch {
            appPreferences.setArrivalRefreshMinutes(minutes)
            currentStopCode?.let { startPolling(it) }
        }

    fun setMaxStopsOnMap(value: Int) =
        viewModelScope.launch {
            appPreferences.setMaxStops(value)
            lastBounds?.let { loadStopsInBounds(it[0], it[1], it[2], it[3]) }
        }

    fun setNaptanInterval(interval: NaptanInterval) =
        viewModelScope.launch {
            appPreferences.setNaptanInterval(interval)
            NaptanSyncWorker.ensureScheduled(getApplication())
        }

    fun refreshBoard(force: Boolean = false) =
        viewModelScope.launch {
            val stopCode = currentStopCode ?: return@launch
            _uiState.update { it.copy(isLoadingBoard = true) }
            val result = repository.refreshArrivals(stopCode, force = force)
            result.onSuccess { rawBoard ->
                if (currentStopCode != stopCode) return@onSuccess
                val lastLiveByLine = latestLiveEpochByLine(rawBoard.arrivals)
                val liveDates = liveServiceDates(rawBoard.arrivals)
                val today = java.time.LocalDate.now()
                val date = _uiState.value.timetableDate
                // A past date must show its whole published day, not be filtered by today's
                // last live prediction. Only "today" uses that cutoff.
                loadTimetable(stopCode, date, lastLiveByLine)
                // Advance only when the published timetable has no service at all today, and
                // never override a date the user picked. Just-gone-midnight always has a
                // service (e.g. 00:09), so it stays on today instead of duplicating it 24h later.
                val automaticDate = date == today && !timetableDateManuallySet
                val noServiceToday = today !in liveDates && repository.nextTimetableDate(date) != date
                if (automaticDate && noServiceToday) {
                    val next =
                        adjacentServiceDate(date, DayDirection.NEXT, liveDates, repository.timetableEntries)
                            ?: repository.nextTimetableDate(date.plusDays(1))
                    if (currentStopCode == stopCode) {
                        _uiState.update { it.copy(timetableDate = next) }
                        loadTimetable(stopCode, next, emptyMap())
                    }
                }
                // Re-read cache so the board includes the timetable we just persisted.
                val board =
                    filterBoard(
                        runCatching {
                            repository.cachedBoard(stopCode, selectedDate = _uiState.value.timetableDate)
                        }.getOrDefault(rawBoard),
                        date,
                    )
                _uiState.update {
                    it.copy(
                        board = board,
                        isLoadingBoard = false,
                        error = null,
                        lastLiveEpochByLine = lastLiveByLine,
                        liveServiceDates = liveDates,
                    )
                }
                // Map buses come from the unfiltered RTI board: "show terminating buses"
                // is a display choice, but a terminating bus is still moving on the map.
                refreshBuses(rawBoard, stopCode)
                // We may just have re-persisted today's timetable after a date rollover.
                TravelWestWidgetUpdater.updateAll(getApplication())
            }.onFailure { error ->
                if (currentStopCode == stopCode) {
                    _uiState.update { it.copy(isLoadingBoard = false, error = error.message) }
                }
            }
        }

    /** Shows only arrivals whose actual time falls on the selected date. */
    private suspend fun filterBoard(
        board: StopArrivals,
        date: java.time.LocalDate,
    ): StopArrivals {
        val showTerminating = appPreferences.showTerminatingBuses.first()
        val showCancelled = appPreferences.showCancelledBuses.first()
        return board.copy(
            arrivals =
                board.arrivals.filter { arrival ->
                    val rightDate = arrival.occursOn(date)
                    val allowed =
                        (showTerminating || !arrival.terminatesHere) &&
                            (showCancelled || !arrival.isCancelled)
                    rightDate && allowed
                },
        )
    }

    private suspend fun refreshBuses(
        board: StopArrivals,
        stopCode: String,
    ) {
        // Only request buses whose vehicle IDs appear in this stop's RTI predictions.
        val vehicleIdsByLine = vehiclesByLine(board.arrivals)
        if (vehicleIdsByLine.isEmpty()) {
            _uiState.update { it.copy(buses = emptyList()) }
            return
        }
        val buses = runCatching { repository.busLocations(stopCode, vehicleIdsByLine) }.getOrDefault(emptyList())
        _uiState.update { it.copy(buses = buses) }
    }

    fun toggleFavourite(stopCode: String) =
        viewModelScope.launch {
            repository.toggleFavourite(stopCode)
        }

    fun reorderFavourites(orderedCodes: List<String>) =
        viewModelScope.launch {
            repository.reorderFavourites(orderedCodes)
        }

    fun syncNaptanNow() =
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "Checking for stop data updates…") }
            val result = runCatching { repository.syncNaptanFromNetwork() }
            val message =
                result.getOrNull().let { syncResult ->
                    when (syncResult) {
                        NaptanSyncResult.UPDATED -> "Stop data updated."
                        NaptanSyncResult.UNCHANGED -> "Stop data is already up to date."
                        NaptanSyncResult.NEEDS_CONFIRMATION ->
                            "The stop data feed is large. Please confirm the download."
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

    fun saveMainMapCamera(
        latitude: Double,
        longitude: Double,
        zoom: Double,
    ) {
        mainMapCamera = MapCamera(latitude, longitude, zoom)
    }
}
