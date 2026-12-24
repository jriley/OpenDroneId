package org.opendroneid.android.bluetooth

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.junit.Test
import org.opendroneid.android.app.screen.FakeScreenText
import org.opendroneid.android.scan.BluetoothAvailability
import org.opendroneid.android.scan.FakeScanSwitchPreference
import org.opendroneid.android.scan.ScanKind
import org.opendroneid.android.scan.ScanSwitches
import org.opendroneid.android.ui.bluetooth.BluetoothScreenState

@OptIn(ExperimentalCoroutinesApi::class)
class BluetoothViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val observations = MutableSharedFlow<List<BleAdvertisement>>(extraBufferCapacity = 8)
    private val availability = MutableStateFlow(BluetoothAvailability.Ready)
    private val switches = ScanSwitches(FakeScanSwitchPreference()).also { it.setForeground(true) }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `it starts searching, shows what the scan finds, and forgets it after the maximum age`() = viewModelTest { viewModel ->
        runCurrent()
        assertEquals(BluetoothScreenState.Searching, viewModel.screen.value)

        observations.tryEmit(listOf(advertisement(address = "D", serviceData = mapOf(0xFFFA to byteArrayOf(0x0D)))))
        runCurrent()
        val showing = viewModel.screen.value as BluetoothScreenState.Showing
        assertTrue(showing.rows.single().isDrone)

        advanceTimeBy(BluetoothDeviceStore.DEFAULT_MAX_AGE_MILLIS + 20_000)
        runCurrent()
        assertEquals(BluetoothScreenState.Searching, viewModel.screen.value)
    }

    @Test
    fun `it names the reason when Bluetooth can't be heard`() = viewModelTest { viewModel ->
        runCurrent()

        availability.value = BluetoothAvailability.BluetoothOff
        runCurrent()
        assertEquals(BluetoothScreenState.BluetoothOff, viewModel.screen.value)

        availability.value = BluetoothAvailability.NeedsPermission
        runCurrent()
        assertEquals(BluetoothScreenState.NeedsPermission, viewModel.screen.value)
    }

    @Test
    fun `the scan stops when its switch goes off and starts again when it goes on`() = viewModelTest {
        runCurrent()
        assertEquals(1, observations.subscriptionCount.value)
        assertEquals(1, availabilityCollectors())

        switches.set(ScanKind.BluetoothDevices, false)
        runCurrent()
        assertEquals(0, observations.subscriptionCount.value)
        assertEquals(0, availabilityCollectors())

        switches.set(ScanKind.BluetoothDevices, true)
        runCurrent()
        assertEquals(1, observations.subscriptionCount.value)
    }

    @Test
    fun `the scan stops while the app is in the background`() = viewModelTest {
        runCurrent()

        switches.setForeground(false)
        runCurrent()
        assertEquals(0, observations.subscriptionCount.value)

        switches.setForeground(true)
        runCurrent()
        assertEquals(1, observations.subscriptionCount.value)
    }

    @Test
    fun `a scan that is off says so, and the button turns it on`() = viewModelTest { viewModel ->
        switches.set(ScanKind.BluetoothDevices, false)
        runCurrent()
        assertEquals(BluetoothScreenState.ScanningOff, viewModel.screen.value)

        viewModel.turnScanOn()
        runCurrent()
        assertEquals(BluetoothScreenState.Searching, viewModel.screen.value)
        assertTrue(switches.state.value.bluetoothDevices)
    }

    @Test
    fun `the list keeps filling while no screen is looking`() = viewModelTest { viewModel ->
        runCurrent()

        observations.tryEmit(listOf(advertisement(address = "P", manufacturerData = appleMessage(0x10))))
        runCurrent()

        assertEquals(1, (viewModel.screen.value as BluetoothScreenState.Showing).rows.size)
    }

    private fun availabilityCollectors() = if (availability.subscriptionCount.value > 0) 1 else 0

    private fun viewModelTest(block: suspend TestScope.(BluetoothViewModel) -> Unit) = runTest(dispatcher) {
        val source = object : BluetoothObservationSource {
            override fun observations(): Flow<List<BleAdvertisement>> = observations

            override fun availability(): Flow<BluetoothAvailability> = availability
        }
        val viewModel = BluetoothViewModel(
            source = source,
            store = BluetoothDeviceStore(clockMillis = { testScheduler.currentTime }),
            presenter = BluetoothPresenter(FakeScreenText()),
            switches = switches,
            backgroundDispatcher = dispatcher,
        )
        try {
            block(viewModel)
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }
}
