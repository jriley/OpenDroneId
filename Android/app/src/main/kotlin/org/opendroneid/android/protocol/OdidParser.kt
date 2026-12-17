/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decodes ASTM F3411 / ASD-STAN prEN 4709-002 Remote ID messages.
 *
 * Every message is [MESSAGE_SIZE] bytes, little-endian, and starts with a header byte: the
 * message type in the high four bits and the protocol version in the low four bits. A message
 * pack (type 0xF) holds up to [MAX_MESSAGES_IN_PACK] of them.
 */
object OdidParser {
    const val MESSAGE_SIZE = 25
    const val MAX_MESSAGES_IN_PACK = 9
    const val UAS_ID_SIZE = 20
    const val TEXT_SIZE = 23

    private const val TYPE_BASIC_ID = 0
    private const val TYPE_LOCATION = 1
    private const val TYPE_AUTH = 2
    private const val TYPE_SELF_ID = 3
    private const val TYPE_SYSTEM = 4
    private const val TYPE_OPERATOR_ID = 5
    private const val TYPE_MESSAGE_PACK = 0xF
    private const val PACK_HEADER_SIZE = 3

    /**
     * Decodes the message at [offset], expanding a message pack into its messages. Returns an
     * empty list when nothing decodes. A pack's sub-messages that don't decode are skipped.
     */
    fun parseMessages(data: ByteArray, offset: Int = 0): List<OdidMessage> = when {
        holdsMessage(data, offset).not() -> emptyList()
        data.u8(offset) ushr 4 != TYPE_MESSAGE_PACK -> listOfNotNull(parseMessage(data, offset))
        else -> parsePack(data, offset)
    }

    /**
     * Decodes the single message at [offset]. Returns null for message packs, unknown message
     * types and buffers too short to hold a message.
     */
    fun parseMessage(data: ByteArray, offset: Int = 0): OdidMessage? =
        if (holdsMessage(data, offset)) {
            decode(
                ByteBuffer.wrap(data, offset, MESSAGE_SIZE).order(ByteOrder.LITTLE_ENDIAN),
                RawMessage(data.copyOfRange(offset, offset + MESSAGE_SIZE)),
            )
        } else {
            null
        }

    private fun holdsMessage(data: ByteArray, offset: Int): Boolean = offset >= 0 && data.size - offset >= MESSAGE_SIZE

    /** The pack header gives the message size and count; a pack whose header doesn't match its length decodes to nothing. */
    private fun parsePack(data: ByteArray, offset: Int): List<OdidMessage> {
        val messageSize = data.u8(offset + 1)
        val count = data.u8(offset + 2)
        val start = offset + PACK_HEADER_SIZE
        val isValid = messageSize == MESSAGE_SIZE &&
            count in 1..MAX_MESSAGES_IN_PACK &&
            data.size >= start + messageSize * count
        return if (isValid) (0 until count).mapNotNull { parseMessage(data, start + it * messageSize) } else emptyList()
    }

    private fun decode(buf: ByteBuffer, source: RawMessage): OdidMessage? {
        val header = buf.u8()
        val version = header and 0x0F
        return when (header ushr 4) {
            TYPE_BASIC_ID -> basicId(buf, version, source)
            TYPE_LOCATION -> location(buf, version, source)
            TYPE_AUTH -> authentication(buf, version, source)
            TYPE_SELF_ID -> selfId(buf, version, source)
            TYPE_SYSTEM -> system(buf, version, source)
            TYPE_OPERATOR_ID -> operatorId(buf, version, source)
            else -> null
        }
    }

    private fun basicId(buf: ByteBuffer, version: Int, source: RawMessage): BasicId {
        val types = buf.u8()
        val idType = IdType.fromCode(types ushr 4)
        val raw = buf.bytes(UAS_ID_SIZE)
        val uasId = when (idType) {
            IdType.SERIAL_NUMBER, IdType.CAA_REGISTRATION_ID -> decodeAscii(raw)
            // A UTM-assigned ID is a 128-bit UUID; the remaining four bytes are padding.
            IdType.UTM_ASSIGNED_ID -> raw.copyOf(16).toHex()
            IdType.SPECIFIC_SESSION_ID -> raw.toHex()
            IdType.NONE -> null
        }
        return BasicId(version, idType, UaType.fromCode(types and 0x0F), uasId, raw.toHex(), source)
    }

    private fun location(buf: ByteBuffer, version: Int, source: RawMessage): Location {
        val flags = buf.u8()
        val eastWestSegment = flags and 0x02 != 0
        val speedMultiplier = flags and 0x01 != 0
        val directionRaw = buf.u8()
        val speedRaw = buf.u8()
        val verticalSpeedRaw = buf.get().toInt() // signed
        val latitude = buf.int
        val longitude = buf.int
        val altitudePressure = buf.u16()
        val altitudeGeodetic = buf.u16()
        val height = buf.u16()
        val accuracy = buf.u8()
        val baroSpeedAccuracy = buf.u8()
        val timestamp = buf.u16()
        val timeAccuracy = buf.u8() and 0x0F

        // Directions of 180 and above are sent as 0-179 with the east/west bit set; 361 means unknown.
        val direction = directionRaw + if (eastWestSegment) 180 else 0
        // 255 m/s (multiplier set, raw 255) means unknown.
        val speed = if (speedMultiplier) speedRaw * 0.75 + 255 * 0.25 else speedRaw * 0.25
        // 63 m/s means unknown.
        val verticalSpeed = verticalSpeedRaw * 0.5

        return Location(
            protocolVersion = version,
            status = OperationalStatus.fromCode(flags ushr 4),
            heightType = if (flags and 0x04 != 0) HeightType.ABOVE_GROUND else HeightType.ABOVE_TAKEOFF,
            directionDegrees = direction.takeIf { it <= 360 }?.toDouble(),
            speedHorizontalMps = speed.takeIf { it <= 254.25 },
            speedVerticalMps = verticalSpeed.takeIf { it in -62.0..62.0 },
            position = latLon(latitude, longitude),
            altitudePressureM = altitude(altitudePressure),
            altitudeGeodeticM = altitude(altitudeGeodetic),
            heightM = altitude(height),
            horizontalAccuracy = HorizontalAccuracy.fromCode(accuracy and 0x0F),
            verticalAccuracy = VerticalAccuracy.fromCode(accuracy ushr 4),
            baroAccuracy = VerticalAccuracy.fromCode(baroSpeedAccuracy ushr 4),
            speedAccuracy = SpeedAccuracy.fromCode(baroSpeedAccuracy and 0x0F),
            // At most one hour, in tenths of a second; 0xFFFF means unknown.
            timestampDeciseconds = timestamp.takeIf { it <= 36_000 },
            timeAccuracySeconds = timeAccuracy.takeIf { it > 0 }?.let { it * 0.1 },
            raw = source,
        )
    }

    private fun authentication(buf: ByteBuffer, version: Int, source: RawMessage): Authentication {
        val typeAndPage = buf.u8()
        val authType = AuthType.fromCode(typeAndPage ushr 4)
        val page = typeAndPage and 0x0F
        return if (page == 0) {
            authenticationPageZero(buf, version, authType, source)
        } else {
            Authentication(version, authType, page, null, null, null, buf.bytes(Authentication.PAGE_DATA_SIZE), source)
        }
    }

    private fun authenticationPageZero(
        buf: ByteBuffer,
        version: Int,
        authType: AuthType,
        source: RawMessage,
    ): Authentication {
        val lastPageIndex = buf.u8()
        val length = buf.u8()
        val timestamp = buf.u32()
        val data = buf.bytes(Authentication.PAGE_ZERO_DATA_SIZE)
        // See ODID_Auth_data in opendroneid-core-c: the length can't exceed what the pages hold.
        val capacity = Authentication.PAGE_ZERO_DATA_SIZE + lastPageIndex * Authentication.PAGE_DATA_SIZE
        val valid = lastPageIndex < Authentication.MAX_PAGES && length <= capacity
        return Authentication(
            protocolVersion = version,
            authType = authType,
            pageNumber = 0,
            lastPageIndex = lastPageIndex.takeIf { valid },
            length = length.takeIf { valid },
            timestamp = timestamp.takeIf { valid && it != 0L },
            pageData = data,
            raw = source,
        )
    }

    private fun selfId(buf: ByteBuffer, version: Int, source: RawMessage): SelfId {
        val type = buf.u8()
        return SelfId(version, DescriptionType.fromCode(type), type, decodeText(buf.bytes(TEXT_SIZE)), source)
    }

    private fun system(buf: ByteBuffer, version: Int, source: RawMessage): SystemInfo {
        val flags = buf.u8()
        val classification = ClassificationType.fromCode((flags ushr 2) and 0x07)
        val latitude = buf.int
        val longitude = buf.int
        val areaCount = buf.u16()
        val areaRadius = buf.u8() * 10
        val areaCeiling = buf.u16()
        val areaFloor = buf.u16()
        val categoryAndClass = buf.u8()
        val operatorAltitude = buf.u16()
        val timestamp = buf.u32()
        val isEu = classification == ClassificationType.EU
        return SystemInfo(
            protocolVersion = version,
            operatorLocationType = OperatorLocationType.fromCode(flags and 0x03),
            classificationType = classification,
            operatorPosition = latLon(latitude, longitude),
            areaCount = areaCount,
            areaRadiusM = areaRadius,
            areaCeilingM = altitude(areaCeiling),
            areaFloorM = altitude(areaFloor),
            euCategory = if (isEu) EuCategory.fromCode(categoryAndClass ushr 4) else EuCategory.UNDECLARED,
            euClass = if (isEu) EuClass.fromCode(categoryAndClass and 0x0F) else EuClass.UNDECLARED,
            operatorAltitudeGeoM = altitude(operatorAltitude),
            timestamp = timestamp.takeIf { it != 0L },
            raw = source,
        )
    }

    private fun operatorId(buf: ByteBuffer, version: Int, source: RawMessage): OperatorId =
        OperatorId(version, buf.u8(), decodeText(buf.bytes(UAS_ID_SIZE)), source)

    /** Both zero means unknown, as does anything outside the valid range. */
    private fun latLon(latitude: Int, longitude: Int): LatLon? =
        LatLon(latitude * 1e-7, longitude * 1e-7).takeIf {
            (latitude != 0 || longitude != 0) && it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0
        }

    /** Altitudes are sent in half metres offset by 1000 m; raw 0 (-1000 m) means unknown. */
    private fun altitude(raw: Int): Double? = (raw / 2.0 - 1000).takeIf { it > -1000.0 && it <= 31_767.0 }

    /**
     * Reads printable ASCII up to the first zero byte, for IDs that must match exactly. Returns
     * null when that text is empty or holds a non-printable byte.
     */
    internal fun decodeAscii(bytes: ByteArray): String? {
        val end = textEnd(bytes)
        val isPrintable = (0 until end).all { bytes.u8(it) in 0x20..0x7E }
        return if (isPrintable) String(bytes, 0, end, Charsets.US_ASCII).trimEnd().ifEmpty { null } else null
    }

    /**
     * Reads free text up to the first zero byte, for display. The standard allows only ASCII, but
     * a sender that puts UTF-8 or a stray byte in it shouldn't lose the whole text: the bytes are
     * read as UTF-8, and malformed sequences and control characters become U+FFFD. Returns null
     * when the text is empty.
     */
    internal fun decodeText(bytes: ByteArray): String? {
        val text = String(bytes, 0, textEnd(bytes), Charsets.UTF_8)
        return text.map { if (it.isISOControl()) REPLACEMENT_CHARACTER else it }
            .joinToString("").trimEnd().ifEmpty { null }
    }

    private const val REPLACEMENT_CHARACTER = '\uFFFD'

    private fun textEnd(bytes: ByteArray): Int = bytes.indexOf(0).let { if (it < 0) bytes.size else it }
}

internal fun ByteArray.u8(index: Int): Int = this[index].toInt() and 0xFF

internal fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it.toInt() and 0xFF) }

private fun ByteBuffer.u8(): Int = get().toInt() and 0xFF

private fun ByteBuffer.u16(): Int = short.toInt() and 0xFFFF

private fun ByteBuffer.u32(): Long = int.toLong() and 0xFFFF_FFFFL

private fun ByteBuffer.bytes(count: Int): ByteArray = ByteArray(count).also { get(it) }
