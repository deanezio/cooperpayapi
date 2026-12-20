package com.cooperpay.gateway.auth

import com.cooperpay.gateway.db.DatabaseFactory
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.gateway.security.ApiKeyGenerator
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CredentialStatus
import com.cooperpay.shared.EnvironmentMode
import com.cooperpay.shared.MerchantChannelType
import com.cooperpay.shared.OnboardingStatus
import com.cooperpay.shared.RegeneratedKeySetResponse
import com.cooperpay.shared.RegeneratedSecretKeyResponse
import com.cooperpay.shared.RevokedCredentialResponse
import com.cooperpay.shared.SupportedCountriesRegistry
import com.cooperpay.shared.TransactionMethod
import com.cooperpay.shared.TransactionType
import java.sql.Connection
import java.sql.ResultSet
import java.time.Instant
import java.util.UUID

data class StoredCredentialRecord(
    val credentialId: String,
    val publicKey: String,
    val signingKey: String,
    val secretKeyHash: String,
    val environment: EnvironmentMode,
    val credentialStatus: CredentialStatus,
    val lastUsedAt: String?,
    val merchantId: String,
    val merchantCode: String,
    val businessName: String,
    val onboardingStatus: OnboardingStatus,
    val zraTpin: String,
    val accountId: String,
    val accountCode: String,
    val accountName: String,
    val channelType: MerchantChannelType,
    val countryCode: String,
    val settlementCurrency: String,
    val enabledTransactionMethods: List<TransactionMethod>,
    val enabledTransactionTypes: List<TransactionType>,
    val enabledCurrencies: List<String>,
    val accountActive: Boolean,
    val zraBranchId: String,
    val zraDeviceSerialNo: String?,
    val smartInvoiceEnabled: Boolean,
)

class AuthRepository(private val db: DatabaseFactory) {

    fun findByPublicKey(publicKey: String): StoredCredentialRecord? = db.withConnection { conn ->
        conn.prepareStatement("$BASE_CREDENTIAL_SELECT WHERE c.public_key = ?").use { ps ->
            ps.setString(1, publicKey)
            ps.executeQuery().use { rs -> if (!rs.next()) null else readRecord(rs) }
        }
    }

    fun findByIdOrPublicKey(credentialIdOrPublicKey: String): StoredCredentialRecord? = db.withConnection { conn ->
        conn.prepareStatement("$BASE_CREDENTIAL_SELECT WHERE c.id = ? OR c.public_key = ?").use { ps ->
            ps.setString(1, credentialIdOrPublicKey)
            ps.setString(2, credentialIdOrPublicKey)
            ps.executeQuery().use { rs -> if (!rs.next()) null else readRecord(rs) }
        }
    }

    fun recordLastUsed(credentialId: String, timestamp: String = Instant.now().toString()) {
        db.withConnection { conn ->
            conn.prepareStatement("UPDATE api_credentials SET last_used_at = ? WHERE id = ?").use { ps ->
                ps.setString(1, timestamp)
                ps.setString(2, credentialId)
                ps.executeUpdate()
            }
        }
    }

    /**
     * Regenerates ONLY the secret-key in place while keeping both public-key and signing-key unchanged.
     */
    fun regenerateSecretKey(
        record: StoredCredentialRecord,
        actor: String,
    ): RegeneratedSecretKeyResponse {
        val now = Instant.now().toString()
        val newSecretKey = ApiKeyGenerator.generateSecretKey(record.environment)
        val newSecretHash = ApiKeyGenerator.hashSecretKey(newSecretKey)

        db.inTransaction { conn ->
            conn.prepareStatement(
                """
                UPDATE api_credentials
                SET secret_key_hash = ?, secret_rotated_at = ?, last_used_at = ?
                WHERE id = ? AND status = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, newSecretHash)
                ps.setString(2, now)
                ps.setString(3, now)
                ps.setString(4, record.credentialId)
                ps.setString(5, CredentialStatus.ACTIVE.name)
                ps.executeUpdate()
            }

            insertAuditLog(
                conn = conn,
                merchantId = record.merchantId,
                actor = actor,
                action = "SECRET_KEY_REGENERATED",
                details = "Regenerated secret-key for public-key ${record.publicKey} on account ${record.accountCode} (signing-key unchanged)",
                timestamp = now,
            )
        }

        return RegeneratedSecretKeyResponse(
            credentialId = record.credentialId,
            accountId = record.accountId,
            accountCode = record.accountCode,
            environment = record.environment,
            baseUrl = baseUrlFor(record.environment),
            publicKey = record.publicKey,
            signingKey = record.signingKey,
            secretKey = newSecretKey,
            rotatedAt = now,
        )
    }

    /**
     * Revokes the current credential set and generates a brand-new set of public-key,
     * signing-key, and strongly hashed secret-key.
     */
    fun regenerateAllKeys(
        record: StoredCredentialRecord,
        actor: String,
        label: String? = null,
    ): RegeneratedKeySetResponse {
        val now = Instant.now().toString()
        val newCredentialId = UUID.randomUUID().toString()
        val newKeySet = ApiKeyGenerator.generateCredentialSet(record.environment)
        val newSecretHash = ApiKeyGenerator.hashSecretKey(newKeySet.secretKey)

        db.inTransaction { conn ->
            conn.prepareStatement(
                """
                UPDATE api_credentials
                SET status = ?, revoked_at = ?
                WHERE account_id = ? AND environment = ? AND status = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, CredentialStatus.REVOKED.name)
                ps.setString(2, now)
                ps.setString(3, record.accountId)
                ps.setString(4, record.environment.name)
                ps.setString(5, CredentialStatus.ACTIVE.name)
                ps.executeUpdate()
            }

            conn.prepareStatement(
                """
                INSERT INTO api_credentials (
                    id, merchant_id, account_id, environment, public_key, signing_key, secret_key_hash,
                    label, status, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, newCredentialId)
                ps.setString(2, record.merchantId)
                ps.setString(3, record.accountId)
                ps.setString(4, record.environment.name)
                ps.setString(5, newKeySet.publicKey)
                ps.setString(6, newKeySet.signingKey)
                ps.setString(7, newSecretHash)
                ps.setString(8, label?.trim()?.takeIf { it.isNotEmpty() } ?: "Regenerated ${record.environment.name} Key Set")
                ps.setString(9, CredentialStatus.ACTIVE.name)
                ps.setString(10, now)
                ps.executeUpdate()
            }

            insertAuditLog(
                conn = conn,
                merchantId = record.merchantId,
                actor = actor,
                action = "ALL_CREDENTIALS_REGENERATED",
                details = "Replaced credential ${record.publicKey} with fresh key set ${newKeySet.publicKey} (including new signing-key) on account ${record.accountCode}",
                timestamp = now,
            )
        }

        return RegeneratedKeySetResponse(
            credentialId = newCredentialId,
            accountId = record.accountId,
            accountCode = record.accountCode,
            environment = record.environment,
            baseUrl = baseUrlFor(record.environment),
            publicKey = newKeySet.publicKey,
            signingKey = newKeySet.signingKey,
            secretKey = newKeySet.secretKey,
            revokedPublicKey = record.publicKey,
            createdAt = now,
        )
    }

    fun revokeCredential(
        record: StoredCredentialRecord,
        actor: String,
        reason: String?,
    ): RevokedCredentialResponse {
        val now = Instant.now().toString()
        db.inTransaction { conn ->
            conn.prepareStatement(
                """
                UPDATE api_credentials
                SET status = ?, revoked_at = ?
                WHERE id = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, CredentialStatus.REVOKED.name)
                ps.setString(2, now)
                ps.setString(3, record.credentialId)
                ps.executeUpdate()
            }

            insertAuditLog(
                conn = conn,
                merchantId = record.merchantId,
                actor = actor,
                action = "API_CREDENTIAL_REVOKED",
                details = "Revoked credential ${record.publicKey} (reason=${reason ?: "Not specified"})",
                timestamp = now,
            )
        }

        return RevokedCredentialResponse(
            credentialId = record.credentialId,
            accountId = record.accountId,
            publicKey = record.publicKey,
            environment = record.environment,
            status = CredentialStatus.REVOKED,
            revokedAt = now,
            reason = reason,
        )
    }

    private fun readRecord(rs: ResultSet): StoredCredentialRecord = StoredCredentialRecord(
        credentialId = rs.getString("cred_id"),
        publicKey = rs.getString("public_key"),
        signingKey = rs.getString("signing_key"),
        secretKeyHash = rs.getString("secret_key_hash"),
        environment = EnvironmentMode.valueOf(rs.getString("environment")),
        credentialStatus = CredentialStatus.valueOf(rs.getString("cred_status")),
        lastUsedAt = rs.getString("last_used_at"),
        merchantId = rs.getString("merchant_id"),
        merchantCode = rs.getString("merchant_code"),
        businessName = rs.getString("business_name"),
        onboardingStatus = OnboardingStatus.valueOf(rs.getString("onboarding_status")),
        zraTpin = rs.getString("zra_tpin"),
        accountId = rs.getString("account_id"),
        accountCode = rs.getString("account_code"),
        accountName = rs.getString("account_name"),
        channelType = MerchantChannelType.valueOf(rs.getString("channel_type")),
        countryCode = rs.getString("country_code") ?: SupportedCountriesRegistry.DEFAULT_COUNTRY_CODE,
        settlementCurrency = rs.getString("settlement_currency"),
        enabledTransactionMethods = rs.getString("enabled_transaction_methods")
            ?.let { CooperPayJson.decodeFromString<List<TransactionMethod>>(it) }
            ?: listOf(TransactionMethod.MOBILE_MONEY, TransactionMethod.BANK_CARD),
        enabledTransactionTypes = rs.getString("enabled_transaction_types")
            ?.let { CooperPayJson.decodeFromString<List<TransactionType>>(it) }
            ?: listOf(TransactionType.COLLECTION),
        enabledCurrencies = rs.getString("enabled_currencies")
            ?.let { CooperPayJson.decodeFromString<List<String>>(it) }
            ?: listOf(CooperPayConstants.DEFAULT_CURRENCY),
        accountActive = rs.getBoolean("account_active"),
        zraBranchId = rs.getString("zra_branch_id"),
        zraDeviceSerialNo = rs.getString("zra_device_serial_no"),
        smartInvoiceEnabled = rs.getBoolean("smart_invoice_enabled"),
    )

    private fun baseUrlFor(environment: EnvironmentMode): String = when (environment) {
        EnvironmentMode.SANDBOX -> CooperPayConstants.SANDBOX_BASE_URL
        EnvironmentMode.PRODUCTION -> CooperPayConstants.PRODUCTION_BASE_URL
    }

    private fun insertAuditLog(
        conn: Connection,
        merchantId: String,
        actor: String,
        action: String,
        details: String?,
        timestamp: String,
    ) {
        conn.prepareStatement(
            """
            INSERT INTO compliance_audit_logs (id, merchant_id, actor, action, details, created_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, UUID.randomUUID().toString())
            ps.setString(2, merchantId)
            ps.setString(3, actor)
            ps.setString(4, action)
            ps.setString(5, details)
            ps.setString(6, timestamp)
            ps.executeUpdate()
        }
    }

    companion object {
        private val BASE_CREDENTIAL_SELECT = """
            SELECT
                c.id AS cred_id,
                c.public_key,
                c.signing_key,
                c.secret_key_hash,
                c.environment,
                c.status AS cred_status,
                c.last_used_at,
                m.id AS merchant_id,
                m.merchant_code,
                m.business_name,
                m.onboarding_status,
                m.zra_tpin,
                a.id AS account_id,
                a.account_code,
                a.account_name,
                a.channel_type,
                a.country_code,
                a.settlement_currency,
                a.enabled_transaction_methods,
                a.enabled_transaction_types,
                a.enabled_currencies,
                a.is_active AS account_active,
                a.zra_branch_id,
                a.zra_device_serial_no,
                a.smart_invoice_enabled
            FROM api_credentials c
            INNER JOIN merchant_accounts a ON a.id = c.account_id
            INNER JOIN merchants m ON m.id = c.merchant_id
        """.trimIndent()
    }
}
