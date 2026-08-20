package com.harman.restaurantfinderplus.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The map's position lives here rather than in the map composable, because opening a
 * restaurant disposes that composable. Losing the zoom was half of the reported bug, so
 * that is the property worth pinning down.
 */
class MapCameraTest {

    private val camera = MapCamera(latitude = 40.7128, longitude = -74.0060, zoom = 18.0)

    @Test
    fun `re-centring moves the view to the new venue`() {
        val moved = camera.centredOn(51.5074, -0.1278)

        assertEquals(51.5074, moved.latitude, 0.00001)
        assertEquals(-0.1278, moved.longitude, 0.00001)
    }

    @Test
    fun `re-centring leaves the zoom untouched`() {
        // The whole point: tapping a pin should not throw away how far in the user zoomed.
        val moved = camera.centredOn(51.5074, -0.1278)
        assertEquals(18.0, moved.zoom, 0.0001)
    }

    @Test
    fun `a deep zoom survives re-centring just as a shallow one does`() {
        listOf(3.0, 12.5, 16.5, 21.0).forEach { zoom ->
            val moved = camera.copy(zoom = zoom).centredOn(1.0, 2.0)
            assertEquals(zoom, moved.zoom, 0.0001)
        }
    }

    @Test
    fun `centre exposes the position as a GeoPoint`() {
        assertEquals(GeoPoint(40.7128, -74.0060), camera.centre)
    }

    @Test
    fun `re-centring on the same place is a no-op`() {
        assertEquals(camera, camera.centredOn(camera.latitude, camera.longitude))
    }

    @Test
    fun `the default zoom is street level rather than district level`() {
        // Low enough and the lettered pins pile into an unreadable blob.
        assertEquals(16.5, MapCamera.DEFAULT_ZOOM, 0.0001)
    }
}
