package com.harman.restaurantfinderplus

import android.app.Application
import android.content.Context
import com.harman.restaurantfinderplus.data.DeviceLocationProvider
import com.harman.restaurantfinderplus.data.RestaurantDatabase
import com.harman.restaurantfinderplus.data.RestaurantRepository
import com.harman.restaurantfinderplus.data.remote.OsmHttp
import org.osmdroid.config.Configuration
import java.io.File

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

    override fun onCreate() {
        super.onCreate()
        configureOsmdroid()
    }

    /**
     * Must run before any MapView is constructed.
     *
     * The User-Agent is the part that matters: OSM's tile policy requires one that
     * identifies the application and blocks osmdroid's default. A rejected request shows
     * up as a blank grey map rather than an error, so getting this wrong is silent.
     */
    private fun configureOsmdroid() {
        val configuration = Configuration.getInstance()

        // osmdroid's own preferences store. Deliberately a plain SharedPreferences rather
        // than androidx.preference.PreferenceManager, which would be a whole dependency
        // pulled in for one call.
        configuration.load(this, getSharedPreferences("osmdroid", Context.MODE_PRIVATE))

        configuration.userAgentValue = OsmHttp.USER_AGENT

        // App-private storage, so tile caching needs no storage permission on any
        // supported API level.
        val base = File(filesDir, "osmdroid")
        configuration.osmdroidBasePath = base
        configuration.osmdroidTileCache = File(base, "tiles")
    }
}
