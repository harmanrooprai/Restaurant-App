package com.harman.restaurantfinderplus.data.remote

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.TimeUnit

/**
 * Shared HTTP setup for the OpenStreetMap services.
 *
 * Both Overpass and Nominatim require a User-Agent that identifies the application.
 * Nominatim in particular blocks requests without one, so this lives in one place rather
 * than being set per-client where it could be forgotten.
 */
object OsmHttp {

    const val USER_AGENT =
        "RestaurantFinderPlus/1.0 (https://github.com/harmanrooprai/Restaurant-App)"

    private val userAgentInterceptor = Interceptor { chain ->
        chain.proceed(
            chain.request().newBuilder()
                .header("User-Agent", USER_AGENT)
                .build()
        )
    }

    val client: OkHttpClient by lazy {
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
}
