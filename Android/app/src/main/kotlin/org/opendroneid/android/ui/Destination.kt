package org.opendroneid.android.ui

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList

/** A screen the app can show. The back stack is a list of these, with [Map] at the bottom. */
sealed interface Destination {
    /** The map with the drone list in a bottom sheet: the start destination. */
    data object Map : Destination

    /** The Wi-Fi networks around the phone, and what each probably is. */
    data object Wifi : Destination

    /** The Bluetooth LE devices around the phone, by kind. */
    data object Bluetooth : Destination

    data object Settings : Destination

    /** One drone's details, by its [org.opendroneid.android.store.Drone.id]. */
    data class DroneDetail(val droneId: Long) : Destination

    companion object {
        /** The destinations the bottom navigation bar switches between. */
        val topLevel: List<Destination> = listOf(Map, Wifi, Bluetooth, Settings)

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
            Wifi -> WIFI
            Bluetooth -> BLUETOOTH
            Settings -> SETTINGS
            is DroneDetail -> "$DRONE${destination.droneId}"
        }

        private fun decode(saved: String): Destination = when {
            saved == WIFI || saved == LEGACY_NEARBY_DEVICES -> Wifi
            saved == BLUETOOTH -> Bluetooth
            saved == SETTINGS -> Settings
            saved.startsWith(DRONE) -> saved.removePrefix(DRONE).toLongOrNull()?.let(::DroneDetail) ?: Map
            else -> Map
        }

        private const val MAP = "map"
        private const val WIFI = "wifi"
        private const val BLUETOOTH = "bluetooth"

        /** What the Wi-Fi tab was saved as, before it had that name. */
        private const val LEGACY_NEARBY_DEVICES = "nearby_devices"
        private const val SETTINGS = "settings"
        private const val DRONE = "drone:"
    }
}
