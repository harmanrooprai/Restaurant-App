package com.harman.restaurantfinderplus.data

import kotlinx.coroutines.flow.Flow

/**
 * Sits between the ViewModel and the DAO. Today it's a thin pass-through, but this is
 * where Phase 2's "merge OSM results into Room" logic and any future data-source
 * switching will live, without the ViewModel needing to know where data comes from.
 */
class RestaurantRepository(private val dao: RestaurantDao) {

    suspend fun seedIfEmpty() {
        if (dao.count() == 0) {
            dao.insertAll(SampleData.restaurants)
        }
    }

    fun search(
        query: String = "",
        favoritesOnly: Boolean = false,
        visitedOnly: Boolean = false,
        cuisine: String = ""
    ): Flow<List<Restaurant>> = dao.search(query, favoritesOnly, visitedOnly, cuisine)

    fun getById(id: Long): Flow<Restaurant?> = dao.getById(id)

    fun getAllCuisines(): Flow<List<String>> = dao.getAllCuisines()

    suspend fun setFavorite(restaurant: Restaurant, isFavorite: Boolean) {
        dao.update(restaurant.copy(isFavorite = isFavorite))
    }

    suspend fun setVisited(restaurant: Restaurant, isVisited: Boolean) {
        dao.update(restaurant.copy(isVisited = isVisited))
    }

    suspend fun updateNote(restaurant: Restaurant, note: String) {
        dao.update(restaurant.copy(personalNote = note))
    }
}
