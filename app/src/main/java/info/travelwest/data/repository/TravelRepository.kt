package info.travelwest.data.repository

import android.content.Context
import android.net.Uri
import info.travelwest.AppConstants
import info.travelwest.data.api.NaptanParser
import info.travelwest.data.api.RouteApiService
import info.travelwest.data.api.TimetableApiService
import info.travelwest.data.api.TravelWestService
import info.travelwest.data.api.decodePolyline
import info.travelwest.data.api.parseFirstIsoTime
import info.travelwest.data.api.parseIsoTime
import info.travelwest.data.local.AppDatabase
import info.travelwest.data.local.AppPreferences
import info.travelwest.data.local.FavouriteDao
import info.travelwest.data.local.StopDao
import info.travelwest.data.model.ArrivalEntity
import info.travelwest.data.model.ArrivalInfo
import info.travelwest.data.model.BusOnMap
import info.travelwest.data.model.BusServiceDto
import info.travelwest.data.model.FavouriteStopEntity
import info.travelwest.data.model.RouteData
import info.travelwest.data.model.RouteInfo
import info.travelwest.data.model.StopArrivals
import info.travelwest.data.model.StopNoticeEntity
import info.travelwest.data.model.StopPointEntity
import info.travelwest.data.model.StopServiceDto
import info.travelwest.data.model.TimetableEntryDto
import info.travelwest.data.model.TimetabledArrivalEntity
import info.travelwest.data.model.stopFamilyName
import info.travelwest.data.model.toInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.cos

/** Separates a real update from a download the user must confirm. */
enum class NaptanSyncResult { UPDATED, UNCHANGED, NEEDS_CONFIRMATION }

/** Coordinates network feeds, the local cache, and user preferences. */
class TravelRepository(
    private val context: Context,
    private val database: AppDatabase,
    private val service: TravelWestService,
    private val routeApi: RouteApiService,
    private val timetableApi: TimetableApiService,
    private val appPreferences: AppPreferences,
    private val httpClient: OkHttpClient,
) {
    private val stopDao: StopDao get() = database.stopDao()
    private val favouriteDao: FavouriteDao get() = database.favouriteDao()
    private val importMutex = Mutex()

    private data class TimedCache<T>(
        val value: T,
        val at: Long,
    )

    private val routeCache = mutableMapOf<String, TimedCache<RouteData>>()
    private val timetableCache = mutableMapOf<String, TimedCache<List<info.travelwest.data.model.TimetableEntryDto>>>()
    private val missingStopCache = mutableMapOf<String, StopPointEntity>()
    private val recentArrivals = mutableMapOf<String, TimedCache<StopArrivals>>()
    private val arrivalLocks = mutableMapOf<String, Mutex>()
    private var lastTimetableStop: String? = null

    /** Serialises app polling, manual taps and the widget worker for the same stop. */
    private fun arrivalLock(stopCode: String): Mutex =
        synchronized(arrivalLocks) { arrivalLocks.getOrPut(stopCode) { Mutex() } }

    val favourites: Flow<List<FavouriteStopEntity>> = favouriteDao.all()
    val lastNaptanSyncEpoch: Flow<Long?> = appPreferences.lastNaptanSyncEpoch

    /** Imports the bundled NaPTAN data on first launch. Safe to call repeatedly. */
    suspend fun initialize() {
        if (appPreferences.isNaptanImported() && stopDao.count() > 0) return
        importMutex.withLock {
            if (appPreferences.isNaptanImported() && stopDao.count() > 0) return
            val temp = File(context.cacheDir, "naptan_bundled.xml")
            val digest = MessageDigest.getInstance("SHA-256")
            withContext(Dispatchers.IO) {
                val raw = context.assets.open(AppConstants.NAPTAN_ASSET).buffered()
                raw.mark(2)
                val first = raw.read()
                val second = raw.read()
                raw.reset()
                val source: java.io.InputStream =
                    if (first == 0x1f && second == 0x8b) GZIPInputStream(raw) else raw
                source.use { input ->
                    FileOutputStream(temp).use { out ->
                        DigestOutputStream(out, digest).use { digestOut ->
                            copyWithLimit(input, digestOut)
                        }
                    }
                }
            }
            try {
                importFromFile(temp, digest.digest().toHex())
            } finally {
                temp.delete()
            }
        }
    }

    /**
     * Downloads the configured feeds and re-imports only when the checksum changed.
     * Feeds above [AppConstants.MAX_AUTO_NAPTAN_BYTES] are aborted until the user confirms.
     */
    suspend fun syncNaptanFromNetwork(allowLarge: Boolean = false): NaptanSyncResult =
        importMutex.withLock {
            withContext(Dispatchers.IO) {
                val areas =
                    appPreferences.getNaptanAreasOnce()
                        .split(',')
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                if (areas.isEmpty()) error("No ATCO areas selected for the stop data download")
                val temp = File(context.cacheDir, "naptan_download.xml")
                val digest = MessageDigest.getInstance("SHA-256")
                val request = Request.Builder().url(AppConstants.naptanUrl(areas)).build()
                var needsConfirmation = false
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("NaPTAN download failed: HTTP ${response.code}")
                    val body = response.body ?: error("Empty NaPTAN response")
                    val length = body.contentLength()
                    if (!allowLarge && length > AppConstants.MAX_AUTO_NAPTAN_BYTES) {
                        appPreferences.setPendingLargeDownload(length)
                        needsConfirmation = true
                        return@use
                    }
                    appPreferences.clearPendingLargeDownload()
                    FileOutputStream(temp).use { out ->
                        DigestOutputStream(out, digest).use { digestOut ->
                            body.byteStream().use { copyWithLimit(it, digestOut) }
                        }
                    }
                }
                if (needsConfirmation) return@withContext NaptanSyncResult.NEEDS_CONFIRMATION
                val hash = digest.digest().toHex()
                try {
                    if (appPreferences.getNaptanHashOnce() == hash) {
                        appPreferences.setNaptanState(hash, true, System.currentTimeMillis())
                        NaptanSyncResult.UNCHANGED
                    } else {
                        importFromFile(temp, hash)
                        NaptanSyncResult.UPDATED
                    }
                } finally {
                    temp.delete()
                }
            }
        }

    private suspend fun importFromFile(
        file: File,
        hash: String,
    ) {
        val parsed =
            withContext(Dispatchers.IO) {
                FileInputStream(file).use { NaptanParser.parse(it) }
            }
        withContext(Dispatchers.IO) {
            stopDao.clear()
            stopDao.insertAll(parsed.stops)
        }
        appPreferences.setNaptanState(hash, true, System.currentTimeMillis())
    }

    /** Single-stop lookup for the detail screen and widget config. */
    suspend fun stop(code: String): StopPointEntity? = withContext(Dispatchers.IO) { stopDao.get(code) }

    /**
     * Nearby stops that are the same place split into directions or bays. Used by the
     * stop screen's "change direction" action. Includes the current stop.
     */
    suspend fun nearbyEquivalentStops(stopCode: String): List<StopPointEntity> =
        withContext(Dispatchers.IO) {
            val stop = stopDao.get(stopCode) ?: return@withContext emptyList()
            val radius = AppConstants.EQUIVALENT_STOP_RADIUS_KM
            val latDelta = radius / 111.0
            val lonDelta = radius / (111.0 * cos(Math.toRadians(stop.latitude)).coerceAtLeast(0.05))
            val family = stopFamilyName(stop)
            stopDao.inBounds(
                stop.latitude - latDelta,
                stop.latitude + latDelta,
                stop.longitude - lonDelta,
                stop.longitude + lonDelta,
                AppConstants.MAX_EQUIVALENT_STOP_CANDIDATES,
            ).filter { candidate ->
                stopFamilyName(candidate) == family &&
                    distanceKm(
                        stop.latitude,
                        stop.longitude,
                        candidate.latitude,
                        candidate.longitude,
                    ) <= radius
            }
        }

    /**
     * Returns the stops for the current viewport. When more than [limit] stops are visible,
     * every favourite is kept and the remaining slots are filled with a deterministic
     * pseudo-random sample (sorted by AtcoCode hash, so panning does not reshuffle markers).
     * Once the viewport contains [limit] stops or fewer, all of them are returned.
     */
    suspend fun stopsInBounds(
        minLat: Double,
        maxLat: Double,
        minLon: Double,
        maxLon: Double,
    ): List<StopPointEntity> =
        withContext(Dispatchers.IO) {
            val limit = appPreferences.getMaxStopsOnce()
            val favouriteCodes = favouriteDao.allOnce().map { it.atcoCode }.toSet()
            val visibleCount = stopDao.countInBounds(minLat, maxLat, minLon, maxLon)

            if (visibleCount <= limit) {
                stopDao.inBounds(minLat, maxLat, minLon, maxLon, limit + 1)
            } else {
                val visibleFavourites =
                    if (favouriteCodes.isEmpty()) {
                        emptyList()
                    } else {
                        stopDao.favouritesInBounds(minLat, maxLat, minLon, maxLon, favouriteCodes.toList())
                    }
                val candidates = stopDao.inBounds(minLat, maxLat, minLon, maxLon, AppConstants.STOP_SAMPLE_POOL)
                sampleVisibleStops(visibleFavourites, candidates, favouriteCodes, limit)
            }
        }

    /** Name/code search; natural ordering keeps results stable while typing. */
    suspend fun searchStops(query: String): List<StopPointEntity> =
        withContext(Dispatchers.IO) {
            stopDao.search(query.trim())
        }

    /** Resolves codes to stops in the persisted favourite order. */
    suspend fun favouriteStops(): List<StopPointEntity> =
        withContext(Dispatchers.IO) {
            val codes = favouriteDao.allOnce().map { it.atcoCode }
            // Room's "IN (:codes)" does not preserve the requested order, so map and
            // rebuild in the persisted sortOrder sequence.
            val byCode = stopDao.byCodes(codes).associateBy { it.atcoCode }
            codes.mapNotNull { byCode[it] }
        }

    /** Returns the new state so callers need not reload the list. */
    suspend fun toggleFavourite(code: String): Boolean =
        withContext(Dispatchers.IO) {
            if (favouriteDao.isFavourite(code)) {
                favouriteDao.delete(code)
                false
            } else {
                favouriteDao.insert(FavouriteStopEntity(code, favouriteDao.nextOrder()))
                true
            }
        }

    /** Persists drag order immediately so it survives a restart. */
    suspend fun reorderFavourites(orderedCodes: List<String>) =
        withContext(Dispatchers.IO) {
            orderedCodes.forEachIndexed { index, code -> favouriteDao.setOrder(code, index) }
        }

    /**
     * Fetches RTI for one stop, caches it, and returns a UI-ready board. A recent result is
     * reused for near-simultaneous callers (app polling and the widget worker); explicit
     * refreshes pass [force] to always hit the feed.
     */
    suspend fun refreshArrivals(
        stopCode: String,
        force: Boolean = false,
    ): Result<StopArrivals> =
        arrivalLock(stopCode).withLock {
            runCatching {
                val now = System.currentTimeMillis()
                val recent = recentArrivals[stopCode]
                if (!force && recent != null && now - recent.at < AppConstants.RTI_DEDUPE_WINDOW_MS) {
                    return@runCatching recent.value
                }
                val envelope =
                    service.getRti(stopCode).let { response ->
                        response[stopCode] ?: response.values.firstOrNull()
                    }
                val items = envelope?.rti.orEmpty()
                val entities =
                    items.map { item ->
                        ArrivalEntity(
                            stopCode = stopCode,
                            lineName = item.lineName?.trim().orEmpty(),
                            headsign = item.headsign?.trim().orEmpty(),
                            scheduledEpochMs = parseFirstIsoTime(item.scheduledArrival, item.scheduledDeparture),
                            expectedEpochMs = parseFirstIsoTime(item.expectedArrival, item.expectedDeparture),
                            vehicleId = item.vehicleID?.trim()?.takeIf { it.isNotEmpty() },
                            fetchedAt = now,
                            terminatesHere =
                                item.scheduledDeparture.isNullOrBlank() &&
                                    !item.scheduledArrival.isNullOrBlank(),
                            stopName = item.stopName?.trim().orEmpty(),
                        )
                    }
                val finalEntities =
                    withContext(Dispatchers.IO) {
                        val dao = database.arrivalDao()
                        val merged = mergeArrivalsAfterRefresh(dao.forStopOnce(stopCode), entities, now)
                        dao.clearStop(stopCode)
                        dao.insertAll(merged)
                        envelope?.lineNotice?.trim()?.takeIf { it.isNotEmpty() }?.let { notice ->
                            dao.insertNotice(StopNoticeEntity(stopCode, notice, now))
                        }
                        merged
                    }
                val stopName =
                    withContext(Dispatchers.IO) { stopDao.get(stopCode)?.commonName }
                        ?: items.firstOrNull()?.stopName?.takeIf { it.isNotBlank() }
                        ?: stopCode
                // Live board only. Callers compute "last live bus" from this, so including
                // timetable rows here would filter the whole timetable away on the next refresh.
                // Timetable rows are added by cachedBoard() when the board is actually displayed.
                StopArrivals(
                    stopName,
                    envelope?.lineNotice?.trim()?.takeIf { it.isNotEmpty() },
                    finalEntities.map { it.toInfo(now) },
                    now,
                ).also { recentArrivals[stopCode] = TimedCache(it, now) }
            }
        }

    /**
     * Persisted timetable rows that are still upcoming. With [todayOnly], rows saved for
     * a future date in the app are excluded from the widget; if there are none left today
     * the widget simply shows no timetabled rows.
     */
    private suspend fun upcomingTimetabled(
        stopCode: String,
        now: Long,
        todayOnly: Boolean = false,
    ): List<ArrivalInfo> =
        withContext(Dispatchers.IO) {
            val zone = java.time.ZoneId.systemDefault()
            val today = java.time.LocalDate.now()
            val startOfToday = today.atStartOfDay(zone).toInstant().toEpochMilli()
            val endOfToday = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            database.timetabledArrivalDao().forStop(stopCode)
                .filter { row ->
                    val epoch = row.scheduledEpochMs
                    if (epoch < now) return@filter false
                    !todayOnly || epoch in startOfToday until endOfToday
                }
                .map { row ->
                    ArrivalEntity(
                        stopCode = stopCode,
                        lineName = row.lineName,
                        headsign = row.headsign,
                        scheduledEpochMs = row.scheduledEpochMs,
                        expectedEpochMs = null,
                        vehicleId = null,
                        fetchedAt = now,
                    ).toInfo(now).copy(isTimetabled = true)
                }
        }

    /** One-shot cached board (never performs network I/O). Widgets pass [todayOnly]. */
    suspend fun cachedBoard(
        stopCode: String,
        todayOnly: Boolean = false,
    ): StopArrivals =
        withContext(Dispatchers.IO) {
            val dao = database.arrivalDao()
            val now = System.currentTimeMillis()
            val entities = dao.forStopOnce(stopCode)
            val fetchedAt = entities.maxOfOrNull { it.fetchedAt } ?: now
            val timetabled = upcomingTimetabled(stopCode, now, todayOnly)
            val arrivals = mergeTimetabledArrivals(entities.map { it.toInfo(now) }, timetabled)
            val notice = dao.noticeText(stopCode)
            val name = stopDao.get(stopCode)?.commonName ?: stopCode
            StopArrivals(name, notice, arrivals, fetchedAt)
        }

    /** Refreshes the cache for the set of stops currently used by widgets. */
    suspend fun refreshWidgetStops(stopCodes: List<String>) {
        stopCodes.distinct().forEach { code -> refreshArrivals(code) }
    }

    /**
     * Heading is null until a vehicle has been observed at two different positions.
     * If a later refresh reports the same position, the previous heading is kept.
     */
    private fun updateBusHeading(
        vehicleId: String,
        lat: Double,
        lon: Double,
    ): Float? {
        val previous = lastBusPositions[vehicleId]
        lastBusPositions[vehicleId] = lat to lon
        return if (previous == null) {
            null
        } else if (previous.first == lat && previous.second == lon) {
            lastBusHeadings[vehicleId]
        } else {
            val bearing = bearingDegrees(previous.first, previous.second, lat, lon).toFloat()
            lastBusHeadings[vehicleId] = bearing
            bearing
        }
    }

    private val lastBusPositions = mutableMapOf<String, Pair<Double, Double>>()
    private val lastBusHeadings = mutableMapOf<String, Float>()

    suspend fun busLocations(
        stopCode: String,
        vehiclesByLine: Map<String, List<String>>,
    ): List<BusOnMap> =
        withContext(Dispatchers.IO) {
            vehiclesByLine.flatMap { (line, vehicleIds) ->
                val ids = vehicleIds.distinct().filter { it.isNotBlank() }
                if (ids.isEmpty()) return@flatMap emptyList()
                runCatching {
                    service.getBusLocations(
                        line = line,
                        atcoCode = stopCode,
                        filterByVehicle = 1,
                        // The Retrofit parameter is pre-encoded, so escape each feed-supplied ID
                        // to prevent it from injecting extra query parameters.
                        vehicles = ids.joinToString(",") { Uri.encode(it) },
                        multipleDirections = 0,
                    )
                }.getOrNull().orEmpty().flatMap { (lineKey, vehicles) ->
                    vehicles.mapNotNull { bus ->
                        val lat = bus.latitude?.toDoubleOrNull() ?: return@mapNotNull null
                        val lon = bus.longitude?.toDoubleOrNull() ?: return@mapNotNull null
                        val vehicleId = bus.vehicleID?.trim().orEmpty()
                        val heading = updateBusHeading(vehicleId, lat, lon)
                        BusOnMap(
                            vehicleId = vehicleId,
                            latitude = lat,
                            longitude = lon,
                            lastUpdated = parseIsoTime(bus.lastUpdated),
                            destinationAtcoCode = bus.destinationAtcoCode,
                            originAtcoCode = bus.originAtcoCode,
                            lineName = lineKey,
                            headingDegrees = heading,
                        )
                    }
                }
            }
        }

    /**
     * Loads the scheduled routes through [stopCode], their remaining stops and geometry.
     * Every call is optional: any failure simply leaves that route out.
     */
    suspend fun getRouteData(stopCode: String): RouteData =
        withContext(Dispatchers.IO) {
            val cached = routeCache[stopCode]
            if (cached != null && System.currentTimeMillis() - cached.at < AppConstants.ROUTE_CACHE_TTL_MS) {
                return@withContext cached.value
            }
            val stopService =
                runCatching<info.travelwest.data.model.StopServiceDto?> {
                    routeApi.getStopServices(stopCode).stops.firstOrNull()
                }.getOrNull()
            val services =
                stopService
                    ?.servicesList
                    ?.split(';')
                    ?.mapNotNull { part ->
                        val bits = part.split(',')
                        if (bits.size >= 2 && bits[0].isNotBlank()) bits[0].trim() to bits[1].trim() else null
                    }
                    ?.distinct()
                    ?: return@withContext RouteData(emptyList())

            val routes =
                coroutineScope {
                    services.map { (serviceCode, direction) ->
                        async {
                            runCatching { routeApi.getService(serviceCode).busServices }
                                .getOrDefault(emptyList())
                                .firstOrNull {
                                    normalizeDirection(it.direction.orEmpty()) ==
                                        normalizeDirection(direction)
                                }
                                ?.let { dto -> buildRouteInfo(dto, stopCode) }
                        }
                    }.awaitAll().filterNotNull()
                }
            RouteData(routes).also { routeCache[stopCode] = TimedCache(it, System.currentTimeMillis()) }
        }

    private suspend fun buildRouteInfo(
        dto: BusServiceDto,
        stopCode: String,
    ): RouteInfo {
        val codes = dto.stopsListAggr?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val description = dto.dirRouteDesc ?: dto.description
        val isLoop = isLoopRoute(description, codes)
        val byCode = stopDao.byCodes(codes).associateBy { it.atcoCode }.toMutableMap()
        // Some route stops are not in the bundled NaPTAN dataset. Fetch the few missing
        // ones so neither the terminus nor disambiguation stops are silently dropped.
        val missing =
            codes.filterNot { byCode.containsKey(it) }
                .take(AppConstants.MAX_MISSING_STOPS_PER_ROUTE)
        fetchMissingStops(missing).forEach { byCode[it.atcoCode] = it }
        val futureCodes = futureCodes(codes, codes.indexOf(stopCode), isLoop)
        return RouteInfo(
            lineName = dto.lineName.orEmpty(),
            direction = dto.direction.orEmpty(),
            serviceCode = dto.serviceCode.orEmpty(),
            description = description,
            operator = dto.opName,
            allStopCodes = codes,
            futureStops = futureCodes.mapNotNull { byCode[it] },
            geometry = dto.googleGeom.orEmpty().map { decodePolyline(it) },
            allStops = codes.mapNotNull { byCode[it] },
            isLoop = isLoop,
        )
    }

    /**
     * Circular routes ("A - ... - A") return to their first stop at the end. Require both
     * the description pattern and physically close endpoints so there-and-back
     * descriptions aren't misclassified.
     */
    private suspend fun isLoopRoute(
        description: String?,
        codes: List<String>,
    ): Boolean {
        val suggestsLoop =
            description
                ?.split(" - ")
                ?.map { it.trim() }
                ?.let { it.size > 2 && it.first().equals(it.last(), ignoreCase = true) }
                ?: false
        val first = codes.firstOrNull()
        val last = codes.lastOrNull()
        return when {
            !suggestsLoop -> false
            first == null || last == null || first == last -> false
            else -> {
                val stops = stopDao.byCodes(listOf(first, last)).associateBy { it.atcoCode }
                val a = stops[first]
                val b = stops[last]
                a != null &&
                    b != null &&
                    distanceKm(a.latitude, a.longitude, b.latitude, b.longitude) <=
                    AppConstants.LOOP_ENDPOINT_MAX_KM
            }
        }
    }

    private fun futureCodes(
        codes: List<String>,
        index: Int,
        isLoop: Boolean,
    ): List<String> {
        if (index < 0) return emptyList()
        val rest = codes.drop(index + 1).toMutableList()
        val wrapsAround = isLoop && index > 0
        val origin = codes.firstOrNull()
        if (wrapsAround && origin != null && origin !in rest) rest.add(origin)
        return rest
    }

    /** Static stop metadata, so a failed lookup is the only thing worth retrying. */
    private suspend fun fetchMissingStops(missing: List<String>): List<StopPointEntity> {
        val toFetch = missing.filterNot { missingStopCache.containsKey(it) }
        if (toFetch.isNotEmpty()) {
            coroutineScope {
                toFetch.map { code ->
                    async {
                        runCatching { routeApi.getStop(code).stops.firstOrNull() }
                            .getOrNull()
                            ?.toEntityOrNull()
                    }
                }.awaitAll().filterNotNull().forEach { missingStopCache[it.atcoCode] = it }
            }
        }
        return missing.mapNotNull { missingStopCache[it] }
    }

    private fun StopServiceDto.toEntityOrNull(): StopPointEntity? {
        val lat = lat?.toDoubleOrNull()
        val lon = lng?.toDoubleOrNull()
        return when {
            atcoCode.isNullOrBlank() -> null
            lat == null || lon == null -> null
            else ->
                StopPointEntity(
                    atcoCode = atcoCode,
                    commonName = commonName?.trim().takeUnless { it.isNullOrBlank() } ?: atcoCode,
                    street = null,
                    indicator = indicator,
                    latitude = lat,
                    longitude = lon,
                )
        }
    }

    /**
     * Picks the first date from [from] (inclusive) that has at least one timetabled
     * departure, using the timetable response already cached by [getTimetabledArrivals].
     * Falls back to [from] if nothing is scheduled in the next week.
     */
    fun nextTimetableDate(from: LocalDate): LocalDate {
        val entries = timetableCache[lastTimetableStop]?.value.orEmpty()
        if (entries.isEmpty()) return from
        return (0..7)
            .map { from.plusDays(it.toLong()) }
            .firstOrNull { hasServiceOn(entries, it) }
            ?: from
    }

    private fun hasServiceOn(
        entries: List<TimetableEntryDto>,
        date: LocalDate,
    ): Boolean {
        val day = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        return entries.any { entry ->
            entry.daysOfOperation.any { it.equals(day, ignoreCase = true) } &&
                entry.arrivals.any { !it.isNullOrBlank() }
        }
    }

    private fun parseTimetableTime(
        raw: String?,
        date: LocalDate,
        zone: ZoneId,
    ): Long? {
        val parts =
            raw
                ?.takeIf { it.length >= 5 }
                ?.split(':', limit = 2)
        val hour = parts?.getOrNull(0)?.toIntOrNull()
        val minute = parts?.getOrNull(1)?.take(2)?.toIntOrNull()
        return when {
            hour == null || minute == null -> null
            hour !in 0..23 || minute !in 0..59 -> null
            else -> date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
        }
    }

    /** Persists the selected day's timetable so widgets can show it alongside live times. */
    suspend fun saveTimetabledArrivals(
        stopCode: String,
        arrivals: List<ArrivalInfo>,
    ) = withContext(Dispatchers.IO) {
        val dao = database.timetabledArrivalDao()
        val rows =
            arrivals.mapNotNull { arrival ->
                val scheduled = arrival.scheduledEpochMs ?: return@mapNotNull null
                TimetabledArrivalEntity(
                    stopCode = stopCode,
                    lineName = arrival.lineName,
                    scheduledEpochMs = scheduled,
                    headsign = arrival.headsign,
                )
            }
        // Countdowns change every minute; the underlying schedule usually does not.
        if (dao.forStop(stopCode) == rows) return@withContext
        dao.clearStop(stopCode)
        dao.insertAll(rows)
    }

    suspend fun getTimetabledArrivals(
        stopCode: String,
        date: LocalDate = LocalDate.now(),
        afterEpoch: Long? = null,
        now: Long = System.currentTimeMillis(),
    ): List<ArrivalInfo> =
        withContext(Dispatchers.IO) {
            val cached = timetableCache[stopCode]
            val entries =
                if (cached != null && System.currentTimeMillis() - cached.at < AppConstants.TIMETABLE_CACHE_TTL_MS) {
                    cached.value
                } else {
                    runCatching { timetableApi.getStopTimetable(stopCode) }.getOrDefault(emptyList()).also {
                        timetableCache[stopCode] = TimedCache(it, System.currentTimeMillis())
                    }
                }
            lastTimetableStop = stopCode
            if (entries.isEmpty()) return@withContext emptyList()
            val dayName = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
            val zone = ZoneId.systemDefault()
            val startOfDay = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val endOfDay = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val result = mutableListOf<ArrivalInfo>()
            entries.forEach { entry ->
                if (entry.daysOfOperation.none { it.equals(dayName, ignoreCase = true) }) return@forEach
                val line = entry.service.orEmpty()
                entry.arrivals.forEach { raw ->
                    val epoch = parseTimetableTime(raw, date, zone) ?: return@forEach
                    if (epoch !in startOfDay until endOfDay) return@forEach
                    if (afterEpoch != null && epoch <= afterEpoch) return@forEach
                    result.add(
                        ArrivalEntity(
                            stopCode = stopCode,
                            lineName = line,
                            headsign = "",
                            scheduledEpochMs = epoch,
                            expectedEpochMs = null,
                            vehicleId = null,
                            fetchedAt = now,
                        ).toInfo(now).copy(isTimetabled = true),
                    )
                }
            }
            result.distinctBy { it.lineName to it.scheduledEpochMs }
                .sortedBy { it.scheduledEpochMs }
        }
}
