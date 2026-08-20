package com.harman.restaurantfinderplus.ui.screens

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import com.harman.restaurantfinderplus.data.MapCamera
import com.harman.restaurantfinderplus.data.MapMarkers
import com.harman.restaurantfinderplus.data.MarkerStyle
import com.harman.restaurantfinderplus.data.Restaurant
import org.osmdroid.events.DelayedMapListener
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import com.harman.restaurantfinderplus.data.GeoPoint as AppGeoPoint
import org.osmdroid.util.GeoPoint as OsmGeoPoint

private const val MARKER_SIZE_DP = 28f

/**
 * Shows the same filtered venues as the list, as pins on OpenStreetMap tiles.
 *
 * osmdroid is a View library rather than a Compose one, so this bridges through
 * AndroidView. That brings the usual interop obligations: the MapView has a lifecycle of
 * its own, and its markers are mutable state that has to be reconciled by hand rather
 * than re-rendered declaratively.
 */
@Composable
fun RestaurantMapScreen(
    restaurants: List<Restaurant>,
    origin: AppGeoPoint?,
    camera: MapCamera?,
    onCameraMoved: (MapCamera) -> Unit,
    onRestaurantClick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (restaurants.isEmpty()) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Nothing to show on the map yet. Search for places first.",
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center
            )
        }
        return
    }

    // Restored from the ViewModel, which outlives this composable - opening a restaurant
    // disposes the map, so anything remembered here would be lost on the way back.
    val startCamera = remember {
        camera ?: MapCamera(
            latitude = origin?.latitude ?: restaurants[0].latitude,
            longitude = origin?.longitude ?: restaurants[0].longitude,
            zoom = MapCamera.DEFAULT_ZOOM
        )
    }

    // Follows the view so the drawn subset tracks where the user has panned to.
    var centre by remember { mutableStateOf(startCamera.centre) }

    val markers = remember(restaurants, centre) {
        MapMarkers.nearestTo(centre, restaurants)
    }

    val mapView = rememberMapView(startCamera.zoom)
    var hasCentred by remember { mutableStateOf(false) }

    val density = LocalDensity.current
    val markerSizePx = remember(density) { with(density) { MARKER_SIZE_DP.dp.roundToPx() } }
    val iconCache = remember(markerSizePx) { MarkerIconCache(markerSizePx) }

    // clipToBounds because Compose does not clip interop views to their layout bounds, and
    // osmdroid paints tiles past its own edges while applying scroll transforms - which is
    // what let it draw over the tab bar directly above it.
    Box(modifier = modifier.fillMaxSize().clipToBounds()) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize().clipToBounds(),
            update = { view ->
                // Centre once. Re-centring on every update would fight the user every
                // time they panned, since panning is what triggers an update.
                if (!hasCentred) {
                    view.controller.setCenter(
                        OsmGeoPoint(startCamera.latitude, startCamera.longitude)
                    )
                    hasCentred = true
                }

                view.overlays.clear()

                markers.visible.forEach { restaurant ->
                    view.overlays.add(
                        Marker(view).apply {
                            position = OsmGeoPoint(restaurant.latitude, restaurant.longitude)
                            // Centre anchor, because the icon is a disc rather than a
                            // pointed pin - a bottom anchor would sit it above its location.
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            icon = iconCache.iconFor(restaurant.name)
                            title = restaurant.name
                            snippet = listOf(
                                restaurant.cuisine,
                                Restaurant.venueTypeLabel(restaurant.venueType)
                            ).joinToString(" · ")
                            setOnMarkerClickListener { _, _ ->
                                // Bank the position before navigating away, since this
                                // composable is about to be disposed.
                                onCameraMoved(
                                    view.currentCamera()
                                        .centredOn(restaurant.latitude, restaurant.longitude)
                                )
                                onRestaurantClick(restaurant.id)
                                true
                            }
                        }
                    )
                }
                view.invalidate()
            }
        )

        if (markers.isCapped) {
            Text(
                text = "Showing ${markers.visible.size} of ${markers.total} — zoom in for more",
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(8.dp)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }

    DisposableEffect(mapView) {
        val listener = object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean = record()

            override fun onZoom(event: ZoomEvent?): Boolean = record()

            private fun record(): Boolean {
                val current = mapView.currentCamera()
                centre = current.centre
                onCameraMoved(current)
                return false
            }
        }
        // osmdroid fires scroll events continuously while dragging; the delay coalesces
        // them so overlays are rebuilt once the gesture settles rather than every frame.
        mapView.addMapListener(
            DelayedMapListener(listener, MAP_SETTLE_MS)
        )

        onDispose { mapView.overlays.clear() }
    }
}

private const val MAP_SETTLE_MS = 300L

private fun MapView.currentCamera(): MapCamera =
    MapCamera(mapCenter.latitude, mapCenter.longitude, zoomLevelDouble)

/**
 * Creates the MapView once and drives its lifecycle.
 *
 * Without the onPause/onDetach, osmdroid's tile-loading threads keep running after the
 * map leaves the screen - switching to the list tab and back would accumulate them.
 */
@Composable
private fun rememberMapView(initialZoom: Double): MapView {
    val context = LocalContext.current

    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            // The native half of the same guarantee: osmdroid overlays draw through the
            // View system, which the Compose clip does not govern.
            clipToOutline = true
            controller.setZoom(initialZoom)
        }
    }

    DisposableEffect(mapView) {
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDetach()
        }
    }
    return mapView
}

/**
 * Builds and reuses the lettered pin icons.
 *
 * Caching matters: the map draws up to 300 markers, and chains repeat heavily, so a
 * handful of distinct name/colour pairs typically covers the whole screen. Rendering a
 * fresh bitmap per marker would allocate hundreds of them on every pan.
 */
private class MarkerIconCache(private val sizePx: Int) {

    private val cache = mutableMapOf<String, Drawable>()

    fun iconFor(name: String): Drawable {
        val letter = MarkerStyle.letterFor(name)
        val color = MarkerStyle.colorFor(name)
        // Two venues sharing a name share an icon, which is the point of the whole scheme.
        return cache.getOrPut("$letter@$color") { draw(letter, color) }
    }

    private fun draw(letter: String, color: Int): Drawable {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val centre = sizePx / 2f
        val radius = centre - sizePx * 0.06f

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }
        canvas.drawCircle(centre, centre, radius, fill)

        // A white rim keeps pins legible against dark map features like water and parks.
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = sizePx * 0.08f
        }
        canvas.drawCircle(centre, centre, radius, rim)

        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = if (MarkerStyle.prefersDarkText(color)) Color.BLACK else Color.WHITE
            textSize = sizePx * 0.52f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        // Centring text vertically needs the font metrics; drawText places the baseline,
        // not the middle of the glyph.
        val baseline = centre - (text.descent() + text.ascent()) / 2f
        canvas.drawText(letter, centre, baseline, text)

        return BitmapDrawable(Resources.getSystem(), bitmap)
    }
}
