package com.harman.restaurantfinderplus.data.remote

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

object OverpassClient {

    private const val BASE_URL = "https://overpass-api.de/"

    private val TEXT_PLAIN = "text/plain; charset=utf-8".toMediaType()

    val api: OverpassApi by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(OsmHttp.client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(OverpassApi::class.java)
    }

    fun queryBody(overpassQl: String): RequestBody = overpassQl.toRequestBody(TEXT_PLAIN)
}
