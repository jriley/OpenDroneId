package org.opendroneid.android.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import org.opendroneid.android.app.ScanViewModel
import org.opendroneid.android.app.screen.ScreenViewModel
import org.opendroneid.android.bluetooth.BluetoothViewModel
import org.opendroneid.android.nearby.NearbyViewModel
import org.opendroneid.android.ui.scanindicator.ScanIndicatorViewModel
import org.opendroneid.android.ui.startup.StartupViewModel
import org.opendroneid.android.ui.theme.OpenDroneIdTheme

/** The receiver's only activity. The screens are Compose; see [OpenDroneIdApp]. */
class MainActivity : ComponentActivity() {
    private val scan: ScanViewModel by viewModels { ScanViewModel.Factory }
    private val screens: ScreenViewModel by viewModels { ScreenViewModel.Factory }
    private val nearby: NearbyViewModel by viewModels { NearbyViewModel.Factory }
    private val bluetooth: BluetoothViewModel by viewModels { BluetoothViewModel.Factory }
    private val scanIndicator: ScanIndicatorViewModel by viewModels { ScanIndicatorViewModel.Factory }
    private val startup: StartupViewModel by viewModels { StartupViewModel.Factory }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            OpenDroneIdTheme { OpenDroneIdApp(scan, screens, nearby, bluetooth, startup, scanIndicator.indicator) }
        }
    }
}
