package org.opendroneid.android.scan

import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.Build
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
        remoteId.scan(filters = null, settings()).collect(::record)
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
            logger.trace { "BluetoothDiagnosticScanner.record: isNewDevice:true, address:$address, rssi:${result.rssi}, ${record?.describe() ?: "hasScanRecord:false"}" }
        }
        if (record?.mentionsRemoteId() == true) {
            remoteIdAdvertisements++
            logger.debug {
                "BluetoothDiagnosticScanner.record: mentionsRemoteId:true, address:$address, rssi:${result.rssi}, ${result.phyDescription()}, " +
                    "serviceData:${record.getServiceData(BluetoothRemoteIdScanner.SERVICE_UUID)?.toHex()}, raw:${record.bytes?.toHex()}"
            }
        }
    }

    private fun logSummary() {
        logger.info {
            "BluetoothDiagnosticScanner.logSummary: summaryMillis:$summaryMillis, advertisements:$advertisements, " +
                "remoteIdAdvertisements:$remoteIdAdvertisements, devicesThisPeriod.size:${devicesThisPeriod.size}"
        }
        advertisements = 0
        remoteIdAdvertisements = 0
        devicesThisPeriod.clear()
    }

    /** Service data, a listed service UUID, or the raw bytes: any sign of 0xFFFA. */
    private fun ScanRecord.mentionsRemoteId(): Boolean =
        getServiceData(BluetoothRemoteIdScanner.SERVICE_UUID) != null ||
            serviceUuids?.contains(BluetoothRemoteIdScanner.SERVICE_UUID) == true ||
            bytes?.containsSequence(RAW_SERVICE_DATA_HEADER) == true

    /** The record's IDs for the trace log. Leaves out the device name, which can name its owner (LOG-4). */
    private fun ScanRecord.describe(): String {
        val manufacturerIds = manufacturerSpecificData?.let { data -> (0 until data.size()).map { "0x%04X".format(data.keyAt(it)) } }.orEmpty()
        return "manufacturerIds:$manufacturerIds, serviceUuids:${serviceUuids.orEmpty()}, serviceDataUuids:${serviceData?.keys.orEmpty()}"
    }

    private fun ScanResult.phyDescription(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            "isLegacy:$isLegacy, primaryPhy:$primaryPhy, secondaryPhy:$secondaryPhy"
        } else {
            "isLegacy:true"
        }

    private fun ByteArray.containsSequence(sequence: ByteArray): Boolean =
        (0..size - sequence.size).any { start -> sequence.indices.all { this[start + it] == sequence[it] } }

    private companion object {
        const val DEFAULT_SUMMARY_MILLIS = 10_000L

        /** AD type 0x16 (16-bit service data) followed by 0xFFFA, little-endian. */
        val RAW_SERVICE_DATA_HEADER = byteArrayOf(0x16, 0xFA.toByte(), 0xFF.toByte())
    }
}
