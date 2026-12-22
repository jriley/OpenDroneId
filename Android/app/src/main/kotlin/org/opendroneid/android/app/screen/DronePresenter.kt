package org.opendroneid.android.app.screen

import org.opendroneid.android.R
import org.opendroneid.android.app.HeardAgo
import org.opendroneid.android.log.CsvLogState
import org.opendroneid.android.protocol.HeightType
import org.opendroneid.android.protocol.LatLon
import org.opendroneid.android.store.Drone
import org.opendroneid.android.ui.drone.DetailScreenState
import org.opendroneid.android.ui.drone.DroneRowState
import org.opendroneid.android.ui.drone.IdLine
import org.opendroneid.android.ui.map.DroneMarker
import org.opendroneid.android.ui.map.MapScreenState

/**
 * Turns the store's drones into what the screens show, with every value formatted, so the screens
 * only lay it out. It keeps no state, so the view model runs it on a background thread.
 */
class DronePresenter(private val strings: ScreenText, private val text: DroneText = DroneText()) {
    /** The drone list and the map's markers. [nowMillis] is the wall clock, for "heard 3 s ago". */
    fun mapScreen(drones: List<Drone>, tracks: Map<Long, List<LatLon>>, selectedId: Long?, nowMillis: Long): MapScreenState {
        val unknown = strings.get(R.string.unknown)
        return MapScreenState(
            droneCount = strings.plural(R.plurals.drone_count, drones.size, drones.size),
            canClear = drones.isNotEmpty(),
            rows = drones.map { row(it, isSelected = it.id == selectedId, nowMillis, unknown) },
            markers = drones.map { drone ->
                DroneMarker(
                    id = drone.id,
                    title = drone.primaryUasId ?: unknown,
                    position = drone.location?.message?.position,
                    operatorPosition = drone.system?.message?.operatorPosition,
                    track = tracks[drone.id].orEmpty(),
                    isSelected = drone.id == selectedId,
                )
            },
        )
    }

    /** The detail screen for [drone], or [DetailScreenState.Gone] when it's no longer in the store. */
    fun details(drone: Drone?, clock: DroneText.ReceiveClock): DetailScreenState {
        val unknown = strings.get(R.string.unknown)
        return drone?.let {
            DetailScreenState.Showing(
                title = it.primaryUasId ?: unknown,
                sections = DetailSections(text, unknown).of(it, clock) { millis -> heardAgo(millis, clock.nowMillis) },
            )
        } ?: DetailScreenState.Gone
    }

    /** Where the CSV log is being written, or why it isn't. */
    fun csvLog(state: CsvLogState): String = when (state) {
        CsvLogState.Off -> strings.get(R.string.Logging_not_activated)
        CsvLogState.Opening -> ""
        CsvLogState.Failed -> strings.get(R.string.settings_csv_log_failed)
        is CsvLogState.Writing -> strings.get(R.string.Logging_to) + state.file.path
    }

    private fun row(drone: Drone, isSelected: Boolean, nowMillis: Long, unknown: String): DroneRowState {
        val location = drone.location?.message
        val heardAgo = heardAgo(drone.lastSeenMillis, nowMillis)
        return DroneRowState(
            id = drone.id,
            ids = drone.uasIds.ifEmpty { listOf(unknown) }.map { IdLine(it, isLong = it.length > LONG_ID) },
            hasId = drone.primaryUasId != null,
            summary = strings.get(
                R.string.drone_summary,
                text.roundMetres(location?.heightM) ?: unknown,
                strings.get(if (location?.heightType == HeightType.ABOVE_GROUND) R.string.height_over_ground else R.string.height_over_takeoff),
                text.roundSpeed(location?.speedHorizontalMps) ?: unknown,
                text.distance(drone.distanceM) ?: unknown,
            ),
            signal = text.rssi(drone.rssi, drone.lastTransport)?.let { strings.get(R.string.last_heard, it, heardAgo) } ?: heardAgo,
            isSelected = isSelected,
        )
    }

    private fun heardAgo(lastSeenMillis: Long, nowMillis: Long): String = when (val ago = HeardAgo.of(lastSeenMillis, nowMillis)) {
        HeardAgo.Now -> strings.get(R.string.heard_now)
        is HeardAgo.Seconds -> strings.get(R.string.heard_seconds_ago, ago.count)
        is HeardAgo.Minutes -> strings.get(R.string.heard_minutes_ago, ago.count)
    }

    private companion object {
        /** An ID longer than this is shown in smaller type. */
        const val LONG_ID = 20
    }
}
