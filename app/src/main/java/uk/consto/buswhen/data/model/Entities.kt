package uk.consto.buswhen.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/** A single NaPTAN bus stop cached locally. */
@Serializable
@Entity(tableName = "stop_points")
data class StopPointEntity(
    @PrimaryKey val atcoCode: String,
    val naptanCode: String? = null,
    val commonName: String,
    val street: String? = null,
    val indicator: String? = null,
    val latitude: Double,
    val longitude: Double,
    val localityName: String? = null,
)

@Entity(tableName = "favourites")
/** Explicit sort order keeps drag reordering across restarts. */
data class FavouriteStopEntity(
    @PrimaryKey val atcoCode: String,
    val sortOrder: Int,
)

/** Cached real-time prediction for one bus at one stop. */
@Entity(tableName = "arrivals")
data class ArrivalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val stopCode: String,
    val lineName: String,
    val headsign: String,
    val scheduledEpochMs: Long?,
    val expectedEpochMs: Long?,
    val vehicleId: String?,
    val fetchedAt: Long,
    /** Set when the feed supplies an arrival but no departure — the bus ends its route here. */
    val terminatesHere: Boolean = false,
    /** Stop name as supplied by the feed, used to match arrivals between refreshes. */
    val stopName: String = "",
    /** True when this arrival was present previously but has since disappeared from the feed. */
    val cancelled: Boolean = false,
)

/** A timetabled departure, persisted so widgets can show them alongside live times. */
@Entity(tableName = "timetabled_arrivals", primaryKeys = ["stopCode", "lineName", "scheduledEpochMs"])
data class TimetabledArrivalEntity(
    val stopCode: String,
    val lineName: String,
    val scheduledEpochMs: Long,
    val headsign: String = "",
)

/** The line notice returned alongside a stop's RTI feed. */
@Entity(tableName = "stop_notices", primaryKeys = ["stopCode"])
data class StopNoticeEntity(
    val stopCode: String,
    val notice: String,
    val fetchedAt: Long,
)

/** JSON blob for a slow-changing API response, keyed by kind and stop/service code. */
@Entity(tableName = "api_cache")
data class ApiCacheEntity(
    @PrimaryKey val key: String,
    val json: String,
    val fetchedAt: Long,
)
