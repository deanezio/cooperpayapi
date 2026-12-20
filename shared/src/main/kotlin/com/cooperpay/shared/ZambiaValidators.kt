package com.cooperpay.shared

import java.net.URI

object ZambiaValidators {
    private val TPIN_REGEX = Regex("^\\d{10}$")
    private val BRANCH_ID_REGEX = Regex("^\\d{3}$")
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val ZAMBIA_SUBSCRIBER_REGEX = Regex("^(95|96|97|75|76|77)\\d{7}$")
    private val IPV4_SEGMENT = "(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)"
    private val IPV4_OR_CIDR_REGEX = Regex("^$IPV4_SEGMENT\\.$IPV4_SEGMENT\\.$IPV4_SEGMENT\\.$IPV4_SEGMENT(/([0-9]|[12][0-9]|3[0-2]))?$")
    private val IPV6_OR_CIDR_REGEX = Regex("^[0-9a-fA-F:]+(/([0-9]|[1-9][0-9]|1[01][0-9]|12[0-8]))?$")
    private val SUPPORTED_CURRENCIES = setOf("ZMW", "USD")

    /**
     * Validates a 10-digit Zambia Revenue Authority (ZRA) TPIN.
     */
    fun isValidZraTpin(tpin: String): Boolean = TPIN_REGEX.matches(tpin.trim())

    /**
     * Validates a 3-digit ZRA Smart Invoice Branch Office Identifier (bhfId, e.g., "000").
     */
    fun isValidZraBranchId(bhfId: String): Boolean = BRANCH_ID_REGEX.matches(bhfId.trim())

    /**
     * Validates an email address format.
     */
    fun isValidEmail(email: String): Boolean = EMAIL_REGEX.matches(email.trim())

    /**
     * Validates supported Cooper Pay settlement currencies.
     */
    fun isSupportedCurrency(currency: String): Boolean =
        SUPPORTED_CURRENCIES.contains(currency.trim().uppercase())

    /**
     * Normalizes Zambian mobile numbers to E.164 (+260XXXXXXXXX).
     * Supports local formats (097..., 096..., 095..., 077..., 076..., 075...)
     * and international formats (260..., +260...).
     */
    fun normalizeZambianPhone(raw: String): String? {
        val cleaned = raw.trim().replace(Regex("[\\s\\-()]"), "")
        val localNineDigits = when {
            cleaned.startsWith("+260") -> cleaned.removePrefix("+260")
            cleaned.startsWith("260") -> cleaned.removePrefix("260")
            cleaned.startsWith("0") -> cleaned.removePrefix("0")
            else -> cleaned
        }
        return if (ZAMBIA_SUBSCRIBER_REGEX.matches(localNineDigits)) {
            "+260$localNineDigits"
        } else {
            null
        }
    }

    /**
     * Maps a valid Zambian MSISDN to its corresponding mobile money rail.
     */
    fun detectMobileMoneyChannel(rawPhone: String): PaymentChannel? {
        val normalized = normalizeZambianPhone(rawPhone) ?: return null
        val prefix = normalized.removePrefix("+260").take(2)
        return when (prefix) {
            "96", "76" -> PaymentChannel.MTN_MOMO_ZM
            "97", "77" -> PaymentChannel.AIRTEL_MONEY_ZM
            "95", "75" -> PaymentChannel.ZAMTEL_KWACHA
            else -> null
        }
    }

    /**
     * Validates webhook/callback URLs. Production requires HTTPS; sandbox permits localhost HTTP.
     */
    fun isValidCallbackUrl(url: String, requireHttps: Boolean): Boolean {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return false
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase() ?: return false
            val host = uri.host?.lowercase() ?: return false
            if (requireHttps) {
                scheme == "https"
            } else {
                scheme == "https" || (scheme == "http" && (host == "localhost" || host == "127.0.0.1"))
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Validates a comma-separated IP whitelist string (IPv4, IPv6, or CIDR notation, e.g. "127.0.0.1, 41.72.99.0/24").
     */
    fun isValidIpWhitelist(raw: String): Boolean {
        val entries = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (entries.isEmpty()) return false
        return entries.all { entry ->
            IPV4_OR_CIDR_REGEX.matches(entry) || (entry.contains(":") && IPV6_OR_CIDR_REGEX.matches(entry))
        }
    }

    /**
     * Computes Cooper Pay's Zambian compliance/KYC document checklist based on entity type
     * and whether ZRA Smart Invoice fiscalization is enabled.
     */
    fun requiredDocumentsFor(
        businessType: BusinessType,
        smartInvoiceEnabled: Boolean,
    ): List<KycRequirementItem> {
        val items = mutableListOf<KycRequirementItem>()

        when (businessType) {
            BusinessType.LIMITED_COMPANY -> {
                items += KycRequirementItem(
                    documentType = KycDocumentType.PACRA_CERTIFICATE,
                    title = "PACRA Certificate of Incorporation",
                    description = "Certified copy of PACRA Certificate of Incorporation and Share Capital / Directors list (Form 3 / printout).",
                    mandatory = true,
                )
                items += KycRequirementItem(
                    documentType = KycDocumentType.BOARD_RESOLUTION,
                    title = "Board Resolution / Signatory Authorization",
                    description = "Signed Board Resolution authorizing Cooper Pay API onboarding and naming authorized signatories.",
                    mandatory = true,
                )
            }
            BusinessType.SOLE_PROPRIETORSHIP, BusinessType.PARTNERSHIP -> {
                items += KycRequirementItem(
                    documentType = KycDocumentType.PACRA_CERTIFICATE,
                    title = "PACRA Certificate of Registration (Business Name)",
                    description = "Certified copy of PACRA Business Name Registration certificate.",
                    mandatory = true,
                )
            }
            BusinessType.GOVERNMENT_MDA -> {
                items += KycRequirementItem(
                    documentType = KycDocumentType.MDA_AUTHORIZATION_LETTER,
                    title = "MDA / Ministry Authorization Letter",
                    description = "Official authorization letter from the Controlling Officer / Permanent Secretary approving Cooper Pay collection.",
                    mandatory = true,
                )
            }
            BusinessType.NGO_TRUST -> {
                items += KycRequirementItem(
                    documentType = KycDocumentType.PACRA_CERTIFICATE,
                    title = "Certificate of Registration (Registrar of Societies / NGO)",
                    description = "Certified registration certificate from the Registrar of Societies or PACRA.",
                    mandatory = true,
                )
                items += KycRequirementItem(
                    documentType = KycDocumentType.BOARD_RESOLUTION,
                    title = "Trustees / Board Authorization Resolution",
                    description = "Signed resolution authorizing Cooper Pay integration and settlement account.",
                    mandatory = true,
                )
            }
        }

        items += KycRequirementItem(
            documentType = KycDocumentType.ZRA_TPIN_CERTIFICATE,
            title = "ZRA TPIN Certificate",
            description = "Official 10-digit Zambia Revenue Authority (ZRA) Taxpayer Identification Number certificate.",
            mandatory = true,
        )

        if (businessType != BusinessType.GOVERNMENT_MDA) {
            items += KycRequirementItem(
                documentType = KycDocumentType.ZRA_TAX_CLEARANCE,
                title = "Valid ZRA Tax Clearance Certificate (TCC)",
                description = "Current valid Tax Clearance Certificate issued by ZRA.",
                mandatory = true,
            )
            items += KycRequirementItem(
                documentType = KycDocumentType.DIRECTORS_ID,
                title = "Directors / Beneficial Owners NRC or Passport",
                description = "Certified copies of Zambian NRC or Passport for directors/owners holding >= 10% ownership.",
                mandatory = true,
            )
            items += KycRequirementItem(
                documentType = KycDocumentType.PROOF_OF_ADDRESS,
                title = "Proof of Business Physical Address",
                description = "Recent ZESCO/water utility bill, council rate receipt, or signed tenancy agreement (< 3 months old).",
                mandatory = true,
            )
        }

        items += KycRequirementItem(
            documentType = KycDocumentType.BANK_CONFIRMATION_LETTER,
            title = "Bank Account Confirmation Letter",
            description = "Official letter from your Zambian commercial bank confirming ZMW (and optional USD) settlement account details.",
            mandatory = true,
        )

        items += KycRequirementItem(
            documentType = KycDocumentType.ZRA_SMART_INVOICE_APPROVAL,
            title = "ZRA Smart Invoice VSDC / OSCU Activation Details",
            description = "Confirmation of ZRA Smart Invoice VSDC service registration including Branch ID (bhfId) and Device Serial Number (dvcSrlNo).",
            mandatory = smartInvoiceEnabled,
        )

        return items
    }
}
