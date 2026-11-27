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
import kotlin.math.abs
import kotlin.math.cos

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

    suspend fun searchStops(query: String): List<StopPointEntity> =
        withContext(Dispatchers.IO) {
            stopDao.search(query.trim())
        }

    suspend fun favouriteStops(): List<StopPointEntity> =
        withContext(Dispatchers.IO) {
            val codes = favouriteDao.allOnce().map { it.atcoCode }
            // Room's "IN (:codes)" does not preserve the requested order, so map and
            // rebuild in the persisted sortOrder sequence.
            val byCode = stopDao.byCodes(codes).associateBy { it.atcoCode }
            codes.mapNotNull { byCode[it] }
        }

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

    suspend fun reorderFavourites(orderedCodes: List<String>) =
        withContext(Dispatchers.IO) {
            orderedCodes.forEachIndexed { index, code -> favouriteDao.setOrder(code, index) }
        }

    /** Fetches RTI for one stop, caches it, and returns a UI-ready board. */
    suspend fun refreshArrivals(stopCode: String): Result<StopArrivals> =
        runCatching {
            val envelope =
                service.getRti(stopCode).let { response ->
                    response[stopCode] ?: response.values.firstOrNull()
                }
            val items = envelope?.rti.orEmpty()
            val now = System.currentTimeMillis()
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
            )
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
                        stopsAtcoCodes = "",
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
            RouteData(routes)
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

    private suspend fun fetchMissingStops(missing: List<String>): List<StopPointEntity> =
        coroutineScope {
            missing.map { code ->
                async {
                    runCatching { routeApi.getStop(code).stops.firstOrNull() }
                        .getOrNull()
                        ?.toEntityOrNull()
                }
            }.awaitAll().filterNotNull()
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

    private var cachedTimetableEntries: List<info.travelwest.data.model.TimetableEntryDto> = emptyList()
    private var cachedTimetableStop: String? = null

    /**
     * Picks the first date from [from] (inclusive) that has at least one timetabled
     * departure, using the timetable response already cached by [getTimetabledArrivals].
     * Falls back to [from] if nothing is scheduled in the next week.
     */
    fun nextTimetableDate(from: LocalDate): LocalDate {
        val entries = cachedTimetableEntries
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
        dao.clearStop(stopCode)
        dao.insertAll(
            arrivals.mapNotNull { arrival ->
                val scheduled = arrival.scheduledEpochMs ?: return@mapNotNull null
                TimetabledArrivalEntity(
                    stopCode = stopCode,
                    lineName = arrival.lineName,
                    scheduledEpochMs = scheduled,
                    headsign = arrival.headsign,
                )
            },
        )
    }

    suspend fun getTimetabledArrivals(
        stopCode: String,
        date: LocalDate = LocalDate.now(),
        afterEpoch: Long? = null,
        now: Long = System.currentTimeMillis(),
    ): List<ArrivalInfo> =
        withContext(Dispatchers.IO) {
            val entries =
                if (cachedTimetableStop == stopCode) {
                    cachedTimetableEntries
                } else {
                    runCatching { timetableApi.getStopTimetable(stopCode) }.getOrDefault(emptyList()).also {
                        cachedTimetableStop = stopCode
                        cachedTimetableEntries = it
                    }
                }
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

/** Great-circle distance in km, used to verify that a route's endpoints really loop back. */
internal fun distanceKm(
    lat1: Double,
    lon1: Double,
    lat2: Double,
    lon2: Double,
): Double {
    val radius = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a =
        Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
            Math.sin(dLon / 2) * Math.sin(dLon / 2)
    return 2 * radius * Math.asin(Math.sqrt(a))
}

/** Appends timetabled departures after the last live prediction, avoiding duplicates. */
internal fun mergeTimetabledArrivals(
    live: List<ArrivalInfo>,
    timetabled: List<ArrivalInfo>,
): List<ArrivalInfo> {
    val lastLive = live.mapNotNull { it.countdownTargetEpochMs }.maxOrNull()
    val extras =
        timetabled.filter { candidate ->
            val scheduled = candidate.scheduledEpochMs ?: return@filter false
            (lastLive == null || scheduled > lastLive) &&
                live.none { arrival ->
                    arrival.lineName == candidate.lineName &&
                        arrival.scheduledEpochMs != null &&
                        abs(arrival.scheduledEpochMs - scheduled) < AppConstants.ARRIVAL_DEDUPE_WINDOW_MS
                }
        }
    return (live + extras).sortedBy { it.countdownTargetEpochMs ?: Long.MAX_VALUE }
}

/** Initial compass bearing from one coordinate to another, in degrees clockwise from north. */
internal fun bearingDegrees(
    lat1: Double,
    lon1: Double,
    lat2: Double,
    lon2: Double,
): Double {
    val phi1 = Math.toRadians(lat1)
    val phi2 = Math.toRadians(lat2)
    val deltaLambda = Math.toRadians(lon2 - lon1)
    val y = Math.sin(deltaLambda) * Math.cos(phi2)
    val x =
        Math.cos(phi1) * Math.sin(phi2) -
            Math.sin(phi1) * Math.cos(phi2) * Math.cos(deltaLambda)
    return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0
}

/** Identity used to spot an arrival that has vanished between refreshes. */
internal fun arrivalKey(entity: info.travelwest.data.model.ArrivalEntity): String =
    listOf(
        entity.lineName,
        entity.stopName.ifBlank { entity.stopCode },
        entity.scheduledEpochMs?.toString().orEmpty(),
    ).joinToString("|")

/**
 * Carries forward arrivals that disappeared from the feed so they can be shown as
 * cancelled. They persist across refreshes until the service reappears or its
 * scheduled time has passed.
 */
internal fun mergeArrivalsAfterRefresh(
    previous: List<info.travelwest.data.model.ArrivalEntity>,
    current: List<info.travelwest.data.model.ArrivalEntity>,
    now: Long,
): List<info.travelwest.data.model.ArrivalEntity> {
    val currentKeys = current.map(::arrivalKey).toSet()
    val carried =
        previous
            .filterNot { arrivalKey(it) in currentKeys }
            .filter { it.scheduledEpochMs != null && it.scheduledEpochMs > now }
            .map { it.copy(cancelled = true, fetchedAt = now) }

    val merged = LinkedHashMap<String, info.travelwest.data.model.ArrivalEntity>()
    (carried + current).forEach { merged[arrivalKey(it)] = it }
    return merged.values.toList()
}

/**
 * Keeps every favourite and fills the remaining marker slots with a stable,
 * pseudo-random selection of the other visible stops. Sorting by the deterministic
 * AtcoCode hash means the same viewport always produces the same sample.
 */
internal fun sampleVisibleStops(
    visibleFavourites: List<StopPointEntity>,
    candidates: List<StopPointEntity>,
    favouriteCodes: Set<String>,
    limit: Int,
): List<StopPointEntity> {
    val remaining = (limit - visibleFavourites.size).coerceAtLeast(0)
    if (remaining == 0) return visibleFavourites
    val sampled =
        candidates.asSequence()
            .filterNot { it.atcoCode in favouriteCodes }
            .sortedBy { it.atcoCode.hashCode() }
            .take(remaining)
            .toList()
    return visibleFavourites + sampled
}

/** Stop metadata uses "in"/"out" while the service API uses "inbound"/"outbound". */
private fun normalizeDirection(value: String): String =
    when (value.trim().lowercase()) {
        "in" -> "inbound"
        "out" -> "outbound"
        else -> value.trim().lowercase()
    }

/** Guards against a corrupted or malicious feed expanding without bound. */
private fun copyWithLimit(
    input: java.io.InputStream,
    output: java.io.OutputStream,
    maxBytes: Long = AppConstants.MAX_FEED_BYTES,
) {
    val buffer = ByteArray(16 * 1024)
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) error("Feed exceeded the $maxBytes byte safety limit")
        output.write(buffer, 0, read)
    }
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }
