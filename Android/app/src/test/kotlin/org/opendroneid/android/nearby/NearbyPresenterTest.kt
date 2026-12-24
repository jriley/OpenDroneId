package org.opendroneid.android.nearby

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opendroneid.android.R
import org.opendroneid.android.app.screen.FakeScreenText
import org.opendroneid.android.scan.WifiAvailability
import org.opendroneid.android.ui.nearby.NearbyScreenState

class NearbyPresenterTest {
    private val presenter = NearbyPresenter(FakeScreenText())

    private fun device(
        id: String,
        rssi: Int,
        kind: WifiDeviceKind = WifiDeviceKind.Unknown,
        names: List<String> = listOf(id),
        maker: MakerLookup = MakerLookup.Derived,
        bands: List<WifiBand> = listOf(WifiBand.Band2_4Ghz),
        addresses: List<Bssid> = emptyList(),
    ) = NearbyDevice(id, names, maker, kind, rssi, bands, addresses, lastSeenMillis = 0)

    private fun showing(vararg devices: NearbyDevice) =
        presenter.screen(WifiAvailability.Ready, devices.toList()) as NearbyScreenState.Showing

    private fun rows(vararg devices: NearbyDevice) = showing(*devices).rows

    @Test
    fun `probable drones come first, then the strongest signal`() {
        val rows = rows(
            device("weak", -80),
            device("strong", -40),
            device("drone-far", -85, WifiDeviceKind.ProbableDrone(listOf(Clue.SsidPattern, Clue.OpenWithoutWps))),
            device("drone-near", -30, WifiDeviceKind.ProbableDrone(listOf(Clue.SsidPattern, Clue.OpenWithoutWps))),
        )

        assertEquals(listOf("drone-near", "drone-far", "strong", "weak"), rows.map { it.id })
        assertEquals(listOf(true, true, false, false), rows.map { it.isProbableDrone })
    }

    @Test
    fun `the leading drone is named only when a probable drone heads the list`() {
        val drone = device("drone", -85, WifiDeviceKind.ProbableDrone(listOf(Clue.SsidPattern, Clue.OpenWithoutWps)))

        assertEquals("drone", showing(device("router", -30), drone).leadingDroneId)
        assertEquals("", showing(device("router", -30)).leadingDroneId)
    }

    @Test
    fun `an address is upper-case with colons`() {
        val row = rows(device("x", -50, addresses = listOf(checkNotNull(Bssid.parse("50:7b:91:b1:d7:0e"))))).single()

        assertEquals("50:7B:91:B1:D7:0E", row.addresses)
    }

    @Test
    fun `several addresses are comma separated in the order given`() {
        val addresses = listOf("a0:68:7e:99:7b:80", "a6:68:7e:99:7b:83").map { checkNotNull(Bssid.parse(it)) }

        val row = rows(device("x", -50, addresses = addresses)).single()

        assertEquals("A0:68:7E:99:7B:80, A6:68:7E:99:7B:83", row.addresses)
    }

    @Test
    fun `a maker from WPS says so`() {
        val row = rows(device("x", -50, maker = MakerLookup.FromWps("Netgear"))).single()

        assertEquals("${R.string.nearby_maker_wps}|Netgear", row.makerLine)
    }

    @Test
    fun `a row is formatted with its title, maker, kind, bands, signal and clues`() {
        val drone = device(
            "50:7b:91:b1:d7:0e", -20,
            WifiDeviceKind.ProbableDrone(listOf(Clue.SsidPattern, Clue.CameraChipMaker)),
            names = listOf("DroneA", "DroneB"),
            maker = MakerLookup.Known(Maker("Sigmastar Technology", MakerCategory.CameraModule)),
            bands = listOf(WifiBand.Band2_4Ghz, WifiBand.Band5Ghz),
        )

        val row = rows(drone).single()

        assertEquals("DroneA, DroneB", row.title)
        assertEquals("${R.string.nearby_maker}|Sigmastar Technology", row.makerLine)
        assertEquals("${R.string.nearby_kind_drone}", row.kindLabel)
        assertEquals("${R.string.nearby_band_2_4}, ${R.string.nearby_band_5}", row.bands)
        assertEquals("${R.string.nearby_signal}|-20", row.signal)
        assertEquals("${R.string.nearby_clues}|${R.string.nearby_clue_name}, ${R.string.nearby_clue_camera}", row.clueSummary)
    }

    @Test
    fun `a hidden device is titled as hidden, and only a drone has a clue summary`() {
        val row = rows(device("x", -50, WifiDeviceKind.Router, names = emptyList(), maker = MakerLookup.Unlisted)).single()

        assertEquals("${R.string.nearby_hidden_network}", row.title)
        assertEquals("${R.string.nearby_maker_unlisted}", row.makerLine)
        assertEquals("${R.string.nearby_kind_router}", row.kindLabel)
        assertEquals("", row.clueSummary)
    }

    @Test
    fun `a derived address says nothing about the maker`() {
        assertEquals("", rows(device("x", -50)).single().makerLine)
    }

    @Test
    fun `the empty states are named`() {
        assertEquals(NearbyScreenState.Searching, presenter.screen(WifiAvailability.Ready, emptyList()))
        assertEquals(NearbyScreenState.NeedsLocationPermission, presenter.screen(WifiAvailability.NeedsLocationPermission, emptyList()))
        assertEquals(NearbyScreenState.WifiOff, presenter.screen(WifiAvailability.WifiOff, emptyList()))
        assertEquals(NearbyScreenState.Unsupported, presenter.screen(WifiAvailability.Unsupported, emptyList()))
    }

    @Test
    fun `a missing permission shows even when devices are remembered`() {
        assertTrue(presenter.screen(WifiAvailability.NeedsLocationPermission, listOf(device("x", -50))) === NearbyScreenState.NeedsLocationPermission)
    }
}
