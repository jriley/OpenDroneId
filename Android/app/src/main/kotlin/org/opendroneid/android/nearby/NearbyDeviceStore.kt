package org.opendroneid.android.nearby

import io.github.oshai.kotlinlogging.KotlinLogging

private val logger = KotlinLogging.logger {}

/**
 * One device around the phone, its networks merged.
 *
 * @property id the lowest BSSID of the device's networks.
 * @property names the visible network names; empty when every network is hidden.
 * @property addresses the BSSIDs, in band order then address order. Shown on screen only, never logged above debug.
 * @property lastSeenMillis the wall clock when any of the device's networks was last in a scan.
 */
data class NearbyDevice(
    val id: String,
    val names: List<String>,
    val maker: MakerLookup,
    val kind: WifiDeviceKind,
    val strongestRssiDbm: Int,
    val bands: List<WifiBand>,
    val addresses: List<Bssid>,
    val lastSeenMillis: Long,
)

/**
 * Remembers the latest sighting of each BSSID, groups the live ones into devices and classifies
 * them. A BSSID not seen for [maxAgeMillis] is forgotten, and a device with it once all its
 * BSSIDs are. Not thread-safe: use it from one coroutine at a time, off the main thread.
 */
class NearbyDeviceStore(
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val directory: OuiDirectory = CuratedOuiDirectory(),
    private val classifier: WifiDeviceClassifier = WifiDeviceClassifier(),
    private val maxAgeMillis: Long = DEFAULT_MAX_AGE_MILLIS,
) {
    private val sightings = HashMap<Bssid, Sighting>()

    /** The devices as of the last [onObservations] or [expire]. */
    var devices: List<NearbyDevice> = emptyList()
        private set

    /** Takes a scan's networks as seen now. */
    fun onObservations(networks: List<WifiNetwork>) {
        val now = clockMillis()
        networks.forEach { sightings[it.bssid] = Sighting(it, now) }
        regroup()
    }

    /** Forgets what hasn't been seen for [maxAgeMillis]. */
    fun expire() {
        val now = clockMillis()
        if (sightings.values.removeAll { now - it.seenAtMillis >= maxAgeMillis }) regroup()
    }

    private fun regroup() {
        devices = BssidGrouping.group(sightings.values.map { it.network }).map(::deviceOf)
        logger.debug { "NearbyDeviceStore.regroup: sightings.size:${sightings.size}, devices.size:${devices.size}" }
    }

    private fun deviceOf(networks: List<WifiNetwork>): NearbyDevice {
        val device = WifiDevice(networks, MakerLookup.of(networks, directory))
        val kind = classifier.classify(device)
        logger.trace { "NearbyDeviceStore.deviceOf: bssid:${networks.first().bssid}, kind:$kind" }
        return NearbyDevice(
            id = networks.first().bssid.toString(),
            names = device.visibleNames,
            maker = device.maker,
            kind = kind,
            strongestRssiDbm = networks.maxOf { it.rssiDbm },
            bands = networks.map { it.band }.distinct().sorted(),
            addresses = networks.sortedWith(compareBy({ it.band }, { it.bssid.value })).map { it.bssid }.distinct(),
            lastSeenMillis = networks.maxOf { sightings[it.bssid]?.seenAtMillis ?: Long.MIN_VALUE },
        )
    }

    private class Sighting(val network: WifiNetwork, val seenAtMillis: Long)

    companion object {
        const val DEFAULT_MAX_AGE_MILLIS = 90_000L
    }
}
