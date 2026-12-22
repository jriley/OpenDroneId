package org.opendroneid.android.ui.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.opendroneid.android.BuildConfig
import org.opendroneid.android.protocol.LatLon
import org.opendroneid.android.store.Drone

/**
 * Everything the map draws: a marker for each drone with a position and one for its operator,
 * the drone's track, and which drone is selected.
 */
data class MapContent(
    val drones: List<Drone> = emptyList(),
    val tracks: Map<Long, List<LatLon>> = emptyMap(),
    val selectedId: Long? = null,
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
 * Tapping a drone's marker calls [onSelect] with its [Drone.id]; selecting a drone pans to it.
 */
@Composable
fun DroneMap(
    content: MapContent,
    googleMapType: GoogleMapType,
    onSelect: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (BuildConfig.USE_GOOGLE_MAPS) {
        GoogleDroneMap(content, googleMapType, onSelect, modifier)
    } else {
        OsmDroneMap(content, onSelect, modifier)
    }
}

/** Where a drone is, when known. */
internal val Drone.position: LatLon? get() = location?.message?.position

/** Where its operator is, when the drone says. */
internal val Drone.operatorPosition: LatLon? get() = system?.message?.operatorPosition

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
