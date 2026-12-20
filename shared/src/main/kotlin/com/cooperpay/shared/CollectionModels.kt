package com.cooperpay.shared

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class CollectionStatus {
    PENDING,
    AWAITING_CARD_CHECKOUT,
    PROCESSING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

@Serializable
enum class PrnValidationStatus {
    ELIGIBLE,
    INVALID,
    EXPIRED,
    ALREADY_PAID,
}

/**
 * Request payload for `POST /collections/initialize` and `POST /v1/collections/initialize`.
 * Supports both 2-step confirmation (`require_confirmation = true`, default) and
 * 1-step direct execution (`require_confirmation = false`).
 */
@Serializable
data class InitializeCollectionRequest(
    @SerialName("merchant_reference")
    val merchantReference: String = "auto",
    @SerialName("transaction_method")
    val transactionMethod: String,
    @SerialName("currency")
    val currency: String = CooperPayConstants.DEFAULT_CURRENCY,
    @SerialName("amount")
    val amount: Double,
    @SerialName("provider_code")
    val providerCode: String,
    @SerialName("msisdn")
    val msisdn: String? = null,
    @SerialName("customer_name")
    val customerName: String? = null,
    @SerialName("customer_email")
    val customerEmail: String? = null,
    @SerialName("description")
    val description: String? = null,
    @SerialName("charge_customer")
    val chargeCustomer: Boolean = false,
    @SerialName("require_confirmation")
    val requireConfirmation: Boolean = true,
    @SerialName("redirect_url")
    val redirectUrl: String? = null,
)

/**
 * Request payload for `POST /collections/confirm` and `POST /v1/collections/confirm`.
 */
@Serializable
data class ConfirmCollectionRequest(
    @SerialName("internal_reference")
    val internalReference: String,
)

/**
 * Request payload for `POST /collections/collect-for-payment` and `POST /v1/collections/collect-for-payment`.
 * Validates a government/tax PRN before pulling funds, then automatically settles the PRN upon collection.
 */
@Serializable
data class CollectForPaymentRequest(
    @SerialName("prn")
    val prn: String,
    @SerialName("merchant_reference")
    val merchantReference: String = "auto",
    @SerialName("transaction_method")
    val transactionMethod: String,
    @SerialName("currency")
    val currency: String = CooperPayConstants.DEFAULT_CURRENCY,
    @SerialName("amount")
    val amount: Double,
    @SerialName("provider_code")
    val providerCode: String,
    @SerialName("msisdn")
    val msisdn: String? = null,
    @SerialName("customer_name")
    val customerName: String? = null,
    @SerialName("customer_email")
    val customerEmail: String? = null,
    @SerialName("description")
    val description: String? = null,
    @SerialName("charge_customer")
    val chargeCustomer: Boolean = false,
    @SerialName("require_confirmation")
    val requireConfirmation: Boolean = false,
    @SerialName("redirect_url")
    val redirectUrl: String? = null,
)

/**
 * Acknowledgment returned on HTTP `202 Accepted` for initialize, confirm, and collect-for-payment.
 */
@Serializable
data class CollectionAckResponse(
    @SerialName("internal_reference")
    val internalReference: String,
    @SerialName("merchant_reference")
    val merchantReference: String,
    @SerialName("payment_url")
    val paymentUrl: String? = null,
    @SerialName("transaction_status")
    val transactionStatus: CollectionStatus = CollectionStatus.PENDING,
    @SerialName("request_amount")
    val requestAmount: Double? = null,
    @SerialName("transaction_charge")
    val transactionCharge: Double? = null,
    @SerialName("transaction_amount")
    val transactionAmount: Double? = null,
    @SerialName("total_credit")
    val totalCredit: Double? = null,
    @SerialName("charge_customer")
    val chargeCustomer: Boolean? = null,
    @SerialName("prn")
    val prn: String? = null,
    @SerialName("prn_status")
    val prnStatus: PrnValidationStatus? = null,
)

/**
 * Full collection transaction record (also used for merchant inspection & status lookup).
 */
@Serializable
data class CollectionTransactionDto(
    val id: Long,
    @SerialName("merchant_reference")
    val merchantReference: String,
    @SerialName("internal_reference")
    val internalReference: String,
    @SerialName("transaction_type")
    val transactionType: String,
    @SerialName("transaction_method")
    val transactionMethod: TransactionMethod,
    @SerialName("request_currency")
    val requestCurrency: String,
    @SerialName("request_amount")
    val requestAmount: Double,
    @SerialName("transaction_currency")
    val transactionCurrency: String,
    @SerialName("transaction_amount")
    val transactionAmount: Double,
    @SerialName("transaction_charge")
    val transactionCharge: Double,
    @SerialName("charge_customer")
    val chargeCustomer: Boolean,
    @SerialName("total_credit")
    val totalCredit: Double,
    @SerialName("provider_code")
    val providerCode: String,
    @SerialName("institution_name")
    val institutionName: String,
    @SerialName("transaction_account")
    val transactionAccount: String? = null,
    @SerialName("customer_name")
    val customerName: String? = null,
    @SerialName("customer_email")
    val customerEmail: String? = null,
    val description: String? = null,
    @SerialName("redirect_url")
    val redirectUrl: String? = null,
    @SerialName("payment_url")
    val paymentUrl: String? = null,
    @SerialName("prn")
    val prn: String? = null,
    @SerialName("prn_status")
    val prnStatus: PrnValidationStatus? = null,
    @SerialName("transaction_status")
    val transactionStatus: CollectionStatus,
    @SerialName("status_message")
    val statusMessage: String,
    @SerialName("zra_fiscal_receipt")
    val zraFiscalReceipt: ZraFiscalReceiptDto? = null,
    @SerialName("created_at")
    val createdAt: String,
    @SerialName("updated_at")
    val updatedAt: String,
)

/**
 * Standard Cooper Pay asynchronous callback payload matching GovBill/GovNet webhook schema:
 * - Collection events: `transaction.charges`, `transaction.completed`, `transaction.failed`, `transaction.cancelled`
 * - Service Payment (PRN) events: `payment.completed`, `payment.failed` (with `transaction_type = "SERVICE_PAYMENT"` and `account_number = <prn>`)
 */
@Serializable
data class CooperPayCallbackPayload(
    @SerialName("id")
    val id: Long,
    @SerialName("merchant_reference")
    val merchantReference: String,
    @SerialName("internal_reference")
    val internalReference: String,
    @SerialName("transaction_type")
    val transactionType: String,
    @SerialName("request_currency")
    val requestCurrency: String,
    @SerialName("request_amount")
    val requestAmount: Double,
    @SerialName("transaction_currency")
    val transactionCurrency: String,
    @SerialName("transaction_amount")
    val transactionAmount: Double,
    @SerialName("transaction_charge")
    val transactionCharge: Double,
    @SerialName("charge_customer")
    val chargeCustomer: Boolean,
    @SerialName("provider_code")
    val providerCode: String,
    @SerialName("transaction_status")
    val transactionStatus: String,
    @SerialName("status_message")
    val statusMessage: String,
    @SerialName("transaction_account")
    val transactionAccount: String? = null,
    @SerialName("account_number")
    val accountNumber: String? = null,
    @SerialName("customer_name")
    val customerName: String? = null,
    @SerialName("institution_name")
    val institutionName: String? = null,
    @SerialName("total_credit")
    val totalCredit: Double = 0.0,
)

@Serializable
data class CooperPayCallbackEnvelope(
    @SerialName("event")
    val event: String,
    @SerialName("payload")
    val payload: CooperPayCallbackPayload,
)

/**
 * Stored record of every signed asynchronous callback dispatched by Cooper Pay
 * (both `hmac-signature` and `rsa-signature` headers captured for auditing & replay).
 */
@Serializable
data class CallbackDispatchLogDto(
    val id: String,
    val event: String,
    @SerialName("internal_reference")
    val internalReference: String,
    @SerialName("merchant_reference")
    val merchantReference: String,
    @SerialName("target_url")
    val targetUrl: String,
    @SerialName("hmac_signature")
    val hmacSignature: String,
    @SerialName("rsa_signature")
    val rsaSignature: String,
    @SerialName("canonical_signing_string")
    val canonicalSigningString: String,
    @SerialName("payload_json")
    val payloadJson: String,
    val delivered: Boolean,
    @SerialName("response_status_code")
    val responseStatusCode: Int? = null,
    @SerialName("response_summary")
    val responseSummary: String,
    @SerialName("attempt_count")
    val attemptCount: Int = 1,
    @SerialName("created_at")
    val createdAt: String,
)

@Serializable
data class PrnLookupResponse(
    val prn: String,
    val status: PrnValidationStatus,
    val eligible: Boolean,
    val authority: String = "Zambia Revenue Authority (ZRA) / Government MDA",
    val taxpayerName: String? = null,
    val currency: String = CooperPayConstants.DEFAULT_CURRENCY,
    val amountDue: Double? = null,
    val message: String,
)

@Serializable
data class HostedCardCheckoutSubmitRequest(
    val action: String = "APPROVE", // APPROVE, FAIL, CANCEL
    val cardNumber: String? = null,
    val expiryMonth: Int? = null,
    val expiryYear: Int? = null,
    val cvc: String? = null,
    val cardholderName: String? = null,
)
