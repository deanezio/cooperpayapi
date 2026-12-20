package com.cooperpay.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SupportedCountriesTest {

    @Test
    fun zambiaMetadataMatchesCooperPaySpec() {
        val zm = SupportedCountriesRegistry.findByCode("zm")
        assertNotNull(zm)
        assertEquals("ZM", zm.code)
        assertEquals("Zambia", zm.name)
        assertEquals("ZMW", zm.officialCurrency)
        assertTrue(zm.smartInvoiceSupported)

        val methodDisplayNames = zm.transactionMethods.map { it.displayName }
        assertEquals(listOf("Mobile_Money", "Bank_Card"), methodDisplayNames)

        assertNull(SupportedCountriesRegistry.findByCode("ZZ"))
    }

    @Test
    fun filtersProvidersAndValidatesMethodCurrencyCompatibility() {
        val momoOnlyProviders = SupportedCountriesRegistry.providersFor(
            countryCode = "ZM",
            enabledMethods = listOf(TransactionMethod.MOBILE_MONEY),
            enabledCurrencies = listOf("ZMW"),
        )
        assertEquals(
            setOf(PaymentChannel.MTN_MOMO_ZM, PaymentChannel.AIRTEL_MONEY_ZM, PaymentChannel.ZAMTEL_KWACHA),
            momoOnlyProviders.map { it.channel }.toSet(),
        )

        assertTrue(SupportedCountriesRegistry.isCurrencySupportedForMethod("ZM", TransactionMethod.MOBILE_MONEY, "ZMW"))
        assertFalse(SupportedCountriesRegistry.isCurrencySupportedForMethod("ZM", TransactionMethod.MOBILE_MONEY, "USD"))
        assertTrue(SupportedCountriesRegistry.isCurrencySupportedForMethod("ZM", TransactionMethod.BANK_CARD, "ZMW"))
        assertTrue(SupportedCountriesRegistry.isCurrencySupportedForMethod("ZM", TransactionMethod.BANK_CARD, "USD"))
    }
}
