package com.harman.restaurantfinderplus.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A single restaurant record. Room maps this data class directly to a SQLite table -
 * no separate schema file or migration boilerplate needed for a class this simple.
 */
@Entity(tableName = "restaurants")
data class Restaurant(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val cuisine: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val isFavorite: Boolean = false,
    val isVisited: Boolean = false,
    val personalNote: String = "",
    // "sample" for seeded dev data, "osm" for restaurants fetched from OpenStreetMap (Phase 2).
    val sourceType: String = "sample"
)
