package com.example.data.network

import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * Streams uncompressible pre-seeded random bytes in 64 KB chunks without disk I/O
 * or per-iteration heap allocations while reporting live bytes written.
 */
class UncompressibleUploadBody(
    private val randomChunkBuffer: ByteArray,
    private val totalPayloadBytes: Long,
    private val bytesCounter: AtomicLong,
    private val isActive: () -> Boolean
) : RequestBody() {

    override fun contentType(): MediaType = OCTET_STREAM

    override fun contentLength(): Long = totalPayloadBytes

    override fun writeTo(sink: BufferedSink) {
        var remaining = totalPayloadBytes
        var offset = 0
        val chunkLimit = min(CHUNK_WRITE_BYTES, randomChunkBuffer.size)

        while (remaining > 0L) {
            if (!isActive()) {
                throw IOException("Upload aborted")
            }
            val toWrite = min(remaining, chunkLimit.toLong()).toInt()
            val availableFromOffset = randomChunkBuffer.size - offset
            val slice = min(toWrite, availableFromOffset)

            sink.write(randomChunkBuffer, offset, slice)
            sink.flush()
            bytesCounter.addAndGet(slice.toLong())

            remaining -= slice
            offset = (offset + slice) % randomChunkBuffer.size
        }
    }

    companion object {
        private val OCTET_STREAM = "application/octet-stream".toMediaType()
        private const val CHUNK_WRITE_BYTES = 64 * 1024
    }
}
