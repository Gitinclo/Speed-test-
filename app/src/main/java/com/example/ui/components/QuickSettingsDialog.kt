package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.math.SpeedMath
import com.example.domain.model.HttpProtocolPreference
import com.example.domain.model.ServerRegion
import com.example.domain.model.SpeedTestRecord
import com.example.domain.model.SpeedUnit
import com.example.domain.model.TestMode
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CardElevated
import com.example.ui.theme.CardSubtle
import com.example.ui.theme.CyanDeep
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.SurfaceBase
import java.util.Locale

/**
 * Interactive settings dialog allowing users to switch between 'Quick' and 'Thorough' test modes
 * and choose a target server region.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickSettingsDialog(
    initialRegion: ServerRegion,
    initialMode: TestMode,
    initialDataCapMb: Int = 0,
    initialSaveHistory: Boolean = true,
    initialProtocolPreference: HttpProtocolPreference = HttpProtocolPreference.AUTO_HTTP2,
    initialSingleStreamEnabled: Boolean = false,
    onDismiss: () -> Unit,
    onApply: (ServerRegion, TestMode) -> Unit = { _, _ -> },
    onApplyProfile: ((ServerRegion, TestMode, Int, Boolean) -> Unit)? = null,
    onApplyProProfile: ((ServerRegion, TestMode, Int, Boolean, HttpProtocolPreference, Boolean) -> Unit)? = null
) {
    var selectedRegion by remember(initialRegion) { mutableStateOf(initialRegion) }
    var selectedMode by remember(initialMode) { mutableStateOf(initialMode) }
    var selectedDataCapMb by remember(initialDataCapMb) { mutableStateOf(initialDataCapMb) }
    var saveHistory by remember(initialSaveHistory) { mutableStateOf(initialSaveHistory) }
    var selectedProtocol by remember(initialProtocolPreference) { mutableStateOf(initialProtocolPreference) }
    var singleStreamEnabled by remember(initialSingleStreamEnabled) { mutableStateOf(initialSingleStreamEnabled) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceBase,
        titleContentColor = InkPrimary,
        textContentColor = InkPrimary,
        modifier = Modifier.testTag("quick_settings_dialog"),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Public,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.dialog_quick_settings_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = InkPrimary
                )
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = stringResource(R.string.dialog_section_test_mode),
                    style = MaterialTheme.typography.labelLarge,
                    color = SlateMuted
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TestModeOptionCard(
                        mode = TestMode.QUICK,
                        icon = Icons.Rounded.Bolt,
                        accent = ElectricCyan,
                        selected = selectedMode == TestMode.QUICK,
                        onClick = { selectedMode = TestMode.QUICK },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("mode_option_quick")
                    )
                    TestModeOptionCard(
                        mode = TestMode.THOROUGH,
                        icon = Icons.Rounded.Analytics,
                        accent = SignalEmerald,
                        selected = selectedMode == TestMode.THOROUGH,
                        onClick = { selectedMode = TestMode.THOROUGH },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("mode_option_thorough")
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = stringResource(R.string.dialog_section_server_region),
                    style = MaterialTheme.typography.labelLarge,
                    color = SlateMuted
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ServerRegion.entries.forEach { region ->
                        ServerRegionOptionRow(
                            region = region,
                            selected = selectedRegion == region,
                            onClick = { selectedRegion = region },
                            modifier = Modifier.testTag("region_option_${region.name.lowercase()}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = stringResource(R.string.dialog_section_data_cap),
                    style = MaterialTheme.typography.labelLarge,
                    color = SlateMuted
                )

                val dataCapOptions = listOf(0, 50, 150, 300, 500)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    dataCapOptions.forEach { capMb ->
                        val selected = selectedDataCapMb == capMb
                        val capLabel = if (capMb == 0) {
                            stringResource(R.string.cap_unlimited)
                        } else {
                            "$capMb MB"
                        }
                        FilterChip(
                            selected = selected,
                            onClick = { selectedDataCapMb = capMb },
                            label = { Text(capLabel) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ObsidianBg,
                                labelColor = SlateMuted,
                                selectedContainerColor = CardSubtle,
                                selectedLabelColor = ElectricCyan
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = GraphiteBorder,
                                selectedBorderColor = ElectricCyan.copy(alpha = 0.7f)
                            ),
                            modifier = Modifier.testTag("dialog_cap_${capMb}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianBg)
                        .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = stringResource(R.string.dialog_section_privacy),
                            style = MaterialTheme.typography.titleMedium,
                            color = InkPrimary
                        )
                        Text(
                            text = stringResource(R.string.dialog_privacy_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                    Switch(
                        checked = !saveHistory,
                        onCheckedChange = { isPrivate -> saveHistory = !isPrivate },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = CyanDeep,
                            checkedTrackColor = ElectricCyan,
                            uncheckedThumbColor = SlateMuted,
                            uncheckedTrackColor = SurfaceBase,
                            uncheckedBorderColor = GraphiteBorder
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("dialog_private_mode_switch")
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = stringResource(R.string.label_http_protocol),
                    style = MaterialTheme.typography.labelLarge,
                    color = SlateMuted
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    HttpProtocolPreference.entries.forEach { pref ->
                        val selected = selectedProtocol == pref
                        FilterChip(
                            selected = selected,
                            onClick = { selectedProtocol = pref },
                            label = { Text(pref.shortLabel) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ObsidianBg,
                                labelColor = SlateMuted,
                                selectedContainerColor = CardSubtle,
                                selectedLabelColor = ElectricCyan
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = GraphiteBorder,
                                selectedBorderColor = ElectricCyan.copy(alpha = 0.7f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("dialog_protocol_${pref.name.lowercase()}")
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianBg)
                        .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = stringResource(R.string.label_single_stream_check),
                            style = MaterialTheme.typography.titleMedium,
                            color = InkPrimary
                        )
                        Text(
                            text = stringResource(R.string.desc_single_stream_check),
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                    Switch(
                        checked = singleStreamEnabled,
                        onCheckedChange = { singleStreamEnabled = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = CyanDeep,
                            checkedTrackColor = SignalEmerald,
                            uncheckedThumbColor = SlateMuted,
                            uncheckedTrackColor = SurfaceBase,
                            uncheckedBorderColor = GraphiteBorder
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("dialog_single_stream_switch")
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("settings_dialog_cancel")
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = SlateMuted
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onApply(selectedRegion, selectedMode)
                    onApplyProfile?.invoke(selectedRegion, selectedMode, selectedDataCapMb, saveHistory)
                    onApplyProProfile?.invoke(
                        selectedRegion,
                        selectedMode,
                        selectedDataCapMb,
                        saveHistory,
                        selectedProtocol,
                        singleStreamEnabled
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricCyan,
                    contentColor = CyanDeep
                ),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("settings_dialog_apply")
            ) {
                Text(text = stringResource(R.string.action_apply_settings))
            }
        }
    )
}

@Composable
private fun TestModeOptionCard(
    mode: TestMode,
    icon: ImageVector,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) CardSubtle else ObsidianBg)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) accent.copy(alpha = 0.8f) else GraphiteBorder,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = icon,
                contentDescription = mode.displayName,
                tint = if (selected) accent else SlateMuted,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "${mode.durationSeconds}s",
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) accent else SlateMuted
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = mode.displayName,
            style = MaterialTheme.typography.titleMedium,
            color = if (selected) InkPrimary else SlateMuted,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "${mode.parallelStreams} streams • ${mode.pingProbes} pings",
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted,
            maxLines = 2
        )
    }
}

@Composable
private fun ServerRegionOptionRow(
    region: ServerRegion,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) CardSubtle else ObsidianBg)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) ElectricCyan.copy(alpha = 0.75f) else GraphiteBorder,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) ElectricCyan.copy(alpha = 0.16f) else CardElevated)
                    .border(
                        width = 1.dp,
                        color = if (selected) ElectricCyan.copy(alpha = 0.45f) else GraphiteBorder,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = region.code,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) ElectricCyan else SlateMuted
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = region.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (selected) InkPrimary else SlateMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = region.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(
            imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (selected) ElectricCyan else SlateMuted,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Bottom sheet offering PNG telemetry summary card export or pretty-printed JSON report sharing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareReportBottomSheet(
    record: SpeedTestRecord,
    unit: SpeedUnit,
    onDismiss: () -> Unit,
    onShareImage: () -> Unit,
    onShareJson: () -> Unit,
    onShareCsv: (() -> Unit)? = null,
    onSharePdf: (() -> Unit)? = null,
    isCsvLocked: Boolean = false,
    isPdfLocked: Boolean = false
) {
    val unitStr = when (unit) {
        SpeedUnit.MBPS -> stringResource(R.string.unit_mbps)
        SpeedUnit.MB_PER_SEC -> stringResource(R.string.unit_mb_per_sec)
        SpeedUnit.GBPS -> stringResource(R.string.unit_gbps)
    }
    val downStr = SpeedMath.formatSpeedForUnit(record.downloadMbps, unit)
    val upStr = SpeedMath.formatSpeedForUnit(record.uploadMbps, unit)
    val pingStr = String.format(Locale.US, "%.1f", record.pingMs)

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceBase,
        contentColor = InkPrimary,
        modifier = Modifier.testTag("share_report_sheet")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 10.dp)
                .padding(bottom = 26.dp)
        ) {
            Text(
                text = stringResource(R.string.share_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                color = InkPrimary
            )
            Text(
                text = stringResource(R.string.share_sheet_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = SlateMuted
            )

            // Snapshot preview pill
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CardElevated)
                    .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "↓ $downStr $unitStr",
                    style = MaterialTheme.typography.labelLarge,
                    color = ElectricCyan
                )
                Text(
                    text = "↑ $upStr $unitStr",
                    style = MaterialTheme.typography.labelLarge,
                    color = SignalEmerald
                )
                Text(
                    text = "$pingStr ms",
                    style = MaterialTheme.typography.labelLarge,
                    color = InkPrimary
                )
            }

            ShareFormatOptionCard(
                title = stringResource(R.string.share_option_image_title),
                description = stringResource(R.string.share_option_image_desc),
                icon = Icons.Rounded.Image,
                accent = ElectricCyan,
                onClick = onShareImage,
                modifier = Modifier.testTag("share_as_image_option")
            )

            ShareFormatOptionCard(
                title = stringResource(R.string.share_option_json_title),
                description = stringResource(R.string.share_option_json_desc),
                icon = Icons.Rounded.Code,
                accent = SignalEmerald,
                onClick = onShareJson,
                modifier = Modifier.testTag("share_as_json_option")
            )

            if (onShareCsv != null) {
                ShareFormatOptionCard(
                    title = stringResource(R.string.share_option_csv_title),
                    description = stringResource(R.string.share_option_csv_desc),
                    icon = if (isCsvLocked) Icons.Rounded.Lock else Icons.Rounded.TableChart,
                    accent = if (isCsvLocked) AmberPulse else ElectricCyan,
                    proBadge = isCsvLocked,
                    onClick = onShareCsv,
                    modifier = Modifier.testTag("share_as_csv_option")
                )
            }

            if (onSharePdf != null) {
                ShareFormatOptionCard(
                    title = stringResource(R.string.share_option_pdf_title),
                    description = stringResource(R.string.share_option_pdf_desc),
                    icon = if (isPdfLocked) Icons.Rounded.Lock else Icons.Rounded.PictureAsPdf,
                    accent = AmberPulse,
                    proBadge = isPdfLocked,
                    onClick = onSharePdf,
                    modifier = Modifier.testTag("share_as_pdf_option")
                )
            }
        }
    }
}

@Composable
private fun ShareFormatOptionCard(
    title: String,
    description: String,
    icon: ImageVector,
    accent: Color,
    proBadge: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .background(CardElevated)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(14.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(accent.copy(alpha = 0.14f))
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = accent,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary
                )
                if (proBadge) {
                    Text(
                        text = stringResource(R.string.pro_badge_short),
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberPulse,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(AmberPulse.copy(alpha = 0.16f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = SlateMuted
            )
        }
    }
}
