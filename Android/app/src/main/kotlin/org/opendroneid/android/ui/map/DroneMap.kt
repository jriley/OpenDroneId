package org.opendroneid.android.ui.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.Flow
import org.opendroneid.android.BuildConfig
import org.opendroneid.android.protocol.LatLon
import org.opendroneid.android.ui.drone.DroneRowState

/**
 * What the map screen shows, ready to draw: the sheet's header and rows, and the map's markers.
 *
 * @property droneCount the sheet's header, such as "2 drones".
 */
@Immutable
data class MapScreenState(
    val droneCount: String = "",
    val canClear: Boolean = false,
    val rows: List<DroneRowState> = emptyList(),
    val markers: List<DroneMarker> = emptyList(),
)

/**
 * One drone on the map: its marker, its operator's marker and its track, each when known.
 *
 * @property track where the drone has been, oldest first. The same list instance while the drone
 *   hasn't moved, so the map can skip redrawing it.
 */
@Immutable
data class DroneMarker(
    val id: Long,
    val title: String,
    val position: LatLon?,
    val operatorPosition: LatLon?,
    val track: List<LatLon>,
    val isSelected: Boolean,
)

/** Google's map types, for the Google Maps build. */
enum class GoogleMapType(val code: Int) {
    NORMAL(1),
    SATELLITE(2),
    TERRAIN(3),
    HYBRID(4),
    NONE(0),
}

/**
 * The map, OpenStreetMap unless the app was built with `org.gradle.project.map=google_map`.
 * Tapping a marker calls [onSelect] with the drone's id; the map pans to each of [cameraTargets].
 */
@Composable
fun DroneMap(
    markers: List<DroneMarker>,
    cameraTargets: Flow<LatLon>,
    googleMapType: GoogleMapType,
    onSelect: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (BuildConfig.USE_GOOGLE_MAPS) {
        GoogleDroneMap(markers, cameraTargets, googleMapType, onSelect, modifier)
    } else {
        OsmDroneMap(markers, cameraTargets, onSelect, modifier)
    }
}

/**
 * Where the map is looking. Saved when the map leaves the screen, so it comes back where the user
 * left it after a drone's details or a rotation, instead of jumping back to the first drone.
 */
data class MapCamera(val latitude: Double, val longitude: Double, val zoom: Double) {
    companion object {
        val Saver: Saver<MapCamera?, Any> = Saver(
            save = { camera -> camera?.let { listOf(it.latitude, it.longitude, it.zoom) } },
            restore = { saved -> (saved as? List<*>)?.filterIsInstance<Double>()?.takeIf { it.size == 3 }?.let { MapCamera(it[0], it[1], it[2]) } },
        )
    }
}

/** Forwards the screen's lifecycle events to a map view, and [onDispose] when the map leaves the screen. */
@Composable
internal fun MapLifecycle(onEvent: (Lifecycle.Event) -> Unit, onDispose: (Lifecycle.State) -> Unit) {
    val owner = LocalLifecycleOwner.current
    val currentOnEvent = rememberUpdatedState(onEvent)
    val currentOnDispose = rememberUpdatedState(onDispose)
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> currentOnEvent.value(event) }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            currentOnDispose.value(owner.lifecycle.currentState)
        }
    }
}
