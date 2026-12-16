package com.watube.yard.extensions

import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

// region Common Utilities
private const val READ_BUFFER_BYTES = 8 * 1024

/**
 * At most [limit] bytes of the stream, read until its end or that limit: what
 * InputStream.readNBytes does, which Android only has from version 13.
 */
fun InputStream.readAtMost(limit: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(READ_BUFFER_BYTES)
    while (output.size() < limit) {
        val read = read(buffer, 0, minOf(buffer.size, limit - output.size()))
        if (read < 0) break
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}

/** Fails once more than [limit] bytes were read: a file chosen by the user can have any size. */
fun InputStream.failAfter(limit: Long): InputStream = object : FilterInputStream(this) {
    private var remaining = limit

    private fun count(read: Int): Int {
        if (read > 0) remaining -= read
        if (remaining < 0) throw IOException("file too large")
        return read
    }

    override fun read(): Int = super.read().also { if (it >= 0) count(1) }

    override fun read(b: ByteArray, off: Int, len: Int): Int = count(super.read(b, off, len))
}
// endregion
