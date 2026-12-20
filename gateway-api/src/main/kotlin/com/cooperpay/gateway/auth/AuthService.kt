package com.cooperpay.gateway.auth

import com.cooperpay.gateway.config.GatewayConfig
import com.cooperpay.gateway.plugins.CooperPayApiException
import com.cooperpay.gateway.security.ApiKeyGenerator
import com.cooperpay.shared.AuthLevel
import com.cooperpay.shared.AuthVerificationResponse
import com.cooperpay.shared.CooperPayConstants
import com.cooperpay.shared.CooperPayErrorCode
import com.cooperpay.shared.CredentialStatus
import com.cooperpay.shared.EnvironmentMode
import com.cooperpay.shared.FieldError
import com.cooperpay.shared.MerchantAccountCapabilitiesDto
import com.cooperpay.shared.MerchantChannelType
import com.cooperpay.shared.OnboardingStatus
import com.cooperpay.shared.RegeneratedKeySetResponse
import com.cooperpay.shared.RegeneratedSecretKeyResponse
import com.cooperpay.shared.RevokedCredentialResponse
import com.cooperpay.shared.SupportedCountriesRegistry
import com.cooperpay.shared.TransactionMethod
import com.cooperpay.shared.TransactionType
import java.time.Instant

data class AuthenticatedMerchantContext(
    val credentialId: String,
    val publicKey: String,
    val signingKey: String,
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
    val countryCode: String,
    val settlementCurrency: String,
    val enabledTransactionMethods: List<TransactionMethod>,
    val enabledTransactionTypes: List<TransactionType>,
    val enabledCurrencies: List<String>,
    val zraTpin: String,
    val zraBranchId: String,
    val zraDeviceSerialNo: String?,
    val zraSmartInvoiceEnabled: Boolean,
    val lastUsedAt: String?,
    internal val record: StoredCredentialRecord,
) {
    fun toVerificationResponse(): AuthVerificationResponse = AuthVerificationResponse(
        authenticated = true,
        authLevel = authLevel,
        environment = environment,
        merchantId = merchantId,
        merchantCode = merchantCode,
        businessName = businessName,
        onboardingStatus = onboardingStatus,
        accountId = accountId,
        accountCode = accountCode,
        accountName = accountName,
        channelType = channelType,
        settlementCurrency = settlementCurrency,
        publicKey = publicKey,
        zraSmartInvoiceEnabled = zraSmartInvoiceEnabled,
        zraTpin = zraTpin,
        zraBranchId = zraBranchId,
        lastUsedAt = lastUsedAt,
    )

    fun toCapabilitiesResponse(): MerchantAccountCapabilitiesDto {
        val country = SupportedCountriesRegistry.findByCode(countryCode) ?: SupportedCountriesRegistry.ZAMBIA
        return MerchantAccountCapabilitiesDto(
            merchantId = merchantId,
            merchantCode = merchantCode,
            accountId = accountId,
            accountCode = accountCode,
            accountName = accountName,
            environment = environment,
            countryCode = country.code,
            countryName = country.name,
            officialCurrency = country.officialCurrency,
            enabledTransactionMethods = enabledTransactionMethods,
            enabledTransactionTypes = enabledTransactionTypes,
            enabledCurrencies = enabledCurrencies,
            enabledProviders = SupportedCountriesRegistry.providersFor(
                countryCode = country.code,
                enabledMethods = enabledTransactionMethods,
                enabledCurrencies = enabledCurrencies,
            ),
            zraSmartInvoiceEnabled = zraSmartInvoiceEnabled,
        )
    }

    /**
     * Enforces "Merchant accounts will be enabled for only what they request" for upcoming payment endpoints.
     */
    fun assertCapabilityEnabled(
        requestedCountryCode: String,
        method: TransactionMethod,
        type: TransactionType,
        currency: String,
    ) {
        val normalizedCountry = requestedCountryCode.trim().uppercase()
        val normalizedCurrency = currency.trim().uppercase()

        if (!SupportedCountriesRegistry.isSupportedCountry(normalizedCountry)) {
            throw CooperPayApiException.unprocessableEntity(
                errorCode = CooperPayErrorCode.UNSUPPORTED_COUNTRY,
                message = "Country '$requestedCountryCode' is not supported on Cooper Pay.",
            )
        }
        if (normalizedCountry != countryCode) {
            throw CooperPayApiException.forbidden(
                errorCode = CooperPayErrorCode.METHOD_NOT_ENABLED_FOR_ACCOUNT,
                message = "Merchant account '$accountCode' is only enabled for country '$countryCode', not '$normalizedCountry'.",
            )
        }
        if (method !in enabledTransactionMethods) {
            throw CooperPayApiException.forbidden(
                errorCode = CooperPayErrorCode.METHOD_NOT_ENABLED_FOR_ACCOUNT,
                message = "Transaction method '${method.displayName}' is not enabled on merchant account '$accountCode'.",
            )
        }
        if (type !in enabledTransactionTypes) {
            throw CooperPayApiException.forbidden(
                errorCode = CooperPayErrorCode.METHOD_NOT_ENABLED_FOR_ACCOUNT,
                message = "Transaction type '$type' is not enabled on merchant account '$accountCode'.",
            )
        }
        if (normalizedCurrency !in enabledCurrencies ||
            !SupportedCountriesRegistry.isCurrencySupportedForMethod(normalizedCountry, method, normalizedCurrency)
        ) {
            throw CooperPayApiException.forbidden(
                errorCode = CooperPayErrorCode.METHOD_NOT_ENABLED_FOR_ACCOUNT,
                message = "Currency '$normalizedCurrency' for '${method.displayName}' is not enabled on merchant account '$accountCode'.",
            )
        }
    }
}

class AuthService(
    private val authRepository: AuthRepository,
    private val config: GatewayConfig,
) {

    fun authenticate(
        publicKeyHeader: String?,
        secretKeyHeader: String?,
        requireSecretKey: Boolean,
    ): AuthenticatedMerchantContext {
        val missingHeaders = mutableListOf<FieldError>()
        val publicKey = publicKeyHeader?.trim().orEmpty()
        val secretKey = secretKeyHeader?.trim().orEmpty()

        if (publicKey.isEmpty()) {
            missingHeaders += FieldError(
                field = CooperPayConstants.PUBLIC_KEY_HEADER,
                code = "REQUIRED_HEADER",
                message = "Provide header '${CooperPayConstants.PUBLIC_KEY_HEADER}' from your Cooper Pay merchant dashboard.",
            )
        }
        if (requireSecretKey && secretKey.isEmpty()) {
            missingHeaders += FieldError(
                field = CooperPayConstants.SECRET_KEY_HEADER,
                code = "REQUIRED_HEADER",
                message = "Provide header '${CooperPayConstants.SECRET_KEY_HEADER}' for this protected endpoint.",
            )
        }
        if (missingHeaders.isNotEmpty()) {
            throw CooperPayApiException.unauthorized(
                errorCode = CooperPayErrorCode.MISSING_REQUIRED_HEADER,
                message = "Unauthorized: missing required authentication header(s): ${missingHeaders.joinToString(", ") { it.field }}.",
                fieldErrors = missingHeaders,
            )
        }

        val record = authRepository.findByPublicKey(publicKey)
            ?: throw CooperPayApiException.unauthorized(
                errorCode = CooperPayErrorCode.INVALID_CREDENTIALS,
                message = "Unauthorized: invalid '${CooperPayConstants.PUBLIC_KEY_HEADER}' credential.",
            )

        if (record.credentialStatus == CredentialStatus.REVOKED) {
            throw CooperPayApiException.unauthorized(
                errorCode = CooperPayErrorCode.CREDENTIAL_REVOKED,
                message = "Unauthorized: this Cooper Pay API key pair has been revoked. Generate a new key pair or contact ${CooperPayConstants.SUPPORT_EMAIL}.",
            )
        }

        if (record.environment != config.environment) {
            throw CooperPayApiException.unauthorized(
                errorCode = CooperPayErrorCode.ENVIRONMENT_KEY_MISMATCH,
                message = "Unauthorized: '${record.environment}' key cannot be used on Cooper Pay '${config.environment}' endpoint.",
            )
        }

        val authLevel = if (requireSecretKey || secretKey.isNotEmpty()) {
            if (!ApiKeyGenerator.verifySecretKey(secretKey, record.secretKeyHash)) {
                throw CooperPayApiException.unauthorized(
                    errorCode = CooperPayErrorCode.INVALID_CREDENTIALS,
                    message = "Unauthorized: invalid '${CooperPayConstants.SECRET_KEY_HEADER}' for the provided '${CooperPayConstants.PUBLIC_KEY_HEADER}'.",
                )
            }
            AuthLevel.PUBLIC_AND_SECRET_KEY
        } else {
            AuthLevel.PUBLIC_KEY
        }

        if (!record.accountActive) {
            throw CooperPayApiException.forbidden(
                errorCode = CooperPayErrorCode.FORBIDDEN,
                message = "Forbidden: merchant account '${record.accountCode}' is inactive.",
            )
        }

        if (record.onboardingStatus == OnboardingStatus.REJECTED ||
            record.onboardingStatus == OnboardingStatus.SUSPENDED
        ) {
            throw CooperPayApiException.forbidden(
                errorCode = CooperPayErrorCode.MERCHANT_NOT_ELIGIBLE,
                message = "Forbidden: merchant '${record.merchantCode}' is currently ${record.onboardingStatus}.",
            )
        }

        when (record.environment) {
            EnvironmentMode.SANDBOX -> {
                if (record.onboardingStatus != OnboardingStatus.SANDBOX_APPROVED &&
                    record.onboardingStatus != OnboardingStatus.APPROVED_LIVE
                ) {
                    throw CooperPayApiException.forbidden(
                        errorCode = CooperPayErrorCode.SANDBOX_APPROVAL_REQUIRED,
                        message = "Forbidden: merchant '${record.merchantCode}' is not approved for Sandbox API access.",
                    )
                }
            }
            EnvironmentMode.PRODUCTION -> {
                if (record.onboardingStatus != OnboardingStatus.APPROVED_LIVE) {
                    throw CooperPayApiException.forbidden(
                        errorCode = CooperPayErrorCode.PRODUCTION_APPROVAL_REQUIRED,
                        message = "Forbidden: merchant '${record.merchantCode}' is not approved for Production API access.",
                    )
                }
            }
        }

        val now = Instant.now().toString()
        authRepository.recordLastUsed(record.credentialId, now)

        return AuthenticatedMerchantContext(
            credentialId = record.credentialId,
            publicKey = record.publicKey,
            signingKey = record.signingKey,
            authLevel = authLevel,
            environment = record.environment,
            merchantId = record.merchantId,
            merchantCode = record.merchantCode,
            businessName = record.businessName,
            onboardingStatus = record.onboardingStatus,
            accountId = record.accountId,
            accountCode = record.accountCode,
            accountName = record.accountName,
            channelType = record.channelType,
            countryCode = record.countryCode,
            settlementCurrency = record.settlementCurrency,
            enabledTransactionMethods = record.enabledTransactionMethods,
            enabledTransactionTypes = record.enabledTransactionTypes,
            enabledCurrencies = record.enabledCurrencies,
            zraTpin = record.zraTpin,
            zraBranchId = record.zraBranchId,
            zraDeviceSerialNo = record.zraDeviceSerialNo,
            zraSmartInvoiceEnabled = record.smartInvoiceEnabled,
            lastUsedAt = now,
            record = record,
        )
    }

    fun regenerateSecretKey(context: AuthenticatedMerchantContext): RegeneratedSecretKeyResponse {
        requireSecretLevel(context, "Regenerating a secret-key requires both public-key and secret-key headers.")
        return authRepository.regenerateSecretKey(
            record = context.record,
            actor = "merchant:${context.accountCode}",
        )
    }

    fun regenerateAllKeys(context: AuthenticatedMerchantContext): RegeneratedKeySetResponse {
        requireSecretLevel(context, "Generating a fresh set of credentials requires both public-key and secret-key headers.")
        return authRepository.regenerateAllKeys(
            record = context.record,
            actor = "merchant:${context.accountCode}",
        )
    }

    fun revokeSelfCredential(
        context: AuthenticatedMerchantContext,
        reason: String?,
    ): RevokedCredentialResponse {
        requireSecretLevel(context, "Revoking API credentials requires both public-key and secret-key headers.")
        return authRepository.revokeCredential(
            record = context.record,
            actor = "merchant:${context.accountCode}",
            reason = reason?.trim()?.takeIf { it.isNotEmpty() } ?: "Revoked by merchant",
        )
    }

    fun adminRevokeCredential(
        credentialIdOrPublicKey: String,
        reason: String?,
    ): RevokedCredentialResponse {
        val record = authRepository.findByIdOrPublicKey(credentialIdOrPublicKey)
            ?: throw CooperPayApiException.notFound(
                errorCode = CooperPayErrorCode.RESOURCE_NOT_FOUND,
                message = "No Cooper Pay API credential found for '$credentialIdOrPublicKey'.",
            )
        return authRepository.revokeCredential(
            record = record,
            actor = "compliance-admin",
            reason = reason?.trim()?.takeIf { it.isNotEmpty() } ?: "Emergency revocation by Cooper Pay Compliance",
        )
    }

    private fun requireSecretLevel(context: AuthenticatedMerchantContext, message: String) {
        if (context.authLevel != AuthLevel.PUBLIC_AND_SECRET_KEY) {
            throw CooperPayApiException.unauthorized(
                errorCode = CooperPayErrorCode.MISSING_REQUIRED_HEADER,
                message = message,
                fieldErrors = listOf(
                    FieldError(
                        field = CooperPayConstants.SECRET_KEY_HEADER,
                        code = "REQUIRED_HEADER",
                        message = "Provide header '${CooperPayConstants.SECRET_KEY_HEADER}'.",
                    ),
                ),
            )
        }
    }
}
