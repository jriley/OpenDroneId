/*
 * Copyright (C) 2019 Intel Corporation
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 */
package org.opendroneid.android.protocol

/**
 * The 25 bytes a message was decoded from. The CSV log writes raw field values from these, as
 * the Java receiver did. Compared by content.
 */
class RawMessage(bytes: ByteArray) {
    private val bytes = bytes.copyOf()

    val size: Int get() = bytes.size

    fun u8(index: Int): Int = bytes.u8(index)

    /** The byte at [index] as a signed value, -128 to 127. */
    fun s8(index: Int): Int = bytes[index].toInt()

    fun u16(index: Int): Int = u8(index) or (u8(index + 1) shl 8)

    fun i32(index: Int): Int = u16(index) or (u16(index + 2) shl 16)

    fun u32(index: Int): Long = i32(index).toLong() and 0xFFFF_FFFFL

    fun copyOfRange(fromIndex: Int, toIndex: Int): ByteArray = bytes.copyOfRange(fromIndex, toIndex)

    fun toByteArray(): ByteArray = bytes.copyOf()

    override fun equals(other: Any?): Boolean = other is RawMessage && bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = bytes.contentHashCode()

    override fun toString(): String = bytes.toHex()
}
