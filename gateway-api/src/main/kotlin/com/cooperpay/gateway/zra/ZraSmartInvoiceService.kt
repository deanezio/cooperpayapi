package com.cooperpay.gateway.zra

import com.cooperpay.gateway.auth.AuthenticatedMerchantContext
import com.cooperpay.gateway.plugins.CooperPayApiException
import com.cooperpay.gateway.plugins.CooperPayJson
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.FieldError
import com.cooperpay.shared.InitializeZraDeviceRequest
import com.cooperpay.shared.SubmitManualZraInvoiceRequest
import com.cooperpay.shared.SubmitZraCreditNoteRequest
import com.cooperpay.shared.ZambiaValidators
import com.cooperpay.shared.ZraBranchDeviceDto
import com.cooperpay.shared.ZraCreditNoteReasonCode
import com.cooperpay.shared.ZraFiscalInvoiceDto
import com.cooperpay.shared.ZraFiscalReceiptDto
import com.cooperpay.shared.ZraFiscalStatus
import com.cooperpay.shared.ZraInvoiceLineInput
import com.cooperpay.shared.ZraPaymentTypeCode
import com.cooperpay.shared.ZraReceiptTypeCode
import com.cooperpay.shared.ZraRetrySummaryResponse
import com.cooperpay.shared.ZraTaxCalculator
import com.cooperpay.shared.ZraTaxCategory
import com.cooperpay.shared.ZraVsdcInitRequest
import com.cooperpay.shared.ZraVsdcMode
import com.cooperpay.shared.ZraVsdcSaleItem
import com.cooperpay.shared.ZraVsdcSaveSalesRequest
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

class ZraSmartInvoiceService(
    private val zraRepository: ZraRepository,
    private val vsdcClient: ZraVsdcClient,
) {
    private val cfmDtFmt = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
    private val salesDtFmt = DateTimeFormatter.ofPattern("yyyyMMdd")

    // ========================================================================
    // 1. VSDC Branch Device Initialization (`/initializer/selectInitInfo`)
    // ========================================================================

    suspend fun initializeDevice(
        context: AuthenticatedMerchantContext,
        request: InitializeZraDeviceRequest,
    ): ZraBranchDeviceDto {
        val settings = zraRepository.loadMerchantZraSettings(context.accountId)
            ?: throw CooperPayApiException.notFound(
                errorCode = CooperPayErrorCode.MERCHANT_ACCOUNT_NOT_FOUND,
                message = "Merchant account '${context.accountCode}' not found.",
            )

        val bhfId = request.bhfId?.trim()?.takeIf { it.isNotEmpty() } ?: settings.bhfId
        val dvcSrlNo = request.dvcSrlNo?.trim()?.takeIf { it.isNotEmpty() } ?: settings.dvcSrlNo
        val vsdcBaseUrl = request.vsdcBaseUrl?.trim()?.takeIf { it.isNotEmpty() } ?: settings.vsdcBaseUrl

        if (!ZambiaValidators.isValidZraBranchId(bhfId)) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.ZRA_SMART_INVOICE_INVALID,
                message = "bhfId '$bhfId' must be a 3-digit ZRA branch identifier (e.g. 000).",
                fieldErrors = listOf(FieldError("bhfId", "INVALID_BHF_ID", "Must be 3 digits.")),
            )
        }

        val existing = zraRepository.findDevice(context.accountId)
        val initResp = try {
            vsdcClient.selectInitInfo(
                mode = request.vsdcMode,
                vsdcBaseUrl = vsdcBaseUrl,
                request = ZraVsdcInitRequest(tpin = settings.tpin, bhfId = bhfId, dvcSrlNo = dvcSrlNo),
            )
        } catch (ex: Throwable) {
            throw CooperPayApiException.serviceUnavailable(
                errorCode = CooperPayErrorCode.UPSTREAM_PROVIDER_UNAVAILABLE,
                message = "ZRA Smart Invoice VSDC initialization failed: ${ex.message}",
            )
        }

        if (initResp.resultCd != "000" || initResp.data?.info == null) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.ZRA_SMART_INVOICE_INVALID,
                message = "ZRA VSDC rejected device initialization (${initResp.resultCd}): ${initResp.resultMsg}",
            )
        }

        val info = initResp.data!!.info!!
        val now = Instant.now().toString()
        val stored = StoredZraDevice(
            accountId = context.accountId,
            merchantId = context.merchantId,
            tpin = settings.tpin,
            bhfId = bhfId,
            dvcSrlNo = dvcSrlNo,
            vsdcMode = request.vsdcMode,
            vsdcBaseUrl = vsdcBaseUrl,
            sdcId = info.sdcId,
            mrcNo = info.mrcNo,
            cmcKey = info.cmcKey,
            lastInvcNo = maxOf(existing?.lastInvcNo ?: 0L, info.lastSaleInvcNo),
            lastRcptNo = maxOf(existing?.lastRcptNo ?: 0L, info.lastSaleRcptNo),
            initialized = true,
            initializedAt = existing?.initializedAt ?: now,
            updatedAt = now,
        )
        zraRepository.upsertDevice(stored)
        return stored.toDto()
    }

    suspend fun getDeviceStatus(context: AuthenticatedMerchantContext): ZraBranchDeviceDto {
        val device = ensureInitializedDevice(context.accountId)
            ?: throw CooperPayApiException.notFound(
                errorCode = CooperPayErrorCode.MERCHANT_ACCOUNT_NOT_FOUND,
                message = "No ZRA branch settings found for account '${context.accountCode}'.",
            )
        return device.toDto()
    }

    // ========================================================================
    // 2. Automatic Fiscalization Hooks (Payments, Collections, Refunds)
    // ========================================================================

    suspend fun fiscalizePaymentSale(
        accountId: String,
        sourcePaymentRef: String,
        amountMajor: Double,
        currency: String,
        description: String?,
        customerName: String?,
        paymentType: ZraPaymentTypeCode,
    ): ZraFiscalReceiptDto? {
        val settings = zraRepository.loadMerchantZraSettings(accountId) ?: return null
        if (!settings.smartInvoiceEnabled) return null

        val device = ensureInitializedDevice(accountId) ?: return null
        val defaultCategory = if (settings.vatRegistered) ZraTaxCategory.A else ZraTaxCategory.D

        val invoice = submitFiscalInvoiceInternal(
            device = device,
            rcptTyCd = ZraReceiptTypeCode.SALE,
            orgCisInvcNo = null,
            orgInvcSeqNo = 0L,
            rfdRsnCd = null,
            sourcePaymentRef = sourcePaymentRef,
            customerTpin = null,
            customerName = customerName?.trim()?.takeIf { it.isNotEmpty() } ?: "Walk-in Customer",
            currency = currency.trim().uppercase(),
            exchangeRate = 1.0,
            paymentType = paymentType,
            lines = listOf(
                ZraInvoiceLineInput(
                    itemCode = "CP-PAY-001",
                    itemClassCode = "99011000",
                    itemName = description?.trim()?.takeIf { it.isNotEmpty() } ?: "Cooper Pay Transaction $sourcePaymentRef",
                    quantity = 1.0,
                    unitPriceTaxInclusive = amountMajor,
                    taxCategory = defaultCategory,
                ),
            ),
        )
        return invoice.toFiscalReceiptDto()
    }

    suspend fun fiscalizeRefundCreditNote(
        accountId: String,
        sourcePaymentRef: String,
        sourceRefundRef: String,
        refundAmountMajor: Double,
        currency: String,
        reason: ZraCreditNoteReasonCode = ZraCreditNoteReasonCode.REFUND,
    ): ZraFiscalInvoiceDto? {
        val settings = zraRepository.loadMerchantZraSettings(accountId) ?: return null
        if (!settings.smartInvoiceEnabled) return null

        val device = ensureInitializedDevice(accountId) ?: return null
        val original = zraRepository.findSaleInvoiceBySourcePayment(accountId, sourcePaymentRef)
        val taxCategory = original?.vatCatCd?.let { code ->
            ZraTaxCategory.entries.firstOrNull { it.code == code }
        } ?: if (settings.vatRegistered) ZraTaxCategory.A else ZraTaxCategory.D

        return submitFiscalInvoiceInternal(
            device = device,
            rcptTyCd = ZraReceiptTypeCode.REFUND_CREDIT_NOTE,
            orgCisInvcNo = original?.cisInvcNo,
            orgInvcSeqNo = original?.invoiceSeqNo ?: 0L,
            rfdRsnCd = reason.code,
            sourcePaymentRef = sourceRefundRef,
            customerTpin = null,
            customerName = "Refund for ${original?.cisInvcNo ?: sourcePaymentRef}",
            currency = currency.trim().uppercase(),
            exchangeRate = 1.0,
            paymentType = ZraPaymentTypeCode.entries.firstOrNull { it.code == original?.pmtTyCd } ?: ZraPaymentTypeCode.OTHER,
            lines = listOf(
                ZraInvoiceLineInput(
                    itemCode = "CP-RFD-001",
                    itemClassCode = "99011000",
                    itemName = "Credit Note ($sourceRefundRef)",
                    quantity = 1.0,
                    unitPriceTaxInclusive = refundAmountMajor,
                    taxCategory = taxCategory,
                ),
            ),
        )
    }

    // ========================================================================
    // 3. Manual Multi-Line-Item Invoices, Credit Notes & Offline Retry Queue
    // ========================================================================

    suspend fun submitManualInvoice(
        context: AuthenticatedMerchantContext,
        request: SubmitManualZraInvoiceRequest,
    ): ZraFiscalInvoiceDto {
        if (request.items.isEmpty()) {
            throw CooperPayApiException.missingParameters(
                message = "At least one invoice line item is required.",
                fieldErrors = listOf(FieldError("items", "REQUIRED", "Provide at least one line item.")),
            )
        }
        val normalizedCustomerTpin = request.customerTpin?.trim()?.takeIf { it.isNotEmpty() }
        if (normalizedCustomerTpin != null && !ZambiaValidators.isValidZraTpin(normalizedCustomerTpin)) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.ZRA_SMART_INVOICE_INVALID,
                message = "customerTpin '$normalizedCustomerTpin' must be a valid 10-digit ZRA TPIN.",
                fieldErrors = listOf(FieldError("customerTpin", "INVALID_TPIN", "Must be 10 digits.")),
            )
        }

        val device = ensureInitializedDevice(context.accountId)
            ?: throw CooperPayApiException.notFound(
                errorCode = CooperPayErrorCode.MERCHANT_ACCOUNT_NOT_FOUND,
                message = "Merchant account '${context.accountCode}' not found.",
            )

        return submitFiscalInvoiceInternal(
            device = device,
            rcptTyCd = ZraReceiptTypeCode.SALE,
            orgCisInvcNo = null,
            orgInvcSeqNo = 0L,
            rfdRsnCd = null,
            sourcePaymentRef = request.sourcePaymentRef,
            customerTpin = normalizedCustomerTpin,
            customerName = request.customerName.trim().ifBlank { "Walk-in Customer" },
            currency = request.currency.trim().uppercase(),
            exchangeRate = request.exchangeRate,
            paymentType = request.paymentType,
            lines = request.items,
        )
    }

    suspend fun submitManualCreditNote(
        context: AuthenticatedMerchantContext,
        originalCisInvcNo: String,
        request: SubmitZraCreditNoteRequest,
    ): ZraFiscalInvoiceDto {
        val original = zraRepository.findInvoiceByCisNo(context.accountId, originalCisInvcNo.trim())
            ?: throw CooperPayApiException.notFound(
                errorCode = CooperPayErrorCode.RESOURCE_NOT_FOUND,
                message = "Original ZRA invoice '$originalCisInvcNo' not found.",
            )
        if (original.rcptTyCd != ZraReceiptTypeCode.SALE.code) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.ZRA_SMART_INVOICE_INVALID,
                message = "Credit notes can only reference a normal sales invoice (rcptTyCd = S).",
            )
        }
        val refundAmount = request.refundAmount ?: original.totAmt
        if (refundAmount <= 0.0 || refundAmount > original.totAmt) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.REFUND_AMOUNT_EXCEEDS_AVAILABLE,
                message = "Credit note amount ($refundAmount) must be between 0.01 and original invoice total (${original.totAmt}).",
            )
        }

        val device = ensureInitializedDevice(context.accountId)!!
        val taxCat = ZraTaxCategory.entries.firstOrNull { it.code == original.vatCatCd } ?: ZraTaxCategory.A

        return submitFiscalInvoiceInternal(
            device = device,
            rcptTyCd = ZraReceiptTypeCode.REFUND_CREDIT_NOTE,
            orgCisInvcNo = original.cisInvcNo,
            orgInvcSeqNo = original.invoiceSeqNo,
            rfdRsnCd = request.reason.code,
            sourcePaymentRef = request.sourceRefundRef ?: original.sourcePaymentRef,
            customerTpin = null,
            customerName = "Credit Note for ${original.cisInvcNo}",
            currency = original.currency,
            exchangeRate = 1.0,
            paymentType = ZraPaymentTypeCode.entries.firstOrNull { it.code == original.pmtTyCd } ?: ZraPaymentTypeCode.OTHER,
            lines = listOf(
                ZraInvoiceLineInput(
                    itemCode = "CP-CN-001",
                    itemClassCode = "99011000",
                    itemName = "Credit Note (${request.reason.label}) for ${original.cisInvcNo}",
                    quantity = 1.0,
                    unitPriceTaxInclusive = refundAmount,
                    taxCategory = taxCat,
                ),
            ),
        )
    }

    /**
     * Retries all offline-queued `PENDING_RETRY` ZRA invoices against the branch's current VSDC configuration.
     */
    suspend fun retryPendingInvoices(context: AuthenticatedMerchantContext): ZraRetrySummaryResponse {
        val device = ensureInitializedDevice(context.accountId)
            ?: throw CooperPayApiException.notFound(
                errorCode = CooperPayErrorCode.MERCHANT_ACCOUNT_NOT_FOUND,
                message = "No ZRA VSDC device configured for account '${context.accountCode}'.",
            )
        val pending = zraRepository.listInvoices(context.accountId, status = ZraFiscalStatus.PENDING_RETRY, limit = 100)
        var fiscalizedCount = 0
        val updatedList = mutableListOf<ZraFiscalInvoiceDto>()

        for (inv in pending) {
            val req = runCatching {
                CooperPayJson.decodeFromString(ZraVsdcSaveSalesRequest.serializer(), inv.vsdcRequestJson.orEmpty())
            }.getOrNull() ?: continue

            val now = Instant.now().toString()
            val nextRcpt = device.lastRcptNo + fiscalizedCount + 1L
            val updated = try {
                val (resp, rawResp) = vsdcClient.saveSales(
                    mode = device.vsdcMode,
                    vsdcBaseUrl = device.vsdcBaseUrl,
                    device = device,
                    request = req,
                    nextReceiptNo = nextRcpt,
                    attemptNumber = inv.attemptCount + 1,
                )
                if (resp.resultCd == "000" && resp.data != null) {
                    val data = resp.data!!
                    zraRepository.updateLastReceiptNo(context.accountId, data.rcptNo)
                    fiscalizedCount++
                    inv.copy(
                        sdcId = data.sdcId,
                        mrcNo = data.mrcNo,
                        rcptNo = data.rcptNo,
                        totRcptNo = data.totRcptNo,
                        intrlData = data.intrlData,
                        rcptSign = data.rcptSign,
                        vsdcRcptPbctDate = data.vsdcRcptPbctDate,
                        qrCodeUrl = data.qrCodeUrl,
                        fiscalStatus = ZraFiscalStatus.FISCALIZED,
                        attemptCount = inv.attemptCount + 1,
                        lastError = null,
                        vsdcResponseJson = rawResp,
                        updatedAt = now,
                    )
                } else {
                    inv.copy(
                        fiscalStatus = ZraFiscalStatus.PENDING_RETRY,
                        attemptCount = inv.attemptCount + 1,
                        lastError = "ZRA VSDC returned ${resp.resultCd}: ${resp.resultMsg}",
                        vsdcResponseJson = rawResp,
                        updatedAt = now,
                    )
                }
            } catch (ex: Throwable) {
                inv.copy(
                    fiscalStatus = ZraFiscalStatus.PENDING_RETRY,
                    attemptCount = inv.attemptCount + 1,
                    lastError = ex.message ?: "VSDC unreachable",
                    updatedAt = now,
                )
            }
            zraRepository.updateInvoice(updated)
            updatedList += updated
        }

        return ZraRetrySummaryResponse(
            attempted = pending.size,
            fiscalizedNow = fiscalizedCount,
            stillPending = pending.size - fiscalizedCount,
            invoices = updatedList,
        )
    }

    fun getInvoice(context: AuthenticatedMerchantContext, cisInvcNo: String): ZraFiscalInvoiceDto =
        zraRepository.findInvoiceByCisNo(context.accountId, cisInvcNo.trim())
            ?: throw CooperPayApiException.notFound(
                errorCode = CooperPayErrorCode.RESOURCE_NOT_FOUND,
                message = "ZRA fiscal invoice '$cisInvcNo' not found.",
            )

    fun listInvoices(
        context: AuthenticatedMerchantContext,
        status: ZraFiscalStatus? = null,
        rcptTyCd: String? = null,
        limit: Int = 50,
    ): List<ZraFiscalInvoiceDto> = zraRepository.listInvoices(context.accountId, status, rcptTyCd, limit)

    // ========================================================================
    // Internal VSDC Payload Builder & Submission
    // ========================================================================

    private suspend fun ensureInitializedDevice(accountId: String): StoredZraDevice? {
        val existing = zraRepository.findDevice(accountId)
        if (existing != null && existing.initialized) return existing

        val settings = zraRepository.loadMerchantZraSettings(accountId) ?: return null
        val mode = existing?.vsdcMode ?: ZraVsdcMode.SANDBOX_SIMULATOR
        val url = existing?.vsdcBaseUrl ?: settings.vsdcBaseUrl
        val now = Instant.now().toString()

        val initResp = runCatching {
            vsdcClient.selectInitInfo(
                mode = mode,
                vsdcBaseUrl = url,
                request = ZraVsdcInitRequest(settings.tpin, settings.bhfId, settings.dvcSrlNo),
            )
        }.getOrNull()

        val info = initResp?.data?.info
        val device = StoredZraDevice(
            accountId = accountId,
            merchantId = settings.merchantId,
            tpin = settings.tpin,
            bhfId = settings.bhfId,
            dvcSrlNo = settings.dvcSrlNo,
            vsdcMode = mode,
            vsdcBaseUrl = url,
            sdcId = info?.sdcId ?: existing?.sdcId,
            mrcNo = info?.mrcNo ?: existing?.mrcNo,
            cmcKey = info?.cmcKey ?: existing?.cmcKey,
            lastInvcNo = existing?.lastInvcNo ?: 0L,
            lastRcptNo = existing?.lastRcptNo ?: 0L,
            initialized = info != null,
            initializedAt = if (info != null) now else existing?.initializedAt,
            updatedAt = now,
        )
        zraRepository.upsertDevice(device)
        return device
    }

    private suspend fun submitFiscalInvoiceInternal(
        device: StoredZraDevice,
        rcptTyCd: ZraReceiptTypeCode,
        orgCisInvcNo: String?,
        orgInvcSeqNo: Long,
        rfdRsnCd: String?,
        sourcePaymentRef: String?,
        customerTpin: String?,
        customerName: String,
        currency: String,
        exchangeRate: Double,
        paymentType: ZraPaymentTypeCode,
        lines: List<ZraInvoiceLineInput>,
    ): ZraFiscalInvoiceDto {
        val seqNo = zraRepository.nextInvoiceSequence(device.accountId)
        val prefix = if (rcptTyCd == ZraReceiptTypeCode.REFUND_CREDIT_NOTE) "CP-CN" else "CP-INV"
        val cisInvcNo = "$prefix-${device.bhfId}-${"%06d".format(seqNo)}"

        val nowUtc = ZonedDateTime.now(ZoneOffset.UTC)
        val cfmDt = nowUtc.format(cfmDtFmt)
        val salesDt = nowUtc.format(salesDtFmt)

        var taxblA = 0.0; var taxA = 0.0
        var taxblB = 0.0; var taxB = 0.0
        var taxblC1 = 0.0; var taxblC2 = 0.0; var taxblC3 = 0.0
        var taxblD = 0.0; var taxblE = 0.0
        var totTaxbl = 0.0; var totTax = 0.0; var totAmt = 0.0

        val saleItems = lines.mapIndexed { idx, line ->
            val lineTotal = ZraTaxCalculator.round2(line.unitPriceTaxInclusive * line.quantity)
            val computed = ZraTaxCalculator.computeTaxInclusive(lineTotal, line.taxCategory)
            when (line.taxCategory) {
                ZraTaxCategory.A, ZraTaxCategory.RVAT -> { taxblA += computed.taxableAmount; taxA += computed.taxAmount }
                ZraTaxCategory.B -> { taxblB += computed.taxableAmount; taxB += computed.taxAmount }
                ZraTaxCategory.C1 -> taxblC1 += computed.taxableAmount
                ZraTaxCategory.C2 -> taxblC2 += computed.taxableAmount
                ZraTaxCategory.C3 -> taxblC3 += computed.taxableAmount
                ZraTaxCategory.D -> taxblD += computed.taxableAmount
                ZraTaxCategory.E -> taxblE += computed.taxableAmount
            }
            totTaxbl += computed.taxableAmount
            totTax += computed.taxAmount
            totAmt += computed.totalAmount

            ZraVsdcSaleItem(
                itemSeq = idx + 1,
                itemCd = line.itemCode,
                itemClsCd = line.itemClassCode,
                itemNm = line.itemName,
                qty = line.quantity,
                prc = ZraTaxCalculator.round2(line.unitPriceTaxInclusive),
                splyAmt = computed.totalAmount,
                vatCatCd = line.taxCategory.code,
                vatTaxblAmt = computed.taxableAmount,
                vatAmt = computed.taxAmount,
                totAmt = computed.totalAmount,
            )
        }

        val vsdcRequest = ZraVsdcSaveSalesRequest(
            tpin = device.tpin,
            bhfId = device.bhfId,
            orgInvcNo = orgInvcSeqNo,
            cisInvcNo = cisInvcNo,
            custTpin = customerTpin,
            custNm = customerName,
            salesTyCd = "N",
            rcptTyCd = rcptTyCd.code,
            pmtTyCd = paymentType.code,
            salesSttsCd = "02",
            cfmDt = cfmDt,
            salesDt = salesDt,
            totItemCnt = saleItems.size,
            taxblAmtA = ZraTaxCalculator.round2(taxblA),
            taxblAmtB = ZraTaxCalculator.round2(taxblB),
            taxblAmtC1 = ZraTaxCalculator.round2(taxblC1),
            taxblAmtC2 = ZraTaxCalculator.round2(taxblC2),
            taxblAmtC3 = ZraTaxCalculator.round2(taxblC3),
            taxblAmtD = ZraTaxCalculator.round2(taxblD),
            taxblAmtE = ZraTaxCalculator.round2(taxblE),
            taxAmtA = ZraTaxCalculator.round2(taxA),
            taxAmtB = ZraTaxCalculator.round2(taxB),
            totTaxblAmt = ZraTaxCalculator.round2(totTaxbl),
            totTaxAmt = ZraTaxCalculator.round2(totTax),
            totAmt = ZraTaxCalculator.round2(totAmt),
            rfdRsnCd = rfdRsnCd,
            currencyTyCd = currency,
            exchangeRt = exchangeRate,
            itemList = saleItems,
        )

        val requestJson = CooperPayJson.encodeToString(ZraVsdcSaveSalesRequest.serializer(), vsdcRequest)
        val nowIso = Instant.now().toString()
        val nextRcpt = (zraRepository.findDevice(device.accountId)?.lastRcptNo ?: device.lastRcptNo) + 1L
        val primaryCat = lines.first().taxCategory.code

        val invoice: ZraFiscalInvoiceDto = try {
            val (resp, rawResp) = vsdcClient.saveSales(device.vsdcMode, device.vsdcBaseUrl, device, vsdcRequest, nextRcpt)
            if (resp.resultCd == "000" && resp.data != null) {
                val data = resp.data!!
                zraRepository.updateLastReceiptNo(device.accountId, data.rcptNo)
                ZraFiscalInvoiceDto(
                    id = "zra_${UUID.randomUUID().toString().replace("-", "").take(18)}",
                    accountId = device.accountId,
                    cisInvcNo = cisInvcNo,
                    invoiceSeqNo = seqNo,
                    orgCisInvcNo = orgCisInvcNo,
                    sourcePaymentRef = sourcePaymentRef,
                    rcptTyCd = rcptTyCd.code,
                    tpin = device.tpin,
                    bhfId = device.bhfId,
                    sdcId = data.sdcId,
                    mrcNo = data.mrcNo,
                    rcptNo = data.rcptNo,
                    totRcptNo = data.totRcptNo,
                    intrlData = data.intrlData,
                    rcptSign = data.rcptSign,
                    vsdcRcptPbctDate = data.vsdcRcptPbctDate,
                    qrCodeUrl = data.qrCodeUrl,
                    currency = currency,
                    totTaxblAmt = vsdcRequest.totTaxblAmt,
                    totTaxAmt = vsdcRequest.totTaxAmt,
                    totAmt = vsdcRequest.totAmt,
                    vatCatCd = primaryCat,
                    pmtTyCd = paymentType.code,
                    fiscalStatus = ZraFiscalStatus.FISCALIZED,
                    attemptCount = 1,
                    lastError = null,
                    vsdcRequestJson = requestJson,
                    vsdcResponseJson = rawResp,
                    createdAt = nowIso,
                    updatedAt = nowIso,
                )
            } else {
                ZraFiscalInvoiceDto(
                    id = "zra_${UUID.randomUUID().toString().replace("-", "").take(18)}",
                    accountId = device.accountId,
                    cisInvcNo = cisInvcNo,
                    invoiceSeqNo = seqNo,
                    orgCisInvcNo = orgCisInvcNo,
                    sourcePaymentRef = sourcePaymentRef,
                    rcptTyCd = rcptTyCd.code,
                    tpin = device.tpin,
                    bhfId = device.bhfId,
                    currency = currency,
                    totTaxblAmt = vsdcRequest.totTaxblAmt,
                    totTaxAmt = vsdcRequest.totTaxAmt,
                    totAmt = vsdcRequest.totAmt,
                    vatCatCd = primaryCat,
                    pmtTyCd = paymentType.code,
                    fiscalStatus = ZraFiscalStatus.PENDING_RETRY,
                    attemptCount = 1,
                    lastError = "ZRA VSDC returned ${resp.resultCd}: ${resp.resultMsg}",
                    vsdcRequestJson = requestJson,
                    vsdcResponseJson = rawResp,
                    createdAt = nowIso,
                    updatedAt = nowIso,
                )
            }
        } catch (ex: Throwable) {
            // Resilient offline queue: payment never fails if ZRA VSDC is temporarily offline
            ZraFiscalInvoiceDto(
                id = "zra_${UUID.randomUUID().toString().replace("-", "").take(18)}",
                accountId = device.accountId,
                cisInvcNo = cisInvcNo,
                invoiceSeqNo = seqNo,
                orgCisInvcNo = orgCisInvcNo,
                sourcePaymentRef = sourcePaymentRef,
                rcptTyCd = rcptTyCd.code,
                tpin = device.tpin,
                bhfId = device.bhfId,
                currency = currency,
                totTaxblAmt = vsdcRequest.totTaxblAmt,
                totTaxAmt = vsdcRequest.totTaxAmt,
                totAmt = vsdcRequest.totAmt,
                vatCatCd = primaryCat,
                pmtTyCd = paymentType.code,
                fiscalStatus = ZraFiscalStatus.PENDING_RETRY,
                attemptCount = 1,
                lastError = ex.message ?: "ZRA VSDC server temporarily unreachable",
                vsdcRequestJson = requestJson,
                vsdcResponseJson = null,
                createdAt = nowIso,
                updatedAt = nowIso,
            )
        }

        zraRepository.insertInvoice(device.merchantId, invoice)
        return invoice
    }
}
