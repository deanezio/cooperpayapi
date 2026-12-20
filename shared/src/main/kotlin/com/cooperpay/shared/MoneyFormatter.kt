package com.cooperpay.shared

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

object MoneyFormatter {

    fun currencyPrefix(currency: String): String = when (currency.trim().uppercase()) {
        "USD" -> "$"
        "EUR" -> "€"
        "GBP" -> "£"
        "ZMW" -> "ZMW "
        else -> "${currency.trim().uppercase()} "
    }

    fun formatMinorUnits(amountMinor: Long, currency: String): String {
        val normalizedCurrency = currency.trim().uppercase()
        val negative = amountMinor < 0
        val absMinor = kotlin.math.abs(amountMinor)
        val major = absMinor / 100
        val minor = absMinor % 100
        val formattedNumber = String.format(Locale.US, "%,d.%02d", major, minor)
        val sign = if (negative) "-" else ""
        return "$sign${currencyPrefix(normalizedCurrency)}$formattedNumber"
    }

    fun parseMajorToMinor(rawMajorAmount: String): Long? {
        val cleaned = rawMajorAmount.trim().replace(",", "")
        if (cleaned.isEmpty()) return null
        return try {
            val bd = BigDecimal(cleaned).setScale(2, RoundingMode.HALF_UP)
            val minor = bd.movePointRight(2).longValueExact()
            if (minor > 0L) minor else null
        } catch (_: Exception) {
            null
        }
    }
}
