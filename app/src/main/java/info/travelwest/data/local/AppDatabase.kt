package info.travelwest.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import info.travelwest.data.model.ArrivalEntity
import info.travelwest.data.model.FavouriteStopEntity
import info.travelwest.data.model.StopNoticeEntity
import info.travelwest.data.model.StopPointEntity
import info.travelwest.data.model.TimetabledArrivalEntity

@Database(
    entities = [
        StopPointEntity::class,
        FavouriteStopEntity::class,
        ArrivalEntity::class,
        StopNoticeEntity::class,
        TimetabledArrivalEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun stopDao(): StopDao
    abstract fun favouriteDao(): FavouriteDao
    abstract fun arrivalDao(): ArrivalDao
    abstract fun timetabledArrivalDao(): TimetabledArrivalDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /** Add new Migration objects here whenever the schema version increases. */
        private val MIGRATIONS = emptyArray<Migration>()

        fun get(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "travelwest.db",
            ).addMigrations(*MIGRATIONS).build().also { INSTANCE = it }
        }
    }
}
