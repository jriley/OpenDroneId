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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opendroneid.android.log.CsvLogFiles
import org.opendroneid.android.log.CsvLogState
import org.opendroneid.android.log.CsvLogPreference
import org.opendroneid.android.log.SharedCsvLogPreference
import org.opendroneid.android.log.LogWriter
import org.opendroneid.android.scan.RemoteIdReceiver
import org.opendroneid.android.scan.ScanKind
import org.opendroneid.android.scan.ScanSwitches
import java.io.IOException

private val logger = KotlinLogging.logger {}

/**
 * Runs the scanning for the drone screens, so it outlives a rotation: the receiver, the phone's
 * position and the CSV log. Stops them in [onCleared]. What the screens show comes from
 * [org.opendroneid.android.app.screen.ScreenViewModel], which shares the receiver.
 *
 * The screen reports [onScreenVisible] and [onScreenHidden]. Scanning keeps going for
 * [stopGraceMillis] after the screen hides, so a rotation or a permission dialog doesn't restart it.
 * The scan switches treat the app as in the foreground for as long as scanning goes on.
 *
 * @param phoneName the phone's name for the CSV log's file name; read only when a log opens.
 * @param backgroundDispatcher for disk work and anything else that must stay off the main thread.
 */
class ScanViewModel(
    private val receiver: RemoteIdReceiver,
    private val position: PositionSource,
    private val csvLogFiles: CsvLogFiles,
    private val csvLogPreference: CsvLogPreference,
    private val switches: ScanSwitches,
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

    /** Starts scanning, or keeps it going when the screen comes back within the grace period. */
    fun onScreenVisible() {
        stopping?.cancel()
        stopping = null
        if (whileVisible?.isActive != true) {
            logger.info { "ScanViewModel.onScreenVisible: isScanning:false" }
            switches.setForeground(true)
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
        viewModelScope.launch(backgroundDispatcher) { csvLogPreference.isEnabled = enabled }
        if (enabled) startCsvLog() else stopCsvLog()
    }

    /** Switches one scan on or off, and remembers it. */
    fun setScan(kind: ScanKind, on: Boolean) {
        logger.info { "ScanViewModel.setScan: kind:$kind, on:$on" }
        switches.set(kind, on)
    }

    /** Forgets every drone and starts a new session in the CSV log. */
    fun clear() {
        receiver.clear()
        LogWriter.bumpSession()
    }

    /** Stops the scanning and closes the CSV log. The receiver stays, for the next screen. */
    override fun onCleared() {
        logger.info { "ScanViewModel.onCleared:" }
        stopScanning()
        stopCsvLog()
    }

    /** Opens a new CSV log, named after the phone, and writes every sighting to it. */
    private fun startCsvLog() {
        csvOpening?.cancel()
        closeCsvLog(CsvLogState.Opening)
        csvOpening = viewModelScope.launch {
            val opened = withContext(backgroundDispatcher) { openCsvLog(phoneName()) }
            csvWriter = opened?.writer
            receiver.logTo(opened?.let { CsvLogState.Writing(it.file) } ?: CsvLogState.Failed, opened?.writer)
        }
    }

    private fun stopCsvLog() {
        csvOpening?.cancel()
        closeCsvLog(CsvLogState.Off)
    }

    private fun stopScanning() {
        whileVisible?.cancel()
        whileVisible = null
        switches.setForeground(false)
        receiver.stop()
    }

    private fun openCsvLog(deviceName: String): CsvLogFiles.Opened? =
        try {
            csvLogFiles.open(deviceName)
        } catch (e: IOException) {
            logger.warn(e) { "ScanViewModel.openCsvLog:" }
            null
        }

    private fun closeCsvLog(state: CsvLogState) {
        receiver.logTo(state)
        csvWriter?.close()
        csvWriter = null
    }

    companion object {
        private const val DEFAULT_STOP_GRACE_MILLIS = 5_000L

        /** Builds it from the application, with the phone's own scanners. */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val application = checkNotNull(this[APPLICATION_KEY]) as OpenDroneIdApplication
                ScanViewModel(
                    receiver = application.receiver,
                    position = PhonePosition(application),
                    csvLogFiles = CsvLogFiles.forApp(application),
                    csvLogPreference = SharedCsvLogPreference(application),
                    switches = application.scanSwitches,
                    phoneName = { bluetoothName(application) },
                )
            }
        }
    }
}

/** The phone's Bluetooth name, which the CSV log's file name has always used. */
private fun bluetoothName(context: Context): String =
    context.getSystemService(BluetoothManager::class.java)?.adapter
        ?.takeIf { Build.VERSION.SDK_INT < Build.VERSION_CODES.S || ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED }
        ?.let { adapter -> runCatching { adapter.name }.getOrNull() }
        ?: NO_BLUETOOTH_NAME

private const val NO_BLUETOOTH_NAME = "no-bluetooth"
