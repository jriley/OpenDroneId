package org.opendroneid.android.scan

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.opendroneid.android.protocol.basicIdMessage
import org.opendroneid.android.protocol.bytes
import org.opendroneid.android.protocol.messagePack

@OptIn(ExperimentalCoroutinesApi::class)
class WifiBeaconScannerTest {
    private val batches = MutableSharedFlow<WifiScanBatch>(extraBufferCapacity = 8)
    private val scanner = WifiBeaconScanner(object : WifiScanSource {
        override val isSupported = true

        override fun batches(): Flow<WifiScanBatch> = batches
    })

    private fun remoteIdElement(serial: String) = bytes {
        u8(0xFA); u8(0x0B); u8(0xBC); u8(0x0D) // ASD-STAN OUI and vendor type
        u8(7) // message counter
        bytes(messagePack(basicIdMessage(serial)))
    }

    private fun network(bssid: String, timestampMicros: Long, vararg elements: ByteArray) =
        ScannedNetwork(bssid, "net", 2437, -55, "[ESS]", timestampMicros, elements.toList())

    private fun batch(vararg networks: ScannedNetwork) = WifiScanBatch(WifiAvailability.Ready, networks.toList())

    @Test
    fun `a Remote ID beacon in the shared scan becomes a sighting`() = runTest(UnconfinedTestDispatcher()) {
        val heard = mutableListOf<Sighting>()
        backgroundScope.launch { scanner.sightings().toList(heard) }

        val wmm = byteArrayOf(0x00, 0x50, 0xF2.toByte(), 0x02, 0x01)
        batches.tryEmit(batch(network("aa:bb:cc:dd:ee:01", 5, wmm, remoteIdElement("SERIAL-1")), network("aa:bb:cc:dd:ee:02", 5, wmm)))

        val sighting = heard.single()
        assertEquals(Transport.WIFI_BEACON, sighting.transport)
        assertEquals("aa:bb:cc:dd:ee:01", sighting.address)
        assertEquals(-55, sighting.rssi)
        assertEquals(5_000L, sighting.timestampNanos)
        assertEquals(7, sighting.frame?.counter)
    }

    @Test
    fun `a beacon already reported is not reported again, but a newer one is`() = runTest(UnconfinedTestDispatcher()) {
        val heard = mutableListOf<Sighting>()
        backgroundScope.launch { scanner.sightings().toList(heard) }
        val element = remoteIdElement("SERIAL-1")

        batches.tryEmit(batch(network("aa:bb:cc:dd:ee:01", 5, element)))
        batches.tryEmit(batch(network("aa:bb:cc:dd:ee:01", 5, element)))
        batches.tryEmit(batch(network("aa:bb:cc:dd:ee:01", 6, element)))

        assertEquals(listOf(5_000L, 6_000L), heard.map { it.timestampNanos })
    }

    @Test
    fun `a status-only batch reports nothing`() = runTest(UnconfinedTestDispatcher()) {
        val heard = mutableListOf<Sighting>()
        backgroundScope.launch { scanner.sightings().toList(heard) }

        batches.tryEmit(WifiScanBatch(WifiAvailability.NeedsLocationPermission, emptyList()))

        assertEquals(emptyList<Sighting>(), heard)
    }
}
