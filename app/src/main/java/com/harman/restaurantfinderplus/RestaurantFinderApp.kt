package com.harman.restaurantfinderplus

import android.app.Application
import com.harman.restaurantfinderplus.data.DeviceLocationProvider
import com.harman.restaurantfinderplus.data.RestaurantDatabase
import com.harman.restaurantfinderplus.data.RestaurantRepository

/**
 * Holds the single Database/Repository instance for the process lifetime. This is
 * manual dependency injection - no Hilt/Koin - which is enough for an app this size
 * and keeps the architecture easy to follow while you're new to Android.
 */
class RestaurantFinderApp : Application() {
    val repository: RestaurantRepository by lazy {
        RestaurantRepository(
            database = RestaurantDatabase.getInstance(this),
            locationProvider = DeviceLocationProvider(this)
        )
    }
}
