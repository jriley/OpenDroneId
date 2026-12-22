package org.opendroneid.android.app

import androidx.lifecycle.SavedStateHandle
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
import org.opendroneid.android.log.CsvLogPreference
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
import org.opendroneid.android.app.screen.DronePresenter
import org.opendroneid.android.app.screen.DroneText
import org.opendroneid.android.app.screen.FakeScreenText
import org.opendroneid.android.store.DroneStore
import org.opendroneid.android.ui.settings.PhoneSupport
import org.opendroneid.android.store.Received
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
        val viewModel = viewModel()

        viewModel.onReadyToScan()
        runCurrent()

        assertTrue(viewModel.isCsvLogEnabled.value)
        assertTrue(viewModel.csvLog.value is ScanViewModel.CsvLogState.Writing)
    }

    @Test
    fun `being ready to scan leaves the CSV log off when the user turned it off`() = scanTest {
        preference.isEnabled = false
        val viewModel = viewModel()

        viewModel.onReadyToScan()
        runCurrent()

        assertEquals(false, viewModel.isCsvLogEnabled.value)
        assertEquals(ScanViewModel.CsvLogState.Off, viewModel.csvLog.value)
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
        val viewModel = viewModel()

        viewModel.setCsvLogEnabled(true)
        runCurrent()
        val writing = viewModel.csvLog.value as ScanViewModel.CsvLogState.Writing
        assertTrue(writing.file.exists())
        assertTrue(writing.file.name.startsWith("log_model_phone_"))

        viewModel.setCsvLogEnabled(false)
        runCurrent()
        assertEquals(ScanViewModel.CsvLogState.Off, viewModel.csvLog.value)
        assertEquals(false, preference.isEnabled)
    }

    @Test
    fun `the CSV log reports a directory it can't write to`() = scanTest {
        val blocked = folder.newFile("not-a-directory")
        val viewModel = viewModel(csvDirectory = blocked)

        viewModel.setCsvLogEnabled(true)
        runCurrent()

        assertEquals(ScanViewModel.CsvLogState.Failed, viewModel.csvLog.value)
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
        phoneName = { "phone" },
        presenter = DronePresenter(FakeScreenText()),
        phoneSupport = { PhoneSupport() },
        savedState = SavedStateHandle(),
        clock = { DroneText.ReceiveClock(testScheduler.currentTime, 0) },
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

    private companion object {
        const val GRACE_MILLIS = 5_000L
    }
}
