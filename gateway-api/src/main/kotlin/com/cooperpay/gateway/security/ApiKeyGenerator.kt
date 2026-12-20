package com.cooperpay.gateway.security

import com.cooperpay.shared.EnvironmentMode
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class GeneratedKeySet(
    val publicKey: String,
    val secretKey: String,
    val signingKey: String,
)

object ApiKeyGenerator {
    private val secureRandom = SecureRandom()
    private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val PBKDF2_SCHEME = "pbkdf2_sha256"
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val PBKDF2_ITERATIONS = 60_000
    private const val PBKDF2_SALT_BYTES = 16
    private const val PBKDF2_KEY_LENGTH_BITS = 256

    fun generateMerchantCode(): String = "CP-MCH-${randomAlphanumeric(6)}"

    fun generateAccountCode(): String = "CP-ACC-${randomAlphanumeric(6)}"

    /**
     * Generates a complete Cooper Pay credential set:
     * - publicKey (plain text in dashboard, mandatory header)
     * - secretKey (stored strongly hashed, never visible to Cooper Pay staff)
     * - signingKey (plain text in dashboard, used for HMAC-SHA256 callback signatures)
     */
    fun generateCredentialSet(environment: EnvironmentMode): GeneratedKeySet {
        val envPrefix = envPrefix(environment)
        return GeneratedKeySet(
            publicKey = "cp_${envPrefix}_pk_${randomHex(16)}",
            secretKey = generateSecretKey(environment),
            signingKey = generateSigningKey(environment),
        )
    }

    fun generateSecretKey(environment: EnvironmentMode): String =
        "cp_${envPrefix(environment)}_sk_${randomHex(32)}"

    fun generateSigningKey(environment: EnvironmentMode): String =
        "cp_${envPrefix(environment)}_sig_${randomHex(24)}"

    /**
     * Produces a strongly salted PBKDF2-HMAC-SHA256 hash of a raw secret-key.
     * Format: `pbkdf2_sha256$<iterations>$<saltHex>$<derivedKeyHex>`
     */
    fun hashSecretKey(rawSecret: String): String {
        val salt = ByteArray(PBKDF2_SALT_BYTES).also { secureRandom.nextBytes(it) }
        val derived = pbkdf2(rawSecret.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_LENGTH_BITS)
        return "$PBKDF2_SCHEME$$PBKDF2_ITERATIONS$${salt.toHex()}$${derived.toHex()}"
    }

    /**
     * Constant-time verification of a raw secret-key against its stored hash
     * (supports salted PBKDF2-HMAC-SHA256 and legacy SHA-256 hex).
     */
    fun verifySecretKey(rawSecret: String, storedHash: String): Boolean {
        if (storedHash.startsWith("$PBKDF2_SCHEME$")) {
            val parts = storedHash.split("$")
            if (parts.size != 4) return false
            val iterations = parts[1].toIntOrNull() ?: return false
            val salt = hexToBytes(parts[2]) ?: return false
            val expectedDerived = hexToBytes(parts[3]) ?: return false
            val candidateDerived = pbkdf2(rawSecret.toCharArray(), salt, iterations, expectedDerived.size * 8)
            return MessageDigest.isEqual(candidateDerived, expectedDerived)
        }

        val candidateHash = sha256Hex(rawSecret).toByteArray(StandardCharsets.UTF_8)
        val expectedHash = storedHash.lowercase().toByteArray(StandardCharsets.UTF_8)
        return MessageDigest.isEqual(candidateHash, expectedHash)
    }

    fun sha256Hex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(StandardCharsets.UTF_8))
        return digest.toHex()
    }

    private fun pbkdf2(password: CharArray, salt: ByteArray, iterations: Int, keyLengthBits: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, keyLengthBits)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun envPrefix(environment: EnvironmentMode): String = when (environment) {
        EnvironmentMode.SANDBOX -> "sbx"
        EnvironmentMode.PRODUCTION -> "live"
    }

    private fun randomAlphanumeric(length: Int): String = buildString(length) {
        repeat(length) {
            append(CODE_ALPHABET[secureRandom.nextInt(CODE_ALPHABET.length)])
        }
    }

    private fun randomHex(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        secureRandom.nextBytes(bytes)
        return bytes.toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun hexToBytes(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        return runCatching {
            ByteArray(hex.length / 2) { index ->
                hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
            }
        }.getOrNull()
    }
}
