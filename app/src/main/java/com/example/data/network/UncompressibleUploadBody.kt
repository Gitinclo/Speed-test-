package com.example.data.network

import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * Streams uncompressible pre-seeded random bytes across a [RotatingPayloadPool] without disk I/O
 * or per-iteration heap allocations while reporting live bytes written.
 */
class UncompressibleUploadBody(
    private val payloadPool: RotatingPayloadPool,
    private val totalPayloadBytes: Long,
    private val bytesCounter: AtomicLong,
    private val isActive: () -> Boolean,
    private val streamIndex: Int = 0,
    private val writeSliceBytes: Int = DEFAULT_CHUNK_WRITE_BYTES
) : RequestBody() {

    constructor(
        randomChunkBuffer: ByteArray,
        totalPayloadBytes: Long,
        bytesCounter: AtomicLong,
        isActive: () -> Boolean
    ) : this(
        payloadPool = RotatingPayloadPool(
            slotCount = 2,
            slotSizeBytes = randomChunkBuffer.size.coerceAtLeast(4096),
            seed = randomChunkBuffer.contentHashCode().toLong()
        ),
        totalPayloadBytes = totalPayloadBytes,
        bytesCounter = bytesCounter,
        isActive = isActive
    )

    override fun contentType(): MediaType = OCTET_STREAM

    override fun contentLength(): Long = totalPayloadBytes

    override fun writeTo(sink: BufferedSink) {
        var remaining = totalPayloadBytes
        var chunkIndex = 0
        val chunkLimit = writeSliceBytes.coerceIn(16 * 1024, payloadPool.slotSizeBytes)

        while (remaining > 0L) {
            if (!isActive()) {
                throw IOException("Upload aborted")
            }
            val slab = payloadPool.slabFor(streamIndex = streamIndex, chunkIndex = chunkIndex)
            val offset = payloadPool.startOffsetFor(streamIndex = streamIndex, chunkIndex = chunkIndex)
            val toWrite = min(remaining, chunkLimit.toLong()).toInt()
            val availableFromOffset = slab.size - offset
            val slice = min(toWrite, availableFromOffset)

            sink.write(slab, offset, slice)
            if (slice < toWrite) {
                val wrapSlice = min(toWrite - slice, slab.size)
                sink.write(slab, 0, wrapSlice)
                sink.flush()
                val written = (slice + wrapSlice).toLong()
                bytesCounter.addAndGet(written)
                remaining -= written
            } else {
                sink.flush()
                bytesCounter.addAndGet(slice.toLong())
                remaining -= slice
            }
            chunkIndex++
        }
    }

    companion object {
        private val OCTET_STREAM = "application/octet-stream".toMediaType()
        private const val DEFAULT_CHUNK_WRITE_BYTES = 64 * 1024
    }
}
