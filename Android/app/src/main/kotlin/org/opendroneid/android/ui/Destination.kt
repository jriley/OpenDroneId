package org.opendroneid.android.ui

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList

/** A screen the app can show. The back stack is a list of these, with [Map] at the bottom. */
sealed interface Destination {
    /** The map with the drone list in a bottom sheet: the start destination. */
    data object Map : Destination

    /** A placeholder for features to come, so the bar has a middle tab to test with. */
    data object ComingSoon : Destination

    data object Settings : Destination

    /** One drone's details, by its [org.opendroneid.android.store.Drone.id]. */
    data class DroneDetail(val droneId: Long) : Destination

    companion object {
        /** The destinations the bottom navigation bar switches between. */
        val topLevel: List<Destination> = listOf(Map, ComingSoon, Settings)

        /**
         * Saves the back stack as text, so it survives rotation and process death without the
         * Kotlin serialization plugin. A drone id restored after process death finds no drone,
         * and its detail screen says so.
         */
        val BackStackSaver: Saver<SnapshotStateList<Destination>, Any> = listSaver(
            save = { stack -> stack.map(::encode) },
            restore = { saved -> saved.map(::decode).toMutableStateList() },
        )

        private fun encode(destination: Destination): String = when (destination) {
            Map -> MAP
            ComingSoon -> COMING_SOON
            Settings -> SETTINGS
            is DroneDetail -> "$DRONE${destination.droneId}"
        }

        private fun decode(saved: String): Destination = when {
            saved == COMING_SOON -> ComingSoon
            saved == SETTINGS -> Settings
            saved.startsWith(DRONE) -> saved.removePrefix(DRONE).toLongOrNull()?.let(::DroneDetail) ?: Map
            else -> Map
        }

        private const val MAP = "map"
        private const val COMING_SOON = "coming_soon"
        private const val SETTINGS = "settings"
        private const val DRONE = "drone:"
    }
}
