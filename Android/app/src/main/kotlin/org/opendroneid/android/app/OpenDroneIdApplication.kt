package org.opendroneid.android.app

import android.app.Application
import ch.qos.logback.classic.Level
import org.opendroneid.android.BuildConfig
import org.opendroneid.android.logging.AppLogging
import org.opendroneid.android.scan.BluetoothRemoteIdScanner
import org.opendroneid.android.scan.BluetoothScans
import org.opendroneid.android.scan.LocalRadioActivity
import org.opendroneid.android.scan.RemoteIdReceiver
import org.opendroneid.android.scan.RemoteIdScanners
import org.opendroneid.android.scan.ScanSwitches
import org.opendroneid.android.scan.SharedScanSwitchPreference
import org.opendroneid.android.scan.WifiScans

class OpenDroneIdApplication : Application() {
    /**
     * The one receiver, shared by [ScanViewModel], which runs the scanning, and
     * [org.opendroneid.android.app.screen.ScreenViewModel], which shows what it hears. It lives as
     * long as the process; the scanning stops when the screen goes away.
     */
    val receiver: RemoteIdReceiver by lazy { RemoteIdReceiver(RemoteIdScanners.create(this, wifiScans, radioActivity), switches = scanSwitches.active) }

    /** Which scans the user has switched on in Settings, and whether the app shows. Every scan runs by these. */
    val scanSwitches: ScanSwitches by lazy { ScanSwitches(SharedScanSwitchPreference(this)) }

    /** What the phone's own radios are scanning, reported by the scanners the receiver and [wifiScans] run. */
    val radioActivity: LocalRadioActivity by lazy { LocalRadioActivity() }

    /**
     * The one Wi-Fi scan, shared by the Remote ID beacon scanner and the Wi-Fi devices list:
     * Android allows a foreground app 4 scans per 2 minutes. It runs while either one's switch is on.
     */
    val wifiScans: WifiScans by lazy { WifiScans(this, radioActivity) }

    /**
     * The unfiltered Bluetooth LE scan of the Bluetooth tab. Remote ID keeps its own filtered scan
     * in [receiver]; this one starts through the same scan limiter and runs while its switch is on.
     */
    val bluetoothScans: BluetoothScans by lazy { BluetoothScans(this, BluetoothRemoteIdScanner(this, radioActivity)) }

    override fun onCreate() {
        super.onCreate()
        // Debug builds log every sighting; release builds keep to info and above.
        AppLogging.install(if (BuildConfig.DEBUG) Level.TRACE else Level.INFO)
    }
}
