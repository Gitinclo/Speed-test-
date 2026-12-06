package com.example.domain.security

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class KeyProtectionTier(val label: String, val isHardwareBacked: Boolean) {
    STRONGBOX("StrongBox Hardware", true),
    TEE_HARDWARE("TEE Hardware", true),
    SOFTWARE_FALLBACK("Software Fallback", false),
    EPHEMERAL("Ephemeral Test Key", false)
}

data class DeviceKeyVaultMetadata(
    val keyFingerprint: String,
    val protectionTier: KeyProtectionTier,
    val keyEpoch: Int,
    val rotatedAtMillis: Long,
    val migratedFromLegacyPlaintext: Boolean
)

/**
 * Abstraction for wrapping/unwrapping the 256-bit per-installation master secret
 * using Android Keystore hardware-backed AES-256-GCM keys (StrongBox -> TEE -> software fallback).
 */
interface KeyWrappingEngine {
    val protectionTier: KeyProtectionTier
    fun wrap(plaintextKey: ByteArray): String
    fun unwrap(wrappedPayload: String): ByteArray
}

internal class AndroidKeystoreWrappingEngine(
    private val keyAlias: String = DEFAULT_MASTER_KEY_ALIAS
) : KeyWrappingEngine {

    private val secureRandom = SecureRandom()
    private var resolvedTier: KeyProtectionTier = KeyProtectionTier.TEE_HARDWARE

    override val protectionTier: KeyProtectionTier
        get() {
            ensureMasterKey()
            return resolvedTier
        }

    override fun wrap(plaintextKey: ByteArray): String {
        val secretKey = ensureMasterKey()
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val ciphertextAndTag = cipher.doFinal(plaintextKey)
        val ivB64 = Base64.getEncoder().encodeToString(iv)
        val ctB64 = Base64.getEncoder().encodeToString(ciphertextAndTag)
        return "$V2_GCM_PREFIX$ivB64:$ctB64"
    }

    override fun unwrap(wrappedPayload: String): ByteArray {
        require(wrappedPayload.startsWith(V2_GCM_PREFIX)) { "Unsupported wrapped key format." }
        val parts = wrappedPayload.removePrefix(V2_GCM_PREFIX).split(":")
        require(parts.size == 2) { "Malformed wrapped key envelope." }
        val iv = Base64.getDecoder().decode(parts[0])
        val ciphertextAndTag = Base64.getDecoder().decode(parts[1])
        val secretKey = ensureMasterKey()
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        return cipher.doFinal(ciphertextAndTag)
    }

    @Synchronized
    private fun ensureMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) {
            return existing
        }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE_PROVIDER)

        // Attempt StrongBox Hardware Security Module on Android 9+ (API 28+) first
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val strongBoxSpec = KeyGenParameterSpec.Builder(
                    keyAlias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .setIsStrongBoxBacked(true)
                    .build()
                keyGenerator.init(strongBoxSpec)
                val key = keyGenerator.generateKey()
                resolvedTier = KeyProtectionTier.STRONGBOX
                return key
            } catch (_: StrongBoxUnavailableException) {
                // Fall through cleanly to TEE-backed AndroidKeyStore
            } catch (_: Throwable) {
                // Device or test runtime without StrongBox; fall through to TEE
            }
        }

        val teeSpec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(teeSpec)
        val key = keyGenerator.generateKey()
        resolvedTier = KeyProtectionTier.TEE_HARDWARE
        return key
    }

    companion object {
        const val ANDROID_KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val DEFAULT_MASTER_KEY_ALIAS = "pulsenet_device_vault_aes256_master_v2"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
        const val V2_GCM_PREFIX = "v2:gcm:"
    }
}

/**
 * Software fallback engine used only when the AndroidKeyStore provider is unavailable
 * (e.g., local JVM/Robolectric unit test environments). Clearly reports SOFTWARE_FALLBACK.
 */
internal class SoftwareFallbackWrappingEngine(
    private val tier: KeyProtectionTier = KeyProtectionTier.SOFTWARE_FALLBACK
) : KeyWrappingEngine {
    override val protectionTier: KeyProtectionTier = tier

    override fun wrap(plaintextKey: ByteArray): String {
        val encoded = Base64.getEncoder().encodeToString(plaintextKey)
        return "$V2_SOFT_PREFIX$encoded"
    }

    override fun unwrap(wrappedPayload: String): ByteArray {
        require(wrappedPayload.startsWith(V2_SOFT_PREFIX)) { "Unsupported fallback key format." }
        return Base64.getDecoder().decode(wrappedPayload.removePrefix(V2_SOFT_PREFIX))
    }

    companion object {
        const val V2_SOFT_PREFIX = "v2:soft:"
    }
}

/**
 * Hardware-backed per-installation 256-bit key vault supporting:
 * - AndroidKeyStore AES-256-GCM wrapping (StrongBox -> TEE -> Software Fallback)
 * - Zero-downtime transparent migration of legacy plaintext SharedPreferences keys
 * - Explicit key rotation with epoch tracking and rotation timestamps
 */
class DeviceKeyVault(
    private val prefs: SharedPreferences?,
    private val wrappingEngine: KeyWrappingEngine,
    private val ephemeralKeyOverride: ByteArray? = null,
    private val secureRandom: SecureRandom = SecureRandom()
) {
    @Volatile
    private var ephemeralKey: ByteArray? = ephemeralKeyOverride?.copyOf()

    @Volatile
    private var ephemeralEpoch: Int = 1

    @Volatile
    private var ephemeralRotatedAtMillis: Long = 0L

    @Synchronized
    fun getOrCreateMasterKeyBytes(nowMillis: Long = System.currentTimeMillis()): ByteArray {
        if (prefs == null) {
            val current = ephemeralKey ?: ByteArray(KEY_LENGTH_BYTES).also {
                secureRandom.nextBytes(it)
                ephemeralKey = it
                ephemeralRotatedAtMillis = nowMillis
            }
            return current.copyOf()
        }

        val wrappedV2 = prefs.getString(KEY_WRAPPED_V2, null)
        if (!wrappedV2.isNullOrBlank()) {
            val unwrapped = runCatching { wrappingEngine.unwrap(wrappedV2) }.getOrNull()
            if (unwrapped != null && unwrapped.size == KEY_LENGTH_BYTES) {
                // Scrub legacy plaintext key if still present
                if (prefs.contains(LEGACY_KEY_SIGNING_SECRET_B64)) {
                    prefs.edit().remove(LEGACY_KEY_SIGNING_SECRET_B64).apply()
                }
                return unwrapped
            }
        }

        // Transparent migration from legacy plaintext key to Keystore-wrapped v2 format
        val legacyB64 = prefs.getString(LEGACY_KEY_SIGNING_SECRET_B64, null)
        if (!legacyB64.isNullOrBlank()) {
            val decoded = runCatching { Base64.getDecoder().decode(legacyB64.trim()) }.getOrNull()
            if (decoded != null && decoded.size == KEY_LENGTH_BYTES) {
                persistWrappedKey(
                    keyBytes = decoded,
                    epoch = prefs.getInt(KEY_EPOCH, 1).coerceAtLeast(1),
                    rotatedAtMillis = prefs.getLong(KEY_ROTATED_AT_MILLIS, nowMillis),
                    migratedFromLegacy = true
                )
                return decoded.copyOf()
            }
        }

        val freshKey = ByteArray(KEY_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        persistWrappedKey(
            keyBytes = freshKey,
            epoch = 1,
            rotatedAtMillis = nowMillis,
            migratedFromLegacy = false
        )
        return freshKey.copyOf()
    }

    /**
     * Generates a new 256-bit per-device secret, wraps it via the hardware-backed master key,
     * increments the key epoch, and returns updated vault metadata.
     */
    @Synchronized
    fun rotateKey(nowMillis: Long = System.currentTimeMillis()): DeviceKeyVaultMetadata {
        val freshKey = ByteArray(KEY_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        if (prefs == null) {
            ephemeralKey = freshKey
            ephemeralEpoch += 1
            ephemeralRotatedAtMillis = nowMillis
            return DeviceKeyVaultMetadata(
                keyFingerprint = computeFingerprint(freshKey),
                protectionTier = wrappingEngine.protectionTier,
                keyEpoch = ephemeralEpoch,
                rotatedAtMillis = ephemeralRotatedAtMillis,
                migratedFromLegacyPlaintext = false
            )
        }

        val nextEpoch = prefs.getInt(KEY_EPOCH, 1).coerceAtLeast(1) + 1
        persistWrappedKey(
            keyBytes = freshKey,
            epoch = nextEpoch,
            rotatedAtMillis = nowMillis,
            migratedFromLegacy = prefs.getBoolean(KEY_MIGRATED_FROM_LEGACY, false)
        )
        return DeviceKeyVaultMetadata(
            keyFingerprint = computeFingerprint(freshKey),
            protectionTier = wrappingEngine.protectionTier,
            keyEpoch = nextEpoch,
            rotatedAtMillis = nowMillis,
            migratedFromLegacyPlaintext = prefs.getBoolean(KEY_MIGRATED_FROM_LEGACY, false)
        )
    }

    @Synchronized
    fun getMetadata(nowMillis: Long = System.currentTimeMillis()): DeviceKeyVaultMetadata {
        val keyBytes = getOrCreateMasterKeyBytes(nowMillis)
        if (prefs == null) {
            return DeviceKeyVaultMetadata(
                keyFingerprint = computeFingerprint(keyBytes),
                protectionTier = wrappingEngine.protectionTier,
                keyEpoch = ephemeralEpoch,
                rotatedAtMillis = ephemeralRotatedAtMillis,
                migratedFromLegacyPlaintext = false
            )
        }
        return DeviceKeyVaultMetadata(
            keyFingerprint = computeFingerprint(keyBytes),
            protectionTier = wrappingEngine.protectionTier,
            keyEpoch = prefs.getInt(KEY_EPOCH, 1).coerceAtLeast(1),
            rotatedAtMillis = prefs.getLong(KEY_ROTATED_AT_MILLIS, 0L),
            migratedFromLegacyPlaintext = prefs.getBoolean(KEY_MIGRATED_FROM_LEGACY, false)
        )
    }

    private fun persistWrappedKey(
        keyBytes: ByteArray,
        epoch: Int,
        rotatedAtMillis: Long,
        migratedFromLegacy: Boolean
    ) {
        val safePrefs = prefs ?: return
        val wrapped = wrappingEngine.wrap(keyBytes)
        safePrefs.edit()
            .putString(KEY_WRAPPED_V2, wrapped)
            .putInt(KEY_EPOCH, epoch)
            .putLong(KEY_ROTATED_AT_MILLIS, rotatedAtMillis)
            .putBoolean(KEY_MIGRATED_FROM_LEGACY, migratedFromLegacy)
            .remove(LEGACY_KEY_SIGNING_SECRET_B64)
            .apply()
    }

    companion object {
        const val PREFS_NAME = "pulsenet_integrity_keystore"
        const val LEGACY_KEY_SIGNING_SECRET_B64 = "per_install_hmac_key_b64"
        const val KEY_WRAPPED_V2 = "wrapped_device_key_v2"
        const val KEY_EPOCH = "device_key_epoch"
        const val KEY_ROTATED_AT_MILLIS = "device_key_rotated_at_millis"
        const val KEY_MIGRATED_FROM_LEGACY = "device_key_migrated_legacy"
        const val KEY_LENGTH_BYTES = 32

        fun computeFingerprint(keyBytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(keyBytes)
            return digest.joinToString("") { b -> String.format(Locale.US, "%02x", b.toInt() and 0xFF) }.take(12)
        }

        fun forContext(context: Context): DeviceKeyVault {
            val appContext = context.applicationContext
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val engine = resolveBestWrappingEngine()
            return DeviceKeyVault(prefs = prefs, wrappingEngine = engine)
        }

        fun forEphemeralKey(keyBytes: ByteArray): DeviceKeyVault =
            DeviceKeyVault(
                prefs = null,
                wrappingEngine = SoftwareFallbackWrappingEngine(KeyProtectionTier.EPHEMERAL),
                ephemeralKeyOverride = keyBytes.copyOf()
            )

        private fun resolveBestWrappingEngine(): KeyWrappingEngine {
            return try {
                val engine = AndroidKeystoreWrappingEngine()
                // Probe AndroidKeyStore availability up front so fallback is deterministic
                engine.protectionTier
                engine
            } catch (_: Throwable) {
                SoftwareFallbackWrappingEngine(KeyProtectionTier.SOFTWARE_FALLBACK)
            }
        }
    }
}
