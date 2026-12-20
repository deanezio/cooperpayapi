package com.cooperpay.gateway.payments

import com.cooperpay.gateway.auth.AuthenticatedMerchantContext
import com.cooperpay.gateway.plugins.CooperPayApiException
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.gateway.security.ApiKeyGenerator
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.CooperPayWebhookSigner
import com.cooperpay.shared.CreateWebhookEndpointRequest
import com.cooperpay.shared.EnvironmentMode
import com.cooperpay.shared.FieldError
import com.cooperpay.shared.WebhookDeliveryDto
import com.cooperpay.shared.WebhookEndpointDto
import com.cooperpay.shared.WebhookEventDto
import com.cooperpay.shared.WebhookEventType
import com.cooperpay.shared.ZambiaValidators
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
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

@Serializable
private data class WebhookEnvelopePayload(
    val eventId: String,
    val eventType: String,
    val environment: EnvironmentMode,
    val merchantId: String,
    val accountId: String,
    val resourceId: String,
    val createdAt: String,
    val dataJson: String,
)

class WebhookService(
    private val repository: PaymentRepository,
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

    fun registerEndpoint(
        context: AuthenticatedMerchantContext,
        request: CreateWebhookEndpointRequest,
    ): WebhookEndpointDto {
        val url = request.url.trim()
        val requireHttps = context.environment == EnvironmentMode.PRODUCTION
        if (!ZambiaValidators.isValidCallbackUrl(url, requireHttps = requireHttps)) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.UNPROCESSABLE_ENTITY,
                message = if (requireHttps) {
                    "Production webhook endpoints must use a valid HTTPS URL."
                } else {
                    "Invalid webhook URL '$url'. Use https:// (or http://localhost in Sandbox)."
                },
                fieldErrors = listOf(
                    FieldError("url", "INVALID_WEBHOOK_URL", "Provide a valid webhook endpoint URL."),
                ),
            )
        }

        val events = request.enabledEvents.distinct().ifEmpty { WebhookEventType.entries }
        val endpoint = WebhookEndpointDto(
            id = "we_${shortId()}",
            merchantId = context.merchantId,
            accountId = context.accountId,
            url = url,
            description = request.description?.trim()?.takeIf { it.isNotEmpty() },
            signingSecret = ApiKeyGenerator.generateSigningKey(context.environment),
            enabledEvents = events,
            active = true,
            createdAt = Instant.now().toString(),
        )
        repository.insertWebhookEndpoint(endpoint)
        return endpoint
    }

    fun listEndpoints(context: AuthenticatedMerchantContext): List<WebhookEndpointDto> =
        repository.listWebhookEndpoints(context.accountId)

    fun deleteEndpoint(context: AuthenticatedMerchantContext, endpointId: String) {
        val deleted = repository.deleteWebhookEndpoint(context.accountId, endpointId)
        if (!deleted) {
            throw CooperPayApiException.notFound(
                errorCode = CooperPayErrorCode.WEBHOOK_ENDPOINT_NOT_FOUND,
                message = "Webhook endpoint '$endpointId' was not found for account '${context.accountCode}'.",
            )
        }
    }

    suspend fun emitEvent(
        context: AuthenticatedMerchantContext,
        type: WebhookEventType,
        resourceId: String,
        resourceJson: String,
    ): WebhookEventDto {
        val eventId = "evt_${shortId()}"
        val now = Instant.now().toString()
        val envelope = WebhookEnvelopePayload(
            eventId = eventId,
            eventType = type.eventName,
            environment = context.environment,
            merchantId = context.merchantId,
            accountId = context.accountId,
            resourceId = resourceId,
            createdAt = now,
            dataJson = resourceJson,
        )
        val payloadJson = CooperPayJson.encodeToString(WebhookEnvelopePayload.serializer(), envelope)
        val accountSignature = CooperPayWebhookSigner.signPayload(payloadJson, context.signingKey)

        val event = WebhookEventDto(
            id = eventId,
            type = type,
            eventName = type.eventName,
            resourceId = resourceId,
            payloadJson = payloadJson,
            signatureHeader = accountSignature,
            createdAt = now,
        )
        repository.insertWebhookEvent(context.merchantId, context.accountId, event)

        val subscribedEndpoints = repository.listWebhookEndpoints(context.accountId)
            .filter { it.active && type in it.enabledEvents }

        val deliveries = subscribedEndpoints.map { endpoint ->
            deliverToEndpoint(event, endpoint, attemptNumber = 1)
        }
        return event.copy(deliveries = deliveries)
    }

    fun listEvents(context: AuthenticatedMerchantContext, limit: Int = 50): List<WebhookEventDto> =
        repository.listWebhookEvents(context.accountId, limit)

    suspend fun replayEvent(context: AuthenticatedMerchantContext, eventId: String): WebhookEventDto {
        val existing = repository.findWebhookEventById(context.accountId, eventId)
            ?: throw CooperPayApiException.notFound(
                errorCode = CooperPayErrorCode.WEBHOOK_EVENT_NOT_FOUND,
                message = "Webhook event '$eventId' was not found.",
            )

        val subscribedEndpoints = repository.listWebhookEndpoints(context.accountId)
            .filter { it.active && existing.type in it.enabledEvents }

        val nextAttempt = (existing.deliveries.maxOfOrNull { it.attemptNumber } ?: 0) + 1
        subscribedEndpoints.forEach { endpoint ->
            deliverToEndpoint(existing, endpoint, attemptNumber = nextAttempt)
        }
        return repository.findWebhookEventById(context.accountId, eventId) ?: existing
    }

    private suspend fun deliverToEndpoint(
        event: WebhookEventDto,
        endpoint: WebhookEndpointDto,
        attemptNumber: Int,
    ): WebhookDeliveryDto {
        val endpointSignature = CooperPayWebhookSigner.signPayload(event.payloadJson, endpoint.signingSecret)
        val now = Instant.now().toString()

        // Never block or leak external calls for well-known sandbox demo sink domains
        val isSimulatedSink = endpoint.url.contains(".demo.cooperpay.co.zm", ignoreCase = true) ||
            endpoint.url.contains("example.com", ignoreCase = true) ||
            !enableLiveHttpDispatch

        val delivery = if (isSimulatedSink) {
            WebhookDeliveryDto(
                id = "del_${shortId()}",
                eventId = event.id,
                endpointId = endpoint.id,
                targetUrl = endpoint.url,
                signatureHeader = endpointSignature,
                delivered = true,
                responseStatusCode = 200,
                responseSummary = "Sandbox webhook accepted (200 OK — signed with ${CooperPayConstants.WEBHOOK_SIGNATURE_HEADER})",
                attemptNumber = attemptNumber,
                attemptedAt = now,
            )
        } else {
            val result = withTimeoutOrNull(1_500L) {
                runCatching {
                    val response = httpClient.post(endpoint.url) {
                        contentType(ContentType.Application.Json)
                        header(CooperPayConstants.WEBHOOK_SIGNATURE_HEADER, endpointSignature)
                        header("x-cooperpay-event-id", event.id)
                        header("x-cooperpay-event-type", event.eventName)
                        setBody(event.payloadJson)
                    }
                    response.status.value to response.status.description
                }
            }

            when {
                result == null -> WebhookDeliveryDto(
                    id = "del_${shortId()}",
                    eventId = event.id,
                    endpointId = endpoint.id,
                    targetUrl = endpoint.url,
                    signatureHeader = endpointSignature,
                    delivered = false,
                    responseStatusCode = null,
                    responseSummary = "Timed out waiting for merchant webhook endpoint (> 1.5s)",
                    attemptNumber = attemptNumber,
                    attemptedAt = now,
                )
                result.isSuccess -> {
                    val (status, desc) = result.getOrThrow()
                    WebhookDeliveryDto(
                        id = "del_${shortId()}",
                        eventId = event.id,
                        endpointId = endpoint.id,
                        targetUrl = endpoint.url,
                        signatureHeader = endpointSignature,
                        delivered = status in 200..299,
                        responseStatusCode = status,
                        responseSummary = "HTTP $status $desc",
                        attemptNumber = attemptNumber,
                        attemptedAt = now,
                    )
                }
                else -> WebhookDeliveryDto(
                    id = "del_${shortId()}",
                    eventId = event.id,
                    endpointId = endpoint.id,
                    targetUrl = endpoint.url,
                    signatureHeader = endpointSignature,
                    delivered = false,
                    responseStatusCode = null,
                    responseSummary = "Delivery failed: ${result.exceptionOrNull()?.message ?: "Connection refused"}",
                    attemptNumber = attemptNumber,
                    attemptedAt = now,
                )
            }
        }

        repository.insertWebhookDelivery(delivery)
        return delivery
    }

    private fun shortId(): String = UUID.randomUUID().toString().replace("-", "").take(20)

    override fun close() {
        runCatching { httpClient.close() }
    }
}
