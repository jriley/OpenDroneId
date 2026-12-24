package org.opendroneid.android.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanSwitchesTest {
    private val preference = FakeScanSwitchPreference()
    private val switches = ScanSwitches(preference)

    @Test
    fun `every scan is on by default`() {
        ScanKind.entries.forEach { assertTrue(it.name, switches.state.value.isOn(it)) }
    }

    @Test
    fun `a switch is changed and saved on its own`() {
        switches.set(ScanKind.WifiDevices, false)

        assertFalse(switches.state.value.wifiDevices)
        assertEquals(ScanKind.entries.size - 1, ScanKind.entries.count { switches.state.value.isOn(it) })
        assertEquals(listOf(ScanKind.WifiDevices to false), preference.saves)
    }

    @Test
    fun `saved switches are loaded`() {
        val saved = FakeScanSwitchPreference(ScanSwitchState().with(ScanKind.BluetoothRemoteId, false))

        assertFalse(ScanSwitches(saved).state.value.bluetoothRemoteId)
    }

    @Test
    fun `nothing is active until the app shows, and nothing once it is hidden`() {
        assertEquals(ScanSwitchState.AllOff, switches.active.value)

        switches.setForeground(true)
        assertEquals(ScanSwitchState(), switches.active.value)

        switches.setForeground(false)
        assertEquals(ScanSwitchState.AllOff, switches.active.value)
    }

    @Test
    fun `a switch changed in the background is active once the app shows again`() {
        switches.set(ScanKind.WifiRemoteId, false)
        assertEquals(ScanSwitchState.AllOff, switches.active.value)

        switches.setForeground(true)
        assertEquals(ScanSwitchState().with(ScanKind.WifiRemoteId, false), switches.active.value)
    }

    @Test
    fun `the state keeps showing what the user chose while the app is hidden`() {
        switches.set(ScanKind.WifiDevices, false)

        assertTrue(switches.state.value.bluetoothDevices)
        assertFalse(switches.state.value.wifiDevices)
    }
}
