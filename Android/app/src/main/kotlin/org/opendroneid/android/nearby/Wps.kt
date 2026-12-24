package org.opendroneid.android.nearby

/** What a network's Wi-Fi Protected Setup element says about the device. */
sealed interface WpsInfo {
    /** The beacon carries no WPS element. */
    data object None : WpsInfo

    /** A WPS element; an attribute it left out is empty. */
    data class Present(
        val manufacturer: String = "",
        val modelName: String = "",
        val modelNumber: String = "",
        val deviceName: String = "",
        val primaryDeviceType: PrimaryDeviceType = PrimaryDeviceType.Unspecified,
    ) : WpsInfo
}

/** The WPS Primary Device Type: a category, the registering organisation's OUI, and a subcategory. */
data class PrimaryDeviceType(val category: Int, val oui: Int, val subCategory: Int) {
    val isNetworkInfrastructure: Boolean get() = category == NETWORK_INFRASTRUCTURE

    val isGateway: Boolean get() = isNetworkInfrastructure && subCategory == GATEWAY

    companion object {
        /** The element didn't give one; no WPS category is 0. */
        val Unspecified = PrimaryDeviceType(0, 0, 0)

        private const val NETWORK_INFRASTRUCTURE = 6
        private const val GATEWAY = 4
    }
}

/**
 * Reads the WPS element out of a beacon's vendor-specific elements (OUI 00:50:F2, type 0x04).
 * Pure Kotlin over bytes, so it runs in JVM tests.
 */
object WpsParser {
    private const val MICROSOFT_OUI_0 = 0x00
    private const val MICROSOFT_OUI_1 = 0x50
    private const val MICROSOFT_OUI_2 = 0xF2
    private const val WPS_TYPE = 0x04
    private const val PREFIX_SIZE = 4
    private const val TLV_HEADER_SIZE = 4
    private const val PRIMARY_DEVICE_TYPE_SIZE = 8

    private const val MANUFACTURER = 0x1021
    private const val MODEL_NAME = 0x1023
    private const val MODEL_NUMBER = 0x1024
    private const val DEVICE_NAME = 0x1011
    private const val PRIMARY_DEVICE_TYPE = 0x1054

    /**
     * Joins the bodies of every WPS element in order, since one WPS element can be split across
     * several, and reads the attributes. A truncated or malformed attribute ends the reading;
     * what came before it is kept.
     *
     * @param vendorElements the bodies of the vendor elements: OUI, type, then the payload.
     */
    fun parse(vendorElements: List<ByteArray>): WpsInfo =
        vendorElements.filter(::isWps)
            .takeIf { it.isNotEmpty() }
            ?.let { elements -> elements.map { it.copyOfRange(PREFIX_SIZE, it.size) }.reduce(ByteArray::plus) }
            ?.let(::attributes)
            ?.let { found ->
                WpsInfo.Present(
                    manufacturer = found.text(MANUFACTURER),
                    modelName = found.text(MODEL_NAME),
                    modelNumber = found.text(MODEL_NUMBER),
                    deviceName = found.text(DEVICE_NAME),
                    primaryDeviceType = found[PRIMARY_DEVICE_TYPE]?.let(::primaryDeviceType) ?: PrimaryDeviceType.Unspecified,
                )
            } ?: WpsInfo.None

    private fun isWps(element: ByteArray): Boolean =
        element.size >= PREFIX_SIZE &&
            element.u8(0) == MICROSOFT_OUI_0 && element.u8(1) == MICROSOFT_OUI_1 &&
            element.u8(2) == MICROSOFT_OUI_2 && element.u8(3) == WPS_TYPE

    /** The attributes as type to value; the first of a repeated type wins. */
    private fun attributes(body: ByteArray): Map<Int, ByteArray> {
        val found = LinkedHashMap<Int, ByteArray>()
        var position = 0
        while (position + TLV_HEADER_SIZE <= body.size) {
            val end = position + TLV_HEADER_SIZE + body.u16(position + 2)
            if (end > body.size) break
            found.putIfAbsent(body.u16(position), body.copyOfRange(position + TLV_HEADER_SIZE, end))
            position = end
        }
        return found
    }

    private fun primaryDeviceType(value: ByteArray): PrimaryDeviceType? =
        value.takeIf { it.size >= PRIMARY_DEVICE_TYPE_SIZE }?.let {
            PrimaryDeviceType(
                category = it.u16(0),
                oui = (it.u16(2) shl Short.SIZE_BITS) or it.u16(4),
                subCategory = it.u16(6),
            )
        }

    private fun Map<Int, ByteArray>.text(type: Int): String = this[type]?.toString(Charsets.UTF_8)?.trimEnd('\u0000').orEmpty()

    private fun ByteArray.u8(index: Int): Int = this[index].toInt() and 0xFF

    private fun ByteArray.u16(index: Int): Int = (u8(index) shl Byte.SIZE_BITS) or u8(index + 1)
}
