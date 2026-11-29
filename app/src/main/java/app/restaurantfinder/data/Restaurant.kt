package app.restaurantfinder.data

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
    // 0 means unrated. An Int rather than a nullable column keeps the migration simple and
    // avoids null handling at every read site.
    val rating: Int = 0,
    // Set once a reverse-geocode lookup has come back empty, so a spot with genuinely no
    // nearby addressable feature isn't looked up again every time it's opened.
    val addressLookupFailed: Boolean = false,
    // The OSM `amenity` value: restaurant, fast_food, cafe, bar, pub, food_court,
    // ice_cream. Kept raw so the filter matches what OSM actually stores.
    val venueType: String = VENUE_RESTAURANT,
    // Where the row came from. Every restaurant is fetched from OpenStreetMap now that
    // the seeded development data has been removed.
    val sourceType: String = SOURCE_OSM,
    // False only for a venue imported from a shared link that no lookup could place, and
    // whose link carried no coordinates either. An explicit column rather than treating
    // 0,0 as a sentinel: that is exactly the pattern MIGRATION_3_4 retired for addresses,
    // and 0,0 is a real coordinate in the Gulf of Guinea, so the map drew a pin there.
    val hasLocation: Boolean = true,
    // The OSM element kind - node, way or relation. Node and way ids come from separate
    // spaces, so the id alone does not identify an element; kept so a shared link can say
    // which one to fetch instead of guessing.
    val osmType: String = ""
) {
    companion object {
        const val SOURCE_OSM = "osm"
        const val VENUE_RESTAURANT = "restaurant"

        /** Turns an OSM amenity value into something presentable: fast_food -> Fast food. */
        fun venueTypeLabel(venueType: String): String =
            venueType.replace('_', ' ')
                .replaceFirstChar { it.uppercase() }
    }
}
