/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.scan

import org.opendroneid.android.protocol.BasicId
import org.opendroneid.android.protocol.Location
import org.opendroneid.android.protocol.OdidFrame
import org.opendroneid.android.protocol.OdidMessage
import org.opendroneid.android.protocol.toHex

/** The radio a broadcast arrived on. [logName] is the name the CSV log and the screens use. */
enum class Transport(val logName: String) {
    /** Bluetooth 4 legacy advertising, or Bluetooth 5 extended advertising on the 1M PHY. */
    BLUETOOTH_LEGACY("BT4"),

    /** Bluetooth 5 long range (LE Coded PHY). */
    BLUETOOTH_LONG_RANGE("BT5"),
    WIFI_BEACON("Beacon"),
    WIFI_NAN("NaN"),
}

/**
 * One Remote ID broadcast as a scanner heard it.
 *
 * @property address the sender's address on that radio: the Bluetooth MAC, the Wi-Fi BSSID, or
 *   the Wi-Fi Aware peer handle's hash. Bluetooth MACs are often random and change.
 * @property rssi signal strength in dBm; 0 when the radio doesn't report it (Wi-Fi Aware).
 * @property timestampNanos when it was received, in nanoseconds since boot.
 * @property payload the bytes as received, for the CSV log.
 * @property frame the decoded content; null when the bytes were tagged as Remote ID but didn't
 *   decode. Those are still logged, which helps when a drone is heard but not shown.
 */
class Sighting(
    val transport: Transport,
    val address: String,
    val rssi: Int,
    val timestampNanos: Long,
    val payload: ByteArray,
    val frame: OdidFrame?,
)

/**
 * One line for the debug log: transport, address, signal, and what each message says, such as
 * `BT4 AA:BB:CC:DD:EE:FF -61 dBm, counter 7: BasicId SERIAL_NUMBER 1581F5FJD239C00DH9K1, Location GROUND no position`.
 */
fun Sighting.summary(): String =
    "${transport.logName} $address $rssi dBm, " +
        (frame?.let { "counter ${it.counter}: " + it.messages.joinToString { message -> message.summary() } }
            ?: "did not decode: ${payload.toHex()}")

private fun OdidMessage.summary(): String = when (this) {
    is BasicId -> "BasicId $idType ${uasId ?: uasIdHex}"
    is Location -> "Location $status " + (position?.let { "${it.latitude},${it.longitude}" } ?: "no position")
    else -> javaClass.simpleName
}
