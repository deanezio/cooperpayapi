package com.cooperpay.gateway

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.shared.BusinessType
import com.cooperpay.shared.ComplianceReviewRequest
import com.cooperpay.shared.ComplianceReviewResponse
import com.cooperpay.shared.CooperPayApiResponse
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.EnvironmentMode
import com.cooperpay.shared.MerchantOnboardingProfileDto
import com.cooperpay.shared.MerchantRegistrationRequest
import com.cooperpay.shared.OnboardingStatus
import com.cooperpay.shared.PaymentProvidersResponse
import com.cooperpay.shared.TransactionMethod
import com.cooperpay.shared.TransactionType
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

class PaymentProvidersTest {

    private val pk = CooperPayConstants.SANDBOX_DEMO_PUBLIC_KEY

    private fun ApplicationTestBuilder.createJsonClient(): HttpClient = createClient {
        install(ContentNegotiation) {
            json(CooperPayJson)
        }
    }

    private fun seededConfig(): GatewayConfig = GatewayConfig.forInMemoryTest(
        dbName = "cooper_pay_providers_${UUID.randomUUID().toString().replace("-", "")}",
        environment = EnvironmentMode.SANDBOX,
        adminApiKey = "providers-admin-key",
        seedSandboxDemoMerchant = true,
    )

    @Test
    fun returnsZambiaPaymentProvidersByCurrencyAndTransactionTypeWithExactSchema() = testApplication {
        application { cooperPayModule(seededConfig()) }
        val client = createJsonClient()

        // 1. Missing public-key -> 401 Unauthorized
        val unauth = client.get("/data/payment-providers?currency=ZMW&transaction_type=COLLECTION")
        assertEquals(HttpStatusCode.Unauthorized, unauth.status)

        // 2. Missing currency -> 400 Bad Request with "currency should not be empty"
        val missingCurrency = client.get("/data/payment-providers?transaction_type=COLLECTION") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
        }
        assertEquals(HttpStatusCode.BadRequest, missingCurrency.status)
        val missingCurrBody = missingCurrency.body<CooperPayApiResponse<Unit>>()
        assertEquals("currency should not be empty", missingCurrBody.message)

        // 3. Missing transaction_type -> 400 Bad Request
        val missingType = client.get("/data/payment-providers?currency=ZMW") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
        }
        assertEquals(HttpStatusCode.BadRequest, missingType.status)
        assertEquals("transaction_type should not be empty", missingType.body<CooperPayApiResponse<Unit>>().message)

        // 4. ZMW + COLLECTION (with ONLY public-key!) -> returns 5 providers (3 MoMo + 2 Cards)
        val zmwResp = client.get("/data/payment-providers?currency=ZMW&transaction_type=COLLECTION") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
        }
        assertEquals(HttpStatusCode.OK, zmwResp.status)
        val rawJson = zmwResp.bodyAsText()
        assertTrue(rawJson.contains("\"payment_providers\""))
        assertTrue(rawJson.contains("\"provider_name\""))
        assertTrue(rawJson.contains("\"provider_code\""))
        assertTrue(rawJson.contains("\"transaction_method\""))
        assertTrue(rawJson.contains("\"transaction_method_name\""))
        assertTrue(rawJson.contains("\"transaction_type\""))
        assertTrue(rawJson.contains("\"transaction_currency\""))
        assertTrue(rawJson.contains("\"min_amount\""))
        assertTrue(rawJson.contains("\"max_amount\""))
        assertTrue(rawJson.contains("\"max_daily_amount\""))
        assertTrue(rawJson.contains("\"is_active\""))
        assertTrue(rawJson.contains("\"option_prefixes\""))

        val zmwProviders = CooperPayJson.decodeFromString(
            CooperPayApiResponse.serializer(PaymentProvidersResponse.serializer()),
            rawJson,
        ).data!!.paymentProviders

        assertEquals(5, zmwProviders.size)
        val mtn = zmwProviders.first { it.providerCode == "mtn_momo_zm" }
        assertEquals("MTN Mobile Money Zambia", mtn.providerName)
        assertEquals(TransactionMethod.MOBILE_MONEY, mtn.transactionMethod)
        assertEquals("Mobile Money", mtn.transactionMethodName)
        assertEquals("Collection", mtn.transactionType)
        assertEquals("ZMW", mtn.transactionCurrency)
        assertEquals(listOf("96", "76"), mtn.optionPrefixes)
        assertTrue(mtn.isActive)

        // 5. USD + COLLECTION via /api/data/payment-providers -> returns Visa & Mastercard only
        val usdResp = client.get("/api/data/payment-providers?currency=USD&transaction_type=COLLECTION") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
        }
        assertEquals(HttpStatusCode.OK, usdResp.status)
        val usdProviders = usdResp.body<CooperPayApiResponse<PaymentProvidersResponse>>().data!!.paymentProviders
        assertEquals(2, usdProviders.size)
        assertEquals(setOf("visa_card", "mastercard"), usdProviders.map { it.providerCode }.toSet())

        // 6. Unsupported currency (UGX) -> 422 Unprocessable Entity
        val unsupportedResp = client.get("/data/payment-providers?currency=UGX&transaction_type=COLLECTION") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, unsupportedResp.status)
        assertEquals(
            CooperPayErrorCode.UNSUPPORTED_CURRENCY.name,
            unsupportedResp.body<CooperPayApiResponse<Unit>>().code,
        )
    }

    @Test
    fun respectsPerMerchantAccountEnabledTransactionMethods() = testApplication {
        val config = seededConfig()
        application { cooperPayModule(config) }
        val client = createJsonClient()

        // Register a merchant with MOBILE_MONEY only (no BANK_CARD)
        val regResp = client.post("/api/merchants/register") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(
                MerchantRegistrationRequest(
                    businessName = "Lusaka MoMo Store Ltd",
                    businessType = BusinessType.LIMITED_COMPANY,
                    zraTpin = "1008887776",
                    contactFullName = "Bwalya Phiri",
                    contactEmail = "ops@lusakamomo.co.zm",
                    contactPhone = "0972223344",
                    physicalAddress = "Plot 44 Independence Ave, Lusaka",
                    province = "Lusaka",
                    district = "Lusaka",
                    requestedTransactionMethods = listOf(TransactionMethod.MOBILE_MONEY),
                    requestedTransactionTypes = listOf(TransactionType.COLLECTION),
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, regResp.status)
        val merchant = regResp.body<CooperPayApiResponse<MerchantOnboardingProfileDto>>().data!!

        val reviewResp = client.post("/api/compliance/merchants/${merchant.id}/review") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.ADMIN_API_KEY_HEADER, config.adminApiKey)
            contentType(ContentType.Application.Json)
            setBody(
                ComplianceReviewRequest(
                    reviewerName = "Compliance Officer",
                    decision = OnboardingStatus.SANDBOX_APPROVED,
                    autoProvisionCredentials = true,
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, reviewResp.status)
        val momoOnlyPk = reviewResp.body<CooperPayApiResponse<ComplianceReviewResponse>>()
            .data!!.provisionedCredentials.first().publicKey

        // Account should only see the 3 Zambian Mobile Money providers (no Visa/Mastercard)
        val providersResp = client.get("/data/payment-providers?currency=ZMW&transaction_type=COLLECTION") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, momoOnlyPk)
        }
        assertEquals(HttpStatusCode.OK, providersResp.status)
        val providers = providersResp.body<CooperPayApiResponse<PaymentProvidersResponse>>().data!!.paymentProviders
        assertEquals(3, providers.size)
        assertTrue(providers.all { it.transactionMethod == TransactionMethod.MOBILE_MONEY })
    }
}
