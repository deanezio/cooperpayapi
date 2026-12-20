package com.cooperpay.gateway

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.shared.AccountCredentialsResponse
import com.cooperpay.shared.AuthLevel
import com.cooperpay.shared.AuthVerificationResponse
import com.cooperpay.shared.BusinessType
import com.cooperpay.shared.ComplianceReviewRequest
import com.cooperpay.shared.ComplianceReviewResponse
import com.cooperpay.shared.CooperPayApiResponse
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.CooperPayWebhookSigner
import com.cooperpay.shared.CredentialStatus
import com.cooperpay.shared.EnvironmentMode
import com.cooperpay.shared.GenerateNewKeysRequest
import com.cooperpay.shared.GenerateSecretKeyRequest
import com.cooperpay.shared.MerchantAccountDto
import com.cooperpay.shared.MerchantChannelType
import com.cooperpay.shared.MerchantOnboardingProfileDto
import com.cooperpay.shared.MerchantRegistrationRequest
import com.cooperpay.shared.MerchantSummaryDto
import com.cooperpay.shared.OnboardingStatus
import com.cooperpay.shared.RegeneratedKeySetResponse
import com.cooperpay.shared.RegeneratedSecretKeyResponse
import com.cooperpay.shared.UpdateMerchantAccountRequest
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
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
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MerchantCredentialsTest {

    private fun ApplicationTestBuilder.createJsonClient(): HttpClient = createClient {
        install(ContentNegotiation) {
            json(CooperPayJson)
        }
    }

    private fun testConfig(): GatewayConfig = GatewayConfig.forInMemoryTest(
        dbName = "cooper_pay_creds_${UUID.randomUUID().toString().replace("-", "")}",
        adminApiKey = "cooper-pay-cred-admin",
    )

    @Test
    fun supportsSigningKeyZeroAdminSecretExposureAndBothRegenerationScenarios() = testApplication {
        val config = testConfig()
        application { cooperPayModule(config) }
        val client = createJsonClient()

        // 1. Register merchant
        val regResp = client.post("/api/merchants/register") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(
                MerchantRegistrationRequest(
                    businessName = "Lusaka Retail Solutions Ltd",
                    tradingName = "Lusaka Retail",
                    businessType = BusinessType.LIMITED_COMPANY,
                    zraTpin = "1005556667",
                    contactFullName = "Mwila Phiri",
                    contactEmail = "security@lusakaretail.co.zm",
                    contactPhone = "0961234567",
                    physicalAddress = "Plot 12 Independence Ave, Lusaka",
                    province = "Lusaka",
                    district = "Lusaka",
                    callbackUrl = "https://api.lusakaretail.co.zm/callbacks/cooper-pay",
                    defaultAccountName = "Lusaka Retail Website",
                    defaultChannelType = MerchantChannelType.WEBSITE,
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, regResp.status)
        val merchant = regResp.body<CooperPayApiResponse<MerchantOnboardingProfileDto>>().data!!
        val account = merchant.accounts.first()

        // 2. Admin approves for SANDBOX_APPROVED -> all 3 keys created, publicKey & signingKey returned, secretKey NEVER exposed to admin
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
        val approved = approveResp.body<CooperPayApiResponse<ComplianceReviewResponse>>().data!!
        val initialCred = approved.provisionedCredentials.single()
        assertTrue(initialCred.publicKey.startsWith("cp_sbx_pk_"))
        assertTrue(initialCred.signingKey.startsWith("cp_sbx_sig_"))
        assertNull(initialCred.secretKey, "Cooper Pay admins must never see plaintext secretKey")

        // 3. Dashboard GET account credentials shows publicKey & signingKey in plain text, never leaks secretKey
        val listCredsResp = client.get("/api/merchants/${merchant.merchantCode}/accounts/${account.accountCode}/credentials") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.OK, listCredsResp.status)
        val rawCredsJson = listCredsResp.bodyAsText()
        assertFalse(rawCredsJson.contains("cp_sbx_sk_"))
        assertFalse(rawCredsJson.contains("pbkdf2_sha256"))
        val credsView = CooperPayJson.decodeFromString<CooperPayApiResponse<AccountCredentialsResponse>>(rawCredsJson).data!!
        assertEquals(1, credsView.credentials.size)
        assertEquals(initialCred.publicKey, credsView.credentials.first().publicKey)
        assertEquals(initialCred.signingKey, credsView.credentials.first().signingKey)

        // Requesting PRODUCTION secret key while only SANDBOX_APPROVED fails with 403
        val blockedProdGen = client.post("/api/merchants/${merchant.id}/accounts/${account.id}/credentials/generate-secret-key") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(GenerateSecretKeyRequest(environment = EnvironmentMode.PRODUCTION))
        }
        assertEquals(HttpStatusCode.Forbidden, blockedProdGen.status)
        assertEquals(
            CooperPayErrorCode.PRODUCTION_APPROVAL_REQUIRED.name,
            blockedProdGen.body<CooperPayApiResponse<Unit>>().code,
        )

        // 4. Scenario 1: Generate Secret Key -> keeps publicKey & signingKey identical, exposes plaintext secretKey once
        val genSecretResp = client.post("/api/merchants/${merchant.id}/accounts/${account.id}/credentials/generate-secret-key") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(GenerateSecretKeyRequest(environment = EnvironmentMode.SANDBOX))
        }
        assertEquals(HttpStatusCode.Created, genSecretResp.status)
        val secretResult = genSecretResp.body<CooperPayApiResponse<RegeneratedSecretKeyResponse>>().data!!
        assertEquals(initialCred.publicKey, secretResult.publicKey)
        assertEquals(initialCred.signingKey, secretResult.signingKey)
        assertTrue(secretResult.secretKey.startsWith("cp_sbx_sk_"))

        // Verify newly generated secret key authenticates via /api/auth/verify/secret
        val verifyResp = client.get("/api/auth/verify/secret") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, secretResult.publicKey)
            header(CooperPayConstants.SECRET_KEY_HEADER, secretResult.secretKey)
        }
        assertEquals(HttpStatusCode.OK, verifyResp.status)
        assertEquals(
            AuthLevel.PUBLIC_AND_SECRET_KEY,
            verifyResp.body<CooperPayApiResponse<AuthVerificationResponse>>().data?.authLevel,
        )

        // 5. Scenario 2 (Dashboard): Generate New Keys -> replaces publicKey, signingKey, AND secretKey and revokes old set
        val genAllResp = client.post("/api/merchants/${merchant.id}/accounts/${account.id}/credentials/generate-new-keys") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(GenerateNewKeysRequest(environment = EnvironmentMode.SANDBOX, label = "Post-agency rotation"))
        }
        assertEquals(HttpStatusCode.Created, genAllResp.status)
        val freshSet = genAllResp.body<CooperPayApiResponse<RegeneratedKeySetResponse>>().data!!
        assertEquals(initialCred.publicKey, freshSet.revokedPublicKey)
        assertNotEquals(initialCred.publicKey, freshSet.publicKey)
        assertNotEquals(initialCred.signingKey, freshSet.signingKey)
        assertNotEquals(secretResult.secretKey, freshSet.secretKey)
        assertTrue(freshSet.signingKey.startsWith("cp_sbx_sig_"))

        // Old public-key is immediately revoked (401 CREDENTIAL_REVOKED)
        val oldKeyResp = client.get("/api/auth/verify") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, initialCred.publicKey)
        }
        assertEquals(HttpStatusCode.Unauthorized, oldKeyResp.status)
        assertEquals(
            CooperPayErrorCode.CREDENTIAL_REVOKED.name,
            oldKeyResp.body<CooperPayApiResponse<Unit>>().code,
        )

        // 6. Scenario 2 (Authenticated API): /api/auth/keys/regenerate-all replaces all 3 keys again
        val authRegenAllResp = client.post("/api/auth/keys/regenerate-all") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, freshSet.publicKey)
            header(CooperPayConstants.SECRET_KEY_HEADER, freshSet.secretKey)
        }
        assertEquals(HttpStatusCode.OK, authRegenAllResp.status)
        val secondFreshSet = authRegenAllResp.body<CooperPayApiResponse<RegeneratedKeySetResponse>>().data!!
        assertEquals(freshSet.publicKey, secondFreshSet.revokedPublicKey)
        assertNotEquals(freshSet.publicKey, secondFreshSet.publicKey)
        assertNotEquals(freshSet.signingKey, secondFreshSet.signingKey)
        assertNotEquals(freshSet.secretKey, secondFreshSet.secretKey)

        // New signingKey works with CooperPayWebhookSigner for callback HMAC verification
        val callbackJson = """{"event":"PAYMENT_COMPLETED","amount":"150.00","currency":"ZMW"}"""
        val sig = CooperPayWebhookSigner.signPayload(callbackJson, secondFreshSet.signingKey)
        assertTrue(CooperPayWebhookSigner.verifySignature(callbackJson, secondFreshSet.signingKey, sig))
        assertFalse(CooperPayWebhookSigner.verifySignature(callbackJson, freshSet.signingKey, sig))

        // Account credentials view now shows 2 REVOKED + 1 ACTIVE
        val finalCredsResp = client.get("/api/merchants/${merchant.id}/accounts/${account.id}/credentials") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        val finalCreds = finalCredsResp.body<CooperPayApiResponse<AccountCredentialsResponse>>().data!!.credentials
        assertEquals(3, finalCreds.size)
        assertEquals(2, finalCreds.count { it.status == CredentialStatus.REVOKED })
        assertEquals(1, finalCreds.count { it.status == CredentialStatus.ACTIVE })
        assertNotNull(finalCreds.single { it.status == CredentialStatus.ACTIVE }.signingKey)
    }

    @Test
    fun dashboardUiMerchantListAndApplyAccountChangesWorkEndToEnd() = testApplication {
        val config = testConfig()
        application { cooperPayModule(config) }
        val client = createJsonClient()

        // 1. /dashboard serves Cooper Pay Merchant Dashboard HTML with Generate Secret Key & Generate New Keys flows
        val dashboardResp = client.get("/dashboard")
        assertEquals(HttpStatusCode.OK, dashboardResp.status)
        val html = dashboardResp.bodyAsText()
        assertTrue(html.contains("Cooper Pay"))
        assertTrue(html.contains("Generate New Secret Key"))
        assertTrue(html.contains("Request New Secret Key"))
        assertTrue(html.contains("Generate New Keys"))
        assertTrue(html.contains("Generate a set of New Keys"))
        assertTrue(html.contains("Your previous keys will be overwritten. Proceed?"))
        assertTrue(html.contains("Close, I have saved my Keys"))
        assertTrue(html.contains("Confirm that you have saved the Secret Key safely."))
        assertTrue(html.contains("Apply Changes"))

        // 2. Register & Sandbox-approve merchant
        val regResp = client.post("/api/merchants/register") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(
                MerchantRegistrationRequest(
                    businessName = "Copperbelt Wholesale Services Ltd",
                    tradingName = "Copperbelt Wholesale",
                    businessType = BusinessType.LIMITED_COMPANY,
                    zraTpin = "1008887776",
                    contactFullName = "Lombe Mulenga",
                    contactEmail = "billing@copperbeltwholesale.co.zm",
                    contactPhone = "0951234567",
                    physicalAddress = "Plot 88 Freedom Way, Lusaka",
                    province = "Lusaka",
                    district = "Lusaka",
                    defaultAccountName = "Copperbelt Wholesale Web",
                    defaultChannelType = MerchantChannelType.WEBSITE,
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, regResp.status)
        val merchant = regResp.body<CooperPayApiResponse<MerchantOnboardingProfileDto>>().data!!
        val account = merchant.accounts.first()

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
        val activePublicKey = approveResp.body<CooperPayApiResponse<ComplianceReviewResponse>>()
            .data!!.provisionedCredentials.single().publicKey

        // 3. GET /api/merchants & search filter
        val listResp = client.get("/api/merchants?search=Wholesale") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.OK, listResp.status)
        val merchants = listResp.body<CooperPayApiResponse<List<MerchantSummaryDto>>>().data!!
        assertEquals(1, merchants.size)
        assertEquals("1008887776", merchants.first().zraTpin)
        assertTrue(merchants.first().emailVerified)

        // 4. PATCH Apply Changes rejects invalid IP whitelist with 422
        val badIpResp = client.patch("/api/merchants/${merchant.id}/accounts/${account.id}") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(UpdateMerchantAccountRequest(ipWhitelist = "999.999.999.999"))
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, badIpResp.status)

        // 5. PATCH Apply Changes persists IP Whitelist, Callback URL, Service Notifications URL & ZRA branch
        val updateResp = client.patch("/api/merchants/${merchant.id}/accounts/${account.id}") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(
                UpdateMerchantAccountRequest(
                    ipWhitelist = "127.0.0.1, 41.72.99.0/24",
                    callbackUrl = "https://wholesale.copperbeltwholesale.co.zm/webhooks/cooper-pay",
                    servicePaymentNotificationsUrl = "https://wholesale.copperbeltwholesale.co.zm/webhooks/service-payments",
                    zraBranchId = "002",
                    zraDeviceSerialNo = "ZRA-VSDC-WHOLESALE-002",
                    smartInvoiceEnabled = true,
                    active = true,
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, updateResp.status)
        val updated = updateResp.body<CooperPayApiResponse<MerchantAccountDto>>().data!!
        assertEquals("127.0.0.1, 41.72.99.0/24", updated.ipWhitelist)
        assertEquals("https://wholesale.copperbeltwholesale.co.zm/webhooks/service-payments", updated.servicePaymentNotificationsUrl)
        assertEquals("002", updated.zraBranchId)
        assertTrue(updated.smartInvoiceEnabled)
        assertTrue(updated.approved)

        // 6. Disabling account via Apply Changes (active = false) immediately blocks API auth with 403
        val disableResp = client.patch("/api/merchants/${merchant.id}/accounts/${account.id}") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(UpdateMerchantAccountRequest(active = false))
        }
        assertEquals(HttpStatusCode.OK, disableResp.status)

        val blockedAuth = client.get("/api/auth/verify") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, activePublicKey)
        }
        assertEquals(HttpStatusCode.Forbidden, blockedAuth.status)
    }
}
