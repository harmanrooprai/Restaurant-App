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

interface NominatimApi {

    @GET("search")
    suspend fun search(
        @Query("q") query: String,
        @Query("format") format: String,
        @Query("limit") limit: Int
    ): List<NominatimPlaceDto>
}

object NominatimClient {

    private const val BASE_URL = "https://nominatim.openstreetmap.org/"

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
