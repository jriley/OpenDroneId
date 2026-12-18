package org.opendroneid.android.app

import android.app.Application
import ch.qos.logback.classic.Level
import org.opendroneid.android.BuildConfig
import org.opendroneid.android.logging.AppLogging

class OpenDroneIdApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        // Debug builds log every sighting; release builds keep to info and above.
        AppLogging.install(if (BuildConfig.DEBUG) Level.TRACE else Level.INFO)
    }
}
