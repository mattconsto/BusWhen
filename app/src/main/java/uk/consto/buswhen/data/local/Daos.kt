package uk.consto.buswhen.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import uk.consto.buswhen.data.model.ApiCacheEntity
import uk.consto.buswhen.data.model.ArrivalEntity
import uk.consto.buswhen.data.model.FavouriteStopEntity
import uk.consto.buswhen.data.model.StopNoticeEntity
import uk.consto.buswhen.data.model.StopPointEntity
import uk.consto.buswhen.data.model.TimetabledArrivalEntity

/** Stop lookups by code, bounds and name feed the map and search. */
@Dao
interface StopDao {
    @Query("SELECT COUNT(*) FROM stop_points")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(stops: List<StopPointEntity>)

    @Query("DELETE FROM stop_points")
    suspend fun clear()

    @Query("SELECT * FROM stop_points WHERE atcoCode = :code")
    suspend fun get(code: String): StopPointEntity?

    @Query("SELECT * FROM stop_points WHERE atcoCode IN (:codes)")
    suspend fun byCodes(codes: List<String>): List<StopPointEntity>

    @Query(
        "SELECT * FROM stop_points WHERE commonName LIKE '%' || :query || '%' " +
            "OR atcoCode LIKE :query || '%' OR street LIKE '%' || :query || '%' LIMIT 60",
    )
    suspend fun search(query: String): List<StopPointEntity>

    @Query(
        "SELECT * FROM stop_points WHERE latitude BETWEEN :minLat AND :maxLat " +
            "AND longitude BETWEEN :minLon AND :maxLon LIMIT :limit",
    )
    suspend fun inBounds(
        minLat: Double,
        maxLat: Double,
        minLon: Double,
        maxLon: Double,
        limit: Int,
    ): List<StopPointEntity>

    @Query(
        "SELECT COUNT(*) FROM stop_points WHERE latitude BETWEEN :minLat AND :maxLat " +
            "AND longitude BETWEEN :minLon AND :maxLon",
    )
    suspend fun countInBounds(
        minLat: Double,
        maxLat: Double,
        minLon: Double,
        maxLon: Double,
    ): Int

    @Query(
        "SELECT * FROM stop_points WHERE latitude BETWEEN :minLat AND :maxLat " +
            "AND longitude BETWEEN :minLon AND :maxLon AND atcoCode IN (:codes)",
    )
    suspend fun favouritesInBounds(
        minLat: Double,
        maxLat: Double,
        minLon: Double,
        maxLon: Double,
        codes: List<String>,
    ): List<StopPointEntity>
}

/** Stores favourite order so dragging survives restarts. */
@Dao
interface FavouriteDao {
    @Query("SELECT * FROM favourites ORDER BY sortOrder ASC")
    fun all(): Flow<List<FavouriteStopEntity>>

    @Query("SELECT * FROM favourites ORDER BY sortOrder ASC")
    suspend fun allOnce(): List<FavouriteStopEntity>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM favourites")
    suspend fun nextOrder(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(favourite: FavouriteStopEntity)

    @Query("DELETE FROM favourites WHERE atcoCode = :code")
    suspend fun delete(code: String)

    @Query("UPDATE favourites SET sortOrder = :order WHERE atcoCode = :code")
    suspend fun setOrder(
        code: String,
        order: Int,
    )

    @Query("SELECT EXISTS(SELECT 1 FROM favourites WHERE atcoCode = :code)")
    suspend fun isFavourite(code: String): Boolean
}

/** Persists the chosen day so widgets show timetable rows offline. */
@Dao
interface TimetabledArrivalDao {
    @Query("SELECT * FROM timetabled_arrivals WHERE stopCode = :stopCode ORDER BY scheduledEpochMs")
    suspend fun forStop(stopCode: String): List<TimetabledArrivalEntity>

    @Query("DELETE FROM timetabled_arrivals WHERE stopCode = :stopCode")
    suspend fun clearStop(stopCode: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(arrivals: List<TimetabledArrivalEntity>)
}

/** Live cache; merges keep vanished buses visible as cancelled. */
@Dao
interface ArrivalDao {
    @Query("SELECT * FROM arrivals WHERE stopCode = :stopCode ORDER BY scheduledEpochMs, expectedEpochMs")
    suspend fun forStopOnce(stopCode: String): List<ArrivalEntity>

    @Query("DELETE FROM arrivals WHERE stopCode = :stopCode")
    suspend fun clearStop(stopCode: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(arrivals: List<ArrivalEntity>)

    @Query("SELECT notice FROM stop_notices WHERE stopCode = :stopCode")
    suspend fun noticeText(stopCode: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotice(notice: StopNoticeEntity)
}

/** Slow-changing API responses kept for a day so lists need no network calls. */
@Dao
interface ApiCacheDao {
    @Query("SELECT * FROM api_cache WHERE key = :key")
    suspend fun get(key: String): ApiCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: ApiCacheEntity)

    @Query("DELETE FROM api_cache WHERE fetchedAt < :before")
    suspend fun deleteExpired(before: Long)
}
