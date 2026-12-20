package com.cooperpay.gateway

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.shared.BusinessType
import com.cooperpay.shared.ComplianceReviewRequest
import com.cooperpay.shared.ComplianceReviewResponse
import com.cooperpay.shared.CooperPayApiResponse
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CreateMerchantAccountRequest
import com.cooperpay.shared.CredentialStatus
import com.cooperpay.shared.DocumentDecision
import com.cooperpay.shared.DocumentReviewStatus
import com.cooperpay.shared.EnvironmentMode
import com.cooperpay.shared.HealthStatusResponse
import com.cooperpay.shared.KycDocumentType
import com.cooperpay.shared.MerchantAccountDto
import com.cooperpay.shared.MerchantChannelType
import com.cooperpay.shared.MerchantOnboardingProfileDto
import com.cooperpay.shared.MerchantRegistrationRequest
import com.cooperpay.shared.OnboardingStatus
import com.cooperpay.shared.ProvisionCredentialsRequest
import com.cooperpay.shared.ProvisionedCredentialDto
import com.cooperpay.shared.RegistrationRequirementsResponse
import com.cooperpay.shared.SettlementBankDetails
import com.cooperpay.shared.SubmitKycDocumentRequest
import com.cooperpay.shared.ZraSmartInvoiceConfig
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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RegistrationFlowTest {

    private fun ApplicationTestBuilder.createJsonClient(): HttpClient = createClient {
        install(ContentNegotiation) {
            json(CooperPayJson)
        }
    }

    private fun testConfig(): GatewayConfig = GatewayConfig.forInMemoryTest(
        dbName = "cooper_pay_test_${UUID.randomUUID().toString().replace("-", "")}",
        adminApiKey = "cooper-pay-test-admin",
    )

    @Test
    fun healthAndOpenApiWorkAndApiVersionHeaderIsEnforced() = testApplication {
        val config = testConfig()
        application { cooperPayModule(config) }
        val client = createJsonClient()

        // /health works without x-api-version
        val healthResp = client.get("/health")
        assertEquals(HttpStatusCode.OK, healthResp.status)
        val healthBody = healthResp.body<CooperPayApiResponse<HealthStatusResponse>>()
        assertEquals("SUCCESS", healthBody.status)
        assertEquals(EnvironmentMode.SANDBOX, healthBody.data?.environment)
        assertTrue(healthBody.data?.databaseConnected == true)

        // /openapi.yaml is accessible
        val openApiResp = client.get("/openapi.yaml")
        assertEquals(HttpStatusCode.OK, openApiResp.status)
        assertTrue(openApiResp.bodyAsText().contains("Cooper Pay Payment Gateway API (Zambia)"))

        // /api/* without x-api-version -> 401 Unauthorized (missing required header)
        val missingVersionResp = client.get("/api/registration/requirements")
        assertEquals(HttpStatusCode.Unauthorized, missingVersionResp.status)
        val missingBody = missingVersionResp.body<CooperPayApiResponse<Unit>>()
        assertEquals("MISSING_REQUIRED_HEADER", missingBody.code)
        assertEquals(401, missingBody.httpStatus)

        // /api/* with unsupported x-api-version -> 422 Unprocessable Entity
        val badVersionResp = client.get("/api/registration/requirements") {
            header(CooperPayConstants.API_VERSION_HEADER, "99")
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, badVersionResp.status)
        val badVersionBody = badVersionResp.body<CooperPayApiResponse<Unit>>()
        assertEquals("UNSUPPORTED_API_VERSION", badVersionBody.code)
        assertEquals(422, badVersionBody.httpStatus)

        // /api/* with x-api-version: 1 -> 200
        val okResp = client.get("/api/registration/requirements?businessType=LIMITED_COMPANY&smartInvoiceEnabled=true") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.OK, okResp.status)
        assertEquals("1", okResp.headers[CooperPayConstants.API_VERSION_HEADER])
        val reqBody = okResp.body<CooperPayApiResponse<RegistrationRequirementsResponse>>()
        assertEquals("compliance@cooperpay.co.zm", reqBody.data?.complianceEmail)
        assertTrue(reqBody.data?.requiredDocuments?.any { it.documentType == KycDocumentType.ZRA_SMART_INVOICE_APPROVAL && it.mandatory } == true)
    }

    @Test
    fun fullMerchantOnboardingKycReviewAndCredentialLifecycle() = testApplication {
        val config = testConfig()
        application { cooperPayModule(config) }
        val client = createJsonClient()

        val merchantReq = MerchantRegistrationRequest(
            businessName = "Acme Commerce Zambia Limited",
            tradingName = "Acme Commerce",
            businessType = BusinessType.LIMITED_COMPANY,
            pacraRegistrationNumber = "120260012345",
            zraTpin = "1001234567",
            contactFullName = "Chanda Mwansa",
            contactEmail = "finance@acmecommerce.co.zm",
            contactPhone = "0971234567",
            physicalAddress = "Plot 42 Cairo Road, Lusaka",
            province = "Lusaka",
            district = "Lusaka",
            websiteUrl = "https://acmecommerce.co.zm",
            callbackUrl = "https://api.acmecommerce.co.zm/webhooks/cooper-pay",
            defaultAccountName = "Acme Mobile App",
            defaultChannelType = MerchantChannelType.MOBILE_APP,
            settlementBank = SettlementBankDetails(
                bankName = "Zanaco",
                branchName = "Cairo Road Business Centre",
                accountName = "Acme Commerce Zambia Limited",
                accountNumber = "0123456789012",
                currency = "ZMW",
            ),
            zraSmartInvoice = ZraSmartInvoiceConfig(
                enabled = true,
                bhfId = "000",
                dvcSrlNo = "ZRA-VSDC-ACME-0001",
                vatRegistered = true,
            ),
        )

        // 1. Register Merchant
        val registerResp = client.post("/api/merchants/register") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(merchantReq)
        }
        assertEquals(HttpStatusCode.Created, registerResp.status)
        val registered = registerResp.body<CooperPayApiResponse<MerchantOnboardingProfileDto>>().data!!
        assertEquals(OnboardingStatus.PENDING_DOCUMENTS, registered.status)
        assertEquals("+260971234567", registered.contactPhone)
        assertEquals("1001234567", registered.zraSmartInvoice.tpin)
        assertEquals(1, registered.accounts.size)
        assertEquals("Acme Mobile App", registered.accounts.first().accountName)
        assertTrue(registered.missingRequiredDocuments.contains(KycDocumentType.ZRA_SMART_INVOICE_APPROVAL))

        // Duplicate TPIN is rejected with 409 Conflict
        val dupResp = client.post("/api/merchants/register") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(merchantReq)
        }
        assertEquals(HttpStatusCode.Conflict, dupResp.status)

        // 2. Add second account for Web Store
        val addAccountResp = client.post("/api/merchants/${registered.id}/accounts") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(
                CreateMerchantAccountRequest(
                    accountName = "Acme Web Store",
                    channelType = MerchantChannelType.WEBSITE,
                    callbackUrl = "https://acmecommerce.co.zm/api/cooper-pay/webhook",
                    settlementCurrency = "ZMW",
                    zraBranchId = "001",
                    zraDeviceSerialNo = "ZRA-VSDC-ACME-0002",
                    smartInvoiceEnabled = true,
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, addAccountResp.status)
        val webAccount = addAccountResp.body<CooperPayApiResponse<MerchantAccountDto>>().data!!
        assertEquals("001", webAccount.zraBranchId)

        // 3. Provisioning credentials before compliance approval is blocked (403)
        val prematureProvResp = client.post("/api/merchants/${registered.id}/credentials/provision") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(
                ProvisionCredentialsRequest(
                    accountId = webAccount.id,
                    environment = EnvironmentMode.SANDBOX,
                ),
            )
        }
        assertEquals(HttpStatusCode.Forbidden, prematureProvResp.status)

        // 4. Submit all mandatory Zambian KYC documents
        var latestProfile = registered
        for (docType in registered.missingRequiredDocuments) {
            val docResp = client.post("/api/merchants/${registered.id}/documents") {
                header(CooperPayConstants.API_VERSION_HEADER, "1")
                contentType(ContentType.Application.Json)
                setBody(
                    SubmitKycDocumentRequest(
                        documentType = docType,
                        fileName = "${docType.name.lowercase()}.pdf",
                        documentReference = "s3://cooper-pay-kyc/${registered.merchantCode}/${docType.name.lowercase()}.pdf",
                    ),
                )
            }
            assertEquals(HttpStatusCode.Created, docResp.status)
            latestProfile = docResp.body<CooperPayApiResponse<MerchantOnboardingProfileDto>>().data!!
        }

        // Automatically transitions to UNDER_REVIEW once all mandatory docs are uploaded
        assertEquals(OnboardingStatus.UNDER_REVIEW, latestProfile.status)
        assertTrue(latestProfile.missingRequiredDocuments.isEmpty())

        // 5. Compliance review without admin key is rejected (401)
        val unauthReview = client.post("/api/compliance/merchants/${registered.id}/review") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(
                ComplianceReviewRequest(
                    reviewerName = "Mutale Banda",
                    decision = OnboardingStatus.SANDBOX_APPROVED,
                ),
            )
        }
        assertEquals(HttpStatusCode.Unauthorized, unauthReview.status)

        // 6. Approve for SANDBOX_APPROVED -> auto-provisions sandbox keys for both accounts
        val sandboxApprovalResp = client.post("/api/compliance/merchants/${registered.id}/review") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.ADMIN_API_KEY_HEADER, config.adminApiKey)
            contentType(ContentType.Application.Json)
            setBody(
                ComplianceReviewRequest(
                    reviewerName = "Mutale Banda",
                    decision = OnboardingStatus.SANDBOX_APPROVED,
                    notes = "Initial checks passed. Cleared for Sandbox UAT.",
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, sandboxApprovalResp.status)
        val sandboxApproval = sandboxApprovalResp.body<CooperPayApiResponse<ComplianceReviewResponse>>().data!!
        assertEquals(OnboardingStatus.SANDBOX_APPROVED, sandboxApproval.merchant.status)
        assertEquals(2, sandboxApproval.provisionedCredentials.size)
        assertTrue(sandboxApproval.provisionedCredentials.all { it.publicKey.startsWith("cp_sbx_pk_") })
        assertTrue(sandboxApproval.provisionedCredentials.all { it.signingKey.startsWith("cp_sbx_sig_") })
        assertTrue(sandboxApproval.provisionedCredentials.all { it.secretKey == null })

        // 7. Attempting APPROVED_LIVE before approving documents fails with 422
        val prematureLiveResp = client.post("/api/compliance/merchants/${registered.id}/review") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.ADMIN_API_KEY_HEADER, config.adminApiKey)
            contentType(ContentType.Application.Json)
            setBody(
                ComplianceReviewRequest(
                    reviewerName = "Mutale Banda",
                    decision = OnboardingStatus.APPROVED_LIVE,
                ),
            )
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, prematureLiveResp.status)

        // 8. Approve all mandatory documents & promote to APPROVED_LIVE -> provisions live credentials
        val liveApprovalResp = client.post("/api/compliance/merchants/${registered.id}/review") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.ADMIN_API_KEY_HEADER, config.adminApiKey)
            contentType(ContentType.Application.Json)
            setBody(
                ComplianceReviewRequest(
                    reviewerName = "Mutale Banda",
                    decision = OnboardingStatus.APPROVED_LIVE,
                    notes = "Full PACRA, ZRA TPIN, TCC, Bank and VSDC checks verified.",
                    documentDecisions = latestProfile.documents.map {
                        DocumentDecision(it.documentType, DocumentReviewStatus.APPROVED, "Verified")
                    },
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, liveApprovalResp.status)
        val liveApproval = liveApprovalResp.body<CooperPayApiResponse<ComplianceReviewResponse>>().data!!
        assertEquals(OnboardingStatus.APPROVED_LIVE, liveApproval.merchant.status)
        assertEquals(2, liveApproval.provisionedCredentials.size)
        assertTrue(liveApproval.provisionedCredentials.all { it.publicKey.startsWith("cp_live_pk_") })
        assertTrue(liveApproval.provisionedCredentials.all { it.baseUrl == CooperPayConstants.PRODUCTION_BASE_URL })

        // 9. Rotate production credentials for Web Store account
        val rotateResp = client.post("/api/merchants/${registered.merchantCode}/credentials/provision") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(
                ProvisionCredentialsRequest(
                    accountId = webAccount.accountCode,
                    environment = EnvironmentMode.PRODUCTION,
                    label = "Rotated Web Live Key",
                    rotateExisting = true,
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, rotateResp.status)
        val rotatedKey = rotateResp.body<CooperPayApiResponse<ProvisionedCredentialDto>>().data!!
        assertNotNull(rotatedKey.secretKey)

        // Verify GET merchant profile returns credential summaries without secret keys and shows old key REVOKED
        val profileResp = client.get("/api/merchants/${registered.merchantCode}") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.OK, profileResp.status)
        val rawJson = profileResp.bodyAsText()
        assertTrue(!rawJson.contains("cp_live_sk_"))
        assertTrue(!rawJson.contains("cp_sbx_sk_"))
        val finalProfile = CooperPayJson.decodeFromString<CooperPayApiResponse<MerchantOnboardingProfileDto>>(rawJson).data!!
        val webProdCreds = finalProfile.credentials.filter {
            it.accountId == webAccount.id && it.environment == EnvironmentMode.PRODUCTION
        }
        assertEquals(2, webProdCreds.size)
        assertEquals(1, webProdCreds.count { it.status == CredentialStatus.REVOKED })
        assertEquals(1, webProdCreds.count { it.status == CredentialStatus.ACTIVE })
    }
}
