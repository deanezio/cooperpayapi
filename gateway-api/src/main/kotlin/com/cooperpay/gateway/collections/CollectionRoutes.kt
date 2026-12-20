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

        // Interactive Hosted Customer Checkout Page (Mobile Money, Card, ZRA PRN, NFS & Wallet)
        get("/pay") {
            val html = this::class.java.classLoader
                .getResourceAsStream("checkout/pay.html")
                ?.bufferedReader()
                ?.use { it.readText() }
                ?: throw CooperPayApiException.notFound(
                    errorCode = CooperPayErrorCode.RESOURCE_NOT_FOUND,
                    message = "Cooper Pay Customer Checkout UI could not be loaded.",
                )
            call.respondText(html, ContentType.Text.Html)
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
                    expiryMonth = params["expiryMonth"]?.toIntOrNull(),
                    expiryYear = params["expiryYear"]?.toIntOrNull(),
                    cvc = params["cvc"],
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

private fun escapeHtmlText(raw: String?): String = (raw ?: "")
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
    .replace("'", "&#39;")

private fun renderHostedCardCheckoutHtml(col: CollectionTransactionDto): String {
    val safeInst = escapeHtmlText(col.institutionName)
    val safeDesc = escapeHtmlText(col.description ?: "Card Collection")
    val safeInternalRef = escapeHtmlText(col.internalReference)
    val safeMerchantRef = escapeHtmlText(col.merchantReference)
    val safeCurrency = escapeHtmlText(col.transactionCurrency)
    val safePrn = col.prn?.let { escapeHtmlText(it) }
    val safeCustomer = escapeHtmlText(col.customerName ?: "Cardholder")

    return """
<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>Cooper Pay — Secure Card Checkout ($safeInternalRef)</title>
  <style>
    body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; background: radial-gradient(circle at top right, #ffe9db 0%, #fffbf8 45%, #fff7f1 100%); color: #1f1a17; margin: 0; padding: 24px 16px; display: flex; justify-content: center; min-height: 100vh; }
    .card { background: #ffffff; border: 1px solid #f0dfd4; border-radius: 20px; max-width: 480px; width: 100%; height: fit-content; box-shadow: 0 18px 42px rgba(242,101,34,0.14); overflow: hidden; }
    .hdr { background: linear-gradient(135deg, #f26522, #ff7c36, #ff964f); color: #ffffff; padding: 22px 24px; }
    .hdr h1 { margin: 0; font-size: 20px; display: flex; align-items: center; justify-content: space-between; }
    .hdr p { margin: 6px 0 0; opacity: 0.92; font-size: 13px; }
    .body { padding: 22px 24px; }
    .row { display: flex; justify-content: space-between; margin-bottom: 9px; font-size: 13.5px; gap: 10px; }
    .label { color: #6e625a; }
    .val { font-weight: 700; font-family: ui-monospace, monospace; text-align: right; word-break: break-all; }
    .total { font-size: 28px; font-weight: 900; color: #f26522; margin: 4px 0 14px; letter-spacing: -0.4px; }
    .field { margin-bottom: 12px; }
    .field label { display: block; font-size: 11px; font-weight: 700; color: #6e625a; text-transform: uppercase; letter-spacing: 0.35px; margin-bottom: 5px; }
    .field input { width: 100%; box-sizing: border-box; padding: 10px 12px; border: 1.5px solid #e7d5c9; border-radius: 10px; font-size: 14px; }
    .field input:focus { outline: none; border-color: #f26522; box-shadow: 0 0 0 3px rgba(242,101,34,0.14); }
    .grid-3 { display: grid; grid-template-columns: 1fr 1fr 1fr; gap: 8px; }
    .chips { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 12px; }
    .chip { border: 1px solid #f5cdb5; background: #fff2ea; color: #c4440a; border-radius: 999px; padding: 4px 10px; font-size: 11.5px; font-weight: 700; cursor: pointer; }
    .btn { width: 100%; padding: 13px; border: 0; border-radius: 11px; font-size: 15px; font-weight: 700; cursor: pointer; margin-top: 8px; }
    .approve { background: linear-gradient(135deg, #f26522, #ff7c36); color: #ffffff; box-shadow: 0 6px 16px rgba(242,101,34,0.25); }
    .approve:hover { opacity: 0.96; }
    .decline { background: #fdecea; color: #a92813; }
    .cancel { background: #ffffff; color: #6e625a; border: 1px solid #f0dfd4; }
    .pill { display: inline-block; background: #ffffff; color: #f26522; font-weight: 800; padding: 3px 9px; border-radius: 99px; font-size: 11px; }
    .zra-box { margin-top: 14px; border: 1.5px dashed #f26522; background: #fffaf6; border-radius: 14px; padding: 14px; text-align: center; }
    .banner { padding: 12px 14px; border-radius: 10px; font-weight: 700; margin-bottom: 14px; font-size: 14px; }
    .ok { background: #e8f7ed; color: #166534; }
    .err { background: #fdecea; color: #a92813; }
    .hidden { display: none; }
  </style>
</head>
<body>
  <div class="card">
    <div class="hdr">
      <h1><span>Cooper Pay Card Checkout</span> <span class="pill">SANDBOX</span></h1>
      <p>$safeInst &bull; $safeDesc</p>
    </div>
    <div class="body">
      <div class="total">$safeCurrency ${"%.2f".format(col.transactionAmount)}</div>
      <div class="row"><span class="label">Internal Reference</span><span class="val">$safeInternalRef</span></div>
      <div class="row"><span class="label">Merchant Reference</span><span class="val">$safeMerchantRef</span></div>
      <div class="row"><span class="label">Transaction Fee</span><span class="val">$safeCurrency ${"%.2f".format(col.transactionCharge)}</span></div>
      <div class="row"><span class="label">Status</span><span class="val" id="statusVal">${col.transactionStatus}</span></div>
      ${if (safePrn != null) """<div class="row"><span class="label">ZRA / MDA PRN</span><span class="val">$safePrn</span></div>""" else ""}
      <hr style="border:none;border-top:1px solid #f0dfd4;margin:14px 0;" />

      <div id="checkoutFormWrap">
        <div class="chips">
          <button type="button" class="chip" onclick="fillCard('4242 4242 4242 4242',12,2030,'424')">Sandbox Visa</button>
          <button type="button" class="chip" onclick="fillCard('5555 5555 5555 4444',11,2030,'555')">Sandbox Mastercard</button>
        </div>
        <form id="hostedCardForm" method="post" action="/complete-payment/$safeInternalRef">
          <div class="field">
            <label for="cardholderName">Cardholder Name</label>
            <input id="cardholderName" name="cardholderName" type="text" value="$safeCustomer" />
          </div>
          <div class="field">
            <label for="cardNumber">Card Number</label>
            <input id="cardNumber" name="cardNumber" type="text" value="4242 4242 4242 4242" />
          </div>
          <div class="grid-3">
            <div class="field"><label for="expiryMonth">Exp Month</label><input id="expiryMonth" name="expiryMonth" type="number" value="12" /></div>
            <div class="field"><label for="expiryYear">Exp Year</label><input id="expiryYear" name="expiryYear" type="number" value="2030" /></div>
            <div class="field"><label for="cvc">CVC</label><input id="cvc" name="cvc" type="text" value="424" /></div>
          </div>
          <button class="btn approve" type="button" onclick="submitCardAction('APPROVE')">Approve &amp; Complete Card Payment</button>
          <button class="btn decline" type="button" onclick="submitCardAction('FAIL')">Simulate Bank Decline</button>
          <button class="btn cancel" type="button" onclick="submitCardAction('CANCEL')">Cancel Payment</button>
        </form>
      </div>

      <div id="receiptWrap" class="hidden"></div>
    </div>
  </div>
  <script>
    function fillCard(num, m, y, cvc) {
      document.getElementById('cardNumber').value = num;
      document.getElementById('expiryMonth').value = m;
      document.getElementById('expiryYear').value = y;
      document.getElementById('cvc').value = cvc;
    }
    function renderQrSvg(text, size) {
      const cells = 25; let h = 2166136261;
      for (let i = 0; i < text.length; i++) { h ^= text.charCodeAt(i); h = Math.imul(h, 16777619); }
      const isF = (r, c) => (r < 7 && c < 7) || (r < 7 && c >= cells - 7) || (r >= cells - 7 && c < 7);
      const fV = (r, c) => {
        const lr = r >= cells - 7 ? r - (cells - 7) : r, lc = c >= cells - 7 ? c - (cells - 7) : c;
        return lr === 0 || lr === 6 || lc === 0 || lc === 6 || (lr >= 2 && lr <= 4 && lc >= 2 && lc <= 4);
      };
      const step = size / cells; let rects = '<rect width="' + size + '" height="' + size + '" fill="#fff" rx="8"/>';
      let seed = h >>> 0;
      for (let r = 0; r < cells; r++) for (let c = 0; c < cells; c++) {
        let on = false;
        if (isF(r, c)) on = fV(r, c); else if (r === 6 || c === 6) on = (r + c) % 2 === 0;
        else { seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0; on = ((seed >>> 24) & 1) === 1; }
        if (on) rects += '<rect x="' + (c*step).toFixed(2) + '" y="' + (r*step).toFixed(2) + '" width="' + (step+0.25).toFixed(2) + '" height="' + (step+0.25).toFixed(2) + '" fill="#1f1a17"/>';
      }
      return '<svg xmlns="http://www.w3.org/2000/svg" width="' + size + '" height="' + size + '">' + rects + '</svg>';
    }
    async function submitCardAction(action) {
      const res = await fetch('/complete-payment/$safeInternalRef', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          action,
          cardNumber: document.getElementById('cardNumber').value.replace(/\s+/g, ''),
          expiryMonth: parseInt(document.getElementById('expiryMonth').value, 10) || 12,
          expiryYear: parseInt(document.getElementById('expiryYear').value, 10) || 2030,
          cvc: document.getElementById('cvc').value.trim(),
          cardholderName: document.getElementById('cardholderName').value.trim()
        })
      });
      const json = await res.json();
      const data = json.data || {};
      const col = data.collection || {};
      document.getElementById('statusVal').textContent = col.transaction_status || action;
      if (data.signed_redirect_url) {
        window.location.href = data.signed_redirect_url;
        return;
      }
      document.getElementById('checkoutFormWrap').classList.add('hidden');
      const ok = col.transaction_status === 'COMPLETED';
      const zra = col.zra_fiscal_receipt;
      let html = '<div class="banner ' + (ok ? 'ok' : 'err') + '">' + (col.status_message || col.transaction_status) + '</div>';
      if (zra) {
        const url = zra.qrVerificationUrl || 'https://sandbox-vsdc.zra.org.zm';
        html += '<div class="zra-box"><strong style="color:#c4440a;">ZRA Smart Invoice Receipt #' + zra.receiptNumber + '</strong><div style="margin:10px 0;">' + renderQrSvg(url, 150) + '</div><div style="font-size:12px;color:#6e625a;word-break:break-all;">TPIN: ' + zra.tpin + ' &bull; Sign: ' + zra.fiscalCode + '<br/>' + url + '</div></div>';
      }
      html += '<a href="/pay" style="display:block;text-align:center;margin-top:14px;color:#f26522;font-weight:700;text-decoration:none;">Return to Cooper Pay Checkout</a>';
      const rw = document.getElementById('receiptWrap');
      rw.innerHTML = html;
      rw.classList.remove('hidden');
    }
  </script>
</body>
</html>
""".trimIndent()
}

