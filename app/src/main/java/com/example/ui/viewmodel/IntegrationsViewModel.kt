package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.integrations.IntegrationsRepository
import com.example.data.subscription.SubscriptionRepository
import com.example.domain.integrations.DataResidencyRegion
import com.example.domain.integrations.IntegrationActionResult
import com.example.domain.integrations.IntegrationAuditRecord
import com.example.domain.integrations.IntegrationAuditVerdict
import com.example.domain.integrations.IntegrationComplianceSettings
import com.example.domain.integrations.IntegrationPlanTier
import com.example.domain.integrations.IntegrationScope
import com.example.domain.integrations.IntegrationSecurityCodec
import com.example.domain.integrations.MonthlyMeteredUsage
import com.example.domain.integrations.ScopedApiKeyRecord
import com.example.domain.integrations.SignedWebhookEnvelope
import com.example.domain.integrations.WebhookEndpointRecord
import com.example.domain.integrations.WebhookEventType
import com.example.domain.subscription.EntitlementState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class IntegrationsTab(val label: String) {
    OVERVIEW("Overview"),
    WEBHOOKS("Webhooks"),
    API_KEYS("API Keys"),
    AUDIT("Audit")
}

data class OneTimeSecretReveal(
    val title: String,
    val secretValue: String,
    val subtitle: String
)

data class IntegrationsUiState(
    val tenantId: String = "",
    val selectedTab: IntegrationsTab = IntegrationsTab.OVERVIEW,
    val entitlement: EntitlementState = EntitlementState(),
    val planTier: IntegrationPlanTier = IntegrationPlanTier.STARTER,
    val monthlyUsage: MonthlyMeteredUsage = MonthlyMeteredUsage(
        monthKey = IntegrationsRepository.currentMonthKey(),
        planTier = IntegrationPlanTier.STARTER
    ),
    val webhooks: List<WebhookEndpointRecord> = emptyList(),
    val apiKeys: List<ScopedApiKeyRecord> = emptyList(),
    val complianceSettings: IntegrationComplianceSettings = IntegrationComplianceSettings(),
    val auditLedger: List<IntegrationAuditRecord> = emptyList(),
    val auditFilter: IntegrationAuditVerdict? = null,
    val auditChainVerified: Boolean = true,
    val oneTimeSecret: OneTimeSecretReveal? = null,
    val lastTestedWebhookId: String? = null,
    val lastSignedEnvelope: SignedWebhookEnvelope? = null,
    val statusBanner: String? = null,
    val isStatusError: Boolean = false,
    val isBusy: Boolean = false
) {
    val activeWebhookCount: Int get() = webhooks.size
    val activeApiKeyCount: Int get() = apiKeys.count { it.isActive() }
    val filteredAuditLedger: List<IntegrationAuditRecord>
        get() = if (auditFilter == null) auditLedger else auditLedger.filter { it.verdict == auditFilter }
}

private data class IntegrationsTransientState(
    val selectedTab: IntegrationsTab = IntegrationsTab.OVERVIEW,
    val auditFilter: IntegrationAuditVerdict? = null,
    val oneTimeSecret: OneTimeSecretReveal? = null,
    val lastTestedWebhookId: String? = null,
    val lastSignedEnvelope: SignedWebhookEnvelope? = null,
    val statusBanner: String? = null,
    val isStatusError: Boolean = false,
    val isBusy: Boolean = false
)

class IntegrationsViewModel(
    private val integrationsRepository: IntegrationsRepository,
    private val subscriptionRepository: SubscriptionRepository
) : ViewModel() {

    private val transient = MutableStateFlow(IntegrationsTransientState())

    private val coreDataFlow = combine(
        subscriptionRepository.entitlementFlow,
        integrationsRepository.monthlyUsage,
        integrationsRepository.webhooks,
        integrationsRepository.apiKeys,
        integrationsRepository.complianceSettings
    ) { entitlement, usage, webhooks, keys, compliance ->
        CoreIntegrationsBundle(entitlement, usage, webhooks, keys, compliance)
    }

    val uiState: StateFlow<IntegrationsUiState> = combine(
        coreDataFlow,
        integrationsRepository.auditLedger,
        transient
    ) { core, auditRows, ui ->
        val chainValid = IntegrationSecurityCodec.verifyAuditChain(auditRows.asReversed())
        IntegrationsUiState(
            tenantId = integrationsRepository.tenantId,
            selectedTab = ui.selectedTab,
            entitlement = core.entitlement,
            planTier = core.usage.planTier,
            monthlyUsage = core.usage,
            webhooks = core.webhooks,
            apiKeys = core.apiKeys,
            complianceSettings = core.compliance,
            auditLedger = auditRows,
            auditFilter = ui.auditFilter,
            auditChainVerified = chainValid,
            oneTimeSecret = ui.oneTimeSecret,
            lastTestedWebhookId = ui.lastTestedWebhookId,
            lastSignedEnvelope = ui.lastSignedEnvelope,
            statusBanner = ui.statusBanner,
            isStatusError = ui.isStatusError,
            isBusy = ui.isBusy
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = IntegrationsUiState(tenantId = integrationsRepository.tenantId)
    )

    fun selectTab(tab: IntegrationsTab) {
        transient.value = transient.value.copy(selectedTab = tab)
    }

    fun setAuditFilter(verdict: IntegrationAuditVerdict?) {
        transient.value = transient.value.copy(auditFilter = verdict)
    }

    fun dismissOneTimeSecret() {
        transient.value = transient.value.copy(oneTimeSecret = null)
    }

    fun clearBanner() {
        transient.value = transient.value.copy(statusBanner = null, isStatusError = false)
    }

    fun createWebhook(
        name: String,
        targetUrl: String,
        events: Set<WebhookEventType>,
        redactPii: Boolean
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            when (val res = integrationsRepository.createWebhook(name, targetUrl, events, redactPii)) {
                is IntegrationActionResult.Success -> {
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusBanner = res.message,
                        isStatusError = false,
                        oneTimeSecret = OneTimeSecretReveal(
                            title = "Webhook Signing Secret (Shown Once)",
                            secretValue = res.data.plainSigningSecret,
                            subtitle = "Verify X-PulseNet-Signature HMAC-SHA256 using this secret. Stored encrypted in vault."
                        )
                    )
                }
                is IntegrationActionResult.Blocked -> {
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusBanner = res.reason,
                        isStatusError = true
                    )
                }
            }
        }
    }

    fun toggleWebhook(webhookId: String, enabled: Boolean) {
        viewModelScope.launch {
            when (val res = integrationsRepository.setWebhookEnabled(webhookId, enabled)) {
                is IntegrationActionResult.Success -> {
                    transient.value = transient.value.copy(statusBanner = res.message, isStatusError = false)
                }
                is IntegrationActionResult.Blocked -> {
                    transient.value = transient.value.copy(statusBanner = res.reason, isStatusError = true)
                }
            }
        }
    }

    fun deleteWebhook(webhookId: String) {
        viewModelScope.launch {
            when (val res = integrationsRepository.deleteWebhook(webhookId)) {
                is IntegrationActionResult.Success -> {
                    transient.value = transient.value.copy(statusBanner = res.message, isStatusError = false)
                }
                is IntegrationActionResult.Blocked -> {
                    transient.value = transient.value.copy(statusBanner = res.reason, isStatusError = true)
                }
            }
        }
    }

    fun sendSignedTestWebhook(webhookId: String, dispatchOverNetwork: Boolean = false) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            when (val res = integrationsRepository.sendSignedTestWebhook(webhookId, dispatchOverNetwork)) {
                is IntegrationActionResult.Success -> {
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusBanner = res.data.summary,
                        isStatusError = false,
                        lastTestedWebhookId = webhookId,
                        lastSignedEnvelope = res.data.envelope
                    )
                }
                is IntegrationActionResult.Blocked -> {
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusBanner = res.reason,
                        isStatusError = true
                    )
                }
            }
        }
    }

    fun testReplayDefense() {
        val envelope = transient.value.lastSignedEnvelope ?: return
        val webhookId = transient.value.lastTestedWebhookId ?: return
        viewModelScope.launch {
            val result = integrationsRepository.verifyReplayRejection(envelope, webhookId)
            val msg = if (!result.valid) {
                "Replay defense active: ${result.reason}"
            } else {
                "Warning: replay was not blocked."
            }
            transient.value = transient.value.copy(
                statusBanner = msg,
                isStatusError = result.valid
            )
        }
    }

    fun issueScopedApiKey(
        label: String,
        scopes: Set<IntegrationScope>,
        ttlHours: Int
    ) {
        viewModelScope.launch {
            transient.value = transient.value.copy(isBusy = true)
            when (val res = integrationsRepository.issueScopedApiKey(label, scopes, ttlHours)) {
                is IntegrationActionResult.Success -> {
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusBanner = res.message,
                        isStatusError = false,
                        oneTimeSecret = OneTimeSecretReveal(
                            title = "Scoped API Key (Shown Once)",
                            secretValue = res.data.plainSecretKey,
                            subtitle = "Prefix ${res.data.record.keyPrefix}... • Only a one-way SHA-256 hash is stored."
                        )
                    )
                }
                is IntegrationActionResult.Blocked -> {
                    transient.value = transient.value.copy(
                        isBusy = false,
                        statusBanner = res.reason,
                        isStatusError = true
                    )
                }
            }
        }
    }

    fun revokeApiKey(keyId: String) {
        viewModelScope.launch {
            when (val res = integrationsRepository.revokeApiKey(keyId)) {
                is IntegrationActionResult.Success -> {
                    transient.value = transient.value.copy(statusBanner = res.message, isStatusError = false)
                }
                is IntegrationActionResult.Blocked -> {
                    transient.value = transient.value.copy(statusBanner = res.reason, isStatusError = true)
                }
            }
        }
    }

    fun updateComplianceSettings(
        region: DataResidencyRegion,
        cmekKeyId: String,
        overageOptIn: Boolean
    ) {
        viewModelScope.launch {
            when (val res = integrationsRepository.updateComplianceSettings(region, cmekKeyId, overageOptIn)) {
                is IntegrationActionResult.Success -> {
                    transient.value = transient.value.copy(statusBanner = res.message, isStatusError = false)
                }
                is IntegrationActionResult.Blocked -> {
                    transient.value = transient.value.copy(statusBanner = res.reason, isStatusError = true)
                }
            }
        }
    }

    private data class CoreIntegrationsBundle(
        val entitlement: EntitlementState,
        val usage: MonthlyMeteredUsage,
        val webhooks: List<WebhookEndpointRecord>,
        val apiKeys: List<ScopedApiKeyRecord>,
        val compliance: IntegrationComplianceSettings
    )

    companion object {
        fun factory(
            integrationsRepository: IntegrationsRepository,
            subscriptionRepository: SubscriptionRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return IntegrationsViewModel(
                    integrationsRepository = integrationsRepository,
                    subscriptionRepository = subscriptionRepository
                ) as T
            }
        }
    }
}
