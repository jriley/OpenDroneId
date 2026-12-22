package org.opendroneid.android.app.screen

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.opendroneid.android.R
import org.opendroneid.android.log.CsvLogState
import org.opendroneid.android.protocol.HeightType
import org.opendroneid.android.protocol.HorizontalAccuracy
import org.opendroneid.android.protocol.LatLon
import org.opendroneid.android.protocol.Location
import org.opendroneid.android.protocol.OperationalStatus
import org.opendroneid.android.protocol.RawMessage
import org.opendroneid.android.protocol.SpeedAccuracy
import org.opendroneid.android.protocol.VerticalAccuracy
import org.opendroneid.android.scan.RemoteIdReceiver
import org.opendroneid.android.scan.RemoteIdScanners
import org.opendroneid.android.scan.Sighting
import org.opendroneid.android.scan.SightingSource
import org.opendroneid.android.store.Drone
import org.opendroneid.android.store.DroneStore
import org.opendroneid.android.store.Received
import org.opendroneid.android.ui.map.GoogleMapType
import org.opendroneid.android.ui.settings.PhoneSupport

@OptIn(ExperimentalCoroutinesApi::class)
class ScreenViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val strings = FakeScreenText()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `the settings follow the receiver's CSV log, and show it on while it opens`() = screenTest { receiver, viewModel ->
        backgroundScope.launch { viewModel.settings.collect {} }

        receiver.logTo(CsvLogState.Opening)
        runCurrent()
        assertEquals(true, viewModel.settings.value.isCsvLogOn)

        receiver.logTo(CsvLogState.Off)
        runCurrent()
        assertEquals(false, viewModel.settings.value.isCsvLogOn)
        assertEquals(strings.get(R.string.Logging_not_activated), viewModel.settings.value.csvLogText)
    }

    @Test
    fun `the Google map type is kept, for the map and the settings`() = screenTest { _, viewModel ->
        backgroundScope.launch { viewModel.settings.collect {} }

        viewModel.setGoogleMapType(GoogleMapType.SATELLITE)
        runCurrent()

        assertEquals(GoogleMapType.SATELLITE, viewModel.settings.value.googleMapType)
    }

    @Test
    fun `each drone's track grows as it moves, and goes with the drone`() {
        val first = Drone(id = 1, location = location(LatLon(1.0, 1.0)))
        val tracks = emptyMap<Long, List<LatLon>>()
            .followed(listOf(first))
            .followed(listOf(first))
            .followed(listOf(first.copy(location = location(LatLon(2.0, 2.0)))))

        assertEquals(listOf(LatLon(1.0, 1.0), LatLon(2.0, 2.0)), tracks[1])
        assertEquals(emptyMap<Long, List<LatLon>>(), tracks.followed(emptyList()))
    }

    @Test
    fun `a track keeps only its newest points`() {
        val tracks = (1..5).fold(emptyMap<Long, List<LatLon>>()) { tracks, step ->
            tracks.followed(listOf(Drone(id = 1, location = location(LatLon(step.toDouble(), 0.0)))), maxPoints = 3)
        }

        assertEquals(listOf(3.0, 4.0, 5.0), tracks[1]?.map { it.latitude })
    }

    /** Cancels the view model's scope at the end, as clearing it does, so nothing it started outlives the test. */
    private fun screenTest(block: suspend TestScope.(RemoteIdReceiver, ScreenViewModel) -> Unit) = runTest(dispatcher) {
        val receiver = RemoteIdReceiver(
            scanners = RemoteIdScanners(NoSightings, NoSightings, NoSightings),
            store = DroneStore(clockMillis = { testScheduler.currentTime }),
            scope = backgroundScope,
        )
        val viewModel = ScreenViewModel(
            receiver = receiver,
            presenter = DronePresenter(strings),
            phoneSupport = { PhoneSupport() },
            savedState = SavedStateHandle(),
            clock = { DroneText.ReceiveClock(testScheduler.currentTime, 0) },
            backgroundDispatcher = dispatcher,
        )
        try {
            block(receiver, viewModel)
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    private fun location(position: LatLon) = Received(
        Location(
            protocolVersion = 2,
            status = OperationalStatus.AIRBORNE,
            heightType = HeightType.ABOVE_TAKEOFF,
            directionDegrees = null,
            speedHorizontalMps = null,
            speedVerticalMps = null,
            position = position,
            altitudePressureM = null,
            altitudeGeodeticM = null,
            heightM = null,
            horizontalAccuracy = HorizontalAccuracy.UNKNOWN,
            verticalAccuracy = VerticalAccuracy.UNKNOWN,
            baroAccuracy = VerticalAccuracy.UNKNOWN,
            speedAccuracy = SpeedAccuracy.UNKNOWN,
            timestampDeciseconds = null,
            timeAccuracySeconds = null,
            raw = RawMessage(ByteArray(25)),
        ),
        counter = 0,
        timestampNanos = 0,
    )
    private object NoSightings : SightingSource {
        override fun sightings(): Flow<Sighting> = emptyFlow()
    }
}
