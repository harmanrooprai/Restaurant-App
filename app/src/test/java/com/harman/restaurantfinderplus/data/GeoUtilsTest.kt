package com.harman.restaurantfinderplus.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoUtilsTest {

    @Test
    fun `distance to the same point is zero`() {
        val point = GeoPoint(40.7128, -74.0060)
        assertEquals(0.0, GeoUtils.distanceMeters(point, 40.7128, -74.0060), 0.001)
    }

    @Test
    fun `one degree of latitude is about 111 km`() {
        val point = GeoPoint(0.0, 0.0)
        val distance = GeoUtils.distanceMeters(point, 1.0, 0.0)
        assertEquals(111_195.0, distance, 500.0)
    }

    @Test
    fun `known distance across Manhattan`() {
        // City Hall to Times Square, roughly 5.25 km by great-circle.
        val cityHall = GeoPoint(40.7128, -74.0060)
        val distance = GeoUtils.distanceMeters(cityHall, 40.7580, -73.9855)
        assertEquals(5_250.0, distance, 150.0)
    }

    @Test
    fun `distance is symmetric`() {
        val a = GeoPoint(51.5074, -0.1278)
        val forward = GeoUtils.distanceMeters(a, 48.8566, 2.3522)
        val backward = GeoUtils.distanceMeters(GeoPoint(48.8566, 2.3522), 51.5074, -0.1278)
        assertEquals(forward, backward, 0.001)
    }

    @Test
    fun `London to Paris is about 344 km`() {
        val london = GeoPoint(51.5074, -0.1278)
        val distance = GeoUtils.distanceMeters(london, 48.8566, 2.3522)
        assertEquals(344_000.0, distance, 5_000.0)
    }

    @Test
    fun `sorting by distance orders nearest first`() {
        val origin = GeoPoint(40.7128, -74.0060)
        val near = GeoUtils.distanceMeters(origin, 40.7130, -74.0062)
        val far = GeoUtils.distanceMeters(origin, 40.7580, -73.9855)
        assertTrue("expected $near to be less than $far", near < far)
    }

    @Test
    fun `handles crossing the antimeridian without exploding`() {
        val origin = GeoPoint(0.0, 179.9)
        val distance = GeoUtils.distanceMeters(origin, 0.0, -179.9)
        // 0.2 degrees of longitude at the equator, not most of the way around the world.
        assertEquals(22_240.0, distance, 500.0)
    }
}
