package com.harman.restaurantfinderplus.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * Exercises the collection SQL against a real SQLite database: the counts query the
 * management screen depends on, and the CASCADE behaviour that deleting a collection
 * relies on to not strand membership rows.
 */
class CollectionCountsTest {

    private lateinit var connection: Connection

    @Before
    fun setUp() {
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        connection.createStatement().use { statement ->
            statement.executeUpdate(
                """
                CREATE TABLE restaurants (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    name TEXT NOT NULL
                )
                """.trimIndent()
            )
            MIGRATION_4_5_SQL.drop(1).forEach(statement::executeUpdate)
            // Foreign keys are off by default in SQLite; Room enables them at runtime.
            statement.executeUpdate("PRAGMA foreign_keys = ON")
        }

        connection.createStatement().use {
            it.executeUpdate("INSERT INTO restaurants (id, name) VALUES (1, 'A'), (2, 'B')")
            it.executeUpdate("INSERT INTO collections (id, name) VALUES (1, 'Date night'), (2, 'Empty one')")
            it.executeUpdate(
                "INSERT INTO restaurant_collection (restaurantId, collectionId) " +
                    "VALUES (1, 1), (2, 1)"
            )
        }
    }

    @After
    fun tearDown() = connection.close()

    private val countsQuery = """
        SELECT c.id AS id, c.name AS name, COUNT(rc.restaurantId) AS restaurantCount
        FROM collections c
        LEFT JOIN restaurant_collection rc ON rc.collectionId = c.id
        GROUP BY c.id, c.name
        ORDER BY c.name ASC
    """.trimIndent()

    @Test
    fun `counts members per collection`() {
        connection.createStatement().use { statement ->
            statement.executeQuery(countsQuery).use { rows ->
                val counts = buildMap {
                    while (rows.next()) put(rows.getString("name"), rows.getInt("restaurantCount"))
                }
                assertEquals(2, counts["Date night"])
            }
        }
    }

    @Test
    fun `an empty collection still appears with a count of zero`() {
        // An INNER JOIN would drop it entirely, so a newly created collection would seem
        // to vanish until something was added to it.
        connection.createStatement().use { statement ->
            statement.executeQuery(countsQuery).use { rows ->
                val counts = buildMap {
                    while (rows.next()) put(rows.getString("name"), rows.getInt("restaurantCount"))
                }
                assertTrue("Empty one" in counts)
                assertEquals(0, counts["Empty one"])
            }
        }
    }

    @Test
    fun `deleting a collection removes its membership rows but keeps the restaurants`() {
        connection.createStatement().use {
            it.executeUpdate("DELETE FROM collections WHERE id = 1")
        }

        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT COUNT(*) FROM restaurant_collection").use { rows ->
                rows.next()
                assertEquals(0, rows.getInt(1))
            }
        }
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT COUNT(*) FROM restaurants").use { rows ->
                rows.next()
                // The restaurants themselves must survive - losing them would be a
                // spectacular misreading of "delete this collection".
                assertEquals(2, rows.getInt(1))
            }
        }
    }

    @Test
    fun `removing one restaurant leaves the rest of the collection intact`() {
        connection.createStatement().use {
            it.executeUpdate(
                "DELETE FROM restaurant_collection WHERE restaurantId = 1 AND collectionId = 1"
            )
        }
        connection.createStatement().use { statement ->
            statement.executeQuery(
                "SELECT COUNT(*) FROM restaurant_collection WHERE collectionId = 1"
            ).use { rows ->
                rows.next()
                assertEquals(1, rows.getInt(1))
            }
        }
    }

    @Test
    fun `duplicating copies membership without touching the original`() {
        connection.createStatement().use {
            it.executeUpdate("INSERT INTO collections (id, name) VALUES (3, 'Date night (copy)')")
            it.executeUpdate(
                "INSERT INTO restaurant_collection (restaurantId, collectionId) " +
                    "SELECT restaurantId, 3 FROM restaurant_collection WHERE collectionId = 1"
            )
            // Editing the copy must not affect the source.
            it.executeUpdate("DELETE FROM restaurant_collection WHERE collectionId = 3 AND restaurantId = 1")
        }

        connection.createStatement().use { statement ->
            statement.executeQuery(
                "SELECT COUNT(*) FROM restaurant_collection WHERE collectionId = 1"
            ).use { rows ->
                rows.next()
                assertEquals(2, rows.getInt(1))
            }
        }
    }
}
