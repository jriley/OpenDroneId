package org.opendroneid.android.protocol

import java.io.ByteArrayOutputStream

/** Writes little-endian primitives, to build test packets field by field. */
class TestBytes {
    private val out = ByteArrayOutputStream()

    fun u8(value: Int): TestBytes = apply { out.write(value and 0xFF) }

    fun u16(value: Int): TestBytes = apply { u8(value).u8(value ushr 8) }

    fun i32(value: Int): TestBytes = apply { u16(value).u16(value ushr 16) }

    fun u32(value: Long): TestBytes = i32(value.toInt())

    fun bytes(value: ByteArray): TestBytes = apply { out.write(value) }

    /** Writes [text] as ASCII, zero-padded to [size] bytes. */
    fun text(text: String, size: Int): TestBytes = bytes(text.toByteArray(Charsets.US_ASCII).copyOf(size))

    fun zeros(count: Int): TestBytes = bytes(ByteArray(count))

    fun build(): ByteArray = out.toByteArray()
}

fun bytes(block: TestBytes.() -> Unit): ByteArray = TestBytes().apply(block).build()

/** Header byte: message type in the high nibble, protocol version in the low nibble. */
fun header(type: Int, version: Int = 2) = (type shl 4) or version

/** A Basic ID message for serial number [serial], multirotor. */
fun basicIdMessage(serial: String = "1596F1234567890ABC") = bytes {
    u8(header(0))
    u8((1 shl 4) or 2) // ID type serial number, UA type helicopter or multirotor
    text(serial, 20)
    zeros(3)
}

/** A Location message with every field set to a known, valid value. */
fun locationMessage() = bytes {
    u8(header(1))
    u8((2 shl 4) or (1 shl 2) or (1 shl 1)) // airborne, height above ground, east/west bit set
    u8(10) // direction 10 + 180 = 190 degrees
    u8(40) // 40 * 0.25 = 10 m/s
    u8(-4) // -4 * 0.5 = -2 m/s
    i32(521_234_567) // 52.1234567
    i32(-13_456_789) // -1.3456789
    u16(2201) // 2201 / 2 - 1000 = 100.5 m
    u16(2210) // 105 m
    u16(2100) // 50 m
    u8((4 shl 4) or 10) // vertical < 10 m, horizontal < 10 m
    u8((3 shl 4) or 2) // baro < 25 m, speed < 3 m/s
    u16(12_345) // 1234.5 s past the hour
    u8(5) // 0.5 s
    zeros(1)
}

/** A message pack holding [messages]. */
fun messagePack(vararg messages: ByteArray, size: Int = 25, count: Int = messages.size) = bytes {
    u8(header(0xF))
    u8(size)
    u8(count)
    messages.forEach { bytes(it) }
}
