package org.opendroneid.broadcast

/** What the Bluetooth transmitter is doing, in words for the screen, and how many advertisements it has sent. */
data class BluetoothStatus(val legacy: String = "stopped", val longRange: String = "stopped", val advertisements: Int = 0)

/** What the Wi-Fi Aware transmitter is doing, in words for the screen, and how many publishes it has sent. */
data class WifiAwareStatus(val state: String = "stopped", val publishes: Int = 0)
