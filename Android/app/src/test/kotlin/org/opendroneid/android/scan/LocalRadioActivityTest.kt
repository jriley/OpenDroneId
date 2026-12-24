package org.opendroneid.android.scan

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LocalRadioActivityTest {
    private fun TestScope.activity() = LocalRadioActivity(scope = this, wifiTimeoutMillis = 10_000)

    @Test
    fun `nothing is scanning at first`() = runTest {
        assertFalse(activity().state.value.isScanning)
    }

    @Test
    fun `bluetooth scans from start to stop`() = runTest {
        val activity = activity()

        activity.bluetoothScanStarted()
        assertEquals(LocalRadioState(isBluetoothScanning = true), activity.state.value)

        activity.bluetoothScanStopped()
        assertEquals(LocalRadioState(), activity.state.value)
    }

    @Test
    fun `overlapping bluetooth scans keep it on until the last stops`() = runTest {
        val activity = activity()

        activity.bluetoothScanStarted()
        activity.bluetoothScanStarted()
        activity.bluetoothScanStopped()
        assertEquals(true, activity.state.value.isBluetoothScanning)

        activity.bluetoothScanStopped()
        activity.bluetoothScanStopped()
        assertEquals(false, activity.state.value.isBluetoothScanning)
    }

    @Test
    fun `wifi scans from an accepted start until the results arrive`() = runTest {
        val activity = activity()

        activity.wifiScanStarted()
        assertEquals(LocalRadioState(isWifiScanning = true), activity.state.value)

        activity.wifiResultsArrived()
        assertEquals(LocalRadioState(), activity.state.value)
    }

    @Test
    fun `wifi stops scanning at the timeout when no results come`() = runTest {
        val activity = activity()

        activity.wifiScanStarted()
        advanceTimeBy(9_999)
        assertEquals(true, activity.state.value.isWifiScanning)

        advanceTimeBy(2)
        assertEquals(false, activity.state.value.isWifiScanning)
    }

    @Test
    fun `a new start restarts the wifi timeout`() = runTest {
        val activity = activity()

        activity.wifiScanStarted()
        advanceTimeBy(6_000)
        activity.wifiScanStarted()
        advanceTimeBy(6_000)
        assertEquals(true, activity.state.value.isWifiScanning)

        advanceTimeBy(5_000)
        assertEquals(false, activity.state.value.isWifiScanning)
    }

    @Test
    fun `results with no scan started change nothing, and wifi and bluetooth are independent`() = runTest {
        val activity = activity()

        activity.wifiResultsArrived()
        activity.bluetoothScanStarted()
        activity.wifiScanStarted()
        activity.wifiResultsArrived()

        assertEquals(LocalRadioState(isBluetoothScanning = true), activity.state.value)
    }
}
