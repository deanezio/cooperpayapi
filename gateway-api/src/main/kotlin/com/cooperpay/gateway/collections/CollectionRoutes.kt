package com.cooperpay.gateway.collections

import com.cooperpay.gateway.auth.AuthService
import com.cooperpay.gateway.auth.authenticateMerchant
import com.cooperpay.gateway.auth.merchantAuthContext
import com.cooperpay.gateway.plugins.CooperPayApiException
import com.cooperpay.gateway.plugins.respondAccepted
import com.cooperpay.gateway.plugins.respondSuccess
import com.cooperpay.gateway.security.GatewayRsaKeyManager
import com.cooperpay.shared.CollectForPaymentRequest
import com.cooperpay.shared.CollectionTransactionDto
import com.cooperpay.shared.ConfirmCollectionRequest
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.HostedCardCheckoutSubmitRequest
import com.cooperpay.shared.InitializeCollectionRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.origin
import io.ktor.server.request.contentType
import io.ktor.server.request.receive
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class HostedCardCheckoutApiResponse(
    val collection: CollectionTransactionDto,
    @SerialName("signed_redirect_url")
    val signedRedirectUrl: String? = null,
)

fun Application.configureCollectionRoutes(
    authService: AuthService,
    collectionService: CollectionService,
    rsaKeyManager: GatewayRsaKeyManager,
) {
    fun ApplicationCall.originBaseUrl(): String {
        val scheme = request.origin.scheme
        val host = request.origin.serverHost
        val port = request.origin.serverPort
        val defaultPort = (scheme == "http" && port == 80) || (scheme == "https" && port == 443)
        return if (defaultPort) "$scheme://$host" else "$scheme://$host:$port"
    }

    fun Route.registerCollectionEndpoints() {
        authenticateMerchant(authService, requireSecretKey = false) {
            post("/initialize") {
                val context = call.merchantAuthContext
                val request = call.receive<InitializeCollectionRequest>()
                val ack = collectionService.initializeCollection(context, request, call.originBaseUrl())
                call.respondAccepted(
                    data = ack,
                    message = "Request Accepted",
                    code = "202",
                )
            }

            post("/confirm") {
                val context = call.merchantAuthContext
                val request = call.receive<ConfirmCollectionRequest>()
                val ack = collectionService.confirmCollection(context, request, call.originBaseUrl())
                call.respondAccepted(
                    data = ack,
                    message = "Request Accepted",
                    code = "202",
                )
            }

            post("/collect-for-payment") {
                val context = call.merchantAuthContext
                val request = call.receive<CollectForPaymentRequest>()
                val ack = collectionService.collectForPayment(context, request, call.originBaseUrl())
                call.respondAccepted(
                    data = ack,
                    message = "Request Accepted",
                    code = "202",
                )
            }
        }

        authenticateMerchant(authService, requireSecretKey = true) {
            get {
                val context = call.merchantAuthContext
                val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 50
                val list = collectionService.listCollections(context, limit)
                call.respondSuccess(
                    data = list,
                    message = "Retrieved ${list.size} collection transaction(s).",
                    code = "200",
                )
            }

            get("/callbacks") {
                val context = call.merchantAuthContext
                val internalRef = call.request.queryParameters["internal_reference"]
                val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 50
                val logs = collectionService.listCallbackLogs(context, internalRef, limit)
                call.respondSuccess(
                    data = logs,
                    message = "Retrieved ${logs.size} signed callback dispatch log(s).",
                    code = "200",
                )
            }

            get("/{reference}") {
                val context = call.merchantAuthContext
                val reference = call.parameters["reference"].orEmpty()
                val item = collectionService.getCollection(context, reference)
                call.respondSuccess(
                    data = item,
                    message = "Collection '${item.internalReference}' retrieved.",
                    code = "200",
                )
            }
        }
    }

    fun Route.registerPrnLookup() {
        authenticateMerchant(authService, requireSecretKey = false) {
            get("/prn/{prn}") {
                val prn = call.parameters["prn"].orEmpty()
                val result = collectionService.lookupPrn(prn)
                call.respondSuccess(
                    data = result,
                    message = result.message,
                    code = "200",
                )
            }
        }
    }

    routing {
        // Collections mounted on GovBill-compatible paths:
        // /collections/*, /v1/collections/*, and versioned /api/v1/collections/*
        route("/collections") { registerCollectionEndpoints() }
        route("/v1/collections") { registerCollectionEndpoints() }
        route("/api/v1/collections") { registerCollectionEndpoints() }

        // PRN pre-validation utility
        route("/data") { registerPrnLookup() }
        route("/api/data") { registerPrnLookup() }

        // Downloadable RSA-2048 Public Key PEM files for `rsa-signature` callback & redirect verification
        get("/keys/cooperpay-sandbox.public.key.pem") {
            call.respondText(rsaKeyManager.publicKeyPem, ContentType.parse("application/x-pem-file"))
        }
        get("/keys/cooperpay-prod.public.key.pem") {
            call.respondText(rsaKeyManager.publicKeyPem, ContentType.parse("application/x-pem-file"))
        }

        // Hosted Card Checkout Page (`payment_url`)
        get("/complete-payment/{internalReference}") {
            val internalRef = call.parameters["internalReference"].orEmpty()
            val col = collectionService.findForHostedCheckout(internalRef)
                ?: throw CooperPayApiException.notFound(
                    errorCode = CooperPayErrorCode.COLLECTION_NOT_FOUND,
                    message = "Hosted checkout session '$internalRef' was not found.",
                )
            call.respondText(renderHostedCardCheckoutHtml(col), ContentType.Text.Html)
        }

        post("/complete-payment/{internalReference}") {
            val internalRef = call.parameters["internalReference"].orEmpty()
            val isJson = call.request.contentType().match(ContentType.Application.Json)
            val submitRequest = if (isJson) {
                call.receive<HostedCardCheckoutSubmitRequest>()
            } else {
                val params = call.receiveParameters()
                HostedCardCheckoutSubmitRequest(
                    action = params["action"] ?: "APPROVE",
                    cardNumber = params["cardNumber"],
                    cardholderName = params["cardholderName"],
                )
            }

            val outcome = collectionService.completeHostedCardCheckout(internalRef, submitRequest)
            if (isJson || outcome.signedRedirectUrl == null) {
                call.respondSuccess(
                    data = HostedCardCheckoutApiResponse(
                        collection = outcome.collection,
                        signedRedirectUrl = outcome.signedRedirectUrl,
                    ),
                    message = outcome.collection.statusMessage,
                    code = "200",
                    httpStatus = HttpStatusCode.OK,
                )
            } else {
                call.respondRedirect(outcome.signedRedirectUrl, permanent = false)
            }
        }
    }
}

private fun renderHostedCardCheckoutHtml(col: CollectionTransactionDto): String = """
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>Cooper Pay — Secure Card Checkout (${col.internalReference})</title>
  <style>
    body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; background: #fffbf8; color: #1f1a17; margin: 0; padding: 24px; display: flex; justify-content: center; }
    .card { background: #ffffff; border: 1px solid #f0dfd4; border-radius: 18px; max-width: 460px; width: 100%; box-shadow: 0 12px 32px rgba(242,101,34,0.14); overflow: hidden; }
    .hdr { background: linear-gradient(135deg, #f26522, #ff7c36, #ff964f); color: #ffffff; padding: 22px 24px; }
    .hdr h1 { margin: 0; font-size: 20px; }
    .hdr p { margin: 6px 0 0; opacity: 0.92; font-size: 13px; }
    .body { padding: 22px 24px; }
    .row { display: flex; justify-content: space-between; margin-bottom: 10px; font-size: 14px; }
    .label { color: #6e625a; }
    .val { font-weight: 600; font-family: ui-monospace, monospace; }
    .total { font-size: 24px; font-weight: 800; color: #f26522; margin: 12px 0 18px; }
    .btn { width: 100%; padding: 13px; border: 0; border-radius: 10px; font-size: 15px; font-weight: 700; cursor: pointer; margin-top: 8px; }
    .approve { background: #f26522; color: #ffffff; }
    .approve:hover { background: #d95112; }
    .decline { background: #fdecea; color: #a92813; }
    .cancel { background: #ffffff; color: #6e625a; border: 1px solid #f0dfd4; }
    .pill { display: inline-block; background: #ffffff; color: #f26522; font-weight: 700; padding: 3px 8px; border-radius: 99px; font-size: 11px; margin-left: 8px; }
  </style>
</head>
<body>
  <div class="card">
    <div class="hdr">
      <h1>Cooper Pay Card Checkout <span class="pill">SANDBOX</span></h1>
      <p>${col.institutionName} • ${col.description ?: "Card Collection"}</p>
    </div>
    <div class="body">
      <div class="total">${col.transactionCurrency} ${"%.2f".format(col.transactionAmount)}</div>
      <div class="row"><span class="label">Internal Reference</span><span class="val">${col.internalReference}</span></div>
      <div class="row"><span class="label">Merchant Reference</span><span class="val">${col.merchantReference}</span></div>
      <div class="row"><span class="label">Transaction Fee</span><span class="val">${col.transactionCurrency} ${"%.2f".format(col.transactionCharge)}</span></div>
      <div class="row"><span class="label">Status</span><span class="val">${col.transactionStatus}</span></div>
      ${if (col.prn != null) """<div class="row"><span class="label">ZRA / MDA PRN</span><span class="val">${col.prn}</span></div>""" else ""}
      <hr style="border:none;border-top:1px solid #e5ece9;margin:16px 0;" />
      <form method="post" action="/complete-payment/${col.internalReference}">
        <button class="btn approve" type="submit" name="action" value="APPROVE">Approve &amp; Complete Card Payment</button>
        <button class="btn decline" type="submit" name="action" value="FAIL">Simulate Bank Decline</button>
        <button class="btn cancel" type="submit" name="action" value="CANCEL">Cancel Payment</button>
      </form>
    </div>
  </div>
</body>
</html>
""".trimIndent()
