package com.cooperpay.shared

import kotlinx.serialization.Serializable

/**
 * Standardized Cooper Pay HTTP & domain error codes.
 * Maps cleanly onto Cooper Pay's HTTP status code conventions (200, 202, 400, 401, 403, 404, 422, 500, 503).
 */
@Serializable
enum class CooperPayErrorCode(
    val httpStatus: Int,
    val retryable: Boolean,
    val summary: String,
) {
    // 400 Bad Request — Malformed request or missing required parameters
    MALFORMED_REQUEST(
        httpStatus = 400,
        retryable = false,
        summary = "Malformed JSON payload or unreadable request body.",
    ),
    MISSING_REQUIRED_PARAMETERS(
        httpStatus = 400,
        retryable = false,
        summary = "One or more required request parameters are missing.",
    ),

    // 401 Unauthorized — Missing required headers, wrong Public or Secret Key, etc.
    MISSING_REQUIRED_HEADER(
        httpStatus = 401,
        retryable = false,
        summary = "A mandatory request header (such as x-api-version or authentication headers) is missing.",
    ),
    INVALID_CREDENTIALS(
        httpStatus = 401,
        retryable = false,
        summary = "Invalid Public Key, Secret Key, or access token.",
    ),
    CREDENTIAL_REVOKED(
        httpStatus = 401,
        retryable = false,
        summary = "The provided Cooper Pay API key has been revoked. Generate or use an active key.",
    ),
    ENVIRONMENT_KEY_MISMATCH(
        httpStatus = 401,
        retryable = false,
        summary = "API key environment does not match this Cooper Pay endpoint (Sandbox vs Production).",
    ),
    COMPLIANCE_AUTH_REQUIRED(
        httpStatus = 401,
        retryable = false,
        summary = "Valid Cooper Pay Compliance admin key is required.",
    ),

    // 403 Forbidden — Authenticated/recognized caller lacks access rights for the resource
    FORBIDDEN(
        httpStatus = 403,
        retryable = false,
        summary = "You do not have permission to access this Cooper Pay resource.",
    ),
    MERCHANT_NOT_ELIGIBLE(
        httpStatus = 403,
        retryable = false,
        summary = "Merchant account status does not permit this operation.",
    ),
    SANDBOX_APPROVAL_REQUIRED(
        httpStatus = 403,
        retryable = false,
        summary = "Compliance approval (SANDBOX_APPROVED or APPROVED_LIVE) is required for Sandbox access.",
    ),
    PRODUCTION_APPROVAL_REQUIRED(
        httpStatus = 403,
        retryable = false,
        summary = "Full KYC compliance approval (APPROVED_LIVE) is required for Production access.",
    ),
    METHOD_NOT_ENABLED_FOR_ACCOUNT(
        httpStatus = 403,
        retryable = false,
        summary = "This transaction method, type, or currency is not enabled for the merchant account.",
    ),

    // 404 Not Found — Resource or endpoint does not exist
    RESOURCE_NOT_FOUND(
        httpStatus = 404,
        retryable = false,
        summary = "The requested Cooper Pay resource does not exist.",
    ),
    ENDPOINT_NOT_FOUND(
        httpStatus = 404,
        retryable = false,
        summary = "The requested Cooper Pay API endpoint does not exist.",
    ),
    MERCHANT_NOT_FOUND(
        httpStatus = 404,
        retryable = false,
        summary = "No Cooper Pay merchant matches the provided identifier.",
    ),
    MERCHANT_ACCOUNT_NOT_FOUND(
        httpStatus = 404,
        retryable = false,
        summary = "No Cooper Pay merchant account matches the provided identifier.",
    ),
    TRANSACTION_NOT_FOUND(
        httpStatus = 404,
        retryable = false,
        summary = "No Cooper Pay transaction matches the provided reference.",
    ),
    PAYMENT_TOKEN_NOT_FOUND(
        httpStatus = 404,
        retryable = false,
        summary = "No Cooper Pay payment method token matches the provided identifier.",
    ),
    PAYMENT_INTENT_NOT_FOUND(
        httpStatus = 404,
        retryable = false,
        summary = "No Cooper Pay payment intent matches the provided identifier.",
    ),
    REFUND_NOT_FOUND(
        httpStatus = 404,
        retryable = false,
        summary = "No Cooper Pay refund matches the provided identifier.",
    ),
    WEBHOOK_ENDPOINT_NOT_FOUND(
        httpStatus = 404,
        retryable = false,
        summary = "No Cooper Pay webhook endpoint matches the provided identifier.",
    ),
    WEBHOOK_EVENT_NOT_FOUND(
        httpStatus = 404,
        retryable = false,
        summary = "No Cooper Pay webhook event matches the provided identifier.",
    ),

    // 405 / 409 / 415 — Standard HTTP protocol errors
    METHOD_NOT_ALLOWED(
        httpStatus = 405,
        retryable = false,
        summary = "The HTTP method used is not supported for this endpoint.",
    ),
    DUPLICATE_ZRA_TPIN(
        httpStatus = 409,
        retryable = false,
        summary = "A Cooper Pay merchant is already registered with this ZRA TPIN.",
    ),
    IDEMPOTENCY_CONFLICT(
        httpStatus = 409,
        retryable = false,
        summary = "The provided Idempotency-Key was already used with a different request payload.",
    ),
    UNSUPPORTED_MEDIA_TYPE(
        httpStatus = 415,
        retryable = false,
        summary = "Unsupported Content-Type header. Use application/json.",
    ),

    // 422 Unprocessable Entity — All required parameters provided, but values/rules are improper
    UNPROCESSABLE_ENTITY(
        httpStatus = 422,
        retryable = false,
        summary = "All required parameters were provided, but one or more values are invalid for this request.",
    ),
    INVALID_CLIENT_SECRET(
        httpStatus = 401,
        retryable = false,
        summary = "The provided payment intent clientSecret is missing or does not match.",
    ),
    INVALID_CARD_DETAILS(
        httpStatus = 422,
        retryable = false,
        summary = "The provided card number, expiry date, or CVC failed validation.",
    ),
    INVALID_PAYMENT_STATE(
        httpStatus = 422,
        retryable = false,
        summary = "This operation cannot be performed on a payment intent in its current status.",
    ),
    CAPTURE_AMOUNT_EXCEEDS_AUTHORIZED(
        httpStatus = 422,
        retryable = false,
        summary = "The requested capture amount exceeds the authorized amount on this payment intent.",
    ),
    REFUND_AMOUNT_EXCEEDS_AVAILABLE(
        httpStatus = 422,
        retryable = false,
        summary = "The requested refund amount exceeds the remaining refundable amount on this payment.",
    ),
    PAYMENT_DECLINED(
        httpStatus = 422,
        retryable = false,
        summary = "The payment was declined by the issuing bank or payment provider.",
    ),
    AUTHENTICATION_FAILED(
        httpStatus = 422,
        retryable = false,
        summary = "Customer authentication (3DS2 OTP or Mobile Money PIN approval) failed or was canceled.",
    ),
    INSUFFICIENT_WALLET_BALANCE(
        httpStatus = 422,
        retryable = false,
        summary = "The source merchant wallet does not have enough available_balance for this transfer.",
    ),
    INVALID_WALLET_TYPE(
        httpStatus = 422,
        retryable = false,
        summary = "The specified wallet_type is not supported. Use MERCHANT_COLLECTION, MERCHANT_PAYOUT, or SERVICE_PAYMENTS.",
    ),
    COLLECTION_NOT_FOUND(
        httpStatus = 404,
        retryable = false,
        summary = "No Cooper Pay collection transaction matches the provided internal_reference or merchant_reference.",
    ),
    DUPLICATE_MERCHANT_REFERENCE(
        httpStatus = 409,
        retryable = false,
        summary = "A Cooper Pay collection already exists with this merchant_reference.",
    ),
    INVALID_PROVIDER_CODE(
        httpStatus = 422,
        retryable = false,
        summary = "The specified provider_code is invalid or inactive for the chosen currency and transaction method.",
    ),
    AMOUNT_OUT_OF_LIMITS(
        httpStatus = 422,
        retryable = false,
        summary = "The transaction amount falls outside the provider's min_amount or max_amount limits.",
    ),
    INVALID_PRN(
        httpStatus = 422,
        retryable = false,
        summary = "The provided Payment Registration Number (PRN) is invalid, expired, or already paid.",
    ),
    UNSUPPORTED_API_VERSION(
        httpStatus = 422,
        retryable = false,
        summary = "The provided x-api-version header value is not supported.",
    ),
    INVALID_BUSINESS_TYPE(
        httpStatus = 422,
        retryable = false,
        summary = "The provided businessType value is not supported.",
    ),
    INCOMPLETE_KYC_FOR_PRODUCTION(
        httpStatus = 422,
        retryable = false,
        summary = "Mandatory Zambian KYC documents must be submitted and approved before Production activation.",
    ),
    HTTPS_CALLBACK_REQUIRED_FOR_PRODUCTION(
        httpStatus = 422,
        retryable = false,
        summary = "All configured merchant callback URLs must use HTTPS before Production activation.",
    ),
    ZRA_SMART_INVOICE_INVALID(
        httpStatus = 422,
        retryable = false,
        summary = "ZRA Smart Invoice metadata (TPIN, bhfId, dvcSrlNo, or tax details) failed validation.",
    ),
    UNSUPPORTED_COUNTRY(
        httpStatus = 422,
        retryable = false,
        summary = "The specified country code is not currently supported on Cooper Pay.",
    ),
    UNSUPPORTED_TRANSACTION_METHOD(
        httpStatus = 422,
        retryable = false,
        summary = "The specified transaction method is not supported for this country.",
    ),
    UNSUPPORTED_CURRENCY(
        httpStatus = 422,
        retryable = false,
        summary = "The specified currency is not supported for this country or transaction method.",
    ),

    // 500 Internal Server Error — Unexpected glitch on Cooper Pay servers
    INTERNAL_SERVER_ERROR(
        httpStatus = 500,
        retryable = true,
        summary = "An unexpected error occurred on Cooper Pay servers. Retry shortly or contact support.",
    ),

    // 503 Service Unavailable — Maintenance or temporary infrastructure/provider unavailability
    SERVICE_UNAVAILABLE(
        httpStatus = 503,
        retryable = true,
        summary = "Cooper Pay is temporarily offline for maintenance. Please try again later.",
    ),
    MAINTENANCE_MODE(
        httpStatus = 503,
        retryable = true,
        summary = "Cooper Pay is currently undergoing scheduled maintenance. Please retry after the Retry-After interval.",
    ),
    DATABASE_UNAVAILABLE(
        httpStatus = 503,
        retryable = true,
        summary = "Cooper Pay data store is temporarily unavailable. Please retry shortly.",
    ),
    UPSTREAM_PROVIDER_UNAVAILABLE(
        httpStatus = 503,
        retryable = true,
        summary = "An upstream payment rail (MTN, Airtel, Zamtel, Card, or ZRA VSDC) is temporarily unavailable.",
    ),
}

@Serializable
data class HttpStatusReferenceItem(
    val code: Int,
    val title: String,
    val category: String,
    val description: String,
    val retryable: Boolean,
)

@Serializable
data class ErrorCodeReferenceItem(
    val errorCode: String,
    val httpStatus: Int,
    val retryable: Boolean,
    val summary: String,
)

@Serializable
data class ErrorCatalogResponse(
    val platformName: String,
    val supportEmail: String,
    val rangeSummary: List<String>,
    val commonHttpCodes: List<HttpStatusReferenceItem>,
    val domainErrorCodes: List<ErrorCodeReferenceItem>,
)

@Serializable
data class MaintenanceStatusDto(
    val enabled: Boolean,
    val message: String,
    val retryAfterSeconds: Int,
    val updatedAt: String,
)

@Serializable
data class UpdateMaintenanceModeRequest(
    val enabled: Boolean,
    val message: String? = null,
    val retryAfterSeconds: Int? = null,
)

object CooperPayHttpStatusCatalog {
    val rangeSummary: List<String> = listOf(
        "Codes in the 2XX range mean that the API request was processed successfully.",
        "Codes in the 4XX range mean that something was wrong with the data you sent (for example, missing required parameters/headers or invalid API credentials).",
        "Codes in the 5XX range indicate an error in processing on Cooper Pay's end or temporary maintenance.",
    )

    val commonHttpCodes: List<HttpStatusReferenceItem> = listOf(
        HttpStatusReferenceItem(
            code = 200,
            title = "OK",
            category = "2XX",
            description = "OK - Request was successful.",
            retryable = false,
        ),
        HttpStatusReferenceItem(
            code = 202,
            title = "Accepted",
            category = "2XX",
            description = "Accepted - Request has been accepted and acknowledged. Cooper Pay will now process the request asynchronously and notify you of the status afterwards via callback/webhook.",
            retryable = false,
        ),
        HttpStatusReferenceItem(
            code = 400,
            title = "Bad Request",
            category = "4XX",
            description = "Bad Request - Malformed request or missing required parameters.",
            retryable = false,
        ),
        HttpStatusReferenceItem(
            code = 401,
            title = "Unauthorized",
            category = "4XX",
            description = "Unauthorized - Missing required headers, wrong Public or Secret Key, etc.",
            retryable = false,
        ),
        HttpStatusReferenceItem(
            code = 403,
            title = "Forbidden",
            category = "4XX",
            description = "Forbidden - You are trying to access a resource for which you don't have proper access rights.",
            retryable = false,
        ),
        HttpStatusReferenceItem(
            code = 404,
            title = "Not Found",
            category = "4XX",
            description = "Not Found - You are trying to access a resource that does not exist.",
            retryable = false,
        ),
        HttpStatusReferenceItem(
            code = 422,
            title = "Unprocessable Entity",
            category = "4XX",
            description = "Unprocessable Entity - You provided all the required parameters, but they are not proper for the request.",
            retryable = false,
        ),
        HttpStatusReferenceItem(
            code = 500,
            title = "Internal Server Error",
            category = "5XX",
            description = "Internal Server Error - We had a glitch in our servers. Retry the request in a little while or contact support (${CooperPayConstants.SUPPORT_EMAIL}).",
            retryable = true,
        ),
        HttpStatusReferenceItem(
            code = 503,
            title = "Service Unavailable",
            category = "5XX",
            description = "Service Unavailable - Cooper Pay is temporarily offline for maintenance. Please try again later.",
            retryable = true,
        ),
    )

    fun buildCatalog(): ErrorCatalogResponse = ErrorCatalogResponse(
        platformName = CooperPayConstants.PLATFORM_NAME,
        supportEmail = CooperPayConstants.SUPPORT_EMAIL,
        rangeSummary = rangeSummary,
        commonHttpCodes = commonHttpCodes,
        domainErrorCodes = CooperPayErrorCode.entries.map {
            ErrorCodeReferenceItem(
                errorCode = it.name,
                httpStatus = it.httpStatus,
                retryable = it.retryable,
                summary = it.summary,
            )
        },
    )
}
