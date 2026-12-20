package com.cooperpay.gateway.collections

import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.gateway.security.GatewayRsaKeyManager
import com.cooperpay.shared.CallbackDispatchLogDto
import com.cooperpay.shared.CooperPayCallbackEnvelope
import com.cooperpay.shared.CooperPayCallbackPayload
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CooperPayWebhookSigner
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import java.io.Closeable
import java.time.Instant
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Dispatches GovBill/Cooper Pay asynchronous JSON callbacks with DUAL cryptographic signatures:
 * - `hmac-signature`: HMAC-SHA256 hex digest using the merchant account's `signingKey`
 * - `rsa-signature`: SHA256withRSA Base64 signature using Cooper Pay's RSA-2048 private key
 *
 * Canonical string:
 * `event:merchant_reference:internal_reference:transaction_type:transaction_status`
 */
class CallbackDispatcher(
    private val repository: CollectionRepository,
    private val rsaKeyManager: GatewayRsaKeyManager,
    private val enableLiveHttpDispatch: Boolean = true,
) : Closeable {

    private val httpClient: HttpClient by lazy {
        HttpClient(CIO) {
            expectSuccess = false
            engine {
                requestTimeout = 1_500
            }
        }
    }

    suspend fun dispatchCallback(
        merchantId: String,
        accountId: String,
        signingKey: String,
        targetUrl: String,
        event: String,
        payload: CooperPayCallbackPayload,
    ): CallbackDispatchLogDto {
        val envelope = CooperPayCallbackEnvelope(event = event, payload = payload)
        val payloadJson = CooperPayJson.encodeToString(CooperPayCallbackEnvelope.serializer(), envelope)

        val canonical = CooperPayWebhookSigner.buildCallbackCanonicalString(
            event = event,
            merchantReference = payload.merchantReference,
            internalReference = payload.internalReference,
            transactionType = payload.transactionType,
            transactionStatus = payload.transactionStatus,
        )
        val hmacSig = CooperPayWebhookSigner.signPayload(canonical, signingKey)
        val rsaSig = rsaKeyManager.signCanonical(canonical)
        val now = Instant.now().toString()

        val isSimulatedSink = !enableLiveHttpDispatch ||
            targetUrl.isBlank() ||
            targetUrl.contains(".demo.cooperpay.co.zm", ignoreCase = true) ||
            targetUrl.contains("example.com", ignoreCase = true) ||
            targetUrl.contains("acmecommerce.co.zm", ignoreCase = true)

        var delivered = false
        var statusCode: Int? = null
        var summary: String
        var attempts = 1

        if (isSimulatedSink) {
            delivered = true
            statusCode = 200
            summary = "Sandbox callback accepted (200 OK — signed with hmac-signature & rsa-signature)"
        } else {
            summary = "Not attempted"
            // Per spec: if merchant endpoint does not return 200 OK, retry delivery
            for (attempt in 1..2) {
                attempts = attempt
                val result = withTimeoutOrNull(1_500.milliseconds) {
                    runCatching {
                        val response = httpClient.post(targetUrl) {
                            contentType(ContentType.Application.Json)
                            header(CooperPayConstants.HMAC_SIGNATURE_HEADER, hmacSig)
                            header(CooperPayConstants.RSA_SIGNATURE_HEADER, rsaSig)
                            header(CooperPayConstants.WEBHOOK_SIGNATURE_HEADER, hmacSig)
                            setBody(payloadJson)
                        }
                        response.status.value to response.status.description
                    }
                }
                when {
                    result == null -> {
                        summary = "Timed out waiting for merchant callback URL (attempt $attempt)"
                    }
                    result.isSuccess -> {
                        val (code, desc) = result.getOrThrow()
                        statusCode = code
                        delivered = (code == 200)
                        summary = "HTTP $code $desc (attempt $attempt)"
                        if (delivered) break
                    }
                    else -> {
                        summary = "Delivery failed: ${result.exceptionOrNull()?.message ?: "Connection refused"} (attempt $attempt)"
                    }
                }
            }
        }

        val log = CallbackDispatchLogDto(
            id = "cb_${UUID.randomUUID().toString().replace("-", "").take(18)}",
            event = event,
            internalReference = payload.internalReference,
            merchantReference = payload.merchantReference,
            targetUrl = targetUrl.ifBlank { "https://merchant.demo.cooperpay.co.zm/webhooks/collections" },
            hmacSignature = hmacSig,
            rsaSignature = rsaSig,
            canonicalSigningString = canonical,
            payloadJson = payloadJson,
            delivered = delivered,
            responseStatusCode = statusCode,
            responseSummary = summary,
            attemptCount = attempts,
            createdAt = now,
        )
        repository.insertCallbackLog(merchantId, accountId, log)
        return log
    }

    override fun close() {
        runCatching { httpClient.close() }
    }
}
