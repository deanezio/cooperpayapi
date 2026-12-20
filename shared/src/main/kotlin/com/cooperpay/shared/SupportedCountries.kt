package com.cooperpay.shared

import kotlinx.serialization.Serializable

@Serializable
enum class TransactionMethod(val displayName: String) {
    MOBILE_MONEY("Mobile_Money"),
    BANK_CARD("Bank_Card"),
}

@Serializable
enum class TransactionType(val description: String) {
    COLLECTION("Collect payments from customers via Mobile Money or Bank Card"),
    DISBURSEMENT("Disburse payouts/settlements to recipients (e.g. suppliers, vendors, partners)"),
    REFUND("Refund a completed collection (triggers ZRA Smart Invoice credit note when enabled)"),
}

@Serializable
data class PaymentProviderDescriptor(
    val channel: PaymentChannel,
    val name: String,
    val transactionMethod: TransactionMethod,
    val supportedCurrencies: List<String>,
    val phonePrefixes: List<String> = emptyList(),
)

@Serializable
data class TransactionMethodDescriptor(
    val method: TransactionMethod,
    val displayName: String,
    val supportedCurrencies: List<String>,
    val providers: List<PaymentProviderDescriptor>,
)

@Serializable
data class SupportedCountryDto(
    val code: String,
    val name: String,
    val region: String,
    val dialCode: String,
    val officialCurrency: String,
    val supportedCurrencies: List<String>,
    val taxAuthority: String,
    val smartInvoiceSupported: Boolean,
    val transactionMethods: List<TransactionMethodDescriptor>,
    val transactionTypes: List<TransactionType>,
)

@Serializable
data class MerchantAccountCapabilitiesDto(
    val merchantId: String,
    val merchantCode: String,
    val accountId: String,
    val accountCode: String,
    val accountName: String,
    val environment: EnvironmentMode,
    val countryCode: String,
    val countryName: String,
    val officialCurrency: String,
    val enabledTransactionMethods: List<TransactionMethod>,
    val enabledTransactionTypes: List<TransactionType>,
    val enabledCurrencies: List<String>,
    val enabledProviders: List<PaymentProviderDescriptor>,
    val zraSmartInvoiceEnabled: Boolean,
)

object SupportedCountriesRegistry {
    const val DEFAULT_COUNTRY_CODE = "ZM"

    val ZAMBIA: SupportedCountryDto = SupportedCountryDto(
        code = "ZM",
        name = "Zambia",
        region = "Southern Africa (SADC / COMESA)",
        dialCode = "+260",
        officialCurrency = "ZMW",
        supportedCurrencies = listOf("ZMW", "USD"),
        taxAuthority = "Zambia Revenue Authority (ZRA) — Smart Invoice (VSDC/OSCU)",
        smartInvoiceSupported = true,
        transactionMethods = listOf(
            TransactionMethodDescriptor(
                method = TransactionMethod.MOBILE_MONEY,
                displayName = TransactionMethod.MOBILE_MONEY.displayName,
                supportedCurrencies = listOf("ZMW"),
                providers = listOf(
                    PaymentProviderDescriptor(
                        channel = PaymentChannel.MTN_MOMO_ZM,
                        name = "MTN MoMo Zambia",
                        transactionMethod = TransactionMethod.MOBILE_MONEY,
                        supportedCurrencies = listOf("ZMW"),
                        phonePrefixes = listOf("096", "076"),
                    ),
                    PaymentProviderDescriptor(
                        channel = PaymentChannel.AIRTEL_MONEY_ZM,
                        name = "Airtel Money Zambia",
                        transactionMethod = TransactionMethod.MOBILE_MONEY,
                        supportedCurrencies = listOf("ZMW"),
                        phonePrefixes = listOf("097", "077"),
                    ),
                    PaymentProviderDescriptor(
                        channel = PaymentChannel.ZAMTEL_KWACHA,
                        name = "Zamtel Kwacha",
                        transactionMethod = TransactionMethod.MOBILE_MONEY,
                        supportedCurrencies = listOf("ZMW"),
                        phonePrefixes = listOf("095", "075"),
                    ),
                ),
            ),
            TransactionMethodDescriptor(
                method = TransactionMethod.BANK_CARD,
                displayName = TransactionMethod.BANK_CARD.displayName,
                supportedCurrencies = listOf("ZMW", "USD"),
                providers = listOf(
                    PaymentProviderDescriptor(
                        channel = PaymentChannel.VISA_CARD,
                        name = "Visa Card",
                        transactionMethod = TransactionMethod.BANK_CARD,
                        supportedCurrencies = listOf("ZMW", "USD"),
                    ),
                    PaymentProviderDescriptor(
                        channel = PaymentChannel.MASTERCARD,
                        name = "Mastercard",
                        transactionMethod = TransactionMethod.BANK_CARD,
                        supportedCurrencies = listOf("ZMW", "USD"),
                    ),
                ),
            ),
        ),
        transactionTypes = listOf(
            TransactionType.COLLECTION,
            TransactionType.DISBURSEMENT,
            TransactionType.REFUND,
        ),
    )

    val allCountries: List<SupportedCountryDto> = listOf(ZAMBIA)

    private val byCode: Map<String, SupportedCountryDto> = allCountries.associateBy { it.code.uppercase() }

    fun findByCode(code: String): SupportedCountryDto? = byCode[code.trim().uppercase()]

    fun isSupportedCountry(code: String): Boolean = findByCode(code) != null

    fun inferTransactionMethods(channels: List<PaymentChannel>): List<TransactionMethod> {
        val methods = linkedSetOf<TransactionMethod>()
        for (channel in channels) {
            when (channel) {
                PaymentChannel.MTN_MOMO_ZM,
                PaymentChannel.AIRTEL_MONEY_ZM,
                PaymentChannel.ZAMTEL_KWACHA,
                -> methods += TransactionMethod.MOBILE_MONEY

                PaymentChannel.VISA_CARD,
                PaymentChannel.MASTERCARD,
                PaymentChannel.BANK_TRANSFER_NFS,
                -> methods += TransactionMethod.BANK_CARD
            }
        }
        return if (methods.isEmpty()) listOf(TransactionMethod.MOBILE_MONEY, TransactionMethod.BANK_CARD) else methods.toList()
    }

    fun providersFor(
        countryCode: String,
        enabledMethods: List<TransactionMethod>,
        enabledCurrencies: List<String>,
    ): List<PaymentProviderDescriptor> {
        val country = findByCode(countryCode) ?: return emptyList()
        val normalizedCurrencies = enabledCurrencies.map { it.uppercase() }.toSet()
        return country.transactionMethods
            .filter { it.method in enabledMethods }
            .flatMap { it.providers }
            .filter { provider -> provider.supportedCurrencies.any { it in normalizedCurrencies } }
    }

    fun isCurrencySupportedForMethod(
        countryCode: String,
        method: TransactionMethod,
        currency: String,
    ): Boolean {
        val country = findByCode(countryCode) ?: return false
        val methodDesc = country.transactionMethods.firstOrNull { it.method == method } ?: return false
        return currency.trim().uppercase() in methodDesc.supportedCurrencies
    }
}
