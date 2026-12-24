package org.opendroneid.android.scan

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.opendroneid.android.protocol.OdidFrames
import org.opendroneid.android.protocol.basicIdMessage
import org.opendroneid.android.protocol.bytes
import org.opendroneid.android.store.DroneStore

class RemoteIdReceiverTest {
    private val bluetooth = FakeSource()
    private val wifiBeacon = FakeSource()
    private val wifiAware = FakeSource()
    private val switches = MutableStateFlow(ScanSwitchState())

    @Test
    fun `start scans with every scanner once`() = runTest {
        val receiver = receiver()

        receiver.start()
        receiver.start()
        runCurrent()

        assertEquals(listOf(1, 1, 1), scanning())
        assertEquals(listOf(1, 1, 1), listOf(bluetooth.starts, wifiBeacon.starts, wifiAware.starts))
        receiver.close()
    }

    @Test
    fun `switching Bluetooth off stops only the Bluetooth scan, and on starts it again`() = runTest {
        val receiver = receiver()
        receiver.start()
        runCurrent()

        switches.value = switches.value.copy(bluetoothRemoteId = false)
        runCurrent()
        assertEquals(listOf(0, 1, 1), scanning())

        switches.value = switches.value.copy(bluetoothRemoteId = true)
        runCurrent()
        assertEquals(listOf(1, 1, 1), scanning())
        assertEquals(2, bluetooth.starts)
        receiver.close()
    }

    @Test
    fun `switching Wi-Fi Aware off stops only the Wi-Fi Aware scan, and on starts it again`() = runTest {
        val receiver = receiver()
        receiver.start()
        runCurrent()

        switches.value = switches.value.copy(wifiAwareRemoteId = false)
        runCurrent()
        assertEquals(listOf(1, 1, 0), scanning())

        switches.value = switches.value.copy(wifiAwareRemoteId = true)
        runCurrent()
        assertEquals(listOf(1, 1, 1), scanning())
        assertEquals(2, wifiAware.starts)
        receiver.close()
    }

    @Test
    fun `switching Wi-Fi Remote ID off stops only the beacon scan, and on starts it again`() = runTest {
        val receiver = receiver()
        receiver.start()
        runCurrent()

        switches.value = switches.value.copy(wifiRemoteId = false)
        runCurrent()
        assertEquals(listOf(1, 0, 1), scanning())

        switches.value = switches.value.copy(wifiRemoteId = true)
        runCurrent()
        assertEquals(listOf(1, 1, 1), scanning())
        assertEquals(2, wifiBeacon.starts)
        receiver.close()
    }

    @Test
    fun `a scanner switched off before start stays off`() = runTest {
        val receiver = receiver()
        switches.value = switches.value.copy(bluetoothRemoteId = false)

        receiver.start()
        runCurrent()

        assertEquals(listOf(0, 1, 1), scanning())
        assertEquals(0, bluetooth.starts)
        receiver.close()
    }

    @Test
    fun `stop ends every scan, and start begins them again`() = runTest {
        val receiver = receiver()
        receiver.start()
        runCurrent()

        receiver.stop()
        runCurrent()
        assertEquals(listOf(0, 0, 0), scanning())

        receiver.start()
        runCurrent()
        assertEquals(listOf(1, 1, 1), scanning())
        receiver.close()
    }

    @Test
    fun `sightings from every scanner reach the drones`() = runTest {
        val receiver = receiver()
        receiver.start()
        runCurrent()

        bluetooth.send(sighting("AA:BB:CC:DD:EE:01", "SERIAL-BT", Transport.BLUETOOTH_LEGACY))
        wifiBeacon.send(sighting("02:00:00:00:00:01", "SERIAL-BEACON", Transport.WIFI_BEACON))
        wifiAware.send(sighting("12345", "SERIAL-NAN", Transport.WIFI_NAN))
        runCurrent()

        assertEquals(3, receiver.drones.value.size)
        receiver.close()
    }

    @Test
    fun `clear forgets every drone`() = runTest {
        val receiver = receiver()
        receiver.start()
        runCurrent()
        bluetooth.send(sighting("AA:BB:CC:DD:EE:01", "SERIAL-BT", Transport.BLUETOOTH_LEGACY))
        runCurrent()

        receiver.clear()
        runCurrent()

        assertEquals(0, receiver.drones.value.size)
        receiver.close()
    }

    private fun TestScope.receiver() = RemoteIdReceiver(
        scanners = RemoteIdScanners(bluetooth, wifiBeacon, wifiAware),
        store = DroneStore(clockMillis = { testScheduler.currentTime }),
        scope = CoroutineScope(StandardTestDispatcher(testScheduler)),
        switches = switches,
    )

    private fun scanning() = listOf(bluetooth.collectors, wifiBeacon.collectors, wifiAware.collectors)

    private fun sighting(address: String, serial: String, transport: Transport): Sighting {
        val serviceData = bytes { u8(OdidFrames.APP_CODE); u8(1); bytes(basicIdMessage(serial)) }
        return Sighting(transport, address, -60, 1L, serviceData, OdidFrames.fromBleServiceData(serviceData))
    }

    /** Counts the scans running on it, and hands out what [send] is given. */
    private class FakeSource : SightingSource {
        private val flow = MutableSharedFlow<Sighting>(extraBufferCapacity = 8)
        var collectors = 0
        var starts = 0

        override fun sightings(): Flow<Sighting> =
            flow.onStart { starts++; collectors++ }.onCompletion { collectors-- }

        fun send(sighting: Sighting) {
            flow.tryEmit(sighting)
        }
    }
}
