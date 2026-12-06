package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
sealed interface PulseNetRoute {
    @Serializable
    data object Test : PulseNetRoute

    @Serializable
    data object Diagnostics : PulseNetRoute

    @Serializable
    data object Copilot : PulseNetRoute

    @Serializable
    data object History : PulseNetRoute

    @Serializable
    data object Settings : PulseNetRoute

    @Serializable
    data object Paywall : PulseNetRoute

    @Serializable
    data object Integrations : PulseNetRoute
}
