package com.harman.restaurantfinderplus.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Statements for the v3 -> v4 migration, kept separate so they can be executed against a
 * plain SQLite database in a unit test. This is the first migration to rewrite existing
 * rows rather than only add a column, and getting it wrong means every user with saved
 * favorites and notes crashes on launch.
 */
internal val MIGRATION_3_4_SQL = listOf(
    "ALTER TABLE restaurants ADD COLUMN addressLookupFailed INTEGER NOT NULL DEFAULT 0",
    "UPDATE restaurants SET address = '' WHERE address = 'Address not listed'"
)

/**
 * Room over raw SQLite: it generates the DAO implementation at compile time (via KSP),
 * gives compile-time checked SQL, and returns Flow so the UI updates automatically when
 * the underlying rows change - no manual cursor handling or listener wiring.
 */
@Database(entities = [Restaurant::class], version = 4, exportSchema = false)
abstract class RestaurantDatabase : RoomDatabase() {

    abstract fun restaurantDao(): RestaurantDao

    companion object {
        @Volatile
        private var INSTANCE: RestaurantDatabase? = null

        /**
         * Adds the osmId column introduced in Phase 2. Written as a real migration rather
         * than fallbackToDestructiveMigration() so anyone who already saved favorites or
         * notes against the v1 schema keeps them.
         *
         * The index name must match what Room generates for the @Index declaration
         * (index_<table>_<column>), otherwise Room's schema validation rejects the
         * migrated database at open time.
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE restaurants ADD COLUMN osmId INTEGER")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_restaurants_osmId " +
                        "ON restaurants(osmId)"
                )
            }
        }

        /**
         * Clears the seeded development restaurants, which are no longer inserted for new
         * installs. Done as a migration so it runs exactly once per existing database
         * rather than on every launch. 'sample' is the retired sourceType value.
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM restaurants WHERE sourceType = 'sample'")
            }
        }

        /**
         * Adds the reverse-geocode failure flag, and retires the "Address not listed"
         * sentinel that earlier versions stored in the address column. Rewriting it to an
         * empty string is what lets a missing address be recognised as missing rather than
         * by matching a display string - and makes those rows eligible for lookup.
         */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_3_4_SQL.forEach(db::execSQL)
            }
        }

        fun getInstance(context: Context): RestaurantDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RestaurantDatabase::class.java,
                    "restaurant_finder.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
