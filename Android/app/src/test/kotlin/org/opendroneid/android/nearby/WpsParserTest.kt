package org.opendroneid.android.nearby

import org.junit.Assert.assertEquals
import org.junit.Test

class WpsParserTest {
    private val wps = listOf(
        wpsText(0x1021, "Acme"),
        wpsText(0x1023, "RouterOne"),
        wpsText(0x1024, "R1-2000"),
        wpsText(0x1011, "Living room"),
        primaryDeviceType(category = 6, subCategory = 1),
    )

    private val expected = WpsInfo.Present(
        manufacturer = "Acme",
        modelName = "RouterOne",
        modelNumber = "R1-2000",
        deviceName = "Living room",
        primaryDeviceType = PrimaryDeviceType(category = 6, oui = 0x0050F204, subCategory = 1),
    )

    @Test
    fun `no WPS element is its own state`() {
        assertEquals(WpsInfo.None, WpsParser.parse(emptyList()))
        assertEquals(WpsInfo.None, WpsParser.parse(listOf(byteArrayOf(0x00, 0x50, 0xF2.toByte(), 0x02, 0x01))))
    }

    @Test
    fun `reads every attribute`() {
        assertEquals(expected, WpsParser.parse(listOf(wpsElement(*wps.toTypedArray()))))
    }

    @Test
    fun `a WPS element split across vendor elements is joined in order, even in the middle of an attribute`() {
        val whole = wpsElement(*wps.toTypedArray())
        val body = whole.copyOfRange(4, whole.size)
        val cut = body.size / 2
        val first = whole.copyOfRange(0, 4) + body.copyOfRange(0, cut)
        val second = whole.copyOfRange(0, 4) + body.copyOfRange(cut, body.size)

        assertEquals(expected, WpsParser.parse(listOf(first, byteArrayOf(0x00, 0x50, 0xF2.toByte(), 0x02), second)))
    }

    @Test
    fun `a truncated attribute ends the reading and keeps what came before`() {
        val truncated = wpsElement(wpsText(0x1021, "Acme"), wpsText(0x1023, "RouterOne")).dropLast(3).toByteArray()

        assertEquals(WpsInfo.Present(manufacturer = "Acme"), WpsParser.parse(listOf(truncated)))
    }

    @Test
    fun `a dangling attribute header does not crash`() {
        val dangling = wpsElement(wpsText(0x1021, "Acme")) + byteArrayOf(0x10, 0x23, 0x00)

        assertEquals(WpsInfo.Present(manufacturer = "Acme"), WpsParser.parse(listOf(dangling)))
    }

    @Test
    fun `a short primary device type is ignored`() {
        val element = wpsElement(wpsText(0x1021, "Acme"), wpsAttribute(0x1054, byteArrayOf(0x00, 0x06)))

        assertEquals(WpsInfo.Present(manufacturer = "Acme"), WpsParser.parse(listOf(element)))
    }

    @Test
    fun `an element with only the prefix is present but empty`() {
        assertEquals(WpsInfo.Present(), WpsParser.parse(listOf(wpsElement())))
    }

    @Test
    fun `text drops trailing zero bytes and decodes UTF-8`() {
        val element = wpsElement(wpsAttribute(0x1021, "Café".toByteArray() + byteArrayOf(0, 0)))

        assertEquals(WpsInfo.Present(manufacturer = "Café"), WpsParser.parse(listOf(element)))
    }
}
