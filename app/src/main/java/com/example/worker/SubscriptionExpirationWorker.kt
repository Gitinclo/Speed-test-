package com.example.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.PulseNetApplication
import com.example.domain.subscription.StateTransitionResult
import java.util.concurrent.TimeUnit

/**
 * Guardrail 2.5 — Periodic Subscription Expiration Sweeper.
 * Reconciles expired TRIALING, GRACE_PERIOD, and CANCELED windows into EXPIRED
 * even if billing callbacks were delayed or missed while offline.
 */
class SubscriptionExpirationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? PulseNetApplication ?: return Result.success()
        val container = app.container
        val now = System.currentTimeMillis()

        val result = container.subscriptionRepository.runExpirationSweep(nowMillis = now)
        val summary = when (result) {
            is StateTransitionResult.Applied -> "Expired ${result.newState.tier.displayName} window"
            is StateTransitionResult.DuplicateIgnored -> "Already reconciled"
            is StateTransitionResult.StaleIgnored -> "Skipped stale window"
            is StateTransitionResult.InvalidTransition -> "No change (${result.reason})"
            null -> "Clean (all windows valid)"
        }
        container.guardrailQuotaRepository.recordSweeperRun(
            timestampMillis = now,
            resultSummary = summary
        )
        return Result.success()
    }

    companion object {
        const val WORK_NAME = "pulsenet_subscription_expiration_sweeper"
        private const val SWEEP_INTERVAL_HOURS = 6L

        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<SubscriptionExpirationWorker>(
                SWEEP_INTERVAL_HOURS,
                TimeUnit.HOURS
            ).build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
