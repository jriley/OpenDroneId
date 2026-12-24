package org.opendroneid.android.ui.scanindicator

import org.opendroneid.android.R
import org.opendroneid.android.app.screen.ScreenText
import org.opendroneid.android.scan.LocalRadioState

/** Names what the phone's radios are scanning. It keeps no state, so it can run on any thread. */
class ScanIndicatorPresenter(private val strings: ScreenText) {
    fun indicator(radios: LocalRadioState): ScanIndicatorState = when {
        radios.isBluetoothScanning && radios.isWifiScanning ->
            state(listOf(R.string.scan_indicator_ble, R.string.scan_indicator_wifi), R.string.scan_indicator_description_both)
        radios.isBluetoothScanning -> state(listOf(R.string.scan_indicator_ble), R.string.scan_indicator_description_ble)
        radios.isWifiScanning -> state(listOf(R.string.scan_indicator_wifi), R.string.scan_indicator_description_wifi)
        else -> ScanIndicatorState()
    }

    private fun state(names: List<Int>, description: Int) =
        ScanIndicatorState(label = names.joinToString(SEPARATOR) { strings.get(it) }, description = strings.get(description))

    private companion object {
        const val SEPARATOR = " · "
    }
}
