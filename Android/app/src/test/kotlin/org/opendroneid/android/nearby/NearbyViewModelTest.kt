package org.opendroneid.android.nearby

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
import org.opendroneid.android.scan.FakeScanSwitchPreference
import org.opendroneid.android.scan.ScanKind
import org.opendroneid.android.scan.ScanSwitches
import org.opendroneid.android.scan.WifiAvailability
import org.opendroneid.android.ui.nearby.NearbyScreenState

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val observations = MutableSharedFlow<List<WifiNetwork>>(extraBufferCapacity = 8)
    private val availability = MutableStateFlow(WifiAvailability.Ready)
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
        assertEquals(NearbyScreenState.Searching, viewModel.screen.value)

        observations.tryEmit(listOf(toyDrone))
        runCurrent()
        val showing = viewModel.screen.value as NearbyScreenState.Showing
        assertEquals(listOf("HK66DRONE-B1D70E"), showing.rows.map { it.title })
        assertTrue(showing.rows.single().isProbableDrone)

        advanceTimeBy(NearbyDeviceStore.DEFAULT_MAX_AGE_MILLIS + 20_000)
        runCurrent()
        assertEquals(NearbyScreenState.Searching, viewModel.screen.value)
    }

    @Test
    fun `it names the reason when Wi-Fi can't be heard`() = viewModelTest { viewModel ->
        runCurrent()

        availability.value = WifiAvailability.WifiOff
        runCurrent()
        assertEquals(NearbyScreenState.WifiOff, viewModel.screen.value)

        availability.value = WifiAvailability.NeedsLocationPermission
        runCurrent()
        assertEquals(NearbyScreenState.NeedsLocationPermission, viewModel.screen.value)
    }

    @Test
    fun `the scan stops when its switch goes off and starts again when it goes on`() = viewModelTest {
        runCurrent()
        assertEquals(1, observations.subscriptionCount.value)

        switches.set(ScanKind.WifiDevices, false)
        runCurrent()
        assertEquals(0, observations.subscriptionCount.value)

        switches.set(ScanKind.WifiDevices, true)
        runCurrent()
        assertEquals(1, observations.subscriptionCount.value)
    }

    @Test
    fun `a scan that is off says so, and the button turns it on`() = viewModelTest { viewModel ->
        switches.set(ScanKind.WifiDevices, false)
        runCurrent()
        assertEquals(NearbyScreenState.ScanningOff, viewModel.screen.value)

        viewModel.turnScanOn()
        runCurrent()
        assertEquals(NearbyScreenState.Searching, viewModel.screen.value)
    }

    @Test
    fun `the list keeps filling while no screen is looking`() = viewModelTest { viewModel ->
        runCurrent()

        observations.tryEmit(listOf(toyDrone))
        runCurrent()

        assertEquals(1, (viewModel.screen.value as NearbyScreenState.Showing).rows.size)
    }

    private fun viewModelTest(block: suspend TestScope.(NearbyViewModel) -> Unit) = runTest(dispatcher) {
        val source = object : WifiObservationSource {
            override fun observations(): Flow<List<WifiNetwork>> = observations

            override fun availability(): Flow<WifiAvailability> = availability
        }
        val viewModel = NearbyViewModel(
            source = source,
            store = NearbyDeviceStore(clockMillis = { testScheduler.currentTime }),
            presenter = NearbyPresenter(FakeScreenText()),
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
