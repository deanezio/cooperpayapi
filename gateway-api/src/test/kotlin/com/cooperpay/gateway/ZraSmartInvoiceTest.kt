package com.cooperpay.gateway

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.shared.CaptureMethod
import com.cooperpay.shared.CollectionAckResponse
import com.cooperpay.shared.CollectionStatus
import com.cooperpay.shared.ConfirmPaymentIntentRequest
import com.cooperpay.shared.CooperPayApiResponse
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CreatePaymentIntentRequest
import com.cooperpay.shared.CreateRefundRequest
import com.cooperpay.shared.EnvironmentMode
import com.cooperpay.shared.InitializeCollectionRequest
import com.cooperpay.shared.InitializeZraDeviceRequest
import com.cooperpay.shared.MobileMoneyProvider
import com.cooperpay.shared.PaymentIntentDto
import com.cooperpay.shared.PaymentMethodType
import com.cooperpay.shared.RefundDto
import com.cooperpay.shared.SubmitManualZraInvoiceRequest
import com.cooperpay.shared.SubmitZraCreditNoteRequest
import com.cooperpay.shared.TokenizeMobileMoneyRequest
import com.cooperpay.shared.TokenizePaymentMethodRequest
import com.cooperpay.shared.ZraBranchDeviceDto
import com.cooperpay.shared.ZraCreditNoteReasonCode
import com.cooperpay.shared.ZraFiscalInvoiceDto
import com.cooperpay.shared.ZraFiscalStatus
import com.cooperpay.shared.ZraInvoiceLineInput
import com.cooperpay.shared.ZraPaymentTypeCode
import com.cooperpay.shared.ZraReferenceCatalogResponse
import com.cooperpay.shared.ZraRetrySummaryResponse
import com.cooperpay.shared.ZraTaxCalculator
import com.cooperpay.shared.ZraTaxCategory
import com.cooperpay.shared.ZraVsdcMode
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ZraSmartInvoiceTest {

    private val pk = CooperPayConstants.SANDBOX_DEMO_PUBLIC_KEY
    private val sk = CooperPayConstants.SANDBOX_DEMO_SECRET_KEY

    private fun ApplicationTestBuilder.createJsonClient(): HttpClient = createClient {
        install(ContentNegotiation) {
            json(CooperPayJson)
        }
    }

    private fun seededConfig(): GatewayConfig = GatewayConfig.forInMemoryTest(
        dbName = "cooper_pay_zra_${UUID.randomUUID().toString().replace("-", "")}",
        environment = EnvironmentMode.SANDBOX,
        seedSandboxDemoMerchant = true,
    )

    @Test
    fun zraVatTaxCalculatorComputesExact16PercentInclusiveSplit() {
        val vatLine = ZraTaxCalculator.computeTaxInclusive(116.0, ZraTaxCategory.A)
        assertEquals(116.0, vatLine.totalAmount)
        assertEquals(100.0, vatLine.taxableAmount)
        assertEquals(16.0, vatLine.taxAmount)

        val exemptLine = ZraTaxCalculator.computeTaxInclusive(250.0, ZraTaxCategory.D)
        assertEquals(250.0, exemptLine.taxableAmount)
        assertEquals(0.0, exemptLine.taxAmount)
    }

    @Test
    fun initializesVsdcDeviceAutoFiscalizesPaymentsCollectionsRefundsAndSupportsManualInvoices() = testApplication {
        application { cooperPayModule(seededConfig()) }
        val client = createJsonClient()

        // 1. Public ZRA tax categories reference catalog
        val catResp = client.get("/api/zra/tax-categories") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
        }
        assertEquals(HttpStatusCode.OK, catResp.status)
        val catalog = catResp.body<CooperPayApiResponse<ZraReferenceCatalogResponse>>().data!!
        assertTrue(catalog.taxCategories.any { it.code == "A" && it.ratePercent == 16.0 })

        // 2. Initialize ZRA VSDC branch device (`selectInitInfo`)
        val initResp = client.post("/api/zra/device/initialize") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(
                InitializeZraDeviceRequest(
                    bhfId = "000",
                    dvcSrlNo = "ZRA-VSDC-SANDBOX-001",
                    vsdcBaseUrl = "https://sandbox-vsdc.zra.org.zm",
                    vsdcMode = ZraVsdcMode.SANDBOX_SIMULATOR,
                ),
            )
        }
        assertEquals(HttpStatusCode.OK, initResp.status)
        val device = initResp.body<CooperPayApiResponse<ZraBranchDeviceDto>>().data!!
        assertTrue(device.initialized)
        assertNotNull(device.sdcId)
        assertNotNull(device.mrcNo)
        assertNotNull(device.cmcKeyMasked)

        // 3. PaymentIntent ZMW 116.00 (11_600 minor) auto-fiscalizes a real signed ZRA invoice (100.00 taxable + 16.00 VAT)
        val intent = client.post("/api/payments/intents") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(
                CreatePaymentIntentRequest(
                    amountMinor = 11_600L,
                    currency = "ZMW",
                    captureMethod = CaptureMethod.AUTOMATIC,
                    description = "Smart Invoice Test Purchase",
                    customerName = "Chanda Mwansa",
                ),
            )
        }.body<CooperPayApiResponse<PaymentIntentDto>>().data!!

        val confirmed = client.post("/api/payments/intents/${intent.id}/confirm") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                ConfirmPaymentIntentRequest(
                    clientSecret = intent.clientSecret,
                    paymentMethod = TokenizePaymentMethodRequest(
                        type = PaymentMethodType.MOBILE_MONEY,
                        mobileMoney = TokenizeMobileMoneyRequest(MobileMoneyProvider.AIRTEL_MONEY_ZM, "0971111111"),
                    ),
                ),
            )
        }.body<CooperPayApiResponse<PaymentIntentDto>>().data!!

        val receipt = confirmed.zraFiscalReceipt!!
        assertEquals("FISCALIZED", receipt.fiscalStatus)
        assertEquals(100.0, receipt.totTaxblAmt)
        assertEquals(16.0, receipt.totTaxAmt)
        assertEquals(116.0, receipt.totAmt)
        assertNotNull(receipt.rcptSign)
        assertNotNull(receipt.intrlData)
        assertNotNull(receipt.cisInvcNo)
        assertTrue(receipt.qrVerificationUrl.contains("indexEbmData"))

        // 4. Refunding the PaymentIntent auto-issues a linked ZRA Credit Note (rcptTyCd = "R")
        val refund = client.post("/api/payments/refunds") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(CreateRefundRequest(paymentIntentId = intent.id, amountMinor = 5_800L))
        }.body<CooperPayApiResponse<RefundDto>>().data!!
        assertNotNull(refund.zraCreditNoteNumber)
        assertTrue(refund.zraCreditNoteNumber!!.startsWith("CP-CN-"))

        val creditNote = client.get("/api/zra/invoices/${refund.zraCreditNoteNumber}") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }.body<CooperPayApiResponse<ZraFiscalInvoiceDto>>().data!!
        assertEquals("R", creditNote.rcptTyCd)
        assertEquals(receipt.cisInvcNo, creditNote.orgCisInvcNo)
        assertEquals(50.0, creditNote.totTaxblAmt)
        assertEquals(8.0, creditNote.totTaxAmt)
        assertEquals(ZraFiscalStatus.FISCALIZED, creditNote.fiscalStatus)

        // 5. GovBill 1-step Collection also auto-fiscalizes in ZRA ledger
        val colAck = client.post("/v1/collections/initialize") {
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            contentType(ContentType.Application.Json)
            setBody(
                InitializeCollectionRequest(
                    transactionMethod = "MOBILE_MONEY",
                    currency = "ZMW",
                    amount = 232.0,
                    providerCode = "mtn_momo_zm",
                    msisdn = "260961000001",
                    requireConfirmation = false,
                ),
            )
        }.body<CooperPayApiResponse<CollectionAckResponse>>().data!!
        assertEquals(CollectionStatus.COMPLETED, colAck.transactionStatus)

        // 6. Manual multi-line-item ZRA invoice mixing VAT A (16%) + Zero-rated C1 (0%) + Exempt D (0%)
        val manualResp = client.post("/api/zra/invoices") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(
                SubmitManualZraInvoiceRequest(
                    customerTpin = "1002223334",
                    customerName = "Lusaka Tech Ltd",
                    currency = "ZMW",
                    paymentType = ZraPaymentTypeCode.DEBIT_AND_CREDIT_CARD,
                    items = listOf(
                        ZraInvoiceLineInput(itemName = "Cloud Hosting", quantity = 1.0, unitPriceTaxInclusive = 116.0, taxCategory = ZraTaxCategory.A),
                        ZraInvoiceLineInput(itemName = "Export Service", quantity = 1.0, unitPriceTaxInclusive = 100.0, taxCategory = ZraTaxCategory.C1),
                        ZraInvoiceLineInput(itemName = "Exempt Training", quantity = 1.0, unitPriceTaxInclusive = 50.0, taxCategory = ZraTaxCategory.D),
                    ),
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, manualResp.status)
        val manualInv = manualResp.body<CooperPayApiResponse<ZraFiscalInvoiceDto>>().data!!
        assertEquals(ZraFiscalStatus.FISCALIZED, manualInv.fiscalStatus)
        assertEquals(250.0, manualInv.totTaxblAmt) // 100 + 100 + 50
        assertEquals(16.0, manualInv.totTaxAmt)
        assertEquals(266.0, manualInv.totAmt)

        // Issue manual Credit Note against the manual invoice
        val manualCnResp = client.post("/api/zra/invoices/${manualInv.cisInvcNo}/credit-note") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(SubmitZraCreditNoteRequest(refundAmount = 116.0, reason = ZraCreditNoteReasonCode.REFUND))
        }
        assertEquals(HttpStatusCode.Created, manualCnResp.status)
        assertEquals(manualInv.cisInvcNo, manualCnResp.body<CooperPayApiResponse<ZraFiscalInvoiceDto>>().data!!.orgCisInvcNo)
    }

    @Test
    fun queuesInvoicesWhenVsdcOfflineAndFiscalizesUponRetry() = testApplication {
        application { cooperPayModule(seededConfig()) }
        val client = createJsonClient()

        // 1. Initialize device in Sandbox first
        client.post("/api/zra/device/initialize") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(InitializeZraDeviceRequest(vsdcBaseUrl = "https://sandbox-vsdc.zra.org.zm"))
        }

        // 2. Device init rejects unreachable VSDC with 503
        val unreachableInit = client.post("/api/zra/device/initialize") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(
                InitializeZraDeviceRequest(
                    vsdcBaseUrl = "https://simulate-offline.zra.org.zm",
                    vsdcMode = ZraVsdcMode.SANDBOX_SIMULATOR,
                ),
            )
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, unreachableInit.status)

        // 3. Submit invoice during simulated transient VSDC outage -> queued as PENDING_RETRY (never drops payment/invoice)
        val queuedResp = client.post("/api/zra/invoices") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
            contentType(ContentType.Application.Json)
            setBody(
                SubmitManualZraInvoiceRequest(
                    customerName = "SIMULATE_VSDC_OFFLINE Merchant Test",
                    currency = "ZMW",
                    paymentType = ZraPaymentTypeCode.MOBILE_MONEY,
                    items = listOf(
                        ZraInvoiceLineInput(
                            itemName = "Offline Queued Service",
                            quantity = 1.0,
                            unitPriceTaxInclusive = 116.0,
                            taxCategory = ZraTaxCategory.A,
                        ),
                    ),
                ),
            )
        }
        assertEquals(HttpStatusCode.Created, queuedResp.status)
        val queuedInv = queuedResp.body<CooperPayApiResponse<ZraFiscalInvoiceDto>>().data!!
        assertEquals(ZraFiscalStatus.PENDING_RETRY, queuedInv.fiscalStatus)
        assertEquals(1, queuedInv.attemptCount)
        assertNotNull(queuedInv.lastError)

        val pendingList = client.get("/api/zra/invoices?status=PENDING_RETRY") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }.body<CooperPayApiResponse<List<ZraFiscalInvoiceDto>>>().data!!
        assertEquals(1, pendingList.size)
        assertEquals(queuedInv.cisInvcNo, pendingList.first().cisInvcNo)

        // 4. Retry pending invoices -> transitions PENDING_RETRY -> FISCALIZED with signed rcptSign & qrCodeUrl
        val retrySummary = client.post("/api/zra/invoices/retry-pending") {
            header(CooperPayConstants.API_VERSION_HEADER, "1")
            header(CooperPayConstants.PUBLIC_KEY_HEADER, pk)
            header(CooperPayConstants.SECRET_KEY_HEADER, sk)
        }.body<CooperPayApiResponse<ZraRetrySummaryResponse>>().data!!
        assertEquals(1, retrySummary.attempted)
        assertEquals(1, retrySummary.fiscalizedNow)
        assertEquals(0, retrySummary.stillPending)
        val fiscalizedAfterRetry = retrySummary.invoices.first()
        assertEquals(ZraFiscalStatus.FISCALIZED, fiscalizedAfterRetry.fiscalStatus)
        assertEquals(2, fiscalizedAfterRetry.attemptCount)
        assertNotNull(fiscalizedAfterRetry.rcptNo)
        assertNotNull(fiscalizedAfterRetry.rcptSign)
        assertNotNull(fiscalizedAfterRetry.qrCodeUrl)
    }
}
