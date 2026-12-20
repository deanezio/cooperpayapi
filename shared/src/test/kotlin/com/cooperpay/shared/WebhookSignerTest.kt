package com.cooperpay.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WebhookSignerTest {

    @Test
    fun signsAndVerifiesCallbackPayloadWithSigningKey() {
        val signingKey = "cp_sbx_sig_0123456789abcdef0123456789abcdef0123456789abcdef"
        val payload = """{"transactionRef":"CP-TXN-1001","amount":"250.00","currency":"ZMW","status":"SUCCESS"}"""

        val signature = CooperPayWebhookSigner.signPayload(payload, signingKey)
        assertEquals(64, signature.length) // SHA-256 hex = 64 chars
        assertTrue(CooperPayWebhookSigner.verifySignature(payload, signingKey, signature))
        assertTrue(CooperPayWebhookSigner.verifySignature(payload, signingKey, signature.uppercase()))

        // Tampered payload fails verification
        val tamperedPayload = payload.replace("250.00", "2500.00")
        assertFalse(CooperPayWebhookSigner.verifySignature(tamperedPayload, signingKey, signature))

        // Different signing key fails verification
        assertFalse(
            CooperPayWebhookSigner.verifySignature(
                payload,
                "cp_sbx_sig_ffffffffffffffffffffffffffffffffffffffffffffffff",
                signature,
            ),
        )
    }

    @Test
    fun signsAndVerifiesDualHmacAndRsaCallbackCanonicalString() {
        val kpg = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val keyPair = kpg.generateKeyPair()
        val publicPem = CooperPayWebhookSigner.encodePublicKeyToPem(keyPair.public)
        val signingKey = "cp_sbx_sig_testkey123"

        val canonical = CooperPayWebhookSigner.buildCallbackCanonicalString(
            event = "transaction.completed",
            merchantReference = "MCTREF0001",
            internalReference = "COOPAY0001",
            transactionType = "COLLECTION",
            transactionStatus = "COMPLETED",
        )
        assertEquals("transaction.completed:MCTREF0001:COOPAY0001:COLLECTION:COMPLETED", canonical)

        val hmac = CooperPayWebhookSigner.signPayload(canonical, signingKey)
        val rsa = CooperPayWebhookSigner.signRsa(canonical, keyPair.private)

        assertTrue(CooperPayWebhookSigner.verifySignature(canonical, signingKey, hmac))
        assertTrue(CooperPayWebhookSigner.verifyRsaSignature(canonical, publicPem, rsa))
        assertFalse(CooperPayWebhookSigner.verifyRsaSignature("$canonical:tampered", publicPem, rsa))
    }
}
