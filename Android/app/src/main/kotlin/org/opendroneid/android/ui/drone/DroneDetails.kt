package org.opendroneid.android.ui.drone

import androidx.annotation.StringRes
import org.opendroneid.android.R
import org.opendroneid.android.protocol.BasicId
import org.opendroneid.android.protocol.ClassificationType
import org.opendroneid.android.protocol.MAX_SUPPORTED_PROTOCOL_VERSION
import org.opendroneid.android.protocol.OdidMessage
import org.opendroneid.android.store.Drone
import org.opendroneid.android.store.Received

/**
 * One card on the detail screen.
 *
 * @property counter the message counter of the section's latest message.
 * @property receivedAt when that message arrived.
 */
data class DetailSection(
    @StringRes val title: Int,
    val rows: List<DetailRow>,
    val counter: Int? = null,
    val receivedAt: String? = null,
)

/** A label and its value; a null value is unknown. [isWarning] marks a value the app can't fully trust. */
data class DetailRow(@StringRes val label: Int, val value: String?, val isWarning: Boolean = false)

/**
 * The detail screen's cards for [drone], in the old screen's order. A message type that hasn't
 * arrived has no card. [heardAgo] turns a wall-clock time into "how long ago" text.
 */
fun detailSections(
    drone: Drone,
    text: DroneText,
    clock: DroneText.ReceiveClock,
    heardAgo: (Long) -> String,
): List<DetailSection> = buildList {
    fun <T : OdidMessage> section(@StringRes title: Int, received: Received<T>, rows: (T) -> List<DetailRow>) =
        add(DetailSection(title, rows(received.message), received.counter, text.receivedAt(received.timestampNanos, clock)))

    add(
        DetailSection(
            R.string.Connection,
            listOf(
                DetailRow(R.string.detail_protocol, "v${drone.protocolVersion}", drone.protocolVersion > MAX_SUPPORTED_PROTOCOL_VERSION),
                DetailRow(R.string.RSSI, text.signal(drone.rssi, drone.lastTransport)),
                DetailRow(R.string.MAC, drone.lastAddress),
                DetailRow(R.string.Started, heardAgo(drone.firstSeenMillis)),
                DetailRow(R.string.Last_seen, heardAgo(drone.lastSeenMillis)),
                DetailRow(R.string.Msg_8710, text.interval(drone.msgDeltaMillis)),
                DetailRow(R.string.Distance, text.distance(drone.distanceM)),
            ),
            receivedAt = drone.lastTimestampNanos.takeIf { it > 0 }?.let { text.receivedAt(it, clock) },
        ),
    )
    drone.basicIds.forEachIndexed { index, received ->
        section(if (index == 0) R.string.Basic_ID_1 else R.string.Basic_ID_2, received) { basicIdRows(it, text) }
    }
    drone.location?.let { received ->
        section(R.string.Location, received) { location ->
            listOf(
                DetailRow(R.string.Latitude, text.coordinate(location.position?.latitude)),
                DetailRow(R.string.Longitude, text.coordinate(location.position?.longitude)),
                DetailRow(R.string.Altitude_Press, text.metres(location.altitudePressureM)),
                DetailRow(R.string.Alt_Geod, text.metres(location.altitudeGeodeticM)),
                DetailRow(R.string.Direction, text.direction(location.directionDegrees)),
                DetailRow(R.string.Status, text.words(location.status)),
                DetailRow(R.string.Hori_Speed, text.speed(location.speedHorizontalMps)),
                DetailRow(R.string.Vert_Speed, text.speed(location.speedVerticalMps)),
                DetailRow(R.string.Height, text.metres(location.heightM)),
                DetailRow(R.string.Height_Over, text.words(location.heightType)),
                DetailRow(R.string.Hori_Accuracy, text.lengthBound(location.horizontalAccuracy.boundM)),
                DetailRow(R.string.Vert_Acc, text.lengthBound(location.verticalAccuracy.boundM)),
                DetailRow(R.string.Baro_Acc, text.lengthBound(location.baroAccuracy.boundM)),
                DetailRow(R.string.Speed_Acc, text.speedBound(location.speedAccuracy.boundMps)),
                DetailRow(R.string.Time_Acc, text.timeBound(location.timeAccuracySeconds)),
                DetailRow(R.string.Timestamp, text.pastTheHour(location.timestampDeciseconds)),
            )
        }
    }
    drone.selfId?.let { received ->
        section(R.string.Self_ID, received) { selfId ->
            listOf(
                DetailRow(R.string.Operation, selfId.description),
                DetailRow(R.string.Type, text.words(selfId.descriptionType)),
            )
        }
    }
    drone.system?.let { received ->
        section(R.string.System_Operator, received) { system ->
            val isEu = system.classificationType == ClassificationType.EU
            listOf(
                DetailRow(R.string.Location_Type, text.words(system.operatorLocationType)),
                DetailRow(R.string.System_Altitude, text.metres(system.operatorAltitudeGeoM)),
                DetailRow(R.string.System_Latitude, text.coordinate(system.operatorPosition?.latitude)),
                DetailRow(R.string.System_Longitude, text.coordinate(system.operatorPosition?.longitude)),
                DetailRow(R.string.Area_Count, system.areaCount.toString()),
                DetailRow(R.string.Area_Radius, "${system.areaRadiusM} m"),
                DetailRow(R.string.Area_Ceiling, text.metres(system.areaCeilingM)),
                DetailRow(R.string.Area_Floor, text.metres(system.areaFloorM)),
                DetailRow(R.string.Classification, text.words(system.classificationType)),
                DetailRow(R.string.System_Timestamp, text.remoteIdTime(system.timestamp)),
                DetailRow(R.string.Category, if (isEu) text.words(system.euCategory) else null),
                DetailRow(R.string.Class, if (isEu) text.words(system.euClass) else null),
            )
        }
    }
    drone.operatorId?.let { received ->
        section(R.string.Operator_Info, received) { operator ->
            listOf(
                DetailRow(R.string.Operator_ID, operator.operatorId),
                DetailRow(R.string.ID_Type, operator.operatorIdType.toString()),
            )
        }
    }
    drone.authentication?.let { auth ->
        val length = auth.length ?: 0
        add(
            DetailSection(
                R.string.Authentication,
                listOf(
                    DetailRow(R.string.Auth_Type, text.words(auth.authType)),
                    DetailRow(R.string.Auth_Length, "$length bytes"),
                    DetailRow(R.string.Auth_Timestamp, text.remoteIdTime(auth.timestamp)),
                    DetailRow(R.string.Auth_Data, text.hex(auth.data, length).ifEmpty { null }),
                ),
                auth.latest.counter,
                text.receivedAt(auth.latest.timestampNanos, clock),
            ),
        )
    }
}

private fun basicIdRows(basicId: BasicId, text: DroneText): List<DetailRow> = listOf(
    DetailRow(R.string.Type, text.words(basicId.uaType)),
    DetailRow(R.string.ID_Type, text.words(basicId.idType)),
    DetailRow(R.string.UAS_ID, basicId.uasId ?: basicId.uasIdHex),
)
