package com.cooperpay.shared

import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Computes and verifies Cooper Pay callback & redirect cryptographic signatures:
 * - `hmac-signature`: HMAC-SHA256 hex digest using the merchant account's `signingKey`
 * - `rsa-signature`: SHA256withRSA Base64 signature verifiable with Cooper Pay's public `.pem` key
 */
@OptIn(ExperimentalEncodingApi::class)
object CooperPayWebhookSigner {
    private const val HMAC_ALGORITHM = "HmacSHA256"
    private const val RSA_ALGORITHM = "SHA256withRSA"

    fun buildCallbackCanonicalString(
        event: String,
        merchantReference: String,
        internalReference: String,
        transactionType: String,
        transactionStatus: String,
    ): String = "$event:$merchantReference:$internalReference:$transactionType:$transactionStatus"

    fun buildRedirectCanonicalString(
        merchantReference: String,
        internalReference: String,
        transactionStatus: String,
    ): String = "$merchantReference:$internalReference:$transactionStatus"

    fun signPayload(rawPayload: String, signingKey: String): String {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        val keySpec = SecretKeySpec(signingKey.toByteArray(StandardCharsets.UTF_8), HMAC_ALGORITHM)
        mac.init(keySpec)
        val digest = mac.doFinal(rawPayload.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun verifySignature(
        rawPayload: String,
        signingKey: String,
        providedSignatureHex: String,
    ): Boolean {
        val expected = signPayload(rawPayload, signingKey).toByteArray(StandardCharsets.UTF_8)
        val provided = providedSignatureHex.trim().lowercase().toByteArray(StandardCharsets.UTF_8)
        return MessageDigest.isEqual(expected, provided)
    }

    fun signRsa(canonicalPayload: String, privateKey: PrivateKey): String {
        val signature = Signature.getInstance(RSA_ALGORITHM)
        signature.initSign(privateKey)
        signature.update(canonicalPayload.toByteArray(StandardCharsets.UTF_8))
        return Base64.encode(signature.sign())
    }

    fun verifyRsaSignature(
        canonicalPayload: String,
        publicKeyPem: String,
        providedSignatureBase64: String,
    ): Boolean = runCatching {
        val publicKey = parseRsaPublicKeyPem(publicKeyPem)
        val signature = Signature.getInstance(RSA_ALGORITHM)
        signature.initVerify(publicKey)
        signature.update(canonicalPayload.toByteArray(StandardCharsets.UTF_8))
        val sigBytes = Base64.decode(providedSignatureBase64.trim())
        signature.verify(sigBytes)
    }.getOrDefault(false)

    fun parseRsaPublicKeyPem(pem: String): PublicKey {
        val cleanBase64 = pem
            .replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace(Regex("\\s+"), "")
        val decoded = Base64.decode(cleanBase64)
        return KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(decoded))
    }

    fun encodePublicKeyToPem(publicKey: PublicKey): String {
        val wrapped = Base64.encode(publicKey.encoded).chunked(64).joinToString("\n")
        return "-----BEGIN PUBLIC KEY-----\n$wrapped\n-----END PUBLIC KEY-----\n"
    }
}
