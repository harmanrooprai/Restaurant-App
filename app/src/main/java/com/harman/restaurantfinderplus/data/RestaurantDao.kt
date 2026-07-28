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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(restaurants: List<Restaurant>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(restaurant: Restaurant): Long

    @Update
    suspend fun update(restaurant: Restaurant)

    @Query("SELECT COUNT(*) FROM restaurants")
    suspend fun count(): Int
}
