package org.opendroneid.android.nearby

/** What a device probably is. */
sealed interface WifiDeviceKind {
    /** A toy-drone guess; [clues] are why. */
    data class ProbableDrone(val clues: List<Clue>) : WifiDeviceKind

    data object Router : WifiDeviceKind

    data object Extender : WifiDeviceKind

    data object Gateway : WifiDeviceKind

    data object Unknown : WifiDeviceKind
}

/** One reason to think a network belongs to a toy drone. */
sealed interface Clue {
    /** The name has a drone word in it. */
    data object SsidPattern : Clue

    /** The name ends with the last 3 bytes of the BSSID in hex. */
    data object SuffixMatchesBssid : Clue

    /** The maker is a camera-module maker. */
    data object CameraChipMaker : Clue

    /** The network is open and offers no WPS. */
    data object OpenWithoutWps : Clue
}

/**
 * Guesses what a [WifiDevice] is. A toy drone doesn't broadcast Remote ID but runs an access
 * point for its camera app, with a recognisable name, an open network and a camera chip.
 *
 * - [WifiDeviceKind.ProbableDrone]: at least [MIN_DRONE_CLUES] clues on one network, one of them
 *   [Clue.SsidPattern] or [Clue.CameraChipMaker]. Either clue alone is common, and a drone-themed
 *   name on a protected network with WPS is not a toy drone.
 * - Otherwise [WifiDeviceKind.Extender] for a name ending in [EXTENDER_SUFFIXES] or an extender maker.
 * - Otherwise [WifiDeviceKind.Gateway] or [WifiDeviceKind.Router] by the maker's category, or the
 *   WPS Primary Device Type "Network Infrastructure".
 * - Otherwise [WifiDeviceKind.Unknown].
 */
class WifiDeviceClassifier {
    fun classify(device: WifiDevice): WifiDeviceKind {
        val category = (device.maker as? MakerLookup.Known)?.maker?.category
        val clues = device.networks
            .map { cluesOf(it, isCameraMaker = category == MakerCategory.CameraModule) }
            .maxByOrNull { it.size }
            .orEmpty()
        return when {
            isProbableDrone(clues) -> WifiDeviceKind.ProbableDrone(clues)
            category == MakerCategory.Extender || device.visibleNames.any(::endsLikeExtender) -> WifiDeviceKind.Extender
            category == MakerCategory.Gateway || device.networks.any { primaryType(it).isGateway } -> WifiDeviceKind.Gateway
            category == MakerCategory.Router || device.networks.any { primaryType(it).isNetworkInfrastructure } -> WifiDeviceKind.Router
            else -> WifiDeviceKind.Unknown
        }
    }

    private fun cluesOf(network: WifiNetwork, isCameraMaker: Boolean): List<Clue> {
        val name = (network.ssid as? Ssid.Named)?.name.orEmpty()
        val hasWps = network.wps != WpsInfo.None || network.security.hasWps
        return listOfNotNull(
            Clue.SsidPattern.takeIf { DRONE_SSID_TOKENS.any { name.contains(it, ignoreCase = true) } },
            Clue.SuffixMatchesBssid.takeIf { name.endsWith(network.bssid.suffix, ignoreCase = true) },
            Clue.CameraChipMaker.takeIf { isCameraMaker },
            Clue.OpenWithoutWps.takeIf { network.security.isOpen && hasWps.not() },
        )
    }

    private fun isProbableDrone(clues: List<Clue>): Boolean =
        clues.size >= MIN_DRONE_CLUES && (Clue.SsidPattern in clues || Clue.CameraChipMaker in clues)

    private fun endsLikeExtender(name: String): Boolean = EXTENDER_SUFFIXES.any { name.endsWith(it, ignoreCase = true) }

    private fun primaryType(network: WifiNetwork): PrimaryDeviceType =
        (network.wps as? WpsInfo.Present)?.primaryDeviceType ?: PrimaryDeviceType.Unspecified

    private companion object {
        const val MIN_DRONE_CLUES = 2

        /** Words that toy-drone network names contain, matched in any case. */
        val DRONE_SSID_TOKENS = listOf("DRONE", "UFO", "FPV", "TELLO")

        val EXTENDER_SUFFIXES = listOf("_EXT", "-EXT", "_Ext")
    }
}
