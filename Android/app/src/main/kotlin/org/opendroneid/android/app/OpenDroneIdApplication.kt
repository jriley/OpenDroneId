package org.opendroneid.android.app

import android.app.Application
import ch.qos.logback.classic.Level
import org.opendroneid.android.BuildConfig
import org.opendroneid.android.logging.AppLogging
import org.opendroneid.android.scan.RemoteIdReceiver
import org.opendroneid.android.scan.RemoteIdScanners

class OpenDroneIdApplication : Application() {
    /**
     * The one receiver, shared by [ScanViewModel], which runs the scanning, and
     * [org.opendroneid.android.app.screen.ScreenViewModel], which shows what it hears. It lives as
     * long as the process; the scanning stops when the screen goes away.
     */
    val receiver: RemoteIdReceiver by lazy { RemoteIdReceiver(RemoteIdScanners.create(this)) }

    override fun onCreate() {
        super.onCreate()
        // Debug builds log every sighting; release builds keep to info and above.
        AppLogging.install(if (BuildConfig.DEBUG) Level.TRACE else Level.INFO)
    }
}
