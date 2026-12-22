package org.opendroneid.broadcast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeDroneBroadcasterTest {
    private val radios = FakeRadios()

    @Test
    fun `a missing permission stops the start and names the permission`() = runTest {
        radios.denied += "android.permission.ACCESS_FINE_LOCATION"
        val broadcaster = broadcaster()

        val outcome = broadcaster.start(Transport.WIFI_AWARE)
        runCurrent()

        assertEquals(StartOutcome.MissingPermissions(listOf("android.permission.ACCESS_FINE_LOCATION")), outcome)
        assertEquals(BroadcastState.Idle, broadcaster.state.value)
    }

    @Test
    fun `starting a transport puts the drone on the air`() = runTest {
        val broadcaster = broadcaster()

        val outcome = broadcaster.start(Transport.BLUETOOTH)
        runCurrent()

        assertEquals(StartOutcome.Started, outcome)
        val active = broadcaster.state.value as BroadcastState.Active
        assertEquals(setOf(Transport.BLUETOOTH), active.running)
        assertTrue(active.hasPosition)
        assertEquals(SERIAL, active.serial)
    }

    @Test
    fun `starting a running transport again does nothing`() = runTest {
        val broadcaster = broadcaster()
        broadcaster.start(Transport.BLUETOOTH)

        assertEquals(StartOutcome.AlreadyRunning, broadcaster.start(Transport.BLUETOOTH))
        assertEquals(1, radios.bluetoothStarts)
    }

    @Test
    fun `a second transport joins the same drone`() = runTest {
        val broadcaster = broadcaster()

        broadcaster.start(Transport.BLUETOOTH)
        broadcaster.start(Transport.WIFI_AWARE)
        runCurrent()

        assertEquals(1, radios.positionsTaken)
        assertEquals(Transport.entries.toSet(), (broadcaster.state.value as BroadcastState.Active).running)
    }

    @Test
    fun `once every transport stops, the next start takes a fresh position`() = runTest {
        val broadcaster = broadcaster()
        broadcaster.start(Transport.BLUETOOTH)
        broadcaster.start(Transport.WIFI_AWARE)

        broadcaster.stop(Transport.BLUETOOTH)
        runCurrent()
        assertEquals(setOf(Transport.WIFI_AWARE), (broadcaster.state.value as BroadcastState.Active).running)

        broadcaster.stop(Transport.WIFI_AWARE)
        runCurrent()
        assertEquals(BroadcastState.Idle, broadcaster.state.value)

        broadcaster.start(Transport.BLUETOOTH)
        assertEquals(2, radios.positionsTaken)
    }

    @Test
    fun `stopAll takes everything off the air`() = runTest {
        val broadcaster = broadcaster()
        broadcaster.start(Transport.BLUETOOTH)
        broadcaster.start(Transport.WIFI_AWARE)

        broadcaster.stopAll()
        runCurrent()

        assertEquals(BroadcastState.Idle, broadcaster.state.value)
        assertTrue(radios.transmitters.none { it.isRunning })
    }

    @Test
    fun `without a position fix the drone reports none`() = runTest {
        radios.position = null
        val broadcaster = broadcaster()

        broadcaster.start(Transport.BLUETOOTH)
        runCurrent()

        assertEquals(false, (broadcaster.state.value as BroadcastState.Active).hasPosition)
    }

    private fun TestScope.broadcaster() = FakeDroneBroadcaster(radios, backgroundScope, SERIAL)

    private class FakeRadios : Radios {
        val denied = mutableSetOf<String>()
        var position: Position? = Position(1.0, 2.0)
        var positionsTaken = 0
        val transmitters = mutableListOf<FakeTransmitter<*>>()

        val bluetoothStarts: Int
            get() = bluetoothTransmitters.sumOf { it.starts }
        private val bluetoothTransmitters = mutableListOf<FakeTransmitter<BluetoothStatus>>()

        override fun isGranted(permission: String) = permission !in denied

        override fun lastKnownPosition(): Position? = position.also { positionsTaken++ }

        override fun bluetooth(drone: FakeDrone, scope: CoroutineScope): Transmitter<BluetoothStatus> =
            FakeTransmitter(BluetoothStatus(), BluetoothStatus(legacy = "advertising")).also { transmitters += it; bluetoothTransmitters += it }

        override fun wifiAware(drone: FakeDrone, scope: CoroutineScope): Transmitter<WifiAwareStatus> =
            FakeTransmitter(WifiAwareStatus(), WifiAwareStatus(state = "publishing")).also(transmitters::add)
    }

    /** Changes its status on start and stop, as a real one does, so the broadcaster's state follows. */
    private class FakeTransmitter<S>(private val stopped: S, private val onAir: S) : Transmitter<S> {
        private val _status = MutableStateFlow(stopped)
        var starts = 0

        override var isRunning = false
            private set

        override val status: StateFlow<S> = _status

        override fun start() {
            starts++
            isRunning = true
            _status.value = onAir
        }

        override fun stop() {
            isRunning = false
            _status.value = stopped
        }
    }

    private companion object {
        const val SERIAL = "TEST-SERIAL"
    }
}
