package com.cooperpay.gateway.config

import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.EnvironmentMode

data class GatewayConfig(
    val environment: EnvironmentMode,
    val host: String,
    val port: Int,
    val adminApiKey: String,
    val databaseUrl: String,
    val databaseUser: String,
    val databasePassword: String,
    val maxPoolSize: Int = 10,
    val maintenanceMode: Boolean = false,
    val maintenanceMessage: String = DEFAULT_MAINTENANCE_MESSAGE,
    val maintenanceRetryAfterSeconds: Int = 300,
    val seedSandboxDemoMerchant: Boolean = false,
    val publicBaseUrlOverride: String? = null,
    val rsaPrivateKeyPem: String? = null,
) {
    val publicBaseUrl: String
        get() = publicBaseUrlOverride?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
            ?: when (environment) {
                EnvironmentMode.SANDBOX -> CooperPayConstants.SANDBOX_BASE_URL
                EnvironmentMode.PRODUCTION -> CooperPayConstants.PRODUCTION_BASE_URL
            }

    companion object {
        const val DEFAULT_MAINTENANCE_MESSAGE =
            "Cooper Pay is temporarily offline for scheduled maintenance. Please try again later."

        private const val DEFAULT_H2_URL =
            "jdbc:h2:file:./data/cooper_pay_dev;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH"

        private const val CLOUD_RUN_EPHEMERAL_H2_URL =
            "jdbc:h2:file:/tmp/cooper_pay_dev;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH"

        fun fromEnvironment(env: Map<String, String> = System.getenv()): GatewayConfig {
            val environment = when (env["COOPER_PAY_ENV"]?.trim()?.uppercase()) {
                "PRODUCTION", "PROD", "LIVE" -> EnvironmentMode.PRODUCTION
                else -> EnvironmentMode.SANDBOX
            }

            val isCloudRun = !env["K_SERVICE"].isNullOrBlank()
            val cloudSqlConnectionName = env["CLOUD_SQL_CONNECTION_NAME"]?.trim()?.takeIf { it.isNotEmpty() }
            val databaseName = env["DATABASE_NAME"]?.trim()?.takeIf { it.isNotEmpty() } ?: "cooper_pay"

            val databaseUrl = env["DATABASE_URL"]?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (cloudSqlConnectionName != null) {
                    "jdbc:postgresql:///$databaseName?cloudSqlInstance=$cloudSqlConnectionName" +
                        "&socketFactory=com.google.cloud.sql.postgres.SocketFactory"
                } else if (isCloudRun) {
                    CLOUD_RUN_EPHEMERAL_H2_URL
                } else {
                    DEFAULT_H2_URL
                }

            val isPostgres = databaseUrl.startsWith("jdbc:postgresql:", ignoreCase = true)

            // Cloud Run injects `PORT`; fall back to `COOPER_PAY_PORT` and then 8080.
            val port = env["PORT"]?.trim()?.toIntOrNull()
                ?: env["COOPER_PAY_PORT"]?.trim()?.toIntOrNull()
                ?: 8080

            return GatewayConfig(
                environment = environment,
                host = env["COOPER_PAY_HOST"]?.trim()?.takeIf { it.isNotEmpty() } ?: "0.0.0.0",
                port = port,
                adminApiKey = env["COOPER_PAY_ADMIN_API_KEY"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "cooper-pay-dev-admin-key",
                databaseUrl = databaseUrl,
                databaseUser = env["DATABASE_USER"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: if (isPostgres) "cooper_pay" else "sa",
                databasePassword = env["DATABASE_PASSWORD"]
                    ?: if (isPostgres) "cooper_pay_dev_password" else "",
                maxPoolSize = env["DATABASE_MAX_POOL_SIZE"]?.trim()?.toIntOrNull() ?: 10,
                maintenanceMode = env["COOPER_PAY_MAINTENANCE_MODE"]?.trim()?.equals("true", ignoreCase = true) ?: false,
                maintenanceMessage = env["COOPER_PAY_MAINTENANCE_MESSAGE"]?.trim()?.takeIf { it.isNotEmpty() }
                    ?: DEFAULT_MAINTENANCE_MESSAGE,
                maintenanceRetryAfterSeconds = env["COOPER_PAY_MAINTENANCE_RETRY_AFTER"]?.trim()?.toIntOrNull()
                    ?.takeIf { it > 0 } ?: 300,
                seedSandboxDemoMerchant = env["COOPER_PAY_SEED_DEMO"]?.trim()?.equals("false", ignoreCase = true)?.not()
                    ?: (environment == EnvironmentMode.SANDBOX),
                publicBaseUrlOverride = env["COOPER_PAY_PUBLIC_BASE_URL"]?.trim()?.takeIf { it.isNotEmpty() },
                rsaPrivateKeyPem = env["COOPER_PAY_RSA_PRIVATE_KEY_PEM"]?.trim()?.takeIf { it.isNotEmpty() },
            )
        }

        fun forInMemoryTest(
            dbName: String,
            environment: EnvironmentMode = EnvironmentMode.SANDBOX,
            adminApiKey: String = "test-admin-key",
            maintenanceMode: Boolean = false,
            seedSandboxDemoMerchant: Boolean = false,
            publicBaseUrlOverride: String? = null,
            rsaPrivateKeyPem: String? = null,
        ): GatewayConfig = GatewayConfig(
            environment = environment,
            host = "127.0.0.1",
            port = 0,
            adminApiKey = adminApiKey,
            databaseUrl = "jdbc:h2:mem:$dbName;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
            databaseUser = "sa",
            databasePassword = "",
            maxPoolSize = 4,
            maintenanceMode = maintenanceMode,
            seedSandboxDemoMerchant = seedSandboxDemoMerchant,
            publicBaseUrlOverride = publicBaseUrlOverride,
            rsaPrivateKeyPem = rsaPrivateKeyPem,
        )
    }
}
