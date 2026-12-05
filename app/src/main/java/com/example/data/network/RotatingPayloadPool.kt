package com.example.data.network

import java.security.SecureRandom
import kotlin.random.Random

/**
 * Zero-allocation rotating pool of high-entropy non-compressible byte buffers.
 *
 * Pre-allocates [slotCount] independent [slotSizeBytes] slabs once per benchmark run and rotates
 * both slab selection and prime-stepped starting offsets across parallel upload streams and chunks.
 * This defeats ISP/proxy compression and deduplication middleboxes while eliminating per-iteration
 * heap allocations that trigger GC pauses on 90 Hz mid-range and 120 Hz flagship devices.
 */
class RotatingPayloadPool(
    val slotCount: Int = DEFAULT_SLOT_COUNT,
    val slotSizeBytes: Int = DEFAULT_SLOT_SIZE_BYTES,
    seed: Long? = null
) {
    private val slabs: Array<ByteArray>

    init {
        require(slotCount >= 2) { "slotCount must be >= 2" }
        require(slotSizeBytes >= 4096) { "slotSizeBytes must be >= 4096" }
        val rng = seed?.let { Random(it) }
        val secure = if (rng == null) SecureRandom() else null
        slabs = Array(slotCount) {
            ByteArray(slotSizeBytes).also { buf ->
                if (rng != null) {
                    rng.nextBytes(buf)
                } else {
                    secure!!.nextBytes(buf)
                }
            }
        }
    }

    /**
     * Returns the pre-allocated slab for a given [streamIndex] and [chunkIndex] without allocating.
     */
    fun slabFor(streamIndex: Int, chunkIndex: Int): ByteArray {
        val index = Math.floorMod(streamIndex * 3 + chunkIndex, slabs.size)
        return slabs[index]
    }

    /**
     * Returns a rotating starting offset inside the slab so consecutive chunks never begin with
     * the same byte prefix.
     */
    fun startOffsetFor(streamIndex: Int, chunkIndex: Int): Int {
        val stride = PRIME_OFFSET_STRIDE * (chunkIndex + 1) + streamIndex * 1_031
        return Math.floorMod(stride, slotSizeBytes)
    }

    companion object {
        const val DEFAULT_SLOT_COUNT = 4
        const val DEFAULT_SLOT_SIZE_BYTES = 64 * 1024
        private const val PRIME_OFFSET_STRIDE = 4_099
    }
}
