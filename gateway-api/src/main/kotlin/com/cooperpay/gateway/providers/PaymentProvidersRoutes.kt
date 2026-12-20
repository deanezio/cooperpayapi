package com.cooperpay.gateway.providers

import com.cooperpay.gateway.auth.AuthService
import com.cooperpay.gateway.auth.authenticateMerchant
import com.cooperpay.gateway.auth.merchantAuthContext
import com.cooperpay.gateway.plugins.respondSuccess
import io.ktor.server.application.Application
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing

/**
 * Registers Cooper Pay's Payment Options List endpoint at BOTH:
 * - `GET /data/payment-providers` (`https://sandbox-api.cooperpay.co.zm/data/payment-providers`)
 * - `GET /api/data/payment-providers` (versioned Cooper Pay API path requiring `x-api-version: 1`)
 *
 * Requires only the merchant `public-key` header so client apps and checkout UIs can safely
 * fetch active payment providers, limits, and prefixes before initiating a transaction.
 */
fun Application.configurePaymentProvidersRoutes(
    authService: AuthService,
    paymentProvidersService: PaymentProvidersService,
) {
    fun Route.registerProviderRoutes() {
        authenticateMerchant(authService, requireSecretKey = false) {
            get("/payment-providers") {
                val context = call.merchantAuthContext
                val currency = call.request.queryParameters["currency"]
                val transactionType = call.request.queryParameters["transaction_type"]
                    ?: call.request.queryParameters["transactionType"]
                val country = call.request.queryParameters["country"]

                val response = paymentProvidersService.listPaymentProviders(
                    context = context,
                    currencyParam = currency,
                    transactionTypeParam = transactionType,
                    countryParam = country,
                )
                call.respondSuccess(
                    data = response,
                    message = "Request completed successfully.",
                    code = "200",
                )
            }
        }
    }

    routing {
        route("/data") {
            registerProviderRoutes()
        }
        route("/api/data") {
            registerProviderRoutes()
        }
    }
}
