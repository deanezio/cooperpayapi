package com.cooperpay.shared

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Single payment option returned by Cooper Pay's Payment Options endpoint
 * (`GET /data/payment-providers` and `GET /api/data/payment-providers`).
 */
@Serializable
data class PaymentProviderOptionDto(
    @SerialName("provider_name")
    val providerName: String,
    @SerialName("provider_code")
    val providerCode: String,
    @SerialName("transaction_method")
    val transactionMethod: TransactionMethod,
    @SerialName("transaction_method_name")
    val transactionMethodName: String,
    @SerialName("transaction_type")
    val transactionType: String,
    @SerialName("transaction_currency")
    val transactionCurrency: String,
    @SerialName("min_amount")
    val minAmount: Double,
    @SerialName("max_amount")
    val maxAmount: Double,
    @SerialName("max_daily_amount")
    val maxDailyAmount: Double,
    @SerialName("is_active")
    val isActive: Boolean = true,
    @SerialName("option_prefixes")
    val optionPrefixes: List<String> = emptyList(),
)

@Serializable
data class PaymentProvidersResponse(
    @SerialName("payment_providers")
    val paymentProviders: List<PaymentProviderOptionDto>,
)

/**
 * Authoritative Cooper Pay Zambia payment options catalog with per-provider limits,
 * supported currencies, transaction types, and MSISDN / BIN prefixes.
 */
object CooperPayPaymentOptionsCatalog {

    private data class ProviderTemplate(
        val countryCode: String,
        val providerName: String,
        val providerCode: String,
        val transactionMethod: TransactionMethod,
        val transactionMethodName: String,
        val supportedTypes: Set<TransactionType>,
        val currencyLimits: Map<String, Triple<Double, Double, Double>>, // min, max, maxDaily
        val optionPrefixes: List<String>,
        val active: Boolean = true,
    )

    private val templates: List<ProviderTemplate> = listOf(
        ProviderTemplate(
            countryCode = "ZM",
            providerName = "MTN Mobile Money Zambia",
            providerCode = "mtn_momo_zm",
            transactionMethod = TransactionMethod.MOBILE_MONEY,
            transactionMethodName = "Mobile Money",
            supportedTypes = setOf(TransactionType.COLLECTION, TransactionType.DISBURSEMENT),
            currencyLimits = mapOf(
                "ZMW" to Triple(1.0, 50_000.0, 150_000.0),
            ),
            optionPrefixes = listOf("96", "76"),
        ),
        ProviderTemplate(
            countryCode = "ZM",
            providerName = "Airtel Money Zambia",
            providerCode = "airtel_money_zm",
            transactionMethod = TransactionMethod.MOBILE_MONEY,
            transactionMethodName = "Mobile Money",
            supportedTypes = setOf(TransactionType.COLLECTION, TransactionType.DISBURSEMENT),
            currencyLimits = mapOf(
                "ZMW" to Triple(1.0, 50_000.0, 150_000.0),
            ),
            optionPrefixes = listOf("97", "77"),
        ),
        ProviderTemplate(
            countryCode = "ZM",
            providerName = "Zamtel Kwacha",
            providerCode = "zamtel_kwacha_zm",
            transactionMethod = TransactionMethod.MOBILE_MONEY,
            transactionMethodName = "Mobile Money",
            supportedTypes = setOf(TransactionType.COLLECTION, TransactionType.DISBURSEMENT),
            currencyLimits = mapOf(
                "ZMW" to Triple(1.0, 30_000.0, 100_000.0),
            ),
            optionPrefixes = listOf("95", "75"),
        ),
        ProviderTemplate(
            countryCode = "ZM",
            providerName = "Visa Card",
            providerCode = "visa_card",
            transactionMethod = TransactionMethod.BANK_CARD,
            transactionMethodName = "Bank Card",
            supportedTypes = setOf(TransactionType.COLLECTION),
            currencyLimits = mapOf(
                "ZMW" to Triple(5.0, 250_000.0, 1_000_000.0),
                "USD" to Triple(1.0, 10_000.0, 50_000.0),
            ),
            optionPrefixes = listOf("4"),
        ),
        ProviderTemplate(
            countryCode = "ZM",
            providerName = "Mastercard",
            providerCode = "mastercard",
            transactionMethod = TransactionMethod.BANK_CARD,
            transactionMethodName = "Bank Card",
            supportedTypes = setOf(TransactionType.COLLECTION),
            currencyLimits = mapOf(
                "ZMW" to Triple(5.0, 250_000.0, 1_000_000.0),
                "USD" to Triple(1.0, 10_000.0, 50_000.0),
            ),
            optionPrefixes = listOf("51", "52", "53", "54", "55"),
        ),
    )

    fun formatTransactionTypeLabel(type: TransactionType): String = when (type) {
        TransactionType.COLLECTION -> "Collection"
        TransactionType.DISBURSEMENT -> "Disbursement"
        TransactionType.REFUND -> "Refund"
    }

    fun listFor(
        countryCode: String = SupportedCountriesRegistry.DEFAULT_COUNTRY_CODE,
        currency: String,
        transactionType: TransactionType,
        enabledMethods: List<TransactionMethod> = TransactionMethod.entries,
    ): List<PaymentProviderOptionDto> {
        val normCountry = countryCode.trim().uppercase()
        val normCurrency = currency.trim().uppercase()
        val methodSet = enabledMethods.toSet()

        return templates.mapNotNull { tpl ->
            if (tpl.countryCode != normCountry) return@mapNotNull null
            if (tpl.transactionMethod !in methodSet) return@mapNotNull null
            if (transactionType !in tpl.supportedTypes) return@mapNotNull null
            val limits = tpl.currencyLimits[normCurrency] ?: return@mapNotNull null

            PaymentProviderOptionDto(
                providerName = tpl.providerName,
                providerCode = tpl.providerCode,
                transactionMethod = tpl.transactionMethod,
                transactionMethodName = tpl.transactionMethodName,
                transactionType = formatTransactionTypeLabel(transactionType),
                transactionCurrency = normCurrency,
                minAmount = limits.first,
                maxAmount = limits.second,
                maxDailyAmount = limits.third,
                isActive = tpl.active,
                optionPrefixes = tpl.optionPrefixes,
            )
        }
    }
}
