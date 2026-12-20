package com.cooperpay.gateway.auth

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.plugins.CooperPayApiException
import com.cooperpay.gateway.plugins.respondSuccess
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.FieldError
import com.cooperpay.shared.RevokeCredentialRequest
import io.ktor.server.application.Application
import io.ktor.server.request.receiveNullable
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing

fun Application.configureAuthRoutes(
    config: GatewayConfig,
    authService: AuthService,
) {
    routing {
        route("/api") {
            route("/auth") {
                authenticateMerchant(authService, requireSecretKey = false) {
                    get("/verify") {
                        val context = call.merchantAuthContext
                        call.respondSuccess(
                            data = context.toVerificationResponse(),
                            message = "Cooper Pay API credentials verified (${context.authLevel}).",
                            code = "AUTH_VERIFIED",
                        )
                    }

                    get("/capabilities") {
                        val context = call.merchantAuthContext
                        call.respondSuccess(
                            data = context.toCapabilitiesResponse(),
                            message = "Enabled countries, transaction methods, transaction types, and currencies for account '${context.accountCode}' retrieved.",
                            code = "ACCOUNT_CAPABILITIES_RETRIEVED",
                        )
                    }
                }

                authenticateMerchant(authService, requireSecretKey = true) {
                    get("/verify/secret") {
                        val context = call.merchantAuthContext
                        call.respondSuccess(
                            data = context.toVerificationResponse(),
                            message = "Cooper Pay Public Key and Secret Key verified successfully.",
                            code = "SECRET_AUTH_VERIFIED",
                        )
                    }

                    post("/secret-key/regenerate") {
                        val context = call.merchantAuthContext
                        val rotated = authService.regenerateSecretKey(context)
                        call.respondSuccess(
                            data = rotated,
                            message = "Secret key regenerated successfully. Public-key and signing-key remain unchanged; previous secret-key is now invalid.",
                            code = "SECRET_KEY_REGENERATED",
                        )
                    }

                    post("/keys/regenerate-all") {
                        val context = call.merchantAuthContext
                        val freshSet = authService.regenerateAllKeys(context)
                        call.respondSuccess(
                            data = freshSet,
                            message = "Fresh set of public-key, signing-key, and secret-key generated. Previous credentials have been revoked.",
                            code = "NEW_KEYS_GENERATED",
                        )
                    }

                    post("/keys/revoke") {
                        val context = call.merchantAuthContext
                        val body = runCatching { call.receiveNullable<RevokeCredentialRequest>() }.getOrNull()
                        val revoked = authService.revokeSelfCredential(context, body?.reason)
                        call.respondSuccess(
                            data = revoked,
                            message = "Cooper Pay API key pair has been permanently revoked.",
                            code = "CREDENTIAL_REVOKED",
                        )
                    }
                }
            }

            route("/compliance/credentials/{credentialId}") {
                post("/revoke") {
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

                    val credentialId = call.parameters["credentialId"].orEmpty()
                    val body = runCatching { call.receiveNullable<RevokeCredentialRequest>() }.getOrNull()
                    val revoked = authService.adminRevokeCredential(credentialId, body?.reason)
                    call.respondSuccess(
                        data = revoked,
                        message = "Cooper Pay Compliance revoked API credential '${revoked.publicKey}'.",
                        code = "CREDENTIAL_REVOKED",
                    )
                }
            }
        }
    }
}
