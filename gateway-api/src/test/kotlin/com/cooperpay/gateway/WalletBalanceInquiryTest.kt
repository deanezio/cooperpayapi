package com.cooperpay.gateway

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.shared.CaptureMethod
import com.cooperpay.shared.CapturePaymentIntentRequest
import com.cooperpay.shared.ConfirmPaymentIntentRequest
import com.cooperpay.shared.CooperPayApiResponse
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.CreatePaymentIntentRequest
import com.cooperpay.shared.CreateRefundRequest
import com.cooperpay.shared.EnvironmentMode
import com.cooperpay.shared.MerchantWalletType
import com.cooperpay.shared.MobileMoneyProvider
import com.cooperpay.shared.PaymentIntentDto
import com.cooperpay.shared.PaymentMethodType
import com.cooperpay.shared.SandboxTestCatalog
import com.cooperpay.shared.TokenizeCardRequest
import com.cooperpay.shared.TokenizeMobileMoneyRequest
import com.cooperpay.shared.TokenizePaymentMethodRequest
import com.cooperpay.shared.WalletBalancesResponse
import com.cooperpay.shared.WalletTransferRequest
import com.cooperpay.shared.WalletTransferResponse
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
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WalletBalanceInquiryTest {

    private val pk = CooperPayConstants.SANDBOX_DEMO_PUBLIC_KEY
    private val sk = CooperPayConstants.SANDBOX_DEMO_SECRET_KEY

    private fun ApplicationTestBuilder.createJsonClient(): HttpClient = createClient {
        install(ContentNegotiation) {
            json(CooperPayJson)
        }
    }

    private fun seededConfig(): GatewayConfig = GatewayConfig.forInMemoryTest(
        dbName = "cooper_pay_wallets_${UUID.randomUUID().toString().replace("-", "")}",
        environment = EnvironmentMode.SANDBOX,
        seedSandboxDemoMerchant = true,
    )

    @Test
    fun balanceInquiryEnforcesAuthFiltersByCurrencyAndReturnsExactSchema() = testApplication {
        application { cooperPayModule(seededConfig()) }
        val client = createJsonClient()

        // 1. Missing secret-key -> 401 Unauthorized
        val unauthResp = client.get("/data/wallet-balances") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
        }
        assertEquals(HttpStatusCode.Unauthorized, unauthResp.status)

        // 2. All currencies without filter -> returns 6 wallets (3 wallet types x 2 currencies: ZMW & USD)
        val allResp = client.get("/data/wallet-balances") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }
        assertEquals(HttpStatusCode.OK, allResp.status)
        val rawJson = allResp.bodyAsText()
        // Verify exact snake_case field names matching Balance Inquiry spec
        assertTrue(rawJson.contains("\"merchant_wallets\""))
        assertTrue(rawJson.contains("\"available_balance\""))
        assertTrue(rawJson.contains("\"actual_balance\""))
        assertTrue(rawJson.contains("\"uncleared_balance\""))
        assertTrue(rawJson.contains("\"reserve_balance\""))
        assertTrue(rawJson.contains("\"wallet_type\""))

        val allWallets = CooperPayJson.decodeFromString(
            CooperPayApiResponse.serializer(WalletBalancesResponse.serializer()),
            rawJson,
        ).data!!.merchantWallets
        assertEquals(6, allWallets.size)
        assertEquals(setOf("ZMW", "USD"), allWallets.map { it.currency }.toSet())

        // 3. Filter by currency=ZMW -> returns all 3 ZMW wallets with actual = available + uncleared + reserve
        val zmwResp = client.get("/data/wallet-balances?currency=zmw") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }
        assertEquals(HttpStatusCode.OK, zmwResp.status)
        val zmwWallets = zmwResp.body<CooperPayApiResponse<WalletBalancesResponse>>().data!!.merchantWallets
        assertEquals(3, zmwWallets.size)
        assertEquals(
            listOf(
                MerchantWalletType.MERCHANT_COLLECTION,
                MerchantWalletType.MERCHANT_PAYOUT,
                MerchantWalletType.SERVICE_PAYMENTS,
            ),
            zmwWallets.map { it.walletType },
        )
        val zmwCollection = zmwWallets.first()
        assertEquals(40_000.0, zmwCollection.availableBalance)
        assertEquals(5_000.0, zmwCollection.unclearedBalance)
        assertEquals(2_500.0, zmwCollection.reserveBalance)
        assertEquals(47_500.0, zmwCollection.actualBalance)

        // 4. Versioned /api/data/wallet-balances also works with x-api-version: 1
        val versionedResp = client.get("/api/data/wallet-balances?currency=USD") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }
        assertEquals(HttpStatusCode.OK, versionedResp.status)
        val usdWallets = versionedResp.body<CooperPayApiResponse<WalletBalancesResponse>>().data!!.merchantWallets
        assertEquals(3, usdWallets.size)
        assertTrue(usdWallets.all { it.currency == "USD" })

        // 5. Unsupported currency -> 422 Unprocessable Entity
        val badCurrResp = client.get("/data/wallet-balances?currency=UGX") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, badCurrResp.status)
        assertEquals(
            CooperPayErrorCode.UNSUPPORTED_CURRENCY.name,
            badCurrResp.body<CooperPayApiResponse<Unit>>().code,
        )

        // 6. Invalid wallet_type -> 422 Unprocessable Entity
        val badTypeResp = client.get("/data/wallet-balances?wallet_type=UNKNOWN_WALLET") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, badTypeResp.status)
        assertEquals(
            CooperPayErrorCode.INVALID_WALLET_TYPE.name,
            badTypeResp.body<CooperPayApiResponse<Unit>>().code,
        )
    }

    @Test
    fun paymentsRollingReservesAuthHoldsRefundsAndWalletTransfersUpdateBalancesLive() = testApplication {
        application { cooperPayModule(seededConfig()) }
        val client = createJsonClient()

        // Starting ZMW MERCHANT_COLLECTION: available=40000, uncleared=5000, reserve=2500, actual=47500
        // 1. Mobile Money ZMW 1,000.00 (100_000 minor) -> 100% into available_balance
        val momoIntent = client.post("/api/payments/intents") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(CreatePaymentIntentRequest(amountMinor = 100_000L, currency = "ZMW", captureMethod = CaptureMethod.AUTOMATIC))
        }.body<CooperPayApiResponse<PaymentIntentDto>>().data!!

        client.post("/api/payments/intents/${momoIntent.id}/confirm") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                ConfirmPaymentIntentRequest(
                    clientSecret = momoIntent.clientSecret,
                    paymentMethod = TokenizePaymentMethodRequest(
                        type = PaymentMethodType.MOBILE_MONEY,
                        mobileMoney = TokenizeMobileMoneyRequest(MobileMoneyProvider.AIRTEL_MONEY_ZM, "0971111111"),
                    ),
                ),
            )
        }

        // 2. Manual Card Auth Hold ZMW 2,000.00 (200_000 minor) -> adds 2000.0 to uncleared_balance
        val cardIntent = client.post("/api/payments/intents") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(CreatePaymentIntentRequest(amountMinor = 200_000L, currency = "ZMW", captureMethod = CaptureMethod.MANUAL))
        }.body<CooperPayApiResponse<PaymentIntentDto>>().data!!

        client.post("/api/payments/intents/${cardIntent.id}/confirm") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                ConfirmPaymentIntentRequest(
                    clientSecret = cardIntent.clientSecret,
                    paymentMethod = TokenizePaymentMethodRequest(
                        type = PaymentMethodType.CARD,
                        card = TokenizeCardRequest(SandboxTestCatalog.CARD_VISA_SUCCESS, 12, 2030, "424"),
                    ),
                ),
            )
        }

        val afterAuth = fetchCollectionWallet(client, "ZMW")
        assertEquals(41_000.0, afterAuth.availableBalance) // 40000 + 1000 MoMo
        assertEquals(7_000.0, afterAuth.unclearedBalance)  // 5000 + 2000 Card auth hold

        // 3. Capture Card Hold ZMW 2,000.00 -> clears 2000 uncleared, credits 1800 available + 200 (10%) reserve_balance
        client.post("/api/payments/intents/${cardIntent.id}/capture") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(CapturePaymentIntentRequest())
        }

        val afterCapture = fetchCollectionWallet(client, "ZMW")
        assertEquals(42_800.0, afterCapture.availableBalance) // 41000 + 1800
        assertEquals(5_000.0, afterCapture.unclearedBalance)  // 7000 - 2000
        assertEquals(2_700.0, afterCapture.reserveBalance)    // 2500 + 200 (10% card rolling reserve)
        assertEquals(50_500.0, afterCapture.actualBalance)

        // 4. Refund ZMW 300.00 (30_000 minor) -> debits available_balance by 300.0
        client.post("/api/payments/refunds") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(CreateRefundRequest(paymentIntentId = momoIntent.id, amountMinor = 30_000L))
        }
        val afterRefund = fetchCollectionWallet(client, "ZMW")
        assertEquals(42_500.0, afterRefund.availableBalance)

        // 5. Provision MERCHANT_PAYOUT with ZMW 5,000.00 (500_000 minor) from MERCHANT_COLLECTION
        val transferResp = client.post("/data/wallet-transfers") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(
                WalletTransferRequest(
                    currency = "ZMW",
                    sourceWalletType = MerchantWalletType.MERCHANT_COLLECTION,
                    destinationWalletType = MerchantWalletType.MERCHANT_PAYOUT,
                    amountMinor = 500_000L,
                    reference = "Provision weekly disbursements",
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, transferResp.status)
        val transfer = transferResp.body<CooperPayApiResponse<WalletTransferResponse>>().data!!
        assertEquals(37_500.0, transfer.sourceWallet.availableBalance)
        assertEquals(20_000.0, transfer.destinationWallet.availableBalance) // 15000 + 5000

        // 6. Over-transferring more than available_balance -> 422 INSUFFICIENT_WALLET_BALANCE
        val overTransfer = client.post("/data/wallet-transfers") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(
                WalletTransferRequest(
                    currency = "ZMW",
                    sourceWalletType = MerchantWalletType.MERCHANT_PAYOUT,
                    destinationWalletType = MerchantWalletType.SERVICE_PAYMENTS,
                    amountMinor = 999_000_00L,
                ),
            )
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, overTransfer.status)
        assertEquals(
            CooperPayErrorCode.INSUFFICIENT_WALLET_BALANCE.name,
            overTransfer.body<CooperPayApiResponse<Unit>>().code,
        )
    }

    private suspend fun fetchCollectionWallet(client: HttpClient, currency: String) =
        client.get("/data/wallet-balances?currency=$currency&wallet_type=MERCHANT_COLLECTION") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }.body<CooperPayApiResponse<WalletBalancesResponse>>().data!!.merchantWallets.single()
}
