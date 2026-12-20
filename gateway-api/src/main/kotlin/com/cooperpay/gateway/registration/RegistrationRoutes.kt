package com.cooperpay.gateway.registration

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.db.DatabaseFactory
import com.cooperpay.gateway.plugins.CooperPayApiException
import com.cooperpay.gateway.plugins.MaintenanceState
import com.cooperpay.gateway.plugins.respondSuccess
import com.cooperpay.shared.BusinessType
import com.cooperpay.shared.ComplianceReviewRequest
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.CreateMerchantAccountRequest
import com.cooperpay.shared.FieldError
import com.cooperpay.shared.GenerateNewKeysRequest
import com.cooperpay.shared.GenerateSecretKeyRequest
import com.cooperpay.shared.HealthStatusResponse
import com.cooperpay.shared.MerchantRegistrationRequest
import com.cooperpay.shared.ProvisionCredentialsRequest
import com.cooperpay.shared.SubmitKycDocumentRequest
import com.cooperpay.shared.UpdateMerchantAccountRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.plugins.swagger.swaggerUI
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing

fun Application.configureRegistrationRoutes(
    config: GatewayConfig,
    databaseFactory: DatabaseFactory,
    maintenanceState: MaintenanceState,
    registrationService: RegistrationService,
) {
    routing {
        get("/") {
            call.respondRedirect("/dashboard", permanent = false)
        }

        get("/health") {
            val dbHealthy = databaseFactory.isHealthy()
            val maintenance = maintenanceState.current()
            val health = HealthStatusResponse(
                service = "${CooperPayConstants.PLATFORM_NAME} Gateway API",
                environment = config.environment,
                apiVersion = CooperPayConstants.CURRENT_API_VERSION,
                databaseEngine = databaseFactory.engineName,
                databaseConnected = dbHealthy,
                maintenanceMode = maintenance.enabled,
                complianceEmail = CooperPayConstants.COMPLIANCE_EMAIL,
                supportEmail = CooperPayConstants.SUPPORT_EMAIL,
            )

            if (maintenance.enabled || !dbHealthy) {
                call.response.header(HttpHeaders.RetryAfter, maintenance.retryAfterSeconds.toString())
                call.respondSuccess(
                    data = health,
                    message = if (maintenance.enabled) maintenance.message else "Cooper Pay database connection is unavailable.",
                    code = if (maintenance.enabled) CooperPayErrorCode.MAINTENANCE_MODE.name else CooperPayErrorCode.DATABASE_UNAVAILABLE.name,
                    httpStatus = HttpStatusCode.ServiceUnavailable,
                )
            } else {
                call.respondSuccess(
                    data = health,
                    message = "Cooper Pay Gateway is healthy.",
                    code = "GATEWAY_HEALTHY",
                )
            }
        }

        get("/openapi.yaml") {
            val spec = this::class.java.classLoader
                .getResourceAsStream("openapi/cooper-pay-openapi.yaml")
                ?.bufferedReader()
                ?.use { it.readText() }
                ?: throw CooperPayApiException.notFound(
                    errorCode = CooperPayErrorCode.RESOURCE_NOT_FOUND,
                    message = "OpenAPI specification file could not be loaded.",
                )
            call.respondText(spec, ContentType.parse("application/yaml"))
        }

        swaggerUI(path = "docs", swaggerFile = "openapi/cooper-pay-openapi.yaml")

        get("/dashboard") {
            val html = this::class.java.classLoader
                .getResourceAsStream("dashboard/index.html")
                ?.bufferedReader()
                ?.use { it.readText() }
                ?: throw CooperPayApiException.notFound(
                    errorCode = CooperPayErrorCode.RESOURCE_NOT_FOUND,
                    message = "Cooper Pay Merchant Dashboard UI could not be loaded.",
                )
            call.respondText(html, ContentType.Text.Html)
        }

        route("/api") {
            route("/registration") {
                get("/requirements") {
                    val businessTypeParam = call.request.queryParameters["businessType"]?.trim()?.uppercase()
                    val businessType = if (businessTypeParam.isNullOrEmpty()) {
                        BusinessType.LIMITED_COMPANY
                    } else {
                        runCatching { BusinessType.valueOf(businessTypeParam) }.getOrElse {
                            throw CooperPayApiException.unprocessableEntity(
                                errorCode = CooperPayErrorCode.INVALID_BUSINESS_TYPE,
                                message = "Invalid businessType '$businessTypeParam'. Supported values: ${BusinessType.entries.joinToString(", ")}.",
                                fieldErrors = listOf(
                                    FieldError(
                                        field = "businessType",
                                        code = "INVALID_VALUE",
                                        message = "Supported values: ${BusinessType.entries.joinToString(", ")}",
                                    ),
                                ),
                            )
                        }
                    }

                    val smartInvoiceEnabled = call.request.queryParameters["smartInvoiceEnabled"]
                        ?.equals("true", ignoreCase = true) ?: false

                    val requirements = registrationService.getRegistrationRequirements(
                        businessType = businessType,
                        smartInvoiceEnabled = smartInvoiceEnabled,
                    )
                    call.respondSuccess(
                        data = requirements,
                        message = "Cooper Pay Zambia merchant registration and KYC requirements retrieved.",
                        code = "REGISTRATION_REQUIREMENTS_RETRIEVED",
                    )
                }
            }

            route("/merchants") {
                get {
                    val search = call.request.queryParameters["search"]
                    val merchants = registrationService.listMerchants(search)
                    call.respondSuccess(
                        data = merchants,
                        message = "Cooper Pay merchants retrieved.",
                        code = "MERCHANTS_RETRIEVED",
                    )
                }

                post("/register") {
                    val request = call.receive<MerchantRegistrationRequest>()
                    val profile = registrationService.registerMerchant(request)
                    call.respondSuccess(
                        data = profile,
                        message = "Merchant registration received. Submit mandatory KYC documents or email ${CooperPayConstants.COMPLIANCE_EMAIL} for compliance review.",
                        code = "MERCHANT_REGISTERED",
                        httpStatus = HttpStatusCode.Created,
                    )
                }

                route("/{merchantId}") {
                    get {
                        val merchantId = call.parameters["merchantId"].orEmpty()
                        val profile = registrationService.getMerchant(merchantId)
                        call.respondSuccess(
                            data = profile,
                            message = "Merchant onboarding profile retrieved.",
                            code = "MERCHANT_RETRIEVED",
                        )
                    }

                    post("/accounts") {
                        val merchantId = call.parameters["merchantId"].orEmpty()
                        val request = call.receive<CreateMerchantAccountRequest>()
                        val account = registrationService.createMerchantAccount(merchantId, request)
                        call.respondSuccess(
                            data = account,
                            message = "Merchant account created successfully.",
                            code = "MERCHANT_ACCOUNT_CREATED",
                            httpStatus = HttpStatusCode.Created,
                        )
                    }

                    route("/accounts/{accountId}") {
                        patch {
                            val merchantId = call.parameters["merchantId"].orEmpty()
                            val accountId = call.parameters["accountId"].orEmpty()
                            val request = call.receive<UpdateMerchantAccountRequest>()
                            val updated = registrationService.updateMerchantAccount(merchantId, accountId, request)
                            call.respondSuccess(
                                data = updated,
                                message = "Merchant account details updated successfully.",
                                code = "MERCHANT_ACCOUNT_UPDATED",
                            )
                        }

                        route("/credentials") {
                            get {
                                val merchantId = call.parameters["merchantId"].orEmpty()
                                val accountId = call.parameters["accountId"].orEmpty()
                                val credentials = registrationService.getAccountCredentials(merchantId, accountId)
                                call.respondSuccess(
                                    data = credentials,
                                    message = "Merchant account credentials retrieved (public-key and signing-key in plain text; secret-key protected as salted hash).",
                                    code = "ACCOUNT_CREDENTIALS_RETRIEVED",
                                )
                            }

                            post("/generate-secret-key") {
                                val merchantId = call.parameters["merchantId"].orEmpty()
                                val accountId = call.parameters["accountId"].orEmpty()
                                val request = call.receive<GenerateSecretKeyRequest>()
                                val result = registrationService.generateSecretKeyOnly(merchantId, accountId, request)
                                call.respondSuccess(
                                    data = result,
                                    message = "New secret-key generated for ${result.environment}. Public-key and signing-key remain unchanged.",
                                    code = "SECRET_KEY_GENERATED",
                                    httpStatus = HttpStatusCode.Created,
                                )
                            }

                            post("/generate-new-keys") {
                                val merchantId = call.parameters["merchantId"].orEmpty()
                                val accountId = call.parameters["accountId"].orEmpty()
                                val request = call.receive<GenerateNewKeysRequest>()
                                val result = registrationService.generateNewKeySet(merchantId, accountId, request)
                                call.respondSuccess(
                                    data = result,
                                    message = "Fresh set of public-key, signing-key, and secret-key generated for ${result.environment}. Previous credentials were revoked.",
                                    code = "NEW_KEYS_GENERATED",
                                    httpStatus = HttpStatusCode.Created,
                                )
                            }
                        }
                    }

                    post("/documents") {
                        val merchantId = call.parameters["merchantId"].orEmpty()
                        val request = call.receive<SubmitKycDocumentRequest>()
                        val updatedProfile = registrationService.submitKycDocument(merchantId, request)
                        call.respondSuccess(
                            data = updatedProfile,
                            message = "KYC document submitted successfully.",
                            code = "KYC_DOCUMENT_SUBMITTED",
                            httpStatus = HttpStatusCode.Created,
                        )
                    }

                    post("/credentials/provision") {
                        val merchantId = call.parameters["merchantId"].orEmpty()
                        val request = call.receive<ProvisionCredentialsRequest>()
                        val credential = registrationService.provisionCredentials(merchantId, request)
                        call.respondSuccess(
                            data = credential,
                            message = "Cooper Pay ${credential.environment} API credentials provisioned.",
                            code = "CREDENTIALS_PROVISIONED",
                            httpStatus = HttpStatusCode.Created,
                        )
                    }
                }
            }

            route("/compliance/merchants/{merchantId}") {
                post("/review") {
                    val providedAdminKey = call.request.headers[CooperPayConstants.ADMIN_API_KEY_HEADER]
                    if (providedAdminKey.isNullOrBlank()) {
                        throw CooperPayApiException.unauthorized(
                            errorCode = CooperPayErrorCode.MISSING_REQUIRED_HEADER,
                            message = "Unauthorized: mandatory header '${CooperPayConstants.ADMIN_API_KEY_HEADER}' is missing.",
                            fieldErrors = listOf(
                                FieldError(
                                    field = CooperPayConstants.ADMIN_API_KEY_HEADER,
                                    code = "REQUIRED_HEADER",
                                    message = "Provide header ${CooperPayConstants.ADMIN_API_KEY_HEADER}.",
                                ),
                            ),
                        )
                    }
                    if (providedAdminKey != config.adminApiKey) {
                        throw CooperPayApiException.unauthorized(
                            errorCode = CooperPayErrorCode.COMPLIANCE_AUTH_REQUIRED,
                            message = "Unauthorized: invalid '${CooperPayConstants.ADMIN_API_KEY_HEADER}' credentials.",
                        )
                    }

                    val merchantId = call.parameters["merchantId"].orEmpty()
                    val request = call.receive<ComplianceReviewRequest>()
                    val reviewResult = registrationService.reviewMerchant(merchantId, request)
                    call.respondSuccess(
                        data = reviewResult,
                        message = "Compliance review applied. Merchant status is now ${reviewResult.merchant.status}.",
                        code = "COMPLIANCE_REVIEW_APPLIED",
                    )
                }
            }
        }
    }
}
