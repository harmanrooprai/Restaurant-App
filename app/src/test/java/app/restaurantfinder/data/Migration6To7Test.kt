package app.restaurantfinder.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * Runs the v6 -> v7 migration, which adds the friends' reviews table.
 *
 * The unique index is the part that carries behaviour: it is what makes re-opening the
 * same friend's link update their review rather than stacking duplicates.
 */
class Migration6To7Test {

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
            MIGRATION_6_7_SQL.forEach(statement::executeUpdate)
            statement.executeUpdate("PRAGMA foreign_keys = ON")
            statement.executeUpdate("INSERT INTO restaurants (id, name) VALUES (1, 'Bella')")
        }
    }

    @After
    fun tearDown() = connection.close()

    private fun insertReview(name: String, rating: Int, note: String) {
        connection.createStatement().use {
            it.executeUpdate(
                "INSERT OR REPLACE INTO friend_reviews " +
                    "(restaurantId, reviewerName, rating, note, receivedAt) " +
                    "VALUES (1, '$name', $rating, '$note', 100)"
            )
        }
    }

    private fun reviewCount(): Int =
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT COUNT(*) FROM friend_reviews").use { rows ->
                rows.next()
                rows.getInt(1)
            }
        }

    @Test
    fun `migration creates the table and its indices`() {
        connection.createStatement().use { statement ->
            statement.executeQuery(
                "SELECT name FROM sqlite_master WHERE type IN ('table','index')"
            ).use { rows ->
                val names = buildSet { while (rows.next()) add(rows.getString(1)) }
                assertTrue(names.toString(), "friend_reviews" in names)
                assertTrue(names.toString(), "index_friend_reviews_restaurantId" in names)
                assertTrue(
                    names.toString(),
                    "index_friend_reviews_restaurantId_reviewerName" in names
                )
            }
        }
    }

    @Test
    fun `several friends can review the same place`() {
        insertReview("Sam", 4, "Great")
        insertReview("Alex", 2, "Overrated")
        assertEquals(2, reviewCount())
    }

    @Test
    fun `the same friend resending updates rather than duplicating`() {
        insertReview("Sam", 4, "Great")
        insertReview("Sam", 5, "Even better second time")

        assertEquals(1, reviewCount())
        connection.createStatement().use { statement ->
            statement.executeQuery(
                "SELECT rating, note FROM friend_reviews WHERE reviewerName = 'Sam'"
            ).use { rows ->
                rows.next()
                assertEquals(5, rows.getInt("rating"))
                assertEquals("Even better second time", rows.getString("note"))
            }
        }
    }

    @Test
    fun `deleting a restaurant takes its friend reviews with it`() {
        insertReview("Sam", 4, "Great")
        connection.createStatement().use { it.executeUpdate("DELETE FROM restaurants WHERE id = 1") }
        assertEquals(0, reviewCount())
    }

    @Test
    fun `a single review can be deleted without touching the others`() {
        insertReview("Sam", 4, "Great")
        insertReview("Alex", 2, "Overrated")

        connection.createStatement().use {
            it.executeUpdate("DELETE FROM friend_reviews WHERE reviewerName = 'Alex'")
        }
        assertEquals(1, reviewCount())
    }
}
