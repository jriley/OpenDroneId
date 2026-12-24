package org.opendroneid.android.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opendroneid.android.R
import org.opendroneid.android.app.screen.FakeScreenText
import org.opendroneid.android.scan.BluetoothAvailability
import org.opendroneid.android.ui.bluetooth.BluetoothScreenState

class BluetoothPresenterTest {
    private val presenter = BluetoothPresenter(FakeScreenText())

    private fun device(
        id: String,
        kind: BleKind = BleKind.Unknown,
        model: BleModel? = null,
        maker: String? = null,
        name: String? = null,
        rssi: Int = -60,
        address: String = "aa:bb:cc:dd:ee:ff",
        addressCount: Int = 1,
        isConnectable: Boolean = false,
    ) = BleDevice(id, BleClassification(kind, model, maker, null, null), name, rssi, null, isConnectable, address, addressCount, 0)

    private fun showing(vararg devices: BleDevice) = presenter.screen(BluetoothAvailability.Ready, devices.toList()) as BluetoothScreenState.Showing

    @Test
    fun `it names why there is nothing to show`() {
        assertEquals(BluetoothScreenState.Searching, presenter.screen(BluetoothAvailability.Ready, emptyList()))
        assertEquals(BluetoothScreenState.NeedsPermission, presenter.screen(BluetoothAvailability.NeedsPermission, listOf(device("a"))))
        assertEquals(BluetoothScreenState.BluetoothOff, presenter.screen(BluetoothAvailability.BluetoothOff, emptyList()))
        assertEquals(BluetoothScreenState.Unsupported, presenter.screen(BluetoothAvailability.Unsupported, emptyList()))
    }

    @Test
    fun `drones come first, then the strongest signal`() {
        val rows = showing(
            device("weak", rssi = -80),
            device("strong", rssi = -40),
            device("drone-far", BleKind.Drone, BleModel.RemoteId, rssi = -90),
            device("drone-near", BleKind.Drone, BleModel.RemoteId, rssi = -30),
        ).rows

        assertEquals(listOf("drone-near", "drone-far", "strong", "weak"), rows.map { it.id })
        assertEquals(listOf(true, true, false, false), rows.map { it.isDrone })
    }

    @Test
    fun `the leading drone is named only when a drone heads the list`() {
        val drone = device("drone", BleKind.Drone, BleModel.RemoteId, rssi = -90)

        assertEquals("drone", showing(device("phone", BleKind.Phone, rssi = -30), drone).leadingDroneId)
        assertEquals("", showing(device("phone", BleKind.Phone)).leadingDroneId)
    }

    @Test
    fun `the summary counts each kind in the order of the kinds`() {
        val summary = showing(
            device("1", BleKind.Earbuds),
            device("2", BleKind.Phone),
            device("3", BleKind.Phone),
            device("4", BleKind.Tracker),
            device("5", BleKind.Drone, BleModel.RemoteId),
        ).summary

        assertEquals(
            listOf(
                "${R.plurals.drone_count}|1|1",
                "${R.plurals.ble_count_tracker}|1|1",
                "${R.plurals.ble_count_phone}|2|2",
                "${R.plurals.ble_count_earbuds}|1|1",
            ).joinToString(" · "),
            summary,
        )
    }

    @Test
    fun `the title is the name, else what it probably is, else its kind`() {
        val rows = showing(
            device("named", BleKind.Earbuds, BleModel.AirPodsOrBeats, name = "Pods", rssi = -10),
            device("modelled", BleKind.Earbuds, BleModel.AirPodsOrBeats, rssi = -20),
            device("kind", BleKind.Phone, rssi = -30),
        ).rows.associateBy { it.id }

        assertEquals("Pods", rows.getValue("named").title)
        assertEquals("${R.string.ble_model_airpods}", rows.getValue("modelled").title)
        assertEquals("${R.string.ble_kind_phone}", rows.getValue("kind").title)
    }

    @Test
    fun `the kind line adds the maker and does not repeat the title`() {
        val rows = showing(
            device("named", BleKind.Earbuds, maker = "Apple", name = "Pods", rssi = -10),
            device("kind", BleKind.Phone, maker = "Apple", rssi = -20),
            device("bare", BleKind.Phone, rssi = -30),
            device("none", BleKind.Unknown, rssi = -40),
        ).rows.associateBy { it.id }

        assertEquals("${R.string.ble_kind_earbuds} · Apple", rows.getValue("named").kindLine)
        assertEquals("Apple", rows.getValue("kind").kindLine)
        assertEquals("", rows.getValue("bare").kindLine)
        assertEquals("", rows.getValue("none").kindLine)
    }

    @Test
    fun `the address is upper-case, with how many it has had when it changes`() {
        val rows = showing(device("one", rssi = -10), device("many", addressCount = 3, rssi = -20)).rows.associateBy { it.id }

        assertEquals("${R.string.ble_address}|AA:BB:CC:DD:EE:FF", rows.getValue("one").address)
        assertEquals("${R.string.ble_address_changing}|AA:BB:CC:DD:EE:FF|${R.plurals.ble_addresses_seen}|3|3", rows.getValue("many").address)
    }

    @Test
    fun `the signal says whether it accepts connections`() {
        val rows = showing(device("open", isConnectable = true, rssi = -10), device("closed", rssi = -20)).rows.associateBy { it.id }

        assertEquals("${R.string.nearby_signal}|-10 · ${R.string.ble_connectable}", rows.getValue("open").signal)
        assertEquals("${R.string.nearby_signal}|-20", rows.getValue("closed").signal)
    }

    @Test
    fun `only a drone has the note pointing at the map, and only a tracker is marked as one`() {
        val rows = showing(
            device("drone", BleKind.Drone, BleModel.RemoteId, rssi = -10),
            device("tag", BleKind.Tracker, rssi = -20),
            device("other", BleKind.Phone, rssi = -30),
        ).rows.associateBy { it.id }

        assertEquals("${R.string.ble_note_remote_id}", rows.getValue("drone").note)
        assertEquals("", rows.getValue("tag").note)
        assertTrue(rows.getValue("tag").isTracker)
        assertFalse(rows.getValue("drone").isTracker)
        assertFalse(rows.getValue("other").isDrone)
    }
}
