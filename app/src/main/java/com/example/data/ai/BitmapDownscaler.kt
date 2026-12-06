package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Decodes and downscales user-selected images so multimodal Gemini payloads stay crisp,
 * low-latency, and strictly well under the 20 MB inline media limit.
 */
object BitmapDownscaler {
    const val DEFAULT_MAX_EDGE_PX = 1536

    suspend fun decodeAndScaleFromUri(
        context: Context,
        uri: Uri,
        maxEdgePx: Int = DEFAULT_MAX_EDGE_PX
    ): Bitmap = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val boundsOptions = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOptions)
        } ?: throw IllegalArgumentException("Unable to read selected image.")

        val rawWidth = boundsOptions.outWidth
        val rawHeight = boundsOptions.outHeight
        if (rawWidth <= 0 || rawHeight <= 0) {
            throw IllegalArgumentException("Selected file is not a supported image.")
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(rawWidth, rawHeight, maxEdgePx)
            // RGB_565 halves decoded pixel RAM (2 bytes/px vs 4 bytes/px ARGB_8888) for opaque photos
            inPreferredConfig = Bitmap.Config.RGB_565
        }

        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: throw IllegalArgumentException("Failed to decode selected image.")

        downscaleBitmap(decoded, maxEdgePx)
    }

    fun downscaleBitmap(source: Bitmap, maxEdgePx: Int = DEFAULT_MAX_EDGE_PX): Bitmap {
        val maxSide = max(source.width, source.height)
        if (maxSide <= maxEdgePx || maxSide <= 0) {
            return source
        }
        val ratio = maxEdgePx.toFloat() / maxSide.toFloat()
        val targetWidth = (source.width * ratio).roundToInt().coerceAtLeast(1)
        val targetHeight = (source.height * ratio).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
        if (scaled !== source) {
            source.recycle()
        }
        return scaled
    }

    internal fun computeInSampleSize(width: Int, height: Int, maxEdgePx: Int): Int {
        var inSampleSize = 1
        val maxSide = max(width, height)
        while ((maxSide / inSampleSize) > maxEdgePx * 2) {
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }
}
