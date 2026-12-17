/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.opendroneid.android.data.AircraftObject
import org.opendroneid.android.data.AuthenticationData
import org.opendroneid.android.data.Connection
import org.opendroneid.android.data.Identification
import org.opendroneid.android.data.LocationData
import org.opendroneid.android.data.MessageData
import org.opendroneid.android.data.OperatorIdData
import org.opendroneid.android.data.SelfIdData
import org.opendroneid.android.data.SystemData
import org.opendroneid.android.protocol.BasicId
import org.opendroneid.android.protocol.IdType
import org.opendroneid.android.protocol.OdidMessage
import org.opendroneid.android.scan.Transport
import org.opendroneid.android.store.Drone
import org.opendroneid.android.store.Received
import java.util.concurrent.ConcurrentHashMap

/**
 * Temporary: copies the drone store into the Java screens' [AircraftObject]s, which hold their
 * state in LiveData. Step 4 of the port replaces those screens and deletes this class.
 *
 * Runs on the main thread, because LiveData.setValue must.
 */
class LegacyAircraftBridge(private val onAircraftSetChanged: Listener) {
    /** Called when aircraft are added or removed; changes to an aircraft go through its LiveData. */
    fun interface Listener {
        fun onAircraftSetChanged(aircraft: ConcurrentHashMap<Long, AircraftObject>)
    }

    /** The Java screens' aircraft, keyed by [Drone.id]. */
    val aircraft = ConcurrentHashMap<Long, AircraftObject>()
    private val applied = HashMap<Long, Drone>()

    /** Copies every change from [drones] until [scope] is cancelled. */
    fun follow(drones: StateFlow<List<Drone>>, scope: CoroutineScope): Job =
        scope.launch { drones.collect(::update) }

    fun update(drones: List<Drone>) {
        val ids = drones.map { it.id }.toSet()
        val removed = aircraft.keys.filter { it !in ids }
        removed.forEach {
            aircraft.remove(it)
            applied.remove(it)
        }
        val added = drones.filter { aircraft.containsKey(it.id).not() }.onEach { aircraft[it.id] = newAircraft(it.id) }
        drones.filter { applied[it.id] !== it }.forEach { drone ->
            apply(drone, aircraft.getValue(drone.id))
            applied[drone.id] = drone
        }
        if (removed.isNotEmpty() || added.isNotEmpty()) onAircraftSetChanged.onAircraftSetChanged(aircraft)
    }

    private fun newAircraft(id: Long) = AircraftObject(id).apply {
        connection.value = Connection().apply { firstSeen = System.currentTimeMillis() }
        identification1.value = Identification()
        identification2.value = Identification()
        location.value = LocationData()
        authentication.value = AuthenticationData()
        selfid.value = SelfIdData()
        system.value = SystemData()
        operatorid.value = OperatorIdData()
    }

    private fun apply(drone: Drone, ac: AircraftObject) {
        ac.connection.value = Connection().apply {
            rssi = drone.rssi
            transportType = drone.lastTransport.logName
            macAddress = if (drone.lastTransport == Transport.WIFI_NAN) "NaN ID: ${drone.lastAddress}" else drone.lastAddress
            lastSeen = drone.lastSeenMillis
            firstSeen = drone.firstSeenMillis
            msgDelta = drone.msgDeltaMillis
            setTimestamp(drone.lastTimestampNanos)
            setMsgVersion(drone.protocolVersion)
        }
        drone.basicIds.getOrNull(0)?.let { ac.identification1.value = identification(it) }
        drone.basicIds.getOrNull(1)?.let { ac.identification2.value = identification(it) }
        drone.location?.let { ac.location.value = location(it, drone.distanceM) }
        drone.authentication?.let { auth ->
            ac.authentication.value = AuthenticationData().apply {
                stamp(auth.latest)
                setAuthType(auth.authType.code)
                setAuthDataPage(auth.latest.message.pageNumber)
                setAuthLastPageIndex(auth.lastPageIndex ?: 0)
                setAuthLength(auth.length ?: 0)
                setAuthTimestamp(auth.timestamp ?: 0)
                setAuthData(auth.data)
            }
        }
        drone.selfId?.let {
            ac.selfid.value = SelfIdData().apply {
                stamp(it)
                setDescriptionType(it.message.descriptionTypeCode)
                setOperationDescription(asciiForJava(it.message.description))
            }
        }
        drone.system?.let { ac.system.value = system(it) }
        drone.operatorId?.let {
            ac.operatorid.value = OperatorIdData().apply {
                stamp(it)
                setOperatorIdType(it.message.operatorIdType)
                setOperatorId(asciiForJava(it.message.operatorId))
            }
        }
    }

    private fun identification(received: Received<BasicId>) = Identification().apply {
        val message = received.message
        stamp(received)
        setUaType(message.uaType.ordinal)
        setIdType(message.idType.code)
        // Text IDs without their zero padding, so the Java screens show them at their real length.
        setUasId(
            when (message.idType) {
                IdType.SERIAL_NUMBER, IdType.CAA_REGISTRATION_ID -> asciiForJava(message.uasId)
                else -> message.raw.copyOfRange(2, 22)
            },
        )
    }

    private fun location(received: Received<org.opendroneid.android.protocol.Location>, distanceM: Float?) =
        LocationData().apply {
            val message = received.message
            stamp(received)
            setStatus(message.status.ordinal)
            setHeightType(message.heightType.ordinal)
            setDirection(message.directionDegrees ?: 361.0)
            setSpeedHorizontal(message.speedHorizontalMps ?: 255.0)
            setSpeedVertical(message.speedVerticalMps ?: 63.0)
            setLatitude(message.position?.latitude ?: 0.0)
            setLongitude(message.position?.longitude ?: 0.0)
            setAltitudePressure(message.altitudePressureM ?: -1000.0)
            setAltitudeGeodetic(message.altitudeGeodeticM ?: -1000.0)
            setHeight(message.heightM ?: -1000.0)
            setHorizontalAccuracy(message.horizontalAccuracy.ordinal)
            setVerticalAccuracy(message.verticalAccuracy.ordinal)
            setBaroAccuracy(message.baroAccuracy.ordinal)
            setSpeedAccuracy(message.speedAccuracy.ordinal)
            setLocationTimestamp(message.timestampDeciseconds?.toDouble() ?: 0xFFFF.toDouble())
            setTimeAccuracy(message.timeAccuracySeconds ?: 0.0)
            setDistance(distanceM ?: 0f)
        }

    private fun system(received: Received<org.opendroneid.android.protocol.SystemInfo>) = SystemData().apply {
        val message = received.message
        stamp(received)
        setOperatorLocationType(message.operatorLocationType.ordinal)
        setClassificationType(message.classificationType.ordinal)
        setOperatorLatitude(message.operatorPosition?.latitude ?: 0.0)
        setOperatorLongitude(message.operatorPosition?.longitude ?: 0.0)
        setAreaCount(message.areaCount)
        setAreaRadius(message.areaRadiusM)
        setAreaCeiling(message.areaCeilingM ?: -1000.0)
        setAreaFloor(message.areaFloorM ?: -1000.0)
        setCategory(message.euCategory.ordinal)
        setClassValue(message.euClass.ordinal)
        setOperatorAltitudeGeo(message.operatorAltitudeGeoM ?: -1000.0)
        setSystemTimestamp(message.timestamp ?: 0)
    }

    private fun MessageData.stamp(received: Received<OdidMessage>) {
        setMsgCounter(received.counter)
        setTimestamp(received.timestampNanos)
        setMsgVersion(received.message.protocolVersion)
    }

    /**
     * The Java screens show "Invalid String" for any byte outside printable ASCII, so swap those
     * characters for '?' to keep the rest of the text visible.
     */
    private fun asciiForJava(text: String?): ByteArray =
        text.orEmpty().map { if (it.code in 0x20..0x7E) it else '?' }.joinToString("").toByteArray(Charsets.US_ASCII)
}
