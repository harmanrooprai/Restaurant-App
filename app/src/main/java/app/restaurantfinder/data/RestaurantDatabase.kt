package app.restaurantfinder.data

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
 * Statements for v4 -> v5: the venue type column and the collections tables.
 *
 * Purely additive to existing rows. 'restaurant' is the right default because every row
 * already stored was fetched by a query that asked only for restaurants.
 *
 * The table and index definitions must match what Room generates for the entities, or it
 * rejects the database at open time - hence the explicit NOT NULL and DEFAULT clauses.
 */
internal val MIGRATION_4_5_SQL = listOf(
    "ALTER TABLE restaurants ADD COLUMN venueType TEXT NOT NULL DEFAULT 'restaurant'",
    """
    CREATE TABLE IF NOT EXISTS collections (
        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        name TEXT NOT NULL
    )
    """.trimIndent(),
    "CREATE UNIQUE INDEX IF NOT EXISTS index_collections_name ON collections(name)",
    """
    CREATE TABLE IF NOT EXISTS restaurant_collection (
        restaurantId INTEGER NOT NULL,
        collectionId INTEGER NOT NULL,
        PRIMARY KEY(restaurantId, collectionId),
        FOREIGN KEY(restaurantId) REFERENCES restaurants(id) ON UPDATE NO ACTION ON DELETE CASCADE,
        FOREIGN KEY(collectionId) REFERENCES collections(id) ON UPDATE NO ACTION ON DELETE CASCADE
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS index_restaurant_collection_collectionId " +
        "ON restaurant_collection(collectionId)"
)

/**
 * Room over raw SQLite: it generates the DAO implementation at compile time (via KSP),
 * gives compile-time checked SQL, and returns Flow so the UI updates automatically when
 * the underlying rows change - no manual cursor handling or listener wiring.
 */

/**
 * Statements for v5 -> v6: the star rating that turns a note into a review.
 *
 * Additive, so existing rows keep their favourites, notes and collections and simply
 * arrive unrated.
 */
internal val MIGRATION_5_6_SQL = listOf(
    "ALTER TABLE restaurants ADD COLUMN rating INTEGER NOT NULL DEFAULT 0"
)

/**
 * Statements for v6 -> v7: reviews received from other people.
 *
 * The unique index on (restaurantId, reviewerName) is what makes re-opening the same
 * friend's link update their review instead of stacking duplicates.
 */
internal val MIGRATION_6_7_SQL = listOf(
    """
    CREATE TABLE IF NOT EXISTS friend_reviews (
        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
        restaurantId INTEGER NOT NULL,
        reviewerName TEXT NOT NULL,
        rating INTEGER NOT NULL,
        note TEXT NOT NULL,
        receivedAt INTEGER NOT NULL,
        FOREIGN KEY(restaurantId) REFERENCES restaurants(id) ON UPDATE NO ACTION ON DELETE CASCADE
    )
    """.trimIndent(),
    "CREATE INDEX IF NOT EXISTS index_friend_reviews_restaurantId " +
        "ON friend_reviews(restaurantId)",
    "CREATE UNIQUE INDEX IF NOT EXISTS index_friend_reviews_restaurantId_reviewerName " +
        "ON friend_reviews(restaurantId, reviewerName)"
)
@Database(
    entities = [
        Restaurant::class,
        Collection::class,
        RestaurantCollectionCrossRef::class,
        FriendReview::class
    ],
    version = 7,
    exportSchema = false
)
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

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_4_5_SQL.forEach(db::execSQL)
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_5_6_SQL.forEach(db::execSQL)
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_6_7_SQL.forEach(db::execSQL)
            }
        }

        fun getInstance(context: Context): RestaurantDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RestaurantDatabase::class.java,
                    "restaurant_finder.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
