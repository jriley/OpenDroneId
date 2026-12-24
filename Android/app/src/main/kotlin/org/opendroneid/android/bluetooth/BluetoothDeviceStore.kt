package org.opendroneid.android.bluetooth

import io.github.oshai.kotlinlogging.KotlinLogging

private val logger = KotlinLogging.logger {}

/**
 * One device around the phone, its addresses chained by [BleGrouping].
 *
 * @property uasId the Remote ID UAS ID, for a drone that has sent its Basic ID.
 * @property id a key for the row, from the serial of the chain's first address, never the address.
 * @property address the current address. Shown on screen only; never logged above trace and never stored.
 * @property addressCount how many addresses are in the chain: more than 1 means the device has changed address.
 * @property lastSeenMillis the wall clock when any of the device's addresses was last heard.
 */
data class BleDevice(
    val id: String,
    val classification: BleClassification,
    val name: String?,
    val uasId: String? = null,
    val rssiDbm: Int,
    val txPowerDbm: Int?,
    val isConnectable: Boolean,
    val address: String,
    val addressCount: Int,
    val lastSeenMillis: Long,
)

/**
 * Remembers what was heard from each address, chains the live addresses into devices and
 * classifies them. An address not heard for [maxAgeMillis] is forgotten, and a device with it once
 * all its addresses are. Kept in memory only. Not thread-safe: use it from one coroutine at a time,
 * off the main thread.
 */
class BluetoothDeviceStore(
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val classifier: BleClassifier = BleClassifier(),
    private val maxAgeMillis: Long = DEFAULT_MAX_AGE_MILLIS,
) {
    private val records = HashMap<String, BleRecord>()
    private var nextSerial = 0

    /** The devices as of the last [onObservations] or [expire]. */
    var devices: List<BleDevice> = emptyList()
        private set

    /** Takes a window of advertisements as heard now. */
    fun onObservations(advertisements: List<BleAdvertisement>) {
        val now = clockMillis()
        advertisements.forEach { records[it.address] = update(records[it.address], it, now) }
        regroup()
    }

    /** Forgets what hasn't been heard for [maxAgeMillis]. */
    fun expire() {
        val now = clockMillis()
        if (records.values.removeAll { now - it.lastSeenMillis >= maxAgeMillis }) regroup()
    }

    private fun update(previous: BleRecord?, heard: BleAdvertisement, now: Long): BleRecord {
        val merged = previous?.advertisement?.mergedWith(heard) ?: heard
        val classification = classifier.classify(merged)
        val heardRssiDbm = heard.rssiDbm.takeIf { it < UNAVAILABLE_RSSI_DBM } ?: previous?.rssiDbm ?: WEAKEST_RSSI_DBM
        return BleRecord(
            serial = previous?.serial ?: nextSerial++,
            advertisement = merged,
            classification = classification,
            fingerprint = BleFingerprint.of(merged, classification),
            firstSeenMillis = previous?.firstSeenMillis ?: now,
            lastSeenMillis = now,
            firstRssiDbm = previous?.firstRssiDbm ?: heardRssiDbm,
            rssiDbm = previous?.let { (it.rssiDbm * (SMOOTHING - 1) + heardRssiDbm) / SMOOTHING } ?: heardRssiDbm,
        )
    }

    private fun regroup() {
        devices = BleGrouping.group(records.values.toList(), clockMillis()).map(::deviceOf)
        logger.debug { "BluetoothDeviceStore.regroup: records.size:${records.size}, devices.size:${devices.size}" }
    }

    private fun deviceOf(chain: List<BleRecord>): BleDevice {
        val latest = chain.maxBy { it.lastSeenMillis }
        return BleDevice(
            id = "ble-${chain.first().serial}",
            classification = latest.classification,
            name = chain.asReversed().firstNotNullOfOrNull { it.advertisement.localName },
            uasId = chain.firstNotNullOfOrNull { it.advertisement.remoteIdUasId },
            rssiDbm = latest.rssiDbm,
            txPowerDbm = latest.advertisement.txPowerDbm,
            isConnectable = latest.advertisement.isConnectable,
            address = latest.advertisement.address,
            addressCount = chain.size,
            lastSeenMillis = latest.lastSeenMillis,
        )
    }

    companion object {
        const val DEFAULT_MAX_AGE_MILLIS = 90_000L

        /** The new signal counts for 1 part in this many, so a jumpy reading settles. */
        private const val SMOOTHING = 4

        /**
         * Some Bluetooth chips report 127, "not available", for an advertisement's signal; no real
         * reading is this strong. Such a reading keeps the signal heard before, so it never drags the average up.
         */
        private const val UNAVAILABLE_RSSI_DBM = 20

        private const val WEAKEST_RSSI_DBM = -127
    }
}
