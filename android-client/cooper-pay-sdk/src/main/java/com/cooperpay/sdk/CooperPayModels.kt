package com.cooperpay.sdk

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class CooperPayConfig(
    val baseUrl: String = "http://10.0.2.2:8080",
    val publicKey: String = "cp_sbx_pk_cooperdemo000000000000000000000001",
    val secretKey: String = "cp_sbx_sk_cooperdemo000000000000000000000000000000000000000000000000000001",
    val adminApiKey: String = "cooper-pay-dev-admin-key",
)

@Serializable
data class CooperPayFieldError(
    val field: String = "",
    val code: String = "",
    val message: String = "",
)

@Serializable
data class CooperPayEnvelope<T>(
    val status: String = "",
    val httpStatus: Int = 200,
    val code: String = "",
    val message: String = "",
    val data: T? = null,
    val errors: List<CooperPayFieldError> = emptyList(),
)

@Serializable
data class ZraFiscalReceipt(
    val receiptNumber: String = "",
    val fiscalCode: String = "",
    val tpin: String = "",
    val branchId: String = "000",
    val qrVerificationUrl: String = "",
    val issuedAt: String = "",
    val cisInvcNo: String? = null,
    val rcptNo: Long? = null,
    val sdcId: String? = null,
    val totTaxAmt: Double? = null,
    val totAmt: Double? = null,
    val vatCatCd: String? = null,
    val fiscalStatus: String = "FISCALIZED",
)

@Serializable
data class CollectionAck(
    @SerialName("internal_reference") val internalReference: String,
    @SerialName("merchant_reference") val merchantReference: String,
    @SerialName("payment_url") val paymentUrl: String? = null,
    @SerialName("transaction_status") val transactionStatus: String = "PENDING",
    @SerialName("request_amount") val requestAmount: Double = 0.0,
    @SerialName("transaction_charge") val transactionCharge: Double = 0.0,
    @SerialName("transaction_amount") val transactionAmount: Double = 0.0,
    @SerialName("prn") val prn: String? = null,
    @SerialName("prn_status") val prnStatus: String? = null,
)

@Serializable
data class CollectionRecord(
    val id: Long = 0,
    @SerialName("merchant_reference") val merchantReference: String = "",
    @SerialName("internal_reference") val internalReference: String = "",
    @SerialName("transaction_currency") val transactionCurrency: String = "ZMW",
    @SerialName("transaction_amount") val transactionAmount: Double = 0.0,
    @SerialName("transaction_charge") val transactionCharge: Double = 0.0,
    @SerialName("institution_name") val institutionName: String = "",
    @SerialName("provider_code") val providerCode: String = "",
    @SerialName("prn") val prn: String? = null,
    @SerialName("prn_status") val prnStatus: String? = null,
    @SerialName("transaction_status") val transactionStatus: String = "",
    @SerialName("status_message") val statusMessage: String = "",
    @SerialName("zra_fiscal_receipt") val zraFiscalReceipt: ZraFiscalReceipt? = null,
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class PrnLookupResult(
    val prn: String,
    val status: String,
    val eligible: Boolean,
    val authority: String = "",
    val taxpayerName: String? = null,
    val message: String = "",
)

@Serializable
data class NextAction(
    val type: String,
    val challengeId: String,
    val title: String = "",
    val instructions: String = "",
    val sandboxHint: String? = null,
    val bankAccountName: String? = null,
    val bankAccountNumber: String? = null,
    val bankRoutingCode: String? = null,
    val bankReference: String? = null,
)

@Serializable
data class PaymentMethodSummary(
    val type: String = "",
    val displayLabel: String = "",
)

@Serializable
data class PaymentIntentRecord(
    val id: String,
    val clientSecret: String = "",
    val amountMinor: Long = 0,
    val currency: String = "ZMW",
    val status: String = "",
    val amountCapturedMinor: Long = 0,
    val amountRefundedMinor: Long = 0,
    val description: String? = null,
    val customerName: String? = null,
    val paymentMethod: PaymentMethodSummary? = null,
    val nextAction: NextAction? = null,
    val failureMessage: String? = null,
    val zraFiscalReceipt: ZraFiscalReceipt? = null,
    val createdAt: String = "",
)

@Serializable
data class RefundRecord(
    val id: String,
    val paymentIntentId: String,
    val amountMinor: Long,
    val currency: String,
    val status: String,
    val reason: String,
    val zraCreditNoteNumber: String? = null,
)

@Serializable
data class TransactionLedger(
    val intents: List<PaymentIntentRecord> = emptyList(),
    val refunds: List<RefundRecord> = emptyList(),
)

@Serializable
data class MerchantWallet(
    @SerialName("available_balance") val availableBalance: Double = 0.0,
    @SerialName("actual_balance") val actualBalance: Double = 0.0,
    @SerialName("currency") val currency: String = "ZMW",
    @SerialName("uncleared_balance") val unclearedBalance: Double = 0.0,
    @SerialName("reserve_balance") val reserveBalance: Double = 0.0,
    @SerialName("wallet_type") val walletType: String = "MERCHANT_COLLECTION",
)

@Serializable
data class WalletBalancesPayload(
    @SerialName("merchant_wallets") val merchantWallets: List<MerchantWallet> = emptyList(),
)

@Serializable
data class MerchantSummary(
    val id: String,
    val merchantCode: String,
    val businessName: String,
    val businessType: String,
    val zraTpin: String,
    val contactFullName: String,
    val contactEmail: String,
    val contactPhone: String,
    val status: String,
    val smartInvoiceEnabled: Boolean = false,
    val accountCount: Int = 0,
)

@Serializable
data class MerchantAccount(
    val id: String,
    val accountCode: String,
    val accountName: String,
    val channelType: String,
    val zraBranchId: String = "000",
    val smartInvoiceEnabled: Boolean = false,
    val active: Boolean = true,
)

@Serializable
data class ApiCredentialSummary(
    val id: String,
    val accountId: String,
    val environment: String,
    val publicKey: String,
    val signingKey: String,
    val status: String,
)

@Serializable
data class MerchantProfile(
    val id: String,
    val merchantCode: String,
    val businessName: String,
    val zraTpin: String,
    val contactFullName: String,
    val contactEmail: String,
    val contactPhone: String,
    val status: String,
    val accounts: List<MerchantAccount> = emptyList(),
    val credentials: List<ApiCredentialSummary> = emptyList(),
)

@Serializable
data class ProvisionedKeys(
    val environment: String,
    val publicKey: String,
    val signingKey: String,
    val secretKey: String? = null,
)

@Serializable
data class ZraDeviceStatus(
    val tpin: String,
    val bhfId: String,
    val dvcSrlNo: String,
    val vsdcMode: String,
    val sdcId: String? = null,
    val initialized: Boolean = false,
    val lastInvcNo: Long = 0,
    val lastRcptNo: Long = 0,
)

@Serializable
data class ZraInvoiceRecord(
    val id: String,
    val cisInvcNo: String,
    val rcptTyCd: String,
    val tpin: String,
    val bhfId: String,
    val sdcId: String? = null,
    val rcptNo: Long? = null,
    val rcptSign: String? = null,
    val qrCodeUrl: String? = null,
    val currency: String = "ZMW",
    val totTaxAmt: Double = 0.0,
    val totAmt: Double = 0.0,
    val vatCatCd: String = "A",
    val fiscalStatus: String = "FISCALIZED",
    val updatedAt: String = "",
)

@Serializable
data class RegisterMerchantPayload(
    val businessName: String,
    val tradingName: String? = null,
    val businessType: String = "LIMITED_COMPANY",
    val pacraRegistrationNumber: String? = null,
    val zraTpin: String,
    val contactFullName: String,
    val contactEmail: String,
    val contactPhone: String,
    val physicalAddress: String,
    val province: String,
    val district: String,
    val defaultAccountName: String,
    val defaultChannelType: String = "MOBILE_APP",
    val requestedPaymentChannels: List<String> = listOf(
        "MTN_MOMO_ZM",
        "AIRTEL_MONEY_ZM",
        "ZAMTEL_KWACHA",
        "VISA_CARD",
        "MASTERCARD",
        "BANK_TRANSFER_NFS",
    ),
    val zraSmartInvoice: ZraSmartInvoiceInput = ZraSmartInvoiceInput(),
)

@Serializable
data class ZraSmartInvoiceInput(
    val enabled: Boolean = true,
    val bhfId: String = "000",
    val dvcSrlNo: String? = "ZRA-VSDC-MOBILE-001",
    val vatRegistered: Boolean = true,
)

sealed interface CooperPayCheckoutResult {
    data class Succeeded(
        val reference: String,
        val amountDisplay: String,
        val methodLabel: String,
        val zraReceipt: ZraFiscalReceipt?,
    ) : CooperPayCheckoutResult

    data class Failed(val message: String) : CooperPayCheckoutResult
    data object Canceled : CooperPayCheckoutResult
}
