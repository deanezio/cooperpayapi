package com.cooperpay.gateway.auth

import com.cooperpay.shared.CooperPayConstants
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.routing.Route
import io.ktor.server.routing.RouteSelector
import io.ktor.server.routing.RouteSelectorEvaluation
import io.ktor.server.routing.RoutingResolveContext
import io.ktor.util.AttributeKey

private val MerchantAuthAttributeKey = AttributeKey<AuthenticatedMerchantContext>("CooperPayMerchantAuthContext")

val ApplicationCall.merchantAuthContext: AuthenticatedMerchantContext
    get() = attributes.getOrNull(MerchantAuthAttributeKey)
        ?: error("AuthenticatedMerchantContext is not present on this call. Wrap route with authenticateMerchant(...).")

class MerchantAuthPluginConfig {
    lateinit var authService: AuthService
    var requireSecretKey: Boolean = false
}

val MerchantAuthPlugin = createRouteScopedPlugin(
    name = "CooperPayMerchantAuthPlugin",
    createConfiguration = ::MerchantAuthPluginConfig,
) {
    val authService = pluginConfig.authService
    val requireSecretKey = pluginConfig.requireSecretKey

    onCall { call ->
        val context = authService.authenticate(
            publicKeyHeader = call.request.headers[CooperPayConstants.PUBLIC_KEY_HEADER],
            secretKeyHeader = call.request.headers[CooperPayConstants.SECRET_KEY_HEADER],
            requireSecretKey = requireSecretKey,
        )
        call.attributes.put(MerchantAuthAttributeKey, context)
    }
}

private class MerchantAuthRouteSelector(private val requireSecretKey: Boolean) : RouteSelector() {
    override suspend fun evaluate(context: RoutingResolveContext, segmentIndex: Int): RouteSelectorEvaluation =
        RouteSelectorEvaluation.Transparent

    override fun toString(): String =
        if (requireSecretKey) "(cooperPayAuth:public+secret)" else "(cooperPayAuth:public)"
}

/**
 * Protects nested routes using Cooper Pay's `public-key` (and optionally `secret-key`) headers.
 */
fun Route.authenticateMerchant(
    authService: AuthService,
    requireSecretKey: Boolean = false,
    build: Route.() -> Unit,
): Route {
    val authenticatedRoute = createChild(MerchantAuthRouteSelector(requireSecretKey))
    authenticatedRoute.install(MerchantAuthPlugin) {
        this.authService = authService
        this.requireSecretKey = requireSecretKey
    }
    authenticatedRoute.build()
    return authenticatedRoute
}
