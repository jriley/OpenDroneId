package org.opendroneid.android.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OdidParserTest {

    private fun parse(data: ByteArray): OdidMessage? = OdidParser.parseMessage(data)

    @Test
    fun `basic ID serial number decodes without zero padding`() {
        val id = parse(basicIdMessage()) as BasicId

        assertEquals(2, id.protocolVersion)
        assertEquals(IdType.SERIAL_NUMBER, id.idType)
        assertEquals(UaType.HELICOPTER_OR_MULTIROTOR, id.uaType)
        assertEquals("1596F1234567890ABC", id.uasId)
        assertEquals(40, id.uasIdHex.length)
    }

    @Test
    fun `basic ID with non-printable bytes has no text ID but keeps the hex`() {
        val data = bytes {
            u8(header(0)); u8(1 shl 4)
            bytes(byteArrayOf(0x41, 0x07, 0x42)); zeros(17); zeros(3)
        }

        val id = parse(data) as BasicId

        assertNull(id.uasId)
        assertTrue(id.uasIdHex.startsWith("410742"))
    }

    @Test
    fun `basic ID UTM assigned ID is the 16 byte UUID in hex`() {
        val uuid = ByteArray(16) { (it + 1).toByte() }
        val data = bytes { u8(header(0)); u8(3 shl 4); bytes(uuid); zeros(4); zeros(3) }

        val id = parse(data) as BasicId

        assertEquals(IdType.UTM_ASSIGNED_ID, id.idType)
        assertEquals("0102030405060708090A0B0C0D0E0F10", id.uasId)
    }

    @Test
    fun `basic ID type none has no ID`() {
        val data = bytes { u8(header(0)); u8(0); zeros(23) }

        assertNull((parse(data) as BasicId).uasId)
    }

    @Test
    fun `location decodes every field`() {
        val loc = parse(locationMessage()) as Location

        assertEquals(OperationalStatus.AIRBORNE, loc.status)
        assertEquals(HeightType.ABOVE_GROUND, loc.heightType)
        assertEquals(190.0, loc.directionDegrees!!, 0.0)
        assertEquals(10.0, loc.speedHorizontalMps!!, 0.0)
        assertEquals(-2.0, loc.speedVerticalMps!!, 0.0)
        assertEquals(52.1234567, loc.position!!.latitude, 1e-9)
        assertEquals(-1.3456789, loc.position!!.longitude, 1e-9)
        assertEquals(100.5, loc.altitudePressureM!!, 0.0)
        assertEquals(105.0, loc.altitudeGeodeticM!!, 0.0)
        assertEquals(50.0, loc.heightM!!, 0.0)
        assertEquals(HorizontalAccuracy.UNDER_10_M, loc.horizontalAccuracy)
        assertEquals(VerticalAccuracy.UNDER_10_M, loc.verticalAccuracy)
        assertEquals(VerticalAccuracy.UNDER_25_M, loc.baroAccuracy)
        assertEquals(SpeedAccuracy.UNDER_3_MPS, loc.speedAccuracy)
        assertEquals(12_345, loc.timestampDeciseconds)
        assertEquals(0.5, loc.timeAccuracySeconds!!, 1e-9)
    }

    @Test
    fun `location speed multiplier uses the coarse scale`() {
        val data = locationMessage().also {
            it[1] = (it[1].toInt() or 0x01).toByte()
            it[3] = 100
        }

        assertEquals(138.75, (parse(data) as Location).speedHorizontalMps!!, 1e-9)
    }

    @Test
    fun `location unknown values are null`() {
        val data = bytes {
            u8(header(1))
            u8((1 shl 1) or 1) // east/west bit and speed multiplier set
            u8(181) // 181 + 180 = 361, unknown direction
            u8(255) // 255 m/s, unknown speed
            u8(126) // 63 m/s, unknown vertical speed
            i32(0); i32(0) // unknown position
            u16(0); u16(0); u16(0) // -1000 m, unknown altitudes
            u8(0); u8(0)
            u16(0xFFFF) // unknown timestamp
            u8(0) // unknown time accuracy
            zeros(1)
        }

        val loc = parse(data) as Location

        assertEquals(OperationalStatus.UNDECLARED, loc.status)
        assertNull(loc.directionDegrees)
        assertNull(loc.speedHorizontalMps)
        assertNull(loc.speedVerticalMps)
        assertNull(loc.position)
        assertNull(loc.altitudePressureM)
        assertNull(loc.altitudeGeodeticM)
        assertNull(loc.heightM)
        assertEquals(HorizontalAccuracy.UNKNOWN, loc.horizontalAccuracy)
        assertNull(loc.timestampDeciseconds)
        assertNull(loc.timeAccuracySeconds)
    }

    @Test
    fun `location out of range latitude is null`() {
        val data = locationMessage().also {
            // 95 degrees
            val raw = 950_000_000
            repeat(4) { i -> it[5 + i] = (raw ushr (8 * i)).toByte() }
        }

        assertNull((parse(data) as Location).position)
    }

    @Test
    fun `authentication page zero carries the header fields`() {
        val signature = ByteArray(17) { it.toByte() }
        val data = bytes {
            u8(header(2)); u8((1 shl 4) or 0) // UAS ID signature, page 0
            u8(2); u8(60); u32(123_456L); bytes(signature)
        }

        val auth = parse(data) as Authentication

        assertEquals(AuthType.UAS_ID_SIGNATURE, auth.authType)
        assertEquals(0, auth.pageNumber)
        assertEquals(2, auth.lastPageIndex)
        assertEquals(60, auth.length)
        assertEquals(123_456L, auth.timestamp)
        assertArrayEquals(signature, auth.pageData)
    }

    @Test
    fun `authentication page zero with a length larger than its pages is cleared`() {
        // One page holds 17 bytes; 40 can't fit.
        val data = bytes { u8(header(2)); u8(1 shl 4); u8(0); u8(40); u32(1L); zeros(17) }

        val auth = parse(data) as Authentication

        assertNull(auth.lastPageIndex)
        assertNull(auth.length)
        assertNull(auth.timestamp)
    }

    @Test
    fun `authentication later pages carry 23 bytes of data`() {
        val chunk = ByteArray(23) { (100 + it).toByte() }
        val data = bytes { u8(header(2)); u8((3 shl 4) or 2); bytes(chunk) }

        val auth = parse(data) as Authentication

        assertEquals(AuthType.MESSAGE_SET_SIGNATURE, auth.authType)
        assertEquals(2, auth.pageNumber)
        assertNull(auth.lastPageIndex)
        assertArrayEquals(chunk, auth.pageData)
    }

    @Test
    fun `self ID decodes the description`() {
        val data = bytes { u8(header(3)); u8(0); text("Survey flight", 23); zeros(1) }

        val selfId = parse(data) as SelfId

        assertEquals(DescriptionType.TEXT, selfId.descriptionType)
        assertEquals("Survey flight", selfId.description)
    }

    @Test
    fun `self ID keeps UTF-8 text the standard does not allow`() {
        val text = "Survey 50°N".toByteArray(Charsets.UTF_8)
        val data = bytes { u8(header(3)); u8(0); bytes(text.copyOf(23)); zeros(1) }

        assertEquals("Survey 50°N", (parse(data) as SelfId).description)
    }

    @Test
    fun `self ID replaces bytes that do not decode instead of dropping the text`() {
        val data = bytes {
            u8(header(3)); u8(0)
            bytes(byteArrayOf(0x41, 0x07, 0x42, 0xFF.toByte(), 0x43)); zeros(18); zeros(1)
        }

        assertEquals("A\uFFFDB\uFFFDC", (parse(data) as SelfId).description)
    }

    @Test
    fun `operator ID replaces bytes that do not decode instead of dropping the text`() {
        val data = bytes {
            u8(header(5)); u8(0)
            bytes(byteArrayOf(0x46, 0x49, 0x4E, 0x01)); zeros(16); zeros(3)
        }

        assertEquals("FIN\uFFFD", (parse(data) as OperatorId).operatorId)
    }

    @Test
    fun `self ID reserved and private use types keep their code`() {
        val reserved = bytes { u8(header(3)); u8(50); zeros(24) }
        val private = bytes { u8(header(3)); u8(220); zeros(24) }

        assertEquals(DescriptionType.RESERVED, (parse(reserved) as SelfId).descriptionType)
        assertEquals(50, (parse(reserved) as SelfId).descriptionTypeCode)
        assertEquals(DescriptionType.PRIVATE_USE, (parse(private) as SelfId).descriptionType)
    }

    @Test
    fun `system decodes the operator and EU classification`() {
        val data = bytes {
            u8(header(4))
            u8((1 shl 2) or 1) // EU classification, live GNSS operator location
            i32(521_000_000); i32(-13_000_000)
            u16(3); u8(5) // 3 aircraft, 50 m radius
            u16(2400); u16(2000) // ceiling 200 m, floor 0 m
            u8((1 shl 4) or 2) // open category, class 1
            u16(2010) // 5 m
            u32(100_000L)
            zeros(1)
        }

        val system = parse(data) as SystemInfo

        assertEquals(OperatorLocationType.LIVE_GNSS, system.operatorLocationType)
        assertEquals(ClassificationType.EU, system.classificationType)
        assertEquals(52.1, system.operatorPosition!!.latitude, 1e-9)
        assertEquals(3, system.areaCount)
        assertEquals(50, system.areaRadiusM)
        assertEquals(200.0, system.areaCeilingM!!, 0.0)
        assertEquals(0.0, system.areaFloorM!!, 0.0)
        assertEquals(EuCategory.OPEN, system.euCategory)
        assertEquals(EuClass.CLASS_1, system.euClass)
        assertEquals(5.0, system.operatorAltitudeGeoM!!, 0.0)
        assertEquals(100_000L + REMOTE_ID_EPOCH_UNIX_SECONDS, system.timestampUnixSeconds)
    }

    @Test
    fun `system category and class are undeclared outside the EU classification`() {
        val data = bytes {
            u8(header(4)); u8(0); i32(0); i32(0); u16(0); u8(0); u16(0); u16(0)
            u8((1 shl 4) or 2); u16(0); u32(0L); zeros(1)
        }

        val system = parse(data) as SystemInfo

        assertEquals(EuCategory.UNDECLARED, system.euCategory)
        assertEquals(EuClass.UNDECLARED, system.euClass)
        assertNull(system.timestamp)
    }

    @Test
    fun `operator ID decodes`() {
        val data = bytes { u8(header(5)); u8(0); text("FIN87astrdge12k8", 20); zeros(3) }

        val operator = parse(data) as OperatorId

        assertEquals(0, operator.operatorIdType)
        assertEquals("FIN87astrdge12k8", operator.operatorId)
    }

    @Test
    fun `unknown message type is null`() {
        assertNull(parse(bytes { u8(header(6)); zeros(24) }))
    }

    @Test
    fun `buffer shorter than a message is null`() {
        assertNull(parse(basicIdMessage().copyOf(24)))
        assertTrue(OdidParser.parseMessages(basicIdMessage().copyOf(24)).isEmpty())
    }

    @Test
    fun `newer protocol versions still decode but are flagged`() {
        val data = basicIdMessage().also { it[0] = header(0, version = 3).toByte() }

        val id = parse(data) as BasicId

        assertEquals("1596F1234567890ABC", id.uasId)
        assertFalse(id.isVersionSupported)
    }

    @Test
    fun `message pack expands into its messages`() {
        val messages = OdidParser.parseMessages(messagePack(basicIdMessage(), locationMessage()))

        assertEquals(2, messages.size)
        assertTrue(messages[0] is BasicId)
        assertTrue(messages[1] is Location)
    }

    @Test
    fun `message pack skips a sub-message that does not decode`() {
        val unknown = bytes { u8(header(6)); zeros(24) }

        val messages = OdidParser.parseMessages(messagePack(unknown, basicIdMessage()))

        assertEquals(1, messages.size)
        assertTrue(messages[0] is BasicId)
    }

    @Test
    fun `truncated or malformed message packs decode to nothing`() {
        val truncated = messagePack(basicIdMessage(), locationMessage(), count = 3)
        val wrongSize = messagePack(basicIdMessage(), size = 24)
        val empty = messagePack(basicIdMessage(), count = 0)

        assertTrue(OdidParser.parseMessages(truncated).isEmpty())
        assertTrue(OdidParser.parseMessages(wrongSize).isEmpty())
        assertTrue(OdidParser.parseMessages(empty).isEmpty())
    }

    @Test
    fun `a pack is not decoded as a single message`() {
        assertNull(parse(messagePack(basicIdMessage())))
    }
}
