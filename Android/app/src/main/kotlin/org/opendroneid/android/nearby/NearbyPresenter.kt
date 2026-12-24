package org.opendroneid.android.nearby

import androidx.annotation.StringRes
import org.opendroneid.android.R
import org.opendroneid.android.app.screen.ScreenText
import org.opendroneid.android.scan.WifiAvailability
import org.opendroneid.android.ui.nearby.NearbyRowState
import org.opendroneid.android.ui.nearby.NearbyScreenState

/**
 * Turns the nearby devices into what the screen shows, with every value formatted, so the screen
 * only lays it out. It keeps no state, so the view model runs it on a background thread.
 */
class NearbyPresenter(private val strings: ScreenText) {
    fun screen(availability: WifiAvailability, devices: List<NearbyDevice>): NearbyScreenState = when (availability) {
        WifiAvailability.NeedsLocationPermission -> NearbyScreenState.NeedsLocationPermission
        WifiAvailability.WifiOff -> NearbyScreenState.WifiOff
        WifiAvailability.Unsupported -> NearbyScreenState.Unsupported
        WifiAvailability.Ready -> devices.takeIf { it.isNotEmpty() }?.let { showing(rows(it)) } ?: NearbyScreenState.Searching
    }

    private fun showing(rows: List<NearbyRowState>): NearbyScreenState.Showing =
        NearbyScreenState.Showing(rows, leadingDroneId = rows.first().takeIf { it.isProbableDrone }?.id.orEmpty())

    private fun rows(devices: List<NearbyDevice>): List<NearbyRowState> =
        devices
            .sortedWith(compareByDescending<NearbyDevice> { it.kind is WifiDeviceKind.ProbableDrone }.thenByDescending { it.strongestRssiDbm }.thenBy { it.id })
            .map(::row)

    private fun row(device: NearbyDevice): NearbyRowState {
        val kind = device.kind
        return NearbyRowState(
            id = device.id,
            title = device.names.joinToString(", ").ifEmpty { strings.get(R.string.nearby_hidden_network) },
            makerLine = makerLine(device.maker),
            kindLabel = strings.get(kindLabel(kind)),
            addresses = device.addresses.joinToString(", ") { it.toString().uppercase() },
            bands = device.bands.joinToString(", ") { strings.get(bandLabel(it)) },
            signal = strings.get(R.string.nearby_signal, device.strongestRssiDbm),
            clueSummary = (kind as? WifiDeviceKind.ProbableDrone)
                ?.let { strings.get(R.string.nearby_clues, it.clues.joinToString(", ") { clue -> strings.get(clueLabel(clue)) }) }
                .orEmpty(),
            isProbableDrone = kind is WifiDeviceKind.ProbableDrone,
        )
    }

    private fun makerLine(maker: MakerLookup): String = when (maker) {
        is MakerLookup.Known -> strings.get(R.string.nearby_maker, maker.maker.name)
        is MakerLookup.FromWps -> strings.get(R.string.nearby_maker_wps, maker.name)
        MakerLookup.Unlisted -> strings.get(R.string.nearby_maker_unlisted)
        MakerLookup.Derived -> ""
    }

    @StringRes
    private fun kindLabel(kind: WifiDeviceKind): Int = when (kind) {
        is WifiDeviceKind.ProbableDrone -> R.string.nearby_kind_drone
        WifiDeviceKind.Router -> R.string.nearby_kind_router
        WifiDeviceKind.Extender -> R.string.nearby_kind_extender
        WifiDeviceKind.Gateway -> R.string.nearby_kind_gateway
        WifiDeviceKind.Unknown -> R.string.nearby_kind_unknown
    }

    @StringRes
    private fun bandLabel(band: WifiBand): Int = when (band) {
        WifiBand.Band2_4Ghz -> R.string.nearby_band_2_4
        WifiBand.Band5Ghz -> R.string.nearby_band_5
        WifiBand.Band6Ghz -> R.string.nearby_band_6
        WifiBand.Other -> R.string.nearby_band_other
    }

    @StringRes
    private fun clueLabel(clue: Clue): Int = when (clue) {
        Clue.SsidPattern -> R.string.nearby_clue_name
        Clue.SuffixMatchesBssid -> R.string.nearby_clue_suffix
        Clue.CameraChipMaker -> R.string.nearby_clue_camera
        Clue.OpenWithoutWps -> R.string.nearby_clue_open
    }
}
