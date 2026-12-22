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
        /** The phone's own scanners. Debug builds also run the diagnostic scan by default. */
        @JvmStatic
        @JvmOverloads
        fun create(context: Context, runDiagnosticScan: Boolean = BuildConfig.DEBUG): RemoteIdScanners =
            BluetoothRemoteIdScanner(context).let { bluetooth ->
                RemoteIdScanners(
                    bluetooth = bluetooth,
                    wifiBeacon = WifiBeaconScanner(context),
                    wifiAware = WifiAwareScanner(context),
                    diagnostic = bluetooth.takeIf { runDiagnosticScan }?.let(::BluetoothDiagnosticScanner),
                )
            }
    }
}
