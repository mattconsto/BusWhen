package info.travelwest.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import info.travelwest.data.model.ArrivalEntity
import info.travelwest.data.model.FavouriteStopEntity
import info.travelwest.data.model.MetaEntity
import info.travelwest.data.model.StopNoticeEntity
import info.travelwest.data.model.StopPointEntity

@Database(
    entities = [
        StopPointEntity::class,
        FavouriteStopEntity::class,
        ArrivalEntity::class,
        StopNoticeEntity::class,
        MetaEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun stopDao(): StopDao
    abstract fun favouriteDao(): FavouriteDao
    abstract fun arrivalDao(): ArrivalDao
    abstract fun metaDao(): MetaDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE arrivals ADD COLUMN stopName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE arrivals ADD COLUMN cancelled INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun get(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "travelwest.db",
            ).addMigrations(MIGRATION_1_2).build().also { INSTANCE = it }
        }
    }
}
