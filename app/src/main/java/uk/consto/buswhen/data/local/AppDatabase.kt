package uk.consto.buswhen.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import uk.consto.buswhen.data.model.ApiCacheEntity
import uk.consto.buswhen.data.model.ArrivalEntity
import uk.consto.buswhen.data.model.FavouriteStopEntity
import uk.consto.buswhen.data.model.StopNoticeEntity
import uk.consto.buswhen.data.model.StopPointEntity
import uk.consto.buswhen.data.model.TimetabledArrivalEntity

@Database(
    entities = [
        StopPointEntity::class,
        FavouriteStopEntity::class,
        ArrivalEntity::class,
        StopNoticeEntity::class,
        TimetabledArrivalEntity::class,
        ApiCacheEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun stopDao(): StopDao

    abstract fun favouriteDao(): FavouriteDao

    abstract fun arrivalDao(): ArrivalDao

    abstract fun timetabledArrivalDao(): TimetabledArrivalDao

    abstract fun apiCacheDao(): ApiCacheDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        /** Add new Migration objects here whenever the schema version increases. */
        private val MIGRATIONS = emptyArray<Migration>()

        @Suppress("SpreadOperator") // Room's builder accepts migrations only as a vararg.
        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "app.db",
                ).addMigrations(*MIGRATIONS)
                    .build()
                    .also { instance = it }
            }
    }
}
