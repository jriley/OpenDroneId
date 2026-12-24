package org.opendroneid.android.nearby

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.opendroneid.android.scan.ScannedNetwork
import org.opendroneid.android.scan.WifiAvailability
import org.opendroneid.android.scan.WifiScanBatch
import org.opendroneid.android.scan.WifiScanSource

class PhoneWifiObservationSourceTest {
    private fun scanned(bssid: String, ssid: String = "TestNet", elements: List<ByteArray> = emptyList()) =
        ScannedNetwork(bssid, ssid, 5180, -20, "[ESS]", 1L, elements)

    private fun source(vararg batches: WifiScanBatch) = PhoneWifiObservationSource(object : WifiScanSource {
        override val isSupported = true

        override fun batches(): Flow<WifiScanBatch> = flowOf(*batches)
    })

    @Test
    fun `scanned networks become WifiNetworks with their parts decoded`() = runTest {
        val wps = wpsElement(wpsText(0x1021, "Acme"))
        val vendor = byteArrayOf(0x00, 0x50, 0xF2.toByte(), 0x02, 0x01)
        val batch = WifiScanBatch(WifiAvailability.Ready, listOf(scanned("50:7B:91:B1:D7:0E", "HK66DRONE-B1D70E", listOf(vendor, wps)), scanned("not-a-bssid")))

        val network = source(batch).observations().toList().single().single()

        assertEquals("50:7b:91:b1:d7:0e", network.bssid.toString())
        assertEquals(Ssid.Named("HK66DRONE-B1D70E"), network.ssid)
        assertEquals(WifiBand.Band5Ghz, network.band)
        assertEquals(listOf(VendorElement(Oui(0x0050F2), 2), VendorElement(Oui(0x0050F2), 4)), network.vendorElements)
        assertEquals(WpsInfo.Present(manufacturer = "Acme"), network.wps)
    }

    @Test
    fun `batches with no networks are skipped, and availability reports changes only`() = runTest {
        val source = source(
            WifiScanBatch(WifiAvailability.NeedsLocationPermission, emptyList()),
            WifiScanBatch(WifiAvailability.NeedsLocationPermission, emptyList()),
            WifiScanBatch(WifiAvailability.Ready, listOf(scanned("00:11:22:33:44:55"))),
        )

        assertEquals(1, source.observations().toList().size)
        assertEquals(listOf(WifiAvailability.NeedsLocationPermission, WifiAvailability.Ready), source.availability().toList())
    }
}
