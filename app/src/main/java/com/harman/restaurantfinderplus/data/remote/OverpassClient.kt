package com.harman.restaurantfinderplus.data.remote

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

object OverpassClient {

    private const val BASE_URL = "https://overpass-api.de/"

    /**
     * OSM's usage policy requires a User-Agent that identifies the application, so
     * operators can contact whoever is generating traffic. Sending the default OkHttp
     * agent risks being blocked.
     */
    private const val USER_AGENT =
        "RestaurantFinderPlus/1.0 (https://github.com/harmanrooprai/Restaurant-App)"

    private val TEXT_PLAIN = "text/plain; charset=utf-8".toMediaType()

    private val userAgentInterceptor = Interceptor { chain ->
        val request = chain.request().newBuilder()
            .header("User-Agent", USER_AGENT)
            .build()
        chain.proceed(request)
    }

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(userAgentInterceptor)
            // BASIC rather than BODY: an Overpass response for a dense city is megabytes
            // of JSON and logging it all would dwarf everything else in logcat.
            .addInterceptor(HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
            })
            .connectTimeout(15, TimeUnit.SECONDS)
            // Overpass queues requests under load and can legitimately take a while.
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    val api: OverpassApi by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(OverpassApi::class.java)
    }

    fun queryBody(overpassQl: String): RequestBody = overpassQl.toRequestBody(TEXT_PLAIN)
}
