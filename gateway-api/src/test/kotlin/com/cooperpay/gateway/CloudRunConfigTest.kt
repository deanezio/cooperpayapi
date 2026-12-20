package com.cooperpay.gateway

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.security.GatewayRsaKeyManager
import com.cooperpay.shared.EnvironmentMode
import java.security.KeyPairGenerator
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CloudRunConfigTest {

    @Test
    fun honorsCloudRunPortCloudSqlSocketAndPublicBaseUrl() {
        val cfg = GatewayConfig.fromEnvironment(
            mapOf(
                "COOPER_PAY_ENV" to "PRODUCTION",
                "K_SERVICE" to "cooper-pay-api",
                "PORT" to "9090",
                "COOPER_PAY_PORT" to "8080",
                "CLOUD_SQL_CONNECTION_NAME" to "my-gcp-project:africa-south1:cooper-pay-pg",
                "DATABASE_NAME" to "cooper_pay_prod",
                "DATABASE_USER" to "cooper_pay",
                "DATABASE_PASSWORD" to "super-secret",
                "COOPER_PAY_PUBLIC_BASE_URL" to "https://cooper-pay-api-xyz.a.run.app/",
            ),
        )

        assertEquals(EnvironmentMode.PRODUCTION, cfg.environment)
        assertEquals(9090, cfg.port)
        assertEquals("https://cooper-pay-api-xyz.a.run.app", cfg.publicBaseUrl)
        assertEquals(
            "jdbc:postgresql:///cooper_pay_prod?cloudSqlInstance=my-gcp-project:africa-south1:cooper-pay-pg" +
                "&socketFactory=com.google.cloud.sql.postgres.SocketFactory",
            cfg.databaseUrl,
        )
        assertEquals(false, cfg.seedSandboxDemoMerchant)
    }

    @Test
    fun fallsBackToWritableTmpH2OnCloudRunWhenNoDatabaseConfigured() {
        val cfg = GatewayConfig.fromEnvironment(
            mapOf(
                "K_SERVICE" to "cooper-pay-sandbox",
                "PORT" to "8080",
            ),
        )

        assertEquals(EnvironmentMode.SANDBOX, cfg.environment)
        assertTrue(cfg.databaseUrl.startsWith("jdbc:h2:file:/tmp/cooper_pay_dev"))
        assertEquals(true, cfg.seedSandboxDemoMerchant)
    }

    @Test
    fun loadsPersistentRsaPrivateKeyPemDeterministicallyAcrossRestarts() {
        val generated = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pkcs8Base64 = Base64.getEncoder().encodeToString(generated.private.encoded)
        val pem = "-----BEGIN PRIVATE KEY-----\n$pkcs8Base64\n-----END PRIVATE KEY-----"

        val instance1 = GatewayRsaKeyManager(pem)
        val instance2 = GatewayRsaKeyManager(pem.replace("\n", "\\n"))

        assertEquals(instance1.publicKeyPem, instance2.publicKeyPem)
        val payload = "internal_ref=CP-TEST-1&status=COMPLETED"
        val sig = instance1.signCanonical(payload)
        assertTrue(instance2.verifyCanonical(payload, sig))
    }
}
