package app.restaurantfinder.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RestaurantDao {

    // Empty-string / zero / false params mean "don't filter on this field" - lets one
    // query serve the search bar, the favorite/visited chips, and the cuisine, type and
    // collection filters together, in any combination.
    @Query(
        """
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
        ORDER BY name ASC
        """
    )
    fun search(
        query: String = "",
        favoritesOnly: Boolean = false,
        visitedOnly: Boolean = false,
        cuisine: String = "",
        venueType: String = "",
        collectionId: Long = 0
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

    @Query("SELECT osmId FROM restaurants WHERE osmId IN (:osmIds)")
    suspend fun existingOsmIds(osmIds: List<Long>): List<Long>

    /**
     * Refreshes only the fields that OSM owns.
     *
     * A plain REPLACE insert would delete the existing row and write a new one, silently
     * destroying the user's favorite/visited/note values for any place they'd already
     * saved. Updating named columns leaves those untouched.
     */
    @Query(
        """
        UPDATE restaurants
        SET name = :name,
            cuisine = :cuisine,
            address = :address,
            latitude = :latitude,
            longitude = :longitude
        WHERE osmId = :osmId
        """
    )
    suspend fun updateOsmFields(
        osmId: Long,
        name: String,
        cuisine: String,
        address: String,
        latitude: Double,
        longitude: Double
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
