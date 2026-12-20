package com.cooperpay.gateway.zra

import com.cooperpay.gateway.auth.AuthService
import com.cooperpay.gateway.auth.authenticateMerchant
import com.cooperpay.gateway.auth.merchantAuthContext
import com.cooperpay.gateway.plugins.respondSuccess
import com.cooperpay.shared.InitializeZraDeviceRequest
import com.cooperpay.shared.SubmitManualZraInvoiceRequest
import com.cooperpay.shared.SubmitZraCreditNoteRequest
import com.cooperpay.shared.ZraFiscalStatus
import com.cooperpay.shared.ZraReferenceCatalogResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.request.receive
import io.ktor.server.request.receiveNullable
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing

fun Application.configureZraSmartInvoiceRoutes(
    authService: AuthService,
    zraService: ZraSmartInvoiceService,
) {
    fun Route.registerZraRoutes() {
        get("/tax-categories") {
            call.respondSuccess(
                data = ZraReferenceCatalogResponse(),
                message = "ZRA Smart Invoice VSDC tax categories, payment codes, and credit note reason codes retrieved.",
                code = "ZRA_REFERENCE_CATALOG",
            )
        }

        authenticateMerchant(authService, requireSecretKey = true) {
            post("/device/initialize") {
                val context = call.merchantAuthContext
                val request = runCatching { call.receiveNullable<InitializeZraDeviceRequest>() }.getOrNull()
                    ?: InitializeZraDeviceRequest()
                val device = zraService.initializeDevice(context, request)
                call.respondSuccess(
                    data = device,
                    message = "ZRA Smart Invoice VSDC device initialized (${device.sdcId}, mode=${device.vsdcMode}).",
                    code = "ZRA_DEVICE_INITIALIZED",
                )
            }

            get("/device") {
                val context = call.merchantAuthContext
                val device = zraService.getDeviceStatus(context)
                call.respondSuccess(
                    data = device,
                    message = "ZRA Smart Invoice VSDC branch device status retrieved.",
                    code = "ZRA_DEVICE_RETRIEVED",
                )
            }

            post("/invoices") {
                val context = call.merchantAuthContext
                val request = call.receive<SubmitManualZraInvoiceRequest>()
                val invoice = zraService.submitManualInvoice(context, request)
                call.respondSuccess(
                    data = invoice,
                    message = if (invoice.fiscalStatus == ZraFiscalStatus.FISCALIZED) {
                        "ZRA Smart Invoice '${invoice.cisInvcNo}' fiscalized (rcptNo=${invoice.rcptNo}, sign=${invoice.rcptSign})."
                    } else {
                        "ZRA Smart Invoice '${invoice.cisInvcNo}' queued for retry (${invoice.lastError})."
                    },
                    code = if (invoice.fiscalStatus == ZraFiscalStatus.FISCALIZED) "ZRA_INVOICE_FISCALIZED" else "ZRA_INVOICE_QUEUED_RETRY",
                    httpStatus = HttpStatusCode.Created,
                )
            }

            post("/invoices/retry-pending") {
                val context = call.merchantAuthContext
                val summary = zraService.retryPendingInvoices(context)
                call.respondSuccess(
                    data = summary,
                    message = "Retried ${summary.attempted} pending ZRA invoice(s): ${summary.fiscalizedNow} fiscalized, ${summary.stillPending} still pending.",
                    code = "ZRA_RETRY_COMPLETED",
                )
            }

            post("/invoices/{cisInvcNo}/credit-note") {
                val context = call.merchantAuthContext
                val cisInvcNo = call.parameters["cisInvcNo"].orEmpty()
                val request = runCatching { call.receiveNullable<SubmitZraCreditNoteRequest>() }.getOrNull()
                    ?: SubmitZraCreditNoteRequest()
                val creditNote = zraService.submitManualCreditNote(context, cisInvcNo, request)
                call.respondSuccess(
                    data = creditNote,
                    message = "ZRA Credit Note '${creditNote.cisInvcNo}' issued against '$cisInvcNo'.",
                    code = "ZRA_CREDIT_NOTE_ISSUED",
                    httpStatus = HttpStatusCode.Created,
                )
            }

            get("/invoices") {
                val context = call.merchantAuthContext
                val statusParam = call.request.queryParameters["status"]?.trim()?.uppercase()
                val rcptTyCd = call.request.queryParameters["rcptTyCd"]?.trim()?.uppercase()
                val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 50
                val statusFilter = statusParam?.takeIf { it.isNotEmpty() }?.let {
                    runCatching { ZraFiscalStatus.valueOf(it) }.getOrNull()
                }
                val list = zraService.listInvoices(context, statusFilter, rcptTyCd, limit)
                call.respondSuccess(
                    data = list,
                    message = "Retrieved ${list.size} ZRA Smart Invoice record(s).",
                    code = "ZRA_INVOICES_LISTED",
                )
            }

            get("/invoices/{cisInvcNo}") {
                val context = call.merchantAuthContext
                val cisInvcNo = call.parameters["cisInvcNo"].orEmpty()
                val invoice = zraService.getInvoice(context, cisInvcNo)
                call.respondSuccess(
                    data = invoice,
                    message = "ZRA Smart Invoice '${invoice.cisInvcNo}' retrieved.",
                    code = "ZRA_INVOICE_RETRIEVED",
                )
            }
        }
    }

    routing {
        route("/api/zra") { registerZraRoutes() }
        route("/zra") { registerZraRoutes() }
    }
}
