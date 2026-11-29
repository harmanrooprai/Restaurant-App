package app.restaurantfinder.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * The main list query, as a constant so the exact same SQL can be executed against a
 * plain SQLite database in a unit test.
 *
 * Worth the indirection because this is the one query whose behaviour the user sees
 * directly, it now carries eight independent predicates, and there is no other way to
 * test it here: the project has no Room, DAO or instrumentation tests, so inlined SQL
 * would ship unverified.
 *
 * Empty-string / zero / false params mean "don't filter on this field" - that is what
 * lets one query serve the search bar, the favorite and visited chips, and the cuisine,
 * type, collection, rating and reviewer filters together, in any combination.
 *
 * The two friend-review predicates use a non-correlated `IN (SELECT ...)` rather than a
 * correlated `EXISTS`, so SQLite evaluates the subquery once rather than per restaurant
 * row - and a 5 km search can return a few thousand of those. Neither needs an index on
 * friend_reviews: the unique (restaurantId, reviewerName) index already covers both
 * subqueries, and a leading-wildcard LIKE cannot seek a B-tree anyway.
 */
internal const val SEARCH_SQL = """
    SELECT * FROM restaurants
    WHERE (:query = '' OR name LIKE '%' || :query || '%' OR cuisine LIKE '%' || :query || '%')
    AND (:favoritesOnly = 0 OR isFavorite = 1)
    AND (:visitedOnly = 0 OR isVisited = 1)
    AND (:cuisine = '' OR cuisine = :cuisine)
    AND (:venueType = '' OR venueType = :venueType)
    AND (
        :collectionId = 0
        OR EXISTS (
            SELECT 1 FROM restaurant_collection rc
            WHERE rc.restaurantId = restaurants.id AND rc.collectionId = :collectionId
        )
    )
    AND (
        :minRating = 0
        OR rating >= :minRating
        OR restaurants.id IN (
            SELECT restaurantId FROM friend_reviews WHERE rating >= :minRating
        )
    )
    AND (
        :reviewer = ''
        OR restaurants.id IN (
            SELECT restaurantId FROM friend_reviews
            WHERE reviewerName LIKE '%' || :reviewer || '%'
        )
    )
    ORDER BY name ASC
"""

@Dao
interface RestaurantDao {

    @Query(SEARCH_SQL)
    fun search(
        query: String = "",
        favoritesOnly: Boolean = false,
        visitedOnly: Boolean = false,
        cuisine: String = "",
        venueType: String = "",
        collectionId: Long = 0,
        // Appended rather than inserted: the repository calls this positionally, and
        // reviewer next to cuisine would have bound a filter to the wrong column while
        // compiling perfectly happily.
        minRating: Int = 0,
        reviewer: String = ""
    ): Flow<List<Restaurant>>

    @Query("SELECT * FROM restaurants WHERE id = :id")
    fun getById(id: Long): Flow<Restaurant?>

    @Query("SELECT DISTINCT cuisine FROM restaurants ORDER BY cuisine ASC")
    fun getAllCuisines(): Flow<List<String>>

    @Query("SELECT DISTINCT venueType FROM restaurants ORDER BY venueType ASC")
    fun getAllVenueTypes(): Flow<List<String>>

    // --- collections ---------------------------------------------------------------

    @Query("SELECT * FROM collections ORDER BY name ASC")
    fun getAllCollections(): Flow<List<Collection>>

    @Query(
        """
        SELECT c.* FROM collections c
        INNER JOIN restaurant_collection rc ON rc.collectionId = c.id
        WHERE rc.restaurantId = :restaurantId
        ORDER BY c.name ASC
        """
    )
    fun getCollectionsFor(restaurantId: Long): Flow<List<Collection>>

    /** IGNORE so re-creating an existing name is a no-op rather than a crash. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCollection(collection: Collection): Long

    @Query("SELECT * FROM collections WHERE name = :name LIMIT 1")
    suspend fun findCollectionByName(name: String): Collection?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addToCollection(crossRef: RestaurantCollectionCrossRef)

    @Query(
        "DELETE FROM restaurant_collection " +
            "WHERE restaurantId = :restaurantId AND collectionId = :collectionId"
    )
    suspend fun removeFromCollection(restaurantId: Long, collectionId: Long)

    /**
     * IGNORE rather than REPLACE: callers only pass rows they've already determined are
     * new, so a conflict here means a concurrent refresh beat us to it. Skipping is safe,
     * whereas REPLACE would delete the winning row and take any user edits with it.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(restaurants: List<Restaurant>)

    @Update
    suspend fun update(restaurant: Restaurant)

    /**
     * Writes the outcome of an address lookup and nothing else.
     *
     * Deliberately not `@Update`, which writes every column of whatever object it is
     * handed. A lookup waits up to 1.1 s on the Nominatim throttle and then on the
     * network, all while the detail screen is live - so a whole-row write would silently
     * revert a favorite toggled, a note typed or a rating set during that window. With a
     * Retry button on that screen, the user is being invited into exactly that window.
     */
    @Query("UPDATE restaurants SET address = :address, addressLookupFailed = :failed WHERE id = :id")
    suspend fun setAddress(id: Long, address: String, failed: Boolean)

    /**
     * Releases a row for another address lookup.
     *
     * Separate from [setAddress] so a retry is one statement rather than a read-modify-
     * write of the whole row, for the same reason.
     */
    @Query("UPDATE restaurants SET addressLookupFailed = 0 WHERE id = :id")
    suspend fun clearAddressLookupFailure(id: Long)

    @Query("SELECT osmId FROM restaurants WHERE osmId IN (:osmIds)")
    suspend fun existingOsmIds(osmIds: List<Long>): List<Long>

    /**
     * Refreshes only the fields that OSM owns.
     *
     * A plain REPLACE insert would delete the existing row and write a new one, silently
     * destroying the user's favorite/visited/note values for any place they'd already
     * saved. Updating named columns leaves those untouched.
     *
     * The address is only overwritten when the incoming one is non-empty. Most OSM venues
     * carry no `addr:*` tags, so a refresh brings back a blank address for them - and
     * writing it blindly wiped any address that reverse geocoding had filled in, every
     * time the user searched that neighbourhood again. The stored value is at least as
     * good as a blank, whatever its provenance.
     *
     * `hasLocation` is set because arriving here at all means OSM just supplied real
     * coordinates. Without it, a venue imported from a shared link that no lookup could
     * place would keep `hasLocation = 0` even after a later search found it, and would
     * stay off the map and out of distance sort forever while holding good coordinates.
     */
    @Query(
        """
        UPDATE restaurants
        SET name = :name,
            cuisine = :cuisine,
            address = CASE WHEN :address <> '' THEN :address ELSE address END,
            latitude = :latitude,
            longitude = :longitude,
            hasLocation = 1,
            osmType = CASE WHEN :osmType <> '' THEN :osmType ELSE osmType END
        WHERE osmId = :osmId
        """
    )
    suspend fun updateOsmFields(
        osmId: Long,
        name: String,
        cuisine: String,
        address: String,
        latitude: Double,
        longitude: Double,
        osmType: String
    )

    // --- collection management -----------------------------------------------------

    /**
     * Collections with how many restaurants each holds. A LEFT JOIN so a newly created,
     * still-empty collection appears with a count of zero rather than vanishing.
     */
    @Query(
        """
        SELECT c.id AS id, c.name AS name, COUNT(rc.restaurantId) AS restaurantCount
        FROM collections c
        LEFT JOIN restaurant_collection rc ON rc.collectionId = c.id
        GROUP BY c.id, c.name
        ORDER BY c.name ASC
        """
    )
    fun getCollectionsWithCounts(): Flow<List<CollectionWithCount>>

    @Query("SELECT * FROM collections WHERE id = :id")
    fun getCollection(id: Long): Flow<Collection?>

    @Query("UPDATE collections SET name = :name WHERE id = :id")
    suspend fun renameCollection(id: Long, name: String)

    /** Membership rows go with it via the cross-ref table's CASCADE. */
    @Query("DELETE FROM collections WHERE id = :id")
    suspend fun deleteCollection(id: Long)

    @Query("SELECT restaurantId FROM restaurant_collection WHERE collectionId = :collectionId")
    suspend fun getRestaurantIdsIn(collectionId: Long): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addAllToCollection(crossRefs: List<RestaurantCollectionCrossRef>)

    @Query("SELECT COUNT(*) FROM collections WHERE name = :name")
    suspend fun countCollectionsNamed(name: String): Int

    // --- friends' reviews ------------------------------------------------------------

    @Query("SELECT * FROM friend_reviews WHERE restaurantId = :restaurantId ORDER BY receivedAt DESC")
    fun getFriendReviewsFor(restaurantId: Long): Flow<List<FriendReview>>

    /**
     * REPLACE here is deliberate, unlike elsewhere: the unique index is
     * (restaurantId, reviewerName), so a conflict means the same person re-sent their
     * review and the newer one should win.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFriendReview(review: FriendReview)

    @Query("DELETE FROM friend_reviews WHERE id = :id")
    suspend fun deleteFriendReview(id: Long)

    @Query("SELECT * FROM restaurants WHERE osmId = :osmId LIMIT 1")
    suspend fun findByOsmId(osmId: Long): Restaurant?
}
