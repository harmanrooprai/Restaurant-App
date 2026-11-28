package app.restaurantfinder.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * Runs the v5 -> v6 migration against a real SQLite database shaped like v5.
 *
 * Additive, but still worth the check: every previous migration test exists because a
 * mistake here crashes the app on launch for anyone with saved data.
 */
class Migration5To6Test {

    private lateinit var connection: Connection

    private val v5Schema = """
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
            addressLookupFailed INTEGER NOT NULL DEFAULT 0,
            venueType TEXT NOT NULL DEFAULT 'restaurant',
            sourceType TEXT NOT NULL DEFAULT 'osm'
        )
    """.trimIndent()

    @Before
    fun setUp() {
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        connection.createStatement().use { it.executeUpdate(v5Schema) }
        connection.createStatement().use {
            it.executeUpdate(
                """
                INSERT INTO restaurants
                    (osmId, name, cuisine, address, latitude, longitude,
                     isFavorite, isVisited, personalNote, addressLookupFailed,
                     venueType, sourceType)
                VALUES
                    (1, 'Bella', 'Italian', '12 Elm St', 40.72, -74.01, 1, 1,
                     'Book ahead', 0, 'restaurant', 'osm')
                """.trimIndent()
            )
        }
    }

    @After
    fun tearDown() = connection.close()

    private fun migrate() {
        connection.createStatement().use { statement ->
            MIGRATION_5_6_SQL.forEach(statement::executeUpdate)
        }
    }

    @Test
    fun `migration runs without error`() {
        migrate()
    }

    @Test
    fun `existing rows arrive unrated`() {
        migrate()
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT rating FROM restaurants WHERE osmId = 1").use { rows ->
                assertTrue(rows.next())
                assertEquals(0, rows.getInt(1))
            }
        }
    }

    @Test
    fun `preserves favourites, visited flags and notes`() {
        migrate()
        connection.createStatement().use { statement ->
            statement.executeQuery(
                "SELECT isFavorite, isVisited, personalNote FROM restaurants WHERE osmId = 1"
            ).use { rows ->
                assertTrue(rows.next())
                assertEquals(1, rows.getInt("isFavorite"))
                assertEquals(1, rows.getInt("isVisited"))
                assertEquals("Book ahead", rows.getString("personalNote"))
            }
        }
    }

    @Test
    fun `a rating can be written after migrating`() {
        migrate()
        connection.createStatement().use {
            it.executeUpdate("UPDATE restaurants SET rating = 4 WHERE osmId = 1")
        }
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT rating FROM restaurants WHERE osmId = 1").use { rows ->
                rows.next()
                assertEquals(4, rows.getInt(1))
            }
        }
    }
}
