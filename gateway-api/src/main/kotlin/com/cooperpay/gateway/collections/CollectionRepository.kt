package com.cooperpay.gateway.collections

import com.cooperpay.gateway.db.DatabaseFactory
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.shared.CallbackDispatchLogDto
import com.cooperpay.shared.CollectionStatus
import com.cooperpay.shared.CollectionTransactionDto
import com.cooperpay.shared.EnvironmentMode
import com.cooperpay.shared.PrnValidationStatus
import com.cooperpay.shared.TransactionMethod
import com.cooperpay.shared.ZraFiscalReceiptDto
import java.sql.ResultSet
import java.sql.Statement

data class MerchantAccountCallbackUrls(
    val callbackUrl: String?,
    val servicePaymentNotificationsUrl: String?,
    val signingKey: String,
    val zraSmartInvoiceEnabled: Boolean,
    val zraTpin: String,
    val zraBranchId: String,
)

data class StoredCollectionRow(
    val dto: CollectionTransactionDto,
    val merchantId: String,
    val accountId: String,
    val environment: EnvironmentMode,
    val requestAmountMinor: Long,
    val transactionAmountMinor: Long,
    val transactionChargeMinor: Long,
    val totalCreditMinor: Long,
)

class CollectionRepository(private val databaseFactory: DatabaseFactory) {

    fun existsMerchantReference(accountId: String, merchantReference: String): Boolean =
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                "SELECT 1 FROM gateway_collections WHERE account_id = ? AND merchant_reference = ?",
            ).use { ps ->
                ps.setString(1, accountId)
                ps.setString(2, merchantReference)
                ps.executeQuery().use { rs -> rs.next() }
            }
        }

    fun insertCollection(row: StoredCollectionRow): StoredCollectionRow =
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                """
                INSERT INTO gateway_collections (
                    merchant_id, account_id, environment, merchant_reference, internal_reference,
                    transaction_type, transaction_method, request_currency, request_amount_minor,
                    transaction_currency, transaction_amount_minor, transaction_charge_minor,
                    charge_customer, total_credit_minor, provider_code, institution_name,
                    transaction_account, customer_name, customer_email, description,
                    redirect_url, payment_url, prn, prn_status, transaction_status,
                    status_message, zra_fiscal_receipt_json, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                Statement.RETURN_GENERATED_KEYS,
            ).use { ps ->
                val d = row.dto
                ps.setString(1, row.merchantId)
                ps.setString(2, row.accountId)
                ps.setString(3, row.environment.name)
                ps.setString(4, d.merchantReference)
                ps.setString(5, d.internalReference)
                ps.setString(6, d.transactionType)
                ps.setString(7, d.transactionMethod.name)
                ps.setString(8, d.requestCurrency)
                ps.setLong(9, row.requestAmountMinor)
                ps.setString(10, d.transactionCurrency)
                ps.setLong(11, row.transactionAmountMinor)
                ps.setLong(12, row.transactionChargeMinor)
                ps.setBoolean(13, d.chargeCustomer)
                ps.setLong(14, row.totalCreditMinor)
                ps.setString(15, d.providerCode)
                ps.setString(16, d.institutionName)
                ps.setString(17, d.transactionAccount)
                ps.setString(18, d.customerName)
                ps.setString(19, d.customerEmail)
                ps.setString(20, d.description)
                ps.setString(21, d.redirectUrl)
                ps.setString(22, d.paymentUrl)
                ps.setString(23, d.prn)
                ps.setString(24, d.prnStatus?.name)
                ps.setString(25, d.transactionStatus.name)
                ps.setString(26, d.statusMessage)
                ps.setString(27, d.zraFiscalReceipt?.let { CooperPayJson.encodeToString(ZraFiscalReceiptDto.serializer(), it) })
                ps.setString(28, d.createdAt)
                ps.setString(29, d.updatedAt)
                ps.executeUpdate()

                val generatedId = ps.generatedKeys.use { keys ->
                    if (keys.next()) keys.getLong(1) else d.id
                }
                row.copy(dto = d.copy(id = generatedId))
            }
        }

    fun updateCollection(row: StoredCollectionRow) {
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                """
                UPDATE gateway_collections SET
                    payment_url = ?,
                    prn_status = ?,
                    transaction_status = ?,
                    status_message = ?,
                    total_credit_minor = ?,
                    zra_fiscal_receipt_json = ?,
                    updated_at = ?
                WHERE internal_reference = ?
                """.trimIndent(),
            ).use { ps ->
                val d = row.dto
                ps.setString(1, d.paymentUrl)
                ps.setString(2, d.prnStatus?.name)
                ps.setString(3, d.transactionStatus.name)
                ps.setString(4, d.statusMessage)
                ps.setLong(5, row.totalCreditMinor)
                ps.setString(6, d.zraFiscalReceipt?.let { CooperPayJson.encodeToString(ZraFiscalReceiptDto.serializer(), it) })
                ps.setString(7, d.updatedAt)
                ps.setString(8, d.internalReference)
                ps.executeUpdate()
            }
        }
    }

    fun findByInternalReference(internalReference: String): StoredCollectionRow? =
        databaseFactory.withConnection { conn ->
            conn.prepareStatement("SELECT * FROM gateway_collections WHERE internal_reference = ?").use { ps ->
                ps.setString(1, internalReference)
                ps.executeQuery().use { rs -> if (rs.next()) mapRow(rs) else null }
            }
        }

    fun findByReferenceForAccount(accountId: String, reference: String): StoredCollectionRow? =
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                """
                SELECT * FROM gateway_collections
                WHERE account_id = ? AND (internal_reference = ? OR merchant_reference = ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, accountId)
                ps.setString(2, reference)
                ps.setString(3, reference)
                ps.executeQuery().use { rs -> if (rs.next()) mapRow(rs) else null }
            }
        }

    fun listForAccount(accountId: String, limit: Int = 50): List<CollectionTransactionDto> =
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                "SELECT * FROM gateway_collections WHERE account_id = ? ORDER BY id DESC LIMIT ?",
            ).use { ps ->
                ps.setString(1, accountId)
                ps.setInt(2, limit.coerceIn(1, 200))
                ps.executeQuery().use { rs ->
                    val list = mutableListOf<CollectionTransactionDto>()
                    while (rs.next()) list += mapRow(rs).dto
                    list
                }
            }
        }

    fun isPrnPaid(prn: String): Boolean = databaseFactory.withConnection { conn ->
        conn.prepareStatement("SELECT 1 FROM prn_payments WHERE prn = ?").use { ps ->
            ps.setString(1, prn.trim().uppercase())
            ps.executeQuery().use { rs -> rs.next() }
        }
    }

    fun markPrnPaid(
        prn: String,
        merchantId: String,
        accountId: String,
        internalReference: String,
        currency: String,
        amountMinor: Long,
        paidAt: String,
    ) {
        databaseFactory.withConnection { conn ->
            val exists = conn.prepareStatement("SELECT 1 FROM prn_payments WHERE prn = ?").use { ps ->
                ps.setString(1, prn.trim().uppercase())
                ps.executeQuery().use { rs -> rs.next() }
            }
            if (exists) return@withConnection

            conn.prepareStatement(
                """
                INSERT INTO prn_payments (
                    prn, merchant_id, account_id, internal_reference, currency, amount_minor, paid_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, prn.trim().uppercase())
                ps.setString(2, merchantId)
                ps.setString(3, accountId)
                ps.setString(4, internalReference)
                ps.setString(5, currency)
                ps.setLong(6, amountMinor)
                ps.setString(7, paidAt)
                ps.executeUpdate()
            }
        }
    }

    fun getAccountCallbackSettings(accountId: String): MerchantAccountCallbackUrls? =
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                """
                SELECT ma.callback_url, ma.service_payment_notifications_url, ma.smart_invoice_enabled,
                       ma.zra_branch_id, m.zra_tpin,
                       COALESCE(
                           (SELECT c.signing_key FROM api_credentials c
                            WHERE c.account_id = ma.id AND c.status = 'ACTIVE'
                            ORDER BY c.created_at DESC LIMIT 1),
                           ''
                       ) AS signing_key
                FROM merchant_accounts ma
                JOIN merchants m ON m.id = ma.merchant_id
                WHERE ma.id = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, accountId)
                ps.executeQuery().use { rs ->
                    if (rs.next()) {
                        MerchantAccountCallbackUrls(
                            callbackUrl = rs.getString("callback_url"),
                            servicePaymentNotificationsUrl = rs.getString("service_payment_notifications_url"),
                            signingKey = rs.getString("signing_key").orEmpty(),
                            zraSmartInvoiceEnabled = rs.getBoolean("smart_invoice_enabled"),
                            zraTpin = rs.getString("zra_tpin"),
                            zraBranchId = rs.getString("zra_branch_id"),
                        )
                    } else {
                        null
                    }
                }
            }
        }

    fun insertCallbackLog(merchantId: String, accountId: String, log: CallbackDispatchLogDto) {
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                """
                INSERT INTO callback_dispatch_logs (
                    id, merchant_id, account_id, event, internal_reference, merchant_reference,
                    target_url, hmac_signature, rsa_signature, canonical_signing_string,
                    payload_json, delivered, response_status_code, response_summary,
                    attempt_count, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, log.id)
                ps.setString(2, merchantId)
                ps.setString(3, accountId)
                ps.setString(4, log.event)
                ps.setString(5, log.internalReference)
                ps.setString(6, log.merchantReference)
                ps.setString(7, log.targetUrl)
                ps.setString(8, log.hmacSignature)
                ps.setString(9, log.rsaSignature)
                ps.setString(10, log.canonicalSigningString)
                ps.setString(11, log.payloadJson)
                ps.setBoolean(12, log.delivered)
                if (log.responseStatusCode != null) {
                    ps.setInt(13, log.responseStatusCode!!)
                } else {
                    ps.setNull(13, java.sql.Types.INTEGER)
                }
                ps.setString(14, log.responseSummary)
                ps.setInt(15, log.attemptCount)
                ps.setString(16, log.createdAt)
                ps.executeUpdate()
            }
        }
    }

    fun listCallbackLogs(
        accountId: String,
        internalReference: String? = null,
        limit: Int = 50,
    ): List<CallbackDispatchLogDto> = databaseFactory.withConnection { conn ->
        val sql = if (!internalReference.isNullOrBlank()) {
            "SELECT * FROM callback_dispatch_logs WHERE account_id = ? AND internal_reference = ? ORDER BY created_at DESC LIMIT ?"
        } else {
            "SELECT * FROM callback_dispatch_logs WHERE account_id = ? ORDER BY created_at DESC LIMIT ?"
        }
        conn.prepareStatement(sql).use { ps ->
            ps.setString(1, accountId)
            if (!internalReference.isNullOrBlank()) {
                ps.setString(2, internalReference.trim())
                ps.setInt(3, limit.coerceIn(1, 200))
            } else {
                ps.setInt(2, limit.coerceIn(1, 200))
            }
            ps.executeQuery().use { rs ->
                val list = mutableListOf<CallbackDispatchLogDto>()
                while (rs.next()) {
                    val statusObj = rs.getObject("response_status_code")
                    list += CallbackDispatchLogDto(
                        id = rs.getString("id"),
                        event = rs.getString("event"),
                        internalReference = rs.getString("internal_reference"),
                        merchantReference = rs.getString("merchant_reference"),
                        targetUrl = rs.getString("target_url"),
                        hmacSignature = rs.getString("hmac_signature"),
                        rsaSignature = rs.getString("rsa_signature"),
                        canonicalSigningString = rs.getString("canonical_signing_string"),
                        payloadJson = rs.getString("payload_json"),
                        delivered = rs.getBoolean("delivered"),
                        responseStatusCode = (statusObj as? Number)?.toInt(),
                        responseSummary = rs.getString("response_summary"),
                        attemptCount = rs.getInt("attempt_count"),
                        createdAt = rs.getString("created_at"),
                    )
                }
                list
            }
        }
    }

    private fun mapRow(rs: ResultSet): StoredCollectionRow {
        val reqMinor = rs.getLong("request_amount_minor")
        val txnMinor = rs.getLong("transaction_amount_minor")
        val chgMinor = rs.getLong("transaction_charge_minor")
        val credMinor = rs.getLong("total_credit_minor")
        val dto = CollectionTransactionDto(
            id = rs.getLong("id"),
            merchantReference = rs.getString("merchant_reference"),
            internalReference = rs.getString("internal_reference"),
            transactionType = rs.getString("transaction_type"),
            transactionMethod = TransactionMethod.valueOf(rs.getString("transaction_method")),
            requestCurrency = rs.getString("request_currency"),
            requestAmount = reqMinor / 100.0,
            transactionCurrency = rs.getString("transaction_currency"),
            transactionAmount = txnMinor / 100.0,
            transactionCharge = chgMinor / 100.0,
            chargeCustomer = rs.getBoolean("charge_customer"),
            totalCredit = credMinor / 100.0,
            providerCode = rs.getString("provider_code"),
            institutionName = rs.getString("institution_name"),
            transactionAccount = rs.getString("transaction_account"),
            customerName = rs.getString("customer_name"),
            customerEmail = rs.getString("customer_email"),
            description = rs.getString("description"),
            redirectUrl = rs.getString("redirect_url"),
            paymentUrl = rs.getString("payment_url"),
            prn = rs.getString("prn"),
            prnStatus = rs.getString("prn_status")?.let { PrnValidationStatus.valueOf(it) },
            transactionStatus = CollectionStatus.valueOf(rs.getString("transaction_status")),
            statusMessage = rs.getString("status_message"),
            zraFiscalReceipt = rs.getString("zra_fiscal_receipt_json")?.let {
                CooperPayJson.decodeFromString(ZraFiscalReceiptDto.serializer(), it)
            },
            createdAt = rs.getString("created_at"),
            updatedAt = rs.getString("updated_at"),
        )
        return StoredCollectionRow(
            dto = dto,
            merchantId = rs.getString("merchant_id"),
            accountId = rs.getString("account_id"),
            environment = EnvironmentMode.valueOf(rs.getString("environment")),
            requestAmountMinor = reqMinor,
            transactionAmountMinor = txnMinor,
            transactionChargeMinor = chgMinor,
            totalCreditMinor = credMinor,
        )
    }
}
