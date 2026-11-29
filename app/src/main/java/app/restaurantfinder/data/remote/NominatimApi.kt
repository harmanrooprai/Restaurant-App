package app.restaurantfinder.data.remote

import com.google.gson.annotations.SerializedName
import app.restaurantfinder.data.Place
import app.restaurantfinder.data.Restaurant
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * One Nominatim search hit.
 *
 * Coordinates arrive as JSON *strings* ("40.6526006"), not numbers, so they're kept as
 * String here and converted explicitly rather than relying on the parser to coerce them.
 */
data class NominatimPlaceDto(
    val name: String? = null,
    @SerializedName("display_name") val displayName: String? = null,
    val lat: String? = null,
    val lon: String? = null
)

/**
 * Reverse geocoding result.
 *
 * Only the [address] block is usable. Reverse geocoding returns the *nearest* mapped
 * feature, which is frequently not the restaurant - a test lookup matched an adjacent
 * loading dock - so the top-level name and type describe something else entirely.
 * `display_name` is accurate but far too long to show ("270, Broadway, Tribeca, Lower
 * Manhattan, Manhattan, New York County, New York, 10007, United States").
 */
data class NominatimReverseDto(
    val address: NominatimAddressDto? = null
)

data class NominatimAddressDto(
    @SerializedName("house_number") val houseNumber: String? = null,
    val road: String? = null,
    val city: String? = null,
    val town: String? = null,
    val village: String? = null,
    val suburb: String? = null
)

/**
 * A named venue found by searching Nominatim rather than Overpass.
 *
 * Nominatim indexes names, so it answers a partial-name search in well under a second
 * where an Overpass regex has to scan every venue in the area and times out. The trade is
 * thinner data: [extratags] may carry cuisine, but often doesn't.
 *
 * [osmClass] and [osmType] are the OSM `class`/`type` pair, e.g. amenity/restaurant. They
 * matter because a name search returns everything - a search for "BJ" turned up a
 * wholesale club, a petrol station and a landuse polygon alongside the restaurant.
 */
data class NominatimVenueDto(
    val name: String? = null,
    @SerializedName("display_name") val displayName: String? = null,
    val lat: String? = null,
    val lon: String? = null,
    @SerializedName("osm_id") val osmId: Long? = null,
    /** "node", "way" or "relation" - the id alone does not say which. */
    @SerializedName("osm_type") val osmType: String? = null,
    @SerializedName("class") val osmClass: String? = null,
    val type: String? = null,
    val address: NominatimAddressDto? = null,
    val extratags: Map<String, String>? = null
)

interface NominatimApi {

    @GET("search")
    suspend fun search(
        @Query("q") query: String,
        @Query("format") format: String,
        @Query("limit") limit: Int
    ): List<NominatimPlaceDto>

    /**
     * Name search restricted to a bounding box. `bounded=1` makes the viewbox a hard
     * limit rather than a preference, so results stay in the area the user is browsing.
     */
    @GET("search")
    suspend fun searchVenues(
        @Query("q") query: String,
        @Query("format") format: String,
        @Query("limit") limit: Int,
        @Query("bounded") bounded: Int,
        @Query("viewbox") viewbox: String,
        @Query("extratags") extratags: Int,
        @Query("addressdetails") addressDetails: Int
    ): List<NominatimVenueDto>

    @GET("reverse")
    suspend fun reverse(
        @Query("lat") latitude: Double,
        @Query("lon") longitude: Double,
        @Query("format") format: String,
        @Query("zoom") zoom: Int
    ): NominatimReverseDto
}

object NominatimClient {

    private const val BASE_URL = "https://nominatim.openstreetmap.org/"

    /** Building-level detail. Lower zooms return neighbourhoods or cities instead. */
    const val BUILDING_ZOOM = 18

    /**
     * Builds a street address in the same shape [OsmMapper] produces from `addr:*` tags,
     * so a looked-up address is indistinguishable from a tagged one.
     *
     * Returns null when there's no road: the remaining fields would yield something like
     * "New York" alone, which reads as an address without being one.
     */
    fun toAddress(dto: NominatimReverseDto): String? {
        val address = dto.address ?: return null
        val road = address.road?.trim()?.takeIf { it.isNotEmpty() } ?: return null

        val houseNumber = address.houseNumber?.trim().orEmpty()
        val streetLine = listOf(houseNumber, road).filter { it.isNotEmpty() }.joinToString(" ")

        // Nominatim puts the settlement under whichever of these fits the place.
        val locality = listOf(address.city, address.town, address.village, address.suburb)
            .firstOrNull { !it.isNullOrBlank() }
            ?.trim()
            .orEmpty()

        return listOf(streetLine, locality)
            .filter { it.isNotEmpty() }
            .joinToString(", ")
    }

    val api: NominatimApi by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(OsmHttp.client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(NominatimApi::class.java)
    }

    /**
     * Keeps only the food and drink venues from a name search.
     *
     * The filter is essential, not cosmetic: searching "BJ" returns a wholesale club, a
     * petrol station and a landuse polygon before it reaches the restaurant. Only
     * `class=amenity` entries whose `type` is one of the venue amenities are food places.
     */
    fun toVenues(
        results: List<NominatimVenueDto>,
        venueAmenities: List<String> = OverpassQueries.VENUE_AMENITIES
    ): List<Restaurant> =
        results.mapNotNull { dto ->
            if (!dto.osmClass.equals("amenity", ignoreCase = true)) return@mapNotNull null

            val venueType = dto.type?.trim()?.lowercase() ?: return@mapNotNull null
            if (venueType !in venueAmenities) return@mapNotNull null

            val latitude = dto.lat?.toDoubleOrNull() ?: return@mapNotNull null
            val longitude = dto.lon?.toDoubleOrNull() ?: return@mapNotNull null
            val osmId = dto.osmId ?: return@mapNotNull null

            val name = dto.name?.trim()?.takeIf { it.isNotEmpty() }
                ?: dto.displayName?.substringBefore(',')?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null

            Restaurant(
                osmId = osmId,
                name = name,
                // Nominatim only carries cuisine when extratags are requested, and often
                // not even then; the same "Unknown" fallback as the Overpass path.
                cuisine = OsmMapper.parseCuisine(dto.extratags?.get("cuisine")),
                address = dto.address?.let { toAddress(NominatimReverseDto(address = it)) }
                    .orEmpty(),
                latitude = latitude,
                longitude = longitude,
                venueType = venueType,
                sourceType = Restaurant.SOURCE_OSM,
                osmType = dto.osmType?.trim()?.lowercase().orEmpty()
            )
        }.distinctBy { it.osmId }

    fun toPlaces(results: List<NominatimPlaceDto>): List<Place> =
        results.mapNotNull { dto ->
            val latitude = dto.lat?.toDoubleOrNull() ?: return@mapNotNull null
            val longitude = dto.lon?.toDoubleOrNull() ?: return@mapNotNull null
            val display = dto.displayName?.takeIf { it.isNotBlank() } ?: return@mapNotNull null

            Place(
                // display_name is the fully qualified "Brooklyn, Kings County, New York,
                // United States", which is what makes ambiguous names distinguishable.
                name = dto.name?.takeIf { it.isNotBlank() } ?: display.substringBefore(','),
                displayName = display,
                latitude = latitude,
                longitude = longitude
            )
        }
}
