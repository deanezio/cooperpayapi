package com.cooperpay.gateway

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.shared.BusinessType
import com.cooperpay.shared.ComplianceReviewRequest
import com.cooperpay.shared.ComplianceReviewResponse
import com.cooperpay.shared.CooperPayApiResponse
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CreateMerchantAccountRequest
import com.cooperpay.shared.MerchantAccountCapabilitiesDto
import com.cooperpay.shared.MerchantAccountDto
import com.cooperpay.shared.MerchantChannelType
import com.cooperpay.shared.MerchantOnboardingProfileDto
import com.cooperpay.shared.MerchantRegistrationRequest
import com.cooperpay.shared.OnboardingStatus
import com.cooperpay.shared.PaymentChannel
import com.cooperpay.shared.SupportedCountryDto
import com.cooperpay.shared.TransactionMethod
import com.cooperpay.shared.TransactionType
import com.cooperpay.shared.UpdateMerchantAccountRequest
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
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
import kotlin.test.assertTrue

class SupportedCountriesApiTest {

    private fun ApplicationTestBuilder.createJsonClient(): HttpClient = createClient {
        install(ContentNegotiation) {
            json(CooperPayJson)
        }
    }

    private fun testConfig(): GatewayConfig = GatewayConfig.forInMemoryTest(
        dbName = "cooper_pay_countries_${UUID.randomUUID().toString().replace("-", "")}",
        adminApiKey = "cooper-pay-countries-admin",
    )

    @Test
    fun listsZambiaDetailsAndEnforcesPerAccountMethodAndCurrencyEnablement() = testApplication {
        val config = testConfig()
        application { cooperPayModule(config) }
        val client = createJsonClient()

        // 1. GET /api/countries returns ZM (Zambia) with Mobile_Money & Bank_Card
        val listResp = client.get("/api/countries") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.OK, listResp.status)
        val countries = listResp.body<CooperPayApiResponse<List<SupportedCountryDto>>>().data!!
        assertEquals(1, countries.size)
        assertEquals("ZM", countries.first().code)
        assertEquals("Zambia", countries.first().name)
        assertEquals(listOf("Mobile_Money", "Bank_Card"), countries.first().transactionMethods.map { it.displayName })

        // 2. GET /api/countries/ZM succeeds, unsupported country returns 404
        val zmResp = client.get("/api/countries/zm") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.OK, zmResp.status)
        assertEquals("ZMW", zmResp.body<CooperPayApiResponse<SupportedCountryDto>>().data?.officialCurrency)

        val unknownCountryResp = client.get("/api/countries/UG") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.NotFound, unknownCountryResp.status)

        // 3. Registering merchant with unsupported country returns 422
        val badCountryReg = client.post("/api/merchants/register") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(
                MerchantRegistrationRequest(
                    businessName = "Unsupported Country Co",
                    businessType = BusinessType.LIMITED_COMPANY,
                    zraTpin = "1004443332",
                    contactFullName = "Chanda",
                    contactEmail = "test@acmecommerce.co.zm",
                    contactPhone = "0971234567",
                    physicalAddress = "Lusaka",
                    province = "Lusaka",
                    district = "Lusaka",
                    countryCode = "UG",
                ),
            )
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, badCountryReg.status)

        // 4. Register valid ZM merchant with Mobile_Money ONLY on default account
        val regResp = client.post("/api/merchants/register") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(
                MerchantRegistrationRequest(
                    businessName = "Zambezi Retail Limited",
                    tradingName = "Zambezi Retail",
                    businessType = BusinessType.LIMITED_COMPANY,
                    zraTpin = "1007778889",
                    contactFullName = "Mwansa Banda",
                    contactEmail = "payments@zambeziretail.co.zm",
                    contactPhone = "0975554433",
                    physicalAddress = "Plot 7 Cairo Road, Lusaka",
                    province = "Lusaka",
                    district = "Lusaka",
                    countryCode = "ZM",
                    defaultAccountName = "Zambezi Mobile Money Only",
                    defaultChannelType = MerchantChannelType.MOBILE_APP,
                    requestedPaymentChannels = listOf(
                        PaymentChannel.MTN_MOMO_ZM,
                        PaymentChannel.AIRTEL_MONEY_ZM,
                        PaymentChannel.ZAMTEL_KWACHA,
                    ),
                    requestedTransactionMethods = listOf(TransactionMethod.MOBILE_MONEY),
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, regResp.status)
        val merchant = regResp.body<CooperPayApiResponse<MerchantOnboardingProfileDto>>().data!!
        val momoAccount = merchant.accounts.first()
        assertEquals(listOf(TransactionMethod.MOBILE_MONEY), momoAccount.enabledTransactionMethods)

        // 5. Creating a MOBILE_MONEY-only account with USD only is rejected (422)
        val invalidMomoUsd = client.post("/api/merchants/${merchant.id}/accounts") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(
                CreateMerchantAccountRequest(
                    accountName = "Invalid MoMo USD",
                    channelType = MerchantChannelType.MOBILE_APP,
                    countryCode = "ZM",
                    settlementCurrency = "USD",
                    enabledTransactionMethods = listOf(TransactionMethod.MOBILE_MONEY),
                    enabledCurrencies = listOf("USD"),
                ),
            )
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, invalidMomoUsd.status)

        // 6. Approve Sandbox and query GET /api/auth/capabilities with public-key
        val approveResp = client.post("/api/compliance/merchants/${merchant.id}/review") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.ADMIN_API_KEY_HEADER, config.adminApiKey)
            contentType(ContentType.Application.Json)
            setBody(
                ComplianceReviewRequest(
                    reviewerName = "Compliance Officer",
                    decision = OnboardingStatus.SANDBOX_APPROVED,
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, approveResp.status)
        val publicKey = approveResp.body<CooperPayApiResponse<ComplianceReviewResponse>>()
            .data!!.provisionedCredentials.single().publicKey

        val capResp1 = client.get("/api/auth/capabilities") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, publicKey)
        }
        assertEquals(HttpStatusCode.OK, capResp1.status)
        val caps1 = capResp1.body<CooperPayApiResponse<MerchantAccountCapabilitiesDto>>().data!!
        assertEquals("ZM", caps1.countryCode)
        assertEquals(listOf(TransactionMethod.MOBILE_MONEY), caps1.enabledTransactionMethods)
        assertEquals(
            setOf(PaymentChannel.MTN_MOMO_ZM, PaymentChannel.AIRTEL_MONEY_ZM, PaymentChannel.ZAMTEL_KWACHA),
            caps1.enabledProviders.map { it.channel }.toSet(),
        )

        // 7. Enable BANK_CARD + USD + DISBURSEMENT via PATCH -> GET /api/auth/capabilities reflects Visa & Mastercard too
        val patchResp = client.patch("/api/merchants/${merchant.id}/accounts/${momoAccount.id}") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(
                UpdateMerchantAccountRequest(
                    enabledTransactionMethods = listOf(TransactionMethod.MOBILE_MONEY, TransactionMethod.BANK_CARD),
                    enabledTransactionTypes = listOf(TransactionType.COLLECTION, TransactionType.DISBURSEMENT, TransactionType.REFUND),
                    enabledCurrencies = listOf("ZMW", "USD"),
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, patchResp.status)
        assertEquals(2, patchResp.body<CooperPayApiResponse<MerchantAccountDto>>().data!!.enabledTransactionMethods.size)

        val capResp2 = client.get("/api/auth/capabilities") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, publicKey)
        }
        val caps2 = capResp2.body<CooperPayApiResponse<MerchantAccountCapabilitiesDto>>().data!!
        assertTrue(caps2.enabledProviders.any { it.channel == PaymentChannel.VISA_CARD })
        assertTrue(caps2.enabledProviders.any { it.channel == PaymentChannel.MASTERCARD })
        assertEquals(listOf("ZMW", "USD"), caps2.enabledCurrencies)
    }
}
