package com.example.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Troubleshoot
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Troubleshoot
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.AppContainer
import com.example.R
import com.example.ui.navigation.PulseNetRoute
import com.example.ui.screens.AiCopilotScreen
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.IntegrationsConsoleScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SubscriptionPaywallScreen
import com.example.ui.screens.TestDashboardScreen
import com.example.ui.theme.CardSubtle
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.SurfaceBase
import com.example.ui.viewmodel.AiCopilotViewModel
import com.example.ui.viewmodel.CloudSyncViewModel
import com.example.ui.viewmodel.DiagnosticsViewModel
import com.example.ui.viewmodel.HistoryViewModel
import com.example.ui.viewmodel.IntegrationsViewModel
import com.example.ui.viewmodel.SettingsViewModel
import com.example.ui.viewmodel.SpeedTestViewModel
import com.example.ui.viewmodel.SubscriptionViewModel

private data class NavDestinationItem(
    val route: PulseNetRoute,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
fun PulseNetApp(
    appContainer: AppContainer,
    openHistoryInitially: Boolean = false
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val speedTestViewModel: SpeedTestViewModel = viewModel(
        factory = SpeedTestViewModel.factory(
            engine = appContainer.speedTestEngine,
            connectivityMonitor = appContainer.connectivityMonitor,
            historyRepository = appContainer.historyRepository,
            settingsRepository = appContainer.settingsRepository,
            isForegroundRunningFlag = appContainer.isForegroundTestRunning,
            decisionEvaluationRepository = appContainer.decisionEvaluationRepository,
            networkHealthRepository = appContainer.networkHealthRepository
        )
    )
    val historyViewModel: HistoryViewModel = viewModel(
        factory = HistoryViewModel.factory(
            historyRepository = appContainer.historyRepository,
            networkHealthRepository = appContainer.networkHealthRepository,
            settingsRepository = appContainer.settingsRepository,
            monitorScheduler = appContainer.backgroundMonitorScheduler,
            subscriptionRepository = appContainer.subscriptionRepository,
            decisionEvaluationRepository = appContainer.decisionEvaluationRepository
        )
    )
    val diagnosticsViewModel: DiagnosticsViewModel = viewModel(
        factory = DiagnosticsViewModel.factory(
            diagnosticsEngine = appContainer.networkDiagnosticsEngine,
            settingsRepository = appContainer.settingsRepository,
            historyRepository = appContainer.historyRepository,
            cloudSyncPreferencesRepository = appContainer.cloudSyncPreferencesRepository,
            memoryAndStorageOptimizer = appContainer.memoryAndStorageOptimizer
        )
    )
    val settingsViewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(
            settingsRepository = appContainer.settingsRepository,
            networkHealthRepository = appContainer.networkHealthRepository,
            speedTestEngine = appContainer.speedTestEngine,
            monitorScheduler = appContainer.backgroundMonitorScheduler,
            historyRepository = appContainer.historyRepository,
            decisionEvaluationRepository = appContainer.decisionEvaluationRepository,
            pdfVaultRepository = appContainer.pdfVaultRepository,
            googleAuthManager = appContainer.googleAuthManager,
            cloudControlPlaneClient = appContainer.cloudControlPlaneClient,
            cloudSyncPreferencesRepository = appContainer.cloudSyncPreferencesRepository,
            telemetryIntegritySigner = appContainer.telemetryIntegritySigner
        )
    )
    val subscriptionViewModel: SubscriptionViewModel = viewModel(
        factory = SubscriptionViewModel.factory(
            subscriptionRepository = appContainer.subscriptionRepository,
            playBillingClientManager = appContainer.playBillingClientManager,
            guardrailQuotaRepository = appContainer.guardrailQuotaRepository,
            telemetryIntegritySigner = appContainer.telemetryIntegritySigner
        )
    )

    val cloudSyncViewModel: CloudSyncViewModel = viewModel(
        factory = CloudSyncViewModel.factory(
            cloudSyncPreferencesRepository = appContainer.cloudSyncPreferencesRepository,
            cloudControlPlaneClient = appContainer.cloudControlPlaneClient,
            historyRepository = appContainer.historyRepository,
            settingsRepository = appContainer.settingsRepository,
            subscriptionRepository = appContainer.subscriptionRepository,
            telemetryIntegritySigner = appContainer.telemetryIntegritySigner
        )
    )

    val aiCopilotViewModel: AiCopilotViewModel = viewModel(
        factory = AiCopilotViewModel.factory(
            aiRepository = appContainer.aiCopilotRepository,
            historyRepository = appContainer.historyRepository,
            settingsRepository = appContainer.settingsRepository,
            googleAuthManager = appContainer.googleAuthManager,
            pdfVaultRepository = appContainer.pdfVaultRepository
        )
    )

    val integrationsViewModel: IntegrationsViewModel = viewModel(
        factory = IntegrationsViewModel.factory(
            integrationsRepository = appContainer.integrationsRepository,
            subscriptionRepository = appContainer.subscriptionRepository
        )
    )

    val entitlement by subscriptionViewModel.entitlement.collectAsStateWithLifecycle()
    val guardrailHealth by subscriptionViewModel.guardrailHealth.collectAsStateWithLifecycle()
    val auditLedger by subscriptionViewModel.auditLedger.collectAsStateWithLifecycle()
    val cloudSyncState by cloudSyncViewModel.uiState.collectAsStateWithLifecycle()
    val integrationsState by integrationsViewModel.uiState.collectAsStateWithLifecycle()

    val navItems = remember {
        listOf(
            NavDestinationItem(
                route = PulseNetRoute.Test,
                labelRes = R.string.nav_test,
                selectedIcon = Icons.Rounded.Speed,
                unselectedIcon = Icons.Outlined.Speed,
                testTag = "nav_tab_test"
            ),
            NavDestinationItem(
                route = PulseNetRoute.Diagnostics,
                labelRes = R.string.nav_diagnostics,
                selectedIcon = Icons.Rounded.Troubleshoot,
                unselectedIcon = Icons.Outlined.Troubleshoot,
                testTag = "nav_tab_diagnostics"
            ),
            NavDestinationItem(
                route = PulseNetRoute.Copilot,
                labelRes = R.string.nav_copilot,
                selectedIcon = Icons.Rounded.AutoAwesome,
                unselectedIcon = Icons.Outlined.AutoAwesome,
                testTag = "nav_tab_copilot"
            ),
            NavDestinationItem(
                route = PulseNetRoute.History,
                labelRes = R.string.nav_history,
                selectedIcon = Icons.Rounded.History,
                unselectedIcon = Icons.Outlined.History,
                testTag = "nav_tab_history"
            ),
            NavDestinationItem(
                route = PulseNetRoute.Settings,
                labelRes = R.string.nav_settings,
                selectedIcon = Icons.Rounded.Settings,
                unselectedIcon = Icons.Outlined.Settings,
                testTag = "nav_tab_settings"
            )
        )
    }

    LaunchedEffect(openHistoryInitially) {
        if (openHistoryInitially) {
            navController.navigate(PulseNetRoute.History) {
                launchSingleTop = true
            }
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val isFullScreenSubRoute = currentDestination?.hasRoute(PulseNetRoute.Paywall::class) == true ||
        currentDestination?.hasRoute(PulseNetRoute.Integrations::class) == true

    val navigateToTab: (PulseNetRoute) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    val openPaywall: () -> Unit = {
        subscriptionViewModel.refreshBillingCatalog()
        navController.navigate(PulseNetRoute.Paywall) {
            launchSingleTop = true
        }
    }

    val openIntegrations: () -> Unit = {
        navController.navigate(PulseNetRoute.Integrations) {
            launchSingleTop = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 640.dp

        Scaffold(
            containerColor = ObsidianBg,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavRail && !isFullScreenSubRoute) {
                    NavigationBar(
                        containerColor = SurfaceBase,
                        contentColor = InkPrimary
                    ) {
                        navItems.forEach { item ->
                            val selected = currentDestination?.hasRoute(item.route::class) == true
                            val label = stringResource(item.labelRes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = ElectricCyan,
                                    selectedTextColor = ElectricCyan,
                                    indicatorColor = CardSubtle,
                                    unselectedIconColor = SlateMuted,
                                    unselectedTextColor = SlateMuted
                                ),
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail && !isFullScreenSubRoute) {
                    NavigationRail(
                        containerColor = SurfaceBase,
                        contentColor = InkPrimary
                    ) {
                        navItems.forEach { item ->
                            val selected = currentDestination?.hasRoute(item.route::class) == true
                            val label = stringResource(item.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = ElectricCyan,
                                    selectedTextColor = ElectricCyan,
                                    indicatorColor = CardSubtle,
                                    unselectedIconColor = SlateMuted,
                                    unselectedTextColor = SlateMuted
                                ),
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = PulseNetRoute.Test,
                    modifier = Modifier.weight(1f)
                ) {
                    composable<PulseNetRoute.Test> {
                        val uiState by speedTestViewModel.uiState.collectAsStateWithLifecycle()
                        val settings by speedTestViewModel.settings.collectAsStateWithLifecycle()
                        val recentRecords by speedTestViewModel.recentRecords.collectAsStateWithLifecycle()
                        val showMetered by speedTestViewModel.showMeteredWarning.collectAsStateWithLifecycle()
                        val decisionsByRecordId by speedTestViewModel.decisionsByRecordId.collectAsStateWithLifecycle()
                        val decisionScoringState by speedTestViewModel.decisionScoringState.collectAsStateWithLifecycle()
                        val lastSessionSummary by speedTestViewModel.lastSessionSummary.collectAsStateWithLifecycle()

                        TestDashboardScreen(
                            uiState = uiState,
                            settings = settings,
                            recentRecords = recentRecords,
                            showMeteredWarning = showMetered,
                            snackbarHostState = snackbarHostState,
                            onToggleUnit = speedTestViewModel::toggleUnit,
                            onStartClick = speedTestViewModel::onStartClicked,
                            onAbortClick = speedTestViewModel::abortTest,
                            onConfirmMetered = speedTestViewModel::confirmMeteredStart,
                            onDismissMetered = speedTestViewModel::dismissMeteredWarning,
                            onRefreshNetwork = speedTestViewModel::refreshNetworkContext,
                            onUpdateTestProfile = { region, mode ->
                                speedTestViewModel.updateTestProfile(region, mode)
                            },
                            onUpdateExtendedProfile = { region, mode, capMb, saveHistory ->
                                speedTestViewModel.updateTestProfile(region, mode, capMb, saveHistory)
                            },
                            onUpdateProProfile = { region, mode, capMb, saveHistory, proto, singleStream ->
                                speedTestViewModel.updateTestProfile(
                                    region = region,
                                    mode = mode,
                                    dataCapMb = capMb,
                                    saveHistoryEnabled = saveHistory,
                                    httpProtocolPreference = proto,
                                    singleStreamComparisonEnabled = singleStream
                                )
                            },
                            onNavigateToDiagnostics = { navigateToTab(PulseNetRoute.Diagnostics) },
                            onAiAnalyzeRecord = { record ->
                                aiCopilotViewModel.inspectSpeedTestRecord(
                                    record = record,
                                    sourceLabel = "Test Dashboard Summary",
                                    autoRunAdvisor = true
                                )
                                navigateToTab(PulseNetRoute.Copilot)
                            },
                            onAiDraftIspTicket = { record ->
                                aiCopilotViewModel.openTicketDrafterForRecord(
                                    record = record,
                                    sourceLabel = "Test Dashboard SLA Dispute"
                                )
                                navigateToTab(PulseNetRoute.Copilot)
                            },
                            decisionsByRecordId = decisionsByRecordId,
                            decisionScoringState = decisionScoringState,
                            onScoreRecordWithGemini = speedTestViewModel::scoreRecordWithGemini,
                            lastSessionSummary = lastSessionSummary,
                            onOpenHistory = { navigateToTab(PulseNetRoute.History) },
                            onRunHealthCheck = historyViewModel::runHealthCheckNow,
                            entitlement = entitlement,
                            onOpenPaywall = openPaywall
                        )
                    }

                    composable<PulseNetRoute.Diagnostics> {
                        val diagState by diagnosticsViewModel.uiState.collectAsStateWithLifecycle()

                        DiagnosticsScreen(
                            uiState = diagState,
                            onRunAll = diagnosticsViewModel::runAllDiagnostics,
                            onCancelAll = diagnosticsViewModel::cancelAll,
                            onRunLanWan = diagnosticsViewModel::runLanWanDiagnostic,
                            onRunDualStack = diagnosticsViewModel::runDualStackDiagnostic,
                            onRunMultiRegion = diagnosticsViewModel::runMultiRegionDiagnostic,
                            hasProAccess = entitlement.hasProAccess(),
                            onUnlockPro = openPaywall,
                            onSelectSocketLabConnections = diagnosticsViewModel::updateSocketLabTargetConnections,
                            onSelectSocketLabRamGb = diagnosticsViewModel::updateSocketLabRamBudget,
                            onSelectConcurrencyPreset = diagnosticsViewModel::selectConcurrencyPreset,
                            onRunConcurrencyBenchmark = diagnosticsViewModel::runConcurrencyBenchmark,
                            onSelectPqcTarget = diagnosticsViewModel::selectPqcScanTarget,
                            onRunTlsPqcAudit = diagnosticsViewModel::runTlsPqcAudit,
                            onSelectProtocolTarget = diagnosticsViewModel::selectProtocolSuiteTarget,
                            onRunProtocolSuiteAudit = diagnosticsViewModel::runProtocolBurstPrivacyAudit,
                            onRefreshMemoryVitals = diagnosticsViewModel::refreshMemoryAndStorageVitals,
                            onOptimizeMemoryStorage = diagnosticsViewModel::runMemoryAndStorageOptimization,
                            onAiAnalyzeDiagnostics = {
                                aiCopilotViewModel.inspectDiagnostics(
                                    diagState = diagState,
                                    autoRunAdvisor = true
                                )
                                navigateToTab(PulseNetRoute.Copilot)
                            }
                        )
                    }

                    composable<PulseNetRoute.Copilot> {
                        val copilotState by aiCopilotViewModel.uiState.collectAsStateWithLifecycle()

                        AiCopilotScreen(
                            uiState = copilotState,
                            snackbarHostState = snackbarHostState,
                            onSelectMode = aiCopilotViewModel::selectMode,
                            onRunAdvisor = aiCopilotViewModel::runAdvisorAnalysis,
                            onSendChat = aiCopilotViewModel::sendChatMessage,
                            onResetChat = aiCopilotViewModel::resetChat,
                            onSelectTicketTone = aiCopilotViewModel::selectTicketTone,
                            onUpdateTicketNotes = aiCopilotViewModel::updateTicketExtraNotes,
                            onGenerateTicket = aiCopilotViewModel::generateIspTicket,
                            onSelectVisionImage = aiCopilotViewModel::selectVisionImage,
                            onUpdateVisionPrompt = aiCopilotViewModel::updateVisionPrompt,
                            onAnalyzePhoto = aiCopilotViewModel::analyzeSelectedPhoto,
                            onTrySilentSignIn = aiCopilotViewModel::trySilentGoogleSignIn,
                            onSignInWithGoogle = aiCopilotViewModel::signInWithGoogle,
                            onSignOutGoogle = aiCopilotViewModel::signOutGoogle,
                            onExportPdfNow = { ctx ->
                                aiCopilotViewModel.exportAndOptionallySaveCurrentPdf(
                                    context = ctx,
                                    saveToCloudVault = copilotState.vaultUser != null
                                )
                            },
                            onSaveReportToVault = aiCopilotViewModel::saveCurrentReportToCloudVaultOnly,
                            onReExportCloudReportPdf = aiCopilotViewModel::reExportCloudReportAsPdf,
                            onDeleteCloudReport = aiCopilotViewModel::deleteCloudReport
                        )
                    }

                    composable<PulseNetRoute.History> {
                        val historyState by historyViewModel.uiState.collectAsStateWithLifecycle()

                        HistoryScreen(
                            uiState = historyState,
                            onSelectFilter = historyViewModel::selectFilter,
                            onDeleteRecord = historyViewModel::deleteRecord,
                            onClearAll = historyViewModel::clearAll,
                            onNavigateToTest = { navigateToTab(PulseNetRoute.Test) },
                            onRunHealthCheck = historyViewModel::runHealthCheckNow,
                            onOpenPaywall = openPaywall,
                            onAiAnalyzeRecord = { record ->
                                aiCopilotViewModel.inspectSpeedTestRecord(
                                    record = record,
                                    sourceLabel = "History Record",
                                    autoRunAdvisor = true
                                )
                                navigateToTab(PulseNetRoute.Copilot)
                            },
                            onAiDraftIspTicket = { record ->
                                aiCopilotViewModel.openTicketDrafterForRecord(
                                    record = record,
                                    sourceLabel = "History Record"
                                )
                                navigateToTab(PulseNetRoute.Copilot)
                            },
                            onSelectVerdictFilter = historyViewModel::selectVerdictFilter,
                            onSelectSort = historyViewModel::selectSort,
                            onScoreRecordWithGemini = historyViewModel::scoreRecordWithGemini
                        )
                    }

                    composable<PulseNetRoute.Settings> {
                        val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
                        val verification by settingsViewModel.verificationState.collectAsStateWithLifecycle()
                        val latestHealthLog by settingsViewModel.latestHealthLog.collectAsStateWithLifecycle()
                        val dataDeletionState by settingsViewModel.dataDeletionState.collectAsStateWithLifecycle()
                        val copilotState by aiCopilotViewModel.uiState.collectAsStateWithLifecycle()
                        val settingsContext = androidx.compose.ui.platform.LocalContext.current

                        SettingsScreen(
                            settings = settings,
                            verificationState = verification,
                            latestHealthLog = latestHealthLog,
                            entitlement = entitlement,
                            guardrailHealth = guardrailHealth,
                            auditLedger = auditLedger,
                            cloudSyncState = cloudSyncState,
                            onToggleCloudSync = cloudSyncViewModel::setCloudSyncEnabled,
                            onSaveControlPlaneUrl = cloudSyncViewModel::saveControlPlaneUrl,
                            onCloudSyncNow = cloudSyncViewModel::syncTelemetryNow,
                            onCloudVerifyEntitlement = cloudSyncViewModel::verifyEntitlementNow,
                            onSelectIndiaTaxProfile = cloudSyncViewModel::selectTaxProfile,
                            onSetIntraStateGst = cloudSyncViewModel::setIntraStateGst,
                            onSetEstimatedMonthlyGb = cloudSyncViewModel::setEstimatedMonthlySpeedTestGb,
                            onSetPayloadEncryptionEnabled = cloudSyncViewModel::setPayloadEncryptionEnabled,
                            onRotateDeviceKey = cloudSyncViewModel::rotateDeviceKey,
                            onRunSweeperNow = subscriptionViewModel::runExpirationSweeperNow,
                            onTestStaleEvent = subscriptionViewModel::testStaleEventGuard,
                            onTestDuplicateReplay = subscriptionViewModel::testDuplicateReplayGuard,
                            onOpenPaywall = openPaywall,
                            integrationsState = integrationsState,
                            onOpenIntegrations = openIntegrations,
                            onSetBackendMode = settingsViewModel::setBackendMode,
                            onSetCustomUrl = settingsViewModel::setCustomBaseUrl,
                            onVerifyCustomServer = settingsViewModel::verifyCustomServer,
                            onSetParallelStreams = settingsViewModel::setParallelStreams,
                            onSetTestDuration = settingsViewModel::setTestDurationSeconds,
                            onSetSpeedUnit = settingsViewModel::setSpeedUnit,
                            onSetMonitorIntervalHours = settingsViewModel::setMonitorIntervalHours,
                            onSetMonitorIntervalMinutes = settingsViewModel::setMonitorIntervalMinutes,
                            onSetWifiOnlyBackground = settingsViewModel::setWifiOnlyBackground,
                            onSetRequireBatteryNotLow = settingsViewModel::setRequireBatteryNotLow,
                            onSetRequireChargingForBackground = settingsViewModel::setRequireChargingForBackground,
                            onSetMonthlyBackgroundDataCapMb = settingsViewModel::setMonthlyBackgroundDataCapMb,
                            onSetIspPromisedDownloadMbps = settingsViewModel::setIspPromisedDownloadMbps,
                            onSetSlaAlertThresholdPercent = settingsViewModel::setSlaAlertThresholdPercent,
                            onSetNotifyOnSlowSpeed = settingsViewModel::setNotifyOnSlowSpeed,
                            onRunHealthCheckNow = settingsViewModel::runWifiHealthCheckNow,
                            onUpdateTestProfile = { region, mode ->
                                settingsViewModel.updateTestProfile(region, mode)
                            },
                            onSetDataCapMb = settingsViewModel::setDataCapMb,
                            onSetSaveHistoryEnabled = settingsViewModel::setSaveHistoryEnabled,
                            onSetRedactSensitiveExports = settingsViewModel::setRedactSensitiveExports,
                            onSetHardwareTuningProfile = settingsViewModel::setHardwareTuningProfile,
                            onSetHttpProtocolPreference = settingsViewModel::setHttpProtocolPreference,
                            onSetSingleStreamComparisonEnabled = settingsViewModel::setSingleStreamComparisonEnabled,
                            onUpdateExtendedProfile = { region, mode, capMb, saveHistory ->
                                settingsViewModel.updateTestProfile(region, mode, capMb, saveHistory)
                            },
                            onUpdateProProfile = { region, mode, capMb, saveHistory, proto, singleStream ->
                                settingsViewModel.updateTestProfile(
                                    region = region,
                                    mode = mode,
                                    dataCapMb = capMb,
                                    saveHistoryEnabled = saveHistory,
                                    httpProtocolPreference = proto,
                                    singleStreamComparisonEnabled = singleStream
                                )
                            },
                            signedInEmail = copilotState.vaultUser?.email,
                            dataDeletionState = dataDeletionState,
                            onExecuteDataDeletion = { req ->
                                settingsViewModel.executeDataDeletion(req, settingsContext)
                            },
                            onClearDataDeletionState = settingsViewModel::clearDataDeletionState
                        )
                    }

                    composable<PulseNetRoute.Paywall> {
                        val subState by subscriptionViewModel.uiState.collectAsStateWithLifecycle()

                        SubscriptionPaywallScreen(
                            uiState = subState,
                            snackbarHostState = snackbarHostState,
                            onBack = { navController.popBackStack() },
                            onSelectTier = subscriptionViewModel::selectTier,
                            onSubscribeClick = subscriptionViewModel::purchaseSelectedPlan,
                            onRestoreClick = subscriptionViewModel::restorePurchases,
                            onActivateLocalPreviewTier = { tier ->
                                subscriptionViewModel.activateLocalPreview(tier)
                            },
                            onSimulateLocalStatus = subscriptionViewModel::simulateLocalStatus,
                            onClearStatusMessage = subscriptionViewModel::clearStatusMessage,
                            onRunSweeperNow = subscriptionViewModel::runExpirationSweeperNow,
                            onTestStaleEvent = subscriptionViewModel::testStaleEventGuard,
                            onTestDuplicateReplay = subscriptionViewModel::testDuplicateReplayGuard
                        )
                    }

                    composable<PulseNetRoute.Integrations> {
                        IntegrationsConsoleScreen(
                            uiState = integrationsState,
                            onBack = { navController.popBackStack() },
                            onOpenPaywall = openPaywall,
                            onSelectTab = integrationsViewModel::selectTab,
                            onCreateWebhook = integrationsViewModel::createWebhook,
                            onToggleWebhook = integrationsViewModel::toggleWebhook,
                            onDeleteWebhook = integrationsViewModel::deleteWebhook,
                            onSendSignedTestWebhook = integrationsViewModel::sendSignedTestWebhook,
                            onTestReplayDefense = integrationsViewModel::testReplayDefense,
                            onIssueScopedApiKey = integrationsViewModel::issueScopedApiKey,
                            onRevokeApiKey = integrationsViewModel::revokeApiKey,
                            onUpdateComplianceSettings = integrationsViewModel::updateComplianceSettings,
                            onSetAuditFilter = integrationsViewModel::setAuditFilter,
                            onDismissOneTimeSecret = integrationsViewModel::dismissOneTimeSecret,
                            onClearBanner = integrationsViewModel::clearBanner
                        )
                    }
                }
            }
        }
    }
}
