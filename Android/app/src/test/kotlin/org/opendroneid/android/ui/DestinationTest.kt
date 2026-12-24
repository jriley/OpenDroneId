package org.opendroneid.android.ui

import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import org.junit.Assert.assertEquals
import org.junit.Test

class DestinationTest {
    private fun save(vararg destinations: Destination): Any {
        val stack: SnapshotStateList<Destination> = destinations.toList().toMutableStateList()
        return with(Destination.BackStackSaver) { SaverScope { true }.save(stack) }!!
    }

    private fun restore(saved: Any): List<Destination> = Destination.BackStackSaver.restore(saved)!!.toList()

    @Test
    fun `the tabs are in the order of the bar`() {
        assertEquals(listOf(Destination.Map, Destination.Wifi, Destination.Bluetooth, Destination.Settings), Destination.topLevel)
    }

    @Test
    fun `every tab survives being saved and restored`() {
        val stack = listOf(Destination.Map, Destination.Bluetooth)

        assertEquals(stack, restore(save(*stack.toTypedArray())))
        Destination.topLevel.forEach { assertEquals(listOf(it), restore(save(it))) }
    }

    @Test
    fun `a drone detail survives being saved and restored`() {
        assertEquals(listOf(Destination.Map, Destination.DroneDetail(7)), restore(save(Destination.Map, Destination.DroneDetail(7))))
    }

    @Test
    fun `a Wi-Fi tab saved as nearby_devices still restores to the Wi-Fi tab`() {
        assertEquals(listOf(Destination.Map, Destination.Wifi), restore(listOf("map", "nearby_devices")))
    }

    @Test
    fun `the Wi-Fi tab is saved under its own name`() {
        assertEquals(listOf("map", "wifi", "bluetooth"), save(Destination.Map, Destination.Wifi, Destination.Bluetooth))
    }

    @Test
    fun `an unknown saved destination falls back to the map`() {
        assertEquals(listOf(Destination.Map, Destination.Map, Destination.Map), restore(listOf("coming_soon", "nonsense", "drone:x")))
    }
}
