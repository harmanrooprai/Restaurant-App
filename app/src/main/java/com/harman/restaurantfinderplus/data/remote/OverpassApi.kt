package com.harman.restaurantfinderplus.data.remote

import okhttp3.RequestBody
import retrofit2.http.Body
import retrofit2.http.POST

/**
 * Overpass isn't REST - there are no query parameters to model. The entire request is
 * a raw Overpass QL program POSTed as the body, so this takes a RequestBody rather than
 * typed args and Retrofit just handles transport plus JSON deserialization.
 */
interface OverpassApi {

    @POST("api/interpreter")
    suspend fun query(@Body query: RequestBody): OverpassResponse
}

object OverpassQueries {

    /**
     * `node` covers restaurants mapped as a single point, `way` covers those mapped as a
     * building outline. `out center tags` gives ways a synthesized centre point so both
     * kinds come back with usable coordinates.
     */
    fun nearbyRestaurants(latitude: Double, longitude: Double, radiusMeters: Int): String =
        """
        [out:json][timeout:25];
        (
          node["amenity"="restaurant"](around:$radiusMeters,$latitude,$longitude);
          way["amenity"="restaurant"](around:$radiusMeters,$latitude,$longitude);
        );
        out center tags;
        """.trimIndent()
}
