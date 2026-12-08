package com.example.data.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp

private const val TAG = "AppCheckInit"

internal const val APP_CHECK_DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
internal const val APP_CHECK_DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
internal const val APP_CHECK_DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
internal const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

enum class AppCheckInstallStatus {
    DEBUG_INSTALLED,
    RECAPTCHA_INSTALLED,
    MISSING_SITE_KEY,
    FAILED
}

/**
 * Configures Firebase App Check before any UI, ViewModel, or Firebase AI call runs.
 * Must be invoked in MainActivity.onCreate() right after super.onCreate(savedInstanceState),
 * passing the launch Intent so debug builds can persist attestation tokens synchronously.
 *
 * Variant isolation:
 * - `src/debug` installs `DebugAppCheckProviderFactory` (via `debugImplementation`).
 * - `src/release` installs `RecaptchaAppCheckProviderFactory` only, ensuring zero debug
 *   App Check classes are linked into release APKs or AABs.
 */
fun configureAppCheck(context: Context, intent: Intent?): AppCheckInstallStatus {
    return try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        installVariantAppCheckProvider(context, intent)
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
        AppCheckInstallStatus.FAILED
    }
}

internal fun resolveReleaseRecaptchaSiteKey(
    context: Context,
    resourceName: String = RECAPTCHA_SITE_KEY_RES
): String? {
    val resId = context.resources.getIdentifier(
        resourceName,
        "string",
        context.packageName
    )
    if (resId == 0) {
        Log.e(TAG, "recaptcha_site_key string resource not found in package.")
        return null
    }
    val siteKey = context.getString(resId).trim()
    if (siteKey.isBlank()) {
        Log.e(TAG, "recaptcha_site_key resource string is blank.")
        return null
    }
    return siteKey
}

internal fun persistAppCheckDebugSecret(
    context: Context,
    persistenceKey: String,
    debugToken: String
): Boolean {
    val prefs = context.getSharedPreferences(
        "$APP_CHECK_DEBUG_STORE_PREFIX$persistenceKey",
        Context.MODE_PRIVATE
    )
    // CRITICAL: MUST use commit() instead of apply() so the secret is written
    // synchronously before DebugAppCheckProviderFactory reads it.
    return prefs.edit()
        .putString(APP_CHECK_DEBUG_SECRET_KEY, debugToken)
        .commit()
}
