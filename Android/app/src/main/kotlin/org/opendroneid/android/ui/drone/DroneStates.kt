package org.opendroneid.android.ui.drone

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable

/**
 * One row of the drone list, ready to show: every value already formatted.
 *
 * @property hasId false until a Basic ID with an ID arrives; the row's icon stays faded until then.
 * @property signal the signal strength, when the radio reports one, and how long ago the drone was heard.
 */
@Immutable
data class DroneRowState(
    val id: Long,
    val ids: List<IdLine>,
    val hasId: Boolean,
    val summary: String,
    val signal: String,
    val isSelected: Boolean,
)

/** One of a drone's broadcast IDs. A long one is shown in smaller type. */
@Immutable
data class IdLine(val text: String, val isLong: Boolean)

/** What the detail screen shows. */
@Immutable
sealed interface DetailScreenState {
    /** Before the first state arrives. */
    data object Loading : DetailScreenState

    /** The drone has been cleared or has timed out, or didn't survive the app being stopped. */
    data object Gone : DetailScreenState

    data class Showing(val title: String, val sections: List<DetailSection>) : DetailScreenState
}

/**
 * One card on the detail screen.
 *
 * @property counter the message counter of the section's latest message, as "#12".
 * @property receivedAt when that message arrived.
 */
@Immutable
data class DetailSection(
    @StringRes val title: Int,
    val rows: List<DetailRow>,
    val counter: String? = null,
    val receivedAt: String? = null,
)

/** A label and its value. [isWarning] marks a value the app can't fully trust; [isMonospace] marks raw bytes. */
@Immutable
data class DetailRow(
    @StringRes val label: Int,
    val value: String,
    val isWarning: Boolean = false,
    val isMonospace: Boolean = false,
)
