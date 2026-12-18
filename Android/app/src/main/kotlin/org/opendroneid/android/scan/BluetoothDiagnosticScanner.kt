package org.opendroneid.android.scan

import android.annotation.SuppressLint
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.Build
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.opendroneid.android.protocol.toHex

private val logger = KotlinLogging.logger {}

/**
 * Troubleshooting only: a Bluetooth scan with no filter, to tell "the phone hears no Remote ID"
 * apart from "the Remote ID scan's filter drops it". Logs:
 * - every advertisement that mentions UUID 0xFFFA anywhere, with its bytes and PHY (debug)
 * - each device the first time it's heard, with its manufacturer IDs and service UUIDs (trace)
 * - a count every [summaryMillis] (info)
 *
 * An unfiltered scan stops while the screen is off and costs battery, so only debug builds run it.
 */
class BluetoothDiagnosticScanner(
    private val remoteId: BluetoothRemoteIdScanner,
    private val summaryMillis: Long = DEFAULT_SUMMARY_MILLIS,
) {
    private var advertisements = 0
    private var remoteIdAdvertisements = 0
    private val devicesThisPeriod = HashSet<String>()
    private val devicesEver = HashSet<String>()

    /** Scans and logs until cancelled. */
    suspend fun run() = coroutineScope {
        launch {
            while (isActive) {
                delay(summaryMillis)
                logSummary()
            }
        }
        results().collect(::record)
    }

    @SuppressLint("MissingPermission") // hasScanPermission() is checked first.
    private fun results(): Flow<ScanResult> = callbackFlow {
        val scanner = remoteId.adapter?.takeIf { it.isEnabled && remoteId.hasScanPermission() }?.bluetoothLeScanner
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                trySend(result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { trySend(it) }
            }

            override fun onScanFailed(errorCode: Int) {
                logger.error { "Diagnostic Bluetooth scan failed, error $errorCode" }
                close()
            }
        }
        if (scanner == null) {
            logger.warn { "Diagnostic Bluetooth scan not started: Bluetooth off or BLUETOOTH_SCAN not granted" }
            close()
        } else {
            logger.info { "Diagnostic Bluetooth scan started: no filter, ${if (remoteId.supportsLongRange()) "all PHYs" else "legacy only"}" }
            scanner.startScan(null, settings(), callback)
        }
        awaitClose { scanner?.let { stopQuietly(it, callback) } }
    }

    private fun settings(): ScanSettings {
        val builder = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
        if (remoteId.supportsLongRange()) {
            builder.setLegacy(false).setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
        }
        return builder.build()
    }

    private fun record(result: ScanResult) {
        val address = result.device.address
        val record = result.scanRecord
        advertisements++
        devicesThisPeriod += address
        if (devicesEver.add(address)) {
            logger.trace { "New device $address ${result.rssi} dBm: ${record?.describe() ?: "no scan record"}" }
        }
        if (record?.mentionsRemoteId() == true) {
            remoteIdAdvertisements++
            logger.debug {
                "Remote ID advertisement from $address ${result.rssi} dBm, ${result.phyDescription()}: " +
                    "service data ${record.getServiceData(BluetoothRemoteIdScanner.SERVICE_UUID)?.toHex() ?: "none"}, " +
                    "raw ${record.bytes?.toHex() ?: "none"}"
            }
        }
    }

    private fun logSummary() {
        logger.info {
            "Diagnostic Bluetooth scan, last ${summaryMillis / 1000} s: $advertisements advertisements " +
                "from ${devicesThisPeriod.size} devices, $remoteIdAdvertisements mention 0xFFFA"
        }
        advertisements = 0
        remoteIdAdvertisements = 0
        devicesThisPeriod.clear()
    }

    @SuppressLint("MissingPermission")
    private fun stopQuietly(scanner: BluetoothLeScanner, callback: ScanCallback) {
        try {
            scanner.stopScan(callback)
        } catch (e: IllegalStateException) {
            logger.debug(e) { "Diagnostic stopScan after Bluetooth turned off" }
        } catch (e: SecurityException) {
            logger.warn(e) { "Diagnostic stopScan without BLUETOOTH_SCAN" }
        }
    }

    private companion object {
        const val DEFAULT_SUMMARY_MILLIS = 10_000L

        /** AD type 0x16 (16-bit service data) followed by 0xFFFA, little-endian. */
        val RAW_SERVICE_DATA_HEADER = byteArrayOf(0x16, 0xFA.toByte(), 0xFF.toByte())
    }

    /** Service data, a listed service UUID, or the raw bytes: any sign of 0xFFFA. */
    private fun ScanRecord.mentionsRemoteId(): Boolean =
        getServiceData(BluetoothRemoteIdScanner.SERVICE_UUID) != null ||
            serviceUuids?.contains(BluetoothRemoteIdScanner.SERVICE_UUID) == true ||
            bytes?.containsSequence(RAW_SERVICE_DATA_HEADER) == true

    private fun ScanRecord.describe(): String {
        val manufacturers = manufacturerSpecificData?.let { data -> (0 until data.size()).map { "0x%04X".format(data.keyAt(it)) } }.orEmpty()
        return "name ${deviceName ?: "none"}, manufacturer IDs $manufacturers, " +
            "service UUIDs ${serviceUuids.orEmpty()}, service data UUIDs ${serviceData?.keys.orEmpty()}"
    }

    private fun ScanResult.phyDescription(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            "${if (isLegacy) "legacy" else "extended"}, primary PHY $primaryPhy, secondary PHY $secondaryPhy"
        } else {
            "legacy"
        }

    private fun ByteArray.containsSequence(sequence: ByteArray): Boolean =
        (0..size - sequence.size).any { start -> sequence.indices.all { this[start + it] == sequence[it] } }
}
