package org.opendroneid.android.nearby

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiNetworkTest {
    @Test
    fun `a BSSID reads in either case and prints in lower case`() {
        val bssid = checkNotNull(Bssid.parse("50:7B:91:b1:d7:0E"))

        assertEquals("50:7b:91:b1:d7:0e", bssid.toString())
        assertEquals("507B91", bssid.oui.toString().replace(":", ""))
        assertEquals("B1D70E", bssid.suffix)
    }

    @Test
    fun `a malformed BSSID is refused`() {
        listOf("", "50:7b:91:b1:d7", "50:7b:91:b1:d7:0e:00", "zz:7b:91:b1:d7:0e", "+1:7b:91:b1:d7:0e", "5:7b:91:b1:d7:0e").forEach {
            assertNull(it, Bssid.parse(it))
        }
    }

    @Test
    fun `the locally administered bit is 0x02 of the first byte`() {
        assertTrue(checkNotNull(Bssid.parse("a6:68:7e:00:00:01")).isLocallyAdministered)
        assertFalse(checkNotNull(Bssid.parse("a0:68:7e:00:00:01")).isLocallyAdministered)
    }

    @Test
    fun `a blank name is a hidden network`() {
        assertEquals(Ssid.Hidden, Ssid.of(""))
        assertEquals(Ssid.Hidden, Ssid.of("  "))
        assertEquals(Ssid.Named("Cafe"), Ssid.of("Cafe"))
    }

    @Test
    fun `bands follow the frequency`() {
        assertEquals(WifiBand.Band2_4Ghz, WifiBand.of(2437))
        assertEquals(WifiBand.Band5Ghz, WifiBand.of(5180))
        assertEquals(WifiBand.Band6Ghz, WifiBand.of(5955))
        assertEquals(WifiBand.Other, WifiBand.of(60_000))
    }

    @Test
    fun `security reads the capabilities`() {
        assertEquals(WifiSecurity(WifiSecurity.Protection.Open, hasWps = false), WifiSecurity.parse("[ESS]"))
        assertEquals(WifiSecurity(WifiSecurity.Protection.Wpa2, hasWps = true), WifiSecurity.parse("[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS][WPS]"))
        assertEquals(WifiSecurity(WifiSecurity.Protection.Wpa, hasWps = false), WifiSecurity.parse("[WPA-PSK-TKIP][ESS]"))
        assertEquals(WifiSecurity(WifiSecurity.Protection.Wpa3, hasWps = false), WifiSecurity.parse("[RSN-SAE-CCMP][ESS]"))
        assertEquals(WifiSecurity(WifiSecurity.Protection.Wep, hasWps = false), WifiSecurity.parse("[WEP][ESS]"))
        assertEquals(WifiSecurity(WifiSecurity.Protection.Owe, hasWps = false), WifiSecurity.parse("[RSN-OWE-CCMP][ESS]"))
    }
}
