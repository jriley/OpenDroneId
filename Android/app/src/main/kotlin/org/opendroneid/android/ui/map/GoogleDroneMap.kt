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
import androidx.compose.ui.res.stringResource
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
import org.opendroneid.android.R
import org.opendroneid.android.protocol.LatLon
import org.opendroneid.android.store.Drone

/** The Google map, with the phone's location, a compass and zoom buttons, as the Java screen had. */
@Composable
internal fun GoogleDroneMap(content: MapContent, mapType: GoogleMapType, onSelect: (Long) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val currentOnSelect = rememberUpdatedState(onSelect)
    val unknown = stringResource(R.string.unknown)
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
    LaunchedEffect(overlays, content.selectedId) {
        content.drones.firstOrNull { it.id == content.selectedId }?.position?.let { overlays?.centreOn(it) }
    }
    SideEffect { overlays?.show(content, mapType, unknown) }
    AndroidView(factory = { view }, modifier = modifier)
}

/** The markers and tracks on [map], kept in step with each [MapContent]. */
private class GoogleOverlays(private val map: GoogleMap, hasLocation: Boolean, camera: MapCamera?, onSelect: (Long) -> Unit) {
    private val drones = mutableMapOf<Long, Marker>()
    private var hasCentred = camera != null
    private val operators = mutableMapOf<Long, Marker>()
    private val tracks = mutableMapOf<Long, Polyline>()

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

    fun show(content: MapContent, mapType: GoogleMapType, unknown: String) {
        map.mapType = mapType.code
        val ids = content.drones.mapTo(mutableSetOf(), Drone::id)
        drones.keys.filter { it !in ids }.forEach { drones.remove(it)?.remove() }
        operators.keys.filter { it !in ids }.forEach { operators.remove(it)?.remove() }
        tracks.keys.filter { it !in ids }.forEach { tracks.remove(it)?.remove() }
        content.drones.forEach { drone ->
            val alpha = if (drone.id == content.selectedId) SELECTED_ALPHA else UNSELECTED_ALPHA
            val name = drone.primaryUasId ?: unknown
            content.tracks[drone.id]?.takeIf { it.size > 1 }?.let { points ->
                tracks.getOrPut(drone.id) { map.addPolyline(PolylineOptions().color(Color.RED)) }.points = points.map { it.latLng }
            }
            drone.position?.let { position ->
                val marker = drones[drone.id] ?: map.addMarker(MarkerOptions().position(position.latLng))?.also { marker ->
                    marker.tag = drone.id
                    drones[drone.id] = marker
                    if (hasCentred.not()) {
                        hasCentred = true
                        map.moveCamera(CameraUpdateFactory.newLatLng(position.latLng))
                    }
                }
                marker?.apply {
                    this.position = position.latLng
                    title = name
                    this.alpha = alpha
                }
            }
            drone.operatorPosition?.let { position ->
                val marker = operators[drone.id]
                    ?: map.addMarker(MarkerOptions().position(position.latLng).icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE)))
                        ?.also { operators[drone.id] = it }
                marker?.apply {
                    this.position = position.latLng
                    title = name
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

    // Only called once the caller has checked ACCESS_FINE_LOCATION.
    @SuppressLint("MissingPermission")
    private fun showMyLocation() {
        map.isMyLocationEnabled = true
    }
}

private val LatLon.latLng: LatLng get() = LatLng(latitude, longitude)

private const val STREET_ZOOM = 17f
private const val ZOOM_SLACK = 2f
