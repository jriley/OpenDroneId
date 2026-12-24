package org.opendroneid.android.nearby

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.opendroneid.android.app.screen.FakeScreenText
import org.opendroneid.android.scan.FakeScanSwitchPreference
import org.opendroneid.android.scan.RemoteIdReceiver
import org.opendroneid.android.scan.RemoteIdScanners
import org.opendroneid.android.scan.Sighting
import org.opendroneid.android.scan.SightingSource
import org.opendroneid.android.scan.ScanKind
import org.opendroneid.android.scan.ScanSwitches
import org.opendroneid.android.scan.WifiAvailability
import org.opendroneid.android.scan.WifiBeaconScanner
import org.opendroneid.android.scan.WifiScanBatch
import org.opendroneid.android.scan.WifiScanSource

/**
 * The one Wi-Fi scan runs while it has a collector. The Remote ID beacon scanner collects while its
 * switch is on, and the Wi-Fi devices list while its own is, so the scan runs while either is on.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WifiScanSharingTest {
    private val dispatcher = StandardTestDispatcher()
    private val switches = ScanSwitches(FakeScanSwitchPreference()).also { it.setForeground(true) }
    private val scan = CountingWifiScan()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `the scan runs while either switch is on and stops when both are off`() = runTest(dispatcher) {
        val receiver = RemoteIdReceiver(
            scanners = RemoteIdScanners(NoSightings, WifiBeaconScanner(scan), NoSightings),
            scope = backgroundScope,
            switches = switches.active,
        )
        val viewModel = NearbyViewModel(
            source = PhoneWifiObservationSource(scan),
            store = NearbyDeviceStore(),
            presenter = NearbyPresenter(FakeScreenText()),
            switches = switches,
            backgroundDispatcher = dispatcher,
        )
        try {
            receiver.start()
            runCurrent()
            assertEquals("both on", true, scan.isRunning)

            switches.set(ScanKind.WifiRemoteId, false)
            runCurrent()
            assertEquals("only the devices list", true, scan.isRunning)

            switches.set(ScanKind.WifiRemoteId, true)
            switches.set(ScanKind.WifiDevices, false)
            runCurrent()
            assertEquals("only the beacons", true, scan.isRunning)

            switches.set(ScanKind.WifiRemoteId, false)
            runCurrent()
            assertEquals("both off", false, scan.isRunning)

            switches.set(ScanKind.WifiDevices, true)
            runCurrent()
            assertEquals("devices back on", true, scan.isRunning)
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    private object NoSightings : SightingSource {
        override fun sightings(): Flow<Sighting> = emptyFlow()
    }

    /** Counts its collectors, as the shared scan counts its subscribers. */
    private class CountingWifiScan : WifiScanSource {
        private var collectors = 0
        val isRunning: Boolean get() = collectors > 0
        override val isSupported = true

        override fun batches(): Flow<WifiScanBatch> =
            MutableStateFlow(WifiScanBatch(WifiAvailability.Ready, emptyList())).onStart { collectors++ }.onCompletion { collectors-- }
    }
}
