package org.opendroneid.android.ui.nearby

import androidx.compose.runtime.Immutable

/**
 * One device in the nearby list, every value formatted. A blank [makerLine] or [clueSummary] is not shown.
 *
 * @property addresses the hardware addresses, upper-case with colons, comma separated.
 * @property bands the bands it was heard on, such as "2.4 GHz, 5 GHz".
 * @property clueSummary why it looks like a drone; blank for anything else.
 */
@Immutable
data class NearbyRowState(
    val id: String,
    val title: String,
    val makerLine: String,
    val kindLabel: String,
    val addresses: String,
    val bands: String,
    val signal: String,
    val clueSummary: String,
    val isProbableDrone: Boolean,
)

/** What the nearby-devices screen shows. */
@Immutable
sealed interface NearbyScreenState {
    /** Nothing heard yet, or nothing around. */
    data object Searching : NearbyScreenState

    /** The user switched the Wi-Fi devices scan off in Settings. */
    data object ScanningOff : NearbyScreenState

    data object NeedsLocationPermission : NearbyScreenState

    data object WifiOff : NearbyScreenState

    data object Unsupported : NearbyScreenState

    /**
     * Probable drones first, then the strongest signal.
     *
     * @property leadingDroneId the first row's id when that row is a probable drone, blank otherwise.
     * The list scrolls to the top when it changes, so a drone that appears is not left above the view.
     */
    data class Showing(val rows: List<NearbyRowState>, val leadingDroneId: String = "") : NearbyScreenState
}
