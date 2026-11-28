package uk.consto.buswhen.data.repository

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.nullable
import uk.consto.buswhen.AppConstants
import uk.consto.buswhen.data.api.RouteApiService
import uk.consto.buswhen.data.api.appJson
import uk.consto.buswhen.data.local.AppDatabase
import uk.consto.buswhen.data.model.ApiCacheEntity
import uk.consto.buswhen.data.model.StopServiceDto
import uk.consto.buswhen.ui.util.naturalCompare

/** Day-long, persisted cache for slow-changing route and timetable metadata. */
internal class ApiMetadataCache(
    private val database: AppDatabase,
    private val routeApi: RouteApiService,
) {
    private val limiter = Semaphore(AppConstants.METADATA_CONCURRENCY)

    init {
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            database.apiCacheDao().deleteExpired(System.currentTimeMillis() - AppConstants.METADATA_CACHE_TTL_MS)
        }
    }

    internal suspend fun <T> read(
        key: String,
        serializer: KSerializer<T>,
    ): T? =
        withContext(Dispatchers.IO) {
            val cached = database.apiCacheDao().get(key)
            if (cached != null && System.currentTimeMillis() - cached.fetchedAt < AppConstants.METADATA_CACHE_TTL_MS) {
                runCatching { appJson.decodeFromString(serializer, cached.json) }.getOrNull()
            } else {
                null
            }
        }

    internal suspend fun <T> put(
        key: String,
        serializer: KSerializer<T>,
        value: T,
    ) = withContext(Dispatchers.IO) {
        runCatching { appJson.encodeToString(serializer, value) }.getOrNull()?.let { encoded ->
            database.apiCacheDao().put(ApiCacheEntity(key, encoded, System.currentTimeMillis()))
        }
    }

    /** Uses stale data if a refresh fails, rather than showing an empty authoritative list. */
    internal suspend fun <T> cached(
        key: String,
        serializer: KSerializer<T>,
        fetch: suspend () -> T,
    ): T? {
        read(key, serializer)?.let { return it }
        val fresh =
            limiter.withPermit {
                read(key, serializer) ?: runCatching { fetch() }.getOrNull()
            }
        if (fresh != null) put(key, serializer, fresh)
        return fresh ?: withContext(Dispatchers.IO) {
            database.apiCacheDao().get(key)?.let { stale ->
                runCatching { appJson.decodeFromString(serializer, stale.json) }.getOrNull()
            }
        }
    }

    /** Line numbers serving a stop, one entry each, naturally sorted. */
    internal suspend fun stopLines(stopCode: String): List<String> =
        stopService(stopCode)
            ?.lineNameList
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.sortedWith { a, b -> naturalCompare(a, b) }
            ?: emptyList()

    internal suspend fun stopService(stopCode: String): StopServiceDto? =
        cached<StopServiceDto?>(
            "stopservice:$stopCode",
            StopServiceDto.serializer().nullable,
        ) { routeApi.getStopServices(stopCode).stops.firstOrNull() }
}
