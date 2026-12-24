package org.opendroneid.android.scan

import android.content.Context
import org.opendroneid.android.BuildConfig

/**
 * The scanners a [RemoteIdReceiver] runs.
 *
 * @property diagnostic an unfiltered Bluetooth scan for troubleshooting; null to not run one.
 */
class RemoteIdScanners(
    val bluetooth: SightingSource,
    val wifiBeacon: SightingSource,
    val wifiAware: SightingSource,
    val diagnostic: BluetoothDiagnosticScanner? = null,
) {
    companion object {
        /** The phone's own scanners; the Wi-Fi beacon scanner reads [wifiScans], shared with the other Wi-Fi users. Debug builds also run the diagnostic scan by default. */
        fun create(context: Context, wifiScans: WifiScanSource, radioActivity: LocalRadioActivity, runDiagnosticScan: Boolean = BuildConfig.DEBUG): RemoteIdScanners =
            BluetoothRemoteIdScanner(context, radioActivity).let { bluetooth ->
                RemoteIdScanners(
                    bluetooth = bluetooth,
                    wifiBeacon = WifiBeaconScanner(wifiScans),
                    wifiAware = WifiAwareScanner(context),
                    diagnostic = bluetooth.takeIf { runDiagnosticScan }?.let(::BluetoothDiagnosticScanner),
                )
            }
    }
}
