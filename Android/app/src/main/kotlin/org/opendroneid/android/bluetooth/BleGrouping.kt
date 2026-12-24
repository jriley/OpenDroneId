package org.opendroneid.android.bluetooth

import kotlin.math.abs

/**
 * What stays the same when a device's address changes: the company ID, the subtype, the name and
 * the services. An advertisement with none of them says nothing about its sender, so it is [isEmpty]
 * and never joined to another.
 */
data class BleFingerprint(val companyId: Int?, val subtype: Int?, val name: String?, val services: Set<Int>) {
    val isEmpty: Boolean get() = companyId == null && name == null && services.isEmpty()

    companion object {
        fun of(advertisement: BleAdvertisement, classification: BleClassification) = BleFingerprint(
            companyId = classification.companyId,
            subtype = classification.subtype,
            name = advertisement.localName,
            services = advertisement.services,
        )
    }
}

/**
 * Everything heard from one address, merged: when it was first and last heard, and its signal.
 *
 * @property serial a number given when the address was first heard, to key rows without using the address.
 * @property firstRssiDbm the signal of the first advertisement.
 * @property rssiDbm the signal now, smoothed over the advertisements heard.
 */
class BleRecord(
    val serial: Int,
    val advertisement: BleAdvertisement,
    val classification: BleClassification,
    val fingerprint: BleFingerprint,
    val firstSeenMillis: Long,
    val lastSeenMillis: Long,
    val firstRssiDbm: Int,
    val rssiDbm: Int,
)

/**
 * Bluetooth LE devices change address every few minutes, so one device shows up as a series of
 * addresses. Two records are probably the same device, one after the other, when:
 * - their fingerprints are equal and not empty;
 * - the earlier one has been silent for [MIN_SILENCE_MILLIS]: an address still being heard belongs to a
 *   device that is still there, so a new one next to it is another device (a rotation shows as two
 *   rows for those few seconds, then as one);
 * - the later one was first heard no more than [MAX_GAP_MILLIS] after the earlier one was last heard, and
 *   not more than [MAX_OVERLAP_MILLIS] before it: two addresses heard at the same time are two devices;
 * - the signal is within [MAX_RSSI_DIFFERENCE_DB] across the change, which keeps a device in the
 *   next room from taking over a nearby one's row.
 *
 * Records are chained in the order they were first heard; a record joins the chain that ended closest
 * before it started. Where several identical devices rotate together the chains may swap, and two
 * identical devices that go quiet and start up again within the gap are merged: this is a count of what is
 * around, not an identity.
 */
object BleGrouping {
    const val MIN_SILENCE_MILLIS = 5_000L
    const val MAX_GAP_MILLIS = 30_000L
    const val MAX_OVERLAP_MILLIS = 1_500L
    const val MAX_RSSI_DIFFERENCE_DB = 12

    private val FIRST_HEARD = compareBy<BleRecord>({ it.firstSeenMillis }, { it.serial })

    /**
     * The devices of [records] as of [nowMillis], each a list of addresses ordered by when they were first heard.
     * Addresses that broadcast the same Remote ID UAS ID are one drone, however many addresses it uses at
     * once (a phone or drone can advertise several sets), and whatever the signal; the rest are chained.
     */
    fun group(records: List<BleRecord>, nowMillis: Long): List<List<BleRecord>> {
        val (identified, anonymous) = records.partition { it.advertisement.remoteIdUasId != null }
        return identified.groupBy { it.advertisement.remoteIdUasId }.values.map { it.sortedWith(FIRST_HEARD) } + chain(anonymous, nowMillis)
    }

    private fun chain(records: List<BleRecord>, nowMillis: Long): List<List<BleRecord>> {
        val chains = ArrayList<MutableList<BleRecord>>()
        records.sortedWith(FIRST_HEARD).forEach { record ->
            chains.filter { follows(it.last(), record, nowMillis) }
                .minByOrNull { record.firstSeenMillis - it.last().lastSeenMillis }
                ?.add(record)
                ?: chains.add(mutableListOf(record))
        }
        return chains
    }

    fun follows(previous: BleRecord, next: BleRecord, nowMillis: Long): Boolean =
        previous.fingerprint.isEmpty.not() &&
            nowMillis - previous.lastSeenMillis >= MIN_SILENCE_MILLIS &&
            previous.fingerprint == next.fingerprint &&
            (next.firstSeenMillis - previous.lastSeenMillis) in -MAX_OVERLAP_MILLIS..MAX_GAP_MILLIS &&
            abs(previous.rssiDbm - next.firstRssiDbm) <= MAX_RSSI_DIFFERENCE_DB
}
