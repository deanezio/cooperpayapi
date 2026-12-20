package com.cooperpay.gateway

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.shared.AuthLevel
import com.cooperpay.shared.AuthVerificationResponse
import com.cooperpay.shared.BusinessType
import com.cooperpay.shared.ComplianceReviewRequest
import com.cooperpay.shared.ComplianceReviewResponse
import com.cooperpay.shared.CooperPayApiResponse
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.CredentialStatus
import com.cooperpay.shared.DocumentDecision
import com.cooperpay.shared.DocumentReviewStatus
import com.cooperpay.shared.EnvironmentMode
import com.cooperpay.shared.GenerateSecretKeyRequest
import com.cooperpay.shared.MerchantChannelType
import com.cooperpay.shared.MerchantOnboardingProfileDto
import com.cooperpay.shared.MerchantRegistrationRequest
import com.cooperpay.shared.OnboardingStatus
import com.cooperpay.shared.ProvisionedCredentialDto
import com.cooperpay.shared.RegeneratedSecretKeyResponse
import com.cooperpay.shared.RevokeCredentialRequest
import com.cooperpay.shared.RevokedCredentialResponse
import com.cooperpay.shared.SubmitKycDocumentRequest
import com.cooperpay.shared.ZraSmartInvoiceConfig
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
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
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AuthenticationTest {

    private fun ApplicationTestBuilder.createJsonClient(): HttpClient = createClient {
        install(ContentNegotiation) {
            json(CooperPayJson)
        }
    }

    private fun testConfig(environment: EnvironmentMode = EnvironmentMode.SANDBOX): GatewayConfig =
        GatewayConfig.forInMemoryTest(
            dbName = "cooper_pay_auth_${UUID.randomUUID().toString().replace("-", "")}",
            environment = environment,
            adminApiKey = "cooper-pay-auth-admin",
        )

    private suspend fun onboardApprovedMerchant(
        client: HttpClient,
        adminKey: String,
        promoteLive: Boolean = false,
    ): Pair<MerchantOnboardingProfileDto, List<ProvisionedCredentialDto>> {
        val regResp = client.post("/api/merchants/register") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(
                MerchantRegistrationRequest(
                    businessName = "Acme Commerce Zambia Limited",
                    tradingName = "Acme Commerce",
                    businessType = BusinessType.LIMITED_COMPANY,
                    pacraRegistrationNumber = "120260099999",
                    zraTpin = "1009998887",
                    contactFullName = "Chanda Mwansa",
                    contactEmail = "auth@acmecommerce.co.zm",
                    contactPhone = "0971112233",
                    physicalAddress = "Plot 10 Great East Road, Lusaka",
                    province = "Lusaka",
                    district = "Lusaka",
                    callbackUrl = "https://api.acmecommerce.co.zm/webhooks/cooper-pay",
                    defaultAccountName = "Acme Mobile App",
                    defaultChannelType = MerchantChannelType.MOBILE_APP,
                    zraSmartInvoice = ZraSmartInvoiceConfig(
                        enabled = true,
                        bhfId = "000",
                        dvcSrlNo = "ZRA-VSDC-AUTH-001",
                        vatRegistered = true,
                    ),
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, regResp.status)
        val registered = regResp.body<CooperPayApiResponse<MerchantOnboardingProfileDto>>().data!!

        var latest = registered
        for (docType in registered.missingRequiredDocuments) {
            val docResp = client.post("/api/merchants/${registered.id}/documents") {
                header(CooperPayConstants.API_VERSION_HEADER, "1")
                contentType(ContentType.Application.Json)
                setBody(
                    SubmitKycDocumentRequest(
                        documentType = docType,
                        fileName = "${docType.name.lowercase()}.pdf",
                        documentReference = "s3://cooper-pay-kyc/${docType.name.lowercase()}.pdf",
                    ),
                )
            }
            assertEquals(HttpStatusCode.Created, docResp.status)
            latest = docResp.body<CooperPayApiResponse<MerchantOnboardingProfileDto>>().data!!
        }

        val sbxReview = client.post("/api/compliance/merchants/${registered.id}/review") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.ADMIN_API_KEY_HEADER, adminKey)
            contentType(ContentType.Application.Json)
            setBody(
                ComplianceReviewRequest(
                    reviewerName = "Compliance Officer",
                    decision = OnboardingStatus.SANDBOX_APPROVED,
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, sbxReview.status)
        val sbxResult = sbxReview.body<CooperPayApiResponse<ComplianceReviewResponse>>().data!!
        val primaryAccountId = sbxResult.merchant.accounts.first().id

        // Merchant generates their own plaintext Sandbox secret key from dashboard (admins never see it)
        val sbxSecretResp = client.post("/api/merchants/${registered.id}/accounts/$primaryAccountId/credentials/generate-secret-key") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(GenerateSecretKeyRequest(environment = EnvironmentMode.SANDBOX))
        }
        assertEquals(HttpStatusCode.Created, sbxSecretResp.status)
        val sbxGenerated = sbxSecretResp.body<CooperPayApiResponse<RegeneratedSecretKeyResponse>>().data!!
        val sbxWithSecret = sbxResult.provisionedCredentials.first().copy(secretKey = sbxGenerated.secretKey)

        if (!promoteLive) {
            return sbxResult.merchant to listOf(sbxWithSecret)
        }

        val liveReview = client.post("/api/compliance/merchants/${registered.id}/review") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.ADMIN_API_KEY_HEADER, adminKey)
            contentType(ContentType.Application.Json)
            setBody(
                ComplianceReviewRequest(
                    reviewerName = "Compliance Officer",
                    decision = OnboardingStatus.APPROVED_LIVE,
                    documentDecisions = latest.documents.map {
                        DocumentDecision(it.documentType, DocumentReviewStatus.APPROVED, "Verified")
                    },
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, liveReview.status)
        val liveResult = liveReview.body<CooperPayApiResponse<ComplianceReviewResponse>>().data!!
        val liveSecretResp = client.post("/api/merchants/${registered.id}/accounts/$primaryAccountId/credentials/generate-secret-key") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(GenerateSecretKeyRequest(environment = EnvironmentMode.PRODUCTION))
        }
        assertEquals(HttpStatusCode.Created, liveSecretResp.status)
        val liveGenerated = liveSecretResp.body<CooperPayApiResponse<RegeneratedSecretKeyResponse>>().data!!
        val liveWithSecret = liveResult.provisionedCredentials.first().copy(secretKey = liveGenerated.secretKey)
        return liveResult.merchant to listOf(sbxWithSecret, liveWithSecret)
    }

    @Test
    fun enforcesPublicKeySecretKeyAndRegenerationFlow() = testApplication {
        val config = testConfig(EnvironmentMode.SANDBOX)
        application { cooperPayModule(config) }
        val client = createJsonClient()

        val (_, creds) = onboardApprovedMerchant(client, config.adminApiKey, promoteLive = true)
        val sandboxCred = creds.first { it.environment == EnvironmentMode.SANDBOX }
        val prodCred = creds.first { it.environment == EnvironmentMode.PRODUCTION }

        // 1. Missing public-key -> 401 MISSING_REQUIRED_HEADER
        val missingPkResp = client.get("/api/auth/verify") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.Unauthorized, missingPkResp.status)
        assertEquals(
            CooperPayErrorCode.MISSING_REQUIRED_HEADER.name,
            missingPkResp.body<CooperPayApiResponse<Unit>>().code,
        )

        // 2. Unknown public-key -> 401 INVALID_CREDENTIALS
        val unknownPkResp = client.get("/api/auth/verify") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, "cp_sbx_pk_nonexistent")
        }
        assertEquals(HttpStatusCode.Unauthorized, unknownPkResp.status)
        assertEquals(
            CooperPayErrorCode.INVALID_CREDENTIALS.name,
            unknownPkResp.body<CooperPayApiResponse<Unit>>().code,
        )

        // 3. Valid public-key only -> 200 OK with AuthLevel.PUBLIC_KEY
        val publicOnlyResp = client.get("/api/auth/verify") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, sandboxCred.publicKey)
        }
        assertEquals(HttpStatusCode.OK, publicOnlyResp.status)
        val publicCtx = publicOnlyResp.body<CooperPayApiResponse<AuthVerificationResponse>>().data!!
        assertEquals(AuthLevel.PUBLIC_KEY, publicCtx.authLevel)
        assertEquals("1009998887", publicCtx.zraTpin)
        assertEquals("000", publicCtx.zraBranchId)
        assertTrue(publicCtx.zraSmartInvoiceEnabled)
        assertNotNull(publicCtx.lastUsedAt)

        // 4. Valid public-key + WRONG optional secret-key -> 401 INVALID_CREDENTIALS
        val badSecretResp = client.get("/api/auth/verify") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, sandboxCred.publicKey)
            header(CooperPayConstants.SECRET_KEY_HEADER, "cp_sbx_sk_wrong_secret")
        }
        assertEquals(HttpStatusCode.Unauthorized, badSecretResp.status)
        assertEquals(
            CooperPayErrorCode.INVALID_CREDENTIALS.name,
            badSecretResp.body<CooperPayApiResponse<Unit>>().code,
        )

        // 5. Production key sent to Sandbox server -> 401 ENVIRONMENT_KEY_MISMATCH
        val envMismatchResp = client.get("/api/auth/verify") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, prodCred.publicKey)
        }
        assertEquals(HttpStatusCode.Unauthorized, envMismatchResp.status)
        assertEquals(
            CooperPayErrorCode.ENVIRONMENT_KEY_MISMATCH.name,
            envMismatchResp.body<CooperPayApiResponse<Unit>>().code,
        )

        // 6. Secret-protected route without secret-key -> 401 MISSING_REQUIRED_HEADER
        val missingSecretResp = client.get("/api/auth/verify/secret") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, sandboxCred.publicKey)
        }
        assertEquals(HttpStatusCode.Unauthorized, missingSecretResp.status)
        assertEquals(
            CooperPayErrorCode.MISSING_REQUIRED_HEADER.name,
            missingSecretResp.body<CooperPayApiResponse<Unit>>().code,
        )

        // 7. Secret-protected route with both valid keys -> 200 OK with PUBLIC_AND_SECRET_KEY
        val bothValidResp = client.get("/api/auth/verify/secret") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, sandboxCred.publicKey)
            header(CooperPayConstants.SECRET_KEY_HEADER, sandboxCred.secretKey)
        }
        assertEquals(HttpStatusCode.OK, bothValidResp.status)
        assertEquals(
            AuthLevel.PUBLIC_AND_SECRET_KEY,
            bothValidResp.body<CooperPayApiResponse<AuthVerificationResponse>>().data?.authLevel,
        )

        // 8. Regenerate secret-key keeps same public-key and invalidates old secret-key
        val regenResp = client.post("/api/auth/secret-key/regenerate") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, sandboxCred.publicKey)
            header(CooperPayConstants.SECRET_KEY_HEADER, sandboxCred.secretKey)
        }
        assertEquals(HttpStatusCode.OK, regenResp.status)
        val regenerated = regenResp.body<CooperPayApiResponse<RegeneratedSecretKeyResponse>>().data!!
        assertEquals(sandboxCred.publicKey, regenerated.publicKey)
        assertNotEquals(sandboxCred.secretKey, regenerated.secretKey)
        assertTrue(regenerated.secretKey.startsWith("cp_sbx_sk_"))

        // Old secret-key now fails with 401
        val oldSecretResp = client.get("/api/auth/verify/secret") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, sandboxCred.publicKey)
            header(CooperPayConstants.SECRET_KEY_HEADER, sandboxCred.secretKey)
        }
        assertEquals(HttpStatusCode.Unauthorized, oldSecretResp.status)

        // New secret-key succeeds with 200
        val newSecretResp = client.get("/api/auth/verify/secret") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, sandboxCred.publicKey)
            header(CooperPayConstants.SECRET_KEY_HEADER, regenerated.secretKey)
        }
        assertEquals(HttpStatusCode.OK, newSecretResp.status)
    }

    @Test
    fun enforcesSuspensionAndCredentialRevocation() = testApplication {
        val config = testConfig(EnvironmentMode.SANDBOX)
        application { cooperPayModule(config) }
        val client = createJsonClient()

        val (merchant, creds) = onboardApprovedMerchant(client, config.adminApiKey, promoteLive = false)
        val sandboxCred = creds.first()

        // 1. Suspend merchant -> valid key now rejected with 403 MERCHANT_NOT_ELIGIBLE
        val suspendResp = client.post("/api/compliance/merchants/${merchant.id}/review") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.ADMIN_API_KEY_HEADER, config.adminApiKey)
            contentType(ContentType.Application.Json)
            setBody(
                ComplianceReviewRequest(
                    reviewerName = "Compliance Officer",
                    decision = OnboardingStatus.SUSPENDED,
                    notes = "Temporary compliance hold",
                    autoProvisionCredentials = false,
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, suspendResp.status)

        val blockedBySuspend = client.get("/api/auth/verify") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, sandboxCred.publicKey)
        }
        assertEquals(HttpStatusCode.Forbidden, blockedBySuspend.status)
        assertEquals(
            CooperPayErrorCode.MERCHANT_NOT_ELIGIBLE.name,
            blockedBySuspend.body<CooperPayApiResponse<Unit>>().code,
        )

        // Reinstate merchant back to SANDBOX_APPROVED
        val reinstateResp = client.post("/api/compliance/merchants/${merchant.id}/review") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.ADMIN_API_KEY_HEADER, config.adminApiKey)
            contentType(ContentType.Application.Json)
            setBody(
                ComplianceReviewRequest(
                    reviewerName = "Compliance Officer",
                    decision = OnboardingStatus.SANDBOX_APPROVED,
                    autoProvisionCredentials = false,
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, reinstateResp.status)

        // 2. Merchant self-revokes compromised key pair -> immediate 401 CREDENTIAL_REVOKED
        val revokeResp = client.post("/api/auth/keys/revoke") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, sandboxCred.publicKey)
            header(CooperPayConstants.SECRET_KEY_HEADER, sandboxCred.secretKey)
            contentType(ContentType.Application.Json)
            setBody(RevokeCredentialRequest(reason = "Exposed in developer laptop"))
        }
        assertEquals(HttpStatusCode.OK, revokeResp.status)
        val revoked = revokeResp.body<CooperPayApiResponse<RevokedCredentialResponse>>().data!!
        assertEquals(CredentialStatus.REVOKED, revoked.status)

        val afterRevokeResp = client.get("/api/auth/verify") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, sandboxCred.publicKey)
        }
        assertEquals(HttpStatusCode.Unauthorized, afterRevokeResp.status)
        assertEquals(
            CooperPayErrorCode.CREDENTIAL_REVOKED.name,
            afterRevokeResp.body<CooperPayApiResponse<Unit>>().code,
        )

        // 3. Compliance emergency revoke by public-key also works (and returns 404 for unknown key)
        val adminUnknown = client.post("/api/compliance/credentials/cp_sbx_pk_unknown/revoke") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.ADMIN_API_KEY_HEADER, config.adminApiKey)
        }
        assertEquals(HttpStatusCode.NotFound, adminUnknown.status)

        val adminRevoke = client.post("/api/compliance/credentials/${sandboxCred.publicKey}/revoke") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.ADMIN_API_KEY_HEADER, config.adminApiKey)
            contentType(ContentType.Application.Json)
            setBody(RevokeCredentialRequest(reason = "Confirmed compromise"))
        }
        assertEquals(HttpStatusCode.OK, adminRevoke.status)
        assertEquals(
            CredentialStatus.REVOKED,
            adminRevoke.body<CooperPayApiResponse<RevokedCredentialResponse>>().data?.status,
        )
    }
}
