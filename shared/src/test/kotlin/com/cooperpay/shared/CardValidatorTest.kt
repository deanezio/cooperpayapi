package com.cooperpay.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CardValidatorTest {

    @Test
    fun allSandboxTestCardsPassLuhnAndBrandValidation() {
        for (card in SandboxTestCatalog.testCards) {
            val result = CardValidator.validateCard(
                cardNumber = card.cardNumber,
                expiryMonth = card.expiryMonth,
                expiryYear = card.expiryYear,
                cvc = card.cvc,
                cardholderName = "Chanda Mwansa",
                currentYear = 2026,
                currentMonth = 12,
            )
            assertTrue(result.valid, "Expected sandbox card ${card.label} to be valid, errors=${result.fieldErrors}")
            assertEquals(card.brand, result.brand)
        }
    }

    @Test
    fun rejectsBadLuhnExpiredCardAndWrongCvcLength() {
        assertFalse(CardValidator.passesLuhn("4242424242424241"))

        val expired = CardValidator.validateCard(
            cardNumber = SandboxTestCatalog.CARD_VISA_SUCCESS,
            expiryMonth = 11,
            expiryYear = 2026,
            cvc = "123",
            currentYear = 2026,
            currentMonth = 12,
        )
        assertFalse(expired.valid)
        assertTrue(expired.fieldErrors.any { it.code == "CARD_EXPIRED" })

        val badAmexCvc = CardValidator.validateCard(
            cardNumber = SandboxTestCatalog.CARD_AMEX_SUCCESS,
            expiryMonth = 12,
            expiryYear = 2030,
            cvc = "123",
            currentYear = 2026,
            currentMonth = 12,
        )
        assertFalse(badAmexCvc.valid)
        assertTrue(badAmexCvc.fieldErrors.any { it.code == "INVALID_CVC" })
    }

    @Test
    fun formatsMoneyAndCardNumbersCleanly() {
        assertEquals("4242 4242 4242 4242", CardValidator.formatCardNumber("4242424242424242"))
        assertEquals("3782 822463 10005", CardValidator.formatCardNumber("378282246310005"))
        assertEquals("ZMW 1,250.50", MoneyFormatter.formatMinorUnits(125050L, "ZMW"))
        assertEquals("$49.99", MoneyFormatter.formatMinorUnits(4999L, "USD"))
        assertEquals(25075L, MoneyFormatter.parseMajorToMinor("250.75"))
    }
}
