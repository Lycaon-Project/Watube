package com.watube.yard.player.parser

import okio.Buffer
import video_streaming.UmpPartId.UMPPartId

// region SABR Streaming
/**
 * A parser to read UMP data.
 *
 * Example:
 * ```
 * val bytes = byteArrayOf(20, 1, 42)
 * val parser = Parser(bytes)
 * val part = parser.readPart()
 * assert(part.type == UMPPartId.MEDIA_HEADER)
 * assert(part.data.readByteArray() == byteArrayOf(42))
 * ```
 *
 * Reading consumes [source]: its memory is given back part after part, and a part takes its bytes
 * over without a copy, so a response of several megabytes is held once.
 */
class UmpParser(private val source: Buffer) {
    constructor(bytes: ByteArray) : this(Buffer().write(bytes))

    /**
     * Reads a single byte from the buffer.
     *
     * Example:
     * ```
     * val bytes = byteArrayOf(20, 1, 42)
     * val parser = Parser(bytes)
     * val byte = parser.readByte() // returns 20
     * ```
     */
    private fun readByte(): UByte? {
        if (source.exhausted()) return null
        return source.readByte().toUByte()
    }

    /**
     * Reads `n` bytes from the buffer.
     *
     * Example:
     * ```
     * val bytes = byteArrayOf(20, 1, 42)
     * val parser = Parser(bytes)
     * val data = parser.readBytes(2) // holds byteArrayOf(20, 1)
     * ```
     */
    private fun readBytes(n: Int): Buffer? {
        // the size is read from the stream: negative once above 2 GiB
        if (n < 0 || n > source.size) return null
        return Buffer().also { source.readFully(it, n.toLong()) }
    }

    /**
     * Read a variable sized integer from the buffer.
     *
     * The implementation follows https://github.com/gsuberland/UMP_Format/blob/main/UMP_Format.md#variable-sized-integers
     *
     * Example:
     * ```
     * val bytes = byteArrayOf(0x80.toByte(), 0x01)
     * val parser = Parser(bytes)
     * val value = parser.readVarint() // returns 64
     * ```
     */
    fun readVarint(): UInt? {
        val prefix = readByte() ?: return null

        // decode the size from the first 5 bits
        // [0...4] bits corresponds to a size of 1...5 bytes
        //val varintSize = minOf(prefix.countLeadingZeroBits(), 4) + 1
        val varintSize = minOf(prefix.inv().countLeadingZeroBits(), 4) + 1


        var shift = 0
        var result = 0u

        if (varintSize != 5) {
            shift = 8 - varintSize
            // compute mask of prefix
            val mask = (1u shl shift) - 1u
            result = result or (prefix.toUInt() and mask)
        }

        for (i in 1 until varintSize) {
            val byte = readByte()?.toUInt() ?: return null
            result = result or (byte shl shift)
            shift += 8
        }

        return result
    }

    /**
     * Reads the remaining data of the buffer.
     *
     * Example:
     * ```
     * val bytes = byteArrayOf(0x80.toByte(), 0x01)
     * val parser = Parser(bytes)
     * parser.readBytes(1)
     * val remaining = parser.data() // returns byteArrayOf(0x01)
     * ```
     */
    fun data(): ByteArray = source.readByteArray()

    /**
     * Read a single [Part].
     *
     * Each part consist of a type (identified via a [UMPPartId]) and some data.
     *
     * https://github.com/davidzeng0/innertube/blob/main/googlevideo/ump.md#high-level-structure
     *
     * Example:
     * ```
     * val bytes = byteArrayOf(20, 1, 42)
     * val parser = Parser(bytes)
     * val part = parser.readPart()
     * // part.type == UMPPartId.MEDIA_HEADER
     * // part.data.readByteArray() == byteArrayOf(42)
     * ```
     */
    fun readPart(): Part? {
        val ty = readVarint() ?: return null
        val umpType = UMPPartId.forNumber(ty.toInt()) ?: UMPPartId.UNKNOWN

        val size = readVarint() ?: return null
        val data = readBytes(size.toInt()) ?: return null

        return Part(umpType, data)
    }
}

/**
 * A single segment (part) of a UMP stream.
 *
 * Each part has an identifying type and may have associated data.
 */
data class Part(
    /**
     * Type of the part.
     *
     * Set to [UMPPartId.UNKNOWN] if the type could not be identified.
     */
    val type: UMPPartId,

    /**
     * Associated data of the part.
     *
     * May be empty. Reading it consumes it.
     */
    val data: Buffer
)
// endregion
