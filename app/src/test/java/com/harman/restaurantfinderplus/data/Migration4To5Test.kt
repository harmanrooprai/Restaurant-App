package com.harman.restaurantfinderplus.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * Runs the v4 -> v5 migration against a real SQLite database shaped like v4.
 *
 * Unlike v3 -> v4 this one is additive, but it creates tables and indices whose definitions
 * must match what Room generates for the entities - Room rejects the database at open time
 * if they drift.
 */
class Migration4To5Test {

    private lateinit var connection: Connection

    /** The restaurants table as schema v4 left it. */
    private val v4Schema = """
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
            sourceType TEXT NOT NULL DEFAULT 'osm'
        )
    """.trimIndent()

    @Before
    fun setUp() {
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        connection.createStatement().use { it.executeUpdate(v4Schema) }
        connection.createStatement().use {
            it.executeUpdate(
                """
                INSERT INTO restaurants
                    (osmId, name, cuisine, address, latitude, longitude,
                     isFavorite, isVisited, personalNote, addressLookupFailed, sourceType)
                VALUES
                    (1, 'Bella', 'Italian', '12 Elm St', 40.72, -74.01, 1, 1, 'Book ahead', 0, 'osm')
                """.trimIndent()
            )
        }
    }

    @After
    fun tearDown() = connection.close()

    private fun migrate() {
        connection.createStatement().use { statement ->
            MIGRATION_4_5_SQL.forEach(statement::executeUpdate)
        }
    }

    @Test
    fun `migration runs without error`() {
        migrate()
    }

    @Test
    fun `existing rows default to the restaurant venue type`() {
        migrate()
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT venueType FROM restaurants WHERE osmId = 1").use { rows ->
                assertTrue(rows.next())
                // Correct, because everything already stored was fetched by a
                // restaurant-only query.
                assertEquals("restaurant", rows.getString(1))
            }
        }
    }

    @Test
    fun `preserves favorites visited flags and notes`() {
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
    fun `creates both collection tables`() {
        migrate()
        connection.createStatement().use { statement ->
            statement.executeQuery(
                "SELECT name FROM sqlite_master WHERE type = 'table' " +
                    "AND name IN ('collections', 'restaurant_collection')"
            ).use { rows ->
                val tables = buildSet { while (rows.next()) add(rows.getString(1)) }
                assertEquals(setOf("collections", "restaurant_collection"), tables)
            }
        }
    }

    @Test
    fun `creates the indices Room expects`() {
        migrate()
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT name FROM sqlite_master WHERE type = 'index'")
                .use { rows ->
                    val indices = buildSet { while (rows.next()) add(rows.getString(1)) }
                    assertTrue(indices.toString(), "index_collections_name" in indices)
                    assertTrue(
                        indices.toString(),
                        "index_restaurant_collection_collectionId" in indices
                    )
                }
        }
    }

    @Test
    fun `collection names are unique`() {
        migrate()
        connection.createStatement().use {
            it.executeUpdate("INSERT INTO collections (name) VALUES ('Date night')")
        }

        val duplicateRejected = try {
            connection.createStatement().use {
                it.executeUpdate("INSERT INTO collections (name) VALUES ('Date night')")
            }
            false
        } catch (e: Exception) {
            true
        }
        assertTrue("a duplicate collection name should be rejected", duplicateRejected)
    }

    @Test
    fun `membership rows survive a round trip`() {
        migrate()
        connection.createStatement().use {
            it.executeUpdate("INSERT INTO collections (id, name) VALUES (1, 'Date night')")
            it.executeUpdate(
                "INSERT INTO restaurant_collection (restaurantId, collectionId) " +
                    "SELECT id, 1 FROM restaurants WHERE osmId = 1"
            )
        }
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT COUNT(*) FROM restaurant_collection").use { rows ->
                assertTrue(rows.next())
                assertEquals(1, rows.getInt(1))
            }
        }
    }
}
