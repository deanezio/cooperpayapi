package com.cooperpay.gateway.payments

import com.cooperpay.gateway.db.DatabaseFactory
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.shared.CaptureMethod
import com.cooperpay.shared.EnvironmentMode
import com.cooperpay.shared.NextActionDto
import com.cooperpay.shared.PaymentIntentDto
import com.cooperpay.shared.PaymentIntentStatus
import com.cooperpay.shared.PaymentMethodSummaryDto
import com.cooperpay.shared.PaymentMethodType
import com.cooperpay.shared.PaymentTokenDto
import com.cooperpay.shared.RefundDto
import com.cooperpay.shared.RefundReason
import com.cooperpay.shared.RefundStatus
import com.cooperpay.shared.WebhookDeliveryDto
import com.cooperpay.shared.WebhookEndpointDto
import com.cooperpay.shared.WebhookEventDto
import com.cooperpay.shared.WebhookEventType
import com.cooperpay.shared.ZraFiscalReceiptDto
import java.sql.ResultSet
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

data class StoredPaymentToken(
    val dto: PaymentTokenDto,
    val merchantId: String,
    val accountId: String,
    val sandboxFingerprint: String,
)

data class StoredIdempotencyRecord(
    val accountId: String,
    val idempotencyKey: String,
    val httpMethod: String,
    val requestPath: String,
    val requestHash: String,
    val httpStatus: Int,
    val responseBodyJson: String,
    val createdAt: String,
)

class PaymentRepository(private val databaseFactory: DatabaseFactory) {

    private val stringMapSerializer = MapSerializer(String.serializer(), String.serializer())
    private val webhookEventListSerializer = ListSerializer(WebhookEventType.serializer())

    // ========================================================================
    // Payment Tokens
    // ========================================================================

    fun insertToken(stored: StoredPaymentToken) {
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                """
                INSERT INTO payment_tokens (
                    id, merchant_id, account_id, environment, method_type,
                    summary_json, sandbox_fingerprint, reusable, used, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, stored.dto.id)
                ps.setString(2, stored.merchantId)
                ps.setString(3, stored.accountId)
                ps.setString(4, stored.dto.environment.name)
                ps.setString(5, stored.dto.type.name)
                ps.setString(6, CooperPayJson.encodeToString(PaymentMethodSummaryDto.serializer(), stored.dto.summary))
                ps.setString(7, stored.sandboxFingerprint)
                ps.setBoolean(8, stored.dto.reusable)
                ps.setBoolean(9, stored.dto.used)
                ps.setString(10, stored.dto.createdAt)
                ps.executeUpdate()
            }
        }
    }

    fun findTokenById(accountId: String, tokenId: String): StoredPaymentToken? =
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                "SELECT * FROM payment_tokens WHERE id = ? AND account_id = ?",
            ).use { ps ->
                ps.setString(1, tokenId)
                ps.setString(2, accountId)
                ps.executeQuery().use { rs ->
                    if (rs.next()) mapToken(rs) else null
                }
            }
        }

    fun markTokenUsed(tokenId: String) {
        databaseFactory.withConnection { conn ->
            conn.prepareStatement("UPDATE payment_tokens SET used = TRUE WHERE id = ?").use { ps ->
                ps.setString(1, tokenId)
                ps.executeUpdate()
            }
        }
    }

    private fun mapToken(rs: ResultSet): StoredPaymentToken {
        val summary = CooperPayJson.decodeFromString(
            PaymentMethodSummaryDto.serializer(),
            rs.getString("summary_json"),
        )
        return StoredPaymentToken(
            dto = PaymentTokenDto(
                id = rs.getString("id"),
                type = PaymentMethodType.valueOf(rs.getString("method_type")),
                environment = EnvironmentMode.valueOf(rs.getString("environment")),
                summary = summary,
                reusable = rs.getBoolean("reusable"),
                used = rs.getBoolean("used"),
                createdAt = rs.getString("created_at"),
            ),
            merchantId = rs.getString("merchant_id"),
            accountId = rs.getString("account_id"),
            sandboxFingerprint = rs.getString("sandbox_fingerprint"),
        )
    }

    // ========================================================================
    // Payment Intents
    // ========================================================================

    fun insertPaymentIntent(intent: PaymentIntentDto) {
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                """
                INSERT INTO payment_intents (
                    id, client_secret, merchant_id, account_id, environment,
                    amount_minor, currency, capture_method, status,
                    amount_authorized_minor, amount_captured_minor, amount_refunded_minor,
                    description, customer_email, customer_name, payment_token_id,
                    payment_method_json, next_action_json, failure_code, failure_message,
                    idempotency_key, zra_fiscal_receipt_json, metadata_json, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, intent.id)
                ps.setString(2, intent.clientSecret)
                ps.setString(3, intent.merchantId)
                ps.setString(4, intent.accountId)
                ps.setString(5, intent.environment.name)
                ps.setLong(6, intent.amountMinor)
                ps.setString(7, intent.currency)
                ps.setString(8, intent.captureMethod.name)
                ps.setString(9, intent.status.name)
                ps.setLong(10, intent.amountAuthorizedMinor)
                ps.setLong(11, intent.amountCapturedMinor)
                ps.setLong(12, intent.amountRefundedMinor)
                ps.setString(13, intent.description)
                ps.setString(14, intent.customerEmail)
                ps.setString(15, intent.customerName)
                ps.setString(16, intent.paymentTokenId)
                ps.setString(17, intent.paymentMethod?.let { CooperPayJson.encodeToString(PaymentMethodSummaryDto.serializer(), it) })
                ps.setString(18, intent.nextAction?.let { CooperPayJson.encodeToString(NextActionDto.serializer(), it) })
                ps.setString(19, intent.failureCode)
                ps.setString(20, intent.failureMessage)
                ps.setString(21, intent.idempotencyKey)
                ps.setString(22, intent.zraFiscalReceipt?.let { CooperPayJson.encodeToString(ZraFiscalReceiptDto.serializer(), it) })
                ps.setString(23, CooperPayJson.encodeToString(stringMapSerializer, intent.metadata))
                ps.setString(24, intent.createdAt)
                ps.setString(25, intent.updatedAt)
                ps.executeUpdate()
            }
        }
    }

    fun updatePaymentIntent(intent: PaymentIntentDto) {
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                """
                UPDATE payment_intents SET
                    status = ?,
                    amount_authorized_minor = ?,
                    amount_captured_minor = ?,
                    amount_refunded_minor = ?,
                    payment_token_id = ?,
                    payment_method_json = ?,
                    next_action_json = ?,
                    failure_code = ?,
                    failure_message = ?,
                    zra_fiscal_receipt_json = ?,
                    updated_at = ?
                WHERE id = ? AND account_id = ?
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, intent.status.name)
                ps.setLong(2, intent.amountAuthorizedMinor)
                ps.setLong(3, intent.amountCapturedMinor)
                ps.setLong(4, intent.amountRefundedMinor)
                ps.setString(5, intent.paymentTokenId)
                ps.setString(6, intent.paymentMethod?.let { CooperPayJson.encodeToString(PaymentMethodSummaryDto.serializer(), it) })
                ps.setString(7, intent.nextAction?.let { CooperPayJson.encodeToString(NextActionDto.serializer(), it) })
                ps.setString(8, intent.failureCode)
                ps.setString(9, intent.failureMessage)
                ps.setString(10, intent.zraFiscalReceipt?.let { CooperPayJson.encodeToString(ZraFiscalReceiptDto.serializer(), it) })
                ps.setString(11, intent.updatedAt)
                ps.setString(12, intent.id)
                ps.setString(13, intent.accountId)
                ps.executeUpdate()
            }
        }
    }

    fun findPaymentIntentById(accountId: String, intentId: String): PaymentIntentDto? =
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                "SELECT * FROM payment_intents WHERE id = ? AND account_id = ?",
            ).use { ps ->
                ps.setString(1, intentId)
                ps.setString(2, accountId)
                ps.executeQuery().use { rs ->
                    if (rs.next()) mapPaymentIntent(rs) else null
                }
            }
        }

    fun listPaymentIntents(
        accountId: String,
        statusFilter: PaymentIntentStatus? = null,
        methodFilter: PaymentMethodType? = null,
    ): List<PaymentIntentDto> = databaseFactory.withConnection { conn ->
        val sql = buildString {
            append("SELECT * FROM payment_intents WHERE account_id = ?")
            if (statusFilter != null) append(" AND status = ?")
            append(" ORDER BY created_at DESC")
        }
        conn.prepareStatement(sql).use { ps ->
            ps.setString(1, accountId)
            if (statusFilter != null) ps.setString(2, statusFilter.name)
            ps.executeQuery().use { rs ->
                val list = mutableListOf<PaymentIntentDto>()
                while (rs.next()) {
                    val dto = mapPaymentIntent(rs)
                    if (methodFilter == null || dto.paymentMethod?.type == methodFilter) {
                        list += dto
                    }
                }
                list
            }
        }
    }

    private fun mapPaymentIntent(rs: ResultSet): PaymentIntentDto = PaymentIntentDto(
        id = rs.getString("id"),
        clientSecret = rs.getString("client_secret"),
        merchantId = rs.getString("merchant_id"),
        accountId = rs.getString("account_id"),
        environment = EnvironmentMode.valueOf(rs.getString("environment")),
        amountMinor = rs.getLong("amount_minor"),
        currency = rs.getString("currency"),
        captureMethod = CaptureMethod.valueOf(rs.getString("capture_method")),
        status = PaymentIntentStatus.valueOf(rs.getString("status")),
        amountAuthorizedMinor = rs.getLong("amount_authorized_minor"),
        amountCapturedMinor = rs.getLong("amount_captured_minor"),
        amountRefundedMinor = rs.getLong("amount_refunded_minor"),
        description = rs.getString("description"),
        customerEmail = rs.getString("customer_email"),
        customerName = rs.getString("customer_name"),
        paymentTokenId = rs.getString("payment_token_id"),
        paymentMethod = rs.getString("payment_method_json")?.let {
            CooperPayJson.decodeFromString(PaymentMethodSummaryDto.serializer(), it)
        },
        nextAction = rs.getString("next_action_json")?.let {
            CooperPayJson.decodeFromString(NextActionDto.serializer(), it)
        },
        failureCode = rs.getString("failure_code"),
        failureMessage = rs.getString("failure_message"),
        idempotencyKey = rs.getString("idempotency_key"),
        zraFiscalReceipt = rs.getString("zra_fiscal_receipt_json")?.let {
            CooperPayJson.decodeFromString(ZraFiscalReceiptDto.serializer(), it)
        },
        metadata = CooperPayJson.decodeFromString(stringMapSerializer, rs.getString("metadata_json")),
        createdAt = rs.getString("created_at"),
        updatedAt = rs.getString("updated_at"),
    )

    // ========================================================================
    // Refunds
    // ========================================================================

    fun insertRefundAndUpdateIntent(refund: RefundDto, updatedIntent: PaymentIntentDto) {
        databaseFactory.inTransaction { conn ->
            conn.prepareStatement(
                """
                INSERT INTO refunds (
                    id, payment_intent_id, merchant_id, account_id,
                    amount_minor, currency, status, reason, notes,
                    zra_credit_note_number, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, refund.id)
                ps.setString(2, refund.paymentIntentId)
                ps.setString(3, refund.merchantId)
                ps.setString(4, refund.accountId)
                ps.setLong(5, refund.amountMinor)
                ps.setString(6, refund.currency)
                ps.setString(7, refund.status.name)
                ps.setString(8, refund.reason.name)
                ps.setString(9, refund.notes)
                ps.setString(10, refund.zraCreditNoteNumber)
                ps.setString(11, refund.createdAt)
                ps.executeUpdate()
            }

            conn.prepareStatement(
                "UPDATE payment_intents SET amount_refunded_minor = ?, updated_at = ? WHERE id = ? AND account_id = ?",
            ).use { ps ->
                ps.setLong(1, updatedIntent.amountRefundedMinor)
                ps.setString(2, updatedIntent.updatedAt)
                ps.setString(3, updatedIntent.id)
                ps.setString(4, updatedIntent.accountId)
                ps.executeUpdate()
            }
        }
    }

    fun findRefundById(accountId: String, refundId: String): RefundDto? =
        databaseFactory.withConnection { conn ->
            conn.prepareStatement("SELECT * FROM refunds WHERE id = ? AND account_id = ?").use { ps ->
                ps.setString(1, refundId)
                ps.setString(2, accountId)
                ps.executeQuery().use { rs -> if (rs.next()) mapRefund(rs) else null }
            }
        }

    fun listRefunds(accountId: String, paymentIntentId: String? = null): List<RefundDto> =
        databaseFactory.withConnection { conn ->
            val sql = if (paymentIntentId != null) {
                "SELECT * FROM refunds WHERE account_id = ? AND payment_intent_id = ? ORDER BY created_at DESC"
            } else {
                "SELECT * FROM refunds WHERE account_id = ? ORDER BY created_at DESC"
            }
            conn.prepareStatement(sql).use { ps ->
                ps.setString(1, accountId)
                if (paymentIntentId != null) ps.setString(2, paymentIntentId)
                ps.executeQuery().use { rs ->
                    val list = mutableListOf<RefundDto>()
                    while (rs.next()) list += mapRefund(rs)
                    list
                }
            }
        }

    private fun mapRefund(rs: ResultSet): RefundDto = RefundDto(
        id = rs.getString("id"),
        paymentIntentId = rs.getString("payment_intent_id"),
        merchantId = rs.getString("merchant_id"),
        accountId = rs.getString("account_id"),
        amountMinor = rs.getLong("amount_minor"),
        currency = rs.getString("currency"),
        status = RefundStatus.valueOf(rs.getString("status")),
        reason = RefundReason.valueOf(rs.getString("reason")),
        notes = rs.getString("notes"),
        zraCreditNoteNumber = rs.getString("zra_credit_note_number"),
        createdAt = rs.getString("created_at"),
    )

    // ========================================================================
    // Idempotency Records
    // ========================================================================

    fun findIdempotencyRecord(
        accountId: String,
        idempotencyKey: String,
        httpMethod: String,
        requestPath: String,
    ): StoredIdempotencyRecord? = databaseFactory.withConnection { conn ->
        conn.prepareStatement(
            """
            SELECT * FROM idempotency_records
            WHERE account_id = ? AND idempotency_key = ? AND http_method = ? AND request_path = ?
            """.trimIndent(),
        ).use { ps ->
            ps.setString(1, accountId)
            ps.setString(2, idempotencyKey)
            ps.setString(3, httpMethod)
            ps.setString(4, requestPath)
            ps.executeQuery().use { rs ->
                if (rs.next()) {
                    StoredIdempotencyRecord(
                        accountId = rs.getString("account_id"),
                        idempotencyKey = rs.getString("idempotency_key"),
                        httpMethod = rs.getString("http_method"),
                        requestPath = rs.getString("request_path"),
                        requestHash = rs.getString("request_hash"),
                        httpStatus = rs.getInt("http_status"),
                        responseBodyJson = rs.getString("response_body_json"),
                        createdAt = rs.getString("created_at"),
                    )
                } else {
                    null
                }
            }
        }
    }

    fun saveIdempotencyRecord(record: StoredIdempotencyRecord) {
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                """
                INSERT INTO idempotency_records (
                    account_id, idempotency_key, http_method, request_path,
                    request_hash, http_status, response_body_json, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, record.accountId)
                ps.setString(2, record.idempotencyKey)
                ps.setString(3, record.httpMethod)
                ps.setString(4, record.requestPath)
                ps.setString(5, record.requestHash)
                ps.setInt(6, record.httpStatus)
                ps.setString(7, record.responseBodyJson)
                ps.setString(8, record.createdAt)
                ps.executeUpdate()
            }
        }
    }

    // ========================================================================
    // Webhooks (Endpoints, Events, Deliveries)
    // ========================================================================

    fun insertWebhookEndpoint(endpoint: WebhookEndpointDto) {
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                """
                INSERT INTO webhook_endpoints (
                    id, merchant_id, account_id, url, description, signing_secret,
                    enabled_events_json, is_active, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, endpoint.id)
                ps.setString(2, endpoint.merchantId)
                ps.setString(3, endpoint.accountId)
                ps.setString(4, endpoint.url)
                ps.setString(5, endpoint.description)
                ps.setString(6, endpoint.signingSecret)
                ps.setString(7, CooperPayJson.encodeToString(webhookEventListSerializer, endpoint.enabledEvents))
                ps.setBoolean(8, endpoint.active)
                ps.setString(9, endpoint.createdAt)
                ps.executeUpdate()
            }
        }
    }

    fun listWebhookEndpoints(accountId: String): List<WebhookEndpointDto> =
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                "SELECT * FROM webhook_endpoints WHERE account_id = ? ORDER BY created_at DESC",
            ).use { ps ->
                ps.setString(1, accountId)
                ps.executeQuery().use { rs ->
                    val list = mutableListOf<WebhookEndpointDto>()
                    while (rs.next()) list += mapWebhookEndpoint(rs)
                    list
                }
            }
        }

    fun deleteWebhookEndpoint(accountId: String, endpointId: String): Boolean =
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                "DELETE FROM webhook_endpoints WHERE id = ? AND account_id = ?",
            ).use { ps ->
                ps.setString(1, endpointId)
                ps.setString(2, accountId)
                ps.executeUpdate() > 0
            }
        }

    private fun mapWebhookEndpoint(rs: ResultSet): WebhookEndpointDto = WebhookEndpointDto(
        id = rs.getString("id"),
        merchantId = rs.getString("merchant_id"),
        accountId = rs.getString("account_id"),
        url = rs.getString("url"),
        description = rs.getString("description"),
        signingSecret = rs.getString("signing_secret"),
        enabledEvents = CooperPayJson.decodeFromString(webhookEventListSerializer, rs.getString("enabled_events_json")),
        active = rs.getBoolean("is_active"),
        createdAt = rs.getString("created_at"),
    )

    fun insertWebhookEvent(merchantId: String, accountId: String, event: WebhookEventDto) {
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                """
                INSERT INTO webhook_events (
                    id, merchant_id, account_id, event_type, event_name,
                    resource_id, payload_json, signature_header, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, event.id)
                ps.setString(2, merchantId)
                ps.setString(3, accountId)
                ps.setString(4, event.type.name)
                ps.setString(5, event.eventName)
                ps.setString(6, event.resourceId)
                ps.setString(7, event.payloadJson)
                ps.setString(8, event.signatureHeader)
                ps.setString(9, event.createdAt)
                ps.executeUpdate()
            }
        }
    }

    fun insertWebhookDelivery(delivery: WebhookDeliveryDto) {
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                """
                INSERT INTO webhook_deliveries (
                    id, event_id, endpoint_id, target_url, signature_header,
                    delivered, response_status_code, response_summary, attempt_number, attempted_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
            ).use { ps ->
                ps.setString(1, delivery.id)
                ps.setString(2, delivery.eventId)
                ps.setString(3, delivery.endpointId)
                ps.setString(4, delivery.targetUrl)
                ps.setString(5, delivery.signatureHeader)
                ps.setBoolean(6, delivery.delivered)
                if (delivery.responseStatusCode != null) {
                    ps.setInt(7, delivery.responseStatusCode!!)
                } else {
                    ps.setNull(7, java.sql.Types.INTEGER)
                }
                ps.setString(8, delivery.responseSummary)
                ps.setInt(9, delivery.attemptNumber)
                ps.setString(10, delivery.attemptedAt)
                ps.executeUpdate()
            }
        }
    }

    fun findWebhookEventById(accountId: String, eventId: String): WebhookEventDto? =
        databaseFactory.withConnection { conn ->
            val base = conn.prepareStatement(
                "SELECT * FROM webhook_events WHERE id = ? AND account_id = ?",
            ).use { ps ->
                ps.setString(1, eventId)
                ps.setString(2, accountId)
                ps.executeQuery().use { rs -> if (rs.next()) mapWebhookEventBase(rs) else null }
            } ?: return@withConnection null

            base.copy(deliveries = listDeliveriesForEvent(base.id))
        }

    fun listWebhookEvents(accountId: String, limit: Int = 50): List<WebhookEventDto> =
        databaseFactory.withConnection { conn ->
            val events = conn.prepareStatement(
                "SELECT * FROM webhook_events WHERE account_id = ? ORDER BY created_at DESC LIMIT ?",
            ).use { ps ->
                ps.setString(1, accountId)
                ps.setInt(2, limit.coerceIn(1, 200))
                ps.executeQuery().use { rs ->
                    val list = mutableListOf<WebhookEventDto>()
                    while (rs.next()) list += mapWebhookEventBase(rs)
                    list
                }
            }
            events.map { event -> event.copy(deliveries = listDeliveriesForEvent(event.id)) }
        }

    private fun listDeliveriesForEvent(eventId: String): List<WebhookDeliveryDto> =
        databaseFactory.withConnection { conn ->
            conn.prepareStatement(
                "SELECT * FROM webhook_deliveries WHERE event_id = ? ORDER BY attempt_number DESC, attempted_at DESC",
            ).use { ps ->
                ps.setString(1, eventId)
                ps.executeQuery().use { rs ->
                    val list = mutableListOf<WebhookDeliveryDto>()
                    while (rs.next()) {
                        val codeObj = rs.getObject("response_status_code")
                        list += WebhookDeliveryDto(
                            id = rs.getString("id"),
                            eventId = rs.getString("event_id"),
                            endpointId = rs.getString("endpoint_id"),
                            targetUrl = rs.getString("target_url"),
                            signatureHeader = rs.getString("signature_header"),
                            delivered = rs.getBoolean("delivered"),
                            responseStatusCode = (codeObj as? Number)?.toInt(),
                            responseSummary = rs.getString("response_summary"),
                            attemptNumber = rs.getInt("attempt_number"),
                            attemptedAt = rs.getString("attempted_at"),
                        )
                    }
                    list
                }
            }
        }

    private fun mapWebhookEventBase(rs: ResultSet): WebhookEventDto = WebhookEventDto(
        id = rs.getString("id"),
        type = WebhookEventType.valueOf(rs.getString("event_type")),
        eventName = rs.getString("event_name"),
        resourceId = rs.getString("resource_id"),
        payloadJson = rs.getString("payload_json"),
        signatureHeader = rs.getString("signature_header"),
        createdAt = rs.getString("created_at"),
    )
}
