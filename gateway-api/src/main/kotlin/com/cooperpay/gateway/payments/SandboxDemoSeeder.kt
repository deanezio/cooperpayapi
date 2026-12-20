package com.cooperpay.gateway.payments

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.db.DatabaseFactory
import com.cooperpay.gateway.security.ApiKeyGenerator
import com.cooperpay.shared.BusinessType
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CredentialStatus
import com.cooperpay.shared.EnvironmentMode
import com.cooperpay.shared.MerchantChannelType
import com.cooperpay.shared.OnboardingStatus
import java.time.Instant

/**
 * Idempotently seeds a pre-approved Sandbox demo merchant ("Cooper Pay Sandbox Merchant")
 * with deterministic sandbox API credentials so developers and the Cooper Pay Android Demo App
 * can immediately process payments, captures, refunds, and webhooks against a local gateway instance.
 */
object SandboxDemoSeeder {
    private const val DEMO_MERCHANT_ID = "00000000-0000-4000-8000-000000000001"
    private const val DEMO_ACCOUNT_ID = "00000000-0000-4000-8000-000000000002"
    private const val DEMO_CREDENTIAL_ID = "00000000-0000-4000-8000-000000000003"
    private const val DEMO_WEBHOOK_ENDPOINT_ID = "we_cooper_demo_0001"

    fun seedIfEnabled(databaseFactory: DatabaseFactory, config: GatewayConfig) {
        if (!config.seedSandboxDemoMerchant || config.environment != EnvironmentMode.SANDBOX) {
            return
        }

        val now = Instant.now().toString()
        databaseFactory.inTransaction { conn ->
            val exists = conn.prepareStatement("SELECT 1 FROM api_credentials WHERE public_key = ?").use { ps ->
                ps.setString(1, CooperPayConstants.SANDBOX_DEMO_PUBLIC_KEY)
                ps.executeQuery().use { rs -> rs.next() }
            }
            if (exists) return@inTransaction

            conn.prepareStatement(
                """
                INSERT INTO merchants (
                    id, merchant_code, business_name, trading_name, business_type,
                    pacra_registration_number, zra_tpin, contact_full_name, contact_email, contact_phone,
                    email_verified, physical_address, province, district, website_url,
                    onboarding_status, compliance_notes, requested_payment_channels, settlement_bank_json,
                    zra_smart_invoice_enabled, zra_bhf_id, zra_dvc_srl_no, zra_vat_registered, zra_vsdc_base_url,
                    created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, DEMO_MERCHANT_ID)
                ps.setString(2, "CP-MCH-DEMO01")
                ps.setString(3, CooperPayConstants.SANDBOX_DEMO_MERCHANT_NAME)
                ps.setString(4, "Cooper Pay Demo")
                ps.setString(5, BusinessType.LIMITED_COMPANY.name)
                ps.setString(6, "120260000001")
                ps.setString(7, "1000000001")
                ps.setString(8, "Cooper Sandbox Admin")
                ps.setString(9, "sandbox@cooperpay.co.zm")
                ps.setString(10, "+260971000001")
                ps.setBoolean(11, true)
                ps.setString(12, "Plot 100 Cairo Road, Lusaka")
                ps.setString(13, "Lusaka")
                ps.setString(14, "Lusaka")
                ps.setString(15, "https://sandbox.cooperpay.co.zm")
                ps.setString(16, OnboardingStatus.SANDBOX_APPROVED.name)
                ps.setString(17, "Pre-provisioned sandbox demo merchant")
                ps.setString(18, """["MTN_MOMO_ZM","AIRTEL_MONEY_ZM","ZAMTEL_KWACHA","VISA_CARD","MASTERCARD","BANK_TRANSFER_NFS"]""")
                ps.setString(19, null)
                ps.setBoolean(20, true)
                ps.setString(21, "000")
                ps.setString(22, "ZRA-VSDC-SANDBOX-001")
                ps.setBoolean(23, true)
                ps.setString(24, "https://sandbox-vsdc.zra.org.zm")
                ps.setString(25, now)
                ps.setString(26, now)
                ps.executeUpdate()
            }

            conn.prepareStatement(
                """
                INSERT INTO merchant_accounts (
                    id, merchant_id, account_code, account_name, channel_type, country_code,
                    callback_url, service_payment_notifications_url, ip_whitelist, settlement_currency,
                    enabled_transaction_methods, enabled_transaction_types, enabled_currencies,
                    zra_branch_id, zra_device_serial_no, smart_invoice_enabled, is_active, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, DEMO_ACCOUNT_ID)
                ps.setString(2, DEMO_MERCHANT_ID)
                ps.setString(3, "CP-ACC-DEMO01")
                ps.setString(4, CooperPayConstants.SANDBOX_DEMO_ACCOUNT_NAME)
                ps.setString(5, MerchantChannelType.MOBILE_APP.name)
                ps.setString(6, "ZM")
                ps.setString(7, "https://merchant.demo.cooperpay.co.zm/webhooks/collections")
                ps.setString(8, "https://merchant.demo.cooperpay.co.zm/webhooks/service-payments")
                ps.setString(9, null)
                ps.setString(10, "ZMW")
                ps.setString(11, """["MOBILE_MONEY","BANK_CARD"]""")
                ps.setString(12, """["COLLECTION","DISBURSEMENT","REFUND"]""")
                ps.setString(13, """["ZMW","USD"]""")
                ps.setString(14, "000")
                ps.setString(15, "ZRA-VSDC-SANDBOX-001")
                ps.setBoolean(16, true)
                ps.setBoolean(17, true)
                ps.setString(18, now)
                ps.executeUpdate()
            }

            conn.prepareStatement(
                """
                INSERT INTO api_credentials (
                    id, merchant_id, account_id, environment, public_key, signing_key,
                    secret_key_hash, label, status, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, DEMO_CREDENTIAL_ID)
                ps.setString(2, DEMO_MERCHANT_ID)
                ps.setString(3, DEMO_ACCOUNT_ID)
                ps.setString(4, EnvironmentMode.SANDBOX.name)
                ps.setString(5, CooperPayConstants.SANDBOX_DEMO_PUBLIC_KEY)
                ps.setString(6, CooperPayConstants.SANDBOX_DEMO_SIGNING_KEY)
                ps.setString(7, ApiKeyGenerator.hashSecretKey(CooperPayConstants.SANDBOX_DEMO_SECRET_KEY))
                ps.setString(8, "Pre-provisioned Sandbox Demo Key")
                ps.setString(9, CredentialStatus.ACTIVE.name)
                ps.setString(10, now)
                ps.executeUpdate()
            }

            conn.prepareStatement(
                """
                INSERT INTO webhook_endpoints (
                    id, merchant_id, account_id, url, description, signing_secret,
                    enabled_events_json, is_active, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, DEMO_WEBHOOK_ENDPOINT_ID)
                ps.setString(2, DEMO_MERCHANT_ID)
                ps.setString(3, DEMO_ACCOUNT_ID)
                ps.setString(4, "https://merchant.demo.cooperpay.co.zm/webhooks")
                ps.setString(5, "Default Sandbox Webhook Sink")
                ps.setString(6, CooperPayConstants.SANDBOX_DEMO_SIGNING_KEY)
                ps.setString(
                    7,
                    """["PAYMENT_INTENT_CREATED","PAYMENT_INTENT_REQUIRES_ACTION","PAYMENT_INTENT_AUTHORIZED","PAYMENT_INTENT_SUCCEEDED","PAYMENT_INTENT_FAILED","PAYMENT_INTENT_CANCELED","CHARGE_CAPTURED","REFUND_CREATED","REFUND_SUCCEEDED"]""",
                )
                ps.setBoolean(8, true)
                ps.setString(9, now)
                ps.executeUpdate()
            }

            // Seed initial Sandbox currency wallets (ZMW & USD) across all 3 Cooper Pay wallet types
            data class SeedWallet(
                val id: String,
                val currency: String,
                val type: String,
                val availableMinor: Long,
                val unclearedMinor: Long,
                val reserveMinor: Long,
            )

            val seedWallets = listOf(
                SeedWallet("wal_demo_zmw_col", "ZMW", "MERCHANT_COLLECTION", 40_000_00L, 5_000_00L, 2_500_00L),
                SeedWallet("wal_demo_zmw_pay", "ZMW", "MERCHANT_PAYOUT", 15_000_00L, 0L, 0L),
                SeedWallet("wal_demo_zmw_svc", "ZMW", "SERVICE_PAYMENTS", 7_500_00L, 0L, 0L),
                SeedWallet("wal_demo_usd_col", "USD", "MERCHANT_COLLECTION", 1_200_00L, 0L, 120_00L),
                SeedWallet("wal_demo_usd_pay", "USD", "MERCHANT_PAYOUT", 250_00L, 0L, 0L),
                SeedWallet("wal_demo_usd_svc", "USD", "SERVICE_PAYMENTS", 0L, 0L, 0L),
            )
            conn.prepareStatement(
                """
                INSERT INTO merchant_wallets (
                    id, merchant_id, account_id, currency, wallet_type,
                    available_balance_minor, uncleared_balance_minor, reserve_balance_minor, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                for (w in seedWallets) {
                    ps.setString(1, w.id)
                    ps.setString(2, DEMO_MERCHANT_ID)
                    ps.setString(3, DEMO_ACCOUNT_ID)
                    ps.setString(4, w.currency)
                    ps.setString(5, w.type)
                    ps.setLong(6, w.availableMinor)
                    ps.setLong(7, w.unclearedMinor)
                    ps.setLong(8, w.reserveMinor)
                    ps.setString(9, now)
                    ps.executeUpdate()
                }
            }
        }
    }
}
