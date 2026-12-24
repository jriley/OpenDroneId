package org.opendroneid.android.scan

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.opendroneid.android.protocol.OdidFrames

private val logger = KotlinLogging.logger {}

/** Why Wi-Fi scan results may be missing. */
enum class WifiAvailability { Ready, NeedsLocationPermission, WifiOff, Unsupported }

/**
 * One network from a Wi-Fi scan as Android reports it, without Android types, so what reads it
 * can run on the JVM.
 *
 * @property timestampMicros when the access point was last seen, in microseconds since boot.
 * @property vendorElements the bodies of the vendor-specific information elements: OUI, type, payload.
 */
class ScannedNetwork(
    val bssid: String,
    val ssid: String,
    val frequencyMhz: Int,
    val rssiDbm: Int,
    val capabilities: String,
    val timestampMicros: Long,
    val vendorElements: List<ByteArray>,
)

/**
 * What one wake of the scan loop found.
 *
 * @property networks the scan's results; empty when this batch only reports a change of [availability].
 */
class WifiScanBatch(val availability: WifiAvailability, val networks: List<ScannedNetwork>)

/** The one Wi-Fi scan, as the Remote ID beacon scanner and the nearby-devices feature read it. */
interface WifiScanSource {
    val isSupported: Boolean

    /** Each fresh batch while collected; a collector also gets the latest batch if the scan is already running. */
    fun batches(): Flow<WifiScanBatch>
}

/**
 * Requests a Wi-Fi scan every [scanIntervalMillis], reads each fresh set of results and shares
 * them between every collector of [batches]. The scan runs in [scope] while someone collects, and
 * stops [STOP_TIMEOUT_MILLIS] after the last one leaves.
 *
 * Android limits a foreground app to 4 Wi-Fi scans every 2 minutes unless scan throttling is
 * turned off in Developer options, so this is the only place that asks for scans. Asking more
 * often costs nothing: a throttled request is refused, and results from scans other apps start
 * are picked up too. Wi-Fi must be on, ACCESS_FINE_LOCATION granted and Location switched on,
 * or the results are empty. The application holds one for the whole process.
 */
class WifiScans(
    context: Context,
    private val radioActivity: LocalRadioActivity,
    private val wifiManager: WifiManager? = context.applicationContext.getSystemService(WifiManager::class.java),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val scanIntervalMillis: Long = DEFAULT_SCAN_INTERVAL_MILLIS,
) : WifiScanSource {
    private val context = context.applicationContext

    private val shared: SharedFlow<WifiScanBatch> = triggers()
        .map(::read)
        .shareIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS, replayExpirationMillis = 0), replay = 1)

    override val isSupported: Boolean
        get() = wifiManager != null && context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI)

    override fun batches(): Flow<WifiScanBatch> = shared

    /** Wakes the loop: when a scan brings new results, when Wi-Fi turns on or off, and once at the start. */
    private fun triggers(): Flow<Trigger> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val updated = intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false)
                logger.trace { "WifiScans.onReceive: action:${intent.action}, updated:$updated" }
                if (intent.action == WifiManager.SCAN_RESULTS_AVAILABLE_ACTION) radioActivity.wifiResultsArrived()
                when (intent.action) {
                    WifiManager.SCAN_RESULTS_AVAILABLE_ACTION -> if (updated) trySend(Trigger.Results)
                    else -> trySend(Trigger.Status)
                }
            }
        }
        trySend(Trigger.Status)
        if (isSupported) {
            val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION).apply { addAction(WifiManager.WIFI_STATE_CHANGED_ACTION) }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            launch {
                var last = availability()
                while (isActive) {
                    requestScan()
                    // A permission granted from the dialog sends no broadcast, so look for it here.
                    availability().takeIf { it != last }?.let { last = it; trySend(Trigger.Status) }
                    delay(scanIntervalMillis)
                }
            }
        } else {
            logger.warn { "WifiScans.triggers: isSupported:false" }
        }
        awaitClose { if (isSupported) context.unregisterReceiver(receiver) }
    }

    private fun read(trigger: Trigger): WifiScanBatch {
        val availability = availability()
        val networks = if (trigger == Trigger.Results && availability == WifiAvailability.Ready) scanResults().map(::toScanned) else emptyList()
        logger.debug { "WifiScans.read: trigger:$trigger, availability:$availability, networks.size:${networks.size}" }
        return WifiScanBatch(availability, networks)
    }

    private fun availability(): WifiAvailability = when {
        isSupported.not() -> WifiAvailability.Unsupported
        hasLocationPermission().not() -> WifiAvailability.NeedsLocationPermission
        wifiManager?.isWifiEnabled != true -> WifiAvailability.WifiOff
        else -> WifiAvailability.Ready
    }

    private fun hasLocationPermission() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION") // startScan is deprecated but still the only way to request a scan.
    private fun requestScan() {
        val started = wifiManager?.startScan() == true
        if (started) radioActivity.wifiScanStarted()
        logger.trace { "WifiScans.requestScan: started:$started" }
    }

    @SuppressLint("MissingPermission") // Only called when availability() found the permission granted.
    private fun scanResults(): List<ScanResult> = wifiManager?.scanResults.orEmpty()

    @Suppress("DEPRECATION") // SSID is deprecated for wifiSsid on API 33+, but still filled in.
    private fun toScanned(result: ScanResult) = ScannedNetwork(
        bssid = result.BSSID,
        ssid = result.SSID.orEmpty(),
        frequencyMhz = result.frequency,
        rssiDbm = result.level,
        capabilities = result.capabilities.orEmpty(),
        timestampMicros = result.timestamp,
        vendorElements = vendorElements(result),
    )

    /** The bodies of the result's vendor-specific information elements. */
    private fun vendorElements(result: ScanResult): List<ByteArray> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            result.informationElements
                .filter { it.id == OdidFrames.WIFI_VENDOR_SPECIFIC_ELEMENT_ID }
                .map { element -> element.bytes.let { buffer -> ByteArray(buffer.remaining()).also { buffer.get(it) } } }
        } else {
            hiddenVendorElements(result)
        }

    /**
     * Before Android 11 the information elements are a hidden field; read them by reflection,
     * as the Java receiver did. Returns nothing if the field isn't there.
     */
    private fun hiddenVendorElements(result: ScanResult): List<ByteArray> =
        try {
            (ScanResult::class.java.getField("informationElements").get(result) as? Array<*>)
                .orEmpty()
                .filterNotNull()
                .filter { it.javaClass.getField("id").getInt(it) == OdidFrames.WIFI_VENDOR_SPECIFIC_ELEMENT_ID }
                .mapNotNull { it.javaClass.getField("bytes").get(it) as? ByteArray }
        } catch (e: ReflectiveOperationException) {
            logger.warn(e) { "WifiScans.hiddenVendorElements: sdk:${Build.VERSION.SDK_INT}" }
            emptyList()
        }

    private enum class Trigger { Results, Status }

    private companion object {
        const val DEFAULT_SCAN_INTERVAL_MILLIS = 5_000L
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
