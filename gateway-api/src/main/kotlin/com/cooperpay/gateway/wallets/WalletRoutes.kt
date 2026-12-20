package com.cooperpay.gateway.wallets

import com.cooperpay.gateway.auth.AuthService
import com.cooperpay.gateway.auth.authenticateMerchant
import com.cooperpay.gateway.auth.merchantAuthContext
import com.cooperpay.gateway.plugins.respondSuccess
import com.cooperpay.shared.WalletTransferRequest
import io.ktor.server.application.Application
import io.ktor.server.request.receive
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing

/**
 * Registers Cooper Pay Balance Inquiry & Wallet Transfer routes at BOTH:
 * - `GET /data/wallet-balances` (direct Cooper Pay Balance Inquiry URL: `https://sandbox-api.cooperpay.co.zm/data/wallet-balances`)
 * - `GET /api/data/wallet-balances` (versioned Cooper Pay API path requiring `x-api-version: 1`)
 *
 * Both routes strictly enforce `public-key` and `secret-key` authentication.
 */
fun Application.configureWalletRoutes(
    authService: AuthService,
    walletService: WalletService,
) {
    fun Route.registerBalanceEndpoints() {
        authenticateMerchant(authService, requireSecretKey = true) {
            get("/wallet-balances") {
                val context = call.merchantAuthContext
                val currency = call.request.queryParameters["currency"]
                val walletType = call.request.queryParameters["wallet_type"]
                    ?: call.request.queryParameters["walletType"]

                val balances = walletService.getWalletBalances(
                    context = context,
                    currencyQuery = currency,
                    walletTypeQuery = walletType,
                )
                call.respondSuccess(
                    data = balances,
                    message = "Request completed successfully.",
                    code = "200",
                )
            }

            post("/wallet-transfers") {
                val context = call.merchantAuthContext
                val request = call.receive<WalletTransferRequest>()
                val transfer = walletService.transferWalletFunds(context, request)
                call.respondSuccess(
                    data = transfer,
                    message = "Transferred ${transfer.amount} ${transfer.currency} from ${transfer.sourceWalletType} to ${transfer.destinationWalletType}.",
                    code = "WALLET_TRANSFER_COMPLETED",
                )
            }
        }
    }

    routing {
        route("/data") {
            registerBalanceEndpoints()
        }
        route("/api/data") {
            registerBalanceEndpoints()
        }
    }
}
