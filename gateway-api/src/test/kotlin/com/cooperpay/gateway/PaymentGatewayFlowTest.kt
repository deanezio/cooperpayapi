package com.cooperpay.gateway

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.shared.BankTransferRail
import com.cooperpay.shared.CancelPaymentIntentRequest
import com.cooperpay.shared.CaptureMethod
import com.cooperpay.shared.CapturePaymentIntentRequest
import com.cooperpay.shared.CompletePaymentActionRequest
import com.cooperpay.shared.ConfirmPaymentIntentRequest
import com.cooperpay.shared.CooperPayApiResponse
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.CooperPayWebhookSigner
import com.cooperpay.shared.CreatePaymentIntentRequest
import com.cooperpay.shared.CreateRefundRequest
import com.cooperpay.shared.CreateWebhookEndpointRequest
import com.cooperpay.shared.DigitalWalletProvider
import com.cooperpay.shared.EnvironmentMode
import com.cooperpay.shared.MobileMoneyProvider
import com.cooperpay.shared.NextActionType
import com.cooperpay.shared.PaymentIntentDto
import com.cooperpay.shared.PaymentIntentStatus
import com.cooperpay.shared.PaymentMethodType
import com.cooperpay.shared.PaymentTokenDto
import com.cooperpay.shared.RefundDto
import com.cooperpay.shared.RefundReason
import com.cooperpay.shared.SandboxCatalogResponse
import com.cooperpay.shared.SandboxTestCatalog
import com.cooperpay.shared.TokenizeBankTransferRequest
import com.cooperpay.shared.TokenizeCardRequest
import com.cooperpay.shared.TokenizeMobileMoneyRequest
import com.cooperpay.shared.TokenizePaymentMethodRequest
import com.cooperpay.shared.TokenizeWalletRequest
import com.cooperpay.shared.TransactionListResponse
import com.cooperpay.shared.WebhookEndpointDto
import com.cooperpay.shared.WebhookEventDto
import com.cooperpay.shared.WebhookEventType
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PaymentGatewayFlowTest {

    private val pk = CooperPayConstants.SANDBOX_DEMO_PUBLIC_KEY
    private val sk = CooperPayConstants.SANDBOX_DEMO_SECRET_KEY
    private val sigKey = CooperPayConstants.SANDBOX_DEMO_SIGNING_KEY

    private fun ApplicationTestBuilder.createJsonClient(): HttpClient = createClient {
        install(ContentNegotiation) {
            json(CooperPayJson)
        }
    }

    private fun seededConfig(): GatewayConfig = GatewayConfig.forInMemoryTest(
        dbName = "cooper_pay_payments_${UUID.randomUUID().toString().replace("-", "")}",
        environment = EnvironmentMode.SANDBOX,
        seedSandboxDemoMerchant = true,
    )

    @Test
    fun cardTokenizeAuthorizePartialCapturePartialRefundAndWebhookSignature() = testApplication {
        application { cooperPayModule(seededConfig()) }
        val client = createJsonClient()

        // 1. Sandbox catalog is publicly accessible with x-api-version
        val catalogResp = client.get("/api/sandbox/catalog") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.OK, catalogResp.status)
        val catalog = catalogResp.body<CooperPayApiResponse<SandboxCatalogResponse>>().data!!
        assertTrue(catalog.testCards.isNotEmpty())

        // 2. Client tokenizes card with ONLY public-key
        val tokenResp = client.post("/api/payments/tokens") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                TokenizePaymentMethodRequest(
                    type = PaymentMethodType.CARD,
                    card = TokenizeCardRequest(
                        cardNumber = SandboxTestCatalog.CARD_VISA_SUCCESS,
                        expiryMonth = 12,
                        expiryYear = 2030,
                        cvc = "424",
                        cardholderName = "Chanda Mwansa",
                    ),
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, tokenResp.status)
        val token = tokenResp.body<CooperPayApiResponse<PaymentTokenDto>>().data!!
        assertEquals("4242", token.summary.cardLast4)

        // 3. Merchant server creates MANUAL capture intent with Idempotency-Key
        val idempKey = "order-manual-001"
        val createResp1 = client.post("/api/payments/intents") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            header(CooperPayConstants.IDEMPOTENCY_KEY_HEADER, idempKey)
            contentType(ContentType.Application.Json)
            setBody(
                CreatePaymentIntentRequest(
                    amountMinor = 50_000L, // ZMW 500.00
                    currency = "ZMW",
                    captureMethod = CaptureMethod.MANUAL,
                    description = "Cooper Pay Sandbox Deposit",
                    customerEmail = "chanda@example.com",
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, createResp1.status)
        val intent = createResp1.body<CooperPayApiResponse<PaymentIntentDto>>().data!!
        assertEquals(PaymentIntentStatus.REQUIRES_PAYMENT_METHOD, intent.status)

        // 3b. Replaying identical request returns identical intent with x-idempotent-replayed: true
        val createResp2 = client.post("/api/payments/intents") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            header(CooperPayConstants.IDEMPOTENCY_KEY_HEADER, idempKey)
            contentType(ContentType.Application.Json)
            setBody(
                CreatePaymentIntentRequest(
                    amountMinor = 50_000L,
                    currency = "ZMW",
                    captureMethod = CaptureMethod.MANUAL,
                    description = "Cooper Pay Sandbox Deposit",
                    customerEmail = "chanda@example.com",
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, createResp2.status)
        assertEquals("true", createResp2.headers[CooperPayConstants.IDEMPOTENT_REPLAYED_HEADER])
        assertEquals(intent.id, createResp2.body<CooperPayApiResponse<PaymentIntentDto>>().data!!.id)

        // 3c. Reusing same Idempotency-Key with DIFFERENT payload returns 409 Conflict
        val conflictResp = client.post("/api/payments/intents") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            header(CooperPayConstants.IDEMPOTENCY_KEY_HEADER, idempKey)
            contentType(ContentType.Application.Json)
            setBody(CreatePaymentIntentRequest(amountMinor = 99_900L, currency = "ZMW"))
        }
        assertEquals(HttpStatusCode.Conflict, conflictResp.status)
        assertEquals(CooperPayErrorCode.IDEMPOTENCY_CONFLICT.name, conflictResp.body<CooperPayApiResponse<Unit>>().code)

        // 4. Confirming with wrong clientSecret using public-key only -> 401
        val badSecretResp = client.post("/api/payments/intents/${intent.id}/confirm") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(ConfirmPaymentIntentRequest(clientSecret = "wrong_secret", paymentTokenId = token.id))
        }
        assertEquals(HttpStatusCode.Unauthorized, badSecretResp.status)

        // 5. Client confirms intent with public-key + clientSecret -> REQUIRES_CAPTURE
        val confirmResp = client.post("/api/payments/intents/${intent.id}/confirm") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(ConfirmPaymentIntentRequest(clientSecret = intent.clientSecret, paymentTokenId = token.id))
        }
        assertEquals(HttpStatusCode.OK, confirmResp.status)
        val authorized = confirmResp.body<CooperPayApiResponse<PaymentIntentDto>>().data!!
        assertEquals(PaymentIntentStatus.REQUIRES_CAPTURE, authorized.status)
        assertEquals(50_000L, authorized.amountAuthorizedMinor)
        assertEquals(0L, authorized.amountCapturedMinor)
        assertNull(authorized.zraFiscalReceipt)

        // 6. Merchant partially captures ZMW 400.00 (40_000 minor) -> SUCCEEDED + ZRA Smart Invoice receipt
        val captureResp = client.post("/api/payments/intents/${intent.id}/capture") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(CapturePaymentIntentRequest(amountToCaptureMinor = 40_000L))
        }
        assertEquals(HttpStatusCode.OK, captureResp.status)
        val captured = captureResp.body<CooperPayApiResponse<PaymentIntentDto>>().data!!
        assertEquals(PaymentIntentStatus.SUCCEEDED, captured.status)
        assertEquals(40_000L, captured.amountCapturedMinor)
        assertNotNull(captured.zraFiscalReceipt)

        // 7. Partial refund ZMW 150.00 succeeds; over-refund ZMW 300.00 rejected (only 250 left)
        val refund1Resp = client.post("/api/payments/refunds") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(CreateRefundRequest(paymentIntentId = intent.id, amountMinor = 15_000L, reason = RefundReason.REQUESTED_BY_CUSTOMER))
        }
        assertEquals(HttpStatusCode.Created, refund1Resp.status)
        val refund1 = refund1Resp.body<CooperPayApiResponse<RefundDto>>().data!!
        assertEquals(15_000L, refund1.amountMinor)
        assertNotNull(refund1.zraCreditNoteNumber)

        val overRefundResp = client.post("/api/payments/refunds") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(CreateRefundRequest(paymentIntentId = intent.id, amountMinor = 30_000L))
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, overRefundResp.status)
        assertEquals(
            CooperPayErrorCode.REFUND_AMOUNT_EXCEEDS_AVAILABLE.name,
            overRefundResp.body<CooperPayApiResponse<Unit>>().code,
        )

        // 8. Webhook events were emitted and carry valid HMAC-SHA256 signatures
        val eventsResp = client.get("/api/webhooks/events") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }
        assertEquals(HttpStatusCode.OK, eventsResp.status)
        val events = eventsResp.body<CooperPayApiResponse<List<WebhookEventDto>>>().data!!
        assertTrue(events.any { it.type == WebhookEventType.PAYMENT_INTENT_AUTHORIZED })
        assertTrue(events.any { it.type == WebhookEventType.CHARGE_CAPTURED })
        assertTrue(events.any { it.type == WebhookEventType.REFUND_SUCCEEDED })
        for (event in events) {
            assertTrue(
                CooperPayWebhookSigner.verifySignature(event.payloadJson, sigKey, event.signatureHeader),
                "Webhook event ${event.id} signature should verify with merchant signingKey",
            )
        }

        // 9. Register custom webhook endpoint, replay an event, and delete endpoint
        val epResp = client.post("/api/webhooks/endpoints") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(CreateWebhookEndpointRequest(url = "https://example.com/cooper-hook", description = "Test Hook"))
        }
        assertEquals(HttpStatusCode.Created, epResp.status)
        val endpoint = epResp.body<CooperPayApiResponse<WebhookEndpointDto>>().data!!

        val replayResp = client.post("/api/webhooks/events/${events.first().id}/replay") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }
        assertEquals(HttpStatusCode.OK, replayResp.status)
        val replayed = replayResp.body<CooperPayApiResponse<WebhookEventDto>>().data!!
        assertTrue(replayed.deliveries.any { it.endpointId == endpoint.id && it.delivered })

        val deleteResp = client.delete("/api/webhooks/endpoints/${endpoint.id}") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }
        assertEquals(HttpStatusCode.OK, deleteResp.status)

        // 10. Unified transaction ledger reflects captured volume & refund
        val txResp = client.get("/api/payments/transactions") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }
        assertEquals(HttpStatusCode.OK, txResp.status)
        val txData = txResp.body<CooperPayApiResponse<TransactionListResponse>>().data!!
        assertEquals(40_000L, txData.stats.totalCapturedMinorByCurrency["ZMW"])
        assertEquals(15_000L, txData.stats.totalRefundedMinorByCurrency["ZMW"])
        assertEquals(2, txData.ledger.size) // 1 payment + 1 refund
    }

    @Test
    fun supportsThreeDsMobileMoneyBankTransferWalletDeclineAndVoid() = testApplication {
        application { cooperPayModule(seededConfig()) }
        val client = createJsonClient()

        // 1. 3DS2 Challenge card -> 202 REQUIRES_ACTION -> complete OTP 123456 -> SUCCEEDED
        val pi3ds = createIntent(client, 25_000L, "ZMW", CaptureMethod.AUTOMATIC)
        val confirm3ds = client.post("/api/payments/intents/${pi3ds.id}/confirm") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                ConfirmPaymentIntentRequest(
                    clientSecret = pi3ds.clientSecret,
                    paymentMethod = TokenizePaymentMethodRequest(
                        type = PaymentMethodType.CARD,
                        card = TokenizeCardRequest(
                            cardNumber = SandboxTestCatalog.CARD_3DS_CHALLENGE,
                            expiryMonth = 12,
                            expiryYear = 2030,
                            cvc = "315",
                        ),
                    ),
                ),
            )
        }
        assertEquals(HttpStatusCode.Accepted, confirm3ds.status)
        val pending3ds = confirm3ds.body<CooperPayApiResponse<PaymentIntentDto>>().data!!
        assertEquals(PaymentIntentStatus.REQUIRES_ACTION, pending3ds.status)
        assertEquals(NextActionType.THREE_DS_CHALLENGE, pending3ds.nextAction?.type)

        val complete3ds = client.post("/api/payments/intents/${pi3ds.id}/complete-action") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                CompletePaymentActionRequest(
                    clientSecret = pi3ds.clientSecret,
                    challengeId = pending3ds.nextAction?.challengeId,
                    otpOrPin = SandboxTestCatalog.THREE_DS_APPROVE_OTP,
                    approved = true,
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, complete3ds.status)
        assertEquals(PaymentIntentStatus.SUCCEEDED, complete3ds.body<CooperPayApiResponse<PaymentIntentDto>>().data!!.status)

        // 2. Mobile Money MTN MoMo -> prompt -> approve PIN 1234 -> SUCCEEDED
        val piMomo = createIntent(client, 10_000L, "ZMW", CaptureMethod.AUTOMATIC)
        val confirmMomo = client.post("/api/payments/intents/${piMomo.id}/confirm") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                ConfirmPaymentIntentRequest(
                    clientSecret = piMomo.clientSecret,
                    paymentMethod = TokenizePaymentMethodRequest(
                        type = PaymentMethodType.MOBILE_MONEY,
                        mobileMoney = TokenizeMobileMoneyRequest(
                            provider = MobileMoneyProvider.MTN_MOMO_ZM,
                            phoneNumber = "0961234567",
                        ),
                    ),
                ),
            )
        }
        assertEquals(HttpStatusCode.Accepted, confirmMomo.status)
        val momoPending = confirmMomo.body<CooperPayApiResponse<PaymentIntentDto>>().data!!
        assertEquals(NextActionType.MOBILE_MONEY_PROMPT, momoPending.nextAction?.type)

        val completeMomo = client.post("/api/payments/intents/${piMomo.id}/complete-action") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                CompletePaymentActionRequest(
                    clientSecret = piMomo.clientSecret,
                    otpOrPin = SandboxTestCatalog.MOBILE_MONEY_APPROVE_PIN,
                    approved = true,
                ),
            )
        }
        assertEquals(PaymentIntentStatus.SUCCEEDED, completeMomo.body<CooperPayApiResponse<PaymentIntentDto>>().data!!.status)

        // 3. Bank Transfer -> instructions -> confirm settlement -> SUCCEEDED
        val piBank = createIntent(client, 75_000L, "ZMW", CaptureMethod.AUTOMATIC)
        val confirmBank = client.post("/api/payments/intents/${piBank.id}/confirm") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                ConfirmPaymentIntentRequest(
                    clientSecret = piBank.clientSecret,
                    paymentMethod = TokenizePaymentMethodRequest(
                        type = PaymentMethodType.BANK_TRANSFER,
                        bankTransfer = TokenizeBankTransferRequest(
                            rail = BankTransferRail.ZAMBIA_NFS_INSTANT,
                            bankName = "Zanaco",
                            accountHolderName = "Mulenga Banda",
                        ),
                    ),
                ),
            )
        }
        assertEquals(HttpStatusCode.Accepted, confirmBank.status)
        val bankPending = confirmBank.body<CooperPayApiResponse<PaymentIntentDto>>().data!!
        assertEquals(NextActionType.BANK_TRANSFER_INSTRUCTIONS, bankPending.nextAction?.type)
        assertNotNull(bankPending.nextAction?.bankReference)

        val completeBank = client.post("/api/payments/intents/${piBank.id}/complete-action") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(CompletePaymentActionRequest(clientSecret = piBank.clientSecret, approved = true))
        }
        assertEquals(PaymentIntentStatus.SUCCEEDED, completeBank.body<CooperPayApiResponse<PaymentIntentDto>>().data!!.status)

        // 4. Digital Wallet with MANUAL capture -> Authorized -> Void / Cancel
        val piWallet = createIntent(client, 15_000L, "USD", CaptureMethod.MANUAL)
        val confirmWallet = client.post("/api/payments/intents/${piWallet.id}/confirm") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                ConfirmPaymentIntentRequest(
                    clientSecret = piWallet.clientSecret,
                    paymentMethod = TokenizePaymentMethodRequest(
                        type = PaymentMethodType.DIGITAL_WALLET,
                        wallet = TokenizeWalletRequest(
                            provider = DigitalWalletProvider.COOPER_WALLET,
                            walletHandle = "chanda@cooperpay.co.zm",
                        ),
                    ),
                ),
            )
        }
        assertEquals(PaymentIntentStatus.REQUIRES_CAPTURE, confirmWallet.body<CooperPayApiResponse<PaymentIntentDto>>().data!!.status)

        val voidResp = client.post("/api/payments/intents/${piWallet.id}/cancel") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(CancelPaymentIntentRequest(reason = "Order canceled before dispatch"))
        }
        assertEquals(HttpStatusCode.OK, voidResp.status)
        val voided = voidResp.body<CooperPayApiResponse<PaymentIntentDto>>().data!!
        assertEquals(PaymentIntentStatus.CANCELED, voided.status)
        assertEquals(0L, voided.amountAuthorizedMinor)

        // 5. Insufficient funds test card -> FAILED with insufficient_funds
        val piDecline = createIntent(client, 12_000L, "ZMW", CaptureMethod.AUTOMATIC)
        val confirmDecline = client.post("/api/payments/intents/${piDecline.id}/confirm") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                ConfirmPaymentIntentRequest(
                    clientSecret = piDecline.clientSecret,
                    paymentMethod = TokenizePaymentMethodRequest(
                        type = PaymentMethodType.CARD,
                        card = TokenizeCardRequest(
                            cardNumber = SandboxTestCatalog.CARD_INSUFFICIENT_FUNDS,
                            expiryMonth = 12,
                            expiryYear = 2030,
                            cvc = "995",
                        ),
                    ),
                ),
            )
        }
        val declined = confirmDecline.body<CooperPayApiResponse<PaymentIntentDto>>().data!!
        assertEquals(PaymentIntentStatus.FAILED, declined.status)
        assertEquals("insufficient_funds", declined.failureCode)
    }

    private suspend fun createIntent(
        client: HttpClient,
        amountMinor: Long,
        currency: String,
        captureMethod: CaptureMethod,
    ): PaymentIntentDto {
        val resp = client.post("/api/payments/intents") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(CreatePaymentIntentRequest(amountMinor = amountMinor, currency = currency, captureMethod = captureMethod))
        }
        assertEquals(HttpStatusCode.Created, resp.status)
        return resp.body<CooperPayApiResponse<PaymentIntentDto>>().data!!
    }
}
