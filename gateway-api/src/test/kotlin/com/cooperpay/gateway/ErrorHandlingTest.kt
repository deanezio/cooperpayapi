package com.cooperpay.gateway

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.gateway.plugins.respondAccepted
import com.cooperpay.shared.BusinessType
import com.cooperpay.shared.CooperPayApiResponse
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.ErrorCatalogResponse
import com.cooperpay.shared.HealthStatusResponse
import com.cooperpay.shared.MaintenanceStatusDto
import com.cooperpay.shared.MerchantRegistrationRequest
import com.cooperpay.shared.UpdateMaintenanceModeRequest
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.sql.SQLException
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ErrorHandlingTest {

    private fun ApplicationTestBuilder.createJsonClient(): HttpClient = createClient {
        install(ContentNegotiation) {
            json(CooperPayJson)
        }
    }

    private fun testConfig(): GatewayConfig = GatewayConfig.forInMemoryTest(
        dbName = "cooper_pay_err_${UUID.randomUUID().toString().replace("-", "")}",
        adminApiKey = "cooper-pay-err-admin",
    )

    @Test
    fun errorCatalogReturnsAllStandardCooperPayHttpCodes() = testApplication {
        val config = testConfig()
        application { cooperPayModule(config) }
        val client = createJsonClient()

        val resp = client.get("/api/errors/catalog") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.OK, resp.status)
        val body = resp.body<CooperPayApiResponse<ErrorCatalogResponse>>()
        assertEquals(200, body.httpStatus)
        assertFalse(body.retryable)

        val codes = body.data!!.commonHttpCodes.map { it.code }.toSet()
        assertEquals(setOf(200, 202, 400, 401, 403, 404, 422, 500, 503), codes)
    }

    @Test
    fun distinguishes400BadRequestFrom422UnprocessableEntityAnd404And405() = testApplication {
        val config = testConfig()
        application { cooperPayModule(config) }
        val client = createJsonClient()

        // 400 Bad Request: malformed JSON syntax
        val malformedResp = client.post("/api/merchants/register") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody("{ invalid json")
        }
        assertEquals(HttpStatusCode.BadRequest, malformedResp.status)
        val malformedBody = malformedResp.body<CooperPayApiResponse<Unit>>()
        assertEquals(400, malformedBody.httpStatus)
        assertEquals(CooperPayErrorCode.MALFORMED_REQUEST.name, malformedBody.code)
        assertFalse(malformedBody.retryable)

        // 400 Bad Request: missing required JSON properties extracted via MissingFieldException
        val missingJsonResp = client.post("/api/merchants/register") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody("""{"businessName": "Acme Commerce"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, missingJsonResp.status)
        val missingJsonBody = missingJsonResp.body<CooperPayApiResponse<Unit>>()
        assertEquals(CooperPayErrorCode.MISSING_REQUIRED_PARAMETERS.name, missingJsonBody.code)
        assertTrue(missingJsonBody.errors.any { it.field == "zraTpin" })

        // 400 Bad Request: required parameters present in JSON but blank
        val blankFieldsResp = client.post("/api/merchants/register") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(
                MerchantRegistrationRequest(
                    businessName = "   ",
                    businessType = BusinessType.LIMITED_COMPANY,
                    zraTpin = "",
                    contactFullName = "Chanda",
                    contactEmail = "ops@acmecommerce.co.zm",
                    contactPhone = "0971234567",
                    physicalAddress = "Cairo Road",
                    province = "Lusaka",
                    district = "Lusaka",
                ),
            )
        }
        assertEquals(HttpStatusCode.BadRequest, blankFieldsResp.status)
        assertEquals(
            CooperPayErrorCode.MISSING_REQUIRED_PARAMETERS.name,
            blankFieldsResp.body<CooperPayApiResponse<Unit>>().code,
        )

        // 422 Unprocessable Entity: all required params provided, but invalid Zambian TPIN & non-Zambian phone
        val semanticResp = client.post("/api/merchants/register") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            contentType(ContentType.Application.Json)
            setBody(
                MerchantRegistrationRequest(
                    businessName = "Acme Commerce Zambia Limited",
                    businessType = BusinessType.LIMITED_COMPANY,
                    zraTpin = "12345",
                    contactFullName = "Chanda Mwansa",
                    contactEmail = "finance@acmecommerce.co.zm",
                    contactPhone = "+256771234567",
                    physicalAddress = "Plot 42 Cairo Road",
                    province = "Lusaka",
                    district = "Lusaka",
                ),
            )
        }
        assertEquals(HttpStatusCode.UnprocessableEntity, semanticResp.status)
        val semanticBody = semanticResp.body<CooperPayApiResponse<Unit>>()
        assertEquals(422, semanticBody.httpStatus)
        assertEquals(CooperPayErrorCode.UNPROCESSABLE_ENTITY.name, semanticBody.code)
        assertTrue(semanticBody.errors.any { it.field == "zraTpin" })
        assertTrue(semanticBody.errors.any { it.field == "contactPhone" })

        // 404 Not Found: unknown merchant ID preserves MERCHANT_NOT_FOUND
        val unknownMerchantResp = client.get("/api/merchants/CP-MCH-NOPE99") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.NotFound, unknownMerchantResp.status)
        assertEquals(
            CooperPayErrorCode.MERCHANT_NOT_FOUND.name,
            unknownMerchantResp.body<CooperPayApiResponse<Unit>>().code,
        )

        // 404 Not Found: unmatched API endpoint returns standardized JSON envelope
        val unknownEndpointResp = client.get("/api/this-route-does-not-exist") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.NotFound, unknownEndpointResp.status)
        assertEquals(
            CooperPayErrorCode.ENDPOINT_NOT_FOUND.name,
            unknownEndpointResp.body<CooperPayApiResponse<Unit>>().code,
        )

        // 405 Method Not Allowed returns standardized JSON envelope
        val methodNotAllowedResp = client.delete("/api/registration/requirements") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.MethodNotAllowed, methodNotAllowedResp.status)
        assertEquals(
            CooperPayErrorCode.METHOD_NOT_ALLOWED.name,
            methodNotAllowedResp.body<CooperPayApiResponse<Unit>>().code,
        )
    }

    @Test
    fun handles202Accepted500InternalErrorAnd503MaintenanceAndDatabaseOutage() = testApplication {
        val config = testConfig()
        application {
            cooperPayModule(config)
            routing {
                post("/api/test-internal/async-ack") {
                    call.respondAccepted(
                        data = mapOf("reference" to "CP-TXN-DEMO-001"),
                    )
                }
                get("/api/test-internal/crash") {
                    error("Simulated internal server glitch with sensitive detail")
                }
                get("/api/test-internal/db-outage") {
                    throw SQLException("Simulated PostgreSQL failover")
                }
            }
        }
        val client = createJsonClient()

        // 202 Accepted for async processing
        val acceptedResp = client.post("/api/test-internal/async-ack") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.Accepted, acceptedResp.status)
        val acceptedBody = acceptedResp.body<CooperPayApiResponse<Map<String, String>>>()
        assertEquals("ACCEPTED", acceptedBody.status)
        assertEquals(202, acceptedBody.httpStatus)
        assertEquals("CP-TXN-DEMO-001", acceptedBody.data?.get("reference"))

        // 500 Internal Server Error — sanitized, retryable = true, includes requestId
        val crashResp = client.get("/api/test-internal/crash") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.InternalServerError, crashResp.status)
        val crashBody = crashResp.body<CooperPayApiResponse<Unit>>()
        assertEquals(500, crashBody.httpStatus)
        assertEquals(CooperPayErrorCode.INTERNAL_SERVER_ERROR.name, crashBody.code)
        assertTrue(crashBody.retryable)
        assertFalse(crashBody.message.contains("sensitive detail"))
        assertTrue(crashBody.message.contains(CooperPayConstants.SUPPORT_EMAIL))

        // 503 Service Unavailable on SQL failure — retryable + Retry-After header
        val dbOutageResp = client.get("/api/test-internal/db-outage") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, dbOutageResp.status)
        assertEquals("30", dbOutageResp.headers[HttpHeaders.RetryAfter])
        val dbOutageBody = dbOutageResp.body<CooperPayApiResponse<Unit>>()
        assertEquals(CooperPayErrorCode.DATABASE_UNAVAILABLE.name, dbOutageBody.code)
        assertTrue(dbOutageBody.retryable)

        // Toggle 503 Maintenance Mode ON via admin endpoint
        val enableMaintResp = client.post("/api/admin/maintenance") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.ADMIN_API_KEY_HEADER, config.adminApiKey)
            contentType(ContentType.Application.Json)
            setBody(
                UpdateMaintenanceModeRequest(
                    enabled = true,
                    message = "Scheduled BoZ switch upgrade. Back in 10 minutes.",
                    retryAfterSeconds = 600,
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, enableMaintResp.status)
        assertTrue(enableMaintResp.body<CooperPayApiResponse<MaintenanceStatusDto>>().data!!.enabled)

        // Public API returns 503 Service Unavailable with Retry-After: 600
        val blockedResp = client.get("/api/registration/requirements") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, blockedResp.status)
        assertEquals("600", blockedResp.headers[HttpHeaders.RetryAfter])
        val blockedBody = blockedResp.body<CooperPayApiResponse<Unit>>()
        assertEquals(CooperPayErrorCode.MAINTENANCE_MODE.name, blockedBody.code)
        assertTrue(blockedBody.retryable)
        assertEquals("Scheduled BoZ switch upgrade. Back in 10 minutes.", blockedBody.message)

        // /health also reflects 503 maintenanceMode = true
        val maintHealthResp = client.get("/health")
        assertEquals(HttpStatusCode.ServiceUnavailable, maintHealthResp.status)
        assertTrue(maintHealthResp.body<CooperPayApiResponse<HealthStatusResponse>>().data!!.maintenanceMode)

        // Toggle Maintenance Mode OFF -> public API recovers to 200 OK
        val disableMaintResp = client.post("/api/admin/maintenance") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.ADMIN_API_KEY_HEADER, config.adminApiKey)
            contentType(ContentType.Application.Json)
            setBody(UpdateMaintenanceModeRequest(enabled = false))
        }
        assertEquals(HttpStatusCode.OK, disableMaintResp.status)

        val recoveredResp = client.get("/api/registration/requirements") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.OK, recoveredResp.status)
    }
}
