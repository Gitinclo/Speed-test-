package com.example.domain.security

import kotlinx.serialization.Serializable
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Application-layer AES-256-GCM authenticated encryption envelope for PulseNet telemetry sync.
 * Provides 128-bit post-quantum symmetric security (Grover-resilient) even if classical TLS
 * traffic is harvested today and decrypted later.
 */
@Serializable
data class EncryptedPayloadEnvelope(
    val version: String = PayloadEnvelopeCipher.ENVELOPE_VERSION,
    val ivBase64: String,
    val ciphertextBase64: String,
    val authTagBase64: String
)

/**
 * Pure JVM/Android RFC 5869 HKDF-SHA256 + AES-256-GCM AEAD envelope codec.
 * Bit-for-bit interoperable with Node.js `crypto.hkdfSync("sha256", ...)` and
 * `crypto.createCipheriv("aes-256-gcm", ...)`.
 */
object PayloadEnvelopeCipher {
    const val ENVELOPE_VERSION = "aes-256-gcm-hkdf-v1"
    const val HEADER_PAYLOAD_ENCRYPTION = "X-PulseNet-Payload-Encryption"
    const val HEADER_ACCEPT_ENCRYPTION = "X-PulseNet-Accept-Encryption"
    const val HKDF_INFO_TELEMETRY_AEAD = "pulsenet-telemetry-aead-v1"

    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val HMAC_SHA256 = "HmacSHA256"
    private const val IV_LENGTH_BYTES = 12
    private const val AUTH_TAG_LENGTH_BYTES = 16
    private const val AUTH_TAG_LENGTH_BITS = 128
    private const val DERIVED_KEY_LENGTH_BYTES = 32

    private val secureRandom = SecureRandom()

    /**
     * Derives a domain-separated 256-bit AES-GCM subkey from the per-device 32-byte master secret
     * using RFC 5869 HKDF-SHA256 so signing keys are never directly reused for encryption.
     */
    fun deriveTelemetryAeadKey(masterDeviceKey: ByteArray, keyId: String): ByteArray {
        require(masterDeviceKey.size == DeviceKeyVault.KEY_LENGTH_BYTES) {
            "Master device key must be exactly 32 bytes."
        }
        return hkdfSha256(
            ikm = masterDeviceKey,
            salt = keyId.trim().toByteArray(Charsets.UTF_8),
            info = HKDF_INFO_TELEMETRY_AEAD.toByteArray(Charsets.UTF_8),
            outputLengthBytes = DERIVED_KEY_LENGTH_BYTES
        )
    }

    /**
     * Builds canonical Associated Authenticated Data (AAD) binding ciphertext strictly to
     * device identity, timestamp, replay nonce, HTTP method, and API path.
     */
    fun buildTelemetryAad(
        keyId: String,
        timestampMillis: Long,
        nonce: String,
        method: String,
        path: String
    ): ByteArray {
        val canonical = "v1|${keyId.trim()}|$timestampMillis|${nonce.trim()}|${method.trim().uppercase(Locale.US)}|${path.trim()}"
        return canonical.toByteArray(Charsets.UTF_8)
    }

    fun encryptJson(
        plaintextJson: String,
        masterDeviceKey: ByteArray,
        keyId: String,
        aad: ByteArray,
        ivOverride: ByteArray? = null
    ): EncryptedPayloadEnvelope {
        val aeadKey = deriveTelemetryAeadKey(masterDeviceKey, keyId)
        val iv = if (ivOverride != null) {
            require(ivOverride.size == IV_LENGTH_BYTES) { "GCM IV must be 12 bytes." }
            ivOverride.copyOf()
        } else {
            ByteArray(IV_LENGTH_BYTES).also { secureRandom.nextBytes(it) }
        }

        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(aeadKey, "AES"),
            GCMParameterSpec(AUTH_TAG_LENGTH_BITS, iv)
        )
        cipher.updateAAD(aad)
        val combined = cipher.doFinal(plaintextJson.toByteArray(Charsets.UTF_8))
        val ciphertextLen = combined.size - AUTH_TAG_LENGTH_BYTES
        val ciphertext = combined.copyOfRange(0, ciphertextLen)
        val authTag = combined.copyOfRange(ciphertextLen, combined.size)

        return EncryptedPayloadEnvelope(
            version = ENVELOPE_VERSION,
            ivBase64 = Base64.getEncoder().encodeToString(iv),
            ciphertextBase64 = Base64.getEncoder().encodeToString(ciphertext),
            authTagBase64 = Base64.getEncoder().encodeToString(authTag)
        )
    }

    @Throws(GeneralSecurityException::class)
    fun decryptToJson(
        envelope: EncryptedPayloadEnvelope,
        masterDeviceKey: ByteArray,
        keyId: String,
        aad: ByteArray
    ): String {
        if (envelope.version != ENVELOPE_VERSION) {
            throw GeneralSecurityException("Unsupported encrypted envelope version: ${envelope.version}")
        }
        val iv = Base64.getDecoder().decode(envelope.ivBase64)
        val ciphertext = Base64.getDecoder().decode(envelope.ciphertextBase64)
        val authTag = Base64.getDecoder().decode(envelope.authTagBase64)
        if (iv.size != IV_LENGTH_BYTES || authTag.size != AUTH_TAG_LENGTH_BYTES) {
            throw GeneralSecurityException("Invalid AES-256-GCM IV or authentication tag length.")
        }

        val combined = ByteArray(ciphertext.size + authTag.size)
        System.arraycopy(ciphertext, 0, combined, 0, ciphertext.size)
        System.arraycopy(authTag, 0, combined, ciphertext.size, authTag.size)

        val aeadKey = deriveTelemetryAeadKey(masterDeviceKey, keyId)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(aeadKey, "AES"),
            GCMParameterSpec(AUTH_TAG_LENGTH_BITS, iv)
        )
        cipher.updateAAD(aad)
        val plaintextBytes = cipher.doFinal(combined)
        return String(plaintextBytes, Charsets.UTF_8)
    }

    internal fun hkdfSha256(
        ikm: ByteArray,
        salt: ByteArray,
        info: ByteArray,
        outputLengthBytes: Int
    ): ByteArray {
        require(outputLengthBytes in 1..(255 * 32)) { "Invalid HKDF output length." }
        val effectiveSalt = if (salt.isEmpty()) ByteArray(32) else salt
        val prk = hmacSha256(effectiveSalt, ikm)

        val result = ByteArray(outputLengthBytes)
        var offset = 0
        var previousBlock = ByteArray(0)
        var counter = 1
        while (offset < outputLengthBytes) {
            val mac = Mac.getInstance(HMAC_SHA256)
            mac.init(SecretKeySpec(prk, HMAC_SHA256))
            mac.update(previousBlock)
            mac.update(info)
            mac.update(counter.toByte())
            previousBlock = mac.doFinal()
            val toCopy = minOf(previousBlock.size, outputLengthBytes - offset)
            System.arraycopy(previousBlock, 0, result, offset, toCopy)
            offset += toCopy
            counter += 1
        }
        return result
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance(HMAC_SHA256)
        mac.init(SecretKeySpec(key, HMAC_SHA256))
        return mac.doFinal(data)
    }
}
