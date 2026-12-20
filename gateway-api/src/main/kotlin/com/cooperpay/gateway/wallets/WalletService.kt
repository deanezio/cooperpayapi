package com.cooperpay.gateway.wallets

import com.cooperpay.gateway.auth.AuthenticatedMerchantContext
import com.cooperpay.gateway.plugins.CooperPayApiException
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.FieldError
import com.cooperpay.shared.MerchantWalletType
import com.cooperpay.shared.WalletBalancesResponse
import com.cooperpay.shared.WalletTransferRequest
import com.cooperpay.shared.WalletTransferResponse
import com.cooperpay.shared.ZambiaValidators

class WalletService(private val walletRepository: WalletRepository) {

    fun getWalletBalances(
        context: AuthenticatedMerchantContext,
        currencyQuery: String? = null,
        walletTypeQuery: String? = null,
    ): WalletBalancesResponse {
        val normalizedCurrency = currencyQuery?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        if (normalizedCurrency != null) {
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
        }

        val normalizedWalletType = walletTypeQuery?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }?.let { raw ->
            runCatching { MerchantWalletType.valueOf(raw) }.getOrElse {
                throw CooperPayApiException.unprocessableEntity(
                    errorCode = CooperPayErrorCode.INVALID_WALLET_TYPE,
                    message = "Invalid wallet_type '$raw'. Supported values: ${MerchantWalletType.entries.joinToString(", ")}.",
                    fieldErrors = listOf(
                        FieldError("wallet_type", "INVALID_WALLET_TYPE", "Supported values: ${MerchantWalletType.entries.joinToString(", ")}."),
                    ),
                )
            }
        }

        // Auto-provision the 3 Cooper Pay wallets per enabled currency on this account
        walletRepository.ensureWalletsExist(
            merchantId = context.merchantId,
            accountId = context.accountId,
            currencies = context.enabledCurrencies,
        )

        val wallets = walletRepository.findWallets(
            accountId = context.accountId,
            currency = normalizedCurrency,
            walletType = normalizedWalletType,
        )
        return WalletBalancesResponse(merchantWallets = wallets)
    }

    fun transferWalletFunds(
        context: AuthenticatedMerchantContext,
        request: WalletTransferRequest,
    ): WalletTransferResponse {
        val currency = request.currency.trim().uppercase()
        val fieldErrors = mutableListOf<FieldError>()

        if (!ZambiaValidators.isSupportedCurrency(currency)) {
            fieldErrors += FieldError("currency", "UNSUPPORTED_CURRENCY", "Supported currencies: ZMW, USD.")
        } else if (currency !in context.enabledCurrencies.map { it.uppercase() }) {
            fieldErrors += FieldError("currency", "CURRENCY_NOT_ENABLED", "Currency '$currency' is not enabled for this merchant account.")
        }

        if (request.amountMinor <= 0L) {
            fieldErrors += FieldError("amount_minor", "INVALID_AMOUNT", "Transfer amount_minor must be greater than zero.")
        }

        if (request.sourceWalletType == request.destinationWalletType) {
            fieldErrors += FieldError(
                "destination_wallet_type",
                "SAME_WALLET_TRANSFER",
                "Source and destination wallet types must be different.",
            )
        }

        if (fieldErrors.isNotEmpty()) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.UNPROCESSABLE_ENTITY,
                message = fieldErrors.first().message,
                fieldErrors = fieldErrors,
            )
        }

        walletRepository.ensureWalletsExist(context.merchantId, context.accountId, context.enabledCurrencies)
        return walletRepository.transferBetweenWallets(
            merchantId = context.merchantId,
            accountId = context.accountId,
            currency = currency,
            sourceType = request.sourceWalletType,
            destinationType = request.destinationWalletType,
            amountMinor = request.amountMinor,
            reference = request.reference,
        )
    }
}
