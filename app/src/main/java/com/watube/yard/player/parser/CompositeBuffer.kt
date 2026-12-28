package com.watube.yard.player.parser

import kotlin.math.min

// region SABR Streaming
/**
 * A buffer that wraps multiple smaller contiguous buffers,
 * allowing to treat them, as if they were a single buffer.
 */
class CompositeBuffer(
    private val data: List<ByteArray>,
) {
    private var position: Int = 0

    /** Chunk being read, and where in it: a read resumes there instead of going over the list. */
    private var chunkIndex = 0
    private var chunkOffset = 0
    private val length = data.sumOf { it.size }

    /**
     * Returns the number of [Byte]s remaining in the buffer.
     */
    fun remaining() = length - position

    /**
     * Returns whether the buffer still has [Byte]s to read.
     */
    fun hasRemaining() = position != length

    /**
     * Transfers [length] bytes into [destination] starting at [offset].
     */
    @Throws(IndexOutOfBoundsException::class)
    fun read(destination: ByteArray, offset: Int, length: Int) {
        if (destination.size < offset + length) {
            throw IndexOutOfBoundsException("Destination buffer does not have enough space to hold ${offset + length} bytes" )
        }

        var bytesTransferred = 0
        while (bytesTransferred < length && chunkIndex < data.size) {
            val chunk = data[chunkIndex]
            val toCopy = min(chunk.size - chunkOffset, length - bytesTransferred)
            chunk.copyInto(destination, offset + bytesTransferred, chunkOffset, chunkOffset + toCopy)

            position += toCopy
            bytesTransferred += toCopy
            chunkOffset += toCopy
            if (chunkOffset == chunk.size) {
                chunkIndex++
                chunkOffset = 0
            }
        }
    }
}
// endregion
