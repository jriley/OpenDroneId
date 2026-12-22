/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.store

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.opendroneid.android.protocol.Authentication
import org.opendroneid.android.protocol.BasicId
import org.opendroneid.android.protocol.LatLon
import org.opendroneid.android.protocol.Location
import org.opendroneid.android.protocol.OdidMessage
import org.opendroneid.android.protocol.OperatorId
import org.opendroneid.android.protocol.SelfId
import org.opendroneid.android.protocol.SystemInfo
import org.opendroneid.android.scan.Sighting
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private val logger = KotlinLogging.logger {}

/**
 * The drones currently in range, matched by broadcast ID.
 *
 * A sighting from an address the store hasn't seen starts a new drone. When a Basic ID arrives,
 * the drone is matched to any drone already known by that ID, and the two are merged. That
 * covers drones that change their Bluetooth address and drones heard on several radios.
 * Drones not heard for [expireAfterMillis] are dropped by [expire].
 *
 * Not thread-safe: call it from one thread, or one coroutine at a time. RemoteIdReceiver does so
 * through a single-threaded scope; making the store itself thread-safe is a listed follow-up.
 */
class DroneStore(
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val expireAfterMillis: Long = DEFAULT_EXPIRE_AFTER_MILLIS,
) {
    private val drones = LinkedHashMap<Long, Drone>()
    private val droneByAddress = HashMap<String, Long>()
    private val droneByUasId = HashMap<String, Long>()
    private var nextId = 1L

    private val _drones = MutableStateFlow<List<Drone>>(emptyList())

    /** Every drone in range, in the order they were first heard. */
    val state: StateFlow<List<Drone>> = _drones.asStateFlow()

    /**
     * Adds what [sighting] carried and returns the drone it belongs to, or null when the
     * sighting didn't decode. [receiver] is the phone's position, for the distance to the drone.
     */
    fun onSighting(sighting: Sighting, receiver: LatLon?): Drone? =
        sighting.frame?.let { frame ->
            val now = clockMillis()
            val ids = frame.messages.filterIsInstance<BasicId>().mapNotNull { it.identityKey }
            val target = resolve(sighting.address, ids, now)
            val updated = frame.messages.fold(target.heardFrom(sighting, frame.protocolVersion, now)) { drone, message ->
                drone.with(Received(message, frame.counter, sighting.timestampNanos), receiver)
            }
            droneByAddress[sighting.address] = updated.id
            updated.uasIds.forEach { droneByUasId[it] = updated.id }
            drones[updated.id] = updated
            publish()
            updated
        }

    /** Drops drones not heard for [expireAfterMillis]. */
    fun expire() {
        val cutoff = clockMillis() - expireAfterMillis
        val expired = drones.values.filter { it.lastSeenMillis < cutoff }.map { it.id }.toSet()
        if (expired.isNotEmpty()) {
            logger.info { "Dropping drones not heard for ${expireAfterMillis / 1000} s: ${expired.joinToString { "#$it" }}" }
            expired.forEach(drones::remove)
            droneByAddress.values.removeAll(expired)
            droneByUasId.values.removeAll(expired)
            publish()
        }
    }

    fun clear() {
        drones.clear()
        droneByAddress.clear()
        droneByUasId.clear()
        publish()
    }

    /**
     * The drone this sighting belongs to: the one known by its address or any of its IDs. When
     * those are different drones, they are the same aircraft, so they are merged into the
     * oldest.
     */
    private fun resolve(address: String, ids: List<String>, now: Long): Drone {
        val matches = (listOfNotNull(droneByAddress[address]) + ids.mapNotNull(droneByUasId::get))
            .distinct()
            .mapNotNull(drones::get)
            .sortedBy { it.id }
        return when (matches.size) {
            0 -> Drone(id = nextId++, firstSeenMillis = now, lastSeenMillis = now)
                .also { logger.info { "New drone #${it.id} from $address, IDs ${ids.ifEmpty { "not yet known" }}" } }
            1 -> matches.single()
            else -> matches.drop(1).fold(matches.first()) { into, from -> merge(into, from) }
        }
    }

    private fun merge(into: Drone, from: Drone): Drone {
        logger.info { "Drone #${from.id} is the same aircraft as #${into.id}; merging" }
        drones.remove(from.id)
        droneByAddress.repoint(from.id, into.id)
        droneByUasId.repoint(from.id, into.id)
        val newer = if (from.lastSeenMillis > into.lastSeenMillis) from else into
        return newer.copy(
            id = into.id,
            basicIds = (into.basicIds + from.basicIds).fold(emptyList<Received<BasicId>>(), ::withBasicId),
            location = newest(into.location, from.location),
            authPages = into.authPages + from.authPages.filter { (page, received) ->
                received.timestampNanos > (into.authPages[page]?.timestampNanos ?: Long.MIN_VALUE)
            },
            selfId = newest(into.selfId, from.selfId),
            system = newest(into.system, from.system),
            operatorId = newest(into.operatorId, from.operatorId),
            addresses = into.addresses + from.addresses,
            firstSeenMillis = minOf(into.firstSeenMillis, from.firstSeenMillis),
            distanceM = if (newer === from) from.distanceM ?: into.distanceM else into.distanceM ?: from.distanceM,
        )
    }

    private fun publish() {
        _drones.value = drones.values.toList()
    }

    companion object {
        const val DEFAULT_EXPIRE_AFTER_MILLIS = 120_000L
    }
}

/** Points every key that maps to [from] at [to]. (`HashMap.replaceAll` needs API 24.) */
private fun <K> MutableMap<K, Long>.repoint(from: Long, to: Long) =
    entries.forEach { if (it.value == from) it.setValue(to) }

private fun Drone.heardFrom(sighting: Sighting, protocolVersion: Int, now: Long): Drone =
    copy(
        addresses = addresses + sighting.address,
        lastAddress = sighting.address,
        lastTransport = sighting.transport,
        rssi = sighting.rssi,
        protocolVersion = protocolVersion,
        msgDeltaMillis = if (lastTimestampNanos == 0L) 0 else now - lastSeenMillis,
        lastSeenMillis = now,
        lastTimestampNanos = sighting.timestampNanos,
    )

@Suppress("UNCHECKED_CAST")
private fun Drone.with(received: Received<OdidMessage>, receiver: LatLon?): Drone =
    when (val message = received.message) {
        is BasicId -> copy(basicIds = withBasicId(basicIds, received as Received<BasicId>))
        is Location -> copy(
            location = received as Received<Location>,
            distanceM = message.position?.let { position -> receiver?.let { distanceMeters(it, position) } } ?: distanceM,
        )
        is Authentication -> copy(authPages = authPages + (message.pageNumber to received as Received<Authentication>))
        is SelfId -> copy(selfId = received as Received<SelfId>)
        is SystemInfo -> copy(system = received as Received<SystemInfo>)
        is OperatorId -> copy(operatorId = received as Received<OperatorId>)
    }

/**
 * Keeps up to two Basic IDs of different ID types, as the Java receiver did: a new message
 * replaces the one of its type, fills a free slot, or is dropped.
 */
private fun withBasicId(current: List<Received<BasicId>>, received: Received<BasicId>): List<Received<BasicId>> {
    val sameType = current.indexOfFirst { it.message.idType == received.message.idType }
    return when {
        sameType >= 0 -> current.toMutableList().apply { set(sameType, received) }
        current.size < 2 -> current + received
        else -> current
    }
}

private fun <T : OdidMessage> newest(a: Received<T>?, b: Received<T>?): Received<T>? =
    listOfNotNull(a, b).maxByOrNull { it.timestampNanos }

private const val EARTH_RADIUS_M = 6_371_008.8

/** Great-circle distance; within about 0.5% of the WGS84 distance Android's Location gives. */
internal fun distanceMeters(a: LatLon, b: LatLon): Float {
    val lat1 = Math.toRadians(a.latitude)
    val lat2 = Math.toRadians(b.latitude)
    val dLat = lat2 - lat1
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val h = sin(dLat / 2).let { it * it } + cos(lat1) * cos(lat2) * sin(dLon / 2).let { it * it }
    return (2 * EARTH_RADIUS_M * asin(sqrt(h))).toFloat()
}
