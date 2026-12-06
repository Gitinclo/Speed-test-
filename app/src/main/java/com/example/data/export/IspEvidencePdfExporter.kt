package com.example.data.export

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.example.PulseNetApplication
import com.example.data.system.MemoryAndStorageOptimizer
import com.example.domain.model.ServerRegion
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.TestMode
import com.example.domain.security.SignedReportDigest
import com.example.domain.security.TelemetryIntegritySigner
import com.example.domain.subscription.AuditVerdict
import com.example.domain.subscription.IspSlaAnalyzer
import com.example.domain.subscription.IspSlaReport
import com.example.domain.subscription.QuotaDecision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generates clean, printable multi-section ISP Proof & SLA Evidence PDF reports using
 * Android's native [PdfDocument] API inside the private cache directory and shares them
 * through [FileProvider] with zero storage permissions.
 */
object IspEvidencePdfExporter {

    private const val SHARE_SUBDIR = "shared_reports"
    private const val PAGE_WIDTH = 595   // A4 portrait in PostScript points (72 dpi)
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 36f

    fun writeSingleRunPdfFile(
        context: Context,
        record: SpeedTestRecord,
        serverRegion: ServerRegion,
        testMode: TestMode,
        promisedDownloadMbps: Double,
        slaThresholdPercent: Int,
        signer: TelemetryIntegritySigner = TelemetryIntegritySigner.forContext(context),
        redactSensitiveFields: Boolean = true
    ): File {
        val safeRecord = SpeedTestShareExporter.sanitizeForExport(record, redactSensitiveFields)
        val sla = IspSlaAnalyzer.evaluate(
            records = listOf(safeRecord),
            promisedDownloadMbps = promisedDownloadMbps,
            thresholdPercent = slaThresholdPercent
        )
        val digest = signer.signSlaReport(listOf(safeRecord), sla)
        val dir = File(context.cacheDir, SHARE_SUBDIR).apply { mkdirs() }
        val file = File(dir, "pulsenet_isp_evidence_${safeRecord.timestampMillis}.pdf")
        renderPdfToFile(
            file = file,
            title = "PulseNet ISP Speed & Telemetry Evidence",
            subtitle = "Single-Run Audit • ${serverRegion.displayName} (${serverRegion.code}) • ${testMode.displayName}",
            records = listOf(safeRecord),
            slaReport = sla,
            integrityDigest = digest
        )
        MemoryAndStorageOptimizer.pruneShareCache(context.cacheDir)
        return file
    }

    fun writeHistoryEvidencePdfFile(
        context: Context,
        records: List<SpeedTestRecord>,
        slaReport: IspSlaReport,
        signer: TelemetryIntegritySigner = TelemetryIntegritySigner.forContext(context),
        redactSensitiveFields: Boolean = true
    ): File {
        val safeRecords = records.map { SpeedTestShareExporter.sanitizeForExport(it, redactSensitiveFields) }
        val digest = signer.signSlaReport(safeRecords, slaReport)
        val dir = File(context.cacheDir, SHARE_SUBDIR).apply { mkdirs() }
        val file = File(dir, "pulsenet_isp_sla_report_${System.currentTimeMillis()}.pdf")
        val ispLabel = safeRecords.firstOrNull()?.ispName ?: "Unknown ISP"
        renderPdfToFile(
            file = file,
            title = "PulseNet ISP SLA Compliance & Evidence Report",
            subtitle = "Provider: $ispLabel • ${safeRecords.size} Recorded Measurement(s)",
            records = safeRecords,
            slaReport = slaReport,
            integrityDigest = digest
        )
        MemoryAndStorageOptimizer.pruneShareCache(context.cacheDir)
        return file
    }

    private fun renderPdfToFile(
        file: File,
        title: String,
        subtitle: String,
        records: List<SpeedTestRecord>,
        slaReport: IspSlaReport,
        integrityDigest: SignedReportDigest
    ) {
        val nativeSucceeded = runCatching {
            val doc = PdfDocument()
            try {
                val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
                val page = doc.startPage(pageInfo)
                drawReportPage(
                    canvas = page.canvas,
                    title = title,
                    subtitle = subtitle,
                    records = records,
                    slaReport = slaReport,
                    integrityDigest = integrityDigest
                )
                doc.finishPage(page)

                FileOutputStream(file).use { out ->
                    doc.writeTo(out)
                }
            } finally {
                runCatching { doc.close() }
            }
        }.isSuccess

        if (!nativeSucceeded || !file.exists() || file.length() == 0L) {
            writeFallbackPdf14(
                file = file,
                title = title,
                subtitle = subtitle,
                records = records,
                slaReport = slaReport,
                integrityDigest = integrityDigest
            )
        }
    }

    /**
     * Standards-compliant pure-Kotlin PDF 1.4 writer used as a resilient fallback if native
     * Skia PdfDocument bindings are unavailable (such as headless JVM test sandboxes).
     */
    private fun writeFallbackPdf14(
        file: File,
        title: String,
        subtitle: String,
        records: List<SpeedTestRecord>,
        slaReport: IspSlaReport,
        integrityDigest: SignedReportDigest
    ) {
        val dateStamp = SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US).format(Date())
        val lines = buildList {
            add(title)
            add(subtitle)
            add("Generated by PulseNet Pro | $dateStamp")
            add("------------------------------------------------------------")
            add(
                String.format(
                    Locale.US,
                    "SLA Compliance: %.1f%% (%d/%d passed, %d breaches below %.0f Mbps)",
                    slaReport.compliancePercent,
                    slaReport.passingTests,
                    slaReport.totalTests,
                    slaReport.breachCount,
                    slaReport.thresholdMbps
                )
            )
            add(
                String.format(
                    Locale.US,
                    "Avg Down: %.1f Mbps | Avg Up: %.1f Mbps | Avg Ping: %.1f ms",
                    slaReport.avgDownloadMbps,
                    slaReport.avgUploadMbps,
                    slaReport.avgPingMs
                )
            )
            add("Time-of-Day Breakdown:")
            slaReport.timeOfDayBreakdown.forEach { bucket ->
                add(
                    String.format(
                        Locale.US,
                        "  %-14s (%s): %d samples, avg %.1f Mbps, %d breaches",
                        bucket.window.label,
                        bucket.window.rangeLabel,
                        bucket.sampleCount,
                        bucket.avgDownloadMbps,
                        bucket.breachCount
                    )
                )
            }
            add("Audit Log:")
            val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
            records.take(18).forEach { rec ->
                val tag = if (rec.downloadMbps < slaReport.thresholdMbps) "BREACH" else "PASS"
                val netLabel = rec.wifiSsid?.takeIf { it.isNotBlank() }?.let { "${rec.networkType} ($it)" }
                    ?: rec.networkType
                add(
                    String.format(
                        Locale.US,
                        "  %s | %s | Down %.1f Mbps | Up %.1f Mbps | Ping %.1f ms | %s",
                        dateFmt.format(Date(rec.timestampMillis)),
                        netLabel,
                        rec.downloadMbps,
                        rec.uploadMbps,
                        rec.pingMs,
                        tag
                    )
                )
            }
            add("------------------------------------------------------------")
            add("INTEGRITY SEAL (${integrityDigest.algorithm}): ${integrityDigest.shortSeal}")
            add("PAYLOAD SHA-256: ${integrityDigest.canonicalPayloadSha256}")
            add("KEY ID: ${integrityDigest.keyFingerprint} | UTC: ${integrityDigest.signedAtUtcMillis}")
        }

        val streamContent = buildString {
            append("BT\n/F1 10 Tf\n36 800 Td\n14 TL\n")
            lines.forEachIndexed { idx, raw ->
                val safe = raw
                    .replace("\\", "\\\\")
                    .replace("(", "\\(")
                    .replace(")", "\\)")
                    .replace("—", "-")
                    .replace("–", "-")
                    .replace("•", "|")
                if (idx == 0) append("($safe) Tj\n") else append("T* ($safe) Tj\n")
            }
            append("ET\n")
        }
        val streamBytes = streamContent.toByteArray(Charsets.US_ASCII)

        val objects = listOf(
            "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n",
            "2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n",
            "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>\nendobj\n",
            "4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Courier >>\nendobj\n",
            "5 0 obj\n<< /Length ${streamBytes.size} >>\nstream\n$streamContent\nendstream\nendobj\n"
        )

        val pdf = StringBuilder("%PDF-1.4\n")
        val offsets = mutableListOf(0)
        objects.forEach { obj ->
            offsets.add(pdf.length)
            pdf.append(obj)
        }
        val xrefPos = pdf.length
        pdf.append("xref\n0 ${objects.size + 1}\n")
        pdf.append("0000000000 65535 f \n")
        offsets.drop(1).forEach { off ->
            pdf.append(String.format(Locale.US, "%010d 00000 n \n", off))
        }
        pdf.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xrefPos\n%%EOF\n")
        file.writeText(pdf.toString(), Charsets.US_ASCII)
    }

    private fun drawReportPage(
        canvas: Canvas,
        title: String,
        subtitle: String,
        records: List<SpeedTestRecord>,
        slaReport: IspSlaReport,
        integrityDigest: SignedReportDigest
    ) {
        val headerBg = 0xFF0A101F.toInt()
        val cyan = 0xFF00B8D4.toInt()
        val emerald = 0xFF059669.toInt()
        val coral = 0xFFDC2626.toInt()
        val amber = 0xFFD97706.toInt()
        val inkDark = 0xFF0F172A.toInt()
        val mutedText = 0xFF475569.toInt()
        val cardFill = 0xFFF8FAFC.toInt()
        val borderGray = 0xFFCBD5E1.toInt()

        // White printable page backdrop
        canvas.drawColor(0xFFFFFFFF.toInt())

        // 1. Dark Header Banner
        val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = headerBg }
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 98f, bannerPaint)

        val accentBar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cyan }
        canvas.drawRect(0f, 95f, PAGE_WIDTH.toFloat(), 98f, accentBar)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 17f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFCBD5E1.toInt()
            textSize = 10f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val dateStamp = SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US).format(Date())
        canvas.drawText(title, MARGIN, 40f, titlePaint)
        canvas.drawText(subtitle, MARGIN, 60f, subtitlePaint)
        canvas.drawText("Generated by PulseNet Pro • $dateStamp", MARGIN, 78f, subtitlePaint)

        var y = 120f

        // 2. Executive SLA KPI Row (4 Cards)
        val sectionHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkDark
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("1. Executive ISP SLA & Throughput Summary", MARGIN, y, sectionHeaderPaint)
        y += 12f

        val cardGap = 10f
        val contentWidth = PAGE_WIDTH - MARGIN * 2
        val kpiWidth = (contentWidth - cardGap * 3) / 4f
        val kpiHeight = 58f

        val complianceColor = when {
            slaReport.compliancePercent >= 90.0 -> emerald
            slaReport.compliancePercent >= 70.0 -> amber
            else -> coral
        }

        drawKpiBox(
            canvas = canvas,
            rect = RectF(MARGIN, y, MARGIN + kpiWidth, y + kpiHeight),
            label = "SLA COMPLIANCE",
            value = String.format(Locale.US, "%.1f%%", slaReport.compliancePercent),
            detail = "${slaReport.passingTests}/${slaReport.totalTests} passed",
            accent = complianceColor,
            bg = cardFill,
            border = borderGray,
            ink = inkDark,
            muted = mutedText
        )
        drawKpiBox(
            canvas = canvas,
            rect = RectF(MARGIN + (kpiWidth + cardGap), y, MARGIN + kpiWidth * 2 + cardGap, y + kpiHeight),
            label = "AVG DOWNLOAD",
            value = String.format(Locale.US, "%.1f Mbps", slaReport.avgDownloadMbps),
            detail = "Target ≥ ${String.format(Locale.US, "%.0f", slaReport.thresholdMbps)} Mbps",
            accent = cyan,
            bg = cardFill,
            border = borderGray,
            ink = inkDark,
            muted = mutedText
        )
        drawKpiBox(
            canvas = canvas,
            rect = RectF(MARGIN + (kpiWidth + cardGap) * 2, y, MARGIN + kpiWidth * 3 + cardGap * 2, y + kpiHeight),
            label = "SLA BREACHES",
            value = "${slaReport.breachCount}",
            detail = "Plan: ${String.format(Locale.US, "%.0f", slaReport.promisedDownloadMbps)} Mbps (${slaReport.thresholdPercent}%)",
            accent = if (slaReport.breachCount > 0) coral else emerald,
            bg = cardFill,
            border = borderGray,
            ink = inkDark,
            muted = mutedText
        )
        drawKpiBox(
            canvas = canvas,
            rect = RectF(MARGIN + (kpiWidth + cardGap) * 3, y, MARGIN + contentWidth, y + kpiHeight),
            label = "AVG UPLOAD / PING",
            value = String.format(Locale.US, "%.1f Mbps", slaReport.avgUploadMbps),
            detail = String.format(Locale.US, "Ping %.1f ms", slaReport.avgPingMs),
            accent = inkDark,
            bg = cardFill,
            border = borderGray,
            ink = inkDark,
            muted = mutedText
        )
        y += kpiHeight + 24f

        // 3. Time-of-Day Congestion & SLA Breakdown
        canvas.drawText("2. Time-of-Day Congestion Analysis", MARGIN, y, sectionHeaderPaint)
        y += 14f

        val thPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedText
            textSize = 9f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val tdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkDark
            textSize = 9.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderGray
            strokeWidth = 0.8f
        }

        val col1 = MARGIN
        val col2 = MARGIN + 150f
        val col3 = MARGIN + 220f
        val col4 = MARGIN + 315f
        val col5 = MARGIN + 405f
        val col6 = MARGIN + 470f

        canvas.drawText("WINDOW", col1, y, thPaint)
        canvas.drawText("SAMPLES", col2, y, thPaint)
        canvas.drawText("AVG DOWN", col3, y, thPaint)
        canvas.drawText("AVG UP", col4, y, thPaint)
        canvas.drawText("PING", col5, y, thPaint)
        canvas.drawText("BREACHES", col6, y, thPaint)
        y += 6f
        canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
        y += 14f

        slaReport.timeOfDayBreakdown.forEach { bucket ->
            canvas.drawText("${bucket.window.label} (${bucket.window.rangeLabel})", col1, y, tdPaint)
            canvas.drawText("${bucket.sampleCount}", col2, y, tdPaint)
            if (bucket.sampleCount > 0) {
                canvas.drawText(String.format(Locale.US, "%.1f Mbps", bucket.avgDownloadMbps), col3, y, tdPaint)
                canvas.drawText(String.format(Locale.US, "%.1f Mbps", bucket.avgUploadMbps), col4, y, tdPaint)
                canvas.drawText(String.format(Locale.US, "%.1f ms", bucket.avgPingMs), col5, y, tdPaint)
                val breachPaint = Paint(tdPaint).apply {
                    color = if (bucket.breachCount > 0) coral else emerald
                }
                canvas.drawText("${bucket.breachCount}", col6, y, breachPaint)
            } else {
                canvas.drawText("—", col3, y, tdPaint)
                canvas.drawText("—", col4, y, tdPaint)
                canvas.drawText("—", col5, y, tdPaint)
                canvas.drawText("0", col6, y, tdPaint)
            }
            y += 18f
        }

        y += 14f

        // 4. Chronological Audit Evidence Log
        canvas.drawText("3. Recorded Measurement Audit Log (Most Recent ${records.take(18).size})", MARGIN, y, sectionHeaderPaint)
        y += 14f

        val logColDate = MARGIN
        val logColNet = MARGIN + 115f
        val logColDown = MARGIN + 195f
        val logColUp = MARGIN + 270f
        val logColPing = MARGIN + 340f
        val logColBloat = MARGIN + 405f
        val logColSla = MARGIN + 470f

        canvas.drawText("TIMESTAMP", logColDate, y, thPaint)
        canvas.drawText("NETWORK", logColNet, y, thPaint)
        canvas.drawText("DOWN", logColDown, y, thPaint)
        canvas.drawText("UP", logColUp, y, thPaint)
        canvas.drawText("PING/JIT", logColPing, y, thPaint)
        canvas.drawText("BLOAT/MOS", logColBloat, y, thPaint)
        canvas.drawText("SLA", logColSla, y, thPaint)
        y += 6f
        canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
        y += 14f

        val dateFmt = SimpleDateFormat("MM-dd HH:mm", Locale.US)
        records.take(18).forEach { rec ->
            if (y > PAGE_HEIGHT - 56f) return@forEach
            val isBreach = rec.downloadMbps < slaReport.thresholdMbps
            val dateStr = dateFmt.format(Date(rec.timestampMillis))
            val netLabel = rec.wifiSsid?.take(10) ?: rec.networkType
            val bloatMos = buildString {
                append(rec.bufferbloatGrade?.code ?: "—")
                rec.mosScore?.let { append(" / ${String.format(Locale.US, "%.1f", it)}") }
            }
            canvas.drawText(dateStr, logColDate, y, tdPaint)
            canvas.drawText(netLabel, logColNet, y, tdPaint)
            canvas.drawText(String.format(Locale.US, "%.1f Mbps", rec.downloadMbps), logColDown, y, tdPaint)
            canvas.drawText(String.format(Locale.US, "%.1f Mbps", rec.uploadMbps), logColUp, y, tdPaint)
            canvas.drawText(String.format(Locale.US, "%.0f/%.1f", rec.pingMs, rec.jitterMs), logColPing, y, tdPaint)
            canvas.drawText(bloatMos, logColBloat, y, tdPaint)
            val statusPaint = Paint(tdPaint).apply {
                color = if (isBreach) coral else emerald
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            canvas.drawText(if (isBreach) "BREACH" else "PASS", logColSla, y, statusPaint)
            y += 17f
        }

        // Tamper-Evident Cryptographic Footer
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedText
            textSize = 8f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        canvas.drawLine(MARGIN, PAGE_HEIGHT - 48f, PAGE_WIDTH - MARGIN, PAGE_HEIGHT - 48f, linePaint)
        canvas.drawText(
            "INTEGRITY SEAL (${integrityDigest.algorithm}): ${integrityDigest.shortSeal}  |  KEY ${integrityDigest.keyFingerprint}",
            MARGIN,
            PAGE_HEIGHT - 33f,
            footerPaint
        )
        canvas.drawText(
            "SHA-256: ${integrityDigest.canonicalPayloadSha256.take(40)}...  •  PulseNet Pro Signed Evidence",
            MARGIN,
            PAGE_HEIGHT - 19f,
            footerPaint
        )
    }

    private fun drawKpiBox(
        canvas: Canvas,
        rect: RectF,
        label: String,
        value: String,
        detail: String,
        accent: Int,
        bg: Int,
        border: Int,
        ink: Int,
        muted: Int
    ) {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = border
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        canvas.drawRoundRect(rect, 8f, 8f, fillPaint)
        canvas.drawRoundRect(rect, 8f, 8f, strokePaint)

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 7.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textSize = 14f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val detailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = muted
            textSize = 8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        canvas.drawText(label, rect.left + 8f, rect.top + 14f, labelPaint)
        canvas.drawText(value, rect.left + 8f, rect.top + 34f, valuePaint)
        canvas.drawText(detail, rect.left + 8f, rect.top + 49f, detailPaint)
    }

    suspend fun shareSingleRunPdf(
        context: Context,
        record: SpeedTestRecord,
        serverRegion: ServerRegion,
        testMode: TestMode,
        promisedDownloadMbps: Double,
        slaThresholdPercent: Int,
        redactSensitiveFields: Boolean = true
    ): Result<Unit> = runCatching {
        enforceExportRateLimit(context, "PDF_SINGLE_RUN_EXPORT")
        val file = withContext(Dispatchers.IO) {
            writeSingleRunPdfFile(
                context = context,
                record = record,
                serverRegion = serverRegion,
                testMode = testMode,
                promisedDownloadMbps = promisedDownloadMbps,
                slaThresholdPercent = slaThresholdPercent,
                redactSensitiveFields = redactSensitiveFields
            )
        }
        launchPdfShare(
            context = context,
            file = file,
            subject = "PulseNet ISP Speed Evidence Report",
            body = "PulseNet Pro Signed ISP PDF evidence report (${String.format(Locale.US, "%.1f", record.downloadMbps)} Mbps down / ${String.format(Locale.US, "%.1f", record.uploadMbps)} Mbps up)."
        )
    }

    suspend fun shareHistoryEvidencePdf(
        context: Context,
        records: List<SpeedTestRecord>,
        slaReport: IspSlaReport,
        redactSensitiveFields: Boolean = true
    ): Result<Unit> = runCatching {
        enforceExportRateLimit(context, "PDF_HISTORY_SLA_EXPORT")
        val file = withContext(Dispatchers.IO) {
            writeHistoryEvidencePdfFile(
                context = context,
                records = records,
                slaReport = slaReport,
                redactSensitiveFields = redactSensitiveFields
            )
        }
        launchPdfShare(
            context = context,
            file = file,
            subject = "PulseNet ISP SLA Compliance Report (${records.size} tests)",
            body = "Signed ISP SLA compliance: ${String.format(Locale.US, "%.1f", slaReport.compliancePercent)}% (${slaReport.breachCount} breach(es) below ${String.format(Locale.US, "%.0f", slaReport.thresholdMbps)} Mbps)."
        )
    }

    fun writeAiCopilotPdfFile(
        context: Context,
        reportTitle: String,
        reportCategory: String,
        downloadMbps: Double,
        uploadMbps: Double,
        latencyMs: Double,
        healthGrade: String,
        summaryMarkdown: String,
        redactedMode: Boolean = true,
        signer: TelemetryIntegritySigner = TelemetryIntegritySigner.forContext(context)
    ): Pair<File, SignedReportDigest> {
        val canonicalPayload = buildString {
            append("v1|cat=$reportCategory|title=$reportTitle|grade=$healthGrade|")
            append(String.format(Locale.US, "dl=%.2f|ul=%.2f|rtt=%.2f|", downloadMbps, uploadMbps, latencyMs))
            append("redacted=$redactedMode|body=${summaryMarkdown.take(3500)}")
        }
        val digest = signer.signCanonicalPayload(canonicalPayload)
        val dir = File(context.cacheDir, SHARE_SUBDIR).apply { mkdirs() }
        val file = File(dir, "pulsenet_ai_audit_${System.currentTimeMillis()}.pdf")
        renderAiCopilotPdfToFile(
            file = file,
            reportTitle = reportTitle,
            reportCategory = reportCategory,
            downloadMbps = downloadMbps,
            uploadMbps = uploadMbps,
            latencyMs = latencyMs,
            healthGrade = healthGrade,
            summaryMarkdown = summaryMarkdown,
            redactedMode = redactedMode,
            integrityDigest = digest
        )
        return file to digest
    }

    suspend fun shareAiCopilotPdf(
        context: Context,
        reportTitle: String,
        reportCategory: String,
        downloadMbps: Double,
        uploadMbps: Double,
        latencyMs: Double,
        healthGrade: String,
        summaryMarkdown: String,
        redactedMode: Boolean = true
    ): Result<SignedReportDigest> = runCatching {
        enforceExportRateLimit(context, "PDF_AI_COPILOT_EXPORT")
        val (file, digest) = withContext(Dispatchers.IO) {
            writeAiCopilotPdfFile(
                context = context,
                reportTitle = reportTitle,
                reportCategory = reportCategory,
                downloadMbps = downloadMbps,
                uploadMbps = uploadMbps,
                latencyMs = latencyMs,
                healthGrade = healthGrade,
                summaryMarkdown = summaryMarkdown,
                redactedMode = redactedMode
            )
        }
        launchPdfShare(
            context = context,
            file = file,
            subject = reportTitle,
            body = "$reportTitle • Grade $healthGrade (${String.format(Locale.US, "%.1f", downloadMbps)} Mbps down / ${String.format(Locale.US, "%.1f", uploadMbps)} Mbps up / ${String.format(Locale.US, "%.1f", latencyMs)} ms RTT)."
        )
        digest
    }

    private fun renderAiCopilotPdfToFile(
        file: File,
        reportTitle: String,
        reportCategory: String,
        downloadMbps: Double,
        uploadMbps: Double,
        latencyMs: Double,
        healthGrade: String,
        summaryMarkdown: String,
        redactedMode: Boolean,
        integrityDigest: SignedReportDigest
    ) {
        val nativeSucceeded = runCatching {
            val doc = PdfDocument()
            try {
                val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
                val page = doc.startPage(pageInfo)
                drawAiCopilotPage(
                    canvas = page.canvas,
                    reportTitle = reportTitle,
                    reportCategory = reportCategory,
                    downloadMbps = downloadMbps,
                    uploadMbps = uploadMbps,
                    latencyMs = latencyMs,
                    healthGrade = healthGrade,
                    summaryMarkdown = summaryMarkdown,
                    redactedMode = redactedMode,
                    integrityDigest = integrityDigest
                )
                doc.finishPage(page)

                FileOutputStream(file).use { out ->
                    doc.writeTo(out)
                }
            } finally {
                runCatching { doc.close() }
            }
        }.isSuccess

        if (!nativeSucceeded || !file.exists() || file.length() == 0L) {
            writeAiFallbackPdf14(
                file = file,
                reportTitle = reportTitle,
                reportCategory = reportCategory,
                downloadMbps = downloadMbps,
                uploadMbps = uploadMbps,
                latencyMs = latencyMs,
                healthGrade = healthGrade,
                summaryMarkdown = summaryMarkdown,
                redactedMode = redactedMode,
                integrityDigest = integrityDigest
            )
        }
    }

    private fun drawAiCopilotPage(
        canvas: Canvas,
        reportTitle: String,
        reportCategory: String,
        downloadMbps: Double,
        uploadMbps: Double,
        latencyMs: Double,
        healthGrade: String,
        summaryMarkdown: String,
        redactedMode: Boolean,
        integrityDigest: SignedReportDigest
    ) {
        val headerBg = 0xFF0A101F.toInt()
        val cyan = 0xFF00B8D4.toInt()
        val emerald = 0xFF059669.toInt()
        val coral = 0xFFDC2626.toInt()
        val inkDark = 0xFF0F172A.toInt()
        val mutedText = 0xFF475569.toInt()
        val cardFill = 0xFFF8FAFC.toInt()
        val borderGray = 0xFFCBD5E1.toInt()
        val white = 0xFFFFFFFF.toInt()

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = white }
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), PAGE_HEIGHT.toFloat(), bgPaint)

        val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = headerBg }
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 86f, bannerPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = white
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cyan
            textSize = 9.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val dateStamp = SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US).format(Date())
        val redactionBadge = if (redactedMode) "PII REDACTED (SSID/IP SCRUBBED)" else "STANDARD EXPORT"
        canvas.drawText(reportTitle.take(64), MARGIN, 34f, titlePaint)
        canvas.drawText("Category: $reportCategory • $redactionBadge", MARGIN, 54f, subPaint)
        canvas.drawText("Generated by PulseNet AI Copilot & Cloud Vault  |  $dateStamp", MARGIN, 71f, subPaint)

        var y = 110f
        val boxW = (PAGE_WIDTH - MARGIN * 2 - 24f) / 4f
        val boxH = 58f
        val gradeColor = if (healthGrade in listOf("A", "B")) emerald else coral

        drawKpiBox(
            canvas = canvas,
            rect = RectF(MARGIN, y, MARGIN + boxW, y + boxH),
            label = "HEALTH GRADE",
            value = "Grade $healthGrade",
            detail = reportCategory,
            accent = gradeColor,
            bg = cardFill,
            border = borderGray,
            ink = inkDark,
            muted = mutedText
        )
        drawKpiBox(
            canvas = canvas,
            rect = RectF(MARGIN + (boxW + 8f) * 1, y, MARGIN + (boxW + 8f) * 1 + boxW, y + boxH),
            label = "DOWNLOAD",
            value = String.format(Locale.US, "%.1f Mbps", downloadMbps),
            detail = "Decimal 10^6 bps",
            accent = cyan,
            bg = cardFill,
            border = borderGray,
            ink = inkDark,
            muted = mutedText
        )
        drawKpiBox(
            canvas = canvas,
            rect = RectF(MARGIN + (boxW + 8f) * 2, y, MARGIN + (boxW + 8f) * 2 + boxW, y + boxH),
            label = "UPLOAD",
            value = String.format(Locale.US, "%.1f Mbps", uploadMbps),
            detail = "Zero-Alloc Slab",
            accent = emerald,
            bg = cardFill,
            border = borderGray,
            ink = inkDark,
            muted = mutedText
        )
        drawKpiBox(
            canvas = canvas,
            rect = RectF(MARGIN + (boxW + 8f) * 3, y, MARGIN + (boxW + 8f) * 3 + boxW, y + boxH),
            label = "IDLE LATENCY",
            value = String.format(Locale.US, "%.1f ms", latencyMs),
            detail = "Monotonic RTT",
            accent = cyan,
            bg = cardFill,
            border = borderGray,
            ink = inkDark,
            muted = mutedText
        )

        y += boxH + 24f

        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkDark
            textSize = 11.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("AI Network Diagnostic Analysis & ISP SLA Evidence Summary", MARGIN, y, sectionPaint)
        y += 16f

        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkDark
            textSize = 9.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderGray
            strokeWidth = 0.8f
        }
        canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, linePaint)
        y += 14f

        val wrappedLines = wrapReportLines(summaryMarkdown, maxCharsPerLine = 84)
        wrappedLines.take(36).forEach { line ->
            if (y <= PAGE_HEIGHT - 64f) {
                canvas.drawText(line, MARGIN, y, bodyPaint)
                y += 14f
            }
        }

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedText
            textSize = 8f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
        canvas.drawLine(MARGIN, PAGE_HEIGHT - 48f, PAGE_WIDTH - MARGIN, PAGE_HEIGHT - 48f, linePaint)
        canvas.drawText(
            "INTEGRITY SEAL (${integrityDigest.algorithm}): ${integrityDigest.shortSeal}  |  KEY ${integrityDigest.keyFingerprint}",
            MARGIN,
            PAGE_HEIGHT - 33f,
            footerPaint
        )
        canvas.drawText(
            "HMAC-SHA256: ${integrityDigest.hmacSignatureHex}  •  PulseNet Signed Evidence",
            MARGIN,
            PAGE_HEIGHT - 19f,
            footerPaint
        )
    }

    private fun writeAiFallbackPdf14(
        file: File,
        reportTitle: String,
        reportCategory: String,
        downloadMbps: Double,
        uploadMbps: Double,
        latencyMs: Double,
        healthGrade: String,
        summaryMarkdown: String,
        redactedMode: Boolean,
        integrityDigest: SignedReportDigest
    ) {
        val dateStamp = SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US).format(Date())
        val lines = buildList {
            add(reportTitle)
            add("Category: $reportCategory | Grade: $healthGrade | Redacted: $redactedMode | $dateStamp")
            add(
                String.format(
                    Locale.US,
                    "Download: %.1f Mbps | Upload: %.1f Mbps | Latency: %.1f ms",
                    downloadMbps,
                    uploadMbps,
                    latencyMs
                )
            )
            add("------------------------------------------------------------")
            addAll(wrapReportLines(summaryMarkdown, maxCharsPerLine = 78).take(34))
            add("------------------------------------------------------------")
            add("INTEGRITY SEAL (${integrityDigest.algorithm}): ${integrityDigest.shortSeal}")
            add("HMAC-SHA256: ${integrityDigest.hmacSignatureHex}")
            add("PAYLOAD SHA-256: ${integrityDigest.canonicalPayloadSha256}")
        }

        val streamContent = buildString {
            append("BT\n/F1 10 Tf\n36 800 Td\n14 TL\n")
            lines.forEachIndexed { idx, raw ->
                val safe = raw
                    .replace("\\", "\\\\")
                    .replace("(", "\\(")
                    .replace(")", "\\)")
                    .replace("—", "-")
                    .replace("–", "-")
                    .replace("•", "|")
                if (idx == 0) append("($safe) Tj\n") else append("T* ($safe) Tj\n")
            }
            append("ET\n")
        }
        val streamBytes = streamContent.toByteArray(Charsets.US_ASCII)

        val objects = listOf(
            "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n",
            "2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n",
            "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>\nendobj\n",
            "4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Courier >>\nendobj\n",
            "5 0 obj\n<< /Length ${streamBytes.size} >>\nstream\n$streamContent\nendstream\nendobj\n"
        )

        val pdf = StringBuilder("%PDF-1.4\n")
        val offsets = mutableListOf(0)
        objects.forEach { obj ->
            offsets.add(pdf.length)
            pdf.append(obj)
        }
        val xrefPos = pdf.length
        pdf.append("xref\n0 ${objects.size + 1}\n")
        pdf.append("0000000000 65535 f \n")
        offsets.drop(1).forEach { off ->
            pdf.append(String.format(Locale.US, "%010d 00000 n \n", off))
        }
        pdf.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xrefPos\n%%EOF\n")
        file.writeText(pdf.toString(), Charsets.US_ASCII)
    }

    private fun wrapReportLines(text: String, maxCharsPerLine: Int): List<String> {
        val result = mutableListOf<String>()
        text.lines().forEach { rawLine ->
            val cleaned = rawLine.trimEnd()
            if (cleaned.isEmpty()) {
                result.add("")
            } else {
                var remaining = cleaned
                while (remaining.length > maxCharsPerLine) {
                    val splitAt = remaining.lastIndexOf(' ', maxCharsPerLine).takeIf { it > 20 } ?: maxCharsPerLine
                    result.add(remaining.substring(0, splitAt).trimEnd())
                    remaining = remaining.substring(splitAt).trimStart()
                }
                if (remaining.isNotEmpty()) {
                    result.add(remaining)
                }
            }
        }
        return result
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

    private suspend fun launchPdfShare(
        context: Context,
        file: File,
        subject: String,
        body: String
    ) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            clipData = ClipData.newRawUri(subject, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, "Share ISP PDF Evidence Report").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        withContext(Dispatchers.Main) {
            context.startActivity(chooser)
        }
    }
}
