package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.firebase.CloudPdfEvidenceReport
import com.example.data.firebase.GoogleVaultUser
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CardElevated
import com.example.ui.theme.CyanDeep
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GraphiteBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.SlateMuted
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun PdfEvidenceCloudVaultCard(
    vaultUser: GoogleVaultUser?,
    isAuthBusy: Boolean,
    isVaultSaving: Boolean,
    vaultReports: List<CloudPdfEvidenceReport>,
    statusMessage: String?,
    onExportPdfNow: () -> Unit,
    onSignInWithGoogle: () -> Unit,
    onSignOutGoogle: () -> Unit,
    onSaveReportToVault: () -> Unit,
    onReExportCloudReportPdf: (CloudPdfEvidenceReport) -> Unit,
    onDeleteCloudReport: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, ElectricCyan.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
            .padding(16.dp)
            .testTag("pdf_evidence_cloud_vault_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PictureAsPdf,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = stringResource(R.string.pdf_vault_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary
                    )
                    Text(
                        text = stringResource(R.string.pdf_vault_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted
                    )
                }
            }
        }

        // Direct 1-tap signed PDF export button (always available offline or online)
        Button(
            onClick = onExportPdfNow,
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = ElectricCyan,
                contentColor = CyanDeep
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .minimumInteractiveComponentSize()
                .testTag("copilot_export_pdf_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.PictureAsPdf,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.action_export_pdf_direct),
                style = MaterialTheme.typography.titleMedium
            )
        }

        // Google Sign-In / Signed-In Cloud Vault status row
        if (vaultUser == null) {
            OutlinedButton(
                onClick = onSignInWithGoogle,
                enabled = !isAuthBusy,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalEmerald),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("pdf_vault_google_signin_button")
            ) {
                if (isAuthBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = SignalEmerald
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                } else {
                    Icon(
                        imageVector = Icons.Rounded.AccountCircle,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = stringResource(R.string.pdf_vault_signin_google),
                    style = MaterialTheme.typography.titleSmall
                )
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ObsidianBg)
                    .border(1.dp, SignalEmerald.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("pdf_vault_signed_in_banner")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDone,
                        contentDescription = null,
                        tint = SignalEmerald,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = vaultUser.displayName,
                            style = MaterialTheme.typography.labelLarge,
                            color = InkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = vaultUser.email,
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onSignOutGoogle,
                    enabled = !isAuthBusy,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("pdf_vault_signout_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Logout,
                        contentDescription = stringResource(R.string.pdf_vault_signout),
                        tint = SlateMuted
                    )
                }
            }

            OutlinedButton(
                onClick = onSaveReportToVault,
                enabled = !isVaultSaving,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalEmerald),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("pdf_vault_save_report_button")
            ) {
                if (isVaultSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = SignalEmerald
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.CloudUpload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.copilot_action_save_vault),
                    style = MaterialTheme.typography.labelLarge
                )
            }

            if (vaultReports.isEmpty()) {
                Text(
                    text = stringResource(R.string.pdf_vault_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = SlateMuted,
                    modifier = Modifier.testTag("pdf_vault_empty_text")
                )
            } else {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pdf_vault_reports_list")
                ) {
                    vaultReports.take(6).forEach { report ->
                        CloudPdfReportRow(
                            report = report,
                            onReExportPdf = { onReExportCloudReportPdf(report) },
                            onDelete = { onDeleteCloudReport(report.id) }
                        )
                    }
                }
            }
        }

        if (!statusMessage.isNullOrBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianBg)
                    .border(1.dp, GraphiteBorder, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("pdf_vault_status_banner")
            ) {
                Icon(
                    imageVector = Icons.Rounded.VerifiedUser,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.labelMedium,
                    color = InkPrimary
                )
            }
        }
    }
}

@Composable
private fun CloudPdfReportRow(
    report: CloudPdfEvidenceReport,
    onReExportPdf: () -> Unit,
    onDelete: () -> Unit
) {
    val gradeColor = when (report.healthGrade) {
        "A" -> SignalEmerald
        "B" -> ElectricCyan
        "C" -> AmberPulse
        else -> SignalCoral
    }
    val dateLabel = remember(report.createdAt) {
        val date = report.createdAt?.toDate()
        if (date != null) {
            SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(date)
        } else {
            "Synced"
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
            .padding(10.dp)
            .testTag("cloud_pdf_report_item_${report.id}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(gradeColor.copy(alpha = 0.18f))
                    .border(1.dp, gradeColor, CircleShape)
            ) {
                Text(
                    text = report.healthGrade,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = gradeColor
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = report.reportTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "↓%.1f / ↑%.1f Mbps • %.0f ms • %s • HMAC %s…",
                        report.downloadMbps,
                        report.uploadMbps,
                        report.latencyMs,
                        dateLabel,
                        report.integrityHmacHex.take(8)
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = SlateMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onReExportPdf,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("cloud_pdf_reexport_${report.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.PictureAsPdf,
                    contentDescription = stringResource(R.string.action_export_pdf_short),
                    tint = ElectricCyan
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("cloud_pdf_delete_${report.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.cd_delete_cloud_pdf),
                    tint = SignalCoral
                )
            }
        }
    }
}
