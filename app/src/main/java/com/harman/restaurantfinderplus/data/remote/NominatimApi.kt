package com.harman.restaurantfinderplus.data.remote

import com.google.gson.annotations.SerializedName
import com.harman.restaurantfinderplus.data.Place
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

interface NominatimApi {

    @GET("search")
    suspend fun search(
        @Query("q") query: String,
        @Query("format") format: String,
        @Query("limit") limit: Int
    ): List<NominatimPlaceDto>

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
