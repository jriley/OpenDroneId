/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.log

import org.opendroneid.android.protocol.Authentication
import org.opendroneid.android.protocol.BasicId
import org.opendroneid.android.protocol.Location
import org.opendroneid.android.protocol.OdidMessage
import org.opendroneid.android.protocol.OperatorId
import org.opendroneid.android.protocol.RawMessage
import org.opendroneid.android.protocol.SelfId
import org.opendroneid.android.protocol.SystemInfo
import org.opendroneid.android.scan.Sighting

/**
 * The CSV log format of the Java receiver, column for column: the sighting's fields, the raw
 * payload in hex, then slots for two Basic IDs, one Location, one Self-ID, one System, one
 * Operator ID and the 16 authentication pages. Message fields are the raw values from the
 * message bytes, not decoded ones, and an empty slot is just its commas.
 *
 * Two differences from the Java log: text fields stop at the first zero byte instead of writing
 * the zero padding into the file, and a sighting that didn't decode gets empty slots instead of
 * the word "null".
 */
object CsvLogFormat {
    private const val DELIM = ","

    private val SIGHTING_FIELDS = listOf(
        "session", "timestamp (nanos)", "transportType", "macAddress", "msgVersion", "rssi", "payload",
    )
    private val BASIC_ID_FIELDS = listOf("idType", "uaType", "uasId")
    private val LOCATION_FIELDS = listOf(
        "status", "heightType", "EWDirection", "speedMult", "direction", "speedHori", "speedVert",
        "droneLat", "droneLon", "altitudePressure", "altitudeGeodetic", "height", "horizontalAccuracy",
        "verticalAccuracy", "baroAccuracy", "speedAccuracy", "timestamp", "timeAccuracy", "distance",
    )
    private val SELF_ID_FIELDS = listOf("descriptionType", "operationDescription")
    private val SYSTEM_FIELDS = listOf(
        "operatorLocationType", "classificationType", "operatorLatitude", "operatorLongitude",
        "areaCount", "areaRadius", "areaCeiling", "areaFloor", "category", "classValue",
        "operatorAltitudeGeo", "systemTimestamp",
    )
    private val OPERATOR_ID_FIELDS = listOf("operatorIdType", "operatorId")
    private val AUTH_FIELDS = listOf(
        "authType", "authDataPage", "authLastPageIndex", "authLength", "authTimestamp", "authData",
    )

    /** The header line, without a line break. */
    val header: String =
        SIGHTING_FIELDS.joinToString(DELIM) + DELIM +
            slot(BASIC_ID_FIELDS) + slot(BASIC_ID_FIELDS) + slot(LOCATION_FIELDS) + slot(SELF_ID_FIELDS) +
            slot(SYSTEM_FIELDS) + slot(OPERATOR_ID_FIELDS) + slot(AUTH_FIELDS).repeat(Authentication.MAX_PAGES)

    /**
     * One line for [sighting], without a line break. [distanceM] goes in the Location slot's
     * distance column; the Java receiver wrote 0.0 when it wasn't known.
     */
    fun row(session: Int, sighting: Sighting, distanceM: Float?): String =
        listOf(
            session,
            sighting.timestampNanos,
            sighting.transport.logName,
            sighting.address,
            sighting.frame?.protocolVersion ?: 0,
            sighting.rssi,
            hex(sighting.payload),
        ).joinToString(DELIM) + DELIM + messageColumns(sighting.frame?.messages.orEmpty(), distanceM ?: 0f)

    internal fun messageColumns(messages: List<OdidMessage>, distanceM: Float): String {
        val basicIds = messages.filterIsInstance<BasicId>()
        val auth = messages.filterIsInstance<Authentication>()
        return slotOrEmpty(basicIds.getOrNull(0)?.let(::basicId), BASIC_ID_FIELDS) +
            slotOrEmpty(basicIds.getOrNull(1)?.let(::basicId), BASIC_ID_FIELDS) +
            slotOrEmpty(messages.firstOrNull { it is Location }?.let { location(it.raw, distanceM) }, LOCATION_FIELDS) +
            slotOrEmpty(messages.firstOrNull { it is SelfId }?.let { text(it.raw, 1, 2, 25) }, SELF_ID_FIELDS) +
            slotOrEmpty(messages.firstOrNull { it is SystemInfo }?.let { system(it.raw) }, SYSTEM_FIELDS) +
            slotOrEmpty(messages.firstOrNull { it is OperatorId }?.let { text(it.raw, 1, 2, 22) }, OPERATOR_ID_FIELDS) +
            (0 until Authentication.MAX_PAGES).joinToString("") { page ->
                slotOrEmpty(auth.firstOrNull { it.pageNumber == page }?.let(::authentication), AUTH_FIELDS)
            }
    }

    private fun basicId(message: BasicId): List<Any> {
        val types = message.raw.s8(1)
        return listOf((types and 0xF0) shr 4, types and 0x0F, textField(message.raw.copyOfRange(2, 22)))
    }

    private fun location(raw: RawMessage, distanceM: Float): List<Any> {
        val flags = raw.s8(1)
        val accuracy = raw.s8(19)
        val baroSpeedAccuracy = raw.s8(20)
        val hasPosition = raw.i32(5) != 0 && raw.i32(9) != 0
        return listOf(
            (flags and 0xF0) shr 4,
            (flags and 0x04) shr 2,
            (flags and 0x02) shr 1,
            flags and 0x01,
            raw.u8(2),
            raw.u8(3),
            raw.s8(4),
            raw.i32(5),
            raw.i32(9),
            raw.u16(13),
            raw.u16(15),
            raw.u16(17),
            accuracy and 0x0F,
            (accuracy and 0xF0) shr 4,
            (baroSpeedAccuracy and 0xF0) shr 4,
            baroSpeedAccuracy and 0x0F,
            raw.u16(21),
            raw.u8(23) and 0x0F,
            if (hasPosition) distanceM else 0f,
        )
    }

    private fun system(raw: RawMessage): List<Any> {
        val flags = raw.s8(1)
        val categoryAndClass = raw.s8(17)
        return listOf(
            flags and 0x03,
            (flags and 0x1C) shr 2,
            raw.i32(2),
            raw.i32(6),
            raw.u16(10),
            raw.u8(12),
            raw.u16(13),
            raw.u16(15),
            (categoryAndClass and 0xF0) shr 4,
            categoryAndClass and 0x0F,
            raw.u16(18),
            raw.u32(20),
        )
    }

    /** A type byte at [typeIndex], then text from [from] up to [to]. */
    private fun text(raw: RawMessage, typeIndex: Int, from: Int, to: Int): List<Any> =
        listOf(raw.u8(typeIndex), textField(raw.copyOfRange(from, to)))

    /**
     * As the Java parser wrote it: page 0's header fields cleared when they don't fit together,
     * the length replaced by what the pages can hold, and the page's data placed at its offset
     * in the whole signature.
     */
    private fun authentication(message: Authentication): List<Any> {
        val raw = message.raw
        val page = message.pageNumber
        val data = ByteArray(Authentication.MAX_DATA_SIZE)
        val header = if (page == 0) {
            val lastPageIndex = raw.u8(2)
            val capacity = Authentication.PAGE_ZERO_DATA_SIZE + lastPageIndex * Authentication.PAGE_DATA_SIZE
            val valid = lastPageIndex < Authentication.MAX_PAGES && raw.u8(3) <= capacity
            if (valid) listOf(lastPageIndex, capacity, raw.u32(4)) else listOf(0, 0, 0L)
        } else {
            listOf(0, 0, 0L)
        }
        val offset = if (page == 0) 0 else Authentication.PAGE_ZERO_DATA_SIZE + (page - 1) * Authentication.PAGE_DATA_SIZE
        message.pageData.copyInto(data, offset)
        return listOf(raw.u8(1) shr 4, page) + header + hex(data)
    }

    private fun slot(fields: List<Any>): String = fields.joinToString("") { "$it$DELIM" }

    private fun slotOrEmpty(fields: List<Any>?, names: List<String>): String =
        fields?.let(::slot) ?: DELIM.repeat(names.size)

    private fun textField(bytes: ByteArray): String =
        String(bytes, 0, bytes.indexOf(0).let { if (it < 0) bytes.size else it }, Charsets.UTF_8)

    /** Each byte as two upper-case hex digits and a space, as the Java log wrote them. */
    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02X ".format(it.toInt() and 0xFF) }
}
