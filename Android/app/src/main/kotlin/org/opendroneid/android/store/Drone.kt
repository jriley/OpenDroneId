/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.store

import org.opendroneid.android.protocol.Authentication
import org.opendroneid.android.protocol.AuthType
import org.opendroneid.android.protocol.BasicId
import org.opendroneid.android.protocol.IdType
import org.opendroneid.android.protocol.Location
import org.opendroneid.android.protocol.OdidMessage
import org.opendroneid.android.protocol.OperatorId
import org.opendroneid.android.protocol.SelfId
import org.opendroneid.android.protocol.SystemInfo
import org.opendroneid.android.scan.Transport

/** A message with the frame counter and the time it arrived in. */
data class Received<out T : OdidMessage>(val message: T, val counter: Int, val timestampNanos: Long)

/**
 * Everything known about one aircraft, merged across its addresses and radios.
 *
 * @property id stable for the life of the drone in the store; a merged drone keeps the lowest id.
 * @property basicIds up to two Basic ID messages of different ID types, first one first.
 * @property authPages the latest authentication message for each page number.
 * @property addresses every address the drone has been heard from.
 * @property distanceM distance from the receiver to the drone's last position, when both are known.
 */
data class Drone(
    val id: Long,
    val basicIds: List<Received<BasicId>> = emptyList(),
    val location: Received<Location>? = null,
    val authPages: Map<Int, Received<Authentication>> = emptyMap(),
    val selfId: Received<SelfId>? = null,
    val system: Received<SystemInfo>? = null,
    val operatorId: Received<OperatorId>? = null,
    val addresses: Set<String> = emptySet(),
    val lastAddress: String = "",
    val lastTransport: Transport = Transport.BLUETOOTH_LEGACY,
    val rssi: Int = 0,
    val protocolVersion: Int = 0,
    val firstSeenMillis: Long = 0,
    val lastSeenMillis: Long = 0,
    /** Time between the last two broadcasts heard. */
    val msgDeltaMillis: Long = 0,
    val lastTimestampNanos: Long = 0,
    val distanceM: Float? = null,
) {
    /** The broadcast IDs that identify this drone, as text (hex when the ID is not text). */
    val uasIds: List<String> get() = basicIds.mapNotNull { it.message.identityKey }

    /** The broadcast ID to show first, or null until a Basic ID with an ID arrives. */
    val primaryUasId: String? get() = uasIds.firstOrNull()

    /** The authentication pages put together, or null when none have arrived. */
    val authentication: AssembledAuthentication? get() = assembleAuthentication(authPages)
}

/**
 * A signature put together from its pages. Missing pages stay zero in [data].
 *
 * @property latest the most recent page, for its counter, timestamp and auth type.
 */
class AssembledAuthentication(
    val latest: Received<Authentication>,
    val authType: AuthType,
    val lastPageIndex: Int?,
    val length: Int?,
    val timestamp: Long?,
    val data: ByteArray,
)

/** The text that identifies a drone by this Basic ID, or null when the ID type is None. */
internal val BasicId.identityKey: String?
    get() = if (idType == IdType.NONE) null else uasId ?: uasIdHex

private fun assembleAuthentication(pages: Map<Int, Received<Authentication>>): AssembledAuthentication? =
    pages.values.maxByOrNull { it.timestampNanos }?.let { latest ->
        val pageZero = pages[0]?.message
        val data = ByteArray(Authentication.MAX_DATA_SIZE)
        pages.values.forEach { (page) ->
            val offset = if (page.pageNumber == 0) {
                0
            } else {
                Authentication.PAGE_ZERO_DATA_SIZE + (page.pageNumber - 1) * Authentication.PAGE_DATA_SIZE
            }
            page.pageData.copyInto(data, offset)
        }
        AssembledAuthentication(
            latest = latest,
            authType = latest.message.authType,
            lastPageIndex = pageZero?.lastPageIndex,
            length = pageZero?.length,
            timestamp = pageZero?.timestamp,
            data = data,
        )
    }
