package org.opendroneid.android.ui.bluetooth

import androidx.compose.runtime.Immutable

/**
 * One Bluetooth device in the list, every value formatted. A blank [kindLine] or [note] is not shown.
 *
 * @property title the name it advertises, or what it probably is.
 * @property kindLine what it probably is and who made it, such as "Earbuds · Apple".
 * @property address the current address, with how many it has had when it changes.
 * @property signal the signal strength, and whether it accepts connections.
 * @property note for a Remote ID drone, where to see it; blank for anything else.
 */
@Immutable
data class BluetoothRowState(
    val id: String,
    val title: String,
    val kindLine: String,
    val address: String,
    val signal: String,
    val note: String,
    val isDrone: Boolean,
    val isTracker: Boolean,
)

/** What the Bluetooth screen shows. */
@Immutable
sealed interface BluetoothScreenState {
    /** Nothing heard yet, or nothing around. */
    data object Searching : BluetoothScreenState

    data object NeedsPermission : BluetoothScreenState

    data object BluetoothOff : BluetoothScreenState

    data object Unsupported : BluetoothScreenState

    /**
     * Drones first, then the strongest signal.
     *
     * @property summary the counts by kind, such as "3 phones · 2 earbuds · 1 tracker".
     * @property leadingDroneId the first row's id when that row is a drone, blank otherwise.
     * The list scrolls to the top when it changes, so a drone that appears is not left above the view.
     */
    data class Showing(val summary: String, val rows: List<BluetoothRowState>, val leadingDroneId: String = "") : BluetoothScreenState
}
