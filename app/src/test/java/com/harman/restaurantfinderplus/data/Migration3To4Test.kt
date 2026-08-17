package com.harman.restaurantfinderplus.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * Runs the v3 -> v4 migration against a real SQLite database shaped like v3.
 *
 * Room's own migration test helper needs an instrumented device. This exercises the same
 * SQL on the JVM, which is what matters here: the migration rewrites existing rows, and a
 * mistake would crash every user who already has saved favorites and notes.
 */
class Migration3To4Test {

    private lateinit var connection: Connection

    /** The restaurants table exactly as schema v3 left it. */
    private val v3Schema = """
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
            sourceType TEXT NOT NULL DEFAULT 'osm'
        )
    """.trimIndent()

    @Before
    fun setUp() {
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        connection.createStatement().use { it.executeUpdate(v3Schema) }
        connection.createStatement().use {
            it.executeUpdate(
                "CREATE UNIQUE INDEX index_restaurants_osmId ON restaurants(osmId)"
            )
        }

        // A favourited row with a note and the retired sentinel, plus one real address.
        connection.createStatement().use {
            it.executeUpdate(
                """
                INSERT INTO restaurants
                    (osmId, name, cuisine, address, latitude, longitude,
                     isFavorite, isVisited, personalNote, sourceType)
                VALUES
                    (1, 'Imm', 'Thai', 'Address not listed', 40.71, -74.0, 1, 1, 'Great pad thai', 'osm'),
                    (2, 'Bella', 'Italian', '12 Elm St, New York', 40.72, -74.01, 0, 0, '', 'osm')
                """.trimIndent()
            )
        }
    }

    @After
    fun tearDown() {
        connection.close()
    }

    private fun migrate() {
        connection.createStatement().use { statement ->
            MIGRATION_3_4_SQL.forEach(statement::executeUpdate)
        }
    }

    @Test
    fun `migration runs without error`() {
        migrate()
    }

    @Test
    fun `adds the addressLookupFailed column defaulted to false`() {
        migrate()
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT addressLookupFailed FROM restaurants WHERE osmId = 1")
                .use { rows ->
                    assertTrue(rows.next())
                    assertEquals(0, rows.getInt(1))
                }
        }
    }

    @Test
    fun `clears the retired address sentinel`() {
        migrate()
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT address FROM restaurants WHERE osmId = 1").use { rows ->
                assertTrue(rows.next())
                assertEquals("", rows.getString(1))
            }
        }
    }

    @Test
    fun `leaves genuine addresses untouched`() {
        migrate()
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT address FROM restaurants WHERE osmId = 2").use { rows ->
                assertTrue(rows.next())
                assertEquals("12 Elm St, New York", rows.getString(1))
            }
        }
    }

    @Test
    fun `preserves favorites visited flags and personal notes`() {
        migrate()
        connection.createStatement().use { statement ->
            statement.executeQuery(
                "SELECT isFavorite, isVisited, personalNote FROM restaurants WHERE osmId = 1"
            ).use { rows ->
                assertTrue(rows.next())
                assertEquals(1, rows.getInt("isFavorite"))
                assertEquals(1, rows.getInt("isVisited"))
                assertEquals("Great pad thai", rows.getString("personalNote"))
            }
        }
    }

    @Test
    fun `keeps every row`() {
        migrate()
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT COUNT(*) FROM restaurants").use { rows ->
                assertTrue(rows.next())
                assertEquals(2, rows.getInt(1))
            }
        }
    }
}
