package com.harman.restaurantfinderplus.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Room over raw SQLite: it generates the DAO implementation at compile time (via KSP),
 * gives compile-time checked SQL, and returns Flow so the UI updates automatically when
 * the underlying rows change - no manual cursor handling or listener wiring.
 */
@Database(entities = [Restaurant::class], version = 2, exportSchema = false)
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

        fun getInstance(context: Context): RestaurantDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RestaurantDatabase::class.java,
                    "restaurant_finder.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
