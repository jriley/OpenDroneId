package org.opendroneid.android.nearby

/** One physical device, seen as one or more networks. */
data class WifiDevice(val networks: List<WifiNetwork>, val maker: MakerLookup) {
    /** The names to show: each visible network name once, in alphabetical order. Empty when every network is hidden. */
    val visibleNames: List<String>
        get() = networks.mapNotNull { (it.ssid as? Ssid.Named)?.name }.distinct().sorted()
}

/**
 * One router often broadcasts several BSSIDs: one per band, a guest network, a hidden backhaul.
 * Two addresses are siblings when bytes 2 to 5 are identical, the last bytes are at most
 * [MAX_LAST_BYTE_DISTANCE] apart, and the first bytes are identical or one of the two has the
 * locally administered bit set (the router derived it from the other). A router can do both at
 * once: a0:68:7e:99:7b:80 and a6:68:7e:99:7b:83 are one router's 2.4 and 5 GHz networks.
 *
 * Siblings are grouped through chains: if A is a sibling of B and B of C, all three are one
 * device. Two neighbouring routers whose addresses are that close are merged by mistake.
 */
object BssidGrouping {
    const val MAX_LAST_BYTE_DISTANCE = 8

    private const val FIRST_BYTE_SHIFT = 40
    private val MIDDLE_MASK = ((1L shl 32) - 1) shl Byte.SIZE_BITS

    fun areSiblings(a: Bssid, b: Bssid): Boolean =
        a != b && hasSameMiddle(a, b) && a.lastByteDistance(b) <= MAX_LAST_BYTE_DISTANCE && hasRelatedFirstByte(a, b)

    /** Groups [networks] by sibling BSSID, each group ordered by BSSID, the groups by their lowest BSSID. */
    fun group(networks: List<WifiNetwork>): List<List<WifiNetwork>> {
        val sorted = networks.sortedBy { it.bssid.value }
        val parent = IntArray(sorted.size) { it }
        fun root(index: Int): Int = generateSequence(index) { parent[it].takeIf { p -> p != it } }.last()
        for (i in sorted.indices) {
            for (j in i + 1 until sorted.size) {
                if (areSiblings(sorted[i].bssid, sorted[j].bssid)) parent[root(j)] = root(i)
            }
        }
        return sorted.indices.groupBy(::root).values.map { indices -> indices.map(sorted::get) }
    }

    private fun hasSameMiddle(a: Bssid, b: Bssid): Boolean = (a.value and MIDDLE_MASK) == (b.value and MIDDLE_MASK)

    private fun hasRelatedFirstByte(a: Bssid, b: Bssid): Boolean =
        (a.value ushr FIRST_BYTE_SHIFT) == (b.value ushr FIRST_BYTE_SHIFT) || a.isLocallyAdministered || b.isLocallyAdministered
}
