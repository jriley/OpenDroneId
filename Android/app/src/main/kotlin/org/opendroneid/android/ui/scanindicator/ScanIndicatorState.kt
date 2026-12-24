package org.opendroneid.android.ui.scanindicator

import androidx.compose.runtime.Immutable

/**
 * The scanning indicator, every value formatted. Hidden while [label] is blank.
 *
 * @property label what is scanning, such as "BLE · Wi-Fi".
 * @property description the same for a screen reader, such as "Scanning BLE and Wi-Fi".
 */
@Immutable
data class ScanIndicatorState(val label: String = "", val description: String = "") {
    val isVisible: Boolean get() = label.isNotEmpty()
}
