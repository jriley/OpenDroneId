package org.opendroneid.android.app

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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opendroneid.android.data.AircraftObject
import org.opendroneid.android.log.CsvLogFiles
import org.opendroneid.android.log.LogWriter
import org.opendroneid.android.scan.RemoteIdReceiver
import org.opendroneid.android.scan.RemoteIdScanners
import java.io.File
import java.io.IOException

private val logger = KotlinLogging.logger {}

/**
 * Owns the scanning for the drone screen, so it outlives a rotation: the receiver, the phone's
 * position, and the CSV log. Closes them in [onCleared].
 *
 * The screen reports [onScreenVisible] and [onScreenHidden]. Scanning keeps going for
 * [stopGraceMillis] after the screen hides, so a rotation or a permission dialog doesn't restart it.
 *
 * @param backgroundDispatcher for disk work and anything else that must stay off the main thread.
 * @param bridge temporary, until step 4 replaces the Java screens.
 */
class ScanViewModel(
    private val receiver: RemoteIdReceiver,
    private val position: PositionSource,
    private val csvLogFiles: CsvLogFiles,
    private val backgroundDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val bridge: LegacyAircraftBridge = LegacyAircraftBridge(),
    private val stopGraceMillis: Long = DEFAULT_STOP_GRACE_MILLIS,
) : ViewModel() {
    /** The work that runs while the screen shows: position updates and the screens' counters. */
    private var whileVisible: Job? = null
    private var stopping: Job? = null
    private var isReadyToScan = false
    private var csvOpening: Job? = null
    private var csvWriter: LogWriter? = null
    private val _csvLog = MutableStateFlow<CsvLogState>(CsvLogState.Off)

    /** Whether the CSV log is being written, and where. */
    val csvLog: StateFlow<CsvLogState> = _csvLog.asStateFlow()

    /** The Java screens' aircraft. */
    val aircraftSet: StateFlow<Set<AircraftObject>> = bridge.aircraftSet

    val bluetoothEnabled: StateFlow<Boolean> = receiver.bluetoothEnabled

    val wifiAwareEnabled: StateFlow<Boolean> = receiver.wifiAwareEnabled

    init {
        viewModelScope.launch { receiver.drones.collect(bridge::update) }
    }

    /** Starts scanning, or keeps it going when the screen comes back within the grace period. */
    fun onScreenVisible() {
        stopping?.cancel()
        stopping = null
        if (whileVisible?.isActive != true) {
            logger.info { "ScanViewModel.onScreenVisible: isScanning:false" }
            receiver.start()
            whileVisible = viewModelScope.launch {
                launch(backgroundDispatcher) { position.updates().collect { receiver.receiverPosition = it } }
                while (isActive) {
                    bridge.refreshCounters()
                    delay(COUNTER_REFRESH_MILLIS)
                }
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
     * Restarts the scanners the first time every permission and radio is ready, since the ones that
     * couldn't start before don't retry by themselves. Later calls, after a rotation, do nothing.
     */
    fun onReadyToScan() {
        if (isReadyToScan.not()) {
            isReadyToScan = true
            val isScanning = whileVisible?.isActive == true
            logger.info { "ScanViewModel.onReadyToScan: isScanning:$isScanning" }
            if (isScanning) {
                receiver.stop()
                receiver.start()
            }
        }
    }

    fun setBluetoothEnabled(enabled: Boolean) = receiver.setBluetoothEnabled(enabled)

    fun setWifiAwareEnabled(enabled: Boolean) = receiver.setWifiAwareEnabled(enabled)

    /** Forgets every drone and starts a new session in the CSV log. */
    fun clear() {
        receiver.clear()
        LogWriter.bumpSession()
    }

    /** Opens a new CSV log, named after [deviceName], the phone's Bluetooth name, and writes every sighting to it. */
    fun startCsvLog(deviceName: String) {
        csvOpening?.cancel()
        csvOpening = viewModelScope.launch {
            val opened = withContext(backgroundDispatcher) { openCsvLog(deviceName) }
            closeCsvLog()
            _csvLog.value = opened?.let {
                csvWriter = it.writer
                receiver.csvLog = it.writer
                CsvLogState.Writing(it.file)
            } ?: CsvLogState.Failed
        }
    }

    fun stopCsvLog() {
        csvOpening?.cancel()
        closeCsvLog()
        _csvLog.value = CsvLogState.Off
    }

    override fun onCleared() {
        logger.info { "ScanViewModel.onCleared:" }
        receiver.close()
        csvWriter?.close()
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
        private const val COUNTER_REFRESH_MILLIS = 1_000L

        /** Builds it from the application, with the phone's own scanners. */
        @JvmField
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = checkNotNull(this[APPLICATION_KEY])
                ScanViewModel(
                    receiver = RemoteIdReceiver(RemoteIdScanners.create(application)),
                    position = PhonePosition(application),
                    csvLogFiles = CsvLogFiles.forApp(application),
                )
            }
        }
    }
}
