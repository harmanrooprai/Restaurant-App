package com.harman.restaurantfinderplus.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A single restaurant record. Room maps this data class directly to a SQLite table -
 * no separate schema file or migration boilerplate needed for a class this simple.
 */
@Entity(
    tableName = "restaurants",
    // Unique so a repeated Overpass query can't insert the same place twice. SQLite
    // permits multiple NULLs in a unique index, so sample rows (osmId = null) coexist.
    indices = [Index(value = ["osmId"], unique = true)]
)
data class Restaurant(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    // OpenStreetMap element id; null for locally seeded sample data.
    val osmId: Long? = null,
    val name: String,
    val cuisine: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val isFavorite: Boolean = false,
    val isVisited: Boolean = false,
    val personalNote: String = "",
    // Set once a reverse-geocode lookup has come back empty, so a spot with genuinely no
    // nearby addressable feature isn't looked up again every time it's opened.
    val addressLookupFailed: Boolean = false,
    // Where the row came from. Every restaurant is fetched from OpenStreetMap now that
    // the seeded development data has been removed.
    val sourceType: String = SOURCE_OSM
) {
    companion object {
        const val SOURCE_OSM = "osm"
    }
}
