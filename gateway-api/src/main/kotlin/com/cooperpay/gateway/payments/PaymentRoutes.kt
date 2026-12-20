package com.cooperpay.gateway.payments

import com.cooperpay.gateway.auth.AuthService
import com.cooperpay.gateway.auth.authenticateMerchant
import com.cooperpay.gateway.auth.merchantAuthContext
import com.cooperpay.gateway.plugins.CooperPayApiException
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.gateway.plugins.requestIdOrNew
import com.cooperpay.gateway.plugins.respondSuccess
import com.cooperpay.gateway.security.ApiKeyGenerator
import com.cooperpay.shared.CancelPaymentIntentRequest
import com.cooperpay.shared.CapturePaymentIntentRequest
import com.cooperpay.shared.CompletePaymentActionRequest
import com.cooperpay.shared.ConfirmPaymentIntentRequest
import com.cooperpay.shared.CooperPayApiResponse
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.CreatePaymentIntentRequest
import com.cooperpay.shared.CreateRefundRequest
import com.cooperpay.shared.CreateWebhookEndpointRequest
import com.cooperpay.shared.PaymentIntentStatus
import com.cooperpay.shared.PaymentMethodType
import com.cooperpay.shared.SandboxCatalogResponse
import com.cooperpay.shared.TokenizePaymentMethodRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receive
import io.ktor.server.request.receiveNullable
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import java.time.Instant
import kotlinx.serialization.KSerializer

fun Application.configurePaymentRoutes(
    authService: AuthService,
    paymentRepository: PaymentRepository,
    paymentService: PaymentService,
    webhookService: WebhookService,
) {
    routing {
        route("/api") {
            // Public sandbox developer reference (test cards, test mobile money numbers, OTPs)
            route("/sandbox") {
                get("/catalog") {
                    call.respondSuccess(
                        data = SandboxCatalogResponse(),
                        message = "Cooper Pay Sandbox test cards, mobile money test numbers, and 3DS2 simulation codes.",
                        code = "SANDBOX_CATALOG_RETRIEVED",
                    )
                }
            }

            route("/payments") {
                // ============================================================
                // Client-Safe Routes (public-key; secret-key optional)
                // ============================================================
                authenticateMerchant(authService, requireSecretKey = false) {
                    post("/tokens") {
                        val context = call.merchantAuthContext
                        val request = call.receive<TokenizePaymentMethodRequest>()
                        val token = paymentService.tokenizePaymentMethod(context, request)
                        call.respondSuccess(
                            data = token,
                            message = "Payment method tokenized securely (${token.summary.displayLabel}).",
                            code = "PAYMENT_TOKEN_CREATED",
                            httpStatus = HttpStatusCode.Created,
                        )
                    }

                    get("/tokens/{tokenId}") {
                        val context = call.merchantAuthContext
                        val tokenId = call.parameters["tokenId"].orEmpty()
                        val token = paymentService.getPaymentToken(context, tokenId)
                        call.respondSuccess(
                            data = token,
                            message = "Payment method token retrieved.",
                            code = "PAYMENT_TOKEN_RETRIEVED",
                        )
                    }

                    get("/intents/{intentId}") {
                        val context = call.merchantAuthContext
                        val intentId = call.parameters["intentId"].orEmpty()
                        val clientSecret = call.request.queryParameters["clientSecret"]
                        val intent = paymentService.getPaymentIntent(context, intentId, clientSecret)
                        call.respondSuccess(
                            data = intent,
                            message = "Payment intent '${intent.id}' retrieved.",
                            code = "PAYMENT_INTENT_RETRIEVED",
                        )
                    }

                    post("/intents/{intentId}/confirm") {
                        val context = call.merchantAuthContext
                        val intentId = call.parameters["intentId"].orEmpty()
                        val request = call.receive<ConfirmPaymentIntentRequest>()
                        val fingerprint = CooperPayJson.encodeToString(ConfirmPaymentIntentRequest.serializer(), request)

                        call.respondWithIdempotency(
                            repository = paymentRepository,
                            accountId = context.accountId,
                            requestFingerprint = fingerprint,
                            dataSerializer = com.cooperpay.shared.PaymentIntentDto.serializer(),
                        ) {
                            val confirmed = paymentService.confirmPaymentIntent(context, intentId, request)
                            val (status, code, msg) = when (confirmed.status) {
                                PaymentIntentStatus.REQUIRES_ACTION -> Triple(
                                    HttpStatusCode.Accepted,
                                    "PAYMENT_ACTION_REQUIRED",
                                    "Customer action required (${confirmed.nextAction?.title ?: "Verification"}).",
                                )
                                PaymentIntentStatus.REQUIRES_CAPTURE -> Triple(
                                    HttpStatusCode.OK,
                                    "PAYMENT_AUTHORIZED",
                                    "Funds authorized and held for manual merchant capture.",
                                )
                                PaymentIntentStatus.SUCCEEDED -> Triple(
                                    HttpStatusCode.OK,
                                    "PAYMENT_SUCCEEDED",
                                    "Payment succeeded.",
                                )
                                PaymentIntentStatus.FAILED -> Triple(
                                    HttpStatusCode.OK,
                                    "PAYMENT_FAILED",
                                    confirmed.failureMessage ?: "Payment declined.",
                                )
                                else -> Triple(HttpStatusCode.OK, "PAYMENT_UPDATED", "Payment intent updated.")
                            }
                            IdempotentOutcome(data = confirmed, httpStatus = status, code = code, message = msg)
                        }
                    }

                    post("/intents/{intentId}/complete-action") {
                        val context = call.merchantAuthContext
                        val intentId = call.parameters["intentId"].orEmpty()
                        val request = call.receive<CompletePaymentActionRequest>()
                        val updated = paymentService.completePaymentAction(context, intentId, request)
                        call.respondSuccess(
                            data = updated,
                            message = when (updated.status) {
                                PaymentIntentStatus.SUCCEEDED -> "Customer verification passed and payment succeeded."
                                PaymentIntentStatus.REQUIRES_CAPTURE -> "Customer verification passed; funds authorized awaiting capture."
                                PaymentIntentStatus.FAILED -> updated.failureMessage ?: "Customer verification failed."
                                else -> "Payment action processed."
                            },
                            code = when (updated.status) {
                                PaymentIntentStatus.SUCCEEDED -> "PAYMENT_SUCCEEDED"
                                PaymentIntentStatus.REQUIRES_CAPTURE -> "PAYMENT_AUTHORIZED"
                                PaymentIntentStatus.FAILED -> "PAYMENT_FAILED"
                                else -> "PAYMENT_UPDATED"
                            },
                        )
                    }
                }

                // ============================================================
                // Merchant Server Routes (public-key + secret-key mandatory)
                // ============================================================
                authenticateMerchant(authService, requireSecretKey = true) {
                    post("/intents") {
                        val context = call.merchantAuthContext
                        val request = call.receive<CreatePaymentIntentRequest>()
                        val idempotencyKey = call.request.headers[CooperPayConstants.IDEMPOTENCY_KEY_HEADER]?.trim()
                        val fingerprint = CooperPayJson.encodeToString(CreatePaymentIntentRequest.serializer(), request)

                        call.respondWithIdempotency(
                            repository = paymentRepository,
                            accountId = context.accountId,
                            requestFingerprint = fingerprint,
                            dataSerializer = com.cooperpay.shared.PaymentIntentDto.serializer(),
                        ) {
                            val created = paymentService.createPaymentIntent(context, request, idempotencyKey)
                            IdempotentOutcome(
                                data = created,
                                httpStatus = HttpStatusCode.Created,
                                code = "PAYMENT_INTENT_CREATED",
                                message = "Payment intent '${created.id}' created.",
                            )
                        }
                    }

                    get("/intents") {
                        val context = call.merchantAuthContext
                        val statusParam = call.request.queryParameters["status"]?.trim()?.uppercase()
                        val methodParam = call.request.queryParameters["method"]?.trim()?.uppercase()
                        val statusFilter = statusParam?.takeIf { it.isNotEmpty() }?.let {
                            runCatching { PaymentIntentStatus.valueOf(it) }.getOrNull()
                        }
                        val methodFilter = methodParam?.takeIf { it.isNotEmpty() }?.let {
                            runCatching { PaymentMethodType.valueOf(it) }.getOrNull()
                        }
                        val intents = paymentService.listPaymentIntents(context, statusFilter, methodFilter)
                        call.respondSuccess(
                            data = intents,
                            message = "Retrieved ${intents.size} payment intent(s).",
                            code = "PAYMENT_INTENTS_LISTED",
                        )
                    }

                    post("/intents/{intentId}/capture") {
                        val context = call.merchantAuthContext
                        val intentId = call.parameters["intentId"].orEmpty()
                        val request = runCatching { call.receiveNullable<CapturePaymentIntentRequest>() }.getOrNull()
                            ?: CapturePaymentIntentRequest()
                        val fingerprint = CooperPayJson.encodeToString(CapturePaymentIntentRequest.serializer(), request)

                        call.respondWithIdempotency(
                            repository = paymentRepository,
                            accountId = context.accountId,
                            requestFingerprint = fingerprint,
                            dataSerializer = com.cooperpay.shared.PaymentIntentDto.serializer(),
                        ) {
                            val captured = paymentService.capturePaymentIntent(context, intentId, request)
                            IdempotentOutcome(
                                data = captured,
                                httpStatus = HttpStatusCode.OK,
                                code = "PAYMENT_CAPTURED",
                                message = "Captured ${captured.amountCapturedMinor} ${captured.currency} minor units for '${captured.id}'.",
                            )
                        }
                    }

                    post("/intents/{intentId}/cancel") {
                        val context = call.merchantAuthContext
                        val intentId = call.parameters["intentId"].orEmpty()
                        val request = runCatching { call.receiveNullable<CancelPaymentIntentRequest>() }.getOrNull()
                        val canceled = paymentService.cancelPaymentIntent(context, intentId, request)
                        call.respondSuccess(
                            data = canceled,
                            message = "Payment intent '${canceled.id}' has been canceled/voided.",
                            code = "PAYMENT_CANCELED",
                        )
                    }

                    post("/refunds") {
                        val context = call.merchantAuthContext
                        val request = call.receive<CreateRefundRequest>()
                        val fingerprint = CooperPayJson.encodeToString(CreateRefundRequest.serializer(), request)

                        call.respondWithIdempotency(
                            repository = paymentRepository,
                            accountId = context.accountId,
                            requestFingerprint = fingerprint,
                            dataSerializer = com.cooperpay.shared.RefundDto.serializer(),
                        ) {
                            val refund = paymentService.createRefund(context, request)
                            IdempotentOutcome(
                                data = refund,
                                httpStatus = HttpStatusCode.Created,
                                code = "REFUND_SUCCEEDED",
                                message = "Refund '${refund.id}' succeeded.",
                            )
                        }
                    }

                    get("/refunds") {
                        val context = call.merchantAuthContext
                        val intentId = call.request.queryParameters["paymentIntentId"]?.trim()?.takeIf { it.isNotEmpty() }
                        val refunds = paymentService.listRefunds(context, intentId)
                        call.respondSuccess(
                            data = refunds,
                            message = "Retrieved ${refunds.size} refund(s).",
                            code = "REFUNDS_LISTED",
                        )
                    }

                    get("/refunds/{refundId}") {
                        val context = call.merchantAuthContext
                        val refundId = call.parameters["refundId"].orEmpty()
                        val refund = paymentService.getRefund(context, refundId)
                        call.respondSuccess(
                            data = refund,
                            message = "Refund '${refund.id}' retrieved.",
                            code = "REFUND_RETRIEVED",
                        )
                    }

                    get("/transactions") {
                        val context = call.merchantAuthContext
                        val statusParam = call.request.queryParameters["status"]?.trim()?.uppercase()
                        val methodParam = call.request.queryParameters["method"]?.trim()?.uppercase()
                        val statusFilter = statusParam?.takeIf { it.isNotEmpty() }?.let {
                            runCatching { PaymentIntentStatus.valueOf(it) }.getOrNull()
                        }
                        val methodFilter = methodParam?.takeIf { it.isNotEmpty() }?.let {
                            runCatching { PaymentMethodType.valueOf(it) }.getOrNull()
                        }
                        val transactions = paymentService.listTransactions(context, statusFilter, methodFilter)
                        call.respondSuccess(
                            data = transactions,
                            message = "Retrieved transaction ledger (${transactions.ledger.size} entries).",
                            code = "TRANSACTIONS_LISTED",
                        )
                    }
                }
            }

            // ================================================================
            // Webhook Endpoints, Event Log & Replay (secret-key mandatory)
            // ================================================================
            route("/webhooks") {
                authenticateMerchant(authService, requireSecretKey = true) {
                    post("/endpoints") {
                        val context = call.merchantAuthContext
                        val request = call.receive<CreateWebhookEndpointRequest>()
                        val endpoint = webhookService.registerEndpoint(context, request)
                        call.respondSuccess(
                            data = endpoint,
                            message = "Webhook endpoint '${endpoint.id}' registered.",
                            code = "WEBHOOK_ENDPOINT_CREATED",
                            httpStatus = HttpStatusCode.Created,
                        )
                    }

                    get("/endpoints") {
                        val context = call.merchantAuthContext
                        val endpoints = webhookService.listEndpoints(context)
                        call.respondSuccess(
                            data = endpoints,
                            message = "Retrieved ${endpoints.size} webhook endpoint(s).",
                            code = "WEBHOOK_ENDPOINTS_LISTED",
                        )
                    }

                    delete("/endpoints/{endpointId}") {
                        val context = call.merchantAuthContext
                        val endpointId = call.parameters["endpointId"].orEmpty()
                        webhookService.deleteEndpoint(context, endpointId)
                        call.respondSuccess(
                            data = mapOf("deleted" to "true", "endpointId" to endpointId),
                            message = "Webhook endpoint '$endpointId' deleted.",
                            code = "WEBHOOK_ENDPOINT_DELETED",
                        )
                    }

                    get("/events") {
                        val context = call.merchantAuthContext
                        val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 50
                        val events = webhookService.listEvents(context, limit)
                        call.respondSuccess(
                            data = events,
                            message = "Retrieved ${events.size} webhook event(s).",
                            code = "WEBHOOK_EVENTS_LISTED",
                        )
                    }

                    post("/events/{eventId}/replay") {
                        val context = call.merchantAuthContext
                        val eventId = call.parameters["eventId"].orEmpty()
                        val replayed = webhookService.replayEvent(context, eventId)
                        call.respondSuccess(
                            data = replayed,
                            message = "Webhook event '${replayed.id}' replayed to subscribed endpoints.",
                            code = "WEBHOOK_EVENT_REPLAYED",
                        )
                    }
                }
            }
        }
    }
}

private data class IdempotentOutcome<T>(
    val data: T,
    val httpStatus: HttpStatusCode,
    val code: String,
    val message: String,
)

private suspend fun <T> ApplicationCall.respondWithIdempotency(
    repository: PaymentRepository,
    accountId: String,
    requestFingerprint: String,
    dataSerializer: KSerializer<T>,
    execute: suspend () -> IdempotentOutcome<T>,
) {
    val idempotencyKey = request.headers[CooperPayConstants.IDEMPOTENCY_KEY_HEADER]?.trim()?.takeIf { it.isNotEmpty() }
    val httpMethod = request.httpMethod.value
    val requestPath = request.path()
    val requestHash = ApiKeyGenerator.sha256Hex("$httpMethod:$requestPath:$requestFingerprint")

    if (idempotencyKey != null) {
        val existing = repository.findIdempotencyRecord(accountId, idempotencyKey, httpMethod, requestPath)
        if (existing != null) {
            if (existing.requestHash != requestHash) {
                throw CooperPayApiException.conflict(
                    errorCode = CooperPayErrorCode.IDEMPOTENCY_CONFLICT,
                    message = "Idempotency-Key '$idempotencyKey' was already used with a different request payload.",
                )
            }
            response.header(CooperPayConstants.IDEMPOTENT_REPLAYED_HEADER, "true")
            respondText(
                text = existing.responseBodyJson,
                contentType = ContentType.Application.Json,
                status = HttpStatusCode.fromValue(existing.httpStatus),
            )
            return
        }
    }

    val outcome = execute()
    val envelope = CooperPayApiResponse(
        status = if (outcome.httpStatus == HttpStatusCode.Accepted) "ACCEPTED" else "SUCCESS",
        httpStatus = outcome.httpStatus.value,
        code = outcome.code,
        message = outcome.message,
        retryable = false,
        requestId = requestIdOrNew(),
        timestamp = Instant.now().toString(),
        data = outcome.data,
    )
    val serializedEnvelope = CooperPayJson.encodeToString(
        CooperPayApiResponse.serializer(dataSerializer),
        envelope,
    )

    if (idempotencyKey != null) {
        repository.saveIdempotencyRecord(
            StoredIdempotencyRecord(
                accountId = accountId,
                idempotencyKey = idempotencyKey,
                httpMethod = httpMethod,
                requestPath = requestPath,
                requestHash = requestHash,
                httpStatus = outcome.httpStatus.value,
                responseBodyJson = serializedEnvelope,
                createdAt = Instant.now().toString(),
            ),
        )
    }

    respondText(
        text = serializedEnvelope,
        contentType = ContentType.Application.Json,
        status = outcome.httpStatus,
    )
}
