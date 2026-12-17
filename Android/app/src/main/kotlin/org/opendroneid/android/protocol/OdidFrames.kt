/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.protocol

/**
 * What one broadcast carried: the sender's message counter and the messages, with any message
 * pack already expanded. [protocolVersion] is the outer message's version: the pack's own
 * header for a message pack.
 */
data class OdidFrame(val counter: Int, val messages: List<OdidMessage>, val protocolVersion: Int)

/**
 * Reads [OdidFrame]s from each transport's wrapping. Each transport puts a one-byte message
 * counter in front of a single message (Bluetooth 4 legacy advertising) or a message pack
 * (Bluetooth 5 extended advertising, Wi-Fi beacon, Wi-Fi Aware). Each function returns null
 * when the bytes are not Remote ID or nothing in them decodes.
 */
object OdidFrames {
    /** 16-bit Bluetooth service UUID assigned to ASTM International for Remote ID. */
    const val SERVICE_UUID_16 = 0xFFFA

    /** Application code following the service UUID: 0x0D means Open Drone ID. */
    const val APP_CODE = 0x0D

    /** Bluetooth AD type "Service Data - 16-bit UUID". */
    const val AD_TYPE_SERVICE_DATA_16 = 0x16

    /** Wi-Fi information element ID for vendor-specific elements. */
    const val WIFI_VENDOR_SPECIFIC_ELEMENT_ID = 221

    /** The ASD-STAN OUI that marks a Remote ID vendor element, followed by [WIFI_VENDOR_TYPE]. */
    private val WIFI_OUI = intArrayOf(0xFA, 0x0B, 0xBC)
    const val WIFI_VENDOR_TYPE = 0x0D

    /**
     * Reads the service data Android returns for UUID [SERVICE_UUID_16]
     * (`ScanRecord.getServiceData`): the app code, the counter, then the message or pack.
     */
    fun fromBleServiceData(serviceData: ByteArray): OdidFrame? =
        if (serviceData.isNotEmpty() && serviceData.u8(0) == APP_CODE) frame(serviceData, counterIndex = 1) else null

    /**
     * Reads a raw Bluetooth advertisement (`ScanRecord.getBytes`) by walking its AD structures,
     * so the Remote ID service data is found wherever it sits, including after a flags item.
     */
    fun fromBleAdvertisement(advertisement: ByteArray): OdidFrame? =
        adStructures(advertisement)
            .firstOrNull(::isRemoteIdServiceData)
            ?.let { fromBleServiceData(it.copyOfRange(3, it.size)) }

    /**
     * Each AD structure's bytes after its length byte: the AD type, then its data. Stops at zero
     * padding (a length of 0) or at a structure whose length runs past the end.
     */
    private fun adStructures(advertisement: ByteArray): Sequence<ByteArray> =
        generateSequence(0) { it + 1 + advertisement.u8(it) }
            .takeWhile {
                it < advertisement.size &&
                    advertisement.u8(it) != 0 &&
                    it + 1 + advertisement.u8(it) <= advertisement.size
            }
            .map { advertisement.copyOfRange(it + 1, it + 1 + advertisement.u8(it)) }

    /** Service data for [SERVICE_UUID_16]: AD type, then the UUID, little-endian. */
    private fun isRemoteIdServiceData(structure: ByteArray): Boolean =
        structure.size >= 3 &&
            structure.u8(0) == AD_TYPE_SERVICE_DATA_16 &&
            (structure.u8(1) or (structure.u8(2) shl 8)) == SERVICE_UUID_16

    /**
     * Reads the body of a Wi-Fi vendor-specific information element, without its ID and length
     * bytes (what `ScanResult.InformationElement.getBytes` returns): the OUI, the vendor type,
     * the counter, then the message pack.
     */
    fun fromWifiVendorElement(element: ByteArray): OdidFrame? =
        if (isWifiRemoteIdElement(element)) frame(element, counterIndex = WIFI_COUNTER_INDEX) else null

    /** Whether a vendor-specific element carries the Remote ID OUI and vendor type, whether or not it decodes. */
    fun isWifiRemoteIdElement(element: ByteArray): Boolean =
        element.size > WIFI_OUI.size &&
            WIFI_OUI.indices.all { element.u8(it) == WIFI_OUI[it] } &&
            element.u8(WIFI_OUI.size) == WIFI_VENDOR_TYPE

    /** Where a vendor element's message counter sits, after the OUI and vendor type. */
    const val WIFI_COUNTER_INDEX = 4

    /** Reads the service-specific info of a Wi-Fi Aware discovery: the counter, then the message pack. */
    fun fromNanServiceInfo(serviceInfo: ByteArray): OdidFrame? = frame(serviceInfo, counterIndex = 0)

    /** [OdidParser.parseMessages] returns nothing when [data] ends before a whole message, so the counter byte is always there to read. */
    private fun frame(data: ByteArray, counterIndex: Int): OdidFrame? =
        OdidParser.parseMessages(data, counterIndex + 1)
            .takeIf { it.isNotEmpty() }
            ?.let { OdidFrame(data.u8(counterIndex), it, data.u8(counterIndex + 1) and 0x0F) }
}
