package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.diagnostics.MemoryAndStorageVitalsReport
import com.example.domain.diagnostics.PlayMemoryPolicyEvaluator
import com.example.domain.diagnostics.PolicyComplianceGrade
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CardElevated
import com.example.ui.theme.CardSubtle
import com.example.ui.theme.CyanDeep
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateMuted
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoryAndStorageVitalsCard(
    report: MemoryAndStorageVitalsReport?,
    isOptimizing: Boolean,
    lastOptimizationMessage: String?,
    onRefresh: () -> Unit,
    onOptimizeNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = when (report?.overallGrade) {
        PolicyComplianceGrade.EXCEEDS_SPEC -> SignalEmerald
        PolicyComplianceGrade.COMPLIANT -> ElectricCyan
        PolicyComplianceGrade.WARNING -> AmberPulse
        PolicyComplianceGrade.VIOLATION -> SignalCoral
        null -> ElectricCyan
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .padding(16.dp)
            .testTag("diag_ram_rom_vitals_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(
                        text = "RAM & ROM Vitals Monitor",
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Google Play Feb 2027 Memory & DEX Policy",
                        style = MaterialTheme.typography.labelSmall,
                        color = SlateMuted
                    )
                }
            }
            if (report != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(accent.copy(alpha = 0.16f))
                        .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .testTag("diag_ram_rom_grade_badge")
                ) {
                    Text(
                        text = report.overallGrade.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (report == null) {
            Text(
                text = "Tap Refresh Vitals to inspect live process RAM, background Bitmap retention, Room WAL compaction, and Play DEX/16 KB compliance.",
                style = MaterialTheme.typography.bodyMedium,
                color = SlateMuted
            )
        } else {
            Text(
                text = report.summaryHeadline,
                style = MaterialTheme.typography.bodyMedium,
                color = InkPrimary
            )

            // RAM Section
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ObsidianBg)
                    .border(1.dp, GraphiteBorder, RoundedCornerShape(14.dp))
                    .padding(12.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "DYNAMIC RAM (${report.ram.ramTier.label})",
                        style = MaterialTheme.typography.labelSmall,
                        color = ElectricCyan,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "%.1f MB / %.0f MB FG",
                            report.ram.totalPssMb,
                            report.ram.foregroundLimitMb
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = InkPrimary
                    )
                }

                val usageFraction = (report.ram.totalPssMb / report.ram.foregroundLimitMb)
                    .toFloat()
                    .coerceIn(0.015f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(CardSubtle)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(usageFraction)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(accent)
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    VitalsMetricTile(
                        label = "Dalvik Heap",
                        value = String.format(Locale.US, "%.1f MB", report.ram.dalvikHeapUsedMb),
                        sub = String.format(Locale.US, "Max %.0f MB", report.ram.dalvikHeapMaxMb),
                        modifier = Modifier.weight(1f)
                    )
                    VitalsMetricTile(
                        label = "Native Heap",
                        value = String.format(Locale.US, "%.1f MB", report.ram.nativeHeapAllocatedMb),
                        sub = String.format(Locale.US, "BG cap %.0f MB", report.ram.backgroundLimitMb),
                        modifier = Modifier.weight(1f)
                    )
                    VitalsMetricTile(
                        label = "BG Bitmaps",
                        value = String.format(Locale.US, "%.1f MB", report.ram.retainedBitmapMb),
                        sub = "Cap 200 MB",
                        valueColor = SignalEmerald,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(
                    text = "Trim hooks active: ${report.ram.lastTrimLevelLabel} (${report.ram.trimEventsHandled} trim events)",
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted
                )
            }

            // ROM Section
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ObsidianBg)
                    .border(1.dp, GraphiteBorder, RoundedCornerShape(14.dp))
                    .padding(12.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Storage,
                            contentDescription = null,
                            tint = SignalEmerald,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "ROM & STORAGE HYGIENE",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalEmerald,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "Data ${PlayMemoryPolicyEvaluator.formatBytes(report.rom.totalAppDataBytes)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = InkPrimary
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    VitalsMetricTile(
                        label = "Room + WAL",
                        value = PlayMemoryPolicyEvaluator.formatBytes(
                            report.rom.roomDatabaseBytes + report.rom.roomWalAndShmBytes
                        ),
                        sub = "WAL ${PlayMemoryPolicyEvaluator.formatBytes(report.rom.roomWalAndShmBytes)}",
                        modifier = Modifier.weight(1f)
                    )
                    VitalsMetricTile(
                        label = "Share Cache",
                        value = PlayMemoryPolicyEvaluator.formatBytes(report.rom.shareCacheBytes),
                        sub = "${report.rom.shareCacheFileCount}/${report.rom.maxShareCacheFiles} files",
                        modifier = Modifier.weight(1f)
                    )
                    VitalsMetricTile(
                        label = "APK / DEX",
                        value = if (report.rom.apkCodeSizeMb > 0.0) {
                            String.format(Locale.US, "%.1f MB", report.rom.apkCodeSizeMb)
                        } else {
                            "R8 Full"
                        },
                        sub = "Target >=25%",
                        modifier = Modifier.weight(1f)
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ComplianceChip("R8 Full Mode")
                    ComplianceChip("16 KB Page Aligned")
                    ComplianceChip("No Moshi/Reflect")
                    ComplianceChip("0-Bitmap Canvas")
                    ComplianceChip("Auto WAL Compact")
                }
            }
        }

        if (!lastOptimizationMessage.isNullOrBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SignalEmerald.copy(alpha = 0.12f))
                    .border(1.dp, SignalEmerald.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("diag_ram_rom_status_banner")
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = SignalEmerald,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = lastOptimizationMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkPrimary
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = onRefresh,
                enabled = !isOptimizing,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ElectricCyan),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("diag_ram_rom_refresh_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = "Refresh", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            Button(
                onClick = onOptimizeNow,
                enabled = !isOptimizing,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricCyan,
                    contentColor = CyanDeep
                ),
                modifier = Modifier
                    .weight(1.4f)
                    .height(48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("diag_ram_rom_optimize_button")
            ) {
                if (isOptimizing) {
                    CircularProgressIndicator(
                        color = CyanDeep,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.CleaningServices,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isOptimizing) "Optimizing…" else "Trim & Compact",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun VitalsMetricTile(
    label: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier,
    valueColor: Color = InkPrimary
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(CardSubtle)
            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = valueColor,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = sub,
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ComplianceChip(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(CardSubtle)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = ElectricCyan
        )
    }
}
