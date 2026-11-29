package app.restaurantfinder.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * The main list query, run as real SQL against real SQLite.
 *
 * This is the one query whose behaviour the user sees directly, and it now carries eight
 * independent predicates in any combination. The project has no Room, DAO or
 * instrumentation tests, so without executing [SEARCH_SQL] here the two new filters would
 * ship on the strength of them having compiled.
 *
 * Room binds parameters by name; JDBC only binds positionally, so each named placeholder
 * is rewritten to a `?` in the order SQLite will read them. That order is part of what is
 * being checked - getting it wrong is exactly the mistake that would bind the reviewer
 * filter to the cuisine column while compiling perfectly happily.
 */
class SearchSqlTest {

    private lateinit var connection: Connection

    /** Named parameters in the order they appear in [SEARCH_SQL]. */
    private val parameterOrder = listOf(
        "query", "query", "query",
        "favoritesOnly",
        "visitedOnly",
        "cuisine", "cuisine",
        "venueType", "venueType",
        "collectionId", "collectionId",
        "minRating", "minRating", "minRating",
        "reviewer", "reviewer"
    )

    @Before
    fun setUp() {
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        connection.createStatement().use { statement ->
            statement.executeUpdate(
                """
                CREATE TABLE restaurants (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    osmId INTEGER,
                    name TEXT NOT NULL,
                    cuisine TEXT NOT NULL,
                    address TEXT NOT NULL DEFAULT '',
                    latitude REAL NOT NULL DEFAULT 0,
                    longitude REAL NOT NULL DEFAULT 0,
                    isFavorite INTEGER NOT NULL DEFAULT 0,
                    isVisited INTEGER NOT NULL DEFAULT 0,
                    personalNote TEXT NOT NULL DEFAULT '',
                    rating INTEGER NOT NULL DEFAULT 0,
                    addressLookupFailed INTEGER NOT NULL DEFAULT 0,
                    venueType TEXT NOT NULL DEFAULT 'restaurant',
                    sourceType TEXT NOT NULL DEFAULT 'osm',
                    hasLocation INTEGER NOT NULL DEFAULT 1,
                    osmType TEXT NOT NULL DEFAULT ''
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
                    note TEXT NOT NULL DEFAULT '',
                    receivedAt INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            statement.executeUpdate(
                """
                CREATE TABLE collections (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    name TEXT NOT NULL
                )
                """.trimIndent()
            )
            statement.executeUpdate(
                """
                CREATE TABLE restaurant_collection (
                    restaurantId INTEGER NOT NULL,
                    collectionId INTEGER NOT NULL,
                    PRIMARY KEY(restaurantId, collectionId)
                )
                """.trimIndent()
            )

            // 1 rated 5 by the user, no friend reviews.
            venue(statement, 1, "Alpha", "Italian", rating = 5)
            // 2 unrated by the user, rated 4 by Sam.
            venue(statement, 2, "Bravo", "Thai", rating = 0)
            // 3 rated 2 by the user, rated 5 by Alex.
            venue(statement, 3, "Charlie", "Thai", rating = 2)
            // 4 unrated by anyone.
            venue(statement, 4, "Delta", "Sushi", rating = 0)

            review(statement, restaurantId = 2, reviewer = "Sam", rating = 4)
            review(statement, restaurantId = 3, reviewer = "Alex", rating = 5)
            review(statement, restaurantId = 3, reviewer = "Sammy", rating = 1)
        }
    }

    @After
    fun tearDown() = connection.close()

    private fun venue(
        statement: java.sql.Statement,
        id: Int,
        name: String,
        cuisine: String,
        rating: Int
    ) {
        statement.executeUpdate(
            "INSERT INTO restaurants (id, osmId, name, cuisine, rating) " +
                "VALUES ($id, $id, '$name', '$cuisine', $rating)"
        )
    }

    private fun review(
        statement: java.sql.Statement,
        restaurantId: Int,
        reviewer: String,
        rating: Int
    ) {
        statement.executeUpdate(
            "INSERT INTO friend_reviews (restaurantId, reviewerName, rating) " +
                "VALUES ($restaurantId, '$reviewer', $rating)"
        )
    }

    /** Runs [SEARCH_SQL] with the given arguments and returns the matching names. */
    private fun search(
        query: String = "",
        favoritesOnly: Boolean = false,
        visitedOnly: Boolean = false,
        cuisine: String = "",
        venueType: String = "",
        collectionId: Long = 0,
        minRating: Int = 0,
        reviewer: String = ""
    ): List<String> {
        val values = mapOf<String, Any>(
            "query" to query,
            "favoritesOnly" to if (favoritesOnly) 1 else 0,
            "visitedOnly" to if (visitedOnly) 1 else 0,
            "cuisine" to cuisine,
            "venueType" to venueType,
            "collectionId" to collectionId,
            "minRating" to minRating,
            "reviewer" to reviewer
        )

        val sql = Regex(":[A-Za-z]+").replace(SEARCH_SQL, "?")

        return connection.prepareStatement(sql).use { statement ->
            parameterOrder.forEachIndexed { index, name ->
                statement.setObject(index + 1, values.getValue(name))
            }
            statement.executeQuery().use { rows ->
                buildList { while (rows.next()) add(rows.getString("name")) }
            }
        }
    }

    // --- the SQL still works without the new filters ----------------------------------

    @Test
    fun `no filters returns everything by name`() {
        assertEquals(listOf("Alpha", "Bravo", "Charlie", "Delta"), search())
    }

    @Test
    fun `the parameter rewrite lines up with the query`() {
        // If the order in parameterOrder drifted from the SQL, the predicates would bind
        // to each other's values and the suite below would be testing nothing. A filter
        // that is clearly about one column proves the alignment.
        assertEquals(listOf("Bravo", "Charlie"), search(cuisine = "Thai"))
    }

    // --- rating: mine or a friend's ---------------------------------------------------

    @Test
    fun `a rating filter matches the user's own rating`() {
        // Alpha is rated 5 by the user and has no friend reviews at all.
        assertEquals(listOf("Alpha"), search(minRating = 5, cuisine = "Italian"))
    }

    @Test
    fun `a rating filter also matches a friend's rating`() {
        // Bravo is unrated by the user; Sam gave it 4. This is the half that makes the
        // filter answer "somewhere one of us rated highly".
        assertEquals(listOf("Alpha", "Bravo", "Charlie"), search(minRating = 4))
    }

    @Test
    fun `a venue nobody rated drops out`() {
        assertEquals(listOf("Alpha", "Bravo", "Charlie"), search(minRating = 1))
    }

    @Test
    fun `a low own rating still matches on a friend's high one`() {
        // Charlie is rated 2 by the user and 5 by Alex, so it survives a 5+ filter.
        assertEquals(listOf("Alpha", "Charlie"), search(minRating = 5))
    }

    @Test
    fun `zero means any rating, including unrated`() {
        assertEquals(4, search(minRating = 0).size)
    }

    @Test
    fun `a rating above anything stored matches nothing`() {
        assertEquals(emptyList<String>(), search(minRating = 6))
    }

    // --- reviewer -----------------------------------------------------------------------

    @Test
    fun `a reviewer filter returns only places that reviewer reviewed`() {
        // Alex reviewed Charlie and nothing else. Deliberately not "Sam", whose name is
        // a substring of "Sammy" - see the substring test below.
        assertEquals(listOf("Charlie"), search(reviewer = "Alex"))
    }

    @Test
    fun `a reviewer filter matches a partial name`() {
        assertEquals(listOf("Charlie"), search(reviewer = "lex"))
    }

    @Test
    fun `a reviewer filter is a substring match, so a prefix catches both`() {
        // "Sam" is a prefix of "Sammy", so both Bravo (Sam) and Charlie (Sammy) match.
        // Worth pinning down: it is the behaviour a search box should have, and it is
        // not what an equality match would do.
        assertEquals(listOf("Bravo", "Charlie"), search(reviewer = "Sam", minRating = 0))
    }

    @Test
    fun `an unknown reviewer matches nothing`() {
        assertEquals(emptyList<String>(), search(reviewer = "Nobody"))
    }

    @Test
    fun `an empty reviewer does not filter`() {
        assertEquals(4, search(reviewer = "").size)
    }

    // --- combinations -------------------------------------------------------------------

    @Test
    fun `rating and reviewer combine`() {
        // Charlie has Alex at 5 and Sammy at 1. Asking for Sammy plus 5+ still matches,
        // because the rating clause is satisfied by Alex - the two filters are
        // independent predicates on the venue, not a single predicate on one review.
        assertEquals(listOf("Charlie"), search(reviewer = "Sammy", minRating = 5))
    }

    @Test
    fun `the new filters combine with the old ones`() {
        assertEquals(listOf("Charlie"), search(cuisine = "Thai", reviewer = "Alex", minRating = 5))
    }

    @Test
    fun `a cuisine that the reviewer never reviewed matches nothing`() {
        // Alpha is the only Italian and has no friend reviews, so the two filters
        // genuinely intersect rather than one quietly winning.
        assertEquals(emptyList<String>(), search(cuisine = "Italian", reviewer = "Sam"))
    }

    @Test
    fun `the text query still searches name and cuisine`() {
        assertEquals(listOf("Bravo", "Charlie"), search(query = "Thai"))
        assertEquals(listOf("Alpha"), search(query = "lph"))
    }
}
