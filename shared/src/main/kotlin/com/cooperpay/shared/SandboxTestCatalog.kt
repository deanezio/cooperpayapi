package com.cooperpay.shared

sealed class SandboxProcessingDecision {
    data object Approve : SandboxProcessingDecision()
    data class RequireThreeDs(val otpHint: String) : SandboxProcessingDecision()
    data class RequireMobileMoneyPrompt(val provider: MobileMoneyProvider, val pinHint: String) : SandboxProcessingDecision()
    data class RequireBankTransferInstructions(val rail: BankTransferRail) : SandboxProcessingDecision()
    data class Decline(val code: String, val message: String) : SandboxProcessingDecision()
}

object SandboxTestCatalog {
    const val THREE_DS_APPROVE_OTP = "123456"
    const val THREE_DS_FAIL_OTP = "000000"
    const val MOBILE_MONEY_APPROVE_PIN = "1234"
    const val MOBILE_MONEY_CANCEL_PIN = "0000"

    const val CARD_VISA_SUCCESS = "4242424242424242"
    const val CARD_MASTERCARD_SUCCESS = "5555555555554444"
    const val CARD_AMEX_SUCCESS = "378282246310005"
    const val CARD_3DS_CHALLENGE = "4000002500003155"
    const val CARD_INSUFFICIENT_FUNDS = "4000000000009995"
    const val CARD_GENERIC_DECLINE = "4000000000000002"
    const val CARD_EXPIRED_DECLINE = "4000000000000069"
    const val CARD_INCORRECT_CVC = "4000000000000127"
    const val CARD_SUSPECTED_FRAUD = "4000000000000341"

    val testCards: List<SandboxTestCardDto> = listOf(
        SandboxTestCardDto(
            label = "Visa — Instant Approval",
            brand = CardBrand.VISA,
            cardNumber = CARD_VISA_SUCCESS,
            expiryMonth = 12,
            expiryYear = 2030,
            cvc = "424",
            expectedOutcome = "Immediate approval (or authorization hold in Manual Capture mode)",
        ),
        SandboxTestCardDto(
            label = "Mastercard — Instant Approval",
            brand = CardBrand.MASTERCARD,
            cardNumber = CARD_MASTERCARD_SUCCESS,
            expiryMonth = 11,
            expiryYear = 2030,
            cvc = "555",
            expectedOutcome = "Immediate approval",
        ),
        SandboxTestCardDto(
            label = "Amex — Instant Approval",
            brand = CardBrand.AMEX,
            cardNumber = CARD_AMEX_SUCCESS,
            expiryMonth = 10,
            expiryYear = 2030,
            cvc = "1234",
            expectedOutcome = "Immediate approval (4-digit CVC)",
        ),
        SandboxTestCardDto(
            label = "Visa — 3DS2 OTP Challenge",
            brand = CardBrand.VISA,
            cardNumber = CARD_3DS_CHALLENGE,
            expiryMonth = 12,
            expiryYear = 2030,
            cvc = "315",
            expectedOutcome = "Requires 3DS2 OTP ($THREE_DS_APPROVE_OTP approves, $THREE_DS_FAIL_OTP fails)",
        ),
        SandboxTestCardDto(
            label = "Visa — Insufficient Funds",
            brand = CardBrand.VISA,
            cardNumber = CARD_INSUFFICIENT_FUNDS,
            expiryMonth = 12,
            expiryYear = 2030,
            cvc = "995",
            expectedOutcome = "Declined with insufficient_funds",
        ),
        SandboxTestCardDto(
            label = "Visa — Card Declined",
            brand = CardBrand.VISA,
            cardNumber = CARD_GENERIC_DECLINE,
            expiryMonth = 12,
            expiryYear = 2030,
            cvc = "002",
            expectedOutcome = "Declined with card_declined",
        ),
        SandboxTestCardDto(
            label = "Visa — Issuer Expired",
            brand = CardBrand.VISA,
            cardNumber = CARD_EXPIRED_DECLINE,
            expiryMonth = 12,
            expiryYear = 2030,
            cvc = "069",
            expectedOutcome = "Declined with expired_card",
        ),
        SandboxTestCardDto(
            label = "Visa — Suspected Fraud",
            brand = CardBrand.VISA,
            cardNumber = CARD_SUSPECTED_FRAUD,
            expiryMonth = 12,
            expiryYear = 2030,
            cvc = "341",
            expectedOutcome = "Declined with suspected_fraud",
        ),
    )

    val testMobileMoneyNumbers: List<SandboxTestMobileMoneyDto> = listOf(
        SandboxTestMobileMoneyDto(
            label = "MTN MoMo — Prompt (PIN 1234)",
            provider = MobileMoneyProvider.MTN_MOMO_ZM,
            phoneNumber = "0961234567",
            expectedOutcome = "Triggers STK/USSD push prompt; confirm with PIN $MOBILE_MONEY_APPROVE_PIN",
        ),
        SandboxTestMobileMoneyDto(
            label = "Airtel Money — Instant Approve",
            provider = MobileMoneyProvider.AIRTEL_MONEY_ZM,
            phoneNumber = "0971111111",
            expectedOutcome = "Immediate approval (numbers ending in 1111)",
        ),
        SandboxTestMobileMoneyDto(
            label = "Zamtel Kwacha — Prompt (PIN 1234)",
            provider = MobileMoneyProvider.ZAMTEL_KWACHA,
            phoneNumber = "0951234567",
            expectedOutcome = "Triggers USSD approval prompt; confirm with PIN $MOBILE_MONEY_APPROVE_PIN",
        ),
        SandboxTestMobileMoneyDto(
            label = "MTN MoMo — Insufficient Balance",
            provider = MobileMoneyProvider.MTN_MOMO_ZM,
            phoneNumber = "0969999999",
            expectedOutcome = "Declined with insufficient_funds (numbers ending in 9999)",
        ),
        SandboxTestMobileMoneyDto(
            label = "Airtel Money — User Canceled",
            provider = MobileMoneyProvider.AIRTEL_MONEY_ZM,
            phoneNumber = "0970000000",
            expectedOutcome = "Declined with customer_canceled (numbers ending in 0000)",
        ),
    )

    fun evaluateCard(rawCardNumber: String): SandboxProcessingDecision {
        val digits = CardValidator.stripNonDigits(rawCardNumber)
        return when (digits) {
            CARD_3DS_CHALLENGE -> SandboxProcessingDecision.RequireThreeDs(
                otpHint = "Enter OTP $THREE_DS_APPROVE_OTP to approve, or $THREE_DS_FAIL_OTP to simulate failed authentication.",
            )
            CARD_INSUFFICIENT_FUNDS -> SandboxProcessingDecision.Decline(
                code = "insufficient_funds",
                message = "The card has insufficient funds to complete the purchase.",
            )
            CARD_GENERIC_DECLINE -> SandboxProcessingDecision.Decline(
                code = "card_declined",
                message = "The issuing bank declined this transaction.",
            )
            CARD_EXPIRED_DECLINE -> SandboxProcessingDecision.Decline(
                code = "expired_card",
                message = "The issuing bank reported that this card is expired.",
            )
            CARD_INCORRECT_CVC -> SandboxProcessingDecision.Decline(
                code = "incorrect_cvc",
                message = "The card security code (CVC) did not match issuer records.",
            )
            CARD_SUSPECTED_FRAUD -> SandboxProcessingDecision.Decline(
                code = "suspected_fraud",
                message = "Transaction blocked by Cooper Pay fraud screening rules.",
            )
            else -> SandboxProcessingDecision.Approve
        }
    }

    fun evaluateMobileMoney(
        provider: MobileMoneyProvider,
        normalizedPhone: String,
    ): SandboxProcessingDecision {
        val digits = normalizedPhone.filter { it.isDigit() }
        return when {
            digits.endsWith("9999") -> SandboxProcessingDecision.Decline(
                code = "insufficient_funds",
                message = "${provider.displayName} subscriber wallet has insufficient funds.",
            )
            digits.endsWith("0000") -> SandboxProcessingDecision.Decline(
                code = "customer_canceled",
                message = "${provider.displayName} customer canceled the approval prompt.",
            )
            digits.endsWith("1111") -> SandboxProcessingDecision.Approve
            else -> SandboxProcessingDecision.RequireMobileMoneyPrompt(
                provider = provider,
                pinHint = "Enter sandbox PIN $MOBILE_MONEY_APPROVE_PIN to approve on ${provider.displayName} (${provider.ussdCode}).",
            )
        }
    }

    fun maskPhone(normalizedPhone: String): String {
        val clean = normalizedPhone.trim()
        if (clean.length <= 6) return clean
        return "${clean.take(6)}***${clean.takeLast(3)}"
    }
}
