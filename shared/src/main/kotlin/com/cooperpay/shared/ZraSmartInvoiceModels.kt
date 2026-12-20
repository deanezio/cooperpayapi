package com.cooperpay.shared

import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.serialization.Serializable

/**
 * Official Zambia Revenue Authority (ZRA) Smart Invoice VAT Tax Categories.
 */
@Serializable
enum class ZraTaxCategory(
    val code: String,
    val ratePercent: Double,
    val label: String,
) {
    A("A", 16.0, "Standard Rated VAT (16%)"),
    B("B", 16.0, "Minimum Taxable Value — MTV (16%)"),
    C1("C1", 0.0, "Exports / Zero-Rated (0%)"),
    C2("C2", 0.0, "Zero-Rated by LPO / Local (0%)"),
    C3("C3", 0.0, "Zero-Rated by Nature (0%)"),
    D("D", 0.0, "Exempt (0%)"),
    E("E", 0.0, "Disbursement (0%)"),
    RVAT("RVAT", 16.0, "Reverse Charge VAT (16%)"),
}

@Serializable
enum class ZraPaymentTypeCode(val code: String, val label: String) {
    CASH("01", "Cash"),
    CREDIT("02", "Credit"),
    CASH_CREDIT("03", "Cash / Credit"),
    BANK_CHECK("04", "Bank Check"),
    DEBIT_AND_CREDIT_CARD("05", "Debit & Credit Card"),
    MOBILE_MONEY("06", "Mobile Money"),
    OTHER("07", "Other / Bank Transfer"),
}

@Serializable
enum class ZraReceiptTypeCode(val code: String, val label: String) {
    SALE("S", "Normal Sales Invoice"),
    REFUND_CREDIT_NOTE("R", "Credit Note / Refund"),
}

@Serializable
enum class ZraCreditNoteReasonCode(val code: String, val label: String) {
    MISSING_QUANTITY("01", "Missing Quantity"),
    MISSING_DATA("02", "Missing Data"),
    DAMAGED("03", "Damaged"),
    WASTED("04", "Wasted"),
    RAW_MATERIAL_SHORTAGE("05", "Raw Material Shortage"),
    REFUND("06", "Customer Refund / Return"),
}

@Serializable
enum class ZraVsdcMode {
    /** Simulates ZRA VSDC `/initializer/selectInitInfo` and `/trnsSales/saveSales` locally. */
    SANDBOX_SIMULATOR,

    /** Transmits live HTTP JSON payloads directly to the configured `vsdcBaseUrl`. */
    LIVE_VSDC_HTTP,
}

@Serializable
enum class ZraFiscalStatus {
    FISCALIZED,
    PENDING_RETRY,
    FAILED,
}

// ============================================================================
// Official ZRA Smart Invoice VSDC Wire Request / Response Payloads
// ============================================================================

@Serializable
data class ZraVsdcInitRequest(
    val tpin: String,
    val bhfId: String,
    val dvcSrlNo: String,
)

@Serializable
data class ZraVsdcInitData(
    val info: ZraVsdcDeviceInfo? = null,
)

@Serializable
data class ZraVsdcDeviceInfo(
    val tpin: String,
    val bhfId: String,
    val dvcSrlNo: String,
    val sdcId: String,
    val mrcNo: String,
    val cmcKey: String,
    val lastSaleInvcNo: Long = 0L,
    val lastSaleRcptNo: Long = 0L,
)

@Serializable
data class ZraVsdcInitResponse(
    val resultCd: String,
    val resultMsg: String,
    val resultDt: String,
    val data: ZraVsdcInitData? = null,
)

@Serializable
data class ZraVsdcSaleItem(
    val itemSeq: Int,
    val itemCd: String,
    val itemClsCd: String = "99011000",
    val itemNm: String,
    val pkgUnitCd: String = "NT",
    val pkg: Double = 1.0,
    val qtyUnitCd: String = "U",
    val qty: Double = 1.0,
    val prc: Double,
    val splyAmt: Double,
    val dcRt: Double = 0.0,
    val dcAmt: Double = 0.0,
    val vatCatCd: String = "A",
    val vatTaxblAmt: Double,
    val vatAmt: Double,
    val totAmt: Double,
)

@Serializable
data class ZraVsdcSaveSalesRequest(
    val tpin: String,
    val bhfId: String,
    val orgInvcNo: Long = 0L,
    val cisInvcNo: String,
    val custTpin: String? = null,
    val custNm: String = "Walk-in Customer",
    val salesTyCd: String = "N",
    val rcptTyCd: String = "S",
    val pmtTyCd: String = "06",
    val salesSttsCd: String = "02",
    val cfmDt: String,
    val salesDt: String,
    val totItemCnt: Int,
    val taxblAmtA: Double = 0.0,
    val taxblAmtB: Double = 0.0,
    val taxblAmtC1: Double = 0.0,
    val taxblAmtC2: Double = 0.0,
    val taxblAmtC3: Double = 0.0,
    val taxblAmtD: Double = 0.0,
    val taxblAmtE: Double = 0.0,
    val taxRtA: Double = 16.0,
    val taxRtB: Double = 16.0,
    val taxRtC1: Double = 0.0,
    val taxRtC2: Double = 0.0,
    val taxRtC3: Double = 0.0,
    val taxRtD: Double = 0.0,
    val taxRtE: Double = 0.0,
    val taxAmtA: Double = 0.0,
    val taxAmtB: Double = 0.0,
    val taxAmtC1: Double = 0.0,
    val taxAmtC2: Double = 0.0,
    val taxAmtC3: Double = 0.0,
    val taxAmtD: Double = 0.0,
    val taxAmtE: Double = 0.0,
    val totTaxblAmt: Double,
    val totTaxAmt: Double,
    val totAmt: Double,
    val rfdRsnCd: String? = null,
    val currencyTyCd: String = CooperPayConstants.DEFAULT_CURRENCY,
    val exchangeRt: Double = 1.0,
    val regrId: String = "cooperpay",
    val regrNm: String = "Cooper Pay Gateway",
    val modrId: String = "cooperpay",
    val modrNm: String = "Cooper Pay Gateway",
    val itemList: List<ZraVsdcSaleItem>,
)

@Serializable
data class ZraVsdcSaveSalesData(
    val rcptNo: Long,
    val totRcptNo: Long = rcptNo,
    val intrlData: String,
    val rcptSign: String,
    val vsdcRcptPbctDate: String,
    val sdcId: String,
    val mrcNo: String,
    val qrCodeUrl: String,
)

@Serializable
data class ZraVsdcSaveSalesResponse(
    val resultCd: String,
    val resultMsg: String,
    val resultDt: String,
    val data: ZraVsdcSaveSalesData? = null,
)

// ============================================================================
// Cooper Pay Merchant-Facing ZRA Smart Invoice Management DTOs
// ============================================================================

@Serializable
data class InitializeZraDeviceRequest(
    val bhfId: String? = null,
    val dvcSrlNo: String? = null,
    val vsdcBaseUrl: String? = null,
    val vsdcMode: ZraVsdcMode = ZraVsdcMode.SANDBOX_SIMULATOR,
)

@Serializable
data class ZraBranchDeviceDto(
    val accountId: String,
    val merchantId: String,
    val tpin: String,
    val bhfId: String,
    val dvcSrlNo: String,
    val vsdcMode: ZraVsdcMode,
    val vsdcBaseUrl: String,
    val sdcId: String? = null,
    val mrcNo: String? = null,
    val cmcKeyMasked: String? = null,
    val initialized: Boolean,
    val lastInvcNo: Long,
    val lastRcptNo: Long,
    val initializedAt: String? = null,
    val updatedAt: String,
)

@Serializable
data class ZraInvoiceLineInput(
    val itemCode: String = "CP-SRV-001",
    val itemClassCode: String = "99011000",
    val itemName: String,
    val quantity: Double = 1.0,
    val unitPriceTaxInclusive: Double,
    val taxCategory: ZraTaxCategory = ZraTaxCategory.A,
)

@Serializable
data class SubmitManualZraInvoiceRequest(
    val sourcePaymentRef: String? = null,
    val customerTpin: String? = null,
    val customerName: String = "Walk-in Customer",
    val currency: String = CooperPayConstants.DEFAULT_CURRENCY,
    val exchangeRate: Double = 1.0,
    val paymentType: ZraPaymentTypeCode = ZraPaymentTypeCode.MOBILE_MONEY,
    val items: List<ZraInvoiceLineInput>,
)

@Serializable
data class SubmitZraCreditNoteRequest(
    val refundAmount: Double? = null,
    val reason: ZraCreditNoteReasonCode = ZraCreditNoteReasonCode.REFUND,
    val sourceRefundRef: String? = null,
)

@Serializable
data class ZraFiscalInvoiceDto(
    val id: String,
    val accountId: String,
    val cisInvcNo: String,
    val invoiceSeqNo: Long,
    val orgCisInvcNo: String? = null,
    val sourcePaymentRef: String? = null,
    val rcptTyCd: String,
    val tpin: String,
    val bhfId: String,
    val sdcId: String? = null,
    val mrcNo: String? = null,
    val rcptNo: Long? = null,
    val totRcptNo: Long? = null,
    val intrlData: String? = null,
    val rcptSign: String? = null,
    val vsdcRcptPbctDate: String? = null,
    val qrCodeUrl: String? = null,
    val currency: String,
    val totTaxblAmt: Double,
    val totTaxAmt: Double,
    val totAmt: Double,
    val vatCatCd: String,
    val pmtTyCd: String,
    val fiscalStatus: ZraFiscalStatus,
    val attemptCount: Int,
    val lastError: String? = null,
    val vsdcRequestJson: String? = null,
    val vsdcResponseJson: String? = null,
    val createdAt: String,
    val updatedAt: String,
) {
    fun toFiscalReceiptDto(): ZraFiscalReceiptDto = ZraFiscalReceiptDto(
        receiptNumber = rcptNo?.let { "ZRA-SI-$it" } ?: cisInvcNo,
        fiscalCode = rcptSign ?: "PENDING-$cisInvcNo",
        tpin = tpin,
        branchId = bhfId,
        qrVerificationUrl = qrCodeUrl ?: "https://sandbox-vsdc.zra.org.zm/verify/$cisInvcNo",
        issuedAt = updatedAt,
        cisInvcNo = cisInvcNo,
        rcptNo = rcptNo,
        sdcId = sdcId,
        mrcNo = mrcNo,
        intrlData = intrlData,
        rcptSign = rcptSign,
        vsdcRcptPbctDate = vsdcRcptPbctDate,
        totTaxblAmt = totTaxblAmt,
        totTaxAmt = totTaxAmt,
        totAmt = totAmt,
        vatCatCd = vatCatCd,
        fiscalStatus = fiscalStatus.name,
    )
}

@Serializable
data class ZraRetrySummaryResponse(
    val attempted: Int,
    val fiscalizedNow: Int,
    val stillPending: Int,
    val invoices: List<ZraFiscalInvoiceDto>,
)

@Serializable
data class ZraTaxCategoryDescriptor(
    val code: String,
    val ratePercent: Double,
    val label: String,
)

@Serializable
data class ZraReferenceCatalogResponse(
    val authority: String = "Zambia Revenue Authority (ZRA) Smart Invoice VSDC/OSCU",
    val taxCategories: List<ZraTaxCategoryDescriptor> = ZraTaxCategory.entries.map {
        ZraTaxCategoryDescriptor(it.code, it.ratePercent, it.label)
    },
    val paymentTypeCodes: Map<String, String> = ZraPaymentTypeCode.entries.associate { it.code to it.label },
    val receiptTypeCodes: Map<String, String> = ZraReceiptTypeCode.entries.associate { it.code to it.label },
    val creditNoteReasonCodes: Map<String, String> = ZraCreditNoteReasonCode.entries.associate { it.code to it.label },
)

/**
 * Exact BigDecimal Zambian VAT tax-inclusive computation utility for ZRA Smart Invoice line items.
 */
object ZraTaxCalculator {

    data class ComputedLineTax(
        val totalAmount: Double,
        val taxableAmount: Double,
        val taxAmount: Double,
    )

    fun computeTaxInclusive(totalAmount: Double, category: ZraTaxCategory): ComputedLineTax {
        val totalBd = BigDecimal.valueOf(totalAmount).setScale(2, RoundingMode.HALF_UP)
        val rateBd = BigDecimal.valueOf(category.ratePercent)
        if (rateBd.compareTo(BigDecimal.ZERO) == 0) {
            return ComputedLineTax(
                totalAmount = totalBd.toDouble(),
                taxableAmount = totalBd.toDouble(),
                taxAmount = 0.0,
            )
        }
        val divisor = BigDecimal.ONE.add(rateBd.divide(BigDecimal(100), 6, RoundingMode.HALF_UP))
        val taxableBd = totalBd.divide(divisor, 2, RoundingMode.HALF_UP)
        val taxBd = totalBd.subtract(taxableBd).setScale(2, RoundingMode.HALF_UP)
        return ComputedLineTax(
            totalAmount = totalBd.toDouble(),
            taxableAmount = taxableBd.toDouble(),
            taxAmount = taxBd.toDouble(),
        )
    }

    fun round2(value: Double): Double =
        BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble()
}
