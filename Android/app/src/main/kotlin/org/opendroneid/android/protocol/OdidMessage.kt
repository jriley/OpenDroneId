/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.protocol

/**
 * The newest Remote ID protocol version this decoder knows in full.
 *
 * 0 is ASTM F3411-19, 1 is ASD-STAN prEN 4709-002 P1, 2 is ASTM F3411-22. The standards add
 * fields without breaking older ones, so a newer version is still decoded; some of its fields
 * may be missing from the result.
 */
const val MAX_SUPPORTED_PROTOCOL_VERSION = 2

/** Seconds from the Unix epoch to 2019-01-01 00:00 UTC, the epoch Remote ID timestamps count from. */
const val REMOTE_ID_EPOCH_UNIX_SECONDS = 1_546_300_800L

/**
 * One decoded Remote ID message. Values the sender marked as unknown or that fall outside the
 * range the standard allows are null.
 */
sealed interface OdidMessage {
    /** The protocol version from the message header (its low four bits). */
    val protocolVersion: Int

    /** The bytes the message was decoded from. */
    val raw: RawMessage

    val isVersionSupported: Boolean get() = protocolVersion <= MAX_SUPPORTED_PROTOCOL_VERSION
}

data class LatLon(val latitude: Double, val longitude: Double)

/** Basic ID message (type 0): who the aircraft is. */
data class BasicId(
    override val protocolVersion: Int,
    val idType: IdType,
    val uaType: UaType,
    /**
     * The broadcast ID as text: ASCII for serial numbers and CAA registrations, hex for UTM and
     * session IDs. Null when the ID type is None or a text ID holds non-printable bytes.
     */
    val uasId: String?,
    /** All 20 ID bytes as upper-case hex, so an ID that does not decode as text can still be shown and matched. */
    val uasIdHex: String,
    override val raw: RawMessage,
) : OdidMessage

/** Location/Vector message (type 1): where the aircraft is and how it is moving. */
data class Location(
    override val protocolVersion: Int,
    val status: OperationalStatus,
    val heightType: HeightType,
    val directionDegrees: Double?,
    val speedHorizontalMps: Double?,
    val speedVerticalMps: Double?,
    val position: LatLon?,
    val altitudePressureM: Double?,
    val altitudeGeodeticM: Double?,
    /** Height above take-off or above ground, as [heightType] says. */
    val heightM: Double?,
    val horizontalAccuracy: HorizontalAccuracy,
    val verticalAccuracy: VerticalAccuracy,
    val baroAccuracy: VerticalAccuracy,
    val speedAccuracy: SpeedAccuracy,
    /** Tenths of a second since the start of the current UTC hour. */
    val timestampDeciseconds: Int?,
    val timeAccuracySeconds: Double?,
    override val raw: RawMessage,
) : OdidMessage

/**
 * Authentication message (type 2): one page of a signature that may span up to 16 pages.
 * Page 0 carries [lastPageIndex], [length] and [timestamp]; the other pages carry only data.
 */
class Authentication(
    override val protocolVersion: Int,
    val authType: AuthType,
    val pageNumber: Int,
    val lastPageIndex: Int?,
    /** Total signature length in bytes, as the sender states it. */
    val length: Int?,
    /** Seconds since 2019-01-01 UTC. */
    val timestamp: Long?,
    /** [PAGE_ZERO_DATA_SIZE] bytes on page 0, [PAGE_DATA_SIZE] bytes on every other page. */
    val pageData: ByteArray,
    override val raw: RawMessage,
) : OdidMessage {
    override fun equals(other: Any?): Boolean =
        other is Authentication &&
            protocolVersion == other.protocolVersion &&
            authType == other.authType &&
            pageNumber == other.pageNumber &&
            lastPageIndex == other.lastPageIndex &&
            length == other.length &&
            timestamp == other.timestamp &&
            pageData.contentEquals(other.pageData)

    override fun hashCode(): Int =
        listOf(protocolVersion, authType, pageNumber, lastPageIndex, length, timestamp)
            .hashCode() * 31 + pageData.contentHashCode()

    override fun toString(): String =
        "Authentication(v$protocolVersion, $authType, page=$pageNumber, last=$lastPageIndex, length=$length, timestamp=$timestamp, data=${pageData.toHex()})"

    companion object {
        const val MAX_PAGES = 16
        const val PAGE_ZERO_DATA_SIZE = 17
        const val PAGE_DATA_SIZE = 23
        const val MAX_DATA_SIZE = PAGE_ZERO_DATA_SIZE + (MAX_PAGES - 1) * PAGE_DATA_SIZE
    }
}

/** Self-ID message (type 3): free text from the operator about the flight. */
data class SelfId(
    override val protocolVersion: Int,
    val descriptionType: DescriptionType,
    /** The raw description type, kept because codes 3-255 are reserved or private use. */
    val descriptionTypeCode: Int,
    /** The description, with any byte that does not decode shown as U+FFFD. */
    val description: String?,
    override val raw: RawMessage,
) : OdidMessage

/** System message (type 4): operator position, operating area and EU classification. */
data class SystemInfo(
    override val protocolVersion: Int,
    val operatorLocationType: OperatorLocationType,
    val classificationType: ClassificationType,
    val operatorPosition: LatLon?,
    val areaCount: Int,
    val areaRadiusM: Int,
    val areaCeilingM: Double?,
    val areaFloorM: Double?,
    val euCategory: EuCategory,
    val euClass: EuClass,
    val operatorAltitudeGeoM: Double?,
    /** Seconds since 2019-01-01 UTC. */
    val timestamp: Long?,
    override val raw: RawMessage,
) : OdidMessage {
    val timestampUnixSeconds: Long? get() = timestamp?.let { it + REMOTE_ID_EPOCH_UNIX_SECONDS }
}

/** Operator ID message (type 5): the operator's registration ID. */
data class OperatorId(
    override val protocolVersion: Int,
    val operatorIdType: Int,
    /** The operator ID, with any byte that does not decode shown as U+FFFD. */
    val operatorId: String?,
    override val raw: RawMessage,
) : OdidMessage

enum class IdType(val code: Int) {
    NONE(0),
    SERIAL_NUMBER(1),
    CAA_REGISTRATION_ID(2),
    UTM_ASSIGNED_ID(3),
    SPECIFIC_SESSION_ID(4);

    companion object {
        fun fromCode(code: Int): IdType = entries.firstOrNull { it.code == code } ?: NONE
    }
}

/** The aircraft type; the codes are the enum's order, 0 to 15. */
enum class UaType {
    NONE,
    AEROPLANE,
    HELICOPTER_OR_MULTIROTOR,
    GYROPLANE,
    HYBRID_LIFT,
    ORNITHOPTER,
    GLIDER,
    KITE,
    FREE_BALLOON,
    CAPTIVE_BALLOON,
    AIRSHIP,
    FREE_FALL_PARACHUTE,
    ROCKET,
    TETHERED_POWERED_AIRCRAFT,
    GROUND_OBSTACLE,
    OTHER;

    companion object {
        fun fromCode(code: Int): UaType = entries.getOrElse(code) { NONE }
    }
}

enum class OperationalStatus {
    UNDECLARED,
    GROUND,
    AIRBORNE,
    EMERGENCY,
    REMOTE_ID_SYSTEM_FAILURE;

    companion object {
        fun fromCode(code: Int): OperationalStatus = entries.getOrElse(code) { UNDECLARED }
    }
}

enum class HeightType { ABOVE_TAKEOFF, ABOVE_GROUND }

/** Horizontal position accuracy; [boundM] is the upper bound in metres, null when unknown. */
enum class HorizontalAccuracy(val boundM: Double?) {
    UNKNOWN(null),
    UNDER_18_52_KM(18_520.0),
    UNDER_7_408_KM(7_408.0),
    UNDER_3_704_KM(3_704.0),
    UNDER_1_852_KM(1_852.0),
    UNDER_926_M(926.0),
    UNDER_555_6_M(555.6),
    UNDER_185_2_M(185.2),
    UNDER_92_6_M(92.6),
    UNDER_30_M(30.0),
    UNDER_10_M(10.0),
    UNDER_3_M(3.0),
    UNDER_1_M(1.0);

    companion object {
        fun fromCode(code: Int): HorizontalAccuracy = entries.getOrElse(code) { UNKNOWN }
    }
}

/** Vertical or barometric accuracy; [boundM] is the upper bound in metres, null when unknown. */
enum class VerticalAccuracy(val boundM: Double?) {
    UNKNOWN(null),
    UNDER_150_M(150.0),
    UNDER_45_M(45.0),
    UNDER_25_M(25.0),
    UNDER_10_M(10.0),
    UNDER_3_M(3.0),
    UNDER_1_M(1.0);

    companion object {
        fun fromCode(code: Int): VerticalAccuracy = entries.getOrElse(code) { UNKNOWN }
    }
}

/** Speed accuracy; [boundMps] is the upper bound in metres per second, null when unknown. */
enum class SpeedAccuracy(val boundMps: Double?) {
    UNKNOWN(null),
    UNDER_10_MPS(10.0),
    UNDER_3_MPS(3.0),
    UNDER_1_MPS(1.0),
    UNDER_0_3_MPS(0.3);

    companion object {
        fun fromCode(code: Int): SpeedAccuracy = entries.getOrElse(code) { UNKNOWN }
    }
}

enum class AuthType(val code: Int) {
    NONE(0),
    UAS_ID_SIGNATURE(1),
    OPERATOR_ID_SIGNATURE(2),
    MESSAGE_SET_SIGNATURE(3),
    NETWORK_REMOTE_ID(4),
    SPECIFIC_AUTHENTICATION(5),
    PRIVATE_USE_0XA(0xA),
    PRIVATE_USE_0XB(0xB),
    PRIVATE_USE_0XC(0xC),
    PRIVATE_USE_0XD(0xD),
    PRIVATE_USE_0XE(0xE),
    PRIVATE_USE_0XF(0xF);

    companion object {
        fun fromCode(code: Int): AuthType = entries.firstOrNull { it.code == code } ?: NONE
    }
}

enum class DescriptionType {
    TEXT,
    EMERGENCY,
    EXTENDED_STATUS,
    /** Codes 3 to 200. */
    RESERVED,
    /** Codes 201 to 255. */
    PRIVATE_USE;

    companion object {
        fun fromCode(code: Int): DescriptionType = when (code) {
            0 -> TEXT
            1 -> EMERGENCY
            2 -> EXTENDED_STATUS
            in 3..200 -> RESERVED
            else -> PRIVATE_USE
        }
    }
}

enum class OperatorLocationType {
    TAKE_OFF,
    LIVE_GNSS,
    FIXED,
    INVALID;

    companion object {
        fun fromCode(code: Int): OperatorLocationType = entries.getOrElse(code) { INVALID }
    }
}

enum class ClassificationType {
    UNDECLARED,
    EU;

    companion object {
        fun fromCode(code: Int): ClassificationType = if (code == 1) EU else UNDECLARED
    }
}

enum class EuCategory {
    UNDECLARED,
    OPEN,
    SPECIFIC,
    CERTIFIED;

    companion object {
        fun fromCode(code: Int): EuCategory = entries.getOrElse(code) { UNDECLARED }
    }
}

enum class EuClass {
    UNDECLARED,
    CLASS_0,
    CLASS_1,
    CLASS_2,
    CLASS_3,
    CLASS_4,
    CLASS_5,
    CLASS_6;

    companion object {
        fun fromCode(code: Int): EuClass = entries.getOrElse(code) { UNDECLARED }
    }
}
