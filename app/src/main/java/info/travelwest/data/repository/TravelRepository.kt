package info.travelwest.data.repository

import android.content.Context
import info.travelwest.AppConstants
import info.travelwest.data.api.NaptanParser
import info.travelwest.data.api.TravelWestService
import info.travelwest.data.api.parseFirstIsoTime
import info.travelwest.data.api.parseIsoTime
import info.travelwest.data.local.AppDatabase
import info.travelwest.data.local.AppPreferences
import info.travelwest.data.local.FavouriteDao
import info.travelwest.data.local.StopDao
import info.travelwest.data.model.ArrivalEntity
import info.travelwest.data.model.BusOnMap
import info.travelwest.data.model.FavouriteStopEntity
import info.travelwest.data.model.StopArrivals
import info.travelwest.data.model.StopNoticeEntity
import info.travelwest.data.model.StopPointEntity
import info.travelwest.data.model.toInfo
import kotlinx.coroutines.Dispatchers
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
import java.util.zip.GZIPInputStream

enum class NaptanSyncResult { UPDATED, UNCHANGED }

/** Coordinates network feeds, the local cache, and user preferences. */
class TravelRepository(
    private val context: Context,
    private val database: AppDatabase,
    private val service: TravelWestService,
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
                context.assets.open(AppConstants.NAPTAN_ASSET).use { asset ->
                    GZIPInputStream(asset).use { gz ->
                        FileOutputStream(temp).use { out ->
                            DigestOutputStream(out, digest).use { digestOut ->
                                gz.copyTo(digestOut)
                            }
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

    /** Downloads the weekly feed and re-imports only when its checksum changed. */
    suspend fun syncNaptanFromNetwork(): NaptanSyncResult = importMutex.withLock {
        withContext(Dispatchers.IO) {
            val temp = File(context.cacheDir, "naptan_download.xml")
            val digest = MessageDigest.getInstance("SHA-256")
            val request = Request.Builder().url(AppConstants.NAPTAN_URL).build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("NaPTAN download failed: HTTP ${response.code}")
                val body = response.body ?: error("Empty NaPTAN response")
                FileOutputStream(temp).use { out ->
                    DigestOutputStream(out, digest).use { digestOut ->
                        body.byteStream().use { it.copyTo(digestOut) }
                    }
                }
            }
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

    private suspend fun importFromFile(file: File, hash: String) {
        val parsed = withContext(Dispatchers.IO) {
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
    ): List<StopPointEntity> = withContext(Dispatchers.IO) {
        val limit = appPreferences.getMaxStopsOnce()
        val favouriteCodes = favouriteDao.allOnce().map { it.atcoCode }.toSet()
        val visibleCount = stopDao.countInBounds(minLat, maxLat, minLon, maxLon)

        if (visibleCount <= limit) {
            stopDao.inBounds(minLat, maxLat, minLon, maxLon, limit + 1)
        } else {
            val visibleFavourites = if (favouriteCodes.isEmpty()) {
                emptyList()
            } else {
                stopDao.favouritesInBounds(minLat, maxLat, minLon, maxLon, favouriteCodes.toList())
            }
            val candidates = stopDao.inBounds(minLat, maxLat, minLon, maxLon, STOP_SAMPLE_POOL)
            sampleVisibleStops(visibleFavourites, candidates, favouriteCodes, limit)
        }
    }

    suspend fun searchStops(query: String): List<StopPointEntity> = withContext(Dispatchers.IO) {
        stopDao.search(query.trim())
    }

    suspend fun favouriteStops(): List<StopPointEntity> = withContext(Dispatchers.IO) {
        val codes = favouriteDao.allOnce().map { it.atcoCode }
        stopDao.byCodes(codes)
    }

    suspend fun isFavourite(code: String): Boolean = withContext(Dispatchers.IO) {
        favouriteDao.isFavourite(code)
    }

    suspend fun toggleFavourite(code: String): Boolean = withContext(Dispatchers.IO) {
        if (favouriteDao.isFavourite(code)) {
            favouriteDao.delete(code)
            false
        } else {
            favouriteDao.insert(FavouriteStopEntity(code, favouriteDao.nextOrder()))
            true
        }
    }

    suspend fun reorderFavourites(orderedCodes: List<String>) = withContext(Dispatchers.IO) {
        orderedCodes.forEachIndexed { index, code -> favouriteDao.setOrder(code, index) }
    }

    /** Fetches RTI for one stop, caches it, and returns a UI-ready board. */
    suspend fun refreshArrivals(stopCode: String): Result<StopArrivals> = runCatching {
        val envelope = service.getRti(stopCode).let { response ->
            response[stopCode] ?: response.values.firstOrNull()
        }
        val items = envelope?.rti.orEmpty()
        val now = System.currentTimeMillis()
        val entities = items.map { item ->
            ArrivalEntity(
                stopCode = stopCode,
                lineName = item.lineName?.trim().orEmpty(),
                headsign = item.headsign?.trim().orEmpty(),
                scheduledEpochMs = parseFirstIsoTime(item.scheduledArrival, item.scheduledDeparture),
                expectedEpochMs = parseFirstIsoTime(item.expectedArrival, item.expectedDeparture),
                vehicleId = item.vehicleID?.trim()?.takeIf { it.isNotEmpty() },
                fetchedAt = now,
                terminatesHere = item.scheduledDeparture.isNullOrBlank() &&
                    !item.scheduledArrival.isNullOrBlank(),
                stopName = item.stopName?.trim().orEmpty(),
            )
        }
        val finalEntities = withContext(Dispatchers.IO) {
            val dao = database.arrivalDao()
            val merged = mergeArrivalsAfterRefresh(dao.forStopOnce(stopCode), entities, now)
            dao.clearStop(stopCode)
            dao.insertAll(merged)
            envelope?.lineNotice?.trim()?.takeIf { it.isNotEmpty() }?.let { notice ->
                dao.insertNotice(StopNoticeEntity(stopCode, notice, now))
            }
            merged
        }
        val stopName = withContext(Dispatchers.IO) { stopDao.get(stopCode)?.commonName }
            ?: items.firstOrNull()?.stopName?.takeIf { it.isNotBlank() }
            ?: stopCode
        StopArrivals(stopName, envelope?.lineNotice?.trim()?.takeIf { it.isNotEmpty() }, finalEntities.map { it.toInfo(now) }, now)
    }

    fun cachedArrivals(stopCode: String): Flow<List<ArrivalEntity>> = database.arrivalDao().forStop(stopCode)

    fun cachedNotice(stopCode: String): Flow<StopNoticeEntity?> = database.arrivalDao().notice(stopCode)

    /** One-shot cached board used by the widget (never performs network I/O). */
    suspend fun cachedBoard(stopCode: String): StopArrivals = withContext(Dispatchers.IO) {
        val dao = database.arrivalDao()
        val now = System.currentTimeMillis()
        val entities = dao.forStopOnce(stopCode)
        val fetchedAt = entities.maxOfOrNull { it.fetchedAt } ?: now
        val arrivals = entities.map { it.toInfo(now) }
        val notice = dao.noticeText(stopCode)
        val name = stopDao.get(stopCode)?.commonName ?: stopCode
        StopArrivals(name, notice, arrivals, fetchedAt)
    }

    /** Refreshes the cache for the set of stops currently used by widgets. */
    suspend fun refreshWidgetStops(stopCodes: List<String>) {
        stopCodes.distinct().forEach { code -> refreshArrivals(code) }
    }

    /**
     * Fetches live buses per line, filtered to the vehicle IDs the RTI feed says will
     * call at [stopCode]. Without the filter the endpoint returns every bus on the
     * line across the whole region (e.g. Bristol buses for a Bath stop).
     */
    /**
     * Heading is null until a vehicle has been observed at two different positions.
     * If a later refresh reports the same position, the previous heading is kept.
     */
    private fun updateBusHeading(vehicleId: String, lat: Double, lon: Double): Float? {
        val previous = lastBusPositions[vehicleId]
        lastBusPositions[vehicleId] = lat to lon
        if (previous == null) return null
        if (previous.first == lat && previous.second == lon) return lastBusHeadings[vehicleId]
        val bearing = bearingDegrees(previous.first, previous.second, lat, lon).toFloat()
        lastBusHeadings[vehicleId] = bearing
        return bearing
    }

    private val lastBusPositions = mutableMapOf<String, Pair<Double, Double>>()
    private val lastBusHeadings = mutableMapOf<String, Float>()

    suspend fun busLocations(
        stopCode: String,
        vehiclesByLine: Map<String, List<String>>,
    ): List<BusOnMap> = withContext(Dispatchers.IO) {
        vehiclesByLine.flatMap { (line, vehicleIds) ->
            val ids = vehicleIds.distinct().filter { it.isNotBlank() }
            if (ids.isEmpty()) return@flatMap emptyList()
            runCatching {
                service.getBusLocations(
                    line = line,
                    atcoCode = stopCode,
                    filterByVehicle = 1,
                    vehicles = ids.joinToString(","),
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
}

/** Initial compass bearing from one coordinate to another, in degrees clockwise from north. */
internal fun bearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val phi1 = Math.toRadians(lat1)
    val phi2 = Math.toRadians(lat2)
    val deltaLambda = Math.toRadians(lon2 - lon1)
    val y = Math.sin(deltaLambda) * Math.cos(phi2)
    val x = Math.cos(phi1) * Math.sin(phi2) -
        Math.sin(phi1) * Math.cos(phi2) * Math.cos(deltaLambda)
    return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0
}

/** Identity used to spot an arrival that has vanished between refreshes. */
internal fun arrivalKey(entity: info.travelwest.data.model.ArrivalEntity): String =
    listOf(
        entity.lineName,
        entity.stopName,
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
    val carried = previous
        .filterNot { arrivalKey(it) in currentKeys }
        .filter { it.scheduledEpochMs != null && it.scheduledEpochMs > now }
        .map { it.copy(cancelled = true, fetchedAt = now) }

    val merged = LinkedHashMap<String, info.travelwest.data.model.ArrivalEntity>()
    (carried + current).forEach { merged[arrivalKey(it)] = it }
    return merged.values.toList()
}

/** How many visible stops to consider when picking the deterministic sample. */
private const val STOP_SAMPLE_POOL = 4000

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
    val sampled = candidates.asSequence()
        .filterNot { it.atcoCode in favouriteCodes }
        .sortedBy { it.atcoCode.hashCode() }
        .take(remaining)
        .toList()
    return visibleFavourites + sampled
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }
