package org.opendroneid.android.bluetooth

/** One AD structure: length, type, data. */
fun structure(type: Int, vararg data: Int): ByteArray = byteArrayOf((data.size + 1).toByte(), type.toByte()) + data.map { it.toByte() }.toByteArray()

/** Manufacturer data (AD type 0xFF) for [companyId], little-endian, then [data]. */
fun manufacturer(companyId: Int, vararg data: Int): ByteArray = structure(0xFF, companyId and 0xFF, companyId shr 8, *data)

/** 16-bit service data (AD type 0x16) for [uuid], little-endian, then [data]. */
fun serviceDataStructure(uuid: Int, vararg data: Int): ByteArray = structure(0x16, uuid and 0xFF, uuid shr 8, *data)

fun parse(vararg structures: ByteArray, address: String = "AA:BB:CC:DD:EE:01", rssi: Int = -60, isConnectable: Boolean = false): BleAdvertisement =
    BleAdvertisementParser.parse(address, rssi, isConnectable, structures.fold(ByteArray(0)) { acc, bytes -> acc + bytes })

/** An advertisement built directly, for the tests that don't need the bytes. */
fun advertisement(
    address: String = "AA:BB:CC:DD:EE:01",
    rssi: Int = -60,
    name: String? = null,
    manufacturerData: Map<Int, ByteArray> = emptyMap(),
    serviceUuids: Set<Int> = emptySet(),
    serviceData: Map<Int, ByteArray> = emptyMap(),
    appearance: Int? = null,
    isConnectable: Boolean = false,
) = BleAdvertisement(address, rssi, isConnectable, name, appearance, null, manufacturerData, serviceUuids, serviceData)

/** Apple's manufacturer data holding one Continuity message of [type]. */
fun appleMessage(type: Int, length: Int = 2): Map<Int, ByteArray> =
    mapOf(BleClassifier.APPLE to (byteArrayOf(type.toByte(), length.toByte()) + ByteArray(length)))
