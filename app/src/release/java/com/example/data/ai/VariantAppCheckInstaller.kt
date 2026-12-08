package com.example.data.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInitRelease"

internal fun installVariantAppCheckProvider(
    context: Context,
    @Suppress("UNUSED_PARAMETER") intent: Intent?
): AppCheckInstallStatus {
    val siteKey = resolveReleaseRecaptchaSiteKey(context)
        ?: return AppCheckInstallStatus.MISSING_SITE_KEY

    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
    )
    Log.i(TAG, "RecaptchaAppCheckProviderFactory installed for release build.")
    return AppCheckInstallStatus.RECAPTCHA_INSTALLED
}
