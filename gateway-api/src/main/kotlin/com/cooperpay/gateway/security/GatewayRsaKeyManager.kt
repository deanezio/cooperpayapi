package com.cooperpay.gateway.security

import com.cooperpay.shared.CooperPayWebhookSigner
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.util.Base64

/**
 * Manages Cooper Pay Gateway's RSA-2048 signing keypair used to generate `rsa-signature`
 * headers on asynchronous callbacks and `rsa_signature` query parameters on card redirects.
 *
 * In production (such as Google Cloud Run), pass a persistent PKCS#8 PEM private key via
 * `COOPER_PAY_RSA_PRIVATE_KEY_PEM` (e.g., from Google Secret Manager) so signatures stay
 * consistent across container restarts and autoscaling instances. If omitted, an ephemeral
 * RSA-2048 keypair is generated automatically for local development / tests.
 *
 * Merchants download the corresponding X.509 public key PEM from:
 * - `GET /keys/cooperpay-sandbox.public.key.pem`
 * - `GET /keys/cooperpay-prod.public.key.pem`
 */
class GatewayRsaKeyManager(privateKeyPem: String? = null) {
    private val keyPair: KeyPair = if (!privateKeyPem.isNullOrBlank()) {
        loadFromPkcs8Pem(privateKeyPem)
    } else {
        KeyPairGenerator.getInstance("RSA")
            .apply { initialize(2048) }
            .generateKeyPair()
    }

    val publicKeyPem: String = CooperPayWebhookSigner.encodePublicKeyToPem(keyPair.public)

    fun signCanonical(canonicalString: String): String =
        CooperPayWebhookSigner.signRsa(canonicalString, keyPair.private)

    fun verifyCanonical(canonicalString: String, providedSignatureBase64: String): Boolean =
        CooperPayWebhookSigner.verifyRsaSignature(canonicalString, publicKeyPem, providedSignatureBase64)

    companion object {
        private fun loadFromPkcs8Pem(pem: String): KeyPair {
            val normalized = pem
                .replace("\\n", "\n")
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace(Regex("\\s+"), "")
            val decoded = Base64.getDecoder().decode(normalized)
            val keyFactory = KeyFactory.getInstance("RSA")
            val privateKey = keyFactory.generatePrivate(PKCS8EncodedKeySpec(decoded))
            require(privateKey is RSAPrivateCrtKey) {
                "COOPER_PAY_RSA_PRIVATE_KEY_PEM must be a valid PKCS#8 RSA private key."
            }
            val publicKey = keyFactory.generatePublic(
                RSAPublicKeySpec(privateKey.modulus, privateKey.publicExponent),
            )
            return KeyPair(publicKey, privateKey)
        }
    }
}
