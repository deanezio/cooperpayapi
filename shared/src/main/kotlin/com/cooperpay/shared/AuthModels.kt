package com.cooperpay.shared

import kotlinx.serialization.Serializable

@Serializable
enum class AuthLevel {
    PUBLIC_KEY,
    PUBLIC_AND_SECRET_KEY,
}

@Serializable
data class AuthVerificationResponse(
    val authenticated: Boolean = true,
    val authLevel: AuthLevel,
    val environment: EnvironmentMode,
    val merchantId: String,
    val merchantCode: String,
    val businessName: String,
    val onboardingStatus: OnboardingStatus,
    val accountId: String,
    val accountCode: String,
    val accountName: String,
    val channelType: MerchantChannelType,
    val settlementCurrency: String,
    val publicKey: String,
    val zraSmartInvoiceEnabled: Boolean,
    val zraTpin: String,
    val zraBranchId: String,
    val lastUsedAt: String? = null,
)

@Serializable
data class RegeneratedSecretKeyResponse(
    val credentialId: String,
    val accountId: String,
    val accountCode: String,
    val environment: EnvironmentMode,
    val baseUrl: String,
    val publicKey: String,
    val signingKey: String,
    val secretKey: String,
    val rotatedAt: String,
    val securityNotice: String = "Only your secret-key was regenerated; public-key and signing-key remain unchanged. Store this new secretKey securely; it will not be shown again.",
)

@Serializable
data class RegeneratedKeySetResponse(
    val credentialId: String,
    val accountId: String,
    val accountCode: String,
    val environment: EnvironmentMode,
    val baseUrl: String,
    val publicKey: String,
    val signingKey: String,
    val secretKey: String,
    val revokedPublicKey: String? = null,
    val createdAt: String,
    val securityNotice: String = "A fresh set of public-key, signing-key, and secret-key has been generated and previous keys for this environment were revoked. Store your secretKey securely; it will not be shown again.",
)

@Serializable
data class RevokeCredentialRequest(
    val reason: String? = null,
)

@Serializable
data class RevokedCredentialResponse(
    val credentialId: String,
    val accountId: String,
    val publicKey: String,
    val environment: EnvironmentMode,
    val status: CredentialStatus,
    val revokedAt: String,
    val reason: String? = null,
)
