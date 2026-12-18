package org.opendroneid.transmitter

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** A point on Earth, with altitude above the WGS84 ellipsoid when known. */
data class Position(val latitude: Double, val longitude: Double, val altitudeM: Double? = null)

/**
 * Builds ASTM F3411 Remote ID messages (25 bytes, little-endian), the inverse of the receiver
 * app's `OdidParser`. Only what the test transmitter sends: Basic ID, Location, Self-ID,
 * System and message packs.
 */
object OdidEncoder {
    const val MESSAGE_SIZE = 25
    const val PROTOCOL_VERSION = 2

    /** Open Drone ID's app code, the first byte of Bluetooth service data 0xFFFA. */
    const val APP_CODE = 0x0D

    private const val TYPE_BASIC_ID = 0
    private const val TYPE_LOCATION = 1
    private const val TYPE_SELF_ID = 3
    private const val TYPE_SYSTEM = 4
    private const val TYPE_PACK = 0xF
    private const val UAS_ID_SIZE = 20
    private const val TEXT_SIZE = 23
    private const val REMOTE_ID_EPOCH_UNIX_SECONDS = 1_546_300_800L // 2019-01-01T00:00:00Z

    /** ID type 1 (serial number) and UA type 2 (helicopter or multirotor) by default. */
    fun basicId(serial: String, idType: Int = 1, uaType: Int = 2): ByteArray = message(TYPE_BASIC_ID) {
        put(((idType shl 4) or uaType).toByte())
        put(serial.toAsciiField(UAS_ID_SIZE))
    }

    /**
     * Status 2 (airborne) by default. Height is above the takeoff point. [timeMillis] is Unix
     * time; the message carries tenths of a second since the start of the hour.
     */
    fun location(
        position: Position?,
        directionDegrees: Double,
        speedMps: Double,
        verticalSpeedMps: Double,
        heightAboveTakeoffM: Double?,
        timeMillis: Long,
        status: Int = 2,
    ): ByteArray = message(TYPE_LOCATION) {
        val direction = ((directionDegrees % 360) + 360) % 360
        val eastWest = direction >= 180
        val (speedRaw, speedMultiplier) = encodeSpeed(speedMps)
        put(((status shl 4) or (if (eastWest) 0x02 else 0) or (if (speedMultiplier) 0x01 else 0)).toByte())
        put((direction - if (eastWest) 180 else 0).roundToInt().coerceAtMost(179).toByte())
        put(speedRaw.toByte())
        put((verticalSpeedMps / 0.5).roundToInt().coerceIn(-124, 124).toByte())
        putLatLon(position)
        putShort(UNKNOWN_ALTITUDE) // pressure altitude
        putShort(encodeAltitude(position?.altitudeM))
        putShort(encodeAltitude(heightAboveTakeoffM))
        put(((4 shl 4) or 10).toByte()) // vertical < 10 m, horizontal < 10 m
        put(((0 shl 4) or 3).toByte()) // baro unknown, speed < 1 m/s
        putShort(((timeMillis % 3_600_000) / 100).toInt().toShort())
        put(1.toByte()) // time accurate to 0.1 s
    }

    fun selfId(text: String, descriptionType: Int = 0): ByteArray = message(TYPE_SELF_ID) {
        put(descriptionType.toByte())
        put(text.toAsciiField(TEXT_SIZE))
    }

    /** Operator location type 0 (takeoff point), classification undeclared, one aircraft. */
    fun system(operator: Position?, timeMillis: Long): ByteArray = message(TYPE_SYSTEM) {
        put(0.toByte())
        putLatLon(operator)
        putShort(1) // area count
        put(0.toByte()) // area radius
        putShort(UNKNOWN_ALTITUDE) // area ceiling
        putShort(UNKNOWN_ALTITUDE) // area floor
        put(0.toByte()) // EU category and class
        putShort(encodeAltitude(operator?.altitudeM))
        putInt((timeMillis / 1000 - REMOTE_ID_EPOCH_UNIX_SECONDS).toInt())
    }

    /** A message pack (type 0xF) holding up to 9 messages. */
    fun pack(messages: List<ByteArray>): ByteArray {
        require(messages.size in 1..9) { "A pack holds 1 to 9 messages" }
        return ByteBuffer.allocate(3 + MESSAGE_SIZE * messages.size).apply {
            put(header(TYPE_PACK))
            put(MESSAGE_SIZE.toByte())
            put(messages.size.toByte())
            messages.forEach(::put)
        }.array()
    }

    /** The bytes after UUID 0xFFFA in Bluetooth service data: app code, counter, message or pack. */
    fun bluetoothServiceData(counter: Int, payload: ByteArray): ByteArray =
        byteArrayOf(APP_CODE.toByte(), (counter and 0xFF).toByte()) + payload

    /** The service-specific info of a Wi-Fi Aware publish: counter, then a message pack. */
    fun nanServiceInfo(counter: Int, pack: ByteArray): ByteArray =
        byteArrayOf((counter and 0xFF).toByte()) + pack

    private const val UNKNOWN_ALTITUDE: Short = 0

    private fun header(type: Int): Byte = ((type shl 4) or PROTOCOL_VERSION).toByte()

    private inline fun message(type: Int, body: ByteBuffer.() -> Unit): ByteArray =
        ByteBuffer.allocate(MESSAGE_SIZE).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(header(type))
            body()
        }.array()

    private fun ByteBuffer.putLatLon(position: Position?) {
        putInt(position?.let { (it.latitude * 1e7).roundToLong().toInt() } ?: 0)
        putInt(position?.let { (it.longitude * 1e7).roundToLong().toInt() } ?: 0)
    }

    /** Half metres offset by 1000 m; 0 means unknown. */
    private fun encodeAltitude(metres: Double?): Short =
        (metres?.let { ((it + 1000) * 2).roundToInt().coerceIn(1, 0xFFFE) } ?: 0).toShort()

    /** 0.25 m/s steps up to 63.75 m/s, then 0.75 m/s steps with the multiplier bit set. */
    private fun encodeSpeed(mps: Double): Pair<Int, Boolean> =
        if (mps < 255 * 0.25) {
            (mps / 0.25).roundToInt().coerceIn(0, 254) to false
        } else {
            ((mps - 255 * 0.25) / 0.75).roundToInt().coerceIn(0, 254) to true
        }

    private fun String.toAsciiField(size: Int): ByteArray =
        toByteArray(Charsets.US_ASCII).copyOf(size)
}
