package org.opendroneid.android.app.screen

import androidx.annotation.StringRes
import org.opendroneid.android.R
import org.opendroneid.android.protocol.BasicId
import org.opendroneid.android.protocol.ClassificationType
import org.opendroneid.android.protocol.MAX_SUPPORTED_PROTOCOL_VERSION
import org.opendroneid.android.protocol.OdidMessage
import org.opendroneid.android.store.Drone
import org.opendroneid.android.store.Received
import org.opendroneid.android.ui.drone.DetailRow
import org.opendroneid.android.ui.drone.DetailSection

/**
 * Builds the detail screen's cards for a drone, in the old screen's order. A message type that
 * hasn't arrived has no card, and an unknown value shows [unknown].
 */
internal class DetailSections(private val text: DroneText, private val unknown: String) {
    /** [heardAgo] turns a wall-clock time into "how long ago" text. */
    fun of(drone: Drone, clock: DroneText.ReceiveClock, heardAgo: (Long) -> String): List<DetailSection> = buildList {
        fun <T : OdidMessage> section(@StringRes title: Int, received: Received<T>, rows: (T) -> List<DetailRow>) =
            add(DetailSection(title, rows(received.message), counter(received.counter), text.receivedAt(received.timestampNanos, clock)))

        add(
            DetailSection(
                R.string.Connection,
                listOf(
                    row(R.string.detail_protocol, "v${drone.protocolVersion}", drone.protocolVersion > MAX_SUPPORTED_PROTOCOL_VERSION),
                    row(R.string.RSSI, text.signal(drone.rssi, drone.lastTransport)),
                    row(R.string.MAC, drone.lastAddress),
                    row(R.string.Started, heardAgo(drone.firstSeenMillis)),
                    row(R.string.Last_seen, heardAgo(drone.lastSeenMillis)),
                    row(R.string.Msg_8710, text.interval(drone.msgDeltaMillis)),
                    row(R.string.Distance, text.distance(drone.distanceM)),
                ),
                receivedAt = drone.lastTimestampNanos.takeIf { it > 0 }?.let { text.receivedAt(it, clock) },
            ),
        )
        drone.basicIds.forEachIndexed { index, received ->
            section(if (index == 0) R.string.Basic_ID_1 else R.string.Basic_ID_2, received, ::basicIdRows)
        }
        drone.location?.let { received ->
            section(R.string.Location, received) { location ->
                listOf(
                    row(R.string.Latitude, text.coordinate(location.position?.latitude)),
                    row(R.string.Longitude, text.coordinate(location.position?.longitude)),
                    row(R.string.Altitude_Press, text.metres(location.altitudePressureM)),
                    row(R.string.Alt_Geod, text.metres(location.altitudeGeodeticM)),
                    row(R.string.Direction, text.direction(location.directionDegrees)),
                    row(R.string.Status, text.words(location.status)),
                    row(R.string.Hori_Speed, text.speed(location.speedHorizontalMps)),
                    row(R.string.Vert_Speed, text.speed(location.speedVerticalMps)),
                    row(R.string.Height, text.metres(location.heightM)),
                    row(R.string.Height_Over, text.words(location.heightType)),
                    row(R.string.Hori_Accuracy, text.lengthBound(location.horizontalAccuracy.boundM)),
                    row(R.string.Vert_Acc, text.lengthBound(location.verticalAccuracy.boundM)),
                    row(R.string.Baro_Acc, text.lengthBound(location.baroAccuracy.boundM)),
                    row(R.string.Speed_Acc, text.speedBound(location.speedAccuracy.boundMps)),
                    row(R.string.Time_Acc, text.timeBound(location.timeAccuracySeconds)),
                    row(R.string.Timestamp, text.pastTheHour(location.timestampDeciseconds)),
                )
            }
        }
        drone.selfId?.let { received ->
            section(R.string.Self_ID, received) { selfId ->
                listOf(
                    row(R.string.Operation, selfId.description),
                    row(R.string.Type, text.words(selfId.descriptionType)),
                )
            }
        }
        drone.system?.let { received ->
            section(R.string.System_Operator, received) { system ->
                val isEu = system.classificationType == ClassificationType.EU
                listOf(
                    row(R.string.Location_Type, text.words(system.operatorLocationType)),
                    row(R.string.System_Altitude, text.metres(system.operatorAltitudeGeoM)),
                    row(R.string.System_Latitude, text.coordinate(system.operatorPosition?.latitude)),
                    row(R.string.System_Longitude, text.coordinate(system.operatorPosition?.longitude)),
                    row(R.string.Area_Count, system.areaCount.toString()),
                    row(R.string.Area_Radius, "${system.areaRadiusM} m"),
                    row(R.string.Area_Ceiling, text.metres(system.areaCeilingM)),
                    row(R.string.Area_Floor, text.metres(system.areaFloorM)),
                    row(R.string.Classification, text.words(system.classificationType)),
                    row(R.string.System_Timestamp, text.remoteIdTime(system.timestamp)),
                    row(R.string.Category, if (isEu) text.words(system.euCategory) else null),
                    row(R.string.Class, if (isEu) text.words(system.euClass) else null),
                )
            }
        }
        drone.operatorId?.let { received ->
            section(R.string.Operator_Info, received) { operator ->
                listOf(
                    row(R.string.Operator_ID, operator.operatorId),
                    row(R.string.ID_Type, operator.operatorIdType.toString()),
                )
            }
        }
        drone.authentication?.let { auth ->
            val length = auth.length ?: 0
            add(
                DetailSection(
                    R.string.Authentication,
                    listOf(
                        row(R.string.Auth_Type, text.words(auth.authType)),
                        row(R.string.Auth_Length, "$length bytes"),
                        row(R.string.Auth_Timestamp, text.remoteIdTime(auth.timestamp)),
                        row(R.string.Auth_Data, text.hex(auth.data, length).ifEmpty { null }, isMonospace = true),
                    ),
                    counter(auth.latest.counter),
                    text.receivedAt(auth.latest.timestampNanos, clock),
                ),
            )
        }
    }

    private fun basicIdRows(basicId: BasicId): List<DetailRow> = listOf(
        row(R.string.Type, text.words(basicId.uaType)),
        row(R.string.ID_Type, text.words(basicId.idType)),
        row(R.string.UAS_ID, basicId.uasId ?: basicId.uasIdHex),
    )

    private fun row(@StringRes label: Int, value: String?, isWarning: Boolean = false, isMonospace: Boolean = false) =
        DetailRow(label, value ?: unknown, isWarning, isMonospace)

    private fun counter(counter: Int): String = "#$counter"
}
