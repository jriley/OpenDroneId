package org.opendroneid.android.nearby

import kotlin.math.abs

/** A 48-bit Wi-Fi hardware address (BSSID), kept as a number so grouping can compare its bytes. */
@JvmInline
value class Bssid(val value: Long) {
    /** Byte [index] of the address, 0 being the first. */
    fun byteAt(index: Int): Int = ((value ushr (Byte.SIZE_BITS * (BYTE_COUNT - 1 - index))) and BYTE_MASK).toInt()

    val oui: Oui get() = Oui((value ushr (Byte.SIZE_BITS * 3)).toInt())

    /** Set when a router derived this address from its own (bit 0x02 of the first byte). */
    val isLocallyAdministered: Boolean get() = byteAt(0) and LOCAL_BIT != 0

    /** The last 3 bytes as upper-case hex, which toy drones append to their network name. */
    val suffix: String get() = (3 until BYTE_COUNT).joinToString("") { "%02X".format(byteAt(it)) }

    /** The distance between the last bytes of two addresses. */
    fun lastByteDistance(other: Bssid): Int = abs(byteAt(BYTE_COUNT - 1) - other.byteAt(BYTE_COUNT - 1))

    override fun toString(): String = (0 until BYTE_COUNT).joinToString(":") { "%02x".format(byteAt(it)) }

    companion object {
        private const val BYTE_COUNT = 6
        private const val BYTE_MASK = 0xFFL
        private const val LOCAL_BIT = 0x02
        private const val HEX = 16

        /** Reads "50:7b:91:b1:d7:0e" in either case; null when it isn't six hex bytes. */
        fun parse(text: String): Bssid? =
            text.split(':')
                .takeIf { parts -> parts.size == BYTE_COUNT && parts.all { part -> part.length == 2 && part.all { it.digitToIntOrNull(HEX) != null } } }
                ?.map { it.toInt(HEX) }
                ?.fold(0L) { acc, byte -> (acc shl Byte.SIZE_BITS) or byte.toLong() }
                ?.let(::Bssid)
    }
}

/** The first 3 bytes of a hardware address, which name its maker. */
@JvmInline
value class Oui(val value: Int) {
    override fun toString(): String = listOf(16, 8, 0).joinToString(":") { "%02X".format((value ushr it) and 0xFF) }
}

/** A network's name. A hidden network has none to show. */
sealed interface Ssid {
    data object Hidden : Ssid

    data class Named(val name: String) : Ssid

    companion object {
        fun of(name: String): Ssid = if (name.isBlank()) Hidden else Named(name)
    }
}

enum class WifiBand {
    Band2_4Ghz,
    Band5Ghz,
    Band6Ghz,
    Other,
    ;

    companion object {
        fun of(frequencyMhz: Int): WifiBand = when (frequencyMhz) {
            in 2_400..2_500 -> Band2_4Ghz
            in 4_900..5_924 -> Band5Ghz
            in 5_925..7_125 -> Band6Ghz
            else -> Other
        }
    }
}

/** How a network is protected, from the capabilities string of a scan result, and whether it offers WPS. */
data class WifiSecurity(val protection: Protection, val hasWps: Boolean) {
    enum class Protection { Open, Wep, Wpa, Wpa2, Wpa3, Owe }

    val isOpen: Boolean get() = protection == Protection.Open

    companion object {
        /** Reads capabilities like "[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS][WPS]". */
        fun parse(capabilities: String): WifiSecurity {
            val text = capabilities.uppercase()
            val protection = when {
                "SAE" in text || "WPA3" in text -> Protection.Wpa3
                "OWE" in text -> Protection.Owe
                "WPA2" in text || "RSN" in text -> Protection.Wpa2
                "[WPA-" in text || "[WPA]" in text -> Protection.Wpa
                "WEP" in text -> Protection.Wep
                else -> Protection.Open
            }
            return WifiSecurity(protection, hasWps = "[WPS]" in text)
        }
    }
}

/** A vendor-specific information element's OUI and type, the two things that say what it carries. */
data class VendorElement(val oui: Oui, val type: Int)

/** One access point's beacon, free of Android types. */
data class WifiNetwork(
    val bssid: Bssid,
    val ssid: Ssid,
    val frequencyMhz: Int,
    val rssiDbm: Int,
    val security: WifiSecurity,
    val vendorElements: List<VendorElement>,
    val wps: WpsInfo,
) {
    val band: WifiBand get() = WifiBand.of(frequencyMhz)

    val isLocallyAdministered: Boolean get() = bssid.isLocallyAdministered
}
