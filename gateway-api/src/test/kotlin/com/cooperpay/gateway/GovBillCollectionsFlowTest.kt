package com.cooperpay.gateway

import com.cooperpay.gateway.collections.HostedCardCheckoutApiResponse
import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.shared.CallbackDispatchLogDto
import com.cooperpay.shared.CollectForPaymentRequest
import com.cooperpay.shared.CollectionAckResponse
import com.cooperpay.shared.CollectionStatus
import com.cooperpay.shared.ConfirmCollectionRequest
import com.cooperpay.shared.CooperPayApiResponse
import com.cooperpay.shared.CooperPayCallbackEnvelope
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CooperPayWebhookSigner
import com.cooperpay.shared.EnvironmentMode
import com.cooperpay.shared.HostedCardCheckoutSubmitRequest
import com.cooperpay.shared.InitializeCollectionRequest
import com.cooperpay.shared.PrnLookupResponse
import com.cooperpay.shared.PrnValidationStatus
import com.cooperpay.shared.WalletBalancesResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class GovBillCollectionsFlowTest {

    private val pk = CooperPayConstants.SANDBOX_DEMO_PUBLIC_KEY
    private val sk = CooperPayConstants.SANDBOX_DEMO_SECRET_KEY
    private val sigKey = CooperPayConstants.SANDBOX_DEMO_SIGNING_KEY

    private fun ApplicationTestBuilder.createJsonClient(): HttpClient = createClient {
        install(ContentNegotiation) {
            json(CooperPayJson)
        }
    }

    private fun seededConfig(): GatewayConfig = GatewayConfig.forInMemoryTest(
        dbName = "cooper_pay_govbill_${UUID.randomUUID().toString().replace("-", "")}",
        environment = EnvironmentMode.SANDBOX,
        seedSandboxDemoMerchant = true,
    )

    @Test
    fun twoStepMobileMoneyCollectionDispatchesDualSignedHmacAndRsaCallbacksAndCreditsWallet() = testApplication {
        application { cooperPayModule(seededConfig()) }
        val client = createJsonClient()

        // 0. Download Cooper Pay RSA-2048 Public Key PEM
        val pemResp = client.get("/keys/cooperpay-sandbox.public.key.pem")
        assertEquals(HttpStatusCode.OK, pemResp.status)
        val rsaPublicKeyPem = pemResp.bodyAsText()
        assertTrue(rsaPublicKeyPem.contains("-----BEGIN PUBLIC KEY-----"))

        // 1. Step 1: Initialize 2-step Mobile Money collection (ZMW 400.00, 3% charge = 12.00, total_credit = 388.00)
        val initResp = client.post("/v1/collections/initialize") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                InitializeCollectionRequest(
                    merchantReference = "auto",
                    transactionMethod = "MOBILE_MONEY",
                    currency = "ZMW",
                    amount = 400.0,
                    providerCode = "mtn_momo_zm",
                    msisdn = "260961000001",
                    customerName = "CHANDA MWANSA",
                    customerEmail = "chanda@example.com",
                    description = "2-Step Collection Test",
                    chargeCustomer = false,
                    requireConfirmation = true,
                ),
            )
        }
        assertEquals(HttpStatusCode.Accepted, initResp.status)
        val initAck = initResp.body<CooperPayApiResponse<CollectionAckResponse>>().data!!
        assertTrue(initAck.internalReference.startsWith("COOPAY"))
        assertTrue(initAck.merchantReference.startsWith("MCTREF"))
        assertEquals(CollectionStatus.PENDING, initAck.transactionStatus)
        assertEquals(12.0, initAck.transactionCharge)
        assertEquals(388.0, initAck.totalCredit)

        // 2. Verify `transaction.charges` callback was emitted with valid HMAC + RSA signatures
        val chargesLogs = client.get("/collections/callbacks?internal_reference=${initAck.internalReference}") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }.body<CooperPayApiResponse<List<CallbackDispatchLogDto>>>().data!!
        assertEquals(1, chargesLogs.size)
        val chargesLog = chargesLogs.single()
        assertEquals("transaction.charges", chargesLog.event)
        assertTrue(CooperPayWebhookSigner.verifySignature(chargesLog.canonicalSigningString, sigKey, chargesLog.hmacSignature))
        assertTrue(CooperPayWebhookSigner.verifyRsaSignature(chargesLog.canonicalSigningString, rsaPublicKeyPem, chargesLog.rsaSignature))

        // 3. Step 2: Confirm collection -> completes Mobile Money collection & credits wallet
        val confirmResp = client.post("/v1/collections/confirm") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(ConfirmCollectionRequest(internalReference = initAck.internalReference))
        }
        assertEquals(HttpStatusCode.Accepted, confirmResp.status)
        val confirmAck = confirmResp.body<CooperPayApiResponse<CollectionAckResponse>>().data!!
        assertEquals(CollectionStatus.COMPLETED, confirmAck.transactionStatus)

        // Verify `transaction.completed` callback payload + dual signatures
        val allLogs = client.get("/collections/callbacks?internal_reference=${initAck.internalReference}") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }.body<CooperPayApiResponse<List<CallbackDispatchLogDto>>>().data!!
        val completedLog = allLogs.first { it.event == "transaction.completed" }
        assertTrue(CooperPayWebhookSigner.verifySignature(completedLog.canonicalSigningString, sigKey, completedLog.hmacSignature))
        assertTrue(CooperPayWebhookSigner.verifyRsaSignature(completedLog.canonicalSigningString, rsaPublicKeyPem, completedLog.rsaSignature))

        val parsedEnvelope = CooperPayJson.decodeFromString(CooperPayCallbackEnvelope.serializer(), completedLog.payloadJson)
        assertEquals("transaction.completed", parsedEnvelope.event)
        assertEquals("COMPLETED", parsedEnvelope.payload.transactionStatus)
        assertEquals(388.0, parsedEnvelope.payload.totalCredit)

        // Verify ZMW MERCHANT_COLLECTION available_balance increased by 388.0 (40000 -> 40388)
        val wallets = client.get("/data/wallet-balances?currency=ZMW&wallet_type=MERCHANT_COLLECTION") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }.body<CooperPayApiResponse<WalletBalancesResponse>>().data!!.merchantWallets
        assertEquals(40_388.0, wallets.single().availableBalance)

        // 4. Insufficient balance MSISDN (*0002) with 1-step require_confirmation=false -> FAILED + transaction.failed
        val failInit = client.post("/collections/initialize") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                InitializeCollectionRequest(
                    merchantReference = "ORDER-FAIL-001",
                    transactionMethod = "MOBILE_MONEY",
                    currency = "ZMW",
                    amount = 200.0,
                    providerCode = "mtn_momo_zm",
                    msisdn = "260961000002",
                    customerName = "JOHN DOE",
                    requireConfirmation = false,
                ),
            )
        }
        assertEquals(HttpStatusCode.Accepted, failInit.status)
        val failAck = failInit.body<CooperPayApiResponse<CollectionAckResponse>>().data!!
        assertEquals(CollectionStatus.FAILED, failAck.transactionStatus)

        val failLogs = client.get("/collections/callbacks?internal_reference=${failAck.internalReference}") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }.body<CooperPayApiResponse<List<CallbackDispatchLogDto>>>().data!!
        assertTrue(failLogs.any { it.event == "transaction.failed" })
    }

    @Test
    fun cardHostedCheckoutReturnsPaymentUrlAndSignedRedirectParams() = testApplication {
        application { cooperPayModule(seededConfig()) }
        val client = createJsonClient()

        val rsaPublicKeyPem = client.get("/keys/cooperpay-sandbox.public.key.pem").bodyAsText()

        // 1. 1-step Card Collection -> returns payment_url
        val initResp = client.post("/v1/collections/initialize") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                InitializeCollectionRequest(
                    merchantReference = "CARD-ORD-100",
                    transactionMethod = "CARD",
                    currency = "USD",
                    amount = 100.0,
                    providerCode = "visa_card",
                    customerName = "MUTALE CHILESHE",
                    customerEmail = "mutale@example.com",
                    redirectUrl = "https://merchant.example.com/complete-payment",
                    chargeCustomer = true,
                    requireConfirmation = false,
                ),
            )
        }
        assertEquals(HttpStatusCode.Accepted, initResp.status)
        val ack = initResp.body<CooperPayApiResponse<CollectionAckResponse>>().data!!
        assertEquals(CollectionStatus.AWAITING_CARD_CHECKOUT, ack.transactionStatus)
        assertNotNull(ack.paymentUrl)
        assertTrue(ack.paymentUrl!!.contains("/complete-payment/${ack.internalReference}"))

        // 2. Hosted checkout HTML page renders cleanly
        val htmlPage = client.get("/complete-payment/${ack.internalReference}")
        assertEquals(HttpStatusCode.OK, htmlPage.status)
        assertTrue(htmlPage.bodyAsText().contains("Cooper Pay Card Checkout"))

        // 3. Approve hosted card checkout -> COMPLETED + signed redirect_url + 10% Card rolling reserve
        val completeResp = client.post("/complete-payment/${ack.internalReference}") {
            contentType(ContentType.Application.Json)
            setBody(HostedCardCheckoutSubmitRequest(action = "APPROVE"))
        }
        assertEquals(HttpStatusCode.OK, completeResp.status)
        val outcome = completeResp.body<CooperPayApiResponse<HostedCardCheckoutApiResponse>>().data!!
        assertEquals(CollectionStatus.COMPLETED, outcome.collection.transactionStatus)
        assertNotNull(outcome.collection.zraFiscalReceipt)

        val signedUrl = outcome.signedRedirectUrl!!
        val queryMap = URI(signedUrl).rawQuery.split("&").associate { pair ->
            val parts = pair.split("=", limit = 2)
            parts[0] to URLDecoder.decode(parts[1], StandardCharsets.UTF_8.name())
        }
        assertEquals("CARD-ORD-100", queryMap["merchant_reference"])
        assertEquals(ack.internalReference, queryMap["internal_reference"])
        assertEquals("COMPLETED", queryMap["transaction_status"])

        val redirectCanonical = CooperPayWebhookSigner.buildRedirectCanonicalString(
            merchantReference = queryMap["merchant_reference"]!!,
            internalReference = queryMap["internal_reference"]!!,
            transactionStatus = queryMap["transaction_status"]!!,
        )
        assertTrue(CooperPayWebhookSigner.verifySignature(redirectCanonical, sigKey, queryMap["hmac_signature"]!!))
        assertTrue(CooperPayWebhookSigner.verifyRsaSignature(redirectCanonical, rsaPublicKeyPem, queryMap["rsa_signature"]!!))

        // Verify USD wallet got 90% available (+90 -> 1290) and 10% rolling reserve (+10 -> 130)
        val usdWallet = client.get("/data/wallet-balances?currency=USD&wallet_type=MERCHANT_COLLECTION") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }.body<CooperPayApiResponse<WalletBalancesResponse>>().data!!.merchantWallets.single()
        assertEquals(1_290.0, usdWallet.availableBalance)
        assertEquals(130.0, usdWallet.reserveBalance)
    }

    @Test
    fun collectForPaymentPreValidatesPrnAndFiresServicePaymentCallbacks() = testApplication {
        application { cooperPayModule(seededConfig()) }
        val client = createJsonClient()

        // 1. Pre-check expired PRN via GET /data/prn/{prn}
        val expiredLookup = client.get("/data/prn/EXP202600999") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
        }.body<CooperPayApiResponse<PrnLookupResponse>>().data!!
        assertFalse(expiredLookup.eligible)
        assertEquals(PrnValidationStatus.EXPIRED, expiredLookup.status)

        // 2. Collect-for-payment with expired PRN -> immediate FAILED + `payment.failed` callback (no funds pulled)
        val badPrnResp = client.post("/v1/collections/collect-for-payment") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                CollectForPaymentRequest(
                    prn = "EXP202600999",
                    transactionMethod = "MOBILE_MONEY",
                    currency = "ZMW",
                    amount = 250.0,
                    providerCode = "airtel_money_zm",
                    msisdn = "260971000001",
                    customerName = "MULENGA BANDA",
                ),
            )
        }
        assertEquals(HttpStatusCode.Accepted, badPrnResp.status)
        val badAck = badPrnResp.body<CooperPayApiResponse<CollectionAckResponse>>().data!!
        assertEquals(CollectionStatus.FAILED, badAck.transactionStatus)
        assertEquals(PrnValidationStatus.EXPIRED, badAck.prnStatus)

        val badLogs = client.get("/collections/callbacks?internal_reference=${badAck.internalReference}") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }.body<CooperPayApiResponse<List<CallbackDispatchLogDto>>>().data!!
        assertEquals(1, badLogs.size)
        assertEquals("payment.failed", badLogs.single().event)
        assertTrue(badLogs.single().targetUrl.contains("service-payments"))

        // 3. Collect-for-payment with VALID PRN -> collects funds + settles PRN + fires `transaction.completed` & `payment.completed`
        val validPrn = "2250000001301"
        val goodPrnResp = client.post("/v1/collections/collect-for-payment") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                CollectForPaymentRequest(
                    prn = validPrn,
                    transactionMethod = "MOBILE_MONEY",
                    currency = "ZMW",
                    amount = 250.0,
                    providerCode = "airtel_money_zm",
                    msisdn = "260971000001",
                    customerName = "MULENGA BANDA",
                    requireConfirmation = false,
                ),
            )
        }
        assertEquals(HttpStatusCode.Accepted, goodPrnResp.status)
        val goodAck = goodPrnResp.body<CooperPayApiResponse<CollectionAckResponse>>().data!!
        assertEquals(CollectionStatus.COMPLETED, goodAck.transactionStatus)

        val goodLogs = client.get("/collections/callbacks?internal_reference=${goodAck.internalReference}") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }.body<CooperPayApiResponse<List<CallbackDispatchLogDto>>>().data!!
        val servicePaymentLog = goodLogs.first { it.event == "payment.completed" }
        val spEnvelope = CooperPayJson.decodeFromString(CooperPayCallbackEnvelope.serializer(), servicePaymentLog.payloadJson)
        assertEquals("SERVICE_PAYMENT", spEnvelope.payload.transactionType)
        assertEquals(validPrn, spEnvelope.payload.accountNumber)
        assertEquals("COMPLETED", spEnvelope.payload.transactionStatus)

        // 4. Attempting to pay the SAME PRN again -> pre-validation catches ALREADY_PAID!
        val dupPrnResp = client.post("/v1/collections/collect-for-payment") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                CollectForPaymentRequest(
                    prn = validPrn,
                    transactionMethod = "MOBILE_MONEY",
                    currency = "ZMW",
                    amount = 250.0,
                    providerCode = "airtel_money_zm",
                    msisdn = "260971000001",
                ),
            )
        }.body<CooperPayApiResponse<CollectionAckResponse>>().data!!
        assertEquals(CollectionStatus.FAILED, dupPrnResp.transactionStatus)
        assertEquals(PrnValidationStatus.ALREADY_PAID, dupPrnResp.prnStatus)
    }
}
