package org.opendroneid.android.ui.map

import android.content.Context
import android.graphics.Color
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.preference.PreferenceManager
import kotlinx.coroutines.flow.Flow
import org.opendroneid.android.BuildConfig
import org.opendroneid.android.R
import org.opendroneid.android.protocol.LatLon
import org.osmdroid.config.Configuration
import org.osmdroid.events.DelayedMapListener
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.compass.CompassOverlay
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

/** The OpenStreetMap map, with the phone's location and a compass, as the Java screen had. */
@Composable
internal fun OsmDroneMap(markers: List<DroneMarker>, cameraTargets: Flow<LatLon>, onSelect: (Long) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val currentOnSelect = rememberUpdatedState(onSelect)
    var camera by rememberSaveable(stateSaver = MapCamera.Saver) { mutableStateOf<MapCamera?>(null) }
    val map = remember {
        osmMap(context, camera).apply {
            addMapListener(DelayedMapListener(CameraListener { camera = it }, CAMERA_SAVE_DELAY_MILLIS))
        }
    }
    val overlays = remember { OsmOverlays(map, hasCentred = camera != null) { id -> currentOnSelect.value(id) } }
    MapLifecycle(
        onEvent = { event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> map.onResume()
                Lifecycle.Event.ON_PAUSE -> map.onPause()
                else -> Unit
            }
        },
        onDispose = { map.onDetach() },
    )
    LaunchedEffect(map, cameraTargets) {
        cameraTargets.collect { map.controller.animateTo(it.geoPoint) }
    }
    // osmdroid draws past its own bounds, over the attribution above it.
    AndroidView(factory = { map }, modifier = modifier.clipToBounds(), update = { overlays.show(markers) })
}

private fun osmMap(context: Context, camera: MapCamera?): MapView {
    Configuration.getInstance().apply {
        load(context, PreferenceManager.getDefaultSharedPreferences(context))
        userAgentValue = BuildConfig.APPLICATION_ID
    }
    return MapView(context).apply {
        setTileSource(TileSourceFactory.MAPNIK)
        setMultiTouchControls(true)
        overlays += MyLocationNewOverlay(GpsMyLocationProvider(context), this).apply { enableMyLocation() }
        overlays += CompassOverlay(context, this).apply { enableCompass() }
        controller.setZoom(camera?.zoom ?: INITIAL_ZOOM)
        camera?.let { controller.setCenter(GeoPoint(it.latitude, it.longitude)) }
    }
}

/** Reports where the map looks after each pan or zoom. */
private class CameraListener(private val onMove: (MapCamera) -> Unit) : MapListener {
    override fun onScroll(event: ScrollEvent): Boolean = report(event.source)

    override fun onZoom(event: ZoomEvent): Boolean = report(event.source)

    private fun report(map: MapView): Boolean {
        onMove(MapCamera(map.mapCenter.latitude, map.mapCenter.longitude, map.zoomLevelDouble))
        return false
    }
}

/** The markers and tracks on [map], kept in step with the latest [DroneMarker]s. */
private class OsmOverlays(private val map: MapView, private var hasCentred: Boolean, private val onSelect: (Long) -> Unit) {
    private val drones = mutableMapOf<Long, Marker>()
    private val operators = mutableMapOf<Long, Marker>()
    private val tracks = mutableMapOf<Long, Polyline>()
    private val shownTracks = mutableMapOf<Long, List<LatLon>>()

    fun show(markers: List<DroneMarker>) {
        val ids = markers.mapTo(mutableSetOf(), DroneMarker::id)
        listOf(drones, operators, tracks).forEach { overlays ->
            overlays.keys.filter { it !in ids }.forEach { id -> overlays.remove(id)?.let(map.overlays::remove) }
        }
        shownTracks.keys.retainAll(ids)
        markers.forEach { marker ->
            val alpha = if (marker.isSelected) SELECTED_ALPHA else UNSELECTED_ALPHA
            showTrack(marker)
            marker.position?.let { position ->
                droneMarker(marker.id).apply {
                    this.position = position.geoPoint
                    title = marker.title
                    this.alpha = alpha
                }
                if (hasCentred.not()) {
                    hasCentred = true
                    map.controller.setZoom(FIRST_FIX_ZOOM)
                    map.controller.animateTo(position.geoPoint)
                }
            }
            marker.operatorPosition?.let { position ->
                operators.getOrPut(marker.id) { operatorMarker() }.apply {
                    this.position = position.geoPoint
                    title = marker.title
                    this.alpha = alpha
                }
            }
        }
        map.invalidate()
    }

    /** Converts the track only when it has changed: it keeps its list instance while the drone stands still. */
    private fun showTrack(marker: DroneMarker) {
        if (marker.track.size > 1 && shownTracks[marker.id] !== marker.track) {
            shownTracks[marker.id] = marker.track
            tracks.getOrPut(marker.id) { Polyline(map).also { it.outlinePaint.color = Color.RED; map.overlays.add(0, it) } }
                .setPoints(marker.track.map { it.geoPoint })
        }
    }

    private fun droneMarker(id: Long): Marker = drones.getOrPut(id) {
        Marker(map).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            setOnMarkerClickListener { marker, _ ->
                onSelect(id)
                Toast.makeText(map.context, marker.title, Toast.LENGTH_SHORT).show()
                true
            }
            map.overlays += this
        }
    }

    private fun operatorMarker(): Marker = Marker(map).apply {
        icon = ContextCompat.getDrawable(map.context, R.drawable.ic_pilot)
        setOnMarkerClickListener { marker, _ ->
            Toast.makeText(map.context, marker.title, Toast.LENGTH_SHORT).show()
            true
        }
        map.overlays += this
    }
}

private val LatLon.geoPoint: GeoPoint get() = GeoPoint(latitude, longitude)

private const val INITIAL_ZOOM = 3.0
private const val FIRST_FIX_ZOOM = 17.0
private const val CAMERA_SAVE_DELAY_MILLIS = 250L
internal const val SELECTED_ALPHA = 1f
internal const val UNSELECTED_ALPHA = 0.5f
