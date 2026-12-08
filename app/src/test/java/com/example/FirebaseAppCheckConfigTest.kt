package com.example

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.APP_CHECK_DEBUG_SECRET_KEY
import com.example.data.ai.APP_CHECK_DEBUG_STORE_PREFIX
import com.example.data.ai.APP_CHECK_DEBUG_TOKEN_EXTRA
import com.example.data.ai.AppCheckInstallStatus
import com.example.data.ai.configureAppCheck
import com.example.data.ai.persistAppCheckDebugSecret
import com.example.data.ai.resolveReleaseRecaptchaSiteKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FirebaseAppCheckConfigTest {

    @Test
    fun persistAppCheckDebugSecret_commitsTokenSynchronously() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val persistenceKey = "unit-test-persistence-key"
        val token = "debug-token-01234567-89ab-cdef"

        val committed = persistAppCheckDebugSecret(
            context = context,
            persistenceKey = persistenceKey,
            debugToken = token
        )

        assertTrue(committed)
        val prefs = context.getSharedPreferences(
            "$APP_CHECK_DEBUG_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE
        )
        assertEquals(token, prefs.getString(APP_CHECK_DEBUG_SECRET_KEY, null))
    }

    @Test
    fun resolveReleaseRecaptchaSiteKey_resolvesBundledKeyAndReturnsNullWhenMissing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bundledKey = resolveReleaseRecaptchaSiteKey(context)
        assertNotNull(bundledKey)
        assertTrue(bundledKey.orEmpty().isNotBlank())

        val missingKey = resolveReleaseRecaptchaSiteKey(context, resourceName = "nonexistent_recaptcha_site_key")
        assertNull(missingKey)
    }

    @Test
    fun configureAppCheck_returnsControlledStatusWhenFirebaseUnavailableInJvmTest() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val launchIntent = Intent().apply {
            putExtra(APP_CHECK_DEBUG_TOKEN_EXTRA, "test-debug-token")
        }

        val status = configureAppCheck(context, launchIntent)
        assertNotNull(status)
        assertTrue(
            status == AppCheckInstallStatus.DEBUG_INSTALLED ||
                status == AppCheckInstallStatus.FAILED
        )
    }
}
