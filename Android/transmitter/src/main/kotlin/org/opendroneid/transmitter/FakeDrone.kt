package org.opendroneid.transmitter

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A made-up drone flying a circle of [radiusM] around [center] at [speedMps] and [heightM] above
 * it, broadcasting [serial]. With no center it reports no position, as a drone without a GPS
 * fix would.
 */
class FakeDrone(
    private val center: Position?,
    private val serial: String = DEFAULT_SERIAL,
    private val radiusM: Double = 50.0,
    private val speedMps: Double = 5.0,
    private val heightM: Double = 30.0,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    /** The messages a real drone rotates through, Location most often. */
    fun messageCycle(): List<ByteArray> {
        val now = clockMillis()
        val location = location(now)
        return listOf(basicId(), location, selfId(), location, system(now), location)
    }

    /** The first advertisement, before rotation starts. */
    fun basicIdOnly(): ByteArray = basicId()

    /** Every message once, for a long-range pack. */
    fun allMessages(): List<ByteArray> {
        val now = clockMillis()
        return listOf(basicId(), location(now), selfId(), system(now))
    }

    private fun basicId() = OdidEncoder.basicId(serial)

    private fun selfId() = OdidEncoder.selfId("ODID test transmitter")

    private fun system(now: Long) = OdidEncoder.system(center, now)

    private fun location(now: Long): ByteArray {
        // Angle around the circle, counter-clockwise from east.
        val angle = (now / 1000.0) * speedMps / radiusM
        val position = center?.let {
            val northM = radiusM * sin(angle)
            val eastM = radiusM * cos(angle)
            Position(
                latitude = it.latitude + northM / METRES_PER_DEGREE,
                longitude = it.longitude + eastM / (METRES_PER_DEGREE * cos(it.latitude * PI / 180)),
                altitudeM = it.altitudeM?.plus(heightM),
            )
        }
        // Velocity is (-sin, cos) in (east, north), so the compass heading is minus the angle.
        val headingDegrees = (-angle * 180 / PI).mod(360.0)
        return OdidEncoder.location(
            position = position,
            directionDegrees = headingDegrees,
            speedMps = speedMps,
            verticalSpeedMps = 0.0,
            heightAboveTakeoffM = heightM,
            timeMillis = now,
        )
    }

    companion object {
        const val DEFAULT_SERIAL = "TEST-ODID-TX-01"
        private const val METRES_PER_DEGREE = 111_320.0
    }
}
