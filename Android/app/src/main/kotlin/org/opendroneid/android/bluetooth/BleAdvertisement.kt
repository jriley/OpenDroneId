package org.opendroneid.android.bluetooth

import org.opendroneid.android.protocol.BasicId
import org.opendroneid.android.protocol.IdType
import org.opendroneid.android.protocol.OdidFrames

/**
 * One Bluetooth LE advertisement, read into what the inventory uses, free of Android types.
 *
 * The [address] is the sender's current address, which is often random and changes every few
 * minutes. It is shown on screen and never logged above trace or stored.
 *
 * @property localName the advertised name; it can name the owner, so it is shown but never logged.
 * @property appearance the GAP appearance value (AD type 0x19): a category in bits 15 to 6.
 * @property txPowerDbm the transmit power the sender states, when it does.
 * @property manufacturerData the manufacturer-specific data by company ID, without the ID.
 * @property serviceUuids the 16-bit service UUIDs listed.
 * @property serviceData the data of 16-bit service UUIDs, by UUID.
 * @property remoteIdUasId the UAS ID of the Remote ID Basic ID message this carried, when it did.
 *   The drone's own broadcast ID: kept in memory for grouping and shown, never logged.
 */
class BleAdvertisement(
    val address: String,
    val rssiDbm: Int,
    val isConnectable: Boolean,
    val localName: String? = null,
    val appearance: Int? = null,
    val txPowerDbm: Int? = null,
    val manufacturerData: Map<Int, ByteArray> = emptyMap(),
    val serviceUuids: Set<Int> = emptySet(),
    val serviceData: Map<Int, ByteArray> = emptyMap(),
    val remoteIdUasId: String? = null,
) {
    /** Every 16-bit service UUID the advertisement mentions, listed or carrying data. */
    val services: Set<Int> get() = serviceUuids + serviceData.keys

    /**
     * This advertisement with what [later] from the same address adds: an advertisement and its scan
     * response arrive separately, each with part of the picture. The later signal and name win.
     */
    fun mergedWith(later: BleAdvertisement) = BleAdvertisement(
        address = later.address,
        rssiDbm = later.rssiDbm,
        isConnectable = later.isConnectable,
        localName = later.localName ?: localName,
        appearance = later.appearance ?: appearance,
        txPowerDbm = later.txPowerDbm ?: txPowerDbm,
        manufacturerData = manufacturerData + later.manufacturerData,
        serviceUuids = serviceUuids + later.serviceUuids,
        serviceData = serviceData + later.serviceData,
        remoteIdUasId = later.remoteIdUasId ?: remoteIdUasId,
    )
}

/**
 * Reads the AD structures of an advertising record: a length byte, a type byte, then the
 * data; repeated. A zero length, or a structure that runs past the end, ends the record.
 */
object BleAdvertisementParser {
    private const val SHORTENED_UUIDS_16 = 0x02
    private const val COMPLETE_UUIDS_16 = 0x03
    private const val SHORTENED_NAME = 0x08
    private const val COMPLETE_NAME = 0x09
    private const val TX_POWER = 0x0A
    private const val SERVICE_DATA_16 = 0x16
    private const val APPEARANCE = 0x19
    private const val MANUFACTURER = 0xFF

    private const val UUID_SIZE = 2
    private const val BYTE_MASK = 0xFF

    fun parse(address: String, rssiDbm: Int, isConnectable: Boolean, record: ByteArray): BleAdvertisement {
        val structures = structures(record).toList()
        fun dataOf(type: Int) = structures.filter { it.type == type }.map { it.data }
        val serviceData = dataOf(SERVICE_DATA_16).filter { it.size >= UUID_SIZE }.associate { littleEndian(it, 0) to it.copyOfRange(UUID_SIZE, it.size) }
        return BleAdvertisement(
            address = address,
            rssiDbm = rssiDbm,
            isConnectable = isConnectable,
            localName = (dataOf(COMPLETE_NAME) + dataOf(SHORTENED_NAME)).firstNotNullOfOrNull(::name),
            appearance = dataOf(APPEARANCE).firstOrNull()?.takeIf { it.size >= UUID_SIZE }?.let { littleEndian(it, 0) },
            txPowerDbm = dataOf(TX_POWER).firstOrNull()?.takeIf { it.isNotEmpty() }?.let { it[0].toInt() },
            manufacturerData = dataOf(MANUFACTURER).filter { it.size >= UUID_SIZE }.associate { littleEndian(it, 0) to it.copyOfRange(UUID_SIZE, it.size) },
            serviceUuids = (dataOf(SHORTENED_UUIDS_16) + dataOf(COMPLETE_UUIDS_16)).flatMap(::uuids).toSet(),
            serviceData = serviceData,
            remoteIdUasId = serviceData[OdidFrames.SERVICE_UUID_16]?.let(::uasId),
        )
    }

    private fun structures(record: ByteArray): Sequence<Structure> = sequence {
        var start = 0
        while (start < record.size) {
            val length = record[start].toInt() and BYTE_MASK
            if (length == 0 || start + length >= record.size) break
            yield(Structure(type = record[start + 1].toInt() and BYTE_MASK, data = record.copyOfRange(start + 2, start + 1 + length)))
            start += length + 1
        }
    }

    /** The ID of the first Basic ID message of a Remote ID broadcast, read by the Remote ID decoder; null for ID type None. */
    private fun uasId(serviceData: ByteArray): String? =
        OdidFrames.fromBleServiceData(serviceData)?.messages
            ?.filterIsInstance<BasicId>()
            ?.firstOrNull { it.idType != IdType.NONE }
            ?.let { it.uasId ?: it.uasIdHex }

    private fun name(data: ByteArray): String? = data.toString(Charsets.UTF_8).trim { it.isWhitespace() || it == '\u0000' }.ifEmpty { null }

    private fun uuids(data: ByteArray): List<Int> = (0..data.size - UUID_SIZE step UUID_SIZE).map { littleEndian(data, it) }

    private fun littleEndian(data: ByteArray, at: Int): Int = (data[at].toInt() and BYTE_MASK) or ((data[at + 1].toInt() and BYTE_MASK) shl Byte.SIZE_BITS)

    private class Structure(val type: Int, val data: ByteArray)
}
