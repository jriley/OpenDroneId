package org.opendroneid.android.app

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opendroneid.android.app.screen.DronePresenter
import org.opendroneid.android.app.screen.DroneText
import org.opendroneid.android.app.screen.ResourcesScreenText
import org.opendroneid.android.log.CsvLogFiles
import org.opendroneid.android.log.CsvLogPreference
import org.opendroneid.android.log.SharedCsvLogPreference
import org.opendroneid.android.log.LogWriter
import org.opendroneid.android.scan.RemoteIdReceiver
import org.opendroneid.android.protocol.LatLon
import org.opendroneid.android.scan.RemoteIdScanners
import org.opendroneid.android.store.Drone
import org.opendroneid.android.ui.drone.DetailScreenState
import org.opendroneid.android.ui.map.GoogleMapType
import org.opendroneid.android.ui.map.MapScreenState
import org.opendroneid.android.ui.settings.PhoneSupport
import org.opendroneid.android.ui.settings.SettingsState
import java.io.File
import java.io.IOException

private val logger = KotlinLogging.logger {}

/**
 * Owns the scanning for the drone screen, so it outlives a rotation: the receiver, the phone's
 * position, the CSV log, and each drone's track for the map. Closes them in [onCleared].
 *
 * The screen reports [onScreenVisible] and [onScreenHidden]. Scanning keeps going for
 * [stopGraceMillis] after the screen hides, so a rotation or a permission dialog doesn't restart it.
 *
 * It also builds what the screens show, on [backgroundDispatcher], so the screens only lay it out.
 *
 * @param phoneName the phone's name for the CSV log's file name; read only when a log opens.
 * @param phoneSupport what the phone's radios can receive, for the settings screen; read once.
 * @param savedState keeps the selected drone and the Google map type when the app is stopped.
 * @param clock the wall clock and the elapsed-realtime clock, read together, for "heard 3 s ago".
 * @param backgroundDispatcher for disk work and anything else that must stay off the main thread.
 */
class ScanViewModel(
    private val receiver: RemoteIdReceiver,
    private val position: PositionSource,
    private val csvLogFiles: CsvLogFiles,
    private val csvLogPreference: CsvLogPreference,
    private val phoneName: () -> String,
    private val presenter: DronePresenter,
    private val phoneSupport: () -> PhoneSupport,
    private val savedState: SavedStateHandle,
    private val clock: () -> DroneText.ReceiveClock = ::systemClock,
    private val backgroundDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val stopGraceMillis: Long = DEFAULT_STOP_GRACE_MILLIS,
) : ViewModel() {
    /** The work that runs while the screen shows: the phone's position updates. */
    private var whileVisible: Job? = null
    private var stopping: Job? = null
    private var isReadyToScan = false
    private var csvOpening: Job? = null
    private var csvWriter: LogWriter? = null
    private val _csvLog = MutableStateFlow<CsvLogState>(CsvLogState.Off)
    private val _isCsvLogEnabled = MutableStateFlow(false)

    /** Whether the CSV log is being written, and where. */
    val csvLog: StateFlow<CsvLogState> = _csvLog.asStateFlow()

    /** Whether the user wants the CSV log; read from [csvLogPreference] when the scanners are ready. */
    val isCsvLogEnabled: StateFlow<Boolean> = _isCsvLogEnabled.asStateFlow()

    /**
     * The drones at most every [SCREEN_REFRESH_MILLIS], with their tracks. The store changes with
     * every radio message, often 10 times a second per drone, more often than anyone can read.
     * The tracks keep growing while no screen shows them.
     */
    @OptIn(FlowPreview::class)
    private val sightings: StateFlow<Sightings> = receiver.drones
        .sample(SCREEN_REFRESH_MILLIS)
        .runningFold(Sightings()) { last, drones -> Sightings(drones, last.tracks.followed(drones)) }
        .flowOn(backgroundDispatcher)
        .stateIn(viewModelScope, SharingStarted.Eagerly, Sightings())

    /** The clocks, once a second, for "heard 3 s ago". */
    private val ticks: Flow<DroneText.ReceiveClock> = flow {
        while (true) {
            emit(clock())
            delay(TICK_MILLIS)
        }
    }

    private val selectedId: StateFlow<Long?> = savedState.getStateFlow(SELECTED_ID, null)

    private val googleMapType: StateFlow<GoogleMapType> = savedState.getStateFlow(GOOGLE_MAP_TYPE, GoogleMapType.HYBRID)

    private val support: PhoneSupport by lazy { phoneSupport() }

    private val _cameraTargets = MutableSharedFlow<LatLon>(extraBufferCapacity = 1)

    /** The map screen: the drone list and the markers. */
    val mapScreen: StateFlow<MapScreenState> = combine(sightings, selectedId, ticks) { sightings, selectedId, clock ->
        presenter.mapScreen(sightings.drones, sightings.tracks, selectedId, clock.nowMillis)
    }
        .flowOn(backgroundDispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_SHARING_MILLIS), MapScreenState())

    /** Where the map should pan to: each drone the user selects, when it has a position. */
    val cameraTargets: Flow<LatLon> = _cameraTargets.asSharedFlow()

    /** The settings screen. */
    val settings: StateFlow<SettingsState> = combine(
        receiver.bluetoothEnabled,
        receiver.wifiAwareEnabled,
        _isCsvLogEnabled,
        _csvLog,
        googleMapType,
    ) { bluetooth, wifiAware, isCsvLogOn, csvLog, mapType ->
        SettingsState(bluetooth, wifiAware, isCsvLogOn, presenter.csvLog(csvLog), mapType, support)
    }
        .flowOn(backgroundDispatcher)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_SHARING_MILLIS), SettingsState())

    /** One drone's detail screen, refreshed with the drones and once a second. */
    fun details(droneId: Long): Flow<DetailScreenState> =
        combine(sightings, ticks) { sightings, clock -> presenter.details(sightings.drones.firstOrNull { it.id == droneId }, clock) }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)

    /** Highlights the drone, and pans the map to it. */
    fun selectDrone(droneId: Long) {
        savedState[SELECTED_ID] = droneId
        sightings.value.drones.firstOrNull { it.id == droneId }?.location?.message?.position?.let(_cameraTargets::tryEmit)
    }

    fun setGoogleMapType(type: GoogleMapType) {
        savedState[GOOGLE_MAP_TYPE] = type
    }

    /** Starts scanning, or keeps it going when the screen comes back within the grace period. */
    fun onScreenVisible() {
        stopping?.cancel()
        stopping = null
        if (whileVisible?.isActive != true) {
            logger.info { "ScanViewModel.onScreenVisible: isScanning:false" }
            receiver.start()
            whileVisible = viewModelScope.launch(backgroundDispatcher) {
                position.updates().collect { receiver.receiverPosition = it }
            }
        }
    }

    /** Stops scanning once the screen has stayed hidden for [stopGraceMillis]. */
    fun onScreenHidden() {
        if (stopping == null) {
            stopping = viewModelScope.launch {
                delay(stopGraceMillis)
                logger.info { "ScanViewModel.onScreenHidden: stopGraceMillis:$stopGraceMillis" }
                stopScanning()
                stopping = null
            }
        }
    }

    /**
     * Opens the CSV log, if the user wants it, once the permission dialog has been answered: the
     * log's file name needs the phone's Bluetooth name. Later calls, after a rotation, do nothing.
     */
    fun onReadyToScan() {
        if (isReadyToScan.not()) {
            isReadyToScan = true
            viewModelScope.launch {
                val isEnabled = withContext(backgroundDispatcher) { csvLogPreference.isEnabled }
                logger.info { "ScanViewModel.onReadyToScan: isCsvLogEnabled:$isEnabled" }
                _isCsvLogEnabled.value = isEnabled
                if (isEnabled) startCsvLog()
            }
        }
    }

    /**
     * Restarts the scanners after a permission is granted or a radio turns on, since the ones that
     * couldn't start before don't retry by themselves. Does nothing while not scanning.
     */
    fun restartScanners() {
        val isScanning = whileVisible?.isActive == true
        logger.info { "ScanViewModel.restartScanners: isScanning:$isScanning" }
        if (isScanning) {
            receiver.stop()
            receiver.start()
        }
    }

    /** Remembers the choice, and opens or closes the CSV log to match. */
    fun setCsvLogEnabled(enabled: Boolean) {
        logger.info { "ScanViewModel.setCsvLogEnabled: enabled:$enabled" }
        _isCsvLogEnabled.value = enabled
        viewModelScope.launch(backgroundDispatcher) { csvLogPreference.isEnabled = enabled }
        if (enabled) startCsvLog() else stopCsvLog()
    }

    fun setBluetoothEnabled(enabled: Boolean) = receiver.setBluetoothEnabled(enabled)

    fun setWifiAwareEnabled(enabled: Boolean) = receiver.setWifiAwareEnabled(enabled)

    /** Forgets every drone and starts a new session in the CSV log. */
    fun clear() {
        receiver.clear()
        LogWriter.bumpSession()
    }

    override fun onCleared() {
        logger.info { "ScanViewModel.onCleared:" }
        receiver.close()
        csvWriter?.close()
    }

    /** Opens a new CSV log, named after the phone, and writes every sighting to it. */
    private fun startCsvLog() {
        csvOpening?.cancel()
        csvOpening = viewModelScope.launch {
            val opened = withContext(backgroundDispatcher) { openCsvLog(phoneName()) }
            closeCsvLog()
            _csvLog.value = opened?.let {
                csvWriter = it.writer
                receiver.csvLog = it.writer
                CsvLogState.Writing(it.file)
            } ?: CsvLogState.Failed
        }
    }

    private fun stopCsvLog() {
        csvOpening?.cancel()
        closeCsvLog()
        _csvLog.value = CsvLogState.Off
    }

    private fun stopScanning() {
        whileVisible?.cancel()
        whileVisible = null
        receiver.stop()
    }

    private fun openCsvLog(deviceName: String): CsvLogFiles.Opened? =
        try {
            csvLogFiles.open(deviceName)
        } catch (e: IOException) {
            logger.warn(e) { "ScanViewModel.openCsvLog:" }
            null
        }

    private fun closeCsvLog() {
        receiver.csvLog = null
        csvWriter?.close()
        csvWriter = null
    }

    /** The drones as last refreshed for the screens, and where each has been. */
    private data class Sightings(val drones: List<Drone> = emptyList(), val tracks: Map<Long, List<LatLon>> = emptyMap())

    /** Whether sightings are written to a CSV log. */
    sealed interface CsvLogState {
        data object Off : CsvLogState

        data class Writing(val file: File) : CsvLogState

        /** The file couldn't be opened; see the log. */
        data object Failed : CsvLogState
    }

    companion object {
        private const val DEFAULT_STOP_GRACE_MILLIS = 5_000L
        private const val SCREEN_REFRESH_MILLIS = 250L
        private const val TICK_MILLIS = 1_000L
        private const val STOP_SHARING_MILLIS = 5_000L
        private const val SELECTED_ID = "selectedDroneId"
        private const val GOOGLE_MAP_TYPE = "googleMapType"

        /** Builds it from the application, with the phone's own scanners. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = checkNotNull(this[APPLICATION_KEY])
                ScanViewModel(
                    receiver = RemoteIdReceiver(RemoteIdScanners.create(application)),
                    position = PhonePosition(application),
                    csvLogFiles = CsvLogFiles.forApp(application),
                    csvLogPreference = SharedCsvLogPreference(application),
                    phoneName = { bluetoothName(application) },
                    presenter = DronePresenter(ResourcesScreenText(application.resources)),
                    phoneSupport = { PhoneSupport.of(application) },
                    savedState = createSavedStateHandle(),
                )
            }
        }
    }
}

/** Adds each drone's latest position to its track, unless it hasn't moved, and drops drones that are gone. */
internal fun Map<Long, List<LatLon>>.followed(drones: List<Drone>, maxPoints: Int = 1_000): Map<Long, List<LatLon>> =
    drones.associate { drone ->
        val track = this[drone.id].orEmpty()
        drone.id to (drone.location?.message?.position?.takeIf { it != track.lastOrNull() }?.let { (track + it).takeLast(maxPoints) } ?: track)
    }

private fun systemClock() = DroneText.ReceiveClock(System.currentTimeMillis(), SystemClock.elapsedRealtimeNanos())

/** The phone's Bluetooth name, which the CSV log's file name has always used. */
private fun bluetoothName(context: Context): String =
    context.getSystemService(BluetoothManager::class.java)?.adapter
        ?.takeIf { Build.VERSION.SDK_INT < Build.VERSION_CODES.S || ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED }
        ?.let { adapter -> runCatching { adapter.name }.getOrNull() }
        ?: NO_BLUETOOTH_NAME

private const val NO_BLUETOOTH_NAME = "no-bluetooth"
