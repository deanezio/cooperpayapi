package com.cooperpay.gateway.providers

import com.cooperpay.gateway.auth.AuthenticatedMerchantContext
import com.cooperpay.gateway.plugins.CooperPayApiException
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.CooperPayPaymentOptionsCatalog
import com.cooperpay.shared.FieldError
import com.cooperpay.shared.PaymentProvidersResponse
import com.cooperpay.shared.SupportedCountriesRegistry
import com.cooperpay.shared.TransactionType
import com.cooperpay.shared.ZambiaValidators

class PaymentProvidersService {

    fun listPaymentProviders(
        context: AuthenticatedMerchantContext,
        currencyParam: String?,
        transactionTypeParam: String?,
        countryParam: String? = null,
    ): PaymentProvidersResponse {
        val rawCurrency = currencyParam?.trim().orEmpty()
        if (rawCurrency.isEmpty()) {
            throw CooperPayApiException.missingParameters(
                message = "currency should not be empty",
                fieldErrors = listOf(
                    FieldError("currency", "REQUIRED", "currency should not be empty"),
                ),
            )
        }

        val rawTransactionType = transactionTypeParam?.trim().orEmpty()
        if (rawTransactionType.isEmpty()) {
            throw CooperPayApiException.missingParameters(
                message = "transaction_type should not be empty",
                fieldErrors = listOf(
                    FieldError("transaction_type", "REQUIRED", "transaction_type should not be empty"),
                ),
            )
        }

        val normalizedCurrency = rawCurrency.uppercase()
        if (normalizedCurrency.length != 3 || !normalizedCurrency.all { it.isLetter() }) {
            throw CooperPayApiException.badRequest(
                message = "currency must be a 3-character ISO currency code (e.g. ZMW or USD).",
                fieldErrors = listOf(
                    FieldError("currency", "INVALID_FORMAT", "Must be a 3-character ISO currency code."),
                ),
            )
        }

        if (!ZambiaValidators.isSupportedCurrency(normalizedCurrency)) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.UNSUPPORTED_CURRENCY,
                message = "Currency '$normalizedCurrency' is not supported on Cooper Pay. Supported currencies: ZMW, USD.",
                fieldErrors = listOf(
                    FieldError("currency", "UNSUPPORTED_CURRENCY", "Supported currencies: ZMW, USD."),
                ),
            )
        }

        val accountCurrencies = context.enabledCurrencies.map { it.uppercase() }.toSet()
        if (normalizedCurrency !in accountCurrencies) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.UNSUPPORTED_CURRENCY,
                message = "Currency '$normalizedCurrency' is not enabled for merchant account '${context.accountCode}'. Enabled currencies: ${accountCurrencies.joinToString(", ")}.",
                fieldErrors = listOf(
                    FieldError("currency", "CURRENCY_NOT_ENABLED", "Enabled currencies: ${accountCurrencies.joinToString(", ")}."),
                ),
            )
        }

        val transactionType = runCatching {
            TransactionType.valueOf(rawTransactionType.uppercase())
        }.getOrElse {
            throw CooperPayApiException.badRequest(
                message = "Invalid transaction_type '$rawTransactionType'. Allowed values: COLLECTION, DISBURSEMENT.",
                fieldErrors = listOf(
                    FieldError("transaction_type", "INVALID_VALUE", "Allowed values: COLLECTION, DISBURSEMENT."),
                ),
            )
        }

        if (transactionType !in context.enabledTransactionTypes) {
            throw CooperPayApiException.forbidden(
                errorCode = CooperPayErrorCode.METHOD_NOT_ENABLED_FOR_ACCOUNT,
                message = "Transaction type '${transactionType.name}' is not enabled for merchant account '${context.accountCode}'.",
                fieldErrors = listOf(
                    FieldError("transaction_type", "NOT_ENABLED", "Enabled types: ${context.enabledTransactionTypes.joinToString(", ")}"),
                ),
            )
        }

        val effectiveCountry = countryParam?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: context.countryCode
        if (!SupportedCountriesRegistry.isSupportedCountry(effectiveCountry)) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.UNSUPPORTED_COUNTRY,
                message = "Country '$effectiveCountry' is not supported on Cooper Pay. Supported country: ZM (Zambia).",
                fieldErrors = listOf(
                    FieldError("country", "UNSUPPORTED_COUNTRY", "Supported country code: ZM"),
                ),
            )
        }
        if (effectiveCountry != context.countryCode) {
            throw CooperPayApiException.forbidden(
                errorCode = CooperPayErrorCode.METHOD_NOT_ENABLED_FOR_ACCOUNT,
                message = "Merchant account '${context.accountCode}' is enabled for country '${context.countryCode}', not '$effectiveCountry'.",
            )
        }

        val providers = CooperPayPaymentOptionsCatalog.listFor(
            countryCode = effectiveCountry,
            currency = normalizedCurrency,
            transactionType = transactionType,
            enabledMethods = context.enabledTransactionMethods,
        )
        return PaymentProvidersResponse(paymentProviders = providers)
    }
}
