package org.opendroneid.android.nearby

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiDeviceClassifierTest {
    private val classifier = WifiDeviceClassifier()

    private fun kind(vararg networks: WifiNetwork) = classifier.classify(device(*networks))

    @Test
    fun `the captured toy drone is a probable drone with all four clues`() {
        assertEquals(
            WifiDeviceKind.ProbableDrone(listOf(Clue.SsidPattern, Clue.SuffixMatchesBssid, Clue.CameraChipMaker, Clue.OpenWithoutWps)),
            kind(toyDrone),
        )
    }

    @Test
    fun `a drone word on a protected network with WPS is one clue and not a drone`() {
        val team = network("02:11:22:33:44:55", ssid = "DroneTeam", capabilities = "[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS][WPS]", vendorElements = listOf(wpsElement()))

        assertEquals(WifiDeviceKind.Unknown, kind(team))
    }

    @Test
    fun `an open drone-named network without WPS is a drone from two clues`() {
        val open = network("02:11:22:33:44:55", ssid = "my-ufo", capabilities = "[ESS]")

        assertEquals(WifiDeviceKind.ProbableDrone(listOf(Clue.SsidPattern, Clue.OpenWithoutWps)), kind(open))
    }

    @Test
    fun `the drone words match in any case`() {
        listOf("fpv-cam", "Tello-ABC", "xUFOx").forEach { ssid ->
            assertTrue(ssid, kind(network("02:11:22:33:44:55", ssid = ssid, capabilities = "[ESS]")) is WifiDeviceKind.ProbableDrone)
        }
    }

    @Test
    fun `open without WPS and a suffix match are not enough without a name or a camera maker`() {
        val plain = network("02:11:22:33:44:55", ssid = "Guest-334455", capabilities = "[ESS]")

        assertEquals(WifiDeviceKind.Unknown, kind(plain))
    }

    @Test
    fun `the camera chip maker with the open network is a drone even under a plain name`() {
        val camera = network("50:7b:91:00:00:01", ssid = "Camera", capabilities = "[ESS]")

        assertEquals(WifiDeviceKind.ProbableDrone(listOf(Clue.CameraChipMaker, Clue.OpenWithoutWps)), kind(camera))
    }

    @Test
    fun `the camera chip maker alone is not a drone`() {
        val camera = network("50:7b:91:00:00:01", ssid = "Camera", capabilities = "[WPA2-PSK-CCMP][ESS][WPS]")

        assertEquals(WifiDeviceKind.Unknown, kind(camera))
    }

    @Test
    fun `the suffix clue matches in any case`() {
        val upper = network("50:7b:91:b1:d7:0e", ssid = "xx-b1d70e")
        assertEquals(listOf(Clue.SuffixMatchesBssid, Clue.CameraChipMaker), (kind(upper) as? WifiDeviceKind.ProbableDrone)?.clues)
    }

    @Test
    fun `a name ending in EXT is an extender`() {
        listOf("Home_EXT", "Home-ext", "Home_Ext").forEach { ssid ->
            assertEquals(ssid, WifiDeviceKind.Extender, kind(network("02:11:22:33:44:55", ssid = ssid)))
        }
    }

    @Test
    fun `the maker's category gives router, gateway and extender`() {
        val directory = object : OuiDirectory {
            override fun maker(oui: Oui): Maker? = when (oui.toString()) {
                "AA:00:01" -> Maker("Ext Co", MakerCategory.Extender)
                else -> CuratedOuiDirectory().maker(oui)
            }
        }
        fun kindWith(bssid: String) = classifier.classify(device(network(bssid), directory = directory))

        assertEquals(WifiDeviceKind.Router, kindWith("c0:c1:c0:00:00:01"))
        assertEquals(WifiDeviceKind.Gateway, kindWith("28:25:5f:00:00:01"))
        assertEquals(WifiDeviceKind.Extender, kindWith("aa:00:01:00:00:01"))
    }

    @Test
    fun `a router that derived its address is looked up as-is`() {
        assertEquals(WifiDeviceKind.Gateway, kind(network("a0:68:7e:11:22:33"), network("a6:68:7e:11:22:33", ssid = "")))
    }

    @Test
    fun `a WPS network infrastructure device is a router, or a gateway by subcategory`() {
        fun withType(subCategory: Int) = network("02:11:22:33:44:55", vendorElements = listOf(wpsElement(primaryDeviceType(6, subCategory))))

        assertEquals(WifiDeviceKind.Router, kind(withType(1)))
        assertEquals(WifiDeviceKind.Gateway, kind(withType(4)))
    }

    @Test
    fun `an unlisted maker with nothing else is unknown`() {
        assertEquals(WifiDeviceKind.Unknown, kind(network("00:11:22:33:44:55")))
    }

    @Test
    fun `clues are judged per network, not mixed across a router's networks`() {
        val named = network("a0:68:7e:11:22:30", ssid = "DroneBase", capabilities = "[WPA2-PSK-CCMP][ESS][WPS]", vendorElements = listOf(wpsElement()))
        val guest = network("a0:68:7e:11:22:31", ssid = "Guest", capabilities = "[ESS]")

        assertFalse(kind(named, guest) is WifiDeviceKind.ProbableDrone)
    }
}
