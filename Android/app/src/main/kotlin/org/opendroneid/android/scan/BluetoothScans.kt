package org.opendroneid.android.scan

import android.Manifest
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val logger = KotlinLogging.logger {}

/** Why Bluetooth advertisements may be missing. */
enum class BluetoothAvailability { Ready, NeedsPermission, BluetoothOff, Unsupported }

/**
 * One advertisement from a Bluetooth LE scan as Android reports it, without Android types, so
 * what reads it can run on the JVM. The [address] is the sender's current, often random, address.
 *
 * @property record the raw advertising data and scan response: length, type, data, repeated.
 */
class ScannedAdvertisement(
    val address: String,
    val rssiDbm: Int,
    val isConnectable: Boolean,
    val record: ByteArray,
)

/**
 * What one window of the scan found.
 *
 * @property advertisements the window's advertisements; empty when this batch only reports a change of [availability].
 */
class BluetoothScanBatch(val availability: BluetoothAvailability, val advertisements: List<ScannedAdvertisement>)

/** The general Bluetooth LE scan, as the Bluetooth inventory reads it. */
interface BluetoothScanSource {
    /** Each window of advertisements while collected; a collector also gets the latest batch if the scan is already running. */
    fun batches(): Flow<BluetoothScanBatch>
}

/**
 * An unfiltered Bluetooth LE scan for the Bluetooth inventory, shared between its collectors and
 * run in [scope] while someone collects; it stops [STOP_TIMEOUT_MILLIS] after the last one leaves.
 *
 * Remote ID keeps its own filtered scan ([BluetoothRemoteIdScanner.sightings]): a filtered scan
 * is matched in the Bluetooth chip and keeps going when the screen is off, an unfiltered one is
 * paused by Android then and costs more battery, and Remote ID should depend on neither. This is
 * the second scan, so it starts through the same [BluetoothScanLimiter] as the first (Android
 * allows about 5 scan starts per 30 s per app), and it reports to [LocalRadioActivity] through
 * the scanner, so the BLE flag shows it. It runs only while the Bluetooth tab is showing, and its
 * start is one start per visit: the stop timeout keeps a rotation or a quick tab switch from restarting it.
 *
 * Android delivers hundreds of advertisements a second, so they are gathered into windows of
 * [windowMillis]. The scan's [BluetoothAvailability] is polled every [pollMillis], which also sees a
 * permission granted from the dialog, and the scan starts and stops with it.
 */
class BluetoothScans(
    context: Context,
    private val scanner: BluetoothRemoteIdScanner,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val windowMillis: Long = DEFAULT_WINDOW_MILLIS,
    private val pollMillis: Long = DEFAULT_POLL_MILLIS,
) : BluetoothScanSource {
    private val context = context.applicationContext

    @OptIn(ExperimentalCoroutinesApi::class)
    private val shared: SharedFlow<BluetoothScanBatch> = availabilityUpdates()
        .flatMapLatest(::batchesFor)
        .shareIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS, replayExpirationMillis = 0), replay = 1)

    override fun batches(): Flow<BluetoothScanBatch> = shared

    private fun availabilityUpdates(): Flow<BluetoothAvailability> = flow {
        while (true) {
            emit(availability())
            delay(pollMillis)
        }
    }.distinctUntilChanged()

    private fun batchesFor(availability: BluetoothAvailability): Flow<BluetoothScanBatch> =
        if (availability == BluetoothAvailability.Ready) {
            windows().map { BluetoothScanBatch(availability, it) }.onStart { emit(BluetoothScanBatch(availability, emptyList())) }
        } else {
            logger.info { "BluetoothScans.batchesFor: availability:$availability" }
            flowOf(BluetoothScanBatch(availability, emptyList()))
        }

    private fun availability(): BluetoothAvailability = when {
        scanner.adapter == null || context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE).not() -> BluetoothAvailability.Unsupported
        hasScanPermission().not() -> BluetoothAvailability.NeedsPermission
        scanner.adapter.isEnabled.not() -> BluetoothAvailability.BluetoothOff
        else -> BluetoothAvailability.Ready
    }

    /** From Android 12 the scan needs BLUETOOTH_SCAN; before it, Location. */
    private fun hasScanPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Manifest.permission.BLUETOOTH_SCAN else Manifest.permission.ACCESS_FINE_LOCATION
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    /** The advertisements heard in each window, skipping windows that heard nothing. */
    private fun windows(): Flow<List<ScannedAdvertisement>> = channelFlow {
        val pending = ArrayList<ScannedAdvertisement>()
        launch { scanAgain().collect { result -> toScanned(result)?.let { addTo(pending, it) } } }
        while (isActive) {
            delay(windowMillis)
            val window = synchronized(pending) { pending.toList().also { pending.clear() } }
            logger.debug { "BluetoothScans.windows: window.size:${window.size}" }
            if (window.isNotEmpty()) send(window)
        }
    }

    private fun addTo(pending: MutableList<ScannedAdvertisement>, advertisement: ScannedAdvertisement) =
        synchronized(pending) { if (pending.size < MAX_PENDING) pending += advertisement }

    /** A scan that Android ends, for example on a failure, starts again after a pause; the limiter counts each start. */
    private fun scanAgain(): Flow<ScanResult> = flow {
        while (true) {
            emitAll(scanner.scan(filters = null, settings()))
            logger.warn { "BluetoothScans.scanAgain: retryMillis:$RETRY_MILLIS" }
            delay(RETRY_MILLIS)
        }
    }

    /** BALANCED is enough for an inventory. Long range and extended advertising where the phone has them, as the Remote ID scan does. */
    private fun settings(): ScanSettings =
        ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).apply {
            if (scanner.supportsLongRange()) {
                setLegacy(false).setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
            }
        }.build()

    private fun toScanned(result: ScanResult): ScannedAdvertisement? =
        result.scanRecord?.bytes?.let { record ->
            ScannedAdvertisement(
                address = result.device.address,
                rssiDbm = result.rssi,
                isConnectable = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || result.isConnectable,
                record = record,
            )
        }

    private companion object {
        const val DEFAULT_WINDOW_MILLIS = 1_000L
        const val DEFAULT_POLL_MILLIS = 2_000L
        const val STOP_TIMEOUT_MILLIS = 10_000L
        const val RETRY_MILLIS = 5_000L
        const val MAX_PENDING = 4_000
    }
}
