package org.opendroneid.android.app

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opendroneid.android.log.CsvLogFiles
import org.opendroneid.android.log.CsvLogPreference
import org.opendroneid.android.log.SharedCsvLogPreference
import org.opendroneid.android.log.LogWriter
import org.opendroneid.android.scan.RemoteIdReceiver
import org.opendroneid.android.protocol.LatLon
import org.opendroneid.android.scan.RemoteIdScanners
import org.opendroneid.android.store.Drone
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
 * @param phoneName the phone's name for the CSV log's file name; read only when a log opens.
 * @param backgroundDispatcher for disk work and anything else that must stay off the main thread.
 */
class ScanViewModel(
    private val receiver: RemoteIdReceiver,
    private val position: PositionSource,
    private val csvLogFiles: CsvLogFiles,
    private val csvLogPreference: CsvLogPreference,
    private val phoneName: () -> String,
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

    val drones: StateFlow<List<Drone>> = receiver.drones

    /** Where each drone has been, by [Drone.id], newest last, kept while the drone is in the store. */
    val tracks: StateFlow<Map<Long, List<LatLon>>> = receiver.drones
        .runningFold(emptyMap<Long, List<LatLon>>()) { tracks, drones -> tracks.followed(drones) }
        .flowOn(backgroundDispatcher)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val bluetoothEnabled: StateFlow<Boolean> = receiver.bluetoothEnabled

    val wifiAwareEnabled: StateFlow<Boolean> = receiver.wifiAwareEnabled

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

    /** Whether sightings are written to a CSV log. */
    sealed interface CsvLogState {
        data object Off : CsvLogState

        data class Writing(val file: File) : CsvLogState

        /** The file couldn't be opened; see the log. */
        data object Failed : CsvLogState
    }

    companion object {
        private const val DEFAULT_STOP_GRACE_MILLIS = 5_000L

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

/** The phone's Bluetooth name, which the CSV log's file name has always used. */
private fun bluetoothName(context: Context): String =
    context.getSystemService(BluetoothManager::class.java)?.adapter
        ?.takeIf { Build.VERSION.SDK_INT < Build.VERSION_CODES.S || ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED }
        ?.let { adapter -> runCatching { adapter.name }.getOrNull() }
        ?: NO_BLUETOOTH_NAME

private const val NO_BLUETOOTH_NAME = "no-bluetooth"
