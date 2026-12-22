package org.opendroneid.android.app.screen

import java.io.File
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.opendroneid.android.R
import org.opendroneid.android.app.ScanViewModel.CsvLogState
import org.opendroneid.android.protocol.LatLon
import org.opendroneid.android.scan.Transport
import org.opendroneid.android.store.Drone
import org.opendroneid.android.ui.drone.DetailScreenState
import org.opendroneid.android.ui.drone.IdLine

class DronePresenterTest {
    private val strings = FakeScreenText()
    private val presenter = DronePresenter(strings, DroneText(Locale.US, TimeZone.getTimeZone("UTC")))
    private val unknown = strings.get(R.string.unknown)
    private val now = 1_000_000L

    @Test
    fun `an empty store shows no drones and can't be cleared`() {
        val state = presenter.mapScreen(emptyList(), emptyMap(), selectedId = null, now)

        assertEquals(strings.plural(R.plurals.drone_count, 0, 0), state.droneCount)
        assertEquals(false, state.canClear)
        assertEquals(emptyList<Any>(), state.rows)
        assertEquals(emptyList<Any>(), state.markers)
    }

    @Test
    fun `a drone with nothing known yet shows the unknown mark throughout`() {
        val drone = Drone(id = 7, lastSeenMillis = now, lastTransport = Transport.WIFI_NAN)

        val row = presenter.mapScreen(listOf(drone), emptyMap(), selectedId = null, now).rows.single()

        assertEquals(listOf(IdLine(unknown, isLong = false)), row.ids)
        assertEquals(false, row.hasId)
        assertEquals(
            strings.get(R.string.drone_summary, unknown, strings.get(R.string.height_over_takeoff), unknown, unknown),
            row.summary,
        )
        assertEquals(strings.get(R.string.heard_now), row.signal)
    }

    @Test
    fun `the signal line has the strength and how long ago, when the radio reports one`() {
        val drone = Drone(id = 1, rssi = -60, lastTransport = Transport.BLUETOOTH_LEGACY, lastSeenMillis = now - 5_000)

        val row = presenter.mapScreen(listOf(drone), emptyMap(), selectedId = null, now).rows.single()

        assertEquals(strings.get(R.string.last_heard, "-60", strings.get(R.string.heard_seconds_ago, 5)), row.signal)
    }

    @Test
    fun `the selected drone is marked in the list and on the map`() {
        val drones = listOf(Drone(id = 1), Drone(id = 2))

        val state = presenter.mapScreen(drones, emptyMap(), selectedId = 2, now)

        assertEquals(listOf(false, true), state.rows.map { it.isSelected })
        assertEquals(listOf(false, true), state.markers.map { it.isSelected })
    }

    @Test
    fun `a marker carries its drone's track as the same list, so the map can skip an unchanged one`() {
        val track = listOf(LatLon(1.0, 1.0), LatLon(2.0, 2.0))

        val marker = presenter.mapScreen(listOf(Drone(id = 1)), mapOf(1L to track), selectedId = null, now).markers.single()

        assertSame(track, marker.track)
        assertEquals(unknown, marker.title)
    }

    @Test
    fun `a drone no longer in the store has gone`() {
        assertEquals(DetailScreenState.Gone, presenter.details(null, DroneText.ReceiveClock(now, 0)))
    }

    @Test
    fun `the details start with the connection card, with the unknown mark for what isn't known`() {
        val state = presenter.details(Drone(id = 1, lastSeenMillis = now), DroneText.ReceiveClock(now, 0)) as DetailScreenState.Showing

        assertEquals(unknown, state.title)
        val connection = state.sections.first()
        assertEquals(R.string.Connection, connection.title)
        assertEquals(unknown, connection.rows.single { it.label == R.string.Distance }.value)
        assertEquals(strings.get(R.string.heard_now), connection.rows.single { it.label == R.string.Last_seen }.value)
    }

    @Test
    fun `the CSV log line says where it's writing, or why it isn't`() {
        assertEquals(strings.get(R.string.Logging_not_activated), presenter.csvLog(CsvLogState.Off))
        assertEquals(strings.get(R.string.settings_csv_log_failed), presenter.csvLog(CsvLogState.Failed))
        assertEquals(strings.get(R.string.Logging_to) + "/logs/a.csv", presenter.csvLog(CsvLogState.Writing(File("/logs/a.csv"))))
    }
}
