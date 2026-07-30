package com.harman.restaurantfinderplus.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RestaurantDao {

    // Empty-string / false params mean "don't filter on this field" - lets one query
    // serve the search bar, favorite/visited chips, and cuisine filter together.
    @Query(
        """
        SELECT * FROM restaurants
        WHERE (:query = '' OR name LIKE '%' || :query || '%' OR cuisine LIKE '%' || :query || '%')
        AND (:favoritesOnly = 0 OR isFavorite = 1)
        AND (:visitedOnly = 0 OR isVisited = 1)
        AND (:cuisine = '' OR cuisine = :cuisine)
        ORDER BY name ASC
        """
    )
    fun search(
        query: String = "",
        favoritesOnly: Boolean = false,
        visitedOnly: Boolean = false,
        cuisine: String = ""
    ): Flow<List<Restaurant>>

    @Query("SELECT * FROM restaurants WHERE id = :id")
    fun getById(id: Long): Flow<Restaurant?>

    @Query("SELECT DISTINCT cuisine FROM restaurants ORDER BY cuisine ASC")
    fun getAllCuisines(): Flow<List<String>>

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
}
