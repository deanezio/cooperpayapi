package com.cooperpay.shared

import kotlinx.serialization.Serializable

@Serializable
enum class EnvironmentMode {
    SANDBOX,
    PRODUCTION,
}

@Serializable
enum class BusinessType {
    LIMITED_COMPANY,
    SOLE_PROPRIETORSHIP,
    PARTNERSHIP,
    GOVERNMENT_MDA,
    NGO_TRUST,
}

@Serializable
enum class MerchantChannelType {
    MOBILE_APP,
    WEBSITE,
    POS,
    GOVERNMENT_MDA,
    API_BACKEND,
}

@Serializable
enum class PaymentChannel {
    MTN_MOMO_ZM,
    AIRTEL_MONEY_ZM,
    ZAMTEL_KWACHA,
    VISA_CARD,
    MASTERCARD,
    BANK_TRANSFER_NFS,
}

@Serializable
enum class OnboardingStatus {
    PENDING_DOCUMENTS,
    UNDER_REVIEW,
    SANDBOX_APPROVED,
    APPROVED_LIVE,
    REJECTED,
    SUSPENDED,
}

@Serializable
enum class KycDocumentType {
    PACRA_CERTIFICATE,
    ZRA_TPIN_CERTIFICATE,
    ZRA_TAX_CLEARANCE,
    DIRECTORS_ID,
    BANK_CONFIRMATION_LETTER,
    BOARD_RESOLUTION,
    PROOF_OF_ADDRESS,
    MDA_AUTHORIZATION_LETTER,
    ZRA_SMART_INVOICE_APPROVAL,
}

@Serializable
enum class DocumentReviewStatus {
    SUBMITTED,
    APPROVED,
    REJECTED,
}

@Serializable
enum class CredentialStatus {
    ACTIVE,
    REVOKED,
}

@Serializable
data class ZraSmartInvoiceConfig(
    val enabled: Boolean = false,
    val tpin: String? = null,
    val bhfId: String = CooperPayConstants.DEFAULT_ZRA_BRANCH_ID,
    val dvcSrlNo: String? = null,
    val vatRegistered: Boolean = false,
    val vsdcBaseUrl: String? = null,
)

@Serializable
data class SettlementBankDetails(
    val bankName: String,
    val branchName: String,
    val accountName: String,
    val accountNumber: String,
    val currency: String = CooperPayConstants.DEFAULT_CURRENCY,
    val swiftOrBranchCode: String? = null,
)

@Serializable
data class MerchantRegistrationRequest(
    val businessName: String,
    val tradingName: String? = null,
    val businessType: BusinessType,
    val pacraRegistrationNumber: String? = null,
    val zraTpin: String,
    val contactFullName: String,
    val contactEmail: String,
    val contactPhone: String,
    val emailVerified: Boolean = true,
    val physicalAddress: String,
    val province: String,
    val district: String,
    val websiteUrl: String? = null,
    val callbackUrl: String? = null,
    val defaultAccountName: String? = null,
    val defaultChannelType: MerchantChannelType = MerchantChannelType.API_BACKEND,
    val countryCode: String = SupportedCountriesRegistry.DEFAULT_COUNTRY_CODE,
    val requestedPaymentChannels: List<PaymentChannel> = listOf(
        PaymentChannel.MTN_MOMO_ZM,
        PaymentChannel.AIRTEL_MONEY_ZM,
        PaymentChannel.ZAMTEL_KWACHA,
        PaymentChannel.VISA_CARD,
        PaymentChannel.MASTERCARD,
    ),
    val requestedTransactionMethods: List<TransactionMethod>? = null,
    val requestedTransactionTypes: List<TransactionType> = listOf(TransactionType.COLLECTION),
    val settlementBank: SettlementBankDetails? = null,
    val zraSmartInvoice: ZraSmartInvoiceConfig = ZraSmartInvoiceConfig(),
)

@Serializable
data class CreateMerchantAccountRequest(
    val accountName: String,
    val channelType: MerchantChannelType,
    val countryCode: String = SupportedCountriesRegistry.DEFAULT_COUNTRY_CODE,
    val callbackUrl: String? = null,
    val servicePaymentNotificationsUrl: String? = null,
    val ipWhitelist: String? = null,
    val settlementCurrency: String = CooperPayConstants.DEFAULT_CURRENCY,
    val enabledTransactionMethods: List<TransactionMethod> = listOf(
        TransactionMethod.MOBILE_MONEY,
        TransactionMethod.BANK_CARD,
    ),
    val enabledTransactionTypes: List<TransactionType> = listOf(TransactionType.COLLECTION),
    val enabledCurrencies: List<String>? = null,
    val zraBranchId: String = CooperPayConstants.DEFAULT_ZRA_BRANCH_ID,
    val zraDeviceSerialNo: String? = null,
    val smartInvoiceEnabled: Boolean = false,
)

@Serializable
data class UpdateMerchantAccountRequest(
    val countryCode: String? = null,
    val callbackUrl: String? = null,
    val servicePaymentNotificationsUrl: String? = null,
    val ipWhitelist: String? = null,
    val enabledTransactionMethods: List<TransactionMethod>? = null,
    val enabledTransactionTypes: List<TransactionType>? = null,
    val enabledCurrencies: List<String>? = null,
    val active: Boolean? = null,
    val zraBranchId: String? = null,
    val zraDeviceSerialNo: String? = null,
    val smartInvoiceEnabled: Boolean? = null,
)

@Serializable
data class SubmitKycDocumentRequest(
    val documentType: KycDocumentType,
    val fileName: String,
    val documentReference: String,
    val mimeType: String = "application/pdf",
    val sha256Checksum: String? = null,
    val notes: String? = null,
)

@Serializable
data class DocumentDecision(
    val documentType: KycDocumentType,
    val status: DocumentReviewStatus,
    val notes: String? = null,
)

@Serializable
data class ComplianceReviewRequest(
    val reviewerName: String,
    val decision: OnboardingStatus,
    val notes: String? = null,
    val documentDecisions: List<DocumentDecision> = emptyList(),
    val autoProvisionCredentials: Boolean = true,
)

@Serializable
data class ProvisionCredentialsRequest(
    val accountId: String,
    val environment: EnvironmentMode,
    val label: String? = null,
    val rotateExisting: Boolean = false,
)

@Serializable
data class GenerateSecretKeyRequest(
    val environment: EnvironmentMode = EnvironmentMode.SANDBOX,
)

@Serializable
data class GenerateNewKeysRequest(
    val environment: EnvironmentMode = EnvironmentMode.SANDBOX,
    val label: String? = null,
)

@Serializable
data class KycRequirementItem(
    val documentType: KycDocumentType,
    val title: String,
    val description: String,
    val mandatory: Boolean,
)

@Serializable
data class RegistrationRequirementsResponse(
    val platformName: String,
    val complianceEmail: String,
    val sandboxBaseUrl: String,
    val productionBaseUrl: String,
    val apiVersionHeader: String,
    val currentApiVersion: String,
    val businessType: BusinessType,
    val smartInvoiceEnabled: Boolean,
    val supportedPaymentChannels: List<PaymentChannel>,
    val requiredDocuments: List<KycRequirementItem>,
    val zraSmartInvoiceFields: List<String>,
    val onboardingSteps: List<String>,
)

@Serializable
data class MerchantAccountDto(
    val id: String,
    val merchantId: String,
    val accountCode: String,
    val accountName: String,
    val channelType: MerchantChannelType,
    val countryCode: String = SupportedCountriesRegistry.DEFAULT_COUNTRY_CODE,
    val callbackUrl: String? = null,
    val servicePaymentNotificationsUrl: String? = null,
    val ipWhitelist: String? = null,
    val settlementCurrency: String,
    val enabledTransactionMethods: List<TransactionMethod> = listOf(
        TransactionMethod.MOBILE_MONEY,
        TransactionMethod.BANK_CARD,
    ),
    val enabledTransactionTypes: List<TransactionType> = listOf(TransactionType.COLLECTION),
    val enabledCurrencies: List<String> = listOf(CooperPayConstants.DEFAULT_CURRENCY),
    val zraBranchId: String,
    val zraDeviceSerialNo: String? = null,
    val smartInvoiceEnabled: Boolean,
    val active: Boolean,
    val approved: Boolean = false,
    val createdAt: String,
)

@Serializable
data class MerchantSummaryDto(
    val id: String,
    val merchantCode: String,
    val businessName: String,
    val tradingName: String? = null,
    val businessType: BusinessType,
    val zraTpin: String,
    val contactFullName: String,
    val contactEmail: String,
    val contactPhone: String,
    val emailVerified: Boolean = true,
    val status: OnboardingStatus,
    val smartInvoiceEnabled: Boolean,
    val accountCount: Int,
    val createdAt: String,
)

@Serializable
data class KycDocumentDto(
    val id: String,
    val documentType: KycDocumentType,
    val fileName: String,
    val documentReference: String,
    val mimeType: String,
    val sha256Checksum: String? = null,
    val status: DocumentReviewStatus,
    val notes: String? = null,
    val uploadedAt: String,
    val reviewedAt: String? = null,
    val reviewedBy: String? = null,
)

@Serializable
data class ApiCredentialSummaryDto(
    val id: String,
    val accountId: String,
    val environment: EnvironmentMode,
    val publicKey: String,
    val signingKey: String,
    val secretKeyStatus: String = "HASHED_PROTECTED",
    val label: String? = null,
    val status: CredentialStatus,
    val createdAt: String,
    val secretRotatedAt: String? = null,
    val lastUsedAt: String? = null,
    val revokedAt: String? = null,
)

@Serializable
data class AccountCredentialsResponse(
    val merchantId: String,
    val merchantCode: String,
    val accountId: String,
    val accountCode: String,
    val accountName: String,
    val credentials: List<ApiCredentialSummaryDto>,
    val securityNotice: String = "Public key and signing key are shown in plain text. Secret keys are strongly hashed and never displayed here — use Generate Secret Key to issue a new secret key.",
)

@Serializable
data class ProvisionedCredentialDto(
    val id: String,
    val accountId: String,
    val accountCode: String,
    val environment: EnvironmentMode,
    val baseUrl: String,
    val publicKey: String,
    val signingKey: String,
    val secretKey: String? = null,
    val label: String? = null,
    val createdAt: String,
    val securityNotice: String = "Store your secretKey securely. It will not be shown again.",
)

@Serializable
data class MerchantOnboardingProfileDto(
    val id: String,
    val merchantCode: String,
    val businessName: String,
    val tradingName: String? = null,
    val businessType: BusinessType,
    val pacraRegistrationNumber: String? = null,
    val zraTpin: String,
    val contactFullName: String,
    val contactEmail: String,
    val contactPhone: String,
    val emailVerified: Boolean = true,
    val physicalAddress: String,
    val province: String,
    val district: String,
    val websiteUrl: String? = null,
    val status: OnboardingStatus,
    val complianceNotes: String? = null,
    val requestedPaymentChannels: List<PaymentChannel>,
    val settlementBank: SettlementBankDetails? = null,
    val zraSmartInvoice: ZraSmartInvoiceConfig,
    val accounts: List<MerchantAccountDto>,
    val documents: List<KycDocumentDto>,
    val missingRequiredDocuments: List<KycDocumentType>,
    val credentials: List<ApiCredentialSummaryDto>,
    val complianceEmail: String = CooperPayConstants.COMPLIANCE_EMAIL,
    val createdAt: String,
    val updatedAt: String,
)

@Serializable
data class ComplianceReviewResponse(
    val merchant: MerchantOnboardingProfileDto,
    val provisionedCredentials: List<ProvisionedCredentialDto> = emptyList(),
)
