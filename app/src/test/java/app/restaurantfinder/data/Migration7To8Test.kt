package app.restaurantfinder.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * Runs the v7 -> v8 migration.
 *
 * The two ALTERs are the dull part. The two UPDATEs are the reason this migration exists:
 * they repair rows the previous code wrote, and without them every fix shipped alongside
 * does nothing for anyone who already has the app installed.
 */
class Migration7To8Test {

    private lateinit var connection: Connection

    @Before
    fun setUp() {
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        connection.createStatement().use { statement ->
            // The v7 schema, as far as these columns go.
            statement.executeUpdate(
                """
                CREATE TABLE restaurants (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    osmId INTEGER,
                    name TEXT NOT NULL,
                    cuisine TEXT NOT NULL,
                    address TEXT NOT NULL,
                    latitude REAL NOT NULL,
                    longitude REAL NOT NULL,
                    isFavorite INTEGER NOT NULL DEFAULT 0,
                    isVisited INTEGER NOT NULL DEFAULT 0,
                    personalNote TEXT NOT NULL DEFAULT '',
                    rating INTEGER NOT NULL DEFAULT 0,
                    addressLookupFailed INTEGER NOT NULL DEFAULT 0,
                    venueType TEXT NOT NULL DEFAULT 'restaurant',
                    sourceType TEXT NOT NULL DEFAULT 'osm'
                )
                """.trimIndent()
            )
            statement.executeUpdate(
                """
                CREATE TABLE friend_reviews (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    restaurantId INTEGER NOT NULL,
                    reviewerName TEXT NOT NULL,
                    rating INTEGER NOT NULL,
                    note TEXT NOT NULL,
                    receivedAt INTEGER NOT NULL
                )
                """.trimIndent()
            )

            // A real venue, favourited, noted, rated, with a resolved address.
            statement.executeUpdate(
                """
                INSERT INTO restaurants
                    (id, osmId, name, cuisine, address, latitude, longitude,
                     isFavorite, isVisited, personalNote, rating, addressLookupFailed)
                VALUES
                    (1, 111, 'Bella', 'Italian', '270 Broadway', 40.7, -74.0,
                     1, 1, 'Great pad thai', 4, 0)
                """.trimIndent()
            )
            // A venue whose address lookup was latched by a transient failure.
            statement.executeUpdate(
                """
                INSERT INTO restaurants
                    (id, osmId, name, cuisine, address, latitude, longitude, addressLookupFailed)
                VALUES (2, 222, 'Latched', 'Thai', '', 40.8, -73.9, 1)
                """.trimIndent()
            )
            // A placeholder the old importVenue wrote at null island.
            statement.executeUpdate(
                """
                INSERT INTO restaurants
                    (id, osmId, name, cuisine, address, latitude, longitude, addressLookupFailed)
                VALUES (3, 333, 'Imported', 'Unknown', '', 0.0, 0.0, 1)
                """.trimIndent()
            )
            statement.executeUpdate(
                "INSERT INTO friend_reviews (restaurantId, reviewerName, rating, note, receivedAt) " +
                    "VALUES (1, 'Sam', 5, 'Go here', 100)"
            )

            MIGRATION_7_8_SQL.forEach(statement::executeUpdate)
        }
    }

    @After
    fun tearDown() = connection.close()

    private fun <T> queryOne(sql: String, column: String, read: (java.sql.ResultSet) -> T): T =
        connection.createStatement().use { statement ->
            statement.executeQuery(sql).use { rows ->
                rows.next()
                read(rows)
            }
        }

    private fun intOf(sql: String): Int = queryOne(sql, "") { it.getInt(1) }

    private fun stringOf(sql: String): String = queryOne(sql, "") { it.getString(1) }

    @Test
    fun `both columns are added`() {
        connection.createStatement().use { statement ->
            statement.executeQuery("PRAGMA table_info(restaurants)").use { rows ->
                val columns = buildSet { while (rows.next()) add(rows.getString("name")) }
                assertTrue(columns.toString(), "hasLocation" in columns)
                assertTrue(columns.toString(), "osmType" in columns)
            }
        }
    }

    @Test
    fun `a venue with real coordinates is located`() {
        assertEquals(1, intOf("SELECT hasLocation FROM restaurants WHERE id = 1"))
    }

    @Test
    fun `a venue stored at null island is marked unlocated`() {
        // Written by the old import path, and drawn as a pin in the Gulf of Guinea
        // because the map draws everything when there are fewer than 300 venues.
        assertEquals(0, intOf("SELECT hasLocation FROM restaurants WHERE id = 3"))
    }

    @Test
    fun `every latched address failure is released`() {
        // The whole point of the migration. The lookup no longer latches on a network
        // error, but that only helps future lookups - rows already flagged would stay
        // flagged forever, since both guards read the stored value.
        assertEquals(
            0,
            intOf("SELECT COUNT(*) FROM restaurants WHERE addressLookupFailed <> 0")
        )
    }

    @Test
    fun `osmType starts empty rather than null`() {
        // NOT NULL DEFAULT '' on both sides, so Room's schema validation accepts the
        // migrated database at open time.
        assertEquals("", stringOf("SELECT osmType FROM restaurants WHERE id = 1"))
    }

    @Test
    fun `the user's own data survives`() {
        connection.createStatement().use { statement ->
            statement.executeQuery(
                "SELECT isFavorite, isVisited, personalNote, rating, address " +
                    "FROM restaurants WHERE id = 1"
            ).use { rows ->
                rows.next()
                assertEquals(1, rows.getInt("isFavorite"))
                assertEquals(1, rows.getInt("isVisited"))
                assertEquals("Great pad thai", rows.getString("personalNote"))
                assertEquals(4, rows.getInt("rating"))
                assertEquals("270 Broadway", rows.getString("address"))
            }
        }
    }

    @Test
    fun `friends' reviews survive`() {
        assertEquals(1, intOf("SELECT COUNT(*) FROM friend_reviews"))
    }

    @Test
    fun `no rows are lost`() {
        assertEquals(3, intOf("SELECT COUNT(*) FROM restaurants"))
    }
}
