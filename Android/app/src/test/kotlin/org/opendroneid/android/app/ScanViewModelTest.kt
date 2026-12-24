package org.opendroneid.android.app

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.opendroneid.android.log.CsvLogFiles
import org.opendroneid.android.log.CsvLogState
import org.opendroneid.android.log.CsvLogPreference
import org.opendroneid.android.protocol.LatLon
import org.opendroneid.android.scan.RemoteIdReceiver
import org.opendroneid.android.scan.FakeScanSwitchPreference
import org.opendroneid.android.scan.RemoteIdScanners
import org.opendroneid.android.scan.ScanKind
import org.opendroneid.android.scan.ScanSwitchState
import org.opendroneid.android.scan.ScanSwitches
import org.opendroneid.android.scan.Sighting
import org.opendroneid.android.scan.SightingSource
import org.opendroneid.android.store.DroneStore
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class ScanViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()
    private val bluetooth = FakeSource()
    private val wifiBeacon = FakeSource()
    private val wifiAware = FakeSource()
    private val position = FakePosition()
    private val viewModels = mutableListOf<ScanViewModel>()
    private val preference = FakePreference()
    private val switchPreference = FakeScanSwitchPreference()
    private val switches = ScanSwitches(switchPreference)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `the screen showing starts scanning`() = scanTest {
        val viewModel = viewModel()

        viewModel.onScreenVisible()
        runCurrent()

        assertEquals(1, bluetooth.collectors)
        assertEquals(1, position.collectors)
    }

    @Test
    fun `the scans run while the screen shows and stop in the background`() = scanTest {
        val viewModel = viewModel()

        viewModel.onScreenVisible()
        assertEquals(ScanSwitchState(), switches.active.value)

        viewModel.onScreenHidden()
        advanceTimeBy(GRACE_MILLIS + 1)
        runCurrent()
        assertEquals(ScanSwitchState.AllOff, switches.active.value)
    }

    @Test
    fun `a scan switched in Settings is remembered`() = scanTest {
        val viewModel = viewModel()

        viewModel.setScan(ScanKind.BluetoothDevices, false)

        assertEquals(false, switches.state.value.bluetoothDevices)
        assertEquals(listOf(ScanKind.BluetoothDevices to false), switchPreference.saves)
    }

    @Test
    fun `scanning stops once the screen stays hidden past the grace period`() = scanTest {
        val viewModel = viewModel()
        viewModel.onScreenVisible()
        runCurrent()

        viewModel.onScreenHidden()
        advanceTimeBy(GRACE_MILLIS - 1)
        runCurrent()
        assertEquals(1, bluetooth.collectors)

        advanceTimeBy(2)
        runCurrent()
        assertEquals(0, bluetooth.collectors)
        assertEquals(0, position.collectors)
    }

    @Test
    fun `a screen back within the grace period keeps the same scan, as after a rotation`() = scanTest {
        val viewModel = viewModel()
        viewModel.onScreenVisible()
        runCurrent()

        viewModel.onScreenHidden()
        advanceTimeBy(GRACE_MILLIS / 2)
        viewModel.onScreenVisible()
        advanceTimeBy(GRACE_MILLIS * 2)
        runCurrent()

        assertEquals(1, bluetooth.collectors)
        assertEquals(1, bluetooth.starts)
    }

    @Test
    fun `restarting the scanners while scanning starts them again`() = scanTest {
        val viewModel = viewModel()
        viewModel.onScreenVisible()
        runCurrent()

        viewModel.restartScanners()
        runCurrent()

        assertEquals(1, bluetooth.collectors)
        assertEquals(2, bluetooth.starts)
    }

    @Test
    fun `restarting the scanners while not scanning does nothing`() = scanTest {
        val viewModel = viewModel()

        viewModel.restartScanners()
        runCurrent()

        assertEquals(0, bluetooth.starts)
    }

    @Test
    fun `being ready to scan opens the CSV log the user left on`() = scanTest {
        val receiver = receiver()
        val viewModel = viewModel(receiver)

        viewModel.onReadyToScan()
        runCurrent()

        assertTrue(receiver.csvLog.value is CsvLogState.Writing)
    }

    @Test
    fun `being ready to scan leaves the CSV log off when the user turned it off`() = scanTest {
        preference.isEnabled = false
        val receiver = receiver()
        val viewModel = viewModel(receiver)

        viewModel.onReadyToScan()
        runCurrent()

        assertEquals(CsvLogState.Off, receiver.csvLog.value)
    }

    @Test
    fun `the phone's position reaches the receiver`() = scanTest {
        val receiver = receiver()
        val viewModel = viewModel(receiver)
        viewModel.onScreenVisible()
        runCurrent()

        position.send(LatLon(1.0, 2.0))
        runCurrent()

        assertEquals(LatLon(1.0, 2.0), receiver.receiverPosition)
    }

    @Test
    fun `the CSV log opens a new file, and stops`() = scanTest {
        val receiver = receiver()
        val viewModel = viewModel(receiver)

        viewModel.setCsvLogEnabled(true)
        assertEquals(CsvLogState.Opening, receiver.csvLog.value)
        runCurrent()
        val writing = receiver.csvLog.value as CsvLogState.Writing
        assertTrue(writing.file.exists())
        assertTrue(writing.file.name.startsWith("log_model_phone_"))

        viewModel.setCsvLogEnabled(false)
        runCurrent()
        assertEquals(CsvLogState.Off, receiver.csvLog.value)
        assertEquals(false, preference.isEnabled)
    }

    @Test
    fun `the CSV log reports a directory it can't write to`() = scanTest {
        val blocked = folder.newFile("not-a-directory")
        val receiver = receiver()
        val viewModel = viewModel(receiver, csvDirectory = blocked)

        viewModel.setCsvLogEnabled(true)
        runCurrent()

        assertEquals(CsvLogState.Failed, receiver.csvLog.value)
    }

    /** Cancels each view model's scope at the end, as clearing it does, so nothing it started outlives the test. */
    private fun scanTest(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            block()
        } finally {
            viewModels.forEach { it.viewModelScope.cancel() }
        }
    }

    /** Runs on [TestScope.backgroundScope], which runTest cancels at the end instead of waiting for its loops. */
    private fun TestScope.receiver() = RemoteIdReceiver(
        scanners = RemoteIdScanners(bluetooth, wifiBeacon, wifiAware),
        store = DroneStore(clockMillis = { testScheduler.currentTime }),
        scope = backgroundScope,
    )

    private fun TestScope.viewModel(
        receiver: RemoteIdReceiver = receiver(),
        csvDirectory: File = folder.root,
    ) = ScanViewModel(
        receiver = receiver,
        position = position,
        csvLogFiles = CsvLogFiles(listOf(csvDirectory), model = "model"),
        csvLogPreference = preference,
        switches = switches,
        phoneName = { "phone" },
        backgroundDispatcher = dispatcher,
        stopGraceMillis = GRACE_MILLIS,
    ).also(viewModels::add)

    private class FakePreference : CsvLogPreference {
        override var isEnabled = true
    }

    /** Counts the scans running on it. */
    private class FakeSource : SightingSource {
        var collectors = 0
        var starts = 0

        override fun sightings(): Flow<Sighting> =
            MutableSharedFlow<Sighting>().onStart { starts++; collectors++ }.onCompletion { collectors-- }
    }

    /** Counts its collectors, and hands out what [send] is given. */
    private class FakePosition : PositionSource {
        private val flow = MutableSharedFlow<LatLon>(extraBufferCapacity = 8)
        var collectors = 0

        override fun updates(): Flow<LatLon> = flow.onStart { collectors++ }.onCompletion { collectors-- }

        fun send(position: LatLon) {
            flow.tryEmit(position)
        }
    }

    private companion object {
        const val GRACE_MILLIS = 5_000L
    }
}
