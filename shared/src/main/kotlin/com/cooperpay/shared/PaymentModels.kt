package com.cooperpay.shared

import kotlinx.serialization.Serializable

@Serializable
enum class PaymentMethodType(val displayName: String) {
    CARD("Card"),
    MOBILE_MONEY("Mobile Money"),
    BANK_TRANSFER("Bank Transfer"),
    DIGITAL_WALLET("Digital Wallet"),
}

@Serializable
enum class MobileMoneyProvider(
    val displayName: String,
    val channel: PaymentChannel,
    val ussdCode: String,
) {
    MTN_MOMO_ZM("MTN MoMo ZM", PaymentChannel.MTN_MOMO_ZM, "*115#"),
    AIRTEL_MONEY_ZM("Airtel Money ZM", PaymentChannel.AIRTEL_MONEY_ZM, "*115#"),
    ZAMTEL_KWACHA("Zamtel Kwacha", PaymentChannel.ZAMTEL_KWACHA, "*344#"),
}

@Serializable
enum class BankTransferRail(val displayName: String, val settlementHint: String) {
    ZAMBIA_NFS_INSTANT("Zambia NFS Instant EFT", "Instant settlement via Zambia National Financial Switch"),
    ACH("ACH Bank Transfer", "US ACH clearing network (sandbox instant)"),
    SEPA("SEPA Instant", "Eurozone instant bank transfer"),
    FASTER_PAYMENTS("UK Faster Payments", "UK domestic instant bank transfer"),
}

@Serializable
enum class DigitalWalletProvider(val displayName: String) {
    COOPER_WALLET("Cooper Wallet"),
    GOOGLE_PAY("Google Pay"),
    APPLE_PAY("Apple Pay"),
}

@Serializable
enum class CaptureMethod {
    AUTOMATIC,
    MANUAL,
}

@Serializable
enum class PaymentIntentStatus {
    REQUIRES_PAYMENT_METHOD,
    REQUIRES_CONFIRMATION,
    REQUIRES_ACTION,
    PROCESSING,
    REQUIRES_CAPTURE,
    SUCCEEDED,
    FAILED,
    CANCELED,
}

@Serializable
enum class NextActionType {
    THREE_DS_CHALLENGE,
    MOBILE_MONEY_PROMPT,
    BANK_TRANSFER_INSTRUCTIONS,
    WALLET_AUTHORIZATION,
}

@Serializable
data class NextActionDto(
    val type: NextActionType,
    val challengeId: String,
    val title: String,
    val instructions: String,
    val sandboxHint: String? = null,
    val acsUrl: String? = null,
    val ussdCode: String? = null,
    val bankAccountName: String? = null,
    val bankAccountNumber: String? = null,
    val bankRoutingCode: String? = null,
    val bankReference: String? = null,
    val expiresAt: String? = null,
)

@Serializable
data class PaymentMethodSummaryDto(
    val type: PaymentMethodType,
    val displayLabel: String,
    val cardBrand: CardBrand? = null,
    val cardLast4: String? = null,
    val cardExpiryMonth: Int? = null,
    val cardExpiryYear: Int? = null,
    val cardholderName: String? = null,
    val mobileMoneyProvider: MobileMoneyProvider? = null,
    val maskedPhoneNumber: String? = null,
    val bankTransferRail: BankTransferRail? = null,
    val bankName: String? = null,
    val bankAccountLast4: String? = null,
    val walletProvider: DigitalWalletProvider? = null,
    val walletHandle: String? = null,
)

@Serializable
data class TokenizeCardRequest(
    val cardNumber: String,
    val expiryMonth: Int,
    val expiryYear: Int,
    val cvc: String,
    val cardholderName: String? = null,
)

@Serializable
data class TokenizeMobileMoneyRequest(
    val provider: MobileMoneyProvider,
    val phoneNumber: String,
    val accountHolderName: String? = null,
)

@Serializable
data class TokenizeBankTransferRequest(
    val rail: BankTransferRail = BankTransferRail.ZAMBIA_NFS_INSTANT,
    val bankName: String = "Zanaco Bank Zambia",
    val accountHolderName: String,
    val accountNumber: String? = null,
)

@Serializable
data class TokenizeWalletRequest(
    val provider: DigitalWalletProvider,
    val walletHandle: String,
)

@Serializable
data class TokenizePaymentMethodRequest(
    val type: PaymentMethodType,
    val card: TokenizeCardRequest? = null,
    val mobileMoney: TokenizeMobileMoneyRequest? = null,
    val bankTransfer: TokenizeBankTransferRequest? = null,
    val wallet: TokenizeWalletRequest? = null,
    val reusable: Boolean = false,
)

@Serializable
data class PaymentTokenDto(
    val id: String,
    val type: PaymentMethodType,
    val environment: EnvironmentMode,
    val summary: PaymentMethodSummaryDto,
    val reusable: Boolean = false,
    val used: Boolean = false,
    val createdAt: String,
)

@Serializable
data class ZraFiscalReceiptDto(
    val receiptNumber: String,
    val fiscalCode: String,
    val tpin: String,
    val branchId: String,
    val qrVerificationUrl: String,
    val issuedAt: String,
    val cisInvcNo: String? = null,
    val rcptNo: Long? = null,
    val sdcId: String? = null,
    val mrcNo: String? = null,
    val intrlData: String? = null,
    val rcptSign: String? = null,
    val vsdcRcptPbctDate: String? = null,
    val totTaxblAmt: Double? = null,
    val totTaxAmt: Double? = null,
    val totAmt: Double? = null,
    val vatCatCd: String? = null,
    val fiscalStatus: String = "FISCALIZED",
)

@Serializable
data class CreatePaymentIntentRequest(
    val amountMinor: Long,
    val currency: String = CooperPayConstants.DEFAULT_CURRENCY,
    val captureMethod: CaptureMethod = CaptureMethod.AUTOMATIC,
    val description: String? = null,
    val customerEmail: String? = null,
    val customerName: String? = null,
    val paymentTokenId: String? = null,
    val confirm: Boolean = false,
    val metadata: Map<String, String> = emptyMap(),
)

@Serializable
data class ConfirmPaymentIntentRequest(
    val clientSecret: String? = null,
    val paymentTokenId: String? = null,
    val paymentMethod: TokenizePaymentMethodRequest? = null,
    val returnUrl: String? = null,
)

@Serializable
data class CompletePaymentActionRequest(
    val clientSecret: String? = null,
    val challengeId: String? = null,
    val otpOrPin: String? = null,
    val approved: Boolean = true,
)

@Serializable
data class CapturePaymentIntentRequest(
    val amountToCaptureMinor: Long? = null,
)

@Serializable
data class CancelPaymentIntentRequest(
    val reason: String? = null,
)

@Serializable
data class PaymentIntentDto(
    val id: String,
    val clientSecret: String,
    val merchantId: String,
    val accountId: String,
    val environment: EnvironmentMode,
    val amountMinor: Long,
    val currency: String,
    val captureMethod: CaptureMethod,
    val status: PaymentIntentStatus,
    val amountAuthorizedMinor: Long = 0,
    val amountCapturedMinor: Long = 0,
    val amountRefundedMinor: Long = 0,
    val description: String? = null,
    val customerEmail: String? = null,
    val customerName: String? = null,
    val paymentTokenId: String? = null,
    val paymentMethod: PaymentMethodSummaryDto? = null,
    val nextAction: NextActionDto? = null,
    val failureCode: String? = null,
    val failureMessage: String? = null,
    val idempotencyKey: String? = null,
    val zraFiscalReceipt: ZraFiscalReceiptDto? = null,
    val metadata: Map<String, String> = emptyMap(),
    val createdAt: String,
    val updatedAt: String,
) {
    val refundableAmountMinor: Long
        get() = (amountCapturedMinor - amountRefundedMinor).coerceAtLeast(0L)

    val canCapture: Boolean
        get() = status == PaymentIntentStatus.REQUIRES_CAPTURE && amountAuthorizedMinor > 0L

    val canCancel: Boolean
        get() = status in setOf(
            PaymentIntentStatus.REQUIRES_PAYMENT_METHOD,
            PaymentIntentStatus.REQUIRES_CONFIRMATION,
            PaymentIntentStatus.REQUIRES_ACTION,
            PaymentIntentStatus.REQUIRES_CAPTURE,
        )

    val canRefund: Boolean
        get() = status == PaymentIntentStatus.SUCCEEDED && refundableAmountMinor > 0L
}

@Serializable
enum class RefundStatus {
    PENDING,
    SUCCEEDED,
    FAILED,
}

@Serializable
enum class RefundReason(val displayName: String) {
    REQUESTED_BY_CUSTOMER("Requested by customer"),
    DUPLICATE("Duplicate charge"),
    FRAUDULENT("Fraudulent transaction"),
    MERCHANT_ADJUSTMENT("Merchant adjustment"),
}

@Serializable
data class CreateRefundRequest(
    val paymentIntentId: String,
    val amountMinor: Long? = null,
    val reason: RefundReason = RefundReason.REQUESTED_BY_CUSTOMER,
    val notes: String? = null,
)

@Serializable
data class RefundDto(
    val id: String,
    val paymentIntentId: String,
    val merchantId: String,
    val accountId: String,
    val amountMinor: Long,
    val currency: String,
    val status: RefundStatus,
    val reason: RefundReason,
    val notes: String? = null,
    val zraCreditNoteNumber: String? = null,
    val createdAt: String,
)

@Serializable
enum class TransactionEntryType {
    PAYMENT,
    CAPTURE,
    VOID,
    REFUND,
}

@Serializable
data class TransactionLedgerItemDto(
    val id: String,
    val entryType: TransactionEntryType,
    val paymentIntentId: String,
    val refundId: String? = null,
    val amountMinor: Long,
    val currency: String,
    val status: String,
    val paymentMethodLabel: String,
    val paymentMethodType: PaymentMethodType? = null,
    val description: String? = null,
    val customerEmail: String? = null,
    val createdAt: String,
)

@Serializable
data class TransactionSummaryStatsDto(
    val totalIntents: Int,
    val succeededCount: Int,
    val requiresCaptureCount: Int,
    val failedCount: Int,
    val canceledCount: Int,
    val totalCapturedMinorByCurrency: Map<String, Long>,
    val totalAuthorizedHoldMinorByCurrency: Map<String, Long>,
    val totalRefundedMinorByCurrency: Map<String, Long>,
)

@Serializable
data class TransactionListResponse(
    val stats: TransactionSummaryStatsDto,
    val intents: List<PaymentIntentDto>,
    val refunds: List<RefundDto>,
    val ledger: List<TransactionLedgerItemDto>,
)

@Serializable
enum class WebhookEventType(val eventName: String) {
    PAYMENT_INTENT_CREATED("payment_intent.created"),
    PAYMENT_INTENT_REQUIRES_ACTION("payment_intent.requires_action"),
    PAYMENT_INTENT_AUTHORIZED("payment_intent.authorized"),
    PAYMENT_INTENT_SUCCEEDED("payment_intent.succeeded"),
    PAYMENT_INTENT_FAILED("payment_intent.failed"),
    PAYMENT_INTENT_CANCELED("payment_intent.canceled"),
    CHARGE_CAPTURED("charge.captured"),
    REFUND_CREATED("refund.created"),
    REFUND_SUCCEEDED("refund.succeeded"),
}

@Serializable
data class CreateWebhookEndpointRequest(
    val url: String,
    val description: String? = null,
    val enabledEvents: List<WebhookEventType> = WebhookEventType.entries,
)

@Serializable
data class WebhookEndpointDto(
    val id: String,
    val merchantId: String,
    val accountId: String,
    val url: String,
    val description: String? = null,
    val signingSecret: String,
    val enabledEvents: List<WebhookEventType>,
    val active: Boolean = true,
    val createdAt: String,
)

@Serializable
data class WebhookDeliveryDto(
    val id: String,
    val eventId: String,
    val endpointId: String,
    val targetUrl: String,
    val signatureHeader: String,
    val delivered: Boolean,
    val responseStatusCode: Int? = null,
    val responseSummary: String,
    val attemptNumber: Int = 1,
    val attemptedAt: String,
)

@Serializable
data class WebhookEventDto(
    val id: String,
    val type: WebhookEventType,
    val eventName: String,
    val resourceId: String,
    val payloadJson: String,
    val signatureHeader: String,
    val createdAt: String,
    val deliveries: List<WebhookDeliveryDto> = emptyList(),
)

@Serializable
data class SandboxTestCardDto(
    val label: String,
    val brand: CardBrand,
    val cardNumber: String,
    val expiryMonth: Int,
    val expiryYear: Int,
    val cvc: String,
    val expectedOutcome: String,
)

@Serializable
data class SandboxTestMobileMoneyDto(
    val label: String,
    val provider: MobileMoneyProvider,
    val phoneNumber: String,
    val expectedOutcome: String,
)

@Serializable
data class SandboxCatalogResponse(
    val environment: EnvironmentMode = EnvironmentMode.SANDBOX,
    val demoMerchantName: String = CooperPayConstants.SANDBOX_DEMO_MERCHANT_NAME,
    val demoPublicKey: String = CooperPayConstants.SANDBOX_DEMO_PUBLIC_KEY,
    val demoSigningKey: String = CooperPayConstants.SANDBOX_DEMO_SIGNING_KEY,
    val threeDsSuccessOtp: String = SandboxTestCatalog.THREE_DS_APPROVE_OTP,
    val threeDsFailOtp: String = SandboxTestCatalog.THREE_DS_FAIL_OTP,
    val mobileMoneySuccessPin: String = SandboxTestCatalog.MOBILE_MONEY_APPROVE_PIN,
    val testCards: List<SandboxTestCardDto> = SandboxTestCatalog.testCards,
    val testMobileMoneyNumbers: List<SandboxTestMobileMoneyDto> = SandboxTestCatalog.testMobileMoneyNumbers,
)
