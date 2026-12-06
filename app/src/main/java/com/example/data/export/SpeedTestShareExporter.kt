package com.example.data.export

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.example.PulseNetApplication
import com.example.data.system.MemoryAndStorageOptimizer
import com.example.domain.math.SpeedMath
import com.example.domain.model.ServerRegion
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.SpeedUnit
import com.example.domain.model.TestMode
import com.example.domain.security.PiiRedactor
import com.example.domain.subscription.AuditVerdict
import com.example.domain.subscription.QuotaDecision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

@Serializable
data class SpeedTestExportPayload(
    val schemaVersion: String = "1.1",
    val generator: String = "PulseNet Android",
    val exportedAtIso: String,
    val measuredAtIso: String,
    val timestampMillis: Long,
    val displayUnit: String,
    val testMode: String,
    val serverRegion: String,
    val networkType: String,
    val wifiSsid: String?,
    val ispName: String,
    val serverHost: String,
    val edgeColo: String?,
    val downloadMbps: Double,
    val uploadMbps: Double,
    val downloadMBPerSec: Double,
    val uploadMBPerSec: Double,
    val downloadGbps: Double = 0.0,
    val uploadGbps: Double = 0.0,
    val singleStreamDownloadMbps: Double? = null,
    val p50DownloadMbps: Double? = null,
    val p95DownloadMbps: Double? = null,
    val p99DownloadMbps: Double? = null,
    val peakDownloadMbps: Double? = null,
    val pingMs: Double,
    val jitterMs: Double,
    val rfc3550JitterMs: Double? = null,
    val packetLossPercent: Double? = null,
    val loadedDownloadPingMs: Double? = null,
    val loadedUploadPingMs: Double? = null,
    val bufferbloatGrade: String? = null,
    val mosScore: Double? = null,
    val httpProtocol: String? = null,
    val bytesTransferred: Long,
    val parallelStreams: Int,
    val durationSeconds: Int,
    val isBackgroundCheck: Boolean,
    val cappedByDataLimit: Boolean = false
)

/**
 * Generates shareable PNG telemetry summary cards and pretty-printed JSON reports in the app's
 * cache directory and exports them through [FileProvider] without requiring storage permissions.
 */
object SpeedTestShareExporter {

    private const val SHARE_SUBDIR = "shared_reports"
    private const val IMAGE_WIDTH = 1080
    private const val IMAGE_HEIGHT = 1350

    private val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    internal fun sanitizeForExport(
        record: SpeedTestRecord,
        redactSensitiveFields: Boolean
    ): SpeedTestRecord {
        if (!redactSensitiveFields) return record
        return record.copy(
            wifiSsid = record.wifiSsid?.takeIf { it.isNotBlank() }?.let { PiiRedactor.redactSsid(it) },
            ispName = PiiRedactor.redactText(record.ispName),
            serverHost = PiiRedactor.redactText(record.serverHost),
            edgeColo = record.edgeColo?.let { PiiRedactor.redactText(it) }
        )
    }

    fun buildSummaryJson(
        record: SpeedTestRecord,
        unit: SpeedUnit,
        serverRegion: ServerRegion,
        testMode: TestMode,
        redactSensitiveFields: Boolean = true
    ): String {
        val safeRecord = sanitizeForExport(record, redactSensitiveFields)
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val payload = SpeedTestExportPayload(
            exportedAtIso = isoFormat.format(Date()),
            measuredAtIso = isoFormat.format(Date(safeRecord.timestampMillis)),
            timestampMillis = safeRecord.timestampMillis,
            displayUnit = SpeedMath.unitShortLabel(unit),
            testMode = testMode.displayName,
            serverRegion = "${serverRegion.displayName} (${serverRegion.code})",
            networkType = safeRecord.networkType,
            wifiSsid = safeRecord.wifiSsid,
            ispName = safeRecord.ispName,
            serverHost = safeRecord.serverHost,
            edgeColo = safeRecord.edgeColo,
            downloadMbps = round2(safeRecord.downloadMbps),
            uploadMbps = round2(safeRecord.uploadMbps),
            downloadMBPerSec = round2(SpeedMath.convertMbpsForUnit(safeRecord.downloadMbps, SpeedUnit.MB_PER_SEC)),
            uploadMBPerSec = round2(SpeedMath.convertMbpsForUnit(safeRecord.uploadMbps, SpeedUnit.MB_PER_SEC)),
            downloadGbps = round3(SpeedMath.convertMbpsForUnit(safeRecord.downloadMbps, SpeedUnit.GBPS)),
            uploadGbps = round3(SpeedMath.convertMbpsForUnit(safeRecord.uploadMbps, SpeedUnit.GBPS)),
            singleStreamDownloadMbps = safeRecord.singleStreamDownloadMbps?.let { round2(it) },
            p50DownloadMbps = safeRecord.p50DownloadMbps?.let { round2(it) },
            p95DownloadMbps = safeRecord.p95DownloadMbps?.let { round2(it) },
            p99DownloadMbps = safeRecord.p99DownloadMbps?.let { round2(it) },
            peakDownloadMbps = safeRecord.peakDownloadMbps?.let { round2(it) },
            pingMs = round2(safeRecord.pingMs),
            jitterMs = round2(safeRecord.jitterMs),
            rfc3550JitterMs = safeRecord.rfc3550JitterMs?.let { round2(it) },
            packetLossPercent = safeRecord.packetLossPercent?.let { round2(it) },
            loadedDownloadPingMs = safeRecord.loadedDownloadPingMs?.let { round2(it) },
            loadedUploadPingMs = safeRecord.loadedUploadPingMs?.let { round2(it) },
            bufferbloatGrade = safeRecord.bufferbloatGrade?.code,
            mosScore = safeRecord.mosScore?.let { round2(it) },
            httpProtocol = safeRecord.httpProtocol,
            bytesTransferred = safeRecord.bytesTransferred,
            parallelStreams = safeRecord.parallelStreams,
            durationSeconds = safeRecord.durationSeconds,
            isBackgroundCheck = safeRecord.isBackgroundCheck,
            cappedByDataLimit = safeRecord.cappedByDataLimit
        )
        return prettyJson.encodeToString(payload)
    }

    fun buildSingleRecordCsv(
        record: SpeedTestRecord,
        serverRegion: ServerRegion,
        testMode: TestMode,
        redactSensitiveFields: Boolean = true
    ): String = buildHistoryCsv(
        records = listOf(record),
        serverRegionLabel = "${serverRegion.displayName} (${serverRegion.code})",
        testModeLabel = testMode.displayName,
        redactSensitiveFields = redactSensitiveFields
    )

    fun buildHistoryCsv(
        records: List<SpeedTestRecord>,
        serverRegionLabel: String = "",
        testModeLabel: String = "",
        redactSensitiveFields: Boolean = true
    ): String {
        val safeRecords = records.map { sanitizeForExport(it, redactSensitiveFields) }
        val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val header = listOf(
            "measured_at_iso",
            "timestamp_ms",
            "network_type",
            "wifi_ssid",
            "isp_name",
            "server_host",
            "edge_colo",
            "server_region",
            "test_mode",
            "http_protocol",
            "download_mbps",
            "upload_mbps",
            "single_stream_download_mbps",
            "p50_download_mbps",
            "p95_download_mbps",
            "p99_download_mbps",
            "peak_download_mbps",
            "ping_ms",
            "jitter_ms",
            "rfc3550_jitter_ms",
            "packet_loss_pct",
            "loaded_download_ping_ms",
            "loaded_upload_ping_ms",
            "bufferbloat_grade",
            "mos_score",
            "bytes_transferred",
            "parallel_streams",
            "duration_seconds",
            "is_background_check",
            "capped_by_data_limit"
        ).joinToString(",")

        val sb = StringBuilder(header).append('\n')
        safeRecords.forEach { rec ->
            val cols = listOf(
                isoFormat.format(Date(rec.timestampMillis)),
                rec.timestampMillis.toString(),
                rec.networkType,
                rec.wifiSsid.orEmpty(),
                rec.ispName,
                rec.serverHost,
                rec.edgeColo.orEmpty(),
                serverRegionLabel,
                testModeLabel,
                rec.httpProtocol.orEmpty(),
                fmtOpt(rec.downloadMbps),
                fmtOpt(rec.uploadMbps),
                fmtOpt(rec.singleStreamDownloadMbps),
                fmtOpt(rec.p50DownloadMbps),
                fmtOpt(rec.p95DownloadMbps),
                fmtOpt(rec.p99DownloadMbps),
                fmtOpt(rec.peakDownloadMbps),
                fmtOpt(rec.pingMs),
                fmtOpt(rec.jitterMs),
                fmtOpt(rec.rfc3550JitterMs),
                fmtOpt(rec.packetLossPercent),
                fmtOpt(rec.loadedDownloadPingMs),
                fmtOpt(rec.loadedUploadPingMs),
                rec.bufferbloatGrade?.code.orEmpty(),
                fmtOpt(rec.mosScore),
                rec.bytesTransferred.toString(),
                rec.parallelStreams.toString(),
                rec.durationSeconds.toString(),
                rec.isBackgroundCheck.toString(),
                rec.cappedByDataLimit.toString()
            )
            sb.append(cols.joinToString(",") { escapeCsvField(it) }).append('\n')
        }
        return sb.toString()
    }

    internal fun escapeCsvField(raw: String): String {
        val needsQuotes = raw.contains(',') || raw.contains('"') || raw.contains('\n') || raw.contains('\r')
        if (!needsQuotes) return raw
        return "\"${raw.replace("\"", "\"\"")}\""
    }

    private fun fmtOpt(value: Double?): String =
        value?.takeIf { it.isFinite() }?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()

    fun renderSummaryBitmap(
        record: SpeedTestRecord,
        unit: SpeedUnit,
        serverRegion: ServerRegion,
        testMode: TestMode,
        redactSensitiveFields: Boolean = true
    ): Bitmap {
        val record = sanitizeForExport(record, redactSensitiveFields)
        val bitmap = Bitmap.createBitmap(IMAGE_WIDTH, IMAGE_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bgObsidian = 0xFF070B12.toInt()
        val cardSurface = 0xFF0F172A.toInt()
        val cardInner = 0xFF152036.toInt()
        val borderColor = 0xFF26334D.toInt()
        val cyan = 0xFF00E5FF.toInt()
        val emerald = 0xFF10B981.toInt()
        val amber = 0xFFF59E0B.toInt()
        val inkPrimary = 0xFFF1F5F9.toInt()
        val slateMuted = 0xFF94A3B8.toInt()
        val slateDim = 0xFF64748B.toInt()

        // 1. Dark Obsidian backdrop with subtle ambient cyan radial glow
        canvas.drawColor(bgObsidian)
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                IMAGE_WIDTH * 0.5f,
                220f,
                620f,
                intArrayOf(0x3000E5FF, 0x00070B12),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, IMAGE_WIDTH.toFloat(), IMAGE_HEIGHT.toFloat(), glowPaint)

        // 2. Outer card container
        val cardRect = RectF(48f, 48f, IMAGE_WIDTH - 48f, IMAGE_HEIGHT - 48f)
        val cardFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardSurface }
        val cardStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColor
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(cardRect, 42f, 42f, cardFillPaint)
        canvas.drawRoundRect(cardRect, 42f, 42f, cardStrokePaint)

        // 3. Header: Brand + Date + Test Mode / Region pill
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cyan }
        canvas.drawCircle(112f, 128f, 12f, dotPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkPrimary
            textSize = 54f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("PulseNet", 142f, 146f, titlePaint)

        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slateMuted
            textSize = 26f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val dateStr = SimpleDateFormat("yyyy-MM-dd  HH:mm", Locale.US)
            .format(Date(record.timestampMillis))
        canvas.drawText("TELEMETRY REPORT  •  $dateStr", 100f, 198f, subtitlePaint)

        // Mode + Region pill on top right
        val pillText = "${testMode.displayName.uppercase(Locale.US)} • ${serverRegion.code}"
        val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cyan
            textSize = 24f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val pillWidth = pillTextPaint.measureText(pillText) + 48f
        val pillRect = RectF(IMAGE_WIDTH - 96f - pillWidth, 96f, IMAGE_WIDTH - 96f, 154f)
        val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x2200E5FF }
        val pillStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x8000E5FF.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(pillRect, 29f, 29f, pillBgPaint)
        canvas.drawRoundRect(pillRect, 29f, 29f, pillStrokePaint)
        canvas.drawText(pillText, pillRect.left + 24f, pillRect.top + 38f, pillTextPaint)

        // 4. Primary Download & Upload Hero Boxes
        val unitLabel = SpeedMath.unitShortLabel(unit)
        val downStr = SpeedMath.formatSpeedForUnit(record.downloadMbps, unit)
        val upStr = SpeedMath.formatSpeedForUnit(record.uploadMbps, unit)

        val heroTop = 250f
        val heroHeight = 310f
        val gap = 28f
        val boxWidth = (IMAGE_WIDTH - 192f - gap) / 2f

        drawHeroSpeedCard(
            canvas = canvas,
            rect = RectF(96f, heroTop, 96f + boxWidth, heroTop + heroHeight),
            label = "DOWNLOAD",
            value = downStr,
            unit = unitLabel,
            accentColor = cyan,
            progressFraction = SpeedMath.speedToGaugeProgress(record.downloadMbps),
            cardBg = cardInner,
            border = borderColor,
            inkPrimary = inkPrimary,
            slateMuted = slateMuted
        )

        drawHeroSpeedCard(
            canvas = canvas,
            rect = RectF(96f + boxWidth + gap, heroTop, IMAGE_WIDTH - 96f, heroTop + heroHeight),
            label = "UPLOAD",
            value = upStr,
            unit = unitLabel,
            accentColor = emerald,
            progressFraction = SpeedMath.speedToGaugeProgress(record.uploadMbps),
            cardBg = cardInner,
            border = borderColor,
            inkPrimary = inkPrimary,
            slateMuted = slateMuted
        )

        // 5. Secondary Latency & Data Row (Ping, Jitter, Data Used)
        val secTop = heroTop + heroHeight + 30f
        val secHeight = 165f
        val thirdW = (IMAGE_WIDTH - 192f - gap * 2f) / 3f
        val mbUsed = String.format(Locale.US, "%.1f", record.bytesTransferred / 1_000_000.0)

        drawSmallMetricBox(
            canvas = canvas,
            rect = RectF(96f, secTop, 96f + thirdW, secTop + secHeight),
            label = "PING",
            value = String.format(Locale.US, "%.1f", record.pingMs),
            unit = "ms",
            accentColor = cyan,
            cardBg = cardInner,
            border = borderColor,
            inkPrimary = inkPrimary,
            slateMuted = slateMuted
        )
        drawSmallMetricBox(
            canvas = canvas,
            rect = RectF(96f + thirdW + gap, secTop, 96f + thirdW * 2 + gap, secTop + secHeight),
            label = "JITTER",
            value = String.format(Locale.US, "±%.1f", record.jitterMs),
            unit = "ms",
            accentColor = amber,
            cardBg = cardInner,
            border = borderColor,
            inkPrimary = inkPrimary,
            slateMuted = slateMuted
        )
        drawSmallMetricBox(
            canvas = canvas,
            rect = RectF(96f + (thirdW + gap) * 2, secTop, IMAGE_WIDTH - 96f, secTop + secHeight),
            label = "PAYLOAD",
            value = mbUsed,
            unit = "MB",
            accentColor = emerald,
            cardBg = cardInner,
            border = borderColor,
            inkPrimary = inkPrimary,
            slateMuted = slateMuted
        )

        // 6. Detailed Network & Benchmark Metadata Card
        val metaTop = secTop + secHeight + 34f
        val metaBottom = IMAGE_HEIGHT - 120f
        val metaRect = RectF(96f, metaTop, IMAGE_WIDTH - 96f, metaBottom)
        val innerFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardInner }
        canvas.drawRoundRect(metaRect, 28f, 28f, innerFill)
        canvas.drawRoundRect(metaRect, 28f, 28f, cardStrokePaint)

        val loadedSummary = buildString {
            record.bufferbloatGrade?.let { append("Grade ${it.code} • ") }
            val dl = record.loadedDownloadPingMs?.let { String.format(Locale.US, "↓%.0fms", it) }
            val ul = record.loadedUploadPingMs?.let { String.format(Locale.US, "↑%.0fms", it) }
            val parts = listOfNotNull(dl, ul)
            if (parts.isEmpty()) append("Not measured") else append(parts.joinToString(" "))
        }
        val rows = listOf(
            "Network" to (record.wifiSsid?.let { "${record.networkType} ($it)" } ?: record.networkType),
            "ISP" to record.ispName,
            "Server Region" to "${serverRegion.displayName} (${serverRegion.code})",
            "Server Host" to record.serverHost,
            "Bufferbloat" to loadedSummary,
            "Profile" to "${testMode.displayName} • ${record.parallelStreams} HTTP/2 streams • ${record.durationSeconds}s"
        )

        val rowLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slateMuted
            textSize = 27f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val rowValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkPrimary
            textSize = 27f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColor
            strokeWidth = 1.5f
        }

        val rowSpacing = (metaRect.height() - 48f) / rows.size
        rows.forEachIndexed { idx, (label, rawValue) ->
            val y = metaRect.top + 56f + idx * rowSpacing
            canvas.drawText(label, metaRect.left + 32f, y, rowLabelPaint)
            val truncated = if (rawValue.length > 34) rawValue.take(31) + "..." else rawValue
            canvas.drawText(truncated, metaRect.right - 32f, y, rowValuePaint)
            if (idx < rows.lastIndex) {
                val divY = y + rowSpacing * 0.34f
                canvas.drawLine(metaRect.left + 32f, divY, metaRect.right - 32f, divY, dividerPaint)
            }
        }

        // Footer watermark
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slateDim
            textSize = 22f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(
            "Generated by PulseNet • Multi-Stream HTTP/2 Speed Benchmark",
            IMAGE_WIDTH / 2f,
            IMAGE_HEIGHT - 74f,
            footerPaint
        )

        return bitmap
    }

    private fun drawHeroSpeedCard(
        canvas: Canvas,
        rect: RectF,
        label: String,
        value: String,
        unit: String,
        accentColor: Int,
        progressFraction: Float,
        cardBg: Int,
        border: Int,
        inkPrimary: Int,
        slateMuted: Int
    ) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardBg }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = border
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        canvas.drawRoundRect(rect, 28f, 28f, fill)
        canvas.drawRoundRect(rect, 28f, 28f, stroke)

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textSize = 26f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        canvas.drawText(label, rect.left + 32f, rect.top + 54f, labelPaint)

        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkPrimary
            textSize = if (value.length > 5) 80f else 94f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        canvas.drawText(value, rect.left + 32f, rect.top + 174f, valuePaint)

        val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slateMuted
            textSize = 28f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        canvas.drawText(unit, rect.left + 32f, rect.top + 220f, unitPaint)

        // Proportional progress bar
        val barLeft = rect.left + 32f
        val barRight = rect.right - 32f
        val barTop = rect.bottom - 48f
        val barBottom = rect.bottom - 30f
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = border }
        canvas.drawRoundRect(RectF(barLeft, barTop, barRight, barBottom), 9f, 9f, trackPaint)

        val fillW = ((barRight - barLeft) * progressFraction.coerceIn(0.06f, 1f))
        val barFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                barLeft,
                barTop,
                barLeft + fillW,
                barTop,
                (accentColor and 0x00FFFFFF) or 0x66000000,
                accentColor,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(RectF(barLeft, barTop, barLeft + fillW, barBottom), 9f, 9f, barFillPaint)
    }

    private fun drawSmallMetricBox(
        canvas: Canvas,
        rect: RectF,
        label: String,
        value: String,
        unit: String,
        accentColor: Int,
        cardBg: Int,
        border: Int,
        inkPrimary: Int,
        slateMuted: Int
    ) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardBg }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = border
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(rect, 24f, 24f, fill)
        canvas.drawRoundRect(rect, 24f, 24f, stroke)

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        canvas.drawText(label, rect.left + 26f, rect.top + 44f, labelPaint)

        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkPrimary
            textSize = 46f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        canvas.drawText(value, rect.left + 26f, rect.top + 108f, valuePaint)

        val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = slateMuted
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        canvas.drawText(unit, rect.left + 26f, rect.top + 142f, unitPaint)
    }

    fun writeJsonFile(
        context: Context,
        record: SpeedTestRecord,
        unit: SpeedUnit,
        serverRegion: ServerRegion,
        testMode: TestMode,
        redactSensitiveFields: Boolean = true
    ): File {
        val dir = File(context.cacheDir, SHARE_SUBDIR).apply { mkdirs() }
        val file = File(dir, "pulsenet_report_${record.timestampMillis}.json")
        file.writeText(
            buildSummaryJson(record, unit, serverRegion, testMode, redactSensitiveFields),
            Charsets.UTF_8
        )
        MemoryAndStorageOptimizer.pruneShareCache(context.cacheDir)
        return file
    }

    fun writeImageFile(
        context: Context,
        record: SpeedTestRecord,
        unit: SpeedUnit,
        serverRegion: ServerRegion,
        testMode: TestMode,
        redactSensitiveFields: Boolean = true
    ): File {
        val dir = File(context.cacheDir, SHARE_SUBDIR).apply { mkdirs() }
        val file = File(dir, "pulsenet_summary_${record.timestampMillis}.png")
        val bitmap = renderSummaryBitmap(record, unit, serverRegion, testMode, redactSensitiveFields)
        try {
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        } finally {
            bitmap.recycle()
        }
        MemoryAndStorageOptimizer.pruneShareCache(context.cacheDir)
        return file
    }

    fun writeCsvFile(
        context: Context,
        record: SpeedTestRecord,
        serverRegion: ServerRegion,
        testMode: TestMode,
        redactSensitiveFields: Boolean = true
    ): File {
        val dir = File(context.cacheDir, SHARE_SUBDIR).apply { mkdirs() }
        val file = File(dir, "pulsenet_report_${record.timestampMillis}.csv")
        file.writeText(
            buildSingleRecordCsv(record, serverRegion, testMode, redactSensitiveFields),
            Charsets.UTF_8
        )
        MemoryAndStorageOptimizer.pruneShareCache(context.cacheDir)
        return file
    }

    fun writeHistoryCsvFile(
        context: Context,
        records: List<SpeedTestRecord>,
        redactSensitiveFields: Boolean = true
    ): File {
        val dir = File(context.cacheDir, SHARE_SUBDIR).apply { mkdirs() }
        val file = File(dir, "pulsenet_history_${System.currentTimeMillis()}.csv")
        file.writeText(buildHistoryCsv(records, redactSensitiveFields = redactSensitiveFields), Charsets.UTF_8)
        MemoryAndStorageOptimizer.pruneShareCache(context.cacheDir)
        return file
    }

    fun buildShareChooserIntent(
        context: Context,
        file: File,
        mimeType: String,
        record: SpeedTestRecord,
        unit: SpeedUnit
    ): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val unitLabel = SpeedMath.unitShortLabel(unit)
        val down = SpeedMath.formatSpeedForUnit(record.downloadMbps, unit)
        val up = SpeedMath.formatSpeedForUnit(record.uploadMbps, unit)
        val ping = String.format(Locale.US, "%.1f", record.pingMs)
        val summaryLine = "PulseNet Speed Test: ↓ $down $unitLabel | ↑ $up $unitLabel | Ping $ping ms (${record.ispName})"

        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "PulseNet Speed Test Summary")
            putExtra(Intent.EXTRA_TEXT, summaryLine)
            clipData = ClipData.newRawUri("PulseNet Speed Test Report", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, "Share Speed Test Report").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    suspend fun shareAsImage(
        context: Context,
        record: SpeedTestRecord,
        unit: SpeedUnit,
        serverRegion: ServerRegion,
        testMode: TestMode,
        redactSensitiveFields: Boolean = true
    ): Result<Unit> = runCatching {
        val file = withContext(Dispatchers.IO) {
            writeImageFile(context, record, unit, serverRegion, testMode, redactSensitiveFields)
        }
        val chooser = buildShareChooserIntent(
            context = context,
            file = file,
            mimeType = "image/png",
            record = record,
            unit = unit
        )
        withContext(Dispatchers.Main) {
            context.startActivity(chooser)
        }
    }

    suspend fun shareAsJson(
        context: Context,
        record: SpeedTestRecord,
        unit: SpeedUnit,
        serverRegion: ServerRegion,
        testMode: TestMode,
        redactSensitiveFields: Boolean = true
    ): Result<Unit> = runCatching {
        val file = withContext(Dispatchers.IO) {
            writeJsonFile(context, record, unit, serverRegion, testMode, redactSensitiveFields)
        }
        val chooser = buildShareChooserIntent(
            context = context,
            file = file,
            mimeType = "application/json",
            record = record,
            unit = unit
        )
        withContext(Dispatchers.Main) {
            context.startActivity(chooser)
        }
    }

    suspend fun shareAsCsv(
        context: Context,
        record: SpeedTestRecord,
        unit: SpeedUnit,
        serverRegion: ServerRegion,
        testMode: TestMode,
        redactSensitiveFields: Boolean = true
    ): Result<Unit> = runCatching {
        enforceExportRateLimit(context, "CSV_SINGLE_RUN_EXPORT")
        val file = withContext(Dispatchers.IO) {
            writeCsvFile(context, record, serverRegion, testMode, redactSensitiveFields)
        }
        val chooser = buildShareChooserIntent(
            context = context,
            file = file,
            mimeType = "text/csv",
            record = record,
            unit = unit
        )
        withContext(Dispatchers.Main) {
            context.startActivity(chooser)
        }
    }

    suspend fun shareHistoryAsCsv(
        context: Context,
        records: List<SpeedTestRecord>,
        redactSensitiveFields: Boolean = true
    ): Result<Unit> = runCatching {
        enforceExportRateLimit(context, "CSV_HISTORY_EXPORT")
        val file = withContext(Dispatchers.IO) {
            writeHistoryCsvFile(context, records, redactSensitiveFields)
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "PulseNet Speed Test History (${records.size} tests)")
            putExtra(Intent.EXTRA_TEXT, "PulseNet CSV export containing ${records.size} speed test records.")
            clipData = ClipData.newRawUri("PulseNet History CSV", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, "Export History CSV").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        withContext(Dispatchers.Main) {
            context.startActivity(chooser)
        }
    }

    private suspend fun enforceExportRateLimit(context: Context, eventType: String) {
        val app = context.applicationContext as? PulseNetApplication ?: return
        when (val decision = app.container.guardrailQuotaRepository.tryConsumeExportQuota()) {
            is QuotaDecision.Blocked -> {
                app.container.subscriptionRepository.recordGuardrailAuditEvent(
                    verdict = AuditVerdict.QUOTA_BLOCKED,
                    eventType = eventType,
                    note = decision.reason
                )
                throw IllegalStateException(decision.reason)
            }
            is QuotaDecision.Allowed -> Unit
        }
    }

    private fun round2(value: Double): Double = (value * 100.0).roundToInt() / 100.0
    private fun round3(value: Double): Double = (value * 1000.0).roundToInt() / 1000.0
}
