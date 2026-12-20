package com.cooperpay.gateway.errors

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.plugins.CooperPayApiException
import com.cooperpay.gateway.plugins.MaintenanceState
import com.cooperpay.gateway.plugins.respondSuccess
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.CooperPayHttpStatusCatalog
import com.cooperpay.shared.FieldError
import com.cooperpay.shared.UpdateMaintenanceModeRequest
import io.ktor.server.application.Application
import io.ktor.server.request.receive
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing

fun Application.configureErrorCatalogRoutes(
    config: GatewayConfig,
    maintenanceState: MaintenanceState,
) {
    routing {
        route("/api") {
            get("/errors/catalog") {
                call.respondSuccess(
                    data = CooperPayHttpStatusCatalog.buildCatalog(),
                    message = "Cooper Pay HTTP status codes and error catalog retrieved.",
                    code = "ERROR_CATALOG_RETRIEVED",
                )
            }

            route("/admin/maintenance") {
                get {
                    requireAdminKey(call.request.headers[CooperPayConstants.ADMIN_API_KEY_HEADER], config.adminApiKey)
                    call.respondSuccess(
                        data = maintenanceState.current(),
                        message = "Cooper Pay maintenance mode status retrieved.",
                        code = "MAINTENANCE_STATUS_RETRIEVED",
                    )
                }

                post {
                    requireAdminKey(call.request.headers[CooperPayConstants.ADMIN_API_KEY_HEADER], config.adminApiKey)
                    val request = call.receive<UpdateMaintenanceModeRequest>()
                    if (request.retryAfterSeconds != null && request.retryAfterSeconds!! <= 0) {
                        throw CooperPayApiException.unprocessableEntity(
                            message = "retryAfterSeconds must be greater than 0.",
                            fieldErrors = listOf(
                                FieldError(
                                    field = "retryAfterSeconds",
                                    code = "INVALID_VALUE",
                                    message = "Provide a positive integer value in seconds.",
                                ),
                            ),
                        )
                    }

                    val updated = maintenanceState.update(
                        enabled = request.enabled,
                        message = request.message,
                        retryAfterSeconds = request.retryAfterSeconds,
                    )
                    call.respondSuccess(
                        data = updated,
                        message = if (updated.enabled) {
                            "Cooper Pay maintenance mode enabled. Public API requests will return 503 Service Unavailable."
                        } else {
                            "Cooper Pay maintenance mode disabled. Gateway is online."
                        },
                        code = "MAINTENANCE_STATUS_UPDATED",
                    )
                }
            }
        }
    }
}

private fun requireAdminKey(providedKey: String?, expectedKey: String) {
    if (providedKey.isNullOrBlank()) {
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
    if (providedKey != expectedKey) {
        throw CooperPayApiException.unauthorized(
            errorCode = CooperPayErrorCode.COMPLIANCE_AUTH_REQUIRED,
            message = "Unauthorized: invalid '${CooperPayConstants.ADMIN_API_KEY_HEADER}' credentials.",
        )
    }
}
