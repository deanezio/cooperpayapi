package com.cooperpay.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ZambiaValidatorsTest {

    @Test
    fun validatesZraTpinAndBranchId() {
        assertTrue(ZambiaValidators.isValidZraTpin("1001234567"))
        assertFalse(ZambiaValidators.isValidZraTpin("100123456"))
        assertFalse(ZambiaValidators.isValidZraTpin("10012345678"))
        assertFalse(ZambiaValidators.isValidZraTpin("100123456A"))

        assertTrue(ZambiaValidators.isValidZraBranchId("000"))
        assertTrue(ZambiaValidators.isValidZraBranchId("012"))
        assertFalse(ZambiaValidators.isValidZraBranchId("00"))
        assertFalse(ZambiaValidators.isValidZraBranchId("0001"))
    }

    @Test
    fun normalizesZambianMobileNumbersAndDetectsRails() {
        assertEquals("+260971234567", ZambiaValidators.normalizeZambianPhone("0971234567"))
        assertEquals("+260961234567", ZambiaValidators.normalizeZambianPhone("260 961-234-567"))
        assertEquals("+260951234567", ZambiaValidators.normalizeZambianPhone("+260951234567"))
        assertEquals("+260771234567", ZambiaValidators.normalizeZambianPhone("0771234567"))
        assertNull(ZambiaValidators.normalizeZambianPhone("+256771234567")) // Uganda number rejected
        assertNull(ZambiaValidators.normalizeZambianPhone("0991234567")) // Unsupported ZM prefix

        assertEquals(PaymentChannel.AIRTEL_MONEY_ZM, ZambiaValidators.detectMobileMoneyChannel("0971234567"))
        assertEquals(PaymentChannel.MTN_MOMO_ZM, ZambiaValidators.detectMobileMoneyChannel("0961234567"))
        assertEquals(PaymentChannel.ZAMTEL_KWACHA, ZambiaValidators.detectMobileMoneyChannel("0951234567"))
    }

    @Test
    fun validatesCallbackUrlsByEnvironment() {
        assertTrue(ZambiaValidators.isValidCallbackUrl("https://api.acmecommerce.co.zm/webhook", requireHttps = true))
        assertFalse(ZambiaValidators.isValidCallbackUrl("http://localhost:8080/webhook", requireHttps = true))
        assertTrue(ZambiaValidators.isValidCallbackUrl("http://localhost:8080/webhook", requireHttps = false))
        assertFalse(ZambiaValidators.isValidCallbackUrl("http://api.acmecommerce.co.zm/webhook", requireHttps = false))
    }

    @Test
    fun validatesIpWhitelistEntries() {
        assertTrue(ZambiaValidators.isValidIpWhitelist("127.0.0.1"))
        assertTrue(ZambiaValidators.isValidIpWhitelist("127.0.0.1, 41.72.99.0/24, ::1"))
        assertFalse(ZambiaValidators.isValidIpWhitelist("999.10.10.1"))
        assertFalse(ZambiaValidators.isValidIpWhitelist("not-an-ip"))
        assertFalse(ZambiaValidators.isValidIpWhitelist("   "))
    }

    @Test
    fun computesEntitySpecificZambianKycChecklist() {
        val companyWithSmartInvoice = ZambiaValidators.requiredDocumentsFor(
            businessType = BusinessType.LIMITED_COMPANY,
            smartInvoiceEnabled = true,
        )
        val mandatoryCompanyTypes = companyWithSmartInvoice.filter { it.mandatory }.map { it.documentType }.toSet()
        assertTrue(KycDocumentType.PACRA_CERTIFICATE in mandatoryCompanyTypes)
        assertTrue(KycDocumentType.BOARD_RESOLUTION in mandatoryCompanyTypes)
        assertTrue(KycDocumentType.ZRA_TPIN_CERTIFICATE in mandatoryCompanyTypes)
        assertTrue(KycDocumentType.ZRA_TAX_CLEARANCE in mandatoryCompanyTypes)
        assertTrue(KycDocumentType.ZRA_SMART_INVOICE_APPROVAL in mandatoryCompanyTypes)

        val mdaNoSmartInvoice = ZambiaValidators.requiredDocumentsFor(
            businessType = BusinessType.GOVERNMENT_MDA,
            smartInvoiceEnabled = false,
        )
        val mandatoryMdaTypes = mdaNoSmartInvoice.filter { it.mandatory }.map { it.documentType }.toSet()
        assertTrue(KycDocumentType.MDA_AUTHORIZATION_LETTER in mandatoryMdaTypes)
        assertTrue(KycDocumentType.ZRA_TPIN_CERTIFICATE in mandatoryMdaTypes)
        assertTrue(KycDocumentType.BANK_CONFIRMATION_LETTER in mandatoryMdaTypes)
        assertFalse(KycDocumentType.PACRA_CERTIFICATE in mandatoryMdaTypes)
        assertFalse(KycDocumentType.ZRA_SMART_INVOICE_APPROVAL in mandatoryMdaTypes)
    }
}
