package com.cooperpay.shared

import java.util.Calendar
import java.util.TimeZone
import kotlinx.serialization.Serializable

@Serializable
enum class CardBrand(
    val displayName: String,
    val cvcLength: Int,
    val validLengths: IntRange,
) {
    VISA("Visa", 3, 13..19),
    MASTERCARD("Mastercard", 3, 16..16),
    AMEX("American Express", 4, 15..15),
    DISCOVER("Discover", 3, 16..19),
    VERVE("Verve", 3, 16..19),
    UNKNOWN("Card", 3, 12..19),
}

data class CardValidationResult(
    val valid: Boolean,
    val brand: CardBrand,
    val normalizedNumber: String,
    val last4: String,
    val normalizedExpiryYear: Int,
    val fieldErrors: List<FieldError> = emptyList(),
)

object CardValidator {

    fun stripNonDigits(raw: String): String = raw.filter { it.isDigit() }

    fun detectBrand(rawCardNumber: String): CardBrand {
        val digits = stripNonDigits(rawCardNumber)
        if (digits.isEmpty()) return CardBrand.UNKNOWN

        val first2 = digits.take(2).toIntOrNull() ?: -1
        val first4 = digits.take(4).toIntOrNull() ?: -1
        val first6 = digits.take(6).toIntOrNull() ?: -1

        return when {
            digits.startsWith("4") -> CardBrand.VISA
            first2 in 51..55 || first4 in 2221..2720 -> CardBrand.MASTERCARD
            first2 == 34 || first2 == 37 -> CardBrand.AMEX
            digits.startsWith("6011") || digits.startsWith("65") || first2 in 64..65 -> CardBrand.DISCOVER
            first6 in 506099..506198 || first6 in 650002..650027 -> CardBrand.VERVE
            else -> CardBrand.UNKNOWN
        }
    }

    /**
     * Standard ISO/IEC 7812 Luhn checksum verification.
     */
    fun passesLuhn(rawCardNumber: String): Boolean {
        val digits = stripNonDigits(rawCardNumber)
        if (digits.length < 12) return false
        var sum = 0
        var shouldDouble = false
        for (i in digits.length - 1 downTo 0) {
            var digit = digits[i] - '0'
            if (shouldDouble) {
                digit *= 2
                if (digit > 9) digit -= 9
            }
            sum += digit
            shouldDouble = !shouldDouble
        }
        return sum % 10 == 0
    }

    fun normalizeYear(year: Int): Int = if (year in 0..99) 2000 + year else year

    private fun currentUtcYearMonth(): Pair<Int, Int> {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        return cal.get(Calendar.YEAR) to (cal.get(Calendar.MONTH) + 1)
    }

    fun isExpiryValid(
        expiryMonth: Int,
        expiryYear: Int,
        currentYear: Int = currentUtcYearMonth().first,
        currentMonth: Int = currentUtcYearMonth().second,
    ): Boolean {
        if (expiryMonth !in 1..12) return false
        val fullYear = normalizeYear(expiryYear)
        if (fullYear < 2000 || fullYear > 2099) return false
        return fullYear > currentYear || (fullYear == currentYear && expiryMonth >= currentMonth)
    }

    fun validateCard(
        cardNumber: String,
        expiryMonth: Int,
        expiryYear: Int,
        cvc: String,
        cardholderName: String? = null,
        currentYear: Int = currentUtcYearMonth().first,
        currentMonth: Int = currentUtcYearMonth().second,
    ): CardValidationResult {
        val digits = stripNonDigits(cardNumber)
        val brand = detectBrand(digits)
        val fullYear = normalizeYear(expiryYear)
        val cvcDigits = cvc.trim()
        val errors = mutableListOf<FieldError>()

        if (digits.isEmpty()) {
            errors += FieldError("cardNumber", "REQUIRED", "Card number is required.")
        } else if (digits.length !in brand.validLengths) {
            errors += FieldError(
                field = "cardNumber",
                code = "INVALID_CARD_LENGTH",
                message = "${brand.displayName} card number length is invalid.",
            )
        } else if (!passesLuhn(digits)) {
            errors += FieldError(
                field = "cardNumber",
                code = "INVALID_LUHN",
                message = "Card number failed Luhn checksum validation.",
            )
        }

        if (expiryMonth !in 1..12) {
            errors += FieldError("expiryMonth", "INVALID_EXPIRY_MONTH", "Expiry month must be between 1 and 12.")
        } else if (!isExpiryValid(expiryMonth, fullYear, currentYear, currentMonth)) {
            errors += FieldError("expiryYear", "CARD_EXPIRED", "Card has expired.")
        }

        val expectedCvcLen = brand.cvcLength
        if (!cvcDigits.all { it.isDigit() } || cvcDigits.length != expectedCvcLen) {
            errors += FieldError(
                field = "cvc",
                code = "INVALID_CVC",
                message = "${brand.displayName} security code (CVC) must be $expectedCvcLen digits.",
            )
        }

        if (cardholderName != null && cardholderName.isBlank()) {
            errors += FieldError("cardholderName", "REQUIRED", "Cardholder name cannot be blank.")
        }

        return CardValidationResult(
            valid = errors.isEmpty(),
            brand = brand,
            normalizedNumber = digits,
            last4 = digits.takeLast(4),
            normalizedExpiryYear = fullYear,
            fieldErrors = errors,
        )
    }

    fun formatCardNumber(rawInput: String): String {
        val digits = stripNonDigits(rawInput).take(19)
        val brand = detectBrand(digits)
        return if (brand == CardBrand.AMEX) {
            buildString {
                digits.forEachIndexed { index, ch ->
                    if (index == 4 || index == 10) append(' ')
                    append(ch)
                }
            }
        } else {
            digits.chunked(4).joinToString(" ")
        }
    }

    fun maskCardNumber(last4: String, brand: CardBrand = CardBrand.UNKNOWN): String {
        val cleanLast4 = last4.takeLast(4).padStart(4, '*')
        return if (brand == CardBrand.AMEX) {
            "•••• •••••• •$cleanLast4"
        } else {
            "•••• •••• •••• $cleanLast4"
        }
    }

    fun formatExpiry(month: Int, year: Int): String =
        "%02d/%02d".format(month.coerceIn(1, 12), normalizeYear(year) % 100)
}
