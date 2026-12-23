package org.opendroneid.android.ui.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.Polyline
import com.google.android.gms.maps.model.PolylineOptions
import kotlinx.coroutines.flow.Flow
import org.opendroneid.android.protocol.LatLon

/** The Google map, with the phone's location, a compass and zoom buttons, as the Java screen had. */
@Composable
internal fun GoogleDroneMap(
    markers: List<DroneMarker>,
    cameraTargets: Flow<LatLon>,
    mapType: GoogleMapType,
    onSelect: (Long) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val currentOnSelect = rememberUpdatedState(onSelect)
    val view = remember { MapView(context) }
    var overlays by remember { mutableStateOf<GoogleOverlays?>(null) }
    var camera by rememberSaveable(stateSaver = MapCamera.Saver) { mutableStateOf<MapCamera?>(null) }
    MapLifecycle(
        onEvent = { event ->
            when (event) {
                Lifecycle.Event.ON_CREATE -> view.onCreate(Bundle())
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        },
        onDispose = { state ->
            if (state.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if (state.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            view.onDestroy()
        },
    )
    LaunchedEffect(view) {
        view.getMapAsync { map ->
            val hasLocation = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            overlays = GoogleOverlays(map, hasLocation, camera) { id -> currentOnSelect.value(id) }
            map.setOnCameraIdleListener { camera = map.cameraPosition.let { MapCamera(it.target.latitude, it.target.longitude, it.zoom.toDouble()) } }
        }
    }
    LaunchedEffect(overlays, cameraTargets) {
        overlays?.let { ready -> cameraTargets.collect(ready::centreOn) }
    }
    SideEffect { overlays?.show(markers, mapType) }
    AndroidView(factory = { view }, modifier = modifier)
}

/** The markers and tracks on [map], kept in step with the latest [DroneMarker]s. */
private class GoogleOverlays(private val map: GoogleMap, hasLocation: Boolean, camera: MapCamera?, onSelect: (Long) -> Unit) {
    private val drones = mutableMapOf<Long, Marker>()
    private var hasCentred = camera != null
    private val operators = mutableMapOf<Long, Marker>()
    private val tracks = mutableMapOf<Long, Polyline>()
    private val shownTracks = mutableMapOf<Long, List<LatLon>>()
    private var shownMapType: GoogleMapType? = null

    init {
        map.uiSettings.apply {
            isCompassEnabled = true
            isZoomControlsEnabled = true
            isMapToolbarEnabled = false
            isMyLocationButtonEnabled = hasLocation
        }
        if (hasLocation) showMyLocation()
        camera?.let { map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(it.latitude, it.longitude), it.zoom.toFloat())) }
        map.setOnMarkerClickListener { marker ->
            (marker.tag as? Long)?.let(onSelect)
            marker.tag is Long
        }
    }

    fun show(markers: List<DroneMarker>, mapType: GoogleMapType) {
        if (mapType != shownMapType) {
            map.mapType = mapType.code
            shownMapType = mapType
        }
        val ids = markers.mapTo(mutableSetOf(), DroneMarker::id)
        drones.keys.filter { it !in ids }.forEach { drones.remove(it)?.remove() }
        operators.keys.filter { it !in ids }.forEach { operators.remove(it)?.remove() }
        tracks.keys.filter { it !in ids }.forEach { tracks.remove(it)?.remove() }
        shownTracks.keys.retainAll(ids)
        markers.forEach { shown ->
            val alpha = if (shown.isSelected) SELECTED_ALPHA else UNSELECTED_ALPHA
            showTrack(shown)
            shown.position?.let { position ->
                val marker = drones[shown.id] ?: map.addMarker(MarkerOptions().position(position.latLng))?.also { marker ->
                    marker.tag = shown.id
                    drones[shown.id] = marker
                    if (hasCentred.not()) {
                        hasCentred = true
                        map.animateCamera(CameraUpdateFactory.newLatLngZoom(position.latLng, STREET_ZOOM))
                    }
                }
                marker?.apply {
                    this.position = position.latLng
                    title = shown.title
                    this.alpha = alpha
                }
            }
            shown.operatorPosition?.let { position ->
                val marker = operators[shown.id]
                    ?: map.addMarker(MarkerOptions().position(position.latLng).icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)))
                        ?.also { operators[shown.id] = it }
                marker?.apply {
                    this.position = position.latLng
                    title = shown.title
                    this.alpha = alpha
                }
            }
        }
    }

    /** Pans to [position], and zooms to street level when the map is far from it. */
    fun centreOn(position: LatLon) {
        val zoom = map.cameraPosition.zoom
        map.animateCamera(
            if (zoom in (STREET_ZOOM - ZOOM_SLACK)..(STREET_ZOOM + ZOOM_SLACK)) {
                CameraUpdateFactory.newLatLng(position.latLng)
            } else {
                CameraUpdateFactory.newLatLngZoom(position.latLng, STREET_ZOOM)
            },
        )
    }

    /** Converts the track only when it has changed: it keeps its list instance while the drone stands still. */
    private fun showTrack(marker: DroneMarker) {
        if (marker.track.size > 1 && shownTracks[marker.id] !== marker.track) {
            shownTracks[marker.id] = marker.track
            tracks.getOrPut(marker.id) { map.addPolyline(PolylineOptions().color(Color.RED)) }.points = marker.track.map { it.latLng }
        }
    }

    // Only called once the caller has checked ACCESS_FINE_LOCATION.
    @SuppressLint("MissingPermission")
    private fun showMyLocation() {
        map.isMyLocationEnabled = true
    }
}

private val LatLon.latLng: LatLng get() = LatLng(latitude, longitude)

private const val STREET_ZOOM = 17f
private const val ZOOM_SLACK = 2f
