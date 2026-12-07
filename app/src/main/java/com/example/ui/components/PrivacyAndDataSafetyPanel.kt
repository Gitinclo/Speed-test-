package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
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
import com.example.ui.viewmodel.DataDeletionRequest
import com.example.ui.viewmodel.DataDeletionUiState

/**
 * Google Play Data Safety summary + in-app "Delete My Data" controls for local Room storage,
 * Firebase PDF Cloud Vault, and the optional Cloud Run control plane.
 */
@Composable
fun PrivacyAndDataSafetyControls(
    signedInEmail: String?,
    hasControlPlaneUrl: Boolean,
    deletionState: DataDeletionUiState,
    onExecuteDataDeletion: (DataDeletionRequest) -> Unit,
    onClearDeletionState: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expandedDataSafety by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        // Expandable Google Play Data Safety Summary
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(ObsidianBg)
                .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
                .testTag("settings_data_safety_card")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clickable { expandedDataSafety = !expandedDataSafety }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("settings_data_safety_toggle")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PrivacyTip,
                        contentDescription = null,
                        tint = SignalEmerald,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.privacy_data_safety_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = InkPrimary
                        )
                        Text(
                            text = stringResource(R.string.privacy_data_safety_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = SlateMuted
                        )
                    }
                }
                Icon(
                    imageVector = if (expandedDataSafety) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = SlateMuted
                )
            }

            AnimatedVisibility(visible = expandedDataSafety) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                        .testTag("settings_data_safety_details")
                ) {
                    Text(
                        text = stringResource(R.string.privacy_data_safety_bullet_local),
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted
                    )
                    Text(
                        text = stringResource(R.string.privacy_data_safety_bullet_vault),
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted
                    )
                    Text(
                        text = stringResource(R.string.privacy_data_safety_bullet_cloud),
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted
                    )
                    Text(
                        text = stringResource(R.string.privacy_data_safety_bullet_ai),
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateMuted
                    )
                    Text(
                        text = stringResource(R.string.privacy_data_safety_bullet_noads),
                        style = MaterialTheme.typography.bodySmall,
                        color = SignalEmerald
                    )
                }
            }
        }

        // Result banner if deletion just completed outside/after dialog
        if (deletionState is DataDeletionUiState.Completed) {
            val accent = if (deletionState.hadPartialError) AmberPulse else SignalEmerald
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.12f))
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(12.dp)
                    .testTag("delete_result_banner")
            ) {
                Text(
                    text = deletionState.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkPrimary
                )
            }
        }

        // Destructive "Delete My Data" trigger
        OutlinedButton(
            onClick = {
                onClearDeletionState()
                showDeleteDialog = true
            },
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalCoral),
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .testTag("settings_delete_my_data_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteForever,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.action_delete_my_data),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }

    if (showDeleteDialog) {
        DeleteMyDataDialog(
            signedInEmail = signedInEmail,
            hasControlPlaneUrl = hasControlPlaneUrl,
            deletionState = deletionState,
            onConfirm = onExecuteDataDeletion,
            onDismiss = {
                if (deletionState !is DataDeletionUiState.InProgress) {
                    showDeleteDialog = false
                }
            }
        )
    }
}

@Composable
private fun DeleteMyDataDialog(
    signedInEmail: String?,
    hasControlPlaneUrl: Boolean,
    deletionState: DataDeletionUiState,
    onConfirm: (DataDeletionRequest) -> Unit,
    onDismiss: () -> Unit
) {
    val isSignedIn = !signedInEmail.isNullOrBlank()
    var deleteLocal by remember { mutableStateOf(true) }
    var deleteVault by remember(isSignedIn) { mutableStateOf(isSignedIn) }
    var deleteCloud by remember(hasControlPlaneUrl) { mutableStateOf(hasControlPlaneUrl) }
    var signOutGoogle by remember { mutableStateOf(false) }

    val anySelected = deleteLocal || (deleteVault && isSignedIn) || (deleteCloud && hasControlPlaneUrl) || (signOutGoogle && isSignedIn)
    val isBusy = deletionState is DataDeletionUiState.InProgress
    val isFinished = deletionState is DataDeletionUiState.Completed

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardElevated,
        titleContentColor = InkPrimary,
        textContentColor = SlateMuted,
        modifier = Modifier.testTag("delete_my_data_dialog"),
        title = {
            Text(
                text = stringResource(R.string.delete_data_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                color = InkPrimary
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = stringResource(R.string.delete_data_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )

                DeletionOptionRow(
                    title = stringResource(R.string.delete_option_local_title),
                    description = stringResource(R.string.delete_option_local_desc),
                    checked = deleteLocal,
                    enabled = !isBusy && !isFinished,
                    onCheckedChange = { deleteLocal = it },
                    checkboxTag = "delete_option_local"
                )

                DeletionOptionRow(
                    title = stringResource(R.string.delete_option_vault_title),
                    description = if (isSignedIn) {
                        stringResource(R.string.delete_option_vault_desc_signed_in, signedInEmail.orEmpty())
                    } else {
                        stringResource(R.string.delete_option_vault_desc_signed_out)
                    },
                    checked = deleteVault && isSignedIn,
                    enabled = isSignedIn && !isBusy && !isFinished,
                    onCheckedChange = { deleteVault = it },
                    checkboxTag = "delete_option_vault"
                )

                DeletionOptionRow(
                    title = stringResource(R.string.delete_option_cloud_title),
                    description = stringResource(
                        if (hasControlPlaneUrl) {
                            R.string.delete_option_cloud_desc_configured
                        } else {
                            R.string.delete_option_cloud_desc_unconfigured
                        }
                    ),
                    checked = deleteCloud && hasControlPlaneUrl,
                    enabled = hasControlPlaneUrl && !isBusy && !isFinished,
                    onCheckedChange = { deleteCloud = it },
                    checkboxTag = "delete_option_cloud"
                )

                if (isSignedIn) {
                    DeletionOptionRow(
                        title = stringResource(R.string.delete_option_signout_title),
                        description = stringResource(R.string.delete_option_signout_desc),
                        checked = signOutGoogle,
                        enabled = !isBusy && !isFinished,
                        onCheckedChange = { signOutGoogle = it },
                        checkboxTag = "delete_option_signout"
                    )
                }

                if (isBusy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = ElectricCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.delete_data_in_progress),
                            style = MaterialTheme.typography.bodySmall,
                            color = ElectricCyan
                        )
                    }
                } else if (deletionState is DataDeletionUiState.Completed) {
                    val accent = if (deletionState.hadPartialError) AmberPulse else SignalEmerald
                    Text(
                        text = deletionState.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = accent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(CardSubtle)
                            .padding(10.dp)
                            .testTag("delete_dialog_result_text")
                    )
                }
            }
        },
        confirmButton = {
            if (isFinished) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan,
                        contentColor = CyanDeep
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("delete_done_button")
                ) {
                    Text(text = stringResource(R.string.delete_data_dismiss))
                }
            } else {
                Button(
                    onClick = {
                        onConfirm(
                            DataDeletionRequest(
                                deleteLocalTelemetry = deleteLocal,
                                deleteFirebaseVault = deleteVault && isSignedIn,
                                deleteCloudControlPlane = deleteCloud && hasControlPlaneUrl,
                                signOutGoogleAfterDelete = signOutGoogle && isSignedIn
                            )
                        )
                    },
                    enabled = anySelected && !isBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SignalCoral,
                        contentColor = CyanDeep
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("delete_confirm_button")
                ) {
                    Text(text = stringResource(R.string.delete_data_confirm_action))
                }
            }
        },
        dismissButton = {
            if (!isFinished) {
                TextButton(
                    onClick = onDismiss,
                    enabled = !isBusy,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("delete_cancel_button")
                ) {
                    Text(text = stringResource(R.string.action_cancel), color = SlateMuted)
                }
            }
        }
    )
}

@Composable
private fun DeletionOptionRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    checkboxTag: String
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ObsidianBg)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = if (enabled) onCheckedChange else null,
            enabled = enabled,
            colors = CheckboxDefaults.colors(
                checkedColor = SignalCoral,
                checkmarkColor = CyanDeep,
                uncheckedColor = SlateMuted
            ),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag(checkboxTag)
        )
        Column(modifier = Modifier.weight(1f).padding(top = 6.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) InkPrimary else SlateMuted
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted
            )
        }
    }
}

/**
 * Play Store Launch App Info & Legal Card displaying app version, build number, privacy posture,
 * recurring subscription terms, and generative AI advisory disclosure.
 */
@Composable
fun AppInfoAndLegalCard(
    versionName: String = BuildConfig.VERSION_NAME,
    versionCode: Int = BuildConfig.VERSION_CODE,
    modifier: Modifier = Modifier
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardElevated)
            .border(1.dp, GraphiteBorder, RoundedCornerShape(18.dp))
            .padding(16.dp)
            .testTag("settings_app_info_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = ElectricCyan,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = stringResource(R.string.settings_section_app_info),
                style = MaterialTheme.typography.titleLarge,
                color = InkPrimary
            )
        }
        Text(
            text = stringResource(R.string.app_info_version_fmt, versionName, versionCode),
            style = MaterialTheme.typography.labelLarge,
            color = ElectricCyan,
            modifier = Modifier.testTag("settings_app_version_text")
        )
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(ObsidianBg)
                .border(1.dp, GraphiteBorder, RoundedCornerShape(12.dp))
                .padding(12.dp)
        ) {
            Text(
                text = stringResource(R.string.app_info_privacy_note),
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted
            )
            Text(
                text = stringResource(R.string.app_info_billing_note),
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted
            )
            Text(
                text = stringResource(R.string.app_info_ai_note),
                style = MaterialTheme.typography.bodySmall,
                color = SlateMuted
            )
        }
    }
}
