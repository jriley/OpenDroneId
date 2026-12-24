package org.opendroneid.android.nearby

import org.junit.Assert.assertEquals
import org.junit.Test

class MakerLookupTest {
    private val directory = CuratedOuiDirectory()
    private val unlistedBssid = "00:11:22:33:44:55"

    private fun wpsNetwork(bssid: String, manufacturer: String) =
        network(bssid, vendorElements = listOf(wpsElement(wpsText(0x1021, manufacturer))))

    private fun lookup(vararg networks: WifiNetwork) = MakerLookup.of(networks.toList(), directory)

    @Test
    fun `the curated table wins over the WPS manufacturer`() {
        val result = lookup(wpsNetwork("50:d4:f7:00:00:01", "Acme"))

        assertEquals(MakerLookup.Known(Maker("TP-Link", MakerCategory.Router)), result)
    }

    @Test
    fun `an unlisted OUI takes the WPS manufacturer, trimmed`() {
        assertEquals(MakerLookup.FromWps("Netgear"), lookup(wpsNetwork(unlistedBssid, "  Netgear\u0000 ")))
    }

    @Test
    fun `a sibling network's WPS manufacturer names the device`() {
        assertEquals(MakerLookup.FromWps("Netgear"), lookup(network(unlistedBssid), wpsNetwork("00:11:22:33:44:56", "Netgear")))
    }

    @Test
    fun `a blank or generic WPS manufacturer leaves the OUI unlisted`() {
        listOf("", "   ", "Unknown", "N/A").forEach {
            assertEquals(it, MakerLookup.Unlisted, lookup(wpsNetwork(unlistedBssid, it)))
        }
    }

    @Test
    fun `no WPS element leaves the OUI unlisted`() {
        assertEquals(MakerLookup.Unlisted, lookup(network(unlistedBssid)))
    }

    @Test
    fun `a derived address says nothing even with a WPS manufacturer`() {
        assertEquals(MakerLookup.Derived, lookup(wpsNetwork("02:11:22:33:44:55", "Netgear")))
    }
}
